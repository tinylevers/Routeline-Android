package dev.kosuke.routeline.core

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * A street with stops about 800 m apart. Route A runs east from `start` to `end`, where nobody gets on again;
 * `middle` takes nobody on; `unused` is a stop no trip calls at.
 */
class BoardingTests {

    private fun feed(dir: Path): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_sort_order\nA,A,Route A,1\nB,B,Route B,2\n",
            "stops.txt" to """
                stop_id,stop_code,stop_name,stop_lat,stop_lon
                start,1,Start,43.0700,-89.4100
                middle,2,Middle,43.0700,-89.4000
                end,3,End,43.0700,-89.3900
                across,4,Across,43.0702,-89.3899
                other,5,Other,43.0699,-89.3900
                unused,6,Unused,43.0701,-89.4001
            """.trimIndent() + "\n",
            "trips.txt" to "trip_id,route_id,service_id,trip_headsign,direction_id\n" +
                "in,A,wk,East,0\nout,A,wk,West,1\nb,B,wk,South,0\n",
            "stop_times.txt" to """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type
                in,08:00:00,08:00:00,start,1,0,1
                in,08:05:00,08:05:00,middle,2,1,0
                in,08:10:00,08:10:00,end,3,1,0
                out,08:20:00,08:20:00,across,1,0,1
                out,08:30:00,08:30:00,start,2,1,0
                b,08:00:00,08:00:00,other,1,0,1
                b,08:30:00,08:30:00,start,2,1,0
            """.trimIndent() + "\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n" +
                "wk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun monday(schedule: Schedule, hour: Int, minute: Int): Instant =
        LocalDateTime.of(2026, 10, 5, hour, minute).atZone(schedule.timeZone).toInstant()

    @Test
    fun aStopNoTripCallsAtIsLeftOut(@TempDir dir: Path) {
        val schedule = feed(dir)
        assertFalse("unused" in schedule.stops)
        assertEquals(5, schedule.stops.size)
    }

    @Test
    fun departuresSkipVisitsWhereNobodyGetsOn(@TempDir dir: Path) {
        val schedule = feed(dir)
        val from = monday(schedule, 7, 0)
        val until = monday(schedule, 9, 0)
        assertEquals(listOf("in"), schedule.scheduledDepartures("start", from, until).map { it.tripId })
        assertTrue(schedule.scheduledDepartures("middle", from, until).isEmpty())
        assertEquals(listOf(true, false, false), schedule.stopTimes.getValue("in").map { it.boards })
        assertEquals(listOf(false, true, true), schedule.stopTimes.getValue("in").map { it.alights })
    }

    @Test
    fun aStopWhereNobodyEverGetsOnIsKnown(@TempDir dir: Path) {
        val schedule = feed(dir)
        assertTrue(schedule.isDropOffOnly("end"))
        assertTrue(schedule.isDropOffOnly("middle"))
        assertFalse(schedule.isDropOffOnly("start"))
        assertFalse(schedule.isDropOffOnly("across"))
        assertFalse(schedule.isDropOffOnly("no such stop"))
    }

    @Test
    fun theStopsNearbyWhereItsRoutesPickUpAreOffered(@TempDir dir: Path) {
        val schedule = feed(dir)
        // "across" boards route A; "other" is as near but only route B calls there.
        val nearby = schedule.boardingStops(near = "end")
        assertEquals(listOf("across"), nearby.map { it.stop.id })
        assertEquals(listOf("A"), nearby.first().routeIds)
        assertTrue(schedule.boardingStops(near = "end", withinMeters = 5.0).isEmpty())
    }

    @Test
    fun thePlannerNeitherBoardsNorAlightsWhereItMayNot(@TempDir dir: Path) {
        val schedule = feed(dir)
        fun point(id: String): PlanPoint {
            val stop = schedule.stops.getValue(id)
            return PlanPoint(name = stop.name, coordinate = Coordinate(stop.latitude, stop.longitude), stopId = id)
        }
        val options = PlanOptions(maxWalkMeters = 100.0, stopAccessMeters = 0.0)
        val planner = TripPlanner(schedule)
        // The bus calls at "middle" at 08:05 but takes nobody on there.
        val fromMiddle = planner.planDepartAt(point("middle"), point("end"), monday(schedule, 7, 55), options)
        assertTrue(fromMiddle.all { it.rides.isEmpty() })
        val fromStart = planner.planDepartAt(point("start"), point("end"), monday(schedule, 7, 55), options)
        assertEquals("in", fromStart.firstOrNull { it.rides.isNotEmpty() }?.rides?.first()?.tripId)
    }
}
