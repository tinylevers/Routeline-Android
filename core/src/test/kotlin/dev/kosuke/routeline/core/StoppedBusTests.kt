package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

class StoppedBusTests {
    private val start: Instant = Instant.ofEpochSecond(1_800_000_000L)

    private fun report(
        speed: Double?,
        atSeconds: Double = 0.0,
        lat: Double = 43.07,
        lon: Double = -89.4,
        trip: String = "t1",
        timestamped: Boolean = true,
    ): VehicleSample = VehicleSample(
        entityId = "v1",
        vehicleId = "v1",
        label = "",
        tripId = trip,
        routeId = "A",
        directionId = null,
        startDate = "",
        latitude = lat,
        longitude = lon,
        bearing = null,
        speed = speed,
        timestamp = if (timestamped) start.plusMillis((atSeconds * 1000.0).toLong()) else null,
        currentStopSequence = null,
        stopId = "",
    )

    @Test
    fun aBusThatStoppedAfterMovingIsAboutToLeave() {
        assertTrue(StoppedBus.isProbablyLeaving(previous = report(speed = 8.0), current = report(speed = 0.0, atSeconds = 30.0)))
        // Standing now, and the earlier report was a different place: it has been moving in between.
        val later = report(speed = 0.0, atSeconds = 30.0, lat = 43.0705) // about 55 m north
        assertTrue(StoppedBus.isProbablyLeaving(previous = report(speed = 0.0), current = later))
    }

    @Test
    fun aBusThatWasAlreadyStandingStaysWhereItIs() {
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 0.0), current = report(speed = 0.0, atSeconds = 30.0)))
        // A few metres of GPS noise is not movement.
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 0.0), current = report(speed = 0.0, atSeconds = 30.0, lat = 43.07002)))
    }

    @Test
    fun onlyWhatTheDataCanSayIsEstimated() {
        // A moving bus is the dead reckoning's business, not this one.
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 8.0), current = report(speed = 7.0, atSeconds = 30.0)))
        // No earlier report (the first time a bus is seen), or the earlier one is too old to count.
        assertFalse(StoppedBus.isProbablyLeaving(previous = null, current = report(speed = 0.0)))
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 8.0), current = report(speed = 0.0, atSeconds = 200.0)))
        // Not on a trip: out of service or waiting.
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 8.0), current = report(speed = 0.0, atSeconds = 30.0, trip = "")))
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 8.0, trip = ""), current = report(speed = 0.0, atSeconds = 30.0)))
        // A report without a speed is not a report of standing; without timestamps the gap cannot be judged and is not held against it.
        assertFalse(StoppedBus.isProbablyLeaving(previous = report(speed = 8.0), current = report(speed = null, atSeconds = 30.0)))
        assertTrue(
            StoppedBus.isProbablyLeaving(
                previous = report(speed = 8.0, timestamped = false),
                current = report(speed = 0.0, timestamped = false),
            ),
        )
    }

    @Test
    fun theDistanceFollowsWhatWasMeasured() {
        assertEquals(0.0, StoppedBus.creepDistance(afterSeconds = 0.0))
        assertEquals(0.0, StoppedBus.creepDistance(afterSeconds = 9.9))
        assertTrue(abs(StoppedBus.creepDistance(afterSeconds = 30.0) - 75.0) < 0.001)
        assertTrue(abs(StoppedBus.creepDistance(afterSeconds = 60.0) - 245.0) < 0.001)
        // Rising all the way, and never past the cap.
        var last = -1.0
        var seconds = 0.0
        while (seconds <= 200.0) {
            val distance = StoppedBus.creepDistance(afterSeconds = seconds)
            assertTrue(distance >= last)
            assertTrue(distance <= StoppedBus.MAX_CREEP)
            last = distance
            seconds += 5.0
        }
        assertEquals(StoppedBus.MAX_CREEP, StoppedBus.creepDistance(afterSeconds = 1_000.0))
    }

    @Test
    fun pathAheadByMetersWorksForStandingBusOnRouteAndRejectsOffRoute() {
        val schedule = Schedule(
            feedVersion = "v1",
            feedStart = null,
            feedEnd = null,
            timeZone = ZoneId.of("America/Chicago"),
            routes = mapOf("A" to Route("A", "A", "Route A", "FF0000", "FFFFFF", 1)),
            stops = emptyMap(),
            trips = mapOf("t1" to Trip("t1", "A", "svc", "EAST", 0, "Eastbound", "sh1")),
            shapes = mapOf(
                "sh1" to listOf(
                    Coordinate(43.0700, -89.4000),
                    Coordinate(43.0700, -89.3900),
                ),
            ),
            stopTimesByStop = emptyMap(),
            stopTimesByTrip = emptyMap(),
            services = emptyMap(),
            exceptions = emptyMap(),
        )
        val onRouteStanding = report(speed = 0.0, lat = 43.0700, lon = -89.4000)
        val path = schedule.pathAhead(vehicle = onRouteStanding, meters = 200.0)
        assertNotNull(path)
        assertTrue(path!!.size >= 2)

        val offRoute = report(speed = 0.0, lat = 43.0750, lon = -89.4000) // ~556 m off
        assertNull(schedule.pathAhead(vehicle = offRoute, meters = 200.0))
    }
}
