package dev.kosuke.routeline.core

import com.google.protobuf.InvalidProtocolBufferException
import com.google.transit.realtime.GtfsRealtime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class RealtimeClientTests {
    @Test
    fun parsesHttpDates() {
        val date = RealtimeClient.parseHttpDate("Sun, 04 Oct 2026 01:07:21 GMT")
        assertEquals(Instant.ofEpochSecond(1_791_076_041L), date)
        assertNull(RealtimeClient.parseHttpDate(null))
        assertNull(RealtimeClient.parseHttpDate(""))
        assertNull(RealtimeClient.parseHttpDate("yesterday"))
    }

    private fun stubbedClient(
        body: ByteArray,
        statusCode: Int = 200,
        headers: Map<String, String> = mapOf("Date" to "Sat, 24 Oct 2026 20:15:04 GMT"),
        requestedUrls: MutableList<String> = mutableListOf(),
        onTransfer: ((RealtimeFeed, Int) -> Unit)? = null,
    ): RealtimeClient {
        val transport = HttpTransport { url ->
            requestedUrls.add(url)
            HttpResponse(statusCode = statusCode, headers = headers, body = body)
        }
        return RealtimeClient(
            baseUrl = "https://feeds.example.invalid/gtfsrt",
            transport = transport,
            onTransfer = onTransfer,
        )
    }

    @Test
    fun aFifteenByteAnswerIsAnErrorTheCallerCanHandle() = runTest {
        val client = stubbedClient(body = ByteArray(15) { 0x0A })
        var threw = false
        try {
            client.fetch(RealtimeFeed.VEHICLES)
        } catch (_: InvalidProtocolBufferException) {
            threw = true
        }
        assertEquals(true, threw)
    }

    @Test
    fun aWholeAnswerIsDecodedWithTheServersClockAndRecordsTransferBytes() = runTest {
        val message = GtfsRealtime.FeedMessage.newBuilder()
            .setHeader(
                GtfsRealtime.FeedHeader.newBuilder()
                    .setGtfsRealtimeVersion("2.0")
                    .setTimestamp(1_792_500_000L),
            )
            .build()
        val payload = message.toByteArray()
        val urls = mutableListOf<String>()
        val transfers = mutableListOf<Pair<RealtimeFeed, Int>>()
        val client = stubbedClient(
            body = payload,
            headers = mapOf("date" to "Sat, 24 Oct 2026 20:15:04 GMT"),
            requestedUrls = urls,
            onTransfer = { feed, bytes -> transfers.add(feed to bytes) },
        )

        val snapshot = client.fetch(RealtimeFeed.VEHICLES)
        assertEquals(listOf("https://feeds.example.invalid/gtfsrt/vehicles"), urls)
        assertEquals(listOf(RealtimeFeed.VEHICLES to payload.size), transfers)
        assertEquals(Instant.ofEpochSecond(1_792_500_000L), snapshot.feedTimestamp)
        assertNotNull(snapshot.serverDate)
        assertEquals(RealtimeClient.parseHttpDate("Sat, 24 Oct 2026 20:15:04 GMT"), snapshot.serverDate)
    }

    @Test
    fun nonSuccessHttpStatusThrowsBadStatus() = runTest {
        val client = stubbedClient(body = ByteArray(0), statusCode = 503)
        var status: Int? = null
        try {
            client.fetch(RealtimeFeed.ALERTS)
        } catch (e: RealtimeException.BadStatus) {
            status = e.statusCode
        }
        assertEquals(503, status)
    }
}
