package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.MapCoverage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap

/**
 * Holds MapLibre's camera to [CameraLimit] and makes the app's own camera moves. MapLibre Native Android can bound only
 * the camera's centre, so the bounds are worked out from the view and set again as the zoom changes.
 */
internal class CameraLimiter(private val map: MapLibreMap) {
    private val coverage = CameraLimit.Box(
        south = MapCoverage.latitudes.start,
        north = MapCoverage.latitudes.endInclusive,
        west = MapCoverage.longitudes.start,
        east = MapCoverage.longitudes.endInclusive,
    )
    private var view: CameraLimit.Viewport? = null
    private var applied: CameraLimit.Box? = null
    private var isApplying = false

    /** Counts the app's own moves, so that the end of an earlier one is not taken for the end of the latest. */
    private var moves = 0
    private var isMoving = false

    init {
        map.addOnCameraMoveListener { tighten() }
        map.addOnCameraIdleListener { tighten() }
    }

    /** The zoom farthest out, or none before the view has a size. */
    val minimumZoom: Double
        get() = view?.let { CameraLimit.minimumZoom(coverage, it, CameraLimit.MARGIN) } ?: 0.0

    /** The view or what covers it changed: a camera that may no longer be where it is comes back. */
    fun setView(new: CameraLimit.Viewport) {
        val old = view
        if (new == old) return
        view = new
        // The end of a move under way applies the new limit.
        if (isMoving) return
        val camera = map.cameraPosition
        val target = camera.target ?: return
        val here = Coordinate(target.latitude, target.longitude)
        val zoom = max(camera.zoom, minimumZoom)
        val allowed = CameraLimit.clamp(here, centers(new, zoom))
        val outside = zoom - camera.zoom > 1e-3 ||
            abs(allowed.latitude - here.latitude) > 1e-5 || abs(allowed.longitude - here.longitude) > 1e-5
        when {
            !outside -> tighten()
            // At the first layout there is nothing to animate from.
            old == null -> {
                map.moveCamera(update(allowed, zoom))
                tighten()
            }
            else -> move(here, camera.zoom, MOVE_MS)
        }
    }

    /** Animates the camera to [center] at [zoom], or as close to that as the map allows. */
    fun move(center: Coordinate, zoom: Double, durationMs: Int) {
        val view = view ?: return map.animateCamera(update(center, zoom), durationMs)
        val end = max(zoom, minimumZoom)
        val area = centers(view, end)
        val here = map.cameraPosition.target
        // Only ever lowered here: raising it under the camera would make it jump. `tighten` raises it after the move.
        map.setMinZoomPreference(min(map.minZoomLevel, minimumZoom))
        // Allow where the camera is as well as where it goes: narrowing the limit now would make it jump.
        limit(
            if (here == null) {
                area
            } else {
                area.union(CameraLimit.Box(here.latitude, here.latitude, here.longitude, here.longitude))
            },
        )
        val move = ++moves
        isMoving = true
        map.animateCamera(
            update(CameraLimit.clamp(center, area), end),
            durationMs,
            object : MapLibreMap.CancelableCallback {
                override fun onCancel() = finish(move)
                override fun onFinish() = finish(move)
            },
        )
    }

    private fun finish(move: Int) {
        if (move != moves) return
        isMoving = false
        tighten()
    }

    /** Sets the limits that go with the zoom the camera is at. */
    private fun tighten() {
        val view = view ?: return
        if (isMoving || isApplying) return
        map.setMinZoomPreference(minimumZoom)
        limit(centers(view, map.cameraPosition.zoom))
    }

    private fun centers(view: CameraLimit.Viewport, zoom: Double): CameraLimit.Box =
        CameraLimit.centers(CameraLimit.reach(coverage, view, zoom, CameraLimit.MARGIN), view, zoom)

    private fun limit(area: CameraLimit.Box) {
        if (area == applied) return
        applied = area
        // MapLibre reports a new limit at once as a camera move.
        isApplying = true
        map.setLatLngBoundsForCameraTarget(LatLngBounds.from(area.north, area.east, area.south, area.west))
        isApplying = false
    }

    // No camera padding: MapLibre keeps it for every later move, so the centre is worked out from the covers instead.
    private fun update(center: Coordinate, zoom: Double): CameraUpdate = CameraUpdateFactory.newCameraPosition(
        CameraPosition.Builder()
            .target(LatLng(center.latitude, center.longitude))
            .zoom(zoom)
            .padding(0.0, 0.0, 0.0, 0.0)
            .build(),
    )

    private companion object {
        const val MOVE_MS = 300
    }
}
