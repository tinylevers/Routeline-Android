package dev.kosuke.routeline

import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.map.CameraLimit
import dev.kosuke.routeline.map.CameraMath
import dev.kosuke.routeline.map.EdgePadding
import kotlin.math.abs
import kotlin.math.cos
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CameraLimitTests {
    // A box of no particular city: these tests are of the arithmetic alone.
    private val box = CameraLimit.Box(south = 45.00, north = 45.27, west = 10.00, east = 10.42)
    private val phone = CameraLimit.Viewport(411.0, 914.0)
    private val tabletLandscape = CameraLimit.Viewport(1280.0, 800.0)

    /** Taller than the ground the lowest tiles cover. */
    private val narrowWindow = CameraLimit.Viewport(320.0, 1376.0)
    private val middle = Coordinate((box.south + box.north) / 2, (box.west + box.east) / 2)

    /** Places far off the map in every direction. */
    private val farAway = listOf(
        Coordinate(box.north + 5, box.east + 5),
        Coordinate(box.south - 5, box.west - 5),
        Coordinate(box.north + 5, middle.longitude),
        Coordinate(middle.latitude, box.west - 5),
    )

    private data class Edges(val left: Double, val top: Double, val right: Double, val bottom: Double)

    /** Where the edges of [area] land on a view centred on [center]. */
    private fun edges(area: CameraLimit.Box, center: Coordinate, zoom: Double, view: CameraLimit.Viewport): Edges {
        val world = CameraLimit.worldSize(zoom)
        fun across(longitude: Double) =
            view.width / 2 + (CameraLimit.x(longitude) - CameraLimit.x(center.longitude)) * world
        fun down(latitude: Double) =
            view.height / 2 + (CameraLimit.y(latitude) - CameraLimit.y(center.latitude)) * world
        return Edges(across(area.west), down(area.north), across(area.east), down(area.south))
    }

    /** Where the camera ends up when it asks for [wanted]. */
    private fun held(wanted: Coordinate, zoom: Double, view: CameraLimit.Viewport): Coordinate =
        CameraLimit.clamp(wanted, CameraLimit.centers(CameraLimit.reach(box, view, zoom), view, zoom))

    @Test
    fun onAPortraitPhoneTheWidthOfTheBoxDecidesHowFarOutTheMapGoes() {
        val zoom = CameraLimit.minimumZoom(box, phone)
        val shown = edges(box, middle, zoom, phone)
        assertEquals(phone.width, shown.right - shown.left, 0.01)
        assertTrue(shown.bottom - shown.top < phone.height)
    }

    @Test
    fun aPanelLowersTheFarthestZoomUntilTheBoxFitsBesideIt() {
        val covered = tabletLandscape.copy(covers = CameraLimit.covers(sheet = 0.0, panel = 500.0, statusBar = 24.0))
        val zoom = CameraLimit.minimumZoom(box, covered)
        val shown = edges(box, middle, zoom, covered)
        assertEquals(covered.width - covered.covers.leading, shown.right - shown.left, 0.01)
        assertTrue(zoom < CameraLimit.minimumZoom(box, tabletLandscape))
    }

    @Test
    fun aCameraFarAwayComesBackToTheBoxFillingTheViewOrWholeOnIt() {
        for (view in listOf(phone, tabletLandscape, narrowWindow)) {
            val lowest = CameraLimit.minimumZoom(box, view)
            for (zoom in listOf(lowest, lowest + 0.7, lowest + 1.5, 15.0, 18.0)) {
                for (wanted in farAway) {
                    val e = edges(box, held(wanted, zoom, view), zoom, view)
                    val across = (e.left <= 0.01 && e.right >= view.width - 0.01) ||
                        (e.left >= -0.01 && e.right <= view.width + 0.01)
                    val down = (e.top <= 0.01 && e.bottom >= view.height - 0.01) ||
                        (e.top >= -0.01 && e.bottom <= view.height + 0.01)
                    assertTrue(across && down, "$view zoom $zoom from $wanted: $e")
                }
            }
        }
    }

    @Test
    fun noViewGoesPastTheGroundThereAreTilesFor() {
        for (view in listOf(phone, tabletLandscape, CameraLimit.Viewport(1032.0, 1376.0))) {
            val lowest = CameraLimit.minimumZoom(box, view)
            for (zoom in listOf(lowest, lowest + 0.4, lowest + 1.2, 14.0)) {
                val tiles = CameraLimit.drawn(box, zoom)
                for (wanted in farAway) {
                    val e = edges(tiles, held(wanted, zoom, view), zoom, view)
                    assertTrue(
                        e.left <= 0.01 && e.top <= 0.01 && e.right >= view.width - 0.01 && e.bottom >= view.height - 0.01,
                        "$view zoom $zoom from $wanted: $e",
                    )
                }
            }
        }
    }

    @Test
    fun aCameraThatAlreadyShowsOnlyTheBoxStaysWhereItIs() {
        val kept = held(middle, 14.0, phone)
        assertEquals(middle.latitude, kept.latitude, 1e-9)
        assertEquals(middle.longitude, kept.longitude, 1e-9)
    }

    @Test
    fun aSheetCountsWithTheStatusLine() {
        assertEquals(CameraLimit.Covers(), CameraLimit.covers(sheet = 0.0, panel = 0.0, statusBar = 24.0))
        assertEquals(
            CameraLimit.Covers(top = 74.0, leading = 0.0, bottom = 356.0),
            CameraLimit.covers(sheet = 340.0, panel = 0.0, statusBar = 24.0),
        )
    }

    /** Where a selected stop lands: the camera goes where [CameraMath.flyCenter] puts it, then is held to the limit. */
    private fun screenPlace(stop: Coordinate, zoom: Double, view: CameraLimit.Viewport, sheet: Double): Pair<Double, Double> {
        val metersPerPoint = 40_075_016.686 * cos(Math.toRadians(stop.latitude)) / CameraLimit.worldSize(zoom)
        val wanted = CameraMath.flyCenter(stop.latitude, stop.longitude, metersPerPoint, sheet)
        val center = held(wanted, zoom, view)
        val e = edges(CameraLimit.Box(stop.latitude, stop.latitude, stop.longitude, stop.longitude), center, zoom, view)
        return e.left to e.top
    }

    @Test
    fun aStopAtAnEdgeOfTheBoxShowsAboveTheSheetAndBelowTheStatusLine() {
        val covered = phone.copy(covers = CameraLimit.covers(sheet = 340.0, panel = 0.0, statusBar = 24.0))
        val southern = Coordinate(box.south, middle.longitude)
        val northern = Coordinate(box.north - 0.001, box.east - 0.01)
        for (zoom in listOf(CameraLimit.minimumZoom(box, covered), 13.0, 15.0)) {
            for (stop in listOf(southern, northern)) {
                val (_, y) = screenPlace(stop, zoom, covered, 340.0)
                assertTrue(y > 24 + 45 && y < covered.height - 340, "zoom $zoom: $stop at $y")
            }
        }
    }

    @Test
    fun whatIsFittedIsCentredOnWhatThePaddingLeaves() {
        val padding = EdgePadding(top = 130.0, left = 40.0, bottom = 370.0, right = 80.0)
        val center = CameraMath.fitCenter(box.south, box.north, box.west, box.east, padding, 11.0)
        val e = edges(box, center, 11.0, phone)
        assertTrue(abs((e.left + e.right) / 2 - (40 + phone.width - 80) / 2) < 0.01)
        assertTrue(abs((e.top + e.bottom) / 2 - (130 + phone.height - 370) / 2) < 0.01)
    }

    @Test
    fun aFitStaysBelowChipsThatReachPastTheUsualRoom() {
        assertEquals(130.0, CameraMath.fitPadding(bottomInset = 60.0, topOverlay = 90.0).top)
        assertEquals(245.0, CameraMath.fitPadding(bottomInset = 60.0, topOverlay = 233.0).top)
        assertEquals(245.0, CameraMath.fitPadding(bottomInset = 60.0, wide = true, topOverlay = 233.0).top)
    }
}
