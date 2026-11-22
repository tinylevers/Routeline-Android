package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime

class ServiceOutlookTests {
    private fun makePlannerFeed(dir: Path): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nR1,1,One,FF0000,FFFFFF,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\nA,1,Alpha,43.0,-89.4\nB,2,Bravo,43.0,-89.39\nC,3,Charlie,43.0,-89.38\n",
            "trips.txt" to """
                trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id
                r1a,R1,wk,To R1,0,s1,b1
                r1b,R1,wk,To R1,0,s1,b2
            """.trimIndent() + "\n",
            "stop_times.txt" to """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence
                r1a,08:00:00,08:00:00,A,1
                r1a,08:05:00,08:05:00,B,2
                r1a,08:10:00,08:10:00,C,3
                r1b,09:00:00,09:00:00,A,1
                r1b,09:05:00,09:05:00,B,2
                r1b,09:10:00,09:10:00,C,3
            """.trimIndent() + "\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun at(schedule: Schedule, day: Int, hour: Int, minute: Int): Instant =
        LocalDateTime.of(2026, 10, day, hour, minute).atZone(schedule.timeZone).toInstant()

    @Test
    fun aWeekdayRouteBeforeItsFirstTrip(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        // 2026-10-05 is a Monday. Route R1 leaves A at 08:00 and 09:00.
        val outlook = schedule.outlook(routeId = "R1", directionId = null, at = at(schedule, 5, 7, 0))
        assertEquals(ServiceOutlook.Today.Runs(at(schedule, 5, 8, 0), at(schedule, 5, 9, 0), 2), outlook.today)
        assertEquals(at(schedule, 5, 8, 0), outlook.nextStart)
        assertFalse(outlook.onRoadNow)
        assertTrue(outlook.isInfrequent)
    }

    @Test
    fun aTripOnTheRoad(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val outlook = schedule.outlook(routeId = "R1", directionId = 0, at = at(schedule, 5, 8, 5))
        assertTrue(outlook.onRoadNow)
        assertEquals(at(schedule, 5, 9, 0), outlook.nextStart)
    }

    @Test
    fun notRunningOnASaturdayPointsToTheNextWorkingDay(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        // 2026-10-10 is a Saturday: nothing today, next trip is Monday morning.
        val outlook = schedule.outlook(routeId = "R1", directionId = null, at = at(schedule, 10, 12, 0))
        assertEquals(ServiceOutlook.Today.None, outlook.today)
        assertEquals(at(schedule, 12, 8, 0), outlook.nextStart)
        assertFalse(outlook.onRoadNow)
        assertFalse(outlook.isInfrequent)
    }

    @Test
    fun theOtherDirectionAndUnknownRoutesHaveNothing(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        assertNull(schedule.outlook(routeId = "R1", directionId = 1, at = at(schedule, 5, 7, 0)).nextStart)
        assertEquals(ServiceOutlook.Today.None, schedule.outlook(routeId = "NOPE", directionId = null, at = at(schedule, 5, 7, 0)).today)
    }

    @Test
    fun afterTheLastTripTheNextOneIsTomorrow(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val outlook = schedule.outlook(routeId = "R1", directionId = null, at = at(schedule, 5, 20, 0))
        assertEquals(at(schedule, 6, 8, 0), outlook.nextStart)
    }
}
