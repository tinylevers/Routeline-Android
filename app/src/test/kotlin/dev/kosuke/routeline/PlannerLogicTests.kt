package dev.kosuke.routeline

import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.core.RideLeg
import dev.kosuke.routeline.core.WalkLeg
import dev.kosuke.routeline.plan.JourneyHighlight
import dev.kosuke.routeline.plan.JourneySummaryFormatter
import dev.kosuke.routeline.plan.MadisonGeocoderBounds
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.plan.PlanOrdering
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.ClockFormat
import dev.kosuke.routeline.support.InMemoryKeyValueStore
import dev.kosuke.routeline.support.JourneySort
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.PreferencesStore
import dev.kosuke.routeline.support.StoredEnd
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.WalkSpeed
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class PlannerLogicTests {
    private fun point(name: String, lat: Double = 43.07, lon: Double = -89.40, stopId: String? = null): PlanPoint =
        PlanPoint(name = name, coordinate = Coordinate(lat, lon), stopId = stopId)

    private fun journey(departMin: Int, arriveMin: Int, rides: Int, walkMeters: Double): Journey {
        val base = Instant.ofEpochSecond(1_790_000_000L)
        val a = point("Capitol Square", 43.0747, -89.3842, stopId = "a")
        val b = point("UW Hospital", 43.0770, -89.4310, stopId = "b")
        val legs = mutableListOf<JourneyLeg>()
        if (walkMeters > 0.0) {
            legs += JourneyLeg.Walk(
                WalkLeg(
                    from = a,
                    to = b,
                    start = base.plusSeconds(departMin * 60L),
                    end = base.plusSeconds(departMin * 60L + 60L),
                    meters = walkMeters,
                ),
            )
        }
        for (i in 0 until rides) {
            val start = departMin + 1 + i * 10
            val end = if (i == rides - 1) arriveMin else start + 8
            legs += JourneyLeg.Ride(
                RideLeg(
                    tripId = "t$departMin-$i",
                    routeId = "A",
                    headsign = "UW HOSPITAL",
                    fromStop = a,
                    toStop = b,
                    depart = base.plusSeconds(start * 60L),
                    arrive = base.plusSeconds(end * 60L),
                    stopCount = 4,
                    delay = null,
                    isLive = false,
                ),
            )
        }
        return Journey(legs = legs)
    }

    @Test
    fun homeAndWorkExistOnceAndDuplicateOtherPlacesDeduplicate() {
        val store = PreferencesStore(InMemoryKeyValueStore())
        store.savePlace(point("First"), PlaceKind.HOME)
        store.savePlace(point("Second", 43.08), PlaceKind.HOME)
        store.savePlace(point("Office", 43.09), PlaceKind.WORK)
        assertEquals(1, store.values.savedPlaces.count { it.kind == PlaceKind.HOME })
        assertEquals(43.08, store.placeOf(PlaceKind.HOME)!!.latitude, 1e-6)
        assertEquals(1, store.values.savedPlaces.count { it.kind == PlaceKind.WORK })

        store.savePlace(point("Cafe", 43.0712, -89.4012), PlaceKind.OTHER)
        store.savePlace(point("Cafe", 43.0712, -89.4012), PlaceKind.OTHER)
        assertEquals(3, store.values.savedPlaces.size)
    }

    @Test
    fun savedAndRecentTripsMatchAcrossIdsAndCapAtThirty() {
        val store = PreferencesStore(InMemoryKeyValueStore())
        val from = PlaceChoice.MyLocation
        val to = PlaceChoice.Point(point("Campus", stopId = "42"))
        assertFalse(store.isSavedTrip(from, to))
        store.toggleSavedTrip(from, to)
        assertTrue(store.isSavedTrip(from, to))
        assertTrue(store.isSavedTrip(from, PlaceChoice.Point(point("Campus renamed", stopId = "42"))))
        store.toggleSavedTrip(from, to)
        assertTrue(store.values.savedTrips.isEmpty())

        for (i in 0 until 40) {
            store.noteRecentTrip(
                from = PlaceChoice.MyLocation,
                to = PlaceChoice.Point(point("Place $i", 43.0 + i * 0.01, stopId = "s$i")),
            )
        }
        store.noteRecentTrip(
            from = PlaceChoice.MyLocation,
            to = PlaceChoice.Point(point("Place 33", 43.33, stopId = "s33")),
        )
        assertEquals(30, store.values.recentTrips.size)
        assertEquals("s33", store.values.recentTrips.first().to.place?.stopId)
        assertEquals(30, store.values.recentTrips.mapNotNull { it.to.place?.stopId }.toSet().size)
    }

    @Test
    fun resetSettingsPreservesSavedPlacesTripsAndFavorites() {
        val kv = InMemoryKeyValueStore()
        val store = PreferencesStore(kv)
        store.savePlace(point("Home place"), PlaceKind.HOME)
        store.toggleSavedTrip(PlaceChoice.MyLocation, PlaceChoice.Point(point("Campus", stopId = "1")))
        store.toggleFavorite("s1")
        store.update { it.copy(walkSpeed = WalkSpeed.FAST, watchEnabled = true, maxTransfers = 1) }

        store.resetKeepingSavedData()
        assertEquals(WalkSpeed.NORMAL, store.values.walkSpeed)
        assertFalse(store.values.watchEnabled)
        assertEquals(1, store.values.savedPlaces.size)
        assertEquals(1, store.values.savedTrips.size)
        assertTrue(store.isFavorite("s1"))

        val a = StoredEnd.from(PlaceChoice.Point(point("A", 43.07, -89.40)))
        val b = StoredEnd.from(PlaceChoice.Point(point("B", 43.08, -89.40)))
        assertFalse(a.matches(b))
        assertTrue(a.matches(StoredEnd.from(PlaceChoice.Point(point("A2", 43.07001, -89.40001)))))
        assertTrue(StoredEnd.from(PlaceChoice.MyLocation).matches(StoredEnd.from(PlaceChoice.MyLocation)))
    }

    @Test
    fun journeySortingAndHighlightsAndSummaryFormatting() {
        val fastDirectWalky = journey(departMin = 0, arriveMin = 20, rides = 1, walkMeters = 900.0)
        val slowTransferShortWalk = journey(departMin = 5, arriveMin = 40, rides = 2, walkMeters = 100.0)
        val list = listOf(slowTransferShortWalk, fastDirectWalky)

        assertEquals(fastDirectWalky, PlanOrdering.sorted(list, JourneySort.DEPARTURE).first())
        assertEquals(fastDirectWalky, PlanOrdering.sorted(list, JourneySort.ARRIVAL).first())
        assertEquals(fastDirectWalky, PlanOrdering.sorted(list, JourneySort.FEWEST_TRANSFERS).first())
        assertEquals(slowTransferShortWalk, PlanOrdering.sorted(list, JourneySort.LEAST_WALKING).first())

        val marks = PlanOrdering.highlights(list)
        assertTrue(marks[fastDirectWalky.id]?.contains(JourneyHighlight.FASTEST) == true)
        assertTrue(marks[fastDirectWalky.id]?.contains(JourneyHighlight.FEWEST_TRANSFERS) == true)
        assertTrue(marks[slowTransferShortWalk.id]?.contains(JourneyHighlight.LEAST_WALKING) == true)
        assertTrue(PlanOrdering.highlights(listOf(fastDirectWalky)).isEmpty())

        val timeText = TimeText(ZoneId.of("America/Chicago"), ClockFormat.TWELVE_HOUR, ArrivalStyle.CLOCK)
        val lines = JourneySummaryFormatter.lines(
            journey = fastDirectWalky,
            from = "Capitol Square",
            to = "UW Hospital",
            timeText = timeText,
            routeName = { it },
            strings = resourceStrings(),
        )
        assertTrue(lines.first().contains("Capitol Square") && lines.first().contains("UW Hospital"))
        assertTrue(lines.any { it.contains("Route A") })
        val reminder = JourneySummaryFormatter.reminderText(fastDirectWalky, timeText, { it }, resourceStrings())
        assertTrue(reminder.contains("Route A"))

        val japanese = resourceStrings("values-ja")
        val japaneseLines = JourneySummaryFormatter.lines(
            journey = fastDirectWalky,
            from = "Capitol Square",
            to = "UW Hospital",
            timeText = timeText,
            routeName = { it },
            strings = japanese,
        )
        assertTrue(japaneseLines.any { it.startsWith("路線A") })
        assertTrue(japaneseLines.none { "Walk " in it || "Route " in it })
        assertTrue(JourneySummaryFormatter.reminderText(fastDirectWalky, timeText, { it }, japanese).startsWith("路線A"))
    }

    @Test
    fun madisonGeocoderBoundsFilterOutOfAreaResults() {
        assertTrue(MadisonGeocoderBounds.isWithinMadison(43.0731, -89.4012))
        assertTrue(MadisonGeocoderBounds.isWithinMadison(43.0050, -89.5150)) // Verona / Epic
        assertFalse(MadisonGeocoderBounds.isWithinMadison(41.8781, -87.6298)) // Chicago
        assertFalse(MadisonGeocoderBounds.isWithinMadison(Double.NaN, -89.4012))
    }
}
