package dev.kosuke.routeline.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** GTFS-Realtime endpoints exposed by the transit agency. */
enum class RealtimeFeed(val pathSegment: String) {
    VEHICLES("vehicles"),
    TRIPS("trips"),
    ALERTS("alerts"),
}

/** Errors raised while fetching GTFS-Realtime feeds. */
sealed class RealtimeException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class BadStatus(val statusCode: Int) : RealtimeException("Unexpected HTTP status: $statusCode")
}

/** Raw HTTP response returned by an [HttpTransport]. */
data class HttpResponse(
    val statusCode: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray,
) {
    /** Looks up a response header case-insensitively. */
    fun header(name: String): String? =
        headers[name] ?: headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HttpResponse) return false
        return statusCode == other.statusCode &&
            headers == other.headers &&
            body.contentEquals(other.body)
    }

    override fun hashCode(): Int {
        var result = statusCode
        result = 31 * result + headers.hashCode()
        result = 31 * result + body.contentHashCode()
        return result
    }
}

/** Injectable HTTP GET transport so `:core` stays independent of any specific HTTP client. */
fun interface HttpTransport {
    suspend fun get(url: String): HttpResponse
}

/** Default [HttpTransport] backed by [HttpURLConnection], compatible with JVM and Android API 26+. */
class HttpUrlConnectionTransport(
    private val timeoutMillis: Int = 10_000,
) : HttpTransport {
    override suspend fun get(url: String): HttpResponse = withContext(Dispatchers.IO) {
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            useCaches = false
            connectTimeout = timeoutMillis
            readTimeout = timeoutMillis
        }
        try {
            val statusCode = connection.responseCode
            val headers = LinkedHashMap<String, String>()
            for ((key, values) in connection.headerFields) {
                if (key != null && !values.isNullOrEmpty()) {
                    headers[key] = values.joinToString(", ")
                }
            }
            val stream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            HttpResponse(statusCode = statusCode, headers = headers, body = body)
        } finally {
            connection.disconnect()
        }
    }
}

/** Fetches and decodes GTFS-Realtime feeds, tracking transfer sizes and server clock headers. */
class RealtimeClient(
    private val baseUrl: String = MADISON_BASE_URL,
    private val transport: HttpTransport = HttpUrlConnectionTransport(),
    private val onTransfer: ((RealtimeFeed, Int) -> Unit)? = null,
) {
    suspend fun fetch(feed: RealtimeFeed): RealtimeSnapshot {
        val url = "${baseUrl.trimEnd('/')}/${feed.pathSegment}"
        val response = transport.get(url)
        onTransfer?.invoke(feed, response.body.size)
        if (response.statusCode !in 200..299) {
            throw RealtimeException.BadStatus(response.statusCode)
        }
        val snapshot = RealtimeDecoder.decode(response.body)
        val serverDate = parseHttpDate(response.header("Date"))
        return snapshot.copy(serverDate = serverDate)
    }

    companion object {
        const val MADISON_BASE_URL: String = "https://metromap.cityofmadison.com/gtfsrt"

        /** Parses an RFC 1123 HTTP `Date` header, returning `null` if missing or invalid. */
        fun parseHttpDate(text: String?): Instant? {
            if (text.isNullOrBlank()) return null
            return try {
                ZonedDateTime.parse(text.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            } catch (_: Exception) {
                null
            }
        }
    }
}
