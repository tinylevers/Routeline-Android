package dev.kosuke.routeline.map

import android.graphics.PointF
import android.os.SystemClock
import android.view.Gravity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Schedule
import java.time.Instant
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/** Camera animation command dispatched to [MapContainer]. */
sealed class CameraRequest {
    abstract val id: Long

    data class FlyTo(
        override val id: Long,
        val coordinate: Coordinate,
        /** The map zooms in to at least this and never back out. */
        val minimumZoom: Double,
        val bottomInsetDp: Double = 0.0,
        val leadingInsetDp: Double = 0.0,
    ) : CameraRequest()

    data class FitBounds(
        override val id: Long,
        val coordinates: List<Coordinate>,
        val bottomInsetDp: Double = 0.0,
        val leadingInsetDp: Double = 0.0,
        val wide: Boolean = false,
    ) : CameraRequest()
}

private class MapHolder {
    var map: MapLibreMap? = null
    var layers: MapLayers? = null
    var limiter: CameraLimiter? = null
    var loadedDark: Boolean? = null
    var loadedOverlayId: String? = null
    var styleLoadGeneration: Long = 0L
    var lastCameraRequestId: Long = -1L
    var cameraSaveJob: Job? = null
    var isStarted: Boolean = false
    var isResumed: Boolean = false
    var isDestroyed: Boolean = false

    fun destroy(mapView: MapView) {
        cameraSaveJob?.cancel()
        cameraSaveJob = null
        if (isDestroyed) return
        if (isResumed) {
            mapView.onPause()
            isResumed = false
        }
        if (isStarted) {
            mapView.onStop()
            isStarted = false
        }
        mapView.onDestroy()
        isDestroyed = true
        layers = null
        limiter = null
        map = null
    }
}

private const val METERS_PER_POINT_AT_ZOOM_ZERO = 78_271.51696402048

/**
 * Stable Compose wrapper hosting a single [MapView] instance tied to [LocalLifecycleOwner].
 * The underlying [MapView] is never recreated when bottom sheets, focus, or live vehicle
 * positions change.
 */
@Composable
fun MapContainer(
    mapState: MapState,
    schedule: Schedule?,
    vehicleDelays: Map<String, Double>,
    busAnimator: BusAnimator,
    initialLatitude: Double,
    initialLongitude: Double,
    initialZoom: Double,
    cameraRequest: CameraRequest?,
    onMapTap: (MapTap) -> Unit,
    onCameraMoved: (latitude: Double, longitude: Double, zoom: Double) -> Unit,
    modifier: Modifier = Modifier,
    onCameraSnapshot: ((latitude: Double, longitude: Double, zoom: Double) -> Unit)? = null,
    onCameraRequestHandled: ((Long) -> Unit)? = null,
    leadingInsetDp: Double = 0.0,
    isWide: Boolean = false,
    onMapLongPress: ((latitude: Double, longitude: Double) -> Unit)? = null,
    sheetCoverDp: Double = 0.0,
    panelCoverDp: Double = 0.0,
    topOverlayDp: () -> Double = { 0.0 },
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val currentOnMapTap by rememberUpdatedState(onMapTap)
    val currentOnCameraMoved by rememberUpdatedState(onCameraMoved)
    val currentOnCameraSnapshot by rememberUpdatedState(onCameraSnapshot)
    val currentOnCameraRequestHandled by rememberUpdatedState(onCameraRequestHandled)
    val currentOnMapLongPress by rememberUpdatedState(onMapLongPress)
    val currentLeadingInsetDp by rememberUpdatedState(leadingInsetDp)
    val currentIsWide by rememberUpdatedState(isWide)
    val currentTopOverlayDp by rememberUpdatedState(topOverlayDp)
    val currentState by rememberUpdatedState(mapState)
    val currentSchedule by rememberUpdatedState(schedule)
    val currentDelays by rememberUpdatedState(vehicleDelays)

    val holder = remember { MapHolder() }
    var mapReady by remember { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var styleReadyVersion by remember { mutableIntStateOf(0) }

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        fun snapshotCamera(flushPendingSave: Boolean = false) {
            val pos = holder.map?.cameraPosition ?: return
            val target = pos.target ?: return
            if (target.latitude.isFinite() && target.longitude.isFinite() && pos.zoom.isFinite()) {
                currentOnCameraSnapshot?.invoke(target.latitude, target.longitude, pos.zoom)
                if (flushPendingSave && holder.cameraSaveJob?.isActive == true) {
                    holder.cameraSaveJob?.cancel()
                    holder.cameraSaveJob = null
                    currentOnCameraMoved(target.latitude, target.longitude, pos.zoom)
                }
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!holder.isDestroyed && !holder.isStarted) {
                        mapView.onStart()
                        holder.isStarted = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!holder.isDestroyed && !holder.isResumed) {
                        mapView.onResume()
                        holder.isResumed = true
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    snapshotCamera(flushPendingSave = true)
                    if (!holder.isDestroyed && holder.isResumed) {
                        mapView.onPause()
                        holder.isResumed = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    snapshotCamera(flushPendingSave = true)
                    if (!holder.isDestroyed && holder.isStarted) {
                        mapView.onStop()
                        holder.isStarted = false
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    snapshotCamera(flushPendingSave = true)
                    holder.destroy(mapView)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            snapshotCamera(flushPendingSave = true)
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.destroy(mapView)
        }
    }

    // The map's credits sit above the navigation bar, and the logo to the right of the wide layout's panel.
    val navigationBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    LaunchedEffect(mapReady, navigationBottom, leadingInsetDp) {
        val settings = holder.map?.uiSettings ?: return@LaunchedEffect
        val side = (12 * density).toInt()
        val bottom = navigationBottom + (4 * density).toInt()
        settings.setLogoMargins(side + (leadingInsetDp * density).toInt(), 0, 0, bottom)
        settings.setAttributionMargins(0, 0, side, bottom)
    }

    // Initialize MapLibreMap once
    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            if (holder.isDestroyed) return@getMapAsync
            holder.map = map
            map.uiSettings.apply {
                isCompassEnabled = true
                isLogoEnabled = true
                isAttributionEnabled = true
                attributionGravity = Gravity.BOTTOM or Gravity.END
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
            }
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(initialLatitude, initialLongitude))
                .zoom(initialZoom)
                .build()

            holder.limiter = CameraLimiter(map)

            map.addOnMapClickListener { latLng ->
                val activeLayers = holder.layers ?: return@addOnMapClickListener false
                val screenPt: PointF = map.projection.toScreenLocation(latLng)
                val tap = activeLayers.queryTap(map, screenPt)
                currentOnMapTap(tap)
                true
            }

            map.addOnMapLongClickListener { latLng ->
                val cb = currentOnMapLongPress ?: return@addOnMapLongClickListener false
                cb(latLng.latitude, latLng.longitude)
                true
            }

            map.addOnCameraIdleListener {
                if (holder.isDestroyed) return@addOnCameraIdleListener
                val immediatePos = map.cameraPosition
                val immediateTarget = immediatePos.target
                if (immediateTarget != null && immediateTarget.latitude.isFinite() && immediateTarget.longitude.isFinite() && immediatePos.zoom.isFinite()) {
                    currentOnCameraSnapshot?.invoke(immediateTarget.latitude, immediateTarget.longitude, immediatePos.zoom)
                }
                holder.cameraSaveJob?.cancel()
                holder.cameraSaveJob = coroutineScope.launch {
                    delay(600L)
                    if (holder.isDestroyed) return@launch
                    val pos = map.cameraPosition
                    val target = pos.target ?: return@launch
                    currentOnCameraMoved(target.latitude, target.longitude, pos.zoom)
                }
            }
            mapReady = true
        }
    }

    // Keep the camera around the bundled map, whatever the sheet or the panel covers. Declared before the camera requests,
    // so that a request made with the same change is the move that stands.
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current)
    LaunchedEffect(mapReady, viewSize, sheetCoverDp, panelCoverDp, statusTop) {
        if (!mapReady || holder.isDestroyed || viewSize == IntSize.Zero) return@LaunchedEffect
        holder.limiter?.setView(
            CameraLimit.Viewport(
                width = viewSize.width / density.toDouble(),
                height = viewSize.height / density.toDouble(),
                covers = CameraLimit.covers(sheetCoverDp, panelCoverDp, statusTop / density.toDouble()),
            ),
        )
    }

    // Load or reload style only when mapReady, dark mode, or overlay identity changes
    val isDark = mapState.prefs.isDark
    val overlay = mapState.overlay
    val overlayIdentity = overlay?.identity
    LaunchedEffect(mapReady, isDark, overlayIdentity) {
        if (!mapReady || holder.isDestroyed) return@LaunchedEffect
        val map = holder.map ?: return@LaunchedEffect
        if (holder.loadedDark == isDark &&
            holder.loadedOverlayId == overlayIdentity &&
            (overlay == null || holder.layers != null)
        ) {
            return@LaunchedEffect
        }

        val gen = ++holder.styleLoadGeneration
        val prepared = withContext(Dispatchers.IO) {
            BaseStyle.prepare(context, isDark)
        }
        if (holder.isDestroyed || gen != holder.styleLoadGeneration) return@LaunchedEffect

        map.setStyle(Style.Builder().fromJson(prepared.styleJson)) { loadedStyle ->
            if (holder.isDestroyed || gen != holder.styleLoadGeneration || !loadedStyle.isFullyLoaded) {
                return@setStyle
            }
            holder.loadedDark = isDark
            holder.loadedOverlayId = overlayIdentity
            if (overlay != null) {
                val layers = MapLayers(loadedStyle, overlay, density)
                holder.layers = layers
                layers.updateStyleAndFocus(currentState)
                layers.updateStops(currentState)
                layers.updateUserLocation(currentState)
                val nowSec = SystemClock.elapsedRealtime() / 1_000.0
                val liveState = if (currentState.buses.isNotEmpty()) {
                    val liveBuses = busAnimator.positions(nowSec).list
                    if (liveBuses.isNotEmpty()) currentState.copy(buses = liveBuses, nowSeconds = nowSec) else currentState
                } else {
                    currentState
                }
                layers.updateBuses(
                    state = liveState,
                    schedule = currentSchedule,
                    vehicleDelays = currentDelays,
                    now = Instant.now(),
                    includeIdle = true,
                )
            } else {
                holder.layers = null
            }
            styleReadyVersion++
        }
    }

    // Incremental layer updates when state changes (preserves animated bus positions!)
    LaunchedEffect(mapState, schedule, vehicleDelays, styleReadyVersion) {
        if (holder.isDestroyed) return@LaunchedEffect
        val layers = holder.layers ?: return@LaunchedEffect
        layers.updateStyleAndFocus(mapState)
        layers.updateStops(mapState)
        layers.updateUserLocation(mapState)
        val nowSec = SystemClock.elapsedRealtime() / 1_000.0
        val liveState = if (mapState.buses.isNotEmpty()) {
            val liveBuses = busAnimator.positions(nowSec).list
            if (liveBuses.isNotEmpty()) mapState.copy(buses = liveBuses, nowSeconds = nowSec) else mapState
        } else {
            mapState
        }
        layers.updateBuses(
            state = liveState,
            schedule = schedule,
            vehicleDelays = vehicleDelays,
            now = Instant.now(),
            includeIdle = true,
        )
    }

    // 20 FPS dead-reckoning & smooth-blend animation loop while buses are in motion and UI is visible
    LaunchedEffect(
        lifecycleOwner,
        mapState.buses,
        mapState.prefs.estimateBusPositions,
        mapState.prefs.smoothBusMovement,
        styleReadyVersion,
    ) {
        if (mapState.buses.isEmpty() || holder.isDestroyed) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive && !holder.isDestroyed) {
                delay(50L)
                if (holder.isDestroyed) break
                val layers = holder.layers ?: break
                val nowSec = SystemClock.elapsedRealtime() / 1_000.0
                val frame = busAnimator.positions(nowSec)
                layers.updateBuses(
                    state = currentState.copy(buses = frame.list, nowSeconds = nowSec),
                    schedule = currentSchedule,
                    vehicleDelays = currentDelays,
                    now = Instant.now(),
                    includeIdle = false,
                )
                if (frame.finished) break
            }
        }
    }

    // Handle camera requests (FlyTo / FitBounds)
    LaunchedEffect(cameraRequest, mapReady, styleReadyVersion) {
        if (!mapReady || holder.isDestroyed) return@LaunchedEffect
        val req = cameraRequest ?: return@LaunchedEffect
        val map = holder.map ?: return@LaunchedEffect
        val limiter = holder.limiter ?: return@LaunchedEffect
        if (req.id == holder.lastCameraRequestId) return@LaunchedEffect
        // A fit leaves room for the chips at the top, which are laid out by the same change that asked for it.
        if (req is CameraRequest.FitBounds) {
            withFrameNanos {}
            withFrameNanos {}
        }
        holder.lastCameraRequestId = req.id
        currentOnCameraRequestHandled?.invoke(req.id)

        fun animateFlyTo(
            coord: Coordinate,
            zoom: Double,
            bottomInsetDp: Double,
            leadingInsetDp: Double,
        ) {
            if (!coord.latitude.isFinite() || !coord.longitude.isFinite()) return
            if (coord.latitude < -90.0 || coord.latitude > 90.0 || coord.longitude < -180.0 || coord.longitude > 180.0) return
            val endZoom = max(zoom, limiter.minimumZoom)
            val cosLat = cos(Math.toRadians(coord.latitude)).coerceAtLeast(1e-4)
            val mppAtTargetZoom = (METERS_PER_POINT_AT_ZOOM_ZERO * cosLat) / 2.0.pow(endZoom)
            val center = CameraMath.flyCenter(
                latitude = coord.latitude,
                longitude = coord.longitude,
                metersPerPoint = mppAtTargetZoom,
                bottomInset = bottomInsetDp,
                leadingInset = leadingInsetDp,
            )
            if (!center.latitude.isFinite() || !center.longitude.isFinite()) return
            limiter.move(center, endZoom, 450)
        }

        when (req) {
            is CameraRequest.FlyTo -> {
                val targetZoom = maxOf(map.cameraPosition.zoom, req.minimumZoom)
                val effectiveLeading = if (req.leadingInsetDp > 0.0) req.leadingInsetDp else currentLeadingInsetDp
                val effectiveBottom = if (currentIsWide) 0.0 else req.bottomInsetDp
                animateFlyTo(
                    coord = req.coordinate,
                    zoom = targetZoom,
                    bottomInsetDp = effectiveBottom,
                    leadingInsetDp = effectiveLeading,
                )
            }
            is CameraRequest.FitBounds -> {
                val finite = req.coordinates.filter {
                    it.latitude.isFinite() && it.longitude.isFinite() &&
                        it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
                }
                if (finite.isEmpty()) return@LaunchedEffect

                val effectiveLeading = if (req.leadingInsetDp > 0.0) req.leadingInsetDp else currentLeadingInsetDp
                val effectiveWide = req.wide || currentIsWide
                val effectiveBottom = if (effectiveWide) 0.0 else req.bottomInsetDp

                val minLat = finite.minOf { it.latitude }
                val maxLat = finite.maxOf { it.latitude }
                val minLon = finite.minOf { it.longitude }
                val maxLon = finite.maxOf { it.longitude }
                val isSingleOrDegenerate = finite.size == 1 ||
                    (maxLat - minLat < 1e-6 && maxLon - minLon < 1e-6)

                if (isSingleOrDegenerate) {
                    animateFlyTo(
                        coord = finite.first(),
                        zoom = 15.0,
                        bottomInsetDp = effectiveBottom,
                        leadingInsetDp = effectiveLeading,
                    )
                } else {
                    val builder = LatLngBounds.Builder()
                    for (c in finite) {
                        builder.include(LatLng(c.latitude, c.longitude))
                    }
                    val viewportHeightDp = if (mapView.height > 0 && density > 0f) {
                        mapView.height / density.toDouble()
                    } else {
                        null
                    }
                    val pad = CameraMath.fitPadding(
                        bottomInset = effectiveBottom,
                        leadingInset = effectiveLeading,
                        wide = effectiveWide,
                        viewportHeightDp = viewportHeightDp,
                        topOverlay = currentTopOverlayDp(),
                    )
                    // Only for the zoom: the centre it gives comes with a camera padding.
                    val fitted = map.getCameraForLatLngBounds(
                        builder.build(),
                        intArrayOf(
                            (pad.left * density).roundToInt(),
                            (pad.top * density).roundToInt(),
                            (pad.right * density).roundToInt(),
                            (pad.bottom * density).roundToInt(),
                        ),
                    )
                    if (fitted == null) {
                        animateFlyTo(
                            coord = finite.first(),
                            zoom = 15.0,
                            bottomInsetDp = effectiveBottom,
                            leadingInsetDp = effectiveLeading,
                        )
                    } else {
                        val zoom = max(fitted.zoom, limiter.minimumZoom)
                        limiter.move(CameraMath.fitCenter(minLat, maxLat, minLon, maxLon, pad, zoom), zoom, 500)
                    }
                }
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier.onSizeChanged { viewSize = it },
    )
}

object MapDefaults {
    const val MADISON_LATITUDE: Double = 43.0731
    const val MADISON_LONGITUDE: Double = -89.4012
    const val MADISON_ZOOM: Double = 12.0
}
