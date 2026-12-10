package dev.kosuke.routeline

import dev.kosuke.routeline.core.RouteNetwork
import dev.kosuke.routeline.core.RoutePattern
import dev.kosuke.routeline.core.RouteVariant
import dev.kosuke.routeline.map.BusHighlight
import dev.kosuke.routeline.map.BusMetadata
import dev.kosuke.routeline.map.CameraMath
import dev.kosuke.routeline.map.FocusRules
import dev.kosuke.routeline.map.FocusStyle
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapLayersMath
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.map.MapPreferences
import dev.kosuke.routeline.map.MapState
import dev.kosuke.routeline.map.RouteLook
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapLogicTests {
    private fun sampleOverlay(): MapOverlay {
        val routes = listOf(
            MapOverlayData.RouteInfo("A", "A", "Route A", "FF0000", "FFFFFF", 1),
            MapOverlayData.RouteInfo("B", "B", "Route B", "00AA00", "FFFFFF", 2),
        )
        val lines = listOf(
            MapOverlayData.Line("A", 0, latitudes = listOf(43.0, 43.1, 43.2), longitudes = listOf(-89.5, -89.4, -89.3)),
            MapOverlayData.Line("A", 1, latitudes = listOf(43.2, 43.0), longitudes = listOf(-89.3, -89.5)),
            MapOverlayData.Line("B", 0, latitudes = listOf(44.0, 44.1), longitudes = listOf(-90.0, -90.1)),
        )
        val stops = listOf(MapOverlayData.StopInfo("s1", "First", "1001", 43.0, -89.5))
        val network = RouteNetwork(
            routesByStop = mapOf("s1" to listOf("A")),
            variants = listOf(
                RouteVariant("A", 0, "Eastbound", listOf("EAST"), 10),
                RouteVariant("A", 1, "Westbound", listOf("WEST"), 10),
            ),
            stopsByDirection = mapOf("A|0" to listOf("s1"), "A|1" to emptyList()),
        )
        val overview = listOf(
            MapOverlayData.Line("A", -1, lane = 0.5, latitudes = listOf(43.0, 43.2), longitudes = listOf(-89.5, -89.3)),
        )
        return MapOverlay(
            MapOverlayData(
                feedVersion = "v1",
                routes = routes,
                lines = lines,
                overview = overview,
                stops = stops,
                network = network,
            ),
        )
    }

    private fun look(id: String, focus: MapFocus, style: FocusStyle, hidden: Set<String> = emptySet()): RouteLook {
        val overlay = sampleOverlay()
        val state = MapState(
            overlay = overlay,
            focus = focus,
            prefs = MapPreferences(focusStyle = style, hiddenRoutes = hidden),
        )
        return RouteLook.make(route = overlay.routes.getValue(id), state = state)
    }

    @Test
    fun withoutFocusEveryRouteShows() {
        assertTrue(look("A", MapFocus(), FocusStyle.HIDE).visible)
        assertEquals(1.0, look("B", MapFocus(), FocusStyle.HIDE).opacity)
    }

    @Test
    fun hidingRemovesOtherRoutesAndFadingDimsThem() {
        assertTrue(look("A", MapFocus.route("A"), FocusStyle.HIDE).visible)
        assertFalse(look("B", MapFocus.route("A"), FocusStyle.HIDE).visible)

        val other = look("B", MapFocus.route("A"), FocusStyle.DIM)
        assertTrue(other.visible)
        assertTrue(other.opacity < 0.3)
        assertEquals(1.0, look("A", MapFocus.route("A"), FocusStyle.DIM).opacity)
    }

    @Test
    fun aFocusedRouteShowsEvenWhenHidden() {
        assertTrue(look("A", MapFocus.route("A"), FocusStyle.HIDE, hidden = setOf("A")).visible)
        assertFalse(look("B", MapFocus.route("A"), FocusStyle.DIM, hidden = setOf("B")).visible)
    }

    @Test
    fun overlayRoundTripsThroughJsonWithAndWithoutPatternLines() {
        val overlay = sampleOverlay()
        val encoded = overlay.data.encodeJson()
        val decoded = MapOverlayData.decodeJson(encoded)
        assertEquals(overlay.data, decoded)
        assertEquals(listOf("A", "B"), MapOverlay(decoded).orderedRoutes.map { it.id })

        val line = MapOverlayData.PatternLine("A", 0, "2-EPIC CAMPUS", listOf(43.0, 43.1), listOf(-89.5, -89.4))
        val withPatterns = overlay.data.copy(patternLines = listOf(line))
        val decodedPatterns = MapOverlayData.decodeJson(withPatterns.encodeJson())
        assertEquals(listOf(line), decodedPatterns.patternLines)
    }

    @Test
    fun overlayCoordinatesFollowTheDirection() {
        val overlay = sampleOverlay()
        val both = overlay.coordinates(route = "A", direction = null)
        val east = overlay.coordinates(route = "A", direction = 0)
        val west = overlay.coordinates(route = "A", direction = 1)
        assertEquals(both.size, east.size + west.size)
        assertEquals(43.0, east.first().latitude)
        assertEquals(43.2, west.first().latitude)
        assertTrue(overlay.coordinates(route = "Z", direction = null).isEmpty())
    }

    @Test
    fun patternAndHeadingExtractionMatchIosRules() {
        assertEquals("2", BusMetadata.pattern("2-AIRPORT"))
        assertEquals("1", BusMetadata.pattern("1-SPRECHER"))
        assertEquals("12", BusMetadata.pattern("12-EAST"))
        assertNull(BusMetadata.pattern("MEMORIAL UNION VIA EAGLE HEIGHTS"))
        assertNull(BusMetadata.pattern("OWL CREEK"))
        assertNull(BusMetadata.pattern(""))
        assertNull(BusMetadata.pattern("-AIRPORT"))
        assertNull(BusMetadata.pattern("UW-MADISON"))

        assertEquals("E", BusMetadata.heading("Eastbound"))
        assertEquals("W", BusMetadata.heading("Westbound"))
        assertEquals("N", BusMetadata.heading("Northbound"))
        assertEquals("S", BusMetadata.heading("Southbound"))
        assertEquals("In", BusMetadata.heading("Inbound"))
        assertEquals("Out", BusMetadata.heading("Outbound"))
        assertNull(BusMetadata.heading("West Loop"))
        assertNull(BusMetadata.heading(""))
    }

    @Test
    fun crowdedStreetsGetThinnerLinesAndStaleLimitTracksFleet() {
        assertEquals(1.0, MapLayersMath.thickness(1.0))
        assertEquals(1.0, MapLayersMath.thickness(3.0))
        assertTrue(MapLayersMath.thickness(6.0) < 1.0)
        assertEquals(0.5, MapLayersMath.thickness(40.0))

        assertEquals(MapLayersMath.STALE_AFTER_SECONDS, MapLayersMath.staleLimit(listOf(10.0, 20.0, 25.0, 30.0, 35.0)))
        assertEquals(MapLayersMath.STALE_AFTER_SECONDS, MapLayersMath.staleLimit(emptyList()))
        val behind = listOf(70.0, 75.0, 80.0, 85.0, 90.0)
        val limit = MapLayersMath.staleLimit(behind)
        assertEquals(125.0, limit)
        assertTrue(behind.all { it < limit })
        assertTrue(200.0 > limit)

        assertEquals("bus-ring-1", MapLayersMath.ringImage(1))
        assertEquals("bus-ring-0", MapLayersMath.ringImage(0))
        assertEquals("bus-ring-x", MapLayersMath.ringImage(null))
    }

    @Test
    fun tripFocusAndFocusShowsRules() {
        val patterns = listOf(
            RoutePattern("D", 0, "1-JUNCTION", 8, listOf("s1", "s2")),
            RoutePattern("D", 0, "2-EPIC CAMPUS", 5, listOf("s1", "s3")),
        )
        val focus = FocusRules.tripFocus("D", 0, "2-EPIC CAMPUS", patterns)
        assertEquals(setOf("D"), focus.routes)
        assertEquals(0, focus.direction)
        assertEquals("2-EPIC CAMPUS", focus.headsign)
        assertEquals(setOf("s1", "s3"), focus.headsignStops)
        assertTrue(focus.fromBus)

        val single = FocusRules.tripFocus("B", 1, "B-NORTHPORT", listOf(patterns.first()))
        assertNull(single.headsign)
        assertEquals(1, single.direction)

        val unknown = FocusRules.tripFocus("D", 0, "9-SOMEWHERE", patterns)
        assertNull(unknown.headsign)

        val chosen = MapFocus.route("D", direction = 0)
        assertTrue(FocusRules.focusShows(chosen, "7", "D", 0, "1-JUNCTION"))
        assertFalse(FocusRules.focusShows(chosen.copy(headsign = "2-EPIC CAMPUS"), "7", "D", 0, "1-JUNCTION"))
        assertFalse(FocusRules.focusShows(focus, "8", "D", 0, "2-EPIC CAMPUS"))

        val late = MapFocus(routes = setOf("D"), highlightedBuses = mapOf("7" to BusHighlight.LATE))
        assertTrue(FocusRules.focusShows(late, "7", "D", 0, null))
        assertFalse(FocusRules.focusShows(late, "8", "D", 0, null))
    }

    @Test
    fun cameraMathShiftsCenterForSheetAndWidePanel() {
        val shifted = CameraMath.flyCenter(
            latitude = 43.0731,
            longitude = -89.4012,
            metersPerPoint = 2.0,
            bottomInset = 320.0,
            leadingInset = 0.0,
        )
        assertTrue(shifted.latitude < 43.0731)
        assertEquals(-89.4012, shifted.longitude, 1e-9)

        val wideShifted = CameraMath.flyCenter(
            latitude = 43.0731,
            longitude = -89.4012,
            metersPerPoint = 2.0,
            bottomInset = 0.0,
            leadingInset = 400.0,
        )
        assertEquals(43.0731, wideShifted.latitude, 1e-9)
        assertTrue(wideShifted.longitude < -89.4012)

        val phonePad = CameraMath.fitPadding(bottomInset = 200.0, leadingInset = 0.0, wide = false)
        assertEquals(350.0, phonePad.bottom, 1e-6)
        val widePad = CameraMath.fitPadding(bottomInset = 200.0, leadingInset = 360.0, wide = true)
        assertEquals(400.0, widePad.left, 1e-6)

        // Compact landscape viewport height (360dp): vertical padding must leave >= 120dp interior space.
        val compactPad = CameraMath.fitPadding(
            bottomInset = 200.0,
            leadingInset = 0.0,
            wide = false,
            viewportHeightDp = 360.0,
        )
        assertTrue(compactPad.top + compactPad.bottom <= 240.0 + 1e-6)
    }
}
