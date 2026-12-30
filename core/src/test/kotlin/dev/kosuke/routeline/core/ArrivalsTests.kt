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

class ArrivalsTests {
    private fun makeFeed(dir: Path): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nA,A,Route A,FF0000,FFFFFF,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\ns1,1,First,43.07,-89.40\ns2,2,Second,43.08,-89.39\n",
            "trips.txt" to "trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id\nt1,A,wk,East,0,shp1,b1\nt2,A,wk,East,0,shp1,b2\n",
            "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nt1,08:00:00,08:00:00,s1,1\nt1,08:10:00,08:10:00,s2,2\nt2,23:50:00,23:50:00,s1,1\nt2,24:20:00,24:20:00,s2,2\n",
            "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\nshp1,43.08,-89.39,2\nshp1,43.07,-89.40,1\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun monday(schedule: Schedule, h: Int, m: Int): Instant =
        LocalDateTime.of(2026, 10, 5, h, m).atZone(schedule.timeZone).toInstant()

    private fun vehicle(trip: String) = VehicleSample(
        entityId = "1", vehicleId = "v1", label = "", tripId = trip, routeId = "A",
        directionId = null, startDate = "", latitude = 43.07, longitude = -89.40,
        bearing = null, speed = null, timestamp = null, currentStopSequence = null, stopId = "",
    )

    private fun prediction(
        trip: String, stop: String, sequence: Int, at: Instant,
        skipped: Boolean = false, relationship: String = "SCHEDULED",
    ) = TripPrediction(
        entityId = "1", tripId = trip, routeId = "A", directionId = null,
        startDate = "", startTime = "", scheduleRelationship = relationship,
        vehicleId = "v1", timestamp = null, delay = null,
        stops = listOf(
            StopPrediction(
                stopId = stop, sequence = sequence, arrival = at, arrivalDelay = null,
                departure = null, departureDelay = null, skipped = skipped,
            ),
        ),
    )

    @Test
    fun timetableOnlyWhenNothingIsLive(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(),
        )
        assertEquals(listOf("t1", "t2"), result.map { it.tripId })
        assertEquals(Arrival.Status.SCHEDULED, result[0].status)
        assertEquals(monday(schedule, 8, 0), result[0].expected)
        assertNull(result[0].delay)
    }

    @Test
    fun lastStopOfATripIsNotListed(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s2", now = monday(schedule, 7, 50),
            predictions = emptyList(), vehicles = emptyList(),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun liveWhenBusAndPredictionExist(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val late = monday(schedule, 8, 4)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            predictions = listOf(prediction("t1", "s1", 1, late)), vehicles = listOf(vehicle("t1")),
        )
        assertEquals(Arrival.Status.LIVE, result[0].status)
        assertEquals(late, result[0].expected)
        assertEquals(240, result[0].delay)
        assertEquals(14, result[0].minutes(monday(schedule, 7, 50)))
    }

    @Test
    fun predictionWithoutBusStaysScheduled(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 4))), vehicles = emptyList(),
        )
        assertEquals(Arrival.Status.SCHEDULED, result[0].status)
        assertEquals(monday(schedule, 8, 0), result[0].expected)
    }

    @Test
    fun lateBusStillListedAfterItsTimetableTime(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 2),
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 5))), vehicles = listOf(vehicle("t1")),
        )
        assertEquals("t1", result.firstOrNull()?.tripId)
        assertEquals(300, result.firstOrNull()?.delay)
    }

    @Test
    fun busThatHasGoneIsDropped(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 10),
            windowSeconds = 20L * 3600L,
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 1))), vehicles = listOf(vehicle("t1")),
        )
        assertEquals(listOf("t2"), result.map { it.tripId })
    }

    @Test
    fun aTripNobodyHasSeenABusOnStaysForTwentyMinutes(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 5),
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(),
        )
        assertEquals(listOf("t1", "t2"), result.map { it.tripId })
        assertTrue(result[0].isUnconfirmed(monday(schedule, 8, 5)))
        assertFalse(result[1].isUnconfirmed(monday(schedule, 8, 5)))

        val nearly = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 19),
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(),
        )
        assertEquals(listOf("t1", "t2"), nearly.map { it.tripId })

        val later = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 21),
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(),
        )
        assertEquals(listOf("t2"), later.map { it.tripId })
    }

    @Test
    fun earlierDeparturesAreKeptWhenAskedFor(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val now = monday(schedule, 8, 30)
        val normal = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = now,
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(),
        )
        assertEquals(listOf("t2"), normal.map { it.tripId })

        val withEarlier = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = now,
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(), earlierSeconds = 3600L,
        )
        assertEquals(listOf("t1", "t2"), withEarlier.map { it.tripId })
        assertTrue(withEarlier[0].hasGone(now))
        assertFalse(withEarlier[1].hasGone(now))

        val tooShort = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = now,
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(), earlierSeconds = 600L,
        )
        assertEquals(listOf("t2"), tooShort.map { it.tripId })
    }

    @Test
    fun earlierDeparturesDoNotUseUpTheLimit(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val now = monday(schedule, 8, 30)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = now,
            windowSeconds = 20L * 3600L, predictions = emptyList(), vehicles = emptyList(), limit = 1, earlierSeconds = 3600L,
        )
        assertEquals(listOf("t1", "t2"), result.map { it.tripId })
    }

    @Test
    fun aBusThatTurnsUpVeryLateComesBackAsLive(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val now = monday(schedule, 8, 25)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = now,
            windowSeconds = 20L * 3600L,
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 27))), vehicles = listOf(vehicle("t1")),
        )
        assertEquals("t1", result.firstOrNull()?.tripId)
        assertEquals(Arrival.Status.LIVE, result.firstOrNull()?.status)
        assertEquals(false, result.firstOrNull()?.hasGone(now))
    }

    @Test
    fun aTripIsNotUnconfirmedBeforeItsTimeOrWhileABusReportsIt(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val early = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            predictions = emptyList(), vehicles = emptyList(),
        )
        assertFalse(early[0].isUnconfirmed(monday(schedule, 7, 50)))

        val tracked = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 3),
            predictions = emptyList(), vehicles = listOf(vehicle("t1")),
        )
        assertTrue(tracked.isEmpty())
    }

    @Test
    fun aCancelledTripIsNotKeptAsUnconfirmed(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 8, 5),
            windowSeconds = 20L * 3600L,
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 0), relationship = "CANCELED")),
            vehicles = emptyList(),
        )
        assertEquals(listOf("t2"), result.map { it.tripId })
    }

    @Test
    fun skippedStopIsNotListed(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            windowSeconds = 20L * 3600L,
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 0), skipped = true)),
            vehicles = listOf(vehicle("t1")),
        )
        assertEquals(listOf("t2"), result.map { it.tripId })
    }

    @Test
    fun theBoardListsABusThatWillSkipTheStopAtItsTimetableTime(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val board = StopBoard.build(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            windowSeconds = 20L * 3600L, earlierSeconds = 0L,
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 4), skipped = true)),
            vehicles = listOf(vehicle("t1")),
        )
        assertEquals(listOf("t1", "t2"), board.arrivals.map { it.tripId })
        val skipped = board.arrivals.first()
        assertTrue(skipped.skipped)
        assertNull(skipped.predicted)
        assertEquals(monday(schedule, 8, 0), skipped.expected)
    }

    @Test
    fun aBusThatWillNotComeIsNotCountedAsComing(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        // Only t1 falls inside the window, and it is cancelled or skips the stop: the board says when service resumes.
        for (update in listOf(
            prediction("t1", "s1", 1, monday(schedule, 8, 0), relationship = "DELETED"),
            prediction("t1", "s1", 1, monday(schedule, 8, 0), skipped = true),
        )) {
            val board = StopBoard.build(
                schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
                windowSeconds = 3600L, earlierSeconds = 0L, predictions = listOf(update), vehicles = emptyList(),
            )
            assertTrue(board.isLater)
            assertTrue("t2" in board.arrivals.map { it.tripId })
        }
    }

    @Test
    fun aDeletedTripIsCancelled(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            windowSeconds = 3600L,
            predictions = listOf(prediction("t1", "s1", 1, monday(schedule, 8, 0), relationship = "DELETED")),
            vehicles = emptyList(),
        )
        assertTrue(result.single().cancelled)
    }

    @Test
    fun theTripsStopListMarksAStopTheBusWillSkip(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val update = prediction("t1", "s2", 2, monday(schedule, 8, 12), skipped = true)
        val stops = Arrivals.tripStops(schedule, "t1", monday(schedule, 7, 50), update)
        assertEquals(listOf("s1", "s2"), stops.map { it.stopId })
        assertEquals(listOf(false, true), stops.map { it.skipped })
        assertNull(stops[1].predicted)
        val remaining = Arrivals.remainingStops(schedule, "t1", monday(schedule, 7, 50), update)
        assertEquals(listOf("s1"), remaining.map { it.stopId })
    }

    @Test
    fun windowLimitsHowFarAheadWeLook(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = Arrivals.upcoming(
            schedule = schedule, stopId = "s1", now = monday(schedule, 7, 50),
            windowSeconds = 600L, predictions = emptyList(), vehicles = emptyList(),
        )
        assertEquals(listOf("t1"), result.map { it.tripId })
    }

    @Test
    fun remainingStopsUseThePredictionWhereThereIsOne(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val predicted = monday(schedule, 8, 12)
        val stops = Arrivals.remainingStops(
            schedule = schedule, tripId = "t1", now = monday(schedule, 8, 1),
            prediction = prediction("t1", "s2", 2, predicted),
        )
        assertEquals(listOf("s2"), stops.map { it.stopId })
        assertEquals(monday(schedule, 8, 10), stops[0].scheduled)
        assertEquals(predicted, stops[0].expected)
    }

    @Test
    fun tripStopsListEveryStopAndMarkThosePassed(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val stops = Arrivals.tripStops(schedule = schedule, tripId = "t1", now = monday(schedule, 8, 1), prediction = null)
        assertEquals(listOf("s1", "s2"), stops.map { it.stopId })
        assertEquals(listOf(true, false), stops.map { it.passed })
    }

    @Test
    fun theBusSaysWhichStopsItHasPassed(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val stops = Arrivals.tripStops(
            schedule = schedule, tripId = "t1", now = monday(schedule, 8, 20), prediction = null, currentSequence = 1,
        )
        assertEquals(listOf(false, false), stops.map { it.passed })
        val later = Arrivals.tripStops(
            schedule = schedule, tripId = "t1", now = monday(schedule, 8, 20), prediction = null, currentSequence = 2,
        )
        assertEquals(listOf(true, false), later.map { it.passed })
    }

    @Test
    fun aTripOfAnotherDayCanBeListedByItsServiceDate(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val stops = Arrivals.tripStops(
            schedule = schedule, tripId = "t1", now = monday(schedule, 8, 1), prediction = null,
            serviceDate = ServiceDate(20_261_005),
        )
        assertEquals(monday(schedule, 8, 0), stops.firstOrNull()?.scheduled)
    }

    @Test
    fun serviceDateOfAPastMidnightTripIsThePreviousDay(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val tuesdayAfterMidnight = LocalDateTime.of(2026, 10, 6, 0, 10).atZone(schedule.timeZone).toInstant()
        assertEquals(ServiceDate(20_261_005), schedule.serviceDate("t2", tuesdayAfterMidnight))
    }

    @Test
    fun twentyFourHourWindowDoesNotAttachTodaysLiveDataToTomorrowsTrip(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val now = monday(schedule, 7, 50)
        val todayLate = monday(schedule, 8, 6)
        val result = Arrivals.upcoming(
            schedule = schedule,
            stopId = "s1",
            now = now,
            windowSeconds = 26L * 3_600L,
            predictions = listOf(prediction("t1", "s1", 1, todayLate).copy(startDate = "20261005")),
            vehicles = listOf(vehicle("t1").copy(startDate = "20261005")),
            limit = 40,
        )
        val t1s = result.filter { it.tripId == "t1" }
        assertEquals(2, t1s.size)
        assertEquals(Arrival.Status.LIVE, t1s[0].status)
        assertEquals(ServiceDate(20_261_005), t1s[0].serviceDate)
        assertEquals(Arrival.Status.SCHEDULED, t1s[1].status)
        assertEquals(ServiceDate(20_261_006), t1s[1].serviceDate)
        assertNull(t1s[1].predicted)
        assertNull(t1s[1].vehicle)
    }

    @Test
    fun aBoardShowsWhatIsComingWithinItsWindow(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val board = StopBoard.build(
            schedule, "s1", monday(schedule, 7, 50), StopBoard.DEFAULT_WINDOW_SECONDS, 0L, emptyList(), emptyList(),
        )
        assertEquals(listOf("t1"), board.arrivals.map { it.tripId })
        assertFalse(board.isLater)
    }

    @Test
    fun aBoardWithNothingComingShowsWhenServiceResumes(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val board = StopBoard.build(
            schedule, "s1", monday(schedule, 12, 0), StopBoard.DEFAULT_WINDOW_SECONDS, 0L, emptyList(), emptyList(),
        )
        assertEquals("t2", board.arrivals.first().tripId)
        assertTrue(board.isLater)
    }

    @Test
    fun aBoardReachesAnHourFurtherBackAndThreeHoursFurtherOnAtATime() {
        assertEquals(3600L, StopBoard.earlier(0L))
        assertEquals(StopBoard.LONGEST_EARLIER_SECONDS, StopBoard.earlier(StopBoard.LONGEST_EARLIER_SECONDS))
        assertEquals(6L * 3600L, StopBoard.later(StopBoard.DEFAULT_WINDOW_SECONDS))
        assertEquals(StopBoard.LONGEST_WINDOW_SECONDS, StopBoard.later(StopBoard.LONGEST_WINDOW_SECONDS))
        assertEquals(40, StopBoard.rowLimit(StopBoard.DEFAULT_WINDOW_SECONDS))
        assertEquals(80, StopBoard.rowLimit(6L * 3600L))
    }
}
