package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.Coordinate
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The arithmetic that keeps the camera around the bundled map, as on iOS: how far out it may zoom and where it may be.
 * It works on the Web Mercator world MapLibre draws, `512 * 2^zoom` dp wide. The map is never rotated or tilted.
 */
object CameraLimit {
    data class Box(val south: Double, val north: Double, val west: Double, val east: Double) {
        fun union(other: Box) = Box(
            south = min(south, other.south),
            north = max(north, other.north),
            west = min(west, other.west),
            east = max(east, other.east),
        )
    }

    /** How much of the view, in dp from each edge, is under something that hides the map. */
    data class Covers(val top: Double = 0.0, val leading: Double = 0.0, val bottom: Double = 0.0)

    /** The map's view, in dp, and what covers it. */
    data class Viewport(val width: Double, val height: Double, val covers: Covers = Covers())

    /**
     * What the screens cover: the sheet at the bottom of a phone ([sheet] is its whole height) or the panel at the left of
     * the wide layout, each with room for a stop's marker beside it. While one of them is up there is a stop, a bus or a
     * journey to look at, so the status line below the [statusBar] counts as well.
     */
    fun covers(sheet: Double, panel: Double, statusBar: Double): Covers {
        if (sheet <= 0.0 && panel <= 0.0) return Covers()
        return Covers(
            top = statusBar + STATUS_LINE,
            leading = if (panel > 0.0) panel + MARKER else 0.0,
            bottom = if (sheet > 0.0) sheet + MARKER else 0.0,
        )
    }

    /** The zoom farthest out: the one at which the whole of [box] fits the part of the view that nothing covers. */
    fun minimumZoom(box: Box, view: Viewport): Double {
        val width = (x(box.east) - x(box.west)) * TILE_SIZE
        val height = (y(box.south) - y(box.north)) * TILE_SIZE
        // A quarter of the view at the least, so that covers over nearly all of it do not send the camera far away.
        val freeWidth = max(view.width - view.covers.leading, view.width / 4)
        val freeHeight = max(view.height - view.covers.top - view.covers.bottom, view.height / 4)
        return log2(min(freeWidth / width, freeHeight / height))
    }

    /**
     * What the view may show at [zoom]. Across a side where the view is longer than [box]: as far as keeps the whole box on
     * it. Where it is shorter: the box, so that the view stops at its edges. Either way stretched by what is covered, so
     * that the free part of the view can reach every edge of [box]. And never so far that the free part shows ground the
     * bundled map has no tiles for ([drawn]): where the view is longer than that ground, it is centred on it.
     */
    fun reach(box: Box, view: Viewport, zoom: Double): Box {
        val world = worldSize(zoom)
        val tiles = drawn(box, zoom)
        val covers = view.covers
        // A panel hides what is under it, which may be bare.
        val (westward, eastward) = margins(
            box = x(box.east) - x(box.west),
            view = view.width / world,
            tiles = x(box.west) - x(tiles.west) to x(tiles.east) - x(box.east),
            covers = covers.leading / world to 0.0,
            hidden = covers.leading / world to 0.0,
        )
        // A sheet hides what is under it; the status line at the top does not.
        val (northward, southward) = margins(
            box = y(box.south) - y(box.north),
            view = view.height / world,
            tiles = y(box.north) - y(tiles.north) to y(tiles.south) - y(box.south),
            covers = covers.top / world to covers.bottom / world,
            hidden = 0.0 to covers.bottom / world,
        )
        return Box(
            south = if (southward > 0.0) latitude(y(box.south) + southward) else box.south,
            north = if (northward > 0.0) latitude(y(box.north) - northward) else box.north,
            west = box.west - westward * 360.0,
            east = box.east + eastward * 360.0,
        )
    }

    /**
     * The area the bundled map has tiles for at [zoom]: the extract holds every tile that touches [box] (see the README),
     * and the map draws those of the whole level below the zoom.
     */
    fun drawn(box: Box, zoom: Double): Box {
        val tiles = 2.0.pow(floor(zoom))
        return Box(
            south = latitude(ceil(y(box.south) * tiles) / tiles),
            north = latitude(floor(y(box.north) * tiles) / tiles),
            west = longitude(floor(x(box.west) * tiles) / tiles),
            east = longitude(ceil(x(box.east) * tiles) / tiles),
        )
    }

    /**
     * Where the camera's centre may be at [zoom] for the view to lie inside [reach]: the middle of a side where the view
     * is wider or taller than it. MapLibre Native Android bounds only the centre, so this is what it is given.
     */
    fun centers(reach: Box, view: Viewport, zoom: Double): Box {
        val world = worldSize(zoom)
        val (left, right) = inset(x(reach.west), x(reach.east), view.width / world / 2)
        val (top, bottom) = inset(y(reach.north), y(reach.south), view.height / world / 2)
        return Box(south = latitude(bottom), north = latitude(top), west = longitude(left), east = longitude(right))
    }

    /** [center], moved as little as it takes to lie inside [area]. */
    fun clamp(center: Coordinate, area: Box): Coordinate = Coordinate(
        latitude = center.latitude.coerceIn(area.south, max(area.south, area.north)),
        longitude = center.longitude.coerceIn(area.west, max(area.west, area.east)),
    )

    /** Positions on the Mercator world as fractions of it: [x] from the date line eastwards, [y] from the top southwards. */
    fun x(longitude: Double): Double = (longitude + 180.0) / 360.0

    fun y(latitude: Double): Double = 0.5 - ln(tan(PI / 4 + latitude * PI / 360.0)) / (2 * PI)

    fun longitude(x: Double): Double = x * 360.0 - 180.0

    fun latitude(y: Double): Double = atan(sinh(PI * (1 - 2 * y))) * 180.0 / PI

    fun worldSize(zoom: Double): Double = TILE_SIZE * 2.0.pow(zoom)

    /** One direction of [reach], in fractions of the world: how far past the two edges of the box (north or west first). */
    private fun margins(
        box: Double,
        view: Double,
        tiles: Pair<Double, Double>,
        covers: Pair<Double, Double>,
        hidden: Pair<Double, Double>,
    ): Pair<Double, Double> {
        val spare = max(0.0, view - box)
        // As far as the tiles go, and past them under what hides the map; never less than what brings an edge out of a cover.
        val before = max(tiles.first + hidden.first, covers.first)
        val after = max(tiles.second + hidden.second, covers.second)
        val short = view - (before + box + after)
        if (short > 0.0) return before + short / 2 to after + short / 2
        return min(max(spare, covers.first), before) to min(max(spare, covers.second), after)
    }

    private fun inset(low: Double, high: Double, by: Double): Pair<Double, Double> {
        if (low + by <= high - by) return low + by to high - by
        val middle = (low + high) / 2
        return middle to middle
    }

    private const val TILE_SIZE = 512.0
    private const val STATUS_LINE = 50.0
    private const val MARKER = 16.0
}
