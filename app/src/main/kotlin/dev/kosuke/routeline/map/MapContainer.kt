package dev.kosuke.routeline.map

import android.graphics.PointF
import android.os.SystemClock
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.time.Instant
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt

/** Camera animation command dispatched to [MapContainer]. */
sealed class CameraRequest {
    abstract val id: Long

    data class FlyTo(
        override val id: Long,
        val coordinate: Coordinate,
        val zoom: Double? = null,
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
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val currentOnMapTap by rememberUpdatedState(onMapTap)
    val currentOnCameraMoved by rememberUpdatedState(onCameraMoved)
    val currentState by rememberUpdatedState(mapState)
    val currentSchedule by rememberUpdatedState(schedule)
    val currentDelays by rememberUpdatedState(vehicleDelays)

    val holder = remember { MapHolder() }
    var mapReady by remember { mutableStateOf(false) }
    var styleReadyVersion by remember { mutableIntStateOf(0) }

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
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
                    if (!holder.isDestroyed && holder.isResumed) {
                        mapView.onPause()
                        holder.isResumed = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (!holder.isDestroyed && holder.isStarted) {
                        mapView.onStop()
                        holder.isStarted = false
                    }
                }
                Lifecycle.Event.ON_DESTROY -> holder.destroy(mapView)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.destroy(mapView)
        }
    }

    // Initialize MapLibreMap once
    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            if (holder.isDestroyed) return@getMapAsync
            holder.map = map
            map.uiSettings.apply {
                isCompassEnabled = true
                isLogoEnabled = false
                isAttributionEnabled = false
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
            }
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(initialLatitude, initialLongitude))
                .zoom(initialZoom)
                .build()

            map.addOnMapClickListener { latLng ->
                val activeLayers = holder.layers ?: return@addOnMapClickListener false
                val screenPt: PointF = map.projection.toScreenLocation(latLng)
                val tap = activeLayers.queryTap(map, screenPt)
                currentOnMapTap(tap)
                true
            }

            map.addOnCameraIdleListener {
                if (holder.isDestroyed) return@addOnCameraIdleListener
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
                layers.updateBuses(
                    state = currentState,
                    schedule = currentSchedule,
                    vehicleDelays = currentDelays,
                    now = Instant.now(),
                )
            } else {
                holder.layers = null
            }
            styleReadyVersion++
        }
    }

    // Incremental layer updates when state changes
    LaunchedEffect(mapState, schedule, vehicleDelays, styleReadyVersion) {
        if (holder.isDestroyed) return@LaunchedEffect
        val layers = holder.layers ?: return@LaunchedEffect
        layers.updateStyleAndFocus(mapState)
        layers.updateStops(mapState)
        layers.updateBuses(
            state = mapState,
            schedule = schedule,
            vehicleDelays = vehicleDelays,
            now = Instant.now(),
        )
    }

    // 20 FPS dead-reckoning & smooth-blend animation loop while buses are in motion
    LaunchedEffect(
        mapState.buses,
        mapState.prefs.estimateBusPositions,
        mapState.prefs.smoothBusMovement,
        styleReadyVersion,
    ) {
        if (mapState.buses.isEmpty() || holder.isDestroyed) return@LaunchedEffect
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
            )
            if (frame.finished) break
        }
    }

    // Handle camera requests (FlyTo / FitBounds)
    LaunchedEffect(cameraRequest, mapReady, styleReadyVersion) {
        if (!mapReady || holder.isDestroyed) return@LaunchedEffect
        val req = cameraRequest ?: return@LaunchedEffect
        val map = holder.map ?: return@LaunchedEffect
        if (req.id == holder.lastCameraRequestId) return@LaunchedEffect
        holder.lastCameraRequestId = req.id

        when (req) {
            is CameraRequest.FlyTo -> {
                val targetZoom = req.zoom ?: maxOf(map.cameraPosition.zoom, 15.0)
                val cosLat = cos(Math.toRadians(req.coordinate.latitude)).coerceAtLeast(1e-4)
                val mppAtTargetZoom = (METERS_PER_POINT_AT_ZOOM_ZERO * cosLat) / 2.0.pow(targetZoom)
                val center = CameraMath.flyCenter(
                    latitude = req.coordinate.latitude,
                    longitude = req.coordinate.longitude,
                    metersPerPoint = mppAtTargetZoom,
                    bottomInset = req.bottomInsetDp,
                    leadingInset = req.leadingInsetDp,
                )
                val pos = CameraPosition.Builder()
                    .target(LatLng(center.latitude, center.longitude))
                    .zoom(targetZoom)
                    .build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 450)
            }
            is CameraRequest.FitBounds -> {
                if (req.coordinates.size >= 2) {
                    val builder = LatLngBounds.Builder()
                    for (c in req.coordinates) {
                        if (c.latitude.isFinite() && c.longitude.isFinite()) {
                            builder.include(LatLng(c.latitude, c.longitude))
                        }
                    }
                    val pad = CameraMath.fitPadding(
                        bottomInset = req.bottomInsetDp,
                        leadingInset = req.leadingInsetDp,
                        wide = req.wide,
                    )
                    try {
                        val update = CameraUpdateFactory.newLatLngBounds(
                            builder.build(),
                            (pad.left * density).roundToInt(),
                            (pad.top * density).roundToInt(),
                            (pad.right * density).roundToInt(),
                            (pad.bottom * density).roundToInt(),
                        )
                        map.animateCamera(update, 500)
                    } catch (_: Exception) {
                        // Degenerate bounds fallback
                    }
                } else if (req.coordinates.size == 1) {
                    val c = req.coordinates.first()
                    if (c.latitude.isFinite() && c.longitude.isFinite()) {
                        map.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(LatLng(c.latitude, c.longitude), 15.0),
                            450,
                        )
                    }
                }
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
    )
}

object MapDefaults {
    const val MADISON_LATITUDE: Double = 43.0731
    const val MADISON_LONGITUDE: Double = -89.4012
    const val MADISON_ZOOM: Double = 12.0
}
