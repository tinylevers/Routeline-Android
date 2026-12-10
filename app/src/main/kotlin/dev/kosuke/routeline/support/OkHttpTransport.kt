package dev.kosuke.routeline.support

import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.HttpResponse
import dev.kosuke.routeline.core.HttpTransport
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.TimetableIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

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
) : HttpTransport {
    override suspend fun get(url: String): HttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val headers = LinkedHashMap<String, String>()
            for (name in response.headers.names()) {
                val values = response.headers.values(name)
                if (values.isNotEmpty()) {
                    headers[name] = values.joinToString(", ")
                }
            }
            val bytes = response.body.bytes()
            HttpResponse(
                statusCode = response.code,
                headers = headers,
                body = bytes,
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

        client.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                store.putString(LAST_CHECKED_KEY, nowMillis.toString())
                return@withContext false
            }
            if (response.code !in 200..299) {
                return@withContext false
            }
            val bytes = response.body.bytes()
            dataMeter.record(DataKind.TIMETABLE, bytes = bytes.size.toLong(), metered = isMetered)
            if (bytes.isEmpty()) return@withContext false

            val parent = targetZip.parentFile ?: return@withContext false
            parent.mkdirs()
            val tempFile = File(parent, "${targetZip.name}.tmp")
            tempFile.writeBytes(bytes)

            if (!Schedule.validateZip(tempFile.toPath())) {
                tempFile.delete()
                return@withContext false
            }

            if (!tempFile.renameTo(targetZip)) {
                tempFile.copyTo(targetZip, overwrite = true)
                tempFile.delete()
            }

            response.header("ETag")?.let { store.putString(ETAG_KEY, it) }
            response.header("Last-Modified")?.let { store.putString(LAST_MODIFIED_KEY, it) }
            store.putString(LAST_CHECKED_KEY, nowMillis.toString())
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

        client.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                store.putString(LAST_CHECKED_KEY, nowMillis.toString())
                return@withContext TimetableDownloadOutcome.NotModified
            }
            if (response.code !in 200..299) {
                return@withContext TimetableDownloadOutcome.Failed
            }
            val bytes = response.body.bytes()
            dataMeter.record(DataKind.TIMETABLE, bytes = bytes.size.toLong(), metered = isMetered)
            if (bytes.isEmpty()) return@withContext TimetableDownloadOutcome.Failed

            stagingDir.mkdirs()
            val tempFile = File(stagingDir, "mmt_gtfs.download.tmp")
            tempFile.writeBytes(bytes)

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
