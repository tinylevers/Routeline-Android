package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime

class ServiceStatusTests {
    private fun makeFeed(dir: Path): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nA,A,Route A,FF0000,FFFFFF,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\ns1,1,First,43.07,-89.40\ns2,2,Second,43.08,-89.39\n",
            "trips.txt" to "trip_id,route_id,service_id,trip_headsign,trip_direction_name,direction_id,shape_id,block_id\nt1,A,wk,East,Eastbound,0,shp1,b1\nt2,A,wk,West,Westbound,1,shp1,b2\n",
            "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nt1,08:00:00,08:00:00,s1,1\nt1,08:10:00,08:10:00,s2,2\nt2,23:50:00,23:50:00,s1,1\nt2,24:20:00,24:20:00,s2,2\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun monday(schedule: Schedule, h: Int, m: Int): Instant =
        LocalDateTime.of(2026, 10, 5, h, m).atZone(schedule.timeZone).toInstant()

    private fun bus(trip: String, id: String = "v1") = VehicleSample(
        entityId = id, vehicleId = id, label = "", tripId = trip, routeId = "A",
        directionId = null, startDate = "", latitude = 43.07, longitude = -89.4,
        bearing = null, speed = null, timestamp = null, currentStopSequence = null, stopId = "",
    )

    private fun prediction(trip: String, sequence: Int, stop: String, at: Instant, relationship: String = "SCHEDULED") =
        TripPrediction(
            entityId = "p", tripId = trip, routeId = "A", directionId = null,
            startDate = "", startTime = "", scheduleRelationship = relationship,
            vehicleId = "v1", timestamp = null, delay = null,
            stops = listOf(
                StopPrediction(
                    stopId = stop, sequence = sequence, arrival = at, arrivalDelay = null,
                    departure = null, departureDelay = null, skipped = false,
                ),
            ),
        )

    @Test
    fun measuresDelayAtTheNextStop(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val status = ServiceStatusBuilder.build(
            schedule = schedule,
            predictions = listOf(prediction("t1", 2, "s2", monday(schedule, 8, 14))),
            vehicles = listOf(bus("t1")),
            now = monday(schedule, 8, 5),
        )
        val route = status.routes.firstOrNull()
        assertNotNull(route)
        assertEquals(1, route!!.buses)
        assertEquals(1, route.measured)
        assertEquals(240.0, route.averageDelay)
        assertEquals(0, route.lateBuses)
    }

    @Test
    fun countsLateAndEarlyBuses(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val predictions = listOf(
            prediction("t1", 2, "s2", monday(schedule, 8, 17)), // 7 min late
            prediction("t2", 2, "s2", monday(schedule, 23, 55)), // > 3h away from 08:05 -> ignored
        )
        val status = ServiceStatusBuilder.build(
            schedule = schedule,
            predictions = predictions,
            vehicles = listOf(bus("t1"), bus("t2", id = "v2")),
            now = monday(schedule, 8, 5),
        )
        val route = status.routes.firstOrNull()
        assertNotNull(route)
        assertEquals(2, route!!.buses)
        assertEquals(1, route.lateBuses)
        assertEquals(420.0, route.worstDelay)
        assertEquals(listOf("v1"), route.lateVehicleIds)
    }

    @Test
    fun busWithoutPredictionIsCountedButNotMeasured(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val status = ServiceStatusBuilder.build(
            schedule = schedule, predictions = emptyList(), vehicles = listOf(bus("t1")), now = monday(schedule, 8, 5),
        )
        val route = status.routes.firstOrNull()
        assertNotNull(route)
        assertEquals(1, route!!.buses)
        assertEquals(0, route.measured)
        assertNull(route.averageDelay)
    }

    @Test
    fun findsTripsWithNoPosition(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val silent = ServiceStatusBuilder.build(
            schedule = schedule, predictions = emptyList(), vehicles = emptyList(), now = monday(schedule, 8, 5),
        ).silentTrips
        assertEquals(listOf("t1"), silent.map { it.tripId })

        val covered = ServiceStatusBuilder.build(
            schedule = schedule, predictions = emptyList(), vehicles = listOf(bus("t1")), now = monday(schedule, 8, 5),
        ).silentTrips
        assertTrue(covered.isEmpty())
    }

    @Test
    fun reportsCancelledTripsAndSkippedStops(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val cancelled = prediction("t1", 1, "s1", monday(schedule, 8, 0), relationship = "CANCELED")
        val skippedStop = TripPrediction(
            entityId = "p", tripId = "t2", routeId = "A", directionId = null,
            startDate = "", startTime = "", scheduleRelationship = "SCHEDULED",
            vehicleId = "", timestamp = null, delay = null,
            stops = listOf(
                StopPrediction(
                    stopId = "s1", sequence = 1, arrival = null, arrivalDelay = null,
                    departure = null, departureDelay = null, skipped = true,
                ),
            ),
        )
        val status = ServiceStatusBuilder.build(
            schedule = schedule, predictions = listOf(cancelled, skippedStop), vehicles = emptyList(), now = monday(schedule, 8, 5),
        )
        assertEquals(listOf("t1"), status.cancelledTrips.map { it.tripId })
        assertEquals(1, status.skippedStops)
    }

    @Test
    fun fleetCountsSummarizesLateOnTimeEarlyAndUnmeasured(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val vehicles = listOf(
            bus("t1", id = "v1"),
            bus("t1", id = "v2"),
            bus("t2", id = "v3"),
            bus("", id = "v4"), // idle, no trip -> excluded
        )
        val delays = mapOf("v1" to 400.0, "v2" to 30.0, "v3" to -180.0)
        val all = ServiceStatusBuilder.fleetCounts(schedule, vehicles, delays, routeId = "A")
        assertEquals(FleetCounts(total = 3, late = 1, onTime = 1, early = 1), all)

        val eastOnly = ServiceStatusBuilder.fleetCounts(schedule, vehicles, delays, routeId = "A", directionId = 0, headsign = "East")
        assertEquals(FleetCounts(total = 2, late = 1, onTime = 1, early = 0), eastOnly)
    }
}
