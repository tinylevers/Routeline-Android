package dev.kosuke.routeline.support

import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.HttpResponse
import dev.kosuke.routeline.core.HttpTransport
import dev.kosuke.routeline.core.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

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
     * Checks for an updated static GTFS zip at [url] using `If-None-Match` and
     * `If-Modified-Since`. Respects [timetableOnlyOnWiFi] when on a metered network
     * unless [expired] or [forced] is true.
     *
     * Returns the newly loaded [Schedule] if a fresh archive was downloaded and validated,
     * or `null` on `304 Not Modified` / policy skip.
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
        if (isMetered && timetableOnlyOnWiFi && !expired && !forced) {
            return@withContext null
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
                return@withContext null
            }
            if (response.code !in 200..299) {
                return@withContext null
            }
            val bytes = response.body.bytes()
            dataMeter.record(DataKind.TIMETABLE, bytes = bytes.size.toLong(), metered = isMetered)
            if (bytes.isEmpty()) return@withContext null

            val parent = targetZip.parentFile ?: return@withContext null
            parent.mkdirs()
            val tempFile = File(parent, "${targetZip.name}.tmp")
            tempFile.writeBytes(bytes)

            val schedule = try {
                Schedule.loadZip(tempFile.toPath())
            } catch (_: Exception) {
                tempFile.delete()
                return@withContext null
            }

            if (!tempFile.renameTo(targetZip)) {
                tempFile.copyTo(targetZip, overwrite = true)
                tempFile.delete()
            }

            response.header("ETag")?.let { store.putString(ETAG_KEY, it) }
            response.header("Last-Modified")?.let { store.putString(LAST_MODIFIED_KEY, it) }
            schedule
        }
    }

    companion object {
        const val MADISON_GTFS_ZIP_URL: String = "https://metromap.cityofmadison.com/gtfs/mmt_gtfs.zip"
        private const val USER_AGENT = "Routeline-Android/0.1"
        private const val ETAG_KEY = "gtfs_etag_v1"
        private const val LAST_MODIFIED_KEY = "gtfs_last_modified_v1"

        private val sharedClient: OkHttpClient by lazy { defaultClient() }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
