package dev.kosuke.routeline.support

import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.HttpResponse
import dev.kosuke.routeline.core.HttpTransport
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.TimetableIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Process-wide mutex coordinating static GTFS ZIP reads/writes between UI (`AppModel`) and `RouteWatchWorker`. */
object TimetableStorageLock {
    val mutex: Mutex = Mutex()
}

/** Validated GTFS ZIP downloaded to a temporary file alongside its lightweight [TimetableIndex]. */
data class DownloadedTimetable(
    val tempFile: File,
    val index: TimetableIndex,
    val etag: String?,
    val lastModified: String?,
)

/** Result of a conditional or forced timetable download attempt. */
sealed class TimetableDownloadOutcome {
    data class Downloaded(val payload: DownloadedTimetable) : TimetableDownloadOutcome()
    data object NotModified : TimetableDownloadOutcome()
    data object Skipped : TimetableDownloadOutcome()
    data object Failed : TimetableDownloadOutcome()
}

/**
 * [HttpTransport] implementation backed by OkHttp with a 15-second call timeout, plus
 * conditional static GTFS timetable downloading (`ETag` / `If-Modified-Since`).
 */
class OkHttpTransport(
    private val client: OkHttpClient = sharedClient,
    private val downloadClient: OkHttpClient = client.newBuilder()
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build(),
) : HttpTransport {
    override suspend fun get(url: String): HttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val call = client.newCall(request)
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use { res ->
                                val headers = LinkedHashMap<String, String>()
                                for (name in res.headers.names()) {
                                    val values = res.headers.values(name)
                                    if (values.isNotEmpty()) {
                                        headers[name] = values.joinToString(", ")
                                    }
                                }
                                val bytes = res.body.bytes()
                                if (cont.isActive) {
                                    cont.resume(
                                        HttpResponse(
                                            statusCode = res.code,
                                            headers = headers,
                                            body = bytes,
                                        ),
                                    )
                                }
                            }
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(t)
                        }
                    }
                },
            )
        }
    }

    /**
     * Checks for an updated static GTFS zip at [url] at most once per day (unless [expired] or
     * [forced]), using `If-None-Match` / `If-Modified-Since` and respecting [timetableOnlyOnWiFi].
     *
     * Validates the downloaded archive structurally without allocating a second full [Schedule]
     * in memory, atomically replaces [targetZip], and returns `true` if [targetZip] was updated.
     */
    suspend fun downloadTimetableIfNeeded(
        targetZip: File,
        store: KeyValueStore,
        dataMeter: DataMeter,
        isMetered: Boolean,
        timetableOnlyOnWiFi: Boolean,
        expired: Boolean = false,
        forced: Boolean = false,
        url: String = MADISON_GTFS_ZIP_URL,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = withContext(Dispatchers.IO) {
        if (isMetered && timetableOnlyOnWiFi && !expired && !forced) {
            return@withContext false
        }
        if (!expired && !forced && targetZip.isFile && targetZip.length() > 0L) {
            val lastChecked = store.getString(LAST_CHECKED_KEY)?.toLongOrNull() ?: 0L
            if (lastChecked > 0L && nowMillis >= lastChecked && (nowMillis - lastChecked) < CHECK_INTERVAL_MS) {
                return@withContext false
            }
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()

        if (!forced) {
            store.getString(ETAG_KEY)?.takeIf { it.isNotBlank() }?.let { etag ->
                reqBuilder.header("If-None-Match", etag)
            }
            store.getString(LAST_MODIFIED_KEY)?.takeIf { it.isNotBlank() }?.let { lastMod ->
                reqBuilder.header("If-Modified-Since", lastMod)
            }
        }

        downloadClient.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                store.putString(LAST_CHECKED_KEY, nowMillis.toString())
                return@withContext false
            }
            if (response.code !in 200..299) {
                return@withContext false
            }
            val parent = targetZip.parentFile ?: return@withContext false
            parent.mkdirs()
            val tempFile = File(parent, "${targetZip.name}.tmp")
            val byteCount = streamToFile(response, tempFile)
            dataMeter.record(DataKind.TIMETABLE, bytes = byteCount, metered = isMetered)
            if (byteCount <= 0L) {
                tempFile.delete()
                return@withContext false
            }

            if (!Schedule.validateZip(tempFile.toPath())) {
                tempFile.delete()
                return@withContext false
            }

            if (!tempFile.renameTo(targetZip)) {
                tempFile.copyTo(targetZip, overwrite = true)
                tempFile.delete()
            }

            saveTimetableHeaders(store, response.header("ETag"), response.header("Last-Modified"), nowMillis)
            true
        }
    }

    /**
     * Downloads an updated static GTFS ZIP into a temporary staging file and parses its lightweight
     * [TimetableIndex] so callers can decide whether to install it immediately or stage it as `.next`.
     */
    suspend fun downloadTimetableToTemp(
        stagingDir: File,
        activeZip: File,
        store: KeyValueStore,
        dataMeter: DataMeter,
        isMetered: Boolean,
        timetableOnlyOnWiFi: Boolean,
        expired: Boolean = false,
        forced: Boolean = false,
        url: String = MADISON_GTFS_ZIP_URL,
        nowMillis: Long = System.currentTimeMillis(),
    ): TimetableDownloadOutcome = withContext(Dispatchers.IO) {
        if (isMetered && timetableOnlyOnWiFi && !expired && !forced) {
            return@withContext TimetableDownloadOutcome.Skipped
        }
        if (!expired && !forced && activeZip.isFile && activeZip.length() > 0L) {
            val lastChecked = store.getString(LAST_CHECKED_KEY)?.toLongOrNull() ?: 0L
            if (lastChecked > 0L && nowMillis >= lastChecked && (nowMillis - lastChecked) < CHECK_INTERVAL_MS) {
                return@withContext TimetableDownloadOutcome.Skipped
            }
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()

        if (!forced) {
            store.getString(ETAG_KEY)?.takeIf { it.isNotBlank() }?.let { etag ->
                reqBuilder.header("If-None-Match", etag)
            }
            store.getString(LAST_MODIFIED_KEY)?.takeIf { it.isNotBlank() }?.let { lastMod ->
                reqBuilder.header("If-Modified-Since", lastMod)
            }
        }

        downloadClient.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                store.putString(LAST_CHECKED_KEY, nowMillis.toString())
                return@withContext TimetableDownloadOutcome.NotModified
            }
            if (response.code !in 200..299) {
                return@withContext TimetableDownloadOutcome.Failed
            }

            stagingDir.mkdirs()
            val tempFile = File(stagingDir, "mmt_gtfs.download.tmp")
            val byteCount = streamToFile(response, tempFile)
            dataMeter.record(DataKind.TIMETABLE, bytes = byteCount, metered = isMetered)
            if (byteCount <= 0L) {
                tempFile.delete()
                return@withContext TimetableDownloadOutcome.Failed
            }

            if (!Schedule.validateZip(tempFile.toPath())) {
                tempFile.delete()
                return@withContext TimetableDownloadOutcome.Failed
            }

            val index = try {
                TimetableIndex.loadZip(tempFile.toPath())
            } catch (_: Exception) {
                tempFile.delete()
                return@withContext TimetableDownloadOutcome.Failed
            }

            TimetableDownloadOutcome.Downloaded(
                DownloadedTimetable(
                    tempFile = tempFile,
                    index = index,
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified"),
                ),
            )
        }
    }

    private fun streamToFile(response: Response, dest: File): Long {
        var total = 0L
        response.body.byteStream().use { input ->
            dest.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    total += read
                }
            }
        }
        return total
    }

    /** Persists HTTP caching headers and timestamp after accepting a downloaded timetable. */
    fun saveTimetableHeaders(
        store: KeyValueStore,
        etag: String?,
        lastModified: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        store.putString(ETAG_KEY, etag?.takeIf { it.isNotBlank() })
        store.putString(LAST_MODIFIED_KEY, lastModified?.takeIf { it.isNotBlank() })
        store.putString(LAST_CHECKED_KEY, nowMillis.toString())
    }

    /** Clears cached ETag/Last-Modified headers so the next check fetches unconditionally. */
    fun forgetTimetableHeaders(store: KeyValueStore) {
        store.putString(ETAG_KEY, null)
        store.putString(LAST_MODIFIED_KEY, null)
        store.putString(LAST_CHECKED_KEY, null)
    }

    /** Records a timetable freshness check timestamp (e.g. after extracting an unexpired seed). */
    fun markTimetableChecked(store: KeyValueStore, nowMillis: Long = System.currentTimeMillis()) {
        store.putString(LAST_CHECKED_KEY, nowMillis.toString())
    }

    /**
     * Convenience wrapper downloading and loading an updated static GTFS [Schedule].
     */
    suspend fun updateTimetableIfNeeded(
        targetZip: File,
        store: KeyValueStore,
        dataMeter: DataMeter,
        isMetered: Boolean,
        timetableOnlyOnWiFi: Boolean,
        expired: Boolean = false,
        forced: Boolean = false,
        url: String = MADISON_GTFS_ZIP_URL,
    ): Schedule? = withContext(Dispatchers.IO) {
        val updated = downloadTimetableIfNeeded(
            targetZip = targetZip,
            store = store,
            dataMeter = dataMeter,
            isMetered = isMetered,
            timetableOnlyOnWiFi = timetableOnlyOnWiFi,
            expired = expired,
            forced = forced,
            url = url,
        )
        if (!updated) return@withContext null
        try {
            Schedule.loadZip(targetZip.toPath())
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MADISON_GTFS_ZIP_URL: String = "https://transitdata.cityofmadison.com/GTFS/mmt_gtfs.zip"
        private const val USER_AGENT = "Routeline-Android/1.0"
        private const val ETAG_KEY = "gtfs_etag_v1"
        private const val LAST_MODIFIED_KEY = "gtfs_last_modified_v1"
        private const val LAST_CHECKED_KEY = "gtfs_last_checked_ms_v1"
        private const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1_000L

        private val sharedClient: OkHttpClient by lazy { defaultClient() }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
