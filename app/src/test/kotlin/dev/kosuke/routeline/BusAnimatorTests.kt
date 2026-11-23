package dev.kosuke.routeline

import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Route
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.Trip
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.BusAnimator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class BusAnimatorTests {
    @Test
    fun aReportOfNormalAgeKeepsTheOldLimit() {
        assertEquals(50.0, BusAnimator.extrapolationLimit(reportAgeSeconds = 0.0))
        assertEquals(50.0, BusAnimator.extrapolationLimit(reportAgeSeconds = 25.0))
    }

    @Test
    fun anOldReportKeepsRoomToMoveAfterItArrives() {
        assertEquals(95.0, BusAnimator.extrapolationLimit(reportAgeSeconds = 70.0))
        assertTrue(BusAnimator.extrapolationLimit(reportAgeSeconds = 95.0) > 95.0)
    }

    @Test
    fun movingBusExtrapolatesAlongShapeAndMarksEstimated() {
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
                    Coordinate(43.0700, -89.3800),
                ),
            ),
            stopTimesByStop = emptyMap(),
            stopTimesByTrip = emptyMap(),
            services = emptyMap(),
            exceptions = emptyMap(),
        )
        val wall = Instant.ofEpochSecond(1_800_000_020L)
        val bus = VehicleSample(
            entityId = "b1",
            vehicleId = "b1",
            label = "",
            tripId = "t1",
            routeId = "A",
            directionId = 0,
            startDate = "",
            latitude = 43.0700,
            longitude = -89.4000,
            bearing = 90.0,
            speed = 10.0,
            timestamp = Instant.ofEpochSecond(1_800_000_000L),
            currentStopSequence = null,
            stopId = "",
        )
        val animator = BusAnimator()
        animator.update(
            vehicles = listOf(bus),
            schedule = schedule,
            estimate = true,
            smooth = true,
            nowSeconds = 100.0,
            wall = wall,
        )
        val frame = animator.positions(nowSeconds = 105.0)
        assertEquals(1, frame.list.size)
        val drawn = frame.list.single()
        assertTrue(drawn.estimated)
        assertTrue(drawn.coordinate.longitude > -89.4000)
        assertFalse(frame.finished)
    }

    @Test
    fun smoothBlendInterpolatesNearUpdatesAndSnapsFarJumps() {
        val wall = Instant.ofEpochSecond(1_800_000_000L)
        val initial = VehicleSample(
            entityId = "b1", vehicleId = "b1", label = "", tripId = "t1", routeId = "A",
            directionId = 0, startDate = "", latitude = 43.0700, longitude = -89.4000,
            bearing = null, speed = 0.0, timestamp = wall, currentStopSequence = null, stopId = "",
        )
        val nearby = initial.copy(latitude = 43.0710, timestamp = wall.plusSeconds(10))
        val farAway = initial.copy(latitude = 43.0900, timestamp = wall.plusSeconds(20))

        val animator = BusAnimator()
        animator.update(listOf(initial), schedule = null, estimate = false, smooth = true, nowSeconds = 0.0, wall = wall)
        animator.update(listOf(nearby), schedule = null, estimate = false, smooth = true, nowSeconds = 10.0, wall = wall.plusSeconds(10))
        val mid = animator.positions(nowSeconds = 11.0).list.single()
        assertTrue(mid.coordinate.latitude > 43.0700 && mid.coordinate.latitude < 43.0710)

        animator.update(listOf(farAway), schedule = null, estimate = false, smooth = true, nowSeconds = 20.0, wall = wall.plusSeconds(20))
        val snapped = animator.positions(nowSeconds = 20.5).list.single()
        assertEquals(43.0900, snapped.coordinate.latitude, 1e-6)
    }
}
