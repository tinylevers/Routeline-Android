package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class WatchTests {
    private val now = Instant.ofEpochSecond(1_800_000_000L)

    private fun status(rows: List<RouteStatus>) = ServiceStatus(
        routes = rows,
        cancelledTrips = emptyList(),
        skippedStops = 0,
        silentTrips = emptyList(),
        busesOnRoad = rows.sumOf { it.buses },
    )

    private fun row(route: String, delays: List<Double>): RouteStatus {
        val busDelays = delays.mapIndexed { i, sec -> BusDelay(vehicleId = "$route$i", seconds = sec) }
        return RouteStatus(
            routeId = route,
            buses = delays.size,
            measured = delays.size,
            averageDelay = if (delays.isEmpty()) null else delays.sum() / delays.size,
            worstDelay = delays.maxOrNull(),
            lateBuses = delays.count { it > ServiceStatusBuilder.LATE_THRESHOLD },
            earlyBuses = delays.count { it < ServiceStatusBuilder.EARLY_THRESHOLD },
            busDelays = busDelays,
        )
    }

    private fun destinations(route: String, buses: List<Triple<String, String, Double>>): RouteStatus {
        val busDelays = buses.mapIndexed { i, (headsign, dir, sec) ->
            BusDelay(vehicleId = "$route$i", seconds = sec, headsign = headsign, directionName = dir)
        }
        val seconds = busDelays.map { it.seconds }
        return RouteStatus(
            routeId = route,
            buses = buses.size,
            measured = buses.size,
            averageDelay = null,
            worstDelay = seconds.maxOrNull(),
            lateBuses = seconds.count { it > ServiceStatusBuilder.LATE_THRESHOLD },
            earlyBuses = seconds.count { it < ServiceStatusBuilder.EARLY_THRESHOLD },
            busDelays = busDelays,
        )
    }

    private fun alert(id: String, routes: List<String>, startOffset: Long?, endOffset: Long?) = ServiceAlert(
        entityId = id,
        header = "Detour $id",
        detail = "Details",
        url = null,
        effect = "DETOUR",
        activePeriods = listOf(
            AlertPeriod(
                start = startOffset?.let { now.plusSeconds(it) },
                end = endOffset?.let { now.plusSeconds(it) },
            ),
        ),
        routeIds = routes,
        stopIds = emptyList(),
    )

    @Test
    fun lateAndEarlyBusesOnWatchedRoutesAreReported() {
        val rows = listOf(row("A", listOf(400.0, 10.0, -200.0)), row("B", listOf(900.0)))
        val events = WatchEvaluator.evaluate(
            status = status(rows), alerts = emptyList(), now = now,
            routes = setOf("A"), kinds = setOf(WatchKind.LATE, WatchKind.EARLY),
        )
        assertEquals(listOf(WatchKind.EARLY, WatchKind.LATE), events.map { it.kind })
        assertTrue(events.all { it.routeId == "A" })
        val late = events.first { it.kind == WatchKind.LATE }
        assertEquals(1, late.buses)
        assertEquals(400, late.seconds)
        val early = events.first { it.kind == WatchKind.EARLY }
        assertEquals(1, early.buses)
        assertEquals(200, early.seconds)
    }

    @Test
    fun aLateBusAndAnEarlyBusOnOtherDestinationsAreTwoMessagesThatSayWhich() {
        val rows = listOf(
            destinations(
                "D",
                listOf(
                    Triple("2-EPIC CAMPUS", "Eastbound", 600.0),
                    Triple("1-UW HOSPITAL", "Westbound", -240.0),
                    Triple("1-UW HOSPITAL", "Westbound", 0.0),
                ),
            ),
        )
        val events = WatchEvaluator.evaluate(
            status = status(rows), alerts = emptyList(), now = now,
            routes = setOf("D"), kinds = setOf(WatchKind.LATE, WatchKind.EARLY),
        )
        assertEquals(2, events.size)
        val late = events.first { it.kind == WatchKind.LATE }
        assertEquals("2-EPIC CAMPUS", late.headsign)
        assertEquals("Eastbound", late.directionName)
        assertEquals(1, late.buses)
        assertEquals("2", late.patternNumber)
        assertEquals("EPIC CAMPUS", late.destination)

        val early = events.first { it.kind == WatchKind.EARLY }
        assertEquals("1-UW HOSPITAL", early.headsign)
        assertEquals(240, early.seconds)
        assertNotEquals(late.id, early.id)
    }

    @Test
    fun oneDestinationCanBeWatchedOnItsOwn() {
        val rows = listOf(
            destinations(
                "D",
                listOf(
                    Triple("2-EPIC CAMPUS", "Eastbound", 600.0),
                    Triple("1-UW HOSPITAL", "Westbound", 900.0),
                ),
            ),
        )
        val line = WatchLine(routeId = "D", headsign = "1-UW HOSPITAL")
        val events = WatchEvaluator.evaluate(
            status = status(rows), alerts = emptyList(), now = now,
            routes = emptySet(), lines = setOf(line), kinds = setOf(WatchKind.LATE),
        )
        assertEquals(listOf("1-UW HOSPITAL"), events.map { it.headsign })
        assertEquals(900, events.first().seconds)

        val both = WatchEvaluator.evaluate(
            status = status(rows), alerts = emptyList(), now = now,
            routes = setOf("D"), lines = setOf(line), kinds = setOf(WatchKind.LATE),
        )
        assertEquals(2, both.size)
    }

    @Test
    fun theThresholdsAreTheRidersToChoose() {
        val rows = listOf(row("A", listOf(200.0, -100.0)))
        assertTrue(
            WatchEvaluator.evaluate(
                status = status(rows), alerts = emptyList(), now = now,
                routes = setOf("A"), kinds = setOf(WatchKind.LATE, WatchKind.EARLY),
            ).isEmpty(),
        )
        val strict = WatchEvaluator.evaluate(
            status = status(rows), alerts = emptyList(), now = now,
            routes = setOf("A"), kinds = setOf(WatchKind.LATE, WatchKind.EARLY),
            lateAfter = 180.0, earlyAfter = 60.0,
        )
        assertEquals(listOf(WatchKind.EARLY, WatchKind.LATE), strict.map { it.kind })
    }

    @Test
    fun aWatchedDestinationHearsTheRoutesAlerts() {
        val alerts = listOf(alert("now", listOf("D"), -3600L, 3600L))
        val line = WatchLine(routeId = "D", headsign = "1-UW HOSPITAL")
        val events = WatchEvaluator.evaluate(
            status = null, alerts = alerts, now = now,
            routes = emptySet(), lines = setOf(line), kinds = setOf(WatchKind.ALERT),
        )
        assertEquals(1, events.size)
    }

    @Test
    fun onlyAskedForKindsAreReported() {
        val rows = listOf(row("A", listOf(400.0, -200.0)))
        assertEquals(
            listOf(WatchKind.LATE),
            WatchEvaluator.evaluate(status(rows), emptyList(), now, setOf("A"), kinds = setOf(WatchKind.LATE)).map { it.kind },
        )
        assertTrue(WatchEvaluator.evaluate(status(rows), emptyList(), now, emptySet(), kinds = setOf(WatchKind.LATE)).isEmpty())
        assertTrue(WatchEvaluator.evaluate(status(rows), emptyList(), now, setOf("A"), kinds = emptySet()).isEmpty())
    }

    @Test
    fun onTimeRoutesGiveNothing() {
        val rows = listOf(row("A", listOf(30.0, -20.0, 100.0)))
        assertTrue(
            WatchEvaluator.evaluate(status(rows), emptyList(), now, setOf("A"), kinds = WatchKind.entries.toSet()).isEmpty(),
        )
    }

    @Test
    fun alertsAreReportedWhileActiveOrSoonToStart() {
        val alerts = listOf(
            alert("now", listOf("A"), -3600L, 3600L),
            alert("tomorrow", listOf("A"), 6L * 3600L, 12L * 3600L),
            alert("next-month", listOf("A"), 30L * 24L * 3600L, 31L * 24L * 3600L),
            alert("over", listOf("A"), -7200L, -3600L),
            alert("other-route", listOf("B"), -3600L, 3600L),
        )
        val events = WatchEvaluator.evaluate(null, alerts, now, setOf("A"), kinds = setOf(WatchKind.ALERT))
        assertEquals(setOf("now", "tomorrow"), events.map { it.alertId }.toSet())
    }

    @Test
    fun theLedgerStopsRepeats() {
        val ledger = WatchLedger()
        val late = WatchEvent(WatchKind.LATE, "A", 1, 400, "", "", "")
        val detour = WatchEvent(WatchKind.ALERT, "A", 0, 0, "x", "H", "")
        assertEquals(2, ledger.fresh(listOf(late, detour), now).size)
        assertTrue(ledger.fresh(listOf(late, detour), now.plusSeconds(60)).isEmpty())
        val later = now.plusSeconds(WatchLedger.REPEAT_AFTER_SECONDS + 1)
        assertEquals(listOf(WatchKind.LATE), ledger.fresh(listOf(late, detour), later).map { it.kind })
    }

    @Test
    fun theLedgerForgetsOldEntriesAndSurvivesJson() {
        val ledger = WatchLedger()
        val detour = WatchEvent(WatchKind.ALERT, "A", 0, 0, "x", "H", "")
        ledger.fresh(listOf(detour), now)
        val muchLater = now.plusSeconds(WatchLedger.FORGET_AFTER_SECONDS + 1)
        assertEquals(1, ledger.fresh(listOf(detour), muchLater).size)
        val copy = WatchLedger.decodeJson(WatchLedger.encodeJson(ledger))
        assertEquals(ledger, copy)
    }
}
