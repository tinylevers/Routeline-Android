package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class DaylightSavingTests {
    private val chicago: ZoneId = ZoneId.of("America/Chicago")

    private fun utc(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Instant =
        LocalDateTime.of(y, m, d, h, min).toInstant(ZoneOffset.UTC)

    private fun schedule(dir: Path, first: String, second: String, saturday: Boolean = false): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nR,R,Line,FF0000,FFFFFF,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\ns0,0,Stop 0,43.0,-89.40\ns1,1,Stop 1,43.0,-89.38\n",
            "trips.txt" to "trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id\nt,R,sun,East,0,sh,b\n",
            "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nt,$first,$first,s0,1\nt,$second,$second,s1,2\n",
            "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\nsh,43.0,-89.40,1\nsh,43.0,-89.38,2\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nsun,0,0,0,0,0,${if (saturday) 1 else 0},1,20260101,20271231\n",
        )
        for ((name, text) in files) {
            Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        }
        return Schedule.loadDirectory(dir)
    }

    @Test
    fun anOrdinaryDayStartsAtMidnight() {
        assertEquals(utc(2026, 10, 31, 5), ServiceDate(20_261_031).timeOrigin(chicago)) // 00:00 CDT
        assertEquals(ServiceDate(20_261_031).midnight(chicago), ServiceDate(20_261_031).timeOrigin(chicago))
        assertEquals(utc(2026, 11, 2, 6), ServiceDate(20_261_102).timeOrigin(chicago)) // 00:00 CST
        assertEquals(ServiceDate(20_261_102).midnight(chicago), ServiceDate(20_261_102).timeOrigin(chicago))
    }

    @Test
    fun theDayTheClocksGoBackStartsAnHourAfterMidnight() {
        // 2026-11-01: wall clock goes from 02:00 CDT back to 01:00 CST.
        val origin = ServiceDate(20_261_101).timeOrigin(chicago)
        assertEquals(utc(2026, 11, 1, 6), origin) // 00:00 CST = 01:00 CDT on the wall
        assertEquals(3_600L, Duration.between(ServiceDate(20_261_101).midnight(chicago), origin).seconds)
    }

    @Test
    fun theDayTheClocksGoForwardStartsAnHourBeforeMidnight() {
        // 2027-03-14: wall clock goes from 02:00 CST forward to 03:00 CDT.
        val origin = ServiceDate(20_270_314).timeOrigin(chicago)
        assertEquals(utc(2027, 3, 14, 5), origin) // 23:00 CST of the 13th
        assertEquals(-3_600L, Duration.between(ServiceDate(20_270_314).midnight(chicago), origin).seconds)
    }

    @Test
    fun aTimetableTimeOnTheDayTheClocksGoBackIsTheWallClockTime(@TempDir tempDir: Path) {
        val sched = schedule(tempDir, first = "14:00:00", second = "14:10:00")
        // 14:10 on the wall (CST, UTC-6) is 20:10 UTC.
        assertEquals(utc(2026, 11, 1, 20, 10), sched.scheduledArrival("t", 2, ServiceDate(20_261_101)))

        val departures = sched.scheduledDepartures("s0", utc(2026, 11, 1, 19), utc(2026, 11, 1, 22))
        assertEquals(listOf(utc(2026, 11, 1, 20)), departures.map { it.time }) // 14:00 CST, not 13:00
    }

    @Test
    fun aBusAtItsTimetableTimeIsNotAnHourLate(@TempDir tempDir: Path) {
        val sched = schedule(tempDir, first = "14:00:00", second = "14:10:00")
        val scheduled = sched.scheduledArrival("t", 2, ServiceDate(20_261_101))!!
        val prediction = TripPrediction(
            entityId = "1",
            tripId = "t",
            routeId = "R",
            directionId = null,
            startDate = "",
            startTime = "",
            scheduleRelationship = "SCHEDULED",
            vehicleId = "1",
            timestamp = null,
            delay = null,
            stops = listOf(
                StopPrediction(
                    stopId = "s1",
                    sequence = 2,
                    arrival = scheduled.plusSeconds(120),
                    arrivalDelay = null,
                    departure = null,
                    departureDelay = null,
                    skipped = false,
                ),
            ),
        )
        val vehicle = VehicleSample(
            entityId = "1",
            vehicleId = "1",
            label = "",
            tripId = "t",
            routeId = "R",
            directionId = null,
            startDate = "",
            latitude = 43.0,
            longitude = -89.39,
            bearing = null,
            speed = null,
            timestamp = null,
            currentStopSequence = null,
            stopId = "",
        )
        val now = utc(2026, 11, 1, 20, 5) // 14:05 on the wall
        val delay = ServiceStatusBuilder.delay(vehicle, prediction, sched, now)
        assertEquals(120.0, delay)
    }

    @Test
    fun theBoardListsTheTripAtItsWallClockTimeToo(@TempDir tempDir: Path) {
        val sched = schedule(tempDir, first = "14:00:00", second = "14:10:00")
        val now = utc(2026, 11, 1, 19, 55) // 13:55 on the wall
        val list = Arrivals.upcoming(
            schedule = sched,
            stopId = "s0",
            now = now,
            predictions = emptyList(),
            vehicles = emptyList(),
        )
        assertEquals(listOf(utc(2026, 11, 1, 20)), list.map { it.scheduled })
        assertEquals(5, list.first().minutes(now))
    }

    @Test
    fun aTimetableTimeOnTheDayTheClocksGoForwardIsTheWallClockTime(@TempDir tempDir: Path) {
        val sched = schedule(tempDir, first = "08:00:00", second = "08:10:00")
        // 2027-03-14 08:10 on the wall is CDT (UTC-5): 13:10 UTC.
        assertEquals(utc(2027, 3, 14, 13, 10), sched.scheduledArrival("t", 2, ServiceDate(20_270_314)))
    }

    @Test
    fun aTimePastMidnightIsTheWallClockTimeOfTheNextMorning(@TempDir tempDir: Path) {
        val sched = schedule(tempDir, first = "24:50:00", second = "25:10:00", saturday = true)
        // Saturday 2027-03-13, before the clocks go forward at 02:00: 01:10 CST (UTC-6).
        assertEquals(utc(2027, 3, 14, 7, 10), sched.scheduledArrival("t", 2, ServiceDate(20_270_313)))
        // Sunday 2027-03-14 itself: the next morning's 01:10 is CDT (UTC-5).
        assertEquals(utc(2027, 3, 15, 6, 10), sched.scheduledArrival("t", 2, ServiceDate(20_270_314)))
        // Sunday 2026-11-01, the day the clocks go back: the next morning's 01:10 is CST (UTC-6).
        assertEquals(utc(2026, 11, 2, 7, 10), sched.scheduledArrival("t", 2, ServiceDate(20_261_101)))
    }

    @Test
    fun aTripBeforeOneOClockOnTheDayTheClocksGoForwardIsFoundTheEveningBefore(@TempDir tempDir: Path) {
        val sched = schedule(tempDir, first = "00:30:00", second = "00:40:00")
        val moment = utc(2027, 3, 14, 5, 35) // 23:35 CST on Saturday the 13th
        val departures = sched.scheduledDepartures("s0", utc(2027, 3, 14, 5), utc(2027, 3, 14, 5, 59))
        assertEquals(listOf(utc(2027, 3, 14, 5, 30)), departures.map { it.time })
        assertEquals(listOf(20_270_314), sched.scheduledTrips(moment).map { it.serviceDate.value })
        assertEquals(20_270_314, sched.serviceDate("t", moment)?.value)
    }

    @Test
    fun todayIsTheDateOnTheWall() {
        assertEquals(20_270_313, ServiceDate.from(utc(2027, 3, 14, 5, 30), chicago).value) // 23:30 CST on Saturday
        assertEquals(DayType.WEEKEND, DayType.from(ServiceDate.from(utc(2027, 3, 14, 5, 30), chicago), chicago))
        assertEquals(DayType.WEEKDAY, DayType.from(ServiceDate.from(utc(2027, 3, 13, 5, 30), chicago), chicago)) // Friday
        assertEquals(20_270_314, ServiceDate.from(utc(2027, 3, 14, 8, 0), chicago).value) // 03:00 CDT, just after jump
        assertEquals(DayType.WEEKEND, DayType.from(ServiceDate.from(utc(2027, 3, 14, 8, 0), chicago), chicago))
        assertEquals(20_261_101, ServiceDate.from(utc(2026, 11, 1, 6, 30), chicago).value) // 01:30 CDT (first)
        assertEquals(20_261_101, ServiceDate.from(utc(2026, 11, 1, 7, 30), chicago).value) // 01:30 CST (second)
        assertEquals(20_261_101, ServiceDate.from(utc(2026, 11, 2, 5, 59), chicago).value) // 23:59 CST
    }

    @Test
    fun datesStepByOneAcrossBothChanges() {
        fun run(from: Int): List<Int> {
            var date = ServiceDate(from)
            val values = mutableListOf(date.value)
            repeat(4) {
                date = date.adding(1, chicago)
                values.add(date.value)
            }
            return values
        }
        assertEquals(listOf(20_270_312, 20_270_313, 20_270_314, 20_270_315, 20_270_316), run(20_270_312))
        assertEquals(listOf(20_261_030, 20_261_031, 20_261_101, 20_261_102, 20_261_103), run(20_261_030))
        assertEquals(20_270_313, ServiceDate(20_270_315).adding(-2, chicago).value)
        assertEquals(20_261_031, ServiceDate(20_261_102).adding(-2, chicago).value)
    }

    @Test
    fun compassResolvesCardinalDirections() {
        assertNull(Compass.bound(null))
        assertEquals("Northbound", Compass.bound(0))
        assertEquals("Northbound", Compass.bound(359))
        assertEquals("Eastbound", Compass.bound(90))
        assertEquals("Southbound", Compass.bound(180))
        assertEquals("Westbound", Compass.bound(270))
        assertEquals("Westbound", Compass.bound(-90))
    }
}
