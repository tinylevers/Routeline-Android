package dev.kosuke.routeline.core

import com.google.protobuf.InvalidProtocolBufferException
import com.google.transit.realtime.GtfsRealtime.FeedEntity
import com.google.transit.realtime.GtfsRealtime.FeedHeader
import com.google.transit.realtime.GtfsRealtime.FeedMessage
import com.google.transit.realtime.GtfsRealtime.Position
import com.google.transit.realtime.GtfsRealtime.TripDescriptor
import com.google.transit.realtime.GtfsRealtime.VehicleDescriptor
import com.google.transit.realtime.GtfsRealtime.VehiclePosition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProtoSmokeTest {
    @Test
    fun coreModuleHasExpectedIdentityAndNoAndroidDependency() {
        assertEquals("Routeline", RoutelineCore.APP_NAME)
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("android.os.Build")
        }
    }

    @Test
    fun decodesMinimalGtfsRealtimeFeedMessage() {
        val feed = FeedMessage.newBuilder()
            .setHeader(
                FeedHeader.newBuilder()
                    .setGtfsRealtimeVersion("2.0")
                    .setTimestamp(1_790_000_000L)
                    .build(),
            )
            .addEntity(
                FeedEntity.newBuilder()
                    .setId("v1")
                    .setVehicle(
                        VehiclePosition.newBuilder()
                            .setTrip(
                                TripDescriptor.newBuilder()
                                    .setTripId("t1")
                                    .setRouteId("A")
                                    .build(),
                            )
                            .setVehicle(
                                VehicleDescriptor.newBuilder()
                                    .setId("2353")
                                    .build(),
                            )
                            .setPosition(
                                Position.newBuilder()
                                    .setLatitude(43.07f)
                                    .setLongitude(-89.40f)
                                    .build(),
                            )
                            .build(),
                    )
                    .build(),
            )
            .build()

        val decoded = RoutelineCore.decodeFeedMessage(feed.toByteArray())
        assertEquals("2.0", decoded.header.gtfsRealtimeVersion)
        assertEquals(1_790_000_000L, decoded.header.timestamp)
        assertEquals(1, decoded.entityCount)
        val entity = decoded.getEntity(0)
        assertEquals("v1", entity.id)
        assertTrue(entity.hasVehicle())
        assertEquals("2353", entity.vehicle.vehicle.id)
        assertEquals("t1", entity.vehicle.trip.tripId)
        assertEquals("A", entity.vehicle.trip.routeId)
        assertEquals(43.07f, entity.vehicle.position.latitude, 1e-4f)
        assertEquals(-89.40f, entity.vehicle.position.longitude, 1e-4f)
    }

    @Test
    fun emptyBytesFailBecauseFeedHeaderIsRequiredInProto2() {
        assertThrows(InvalidProtocolBufferException::class.java) {
            RoutelineCore.decodeFeedMessage(ByteArray(0))
        }
    }
}
