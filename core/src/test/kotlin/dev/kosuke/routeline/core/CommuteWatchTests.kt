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
import java.time.ZoneId

class CommuteWatchTests {
    private val morning = WatchRule(
        id = "r1",
        stopId = "s1",
        days = listOf(0, 1, 2, 3, 4),
        startMinute = 7 * 60 + 30,
        endMinute = 8 * 60 + 30,
    )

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

    /** 2026-10-05 is a Monday; the one trip calling at s1 in the morning (t1, route A) leaves at 08:00. */
    private fun at(schedule: Schedule, h: Int, m: Int, day: Int = 5): Instant =
        LocalDateTime.of(2026, 10, day, h, m).atZone(schedule.timeZone).toInstant()

    private fun bus(trip: String = "t1") = VehicleSample(
        entityId = "1",
        vehicleId = "v1",
        label = "",
        tripId = trip,
        routeId = "A",
        directionId = null,
        startDate = "",
        latitude = 43.07,
        longitude = -89.40,
        bearing = null,
        speed = null,
        timestamp = null,
        currentStopSequence = null,
        stopId = "",
    )

    private fun prediction(at: Instant, relationship: String = "SCHEDULED") = TripPrediction(
        entityId = "1",
        tripId = "t1",
        routeId = "A",
        directionId = null,
        startDate = "",
        startTime = "",
        scheduleRelationship = relationship,
        vehicleId = "v1",
        timestamp = null,
        delay = null,
        stops = listOf(
            StopPrediction(
                stopId = "s1",
                sequence = 1,
                arrival = at,
                arrivalDelay = null,
                departure = null,
                departureDelay = null,
                skipped = false,
            ),
        ),
    )

    private fun notices(
        schedule: Schedule,
        rules: List<WatchRule> = listOf(morning),
        now: Instant,
        predictions: List<TripPrediction>,
        vehicles: List<VehicleSample> = listOf(bus()),
    ): List<WatchNotice> = CommuteWatch.notices(
        rules = rules,
        schedule = schedule,
        predictions = predictions,
        vehicles = vehicles,
        now = now,
        lateAfter = 5.0 * 60.0,
        earlyAfter = 2.0 * 60.0,
        kinds = setOf(WatchNotice.Kind.LATE, WatchNotice.Kind.EARLY, WatchNotice.Kind.CANCELLED),
    )

    // --- The rule ---

    @Test
    fun aRuleCoversTheBusesOfItsDaysAndHours(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val zone = schedule.timeZone
        assertTrue(morning.covers(at(schedule, 8, 0), zone)) // Monday 08:00
        assertFalse(morning.covers(at(schedule, 9, 0), zone)) // after hours
        assertFalse(morning.covers(at(schedule, 8, 0, day = 10), zone)) // Saturday
        assertTrue(WatchRule(stopId = "s1", days = listOf(5), startMinute = 0, endMinute = 1439).covers(at(schedule, 8, 0, day = 10), zone))
        assertTrue(WatchRule(stopId = "s1", days = listOf(6), startMinute = 0, endMinute = 1439).covers(at(schedule, 8, 0, day = 11), zone))
    }

    @Test
    fun aRuleOpensHalfAnHourBeforeItsFirstBusAndStaysOpenForTheLastOneRunningLate(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val zone = schedule.timeZone
        assertFalse(morning.isOpen(at(schedule, 6, 59), zone))
        assertTrue(morning.isOpen(at(schedule, 7, 0), zone))
        assertTrue(morning.isOpen(at(schedule, 8, 50), zone))
        assertFalse(morning.isOpen(at(schedule, 8, 51), zone))
        assertFalse(morning.isOpen(at(schedule, 8, 0, day = 10), zone))
    }

    @Test
    fun theNextOpeningSkipsTheDaysTheRiderDoesNotRide(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val zone = schedule.timeZone
        // Friday 2026-10-09 evening -> Monday 2026-10-12 at 07:00
        assertEquals(at(schedule, 7, 0, day = 12), morning.nextOpening(at(schedule, 18, 0, day = 9), zone))
        // Monday 05:00 -> same morning 07:00
        assertEquals(at(schedule, 7, 0), morning.nextOpening(at(schedule, 5, 0), zone))
        assertNull(WatchRule(stopId = "s1", days = emptyList(), enabled = true).nextOpening(at(schedule, 5, 0), zone))
        assertNull(morning.copy(enabled = false).nextOpening(at(schedule, 5, 0), zone))
    }

    @Test
    fun nextOpeningKeepsItsClockTimeAcrossDaylightSavingChanges() {
        val zone = ZoneId.of("America/Chicago")
        val everyDay = WatchRule(stopId = "s1", days = (0..6).toList(), startMinute = 7 * 60 + 30, endMinute = 9 * 60)
        fun local(month: Int, day: Int, hour: Int) =
            LocalDateTime.of(2027, month, day, hour, 0).atZone(zone).toInstant()

        // Clocks go forward on 2027-03-14 and back on 2027-11-07.
        assertEquals(local(3, 14, 7), everyDay.nextOpening(local(3, 13, 20), zone))
        assertEquals(local(11, 7, 7), everyDay.nextOpening(local(11, 6, 20), zone))
    }

    // --- What is worth telling ---

    @Test
    fun aLateBusOfTheRuleIsTold(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = notices(schedule, now = at(schedule, 7, 45), predictions = listOf(prediction(at(schedule, 8, 7))))
        assertEquals(1, result.size)
        val notice = result.first()
        assertEquals(WatchNotice.Kind.LATE, notice.kind)
        assertEquals(7, notice.minutes)
        assertEquals("A", notice.routeId)
        assertEquals("s1", notice.stopId)
        assertEquals(at(schedule, 8, 0), notice.scheduled)
        assertEquals(at(schedule, 8, 7), notice.expected)
        assertTrue(notice.id.startsWith("r1|"))
    }

    @Test
    fun anEarlyBusAndACancelledOneAreToldToo(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val early = notices(schedule, now = at(schedule, 7, 45), predictions = listOf(prediction(at(schedule, 7, 57)))).first()
        assertEquals(WatchNotice.Kind.EARLY, early.kind)
        assertEquals(-3, early.minutes)

        val cancelled = notices(
            schedule,
            now = at(schedule, 7, 45),
            predictions = listOf(prediction(at(schedule, 8, 0), relationship = "CANCELED")),
        ).first()
        assertEquals(WatchNotice.Kind.CANCELLED, cancelled.kind)
        assertEquals(0, cancelled.minutes)
    }

    @Test
    fun aBusThatIsNotOffEnoughIsNotMentioned(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        assertTrue(notices(schedule, now = at(schedule, 7, 45), predictions = listOf(prediction(at(schedule, 8, 3)))).isEmpty())
        assertTrue(notices(schedule, now = at(schedule, 7, 45), predictions = listOf(prediction(at(schedule, 7, 59)))).isEmpty())
    }

    @Test
    fun nothingIsSaidWhenThereIsNothingLive(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        assertTrue(notices(schedule, now = at(schedule, 7, 45), predictions = listOf(prediction(at(schedule, 8, 7))), vehicles = emptyList()).isEmpty())
        assertTrue(notices(schedule, now = at(schedule, 7, 45), predictions = emptyList(), vehicles = listOf(bus())).isEmpty())
    }

    @Test
    fun onlyTheRulesBusesInTheRulesHoursAreToldAbout(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val late = listOf(prediction(at(schedule, 8, 7)))
        assertTrue(notices(schedule, rules = listOf(WatchRule(id = "x", stopId = "s1", startMinute = 6 * 60, endMinute = 7 * 60)), now = at(schedule, 6, 40), predictions = late).isEmpty())
        assertTrue(notices(schedule, rules = listOf(WatchRule(id = "x", stopId = "s1", routeIds = listOf("B"))), now = at(schedule, 7, 45), predictions = late).isEmpty())
        assertEquals(1, notices(schedule, rules = listOf(WatchRule(id = "x", stopId = "s1", routeIds = listOf("A"))), now = at(schedule, 7, 45), predictions = late).size)
        assertTrue(notices(schedule, rules = listOf(WatchRule(id = "x", stopId = "s2")), now = at(schedule, 7, 45), predictions = late).isEmpty())
        assertTrue(notices(schedule, rules = listOf(morning), now = at(schedule, 7, 45, day = 10), predictions = late).isEmpty())
    }

    @Test
    fun nothingIsToldBeforeTheRuleOpensOrAfterItCloses(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val late = listOf(prediction(at(schedule, 8, 7)))
        assertTrue(notices(schedule, now = at(schedule, 6, 30), predictions = late).isEmpty())
        assertTrue(notices(schedule, now = at(schedule, 9, 30), predictions = late).isEmpty())
    }

    @Test
    fun aDisabledRuleSaysNothing(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        assertTrue(notices(schedule, rules = listOf(morning.copy(enabled = false)), now = at(schedule, 7, 45), predictions = listOf(prediction(at(schedule, 8, 7)))).isEmpty())
    }

    @Test
    fun theKindsTheRiderTurnedOffAreLeftOut(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val result = CommuteWatch.notices(
            rules = listOf(morning),
            schedule = schedule,
            predictions = listOf(prediction(at(schedule, 8, 7))),
            vehicles = listOf(bus()),
            now = at(schedule, 7, 45),
            lateAfter = 5.0 * 60.0,
            earlyAfter = 2.0 * 60.0,
            kinds = setOf(WatchNotice.Kind.EARLY, WatchNotice.Kind.CANCELLED),
        )
        assertTrue(result.isEmpty())
    }

    // --- What to show ---

    private fun notice(
        schedule: Schedule,
        id: String,
        minutes: Int,
        kind: WatchNotice.Kind = WatchNotice.Kind.LATE,
        minute: Int = 0,
    ): WatchNotice {
        val scheduled = at(schedule, 8, minute)
        return WatchNotice(
            id = id,
            ruleId = "r1",
            stopId = "s1",
            routeId = "A",
            headsign = "2-EPIC CAMPUS",
            kind = kind,
            scheduled = scheduled,
            expected = scheduled.plusSeconds(minutes.toLong() * 60L),
            minutes = minutes,
        )
    }

    @Test
    fun noticePatternNumberAndDestinationParseCorrectly(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val withPattern = notice(schedule, "a", minutes = 7)
        assertEquals("2", withPattern.patternNumber)
        assertEquals("EPIC CAMPUS", withPattern.destination)

        val plain = withPattern.copy(headsign = "East")
        assertEquals("", plain.patternNumber)
        assertEquals("East", plain.destination)
    }

    @Test
    fun aNewNoticeIsShownOnceAndThenLeftAlone(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val first = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 7)), emptyMap(), at(schedule, 7, 45))
        assertEquals(listOf("a"), first.plan.post.map { it.id })
        assertTrue(first.plan.refresh.isEmpty() && first.plan.remove.isEmpty())

        val again = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 7)), first.delivered, at(schedule, 7, 46))
        assertEquals(WatchPlan(), again.plan)
    }

    @Test
    fun aNoticeThatChangedIsReplacedQuietlyNotShownAgain(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val first = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 7)), emptyMap(), at(schedule, 7, 45))
        val smallShift = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 8)), first.delivered, at(schedule, 7, 46))
        assertEquals(WatchPlan(), smallShift.plan)

        val bigShift = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 10)), first.delivered, at(schedule, 7, 47))
        assertTrue(bigShift.plan.post.isEmpty())
        assertEquals(listOf(10), bigShift.plan.refresh.map { it.minutes })

        val cancelled = CommuteWatch.plan(
            listOf(notice(schedule, "a", minutes = 0, kind = WatchNotice.Kind.CANCELLED)),
            first.delivered,
            at(schedule, 7, 47),
        )
        assertEquals(listOf(WatchNotice.Kind.CANCELLED), cancelled.plan.refresh.map { it.kind })
    }

    @Test
    fun aNoticeThatIsNoLongerTrueIsTakenAway(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val first = CommuteWatch.plan(
            listOf(notice(schedule, "a", minutes = 7), notice(schedule, "b", minutes = 6, minute = 10)),
            emptyMap(),
            at(schedule, 7, 45),
        )
        val later = CommuteWatch.plan(
            listOf(notice(schedule, "b", minutes = 6, minute = 10)),
            first.delivered,
            at(schedule, 7, 55),
        )
        assertEquals(listOf("a"), later.plan.remove)
        assertEquals(listOf("b"), later.delivered.keys.sorted())
    }

    @Test
    fun openingTheAppAfterAWhileNeverShowsAPileOfNotices(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val many = (0 until 5).map { notice(schedule, "n$it", minutes = 9, minute = it * 5) }
        val first = CommuteWatch.plan(many, emptyMap(), at(schedule, 7, 45))
        assertEquals(listOf("n0", "n1", "n2"), first.plan.post.map { it.id })

        val next = CommuteWatch.plan(many.drop(1), first.delivered, at(schedule, 7, 50))
        assertEquals(listOf("n0"), next.plan.remove)
        assertEquals(listOf("n3"), next.plan.post.map { it.id })
    }

    @Test
    fun theRecordOfWhatWasShownIsForgottenAfterAWhile(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val first = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 7)), emptyMap(), at(schedule, 7, 45))
        val muchLater = CommuteWatch.plan(emptyList(), first.delivered, at(schedule, 7, 45).plusSeconds(7L * 3600L))
        assertTrue(muchLater.delivered.isEmpty())
    }

    @Test
    fun deliveredNoticeLedgerRoundTripsThroughJson(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val first = CommuteWatch.plan(listOf(notice(schedule, "a", minutes = 7)), emptyMap(), at(schedule, 7, 45))
        val encoded = CommuteWatch.encodeDeliveredJson(first.delivered)
        val decoded = CommuteWatch.decodeDeliveredJson(encoded)
        assertEquals(first.delivered, decoded)
    }

    @Test
    fun watchRuleIsOpenAndNextOpeningWorkAcrossMidnight(@TempDir dir: Path) {
        val schedule = makeFeed(dir)
        val zone = schedule.timeZone
        // Late-night Monday rule ending 23:55 -> stays open until Tuesday 00:15 (20 min grace).
        val lateNight = WatchRule(id = "ln", stopId = "s1", days = listOf(0), startMinute = 23 * 60, endMinute = 23 * 60 + 55)
        assertTrue(lateNight.isOpen(at(schedule, 0, 10, day = 6), zone))
        assertFalse(lateNight.isOpen(at(schedule, 0, 16, day = 6), zone))

        // Early-morning Tuesday rule starting 00:10 -> opens Monday 23:40 (30 min look-ahead).
        val afterMidnight = WatchRule(id = "am", stopId = "s1", days = listOf(1), startMinute = 10, endMinute = 60)
        assertTrue(afterMidnight.isOpen(at(schedule, 23, 45, day = 5), zone))
        assertFalse(afterMidnight.isOpen(at(schedule, 23, 39, day = 5), zone))
        assertEquals(at(schedule, 23, 40, day = 5), afterMidnight.nextOpening(at(schedule, 22, 0, day = 5), zone))
    }
}
