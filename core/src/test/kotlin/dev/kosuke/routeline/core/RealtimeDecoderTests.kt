package dev.kosuke.routeline.core

import com.google.protobuf.InvalidProtocolBufferException
import com.google.transit.realtime.GtfsRealtime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.abs

class RealtimeDecoderTests {
    private fun feed(): ByteArray {
        val message = GtfsRealtime.FeedMessage.newBuilder()
            .setHeader(
                GtfsRealtime.FeedHeader.newBuilder()
                    .setGtfsRealtimeVersion("2.0")
                    .setTimestamp(1_790_000_000L),
            )
            .addEntity(
                GtfsRealtime.FeedEntity.newBuilder()
                    .setId("v1")
                    .setVehicle(
                        GtfsRealtime.VehiclePosition.newBuilder()
                            .setTrip(
                                GtfsRealtime.TripDescriptor.newBuilder()
                                    .setTripId("t1")
                                    .setRouteId("A"),
                            )
                            .setVehicle(
                                GtfsRealtime.VehicleDescriptor.newBuilder()
                                    .setId("2353"),
                            )
                            .setPosition(
                                GtfsRealtime.Position.newBuilder()
                                    .setLatitude(43.07f)
                                    .setLongitude(-89.4f)
                                    .setBearing(90f),
                            )
                            .setTimestamp(1_789_999_990L),
                    ),
            )
            .addEntity(
                GtfsRealtime.FeedEntity.newBuilder()
                    .setId("v2")
                    .setVehicle(
                        GtfsRealtime.VehiclePosition.newBuilder()
                            .setTrip(
                                GtfsRealtime.TripDescriptor.newBuilder()
                                    .setTripId("t2"),
                            ),
                    ),
            )
            .addEntity(
                GtfsRealtime.FeedEntity.newBuilder()
                    .setId("u1")
                    .setTripUpdate(
                        GtfsRealtime.TripUpdate.newBuilder()
                            .setTrip(
                                GtfsRealtime.TripDescriptor.newBuilder()
                                    .setTripId("t1")
                                    .setRouteId("A"),
                            )
                            .setVehicle(
                                GtfsRealtime.VehicleDescriptor.newBuilder()
                                    .setId("2353"),
                            )
                            .addStopTimeUpdate(
                                GtfsRealtime.TripUpdate.StopTimeUpdate.newBuilder()
                                    .setStopId("s2")
                                    .setStopSequence(2)
                                    .setArrival(
                                        GtfsRealtime.TripUpdate.StopTimeEvent.newBuilder()
                                            .setTime(1_790_000_300L),
                                    ),
                            )
                            .addStopTimeUpdate(
                                GtfsRealtime.TripUpdate.StopTimeUpdate.newBuilder()
                                    .setStopId("s3")
                                    .setScheduleRelationship(
                                        GtfsRealtime.TripUpdate.StopTimeUpdate.ScheduleRelationship.SKIPPED,
                                    ),
                            ),
                    ),
            )
            .addEntity(
                GtfsRealtime.FeedEntity.newBuilder()
                    .setId("a1")
                    .setAlert(
                        GtfsRealtime.Alert.newBuilder()
                            .setHeaderText(
                                GtfsRealtime.TranslatedString.newBuilder()
                                    .addTranslation(
                                        GtfsRealtime.TranslatedString.Translation.newBuilder()
                                            .setText("L - Detour")
                                            .setLanguage("en"),
                                    ),
                            )
                            .setDescriptionText(
                                GtfsRealtime.TranslatedString.newBuilder()
                                    .addTranslation(
                                        GtfsRealtime.TranslatedString.Translation.newBuilder()
                                            .setText("Buses skip Aberg Ave."),
                                    ),
                            )
                            .setEffect(GtfsRealtime.Alert.Effect.DETOUR)
                            .addActivePeriod(
                                GtfsRealtime.TimeRange.newBuilder()
                                    .setStart(1_790_000_000L)
                                    .setEnd(1_790_003_600L),
                            )
                            .addInformedEntity(
                                GtfsRealtime.EntitySelector.newBuilder().setRouteId("L"),
                            )
                            .addInformedEntity(
                                GtfsRealtime.EntitySelector.newBuilder().setRouteId("L"),
                            ),
                    ),
            )
            .build()
        return message.toByteArray()
    }

    @Test
    fun decodesVehicles() {
        val snapshot = RealtimeDecoder.decode(feed())
        assertEquals(Instant.ofEpochSecond(1_790_000_000L), snapshot.feedTimestamp)
        // The entity without a position is dropped.
        assertEquals(1, snapshot.vehicles.size)
        val bus = snapshot.vehicles.first()
        assertEquals("2353", bus.vehicleId)
        assertEquals("2353", bus.id)
        assertEquals("t1", bus.tripId)
        assertEquals("A", bus.routeId)
        assertTrue(abs(bus.latitude - 43.07) < 1e-4)
        assertEquals(90.0, bus.bearing)
        assertEquals(Instant.ofEpochSecond(1_789_999_990L), bus.timestamp)
    }

    @Test
    fun decodesPredictionsIncludingSkippedStops() {
        val snapshot = RealtimeDecoder.decode(feed())
        val prediction = snapshot.predictions.firstOrNull()
        assertNotNull(prediction)
        assertEquals("t1", prediction!!.tripId)
        assertEquals("2353", prediction.vehicleId)
        assertEquals(2, prediction.stops.size)
        assertEquals(Instant.ofEpochSecond(1_790_000_300L), prediction.stops[0].arrival)
        assertEquals(2, prediction.stops[0].sequence)
        assertTrue(prediction.stops[1].skipped)
        assertNull(prediction.stops[1].arrival)
    }

    @Test
    fun decodesAlerts() {
        val snapshot = RealtimeDecoder.decode(feed())
        val alert = snapshot.alerts.firstOrNull()
        assertNotNull(alert)
        assertEquals("L - Detour", alert!!.header)
        assertEquals("Buses skip Aberg Ave.", alert.detail)
        assertEquals("DETOUR", alert.effect)
        assertEquals(listOf("L"), alert.routeIds) // deduplicated
        assertNull(alert.url)
        assertTrue(alert.isActive(Instant.ofEpochSecond(1_790_000_100L)))
        assertFalse(alert.isActive(Instant.ofEpochSecond(1_789_999_000L)))
        assertTrue(alert.isUpcoming(Instant.ofEpochSecond(1_789_999_000L)))
        assertFalse(alert.isUpcoming(Instant.ofEpochSecond(1_790_004_000L)))
    }

    @Test
    fun feedWithNoEntitiesDecodes() {
        val message = GtfsRealtime.FeedMessage.newBuilder()
            .setHeader(
                GtfsRealtime.FeedHeader.newBuilder()
                    .setGtfsRealtimeVersion("2.0"),
            )
            .build()
        val snapshot = RealtimeDecoder.decode(message.toByteArray())
        assertTrue(snapshot.vehicles.isEmpty() && snapshot.predictions.isEmpty() && snapshot.alerts.isEmpty())
        assertNull(snapshot.feedTimestamp)
    }

    @Test
    fun emptyBytesAreAnErrorBecauseTheHeaderIsRequired() {
        assertThrows(InvalidProtocolBufferException::class.java) {
            RealtimeDecoder.decode(ByteArray(0))
        }
    }

    @Test
    fun aFeedCutShortThrowsInsteadOfCrashing() {
        val whole = feed()
        val short = whole.copyOf(15)
        assertEquals(15, short.size)
        assertThrows(InvalidProtocolBufferException::class.java) {
            RealtimeDecoder.decode(short)
        }
    }

    @Test
    fun garbageThrows() {
        assertThrows(InvalidProtocolBufferException::class.java) {
            RealtimeDecoder.decode(byteArrayOf(-1, -1, -1, -1, -1))
        }
    }
}
