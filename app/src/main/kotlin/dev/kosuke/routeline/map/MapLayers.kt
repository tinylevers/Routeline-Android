package dev.kosuke.routeline.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.support.MapTheme
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.StopVisibility
import dev.kosuke.routeline.support.safeSecondsBetween
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Pure-JVM math helpers for map layer thickness, fleet-relative stale thresholds, and ring icons.
 */
object MapLayersMath {
    const val STALE_AFTER_SECONDS: Double = 75.0
    private const val STALE_HEADROOM_SECONDS: Double = 45.0

    /**
     * Scales route line thickness down on crowded shared corridors (`crowd > 3`), clamped to `[0.5, 1.0]`.
     */
    fun thickness(crowd: Double): Double {
        if (!crowd.isFinite() || crowd <= 3.0) return 1.0
        return (1.0 - (crowd - 3.0) * 0.04).coerceIn(0.5, 1.0)
    }

    /**
     * Computes the age threshold (in seconds) above which a bus is dimmed as stale, tracking
     * the fleet median age plus 45s so a feed-wide delay does not dim every bus at once.
     */
    fun staleLimit(ages: List<Double>): Double {
        val finite = ages.filter { it.isFinite() && it >= 0.0 }.sorted()
        if (finite.isEmpty()) return STALE_AFTER_SECONDS
        val median = finite[finite.size / 2]
        return maxOf(STALE_AFTER_SECONDS, median + STALE_HEADROOM_SECONDS)
    }

    /** Returns the style image ID for a bus direction ring (`"bus-ring-0"`, `"bus-ring-1"`, `"bus-ring-x"`). */
    fun ringImage(direction: Int?): String = when (direction) {
        0 -> "bus-ring-0"
        1 -> "bus-ring-1"
        else -> "bus-ring-x"
    }
}

/** Hit-test result from tapping the MapLibre map. */
sealed class MapTap {
    data class Bus(val vehicleId: String) : MapTap()
    data class Stop(val stopId: String) : MapTap()
    data class Routes(val routeIds: List<String>) : MapTap()
    data object Empty : MapTap()
}

/**
 * Builds and incrementally updates all MapLibre sources and layers for routes, stops, terminals,
 * journey polylines, and live buses (including dashed rings for dead-reckoned positions).
 */
class MapLayers(
    private val style: Style,
    private val overlay: MapOverlay,
    private val density: Float,
) {
    private data class FocusKey(
        val focus: MapFocus,
        val prefs: MapPreferences,
        val alertRoutes: Set<String>,
        val journeyLines: List<JourneyLine>,
        val journeyPins: List<JourneyPin>,
    )

    private data class StopsKey(
        val visibility: StopVisibility,
        val showStopNames: Boolean,
        val isDark: Boolean,
        val selectedStopId: String?,
        val highlightedStopIds: Set<String>,
        val focus: MapFocus,
    )

    private val routeLayerIds = ArrayList<String>(overlay.orderedRoutes.size * 2)
    private val busLayerIds = ArrayList<String>(overlay.orderedRoutes.size * 3 + 4)
    private val routesWithDetail = HashSet<String>()
    private val defaultRouteFeatures = HashMap<String, FeatureCollection>()
    private val overriddenRouteSources = HashSet<String>()
    private var lastFocusKey: FocusKey? = null
    private var lastStopsKey: StopsKey? = null
    private val nonEmptyBusSources = HashSet<String>()
    private var hadHighlights = false
    private var hadOffRoute = false
    private var hadStale = false
    private var hadSelectedBus = false
    private var shownUserLocation: Coordinate? = null

    init {
        registerBitmaps()
        setupSourcesAndLayers()
        addUserLocationLayers()
    }

    private fun registerBitmaps() {
        val scale = density.coerceAtLeast(1f)
        style.addImage("route-arrow", createRouteArrowBitmap(scale))
        style.addImage("stop-arrow", createStopArrowBitmap(scale))
        style.addImage("bus-ring-0", createDashedRingBitmap(scale, 0xFF0E4A7B.toInt()))
        style.addImage("bus-ring-1", createDashedRingBitmap(scale, 0xFF0F766E.toInt()))
        style.addImage("bus-ring-x", createDashedRingBitmap(scale, 0xFF64748B.toInt()))
    }

    private fun setupSourcesAndLayers() {
        val firstSymbolId = style.layers.firstOrNull { it is SymbolLayer }?.id

        fun addLayerBelowLabels(layer: org.maplibre.android.style.layers.Layer) {
            if (firstSymbolId != null) {
                style.addLayerBelow(layer, firstSymbolId)
            } else {
                style.addLayer(layer)
            }
        }

        // 1. Route sources and overview/detail casing + fill layers (below basemap symbol labels)
        val linesByRoute = overlay.data.lines.groupBy { it.routeId }
        val overviewByRoute = overlay.data.overview.groupBy { it.routeId }
        val detailByRoute = overlay.data.detail.groupBy { it.routeId }

        for (route in overlay.orderedRoutes.asReversed()) {
            val srcId = routeSourceId(route.id)
            val routeDetail = detailByRoute[route.id].orEmpty()
            val features = buildRouteFeatures(
                routeId = route.id,
                overview = overviewByRoute[route.id].orEmpty(),
                detail = routeDetail,
                fallbackLines = linesByRoute[route.id].orEmpty(),
            )
            if (features.any { it.getStringProperty("tier") == "t" }) {
                routesWithDetail.add(route.id)
            }
            val collection = FeatureCollection.fromFeatures(features)
            defaultRouteFeatures[route.id] = collection
            style.addSource(GeoJsonSource(srcId, collection))

            val routeCssColor = RouteColors.toCssHex(RouteColors.parseHex(route.colorHex))

            // Overview tier ("o")
            val overviewCasing = createRouteCasingLayer(
                layerId = routeCasingLayerId(route.id),
                sourceId = srcId,
                tier = "o",
            )
            addLayerBelowLabels(overviewCasing)

            val overviewFill = createRouteFillLayer(
                layerId = routeFillLayerId(route.id),
                sourceId = srcId,
                tier = "o",
                colorHex = routeCssColor,
            )
            addLayerBelowLabels(overviewFill)
            routeLayerIds.add(overviewFill.id)

            // Detail tier ("t") for zoom >= 15.85 crossfade
            val detailCasing = createRouteCasingLayer(
                layerId = routeDetailCasingLayerId(route.id),
                sourceId = srcId,
                tier = "t",
            ).apply {
                minZoom = 15.85f
            }
            addLayerBelowLabels(detailCasing)

            val detailFill = createRouteFillLayer(
                layerId = routeDetailFillLayerId(route.id),
                sourceId = srcId,
                tier = "t",
                colorHex = routeCssColor,
            ).apply {
                minZoom = 15.85f
            }
            addLayerBelowLabels(detailFill)
            routeLayerIds.add(detailFill.id)
        }

        // Route direction arrows along focused route
        style.addSource(GeoJsonSource(SRC_ROUTE_ARROWS, FeatureCollection.fromFeatures(emptyArray())))
        addLayerBelowLabels(
            SymbolLayer(LAYER_ROUTE_ARROWS, SRC_ROUTE_ARROWS).withProperties(
                PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                PropertyFactory.iconImage("route-arrow"),
                PropertyFactory.iconSize(0.85f),
                PropertyFactory.symbolSpacing(95f),
                PropertyFactory.iconAllowOverlap(false),
            ),
        )

        // Journey polyline source and layers
        style.addSource(GeoJsonSource(SRC_JOURNEY, FeatureCollection.fromFeatures(emptyArray())))
        addLayerBelowLabels(
            LineLayer(LAYER_JOURNEY_WALK, SRC_JOURNEY)
                .withFilter(Expression.eq(Expression.get("walk"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineColor("#64748B"),
                    PropertyFactory.lineWidth(4.0f),
                    PropertyFactory.lineDasharray(arrayOf(1.5f, 1.5f)),
                ),
        )
        addLayerBelowLabels(
            LineLayer(LAYER_JOURNEY_RIDE_CASING, SRC_JOURNEY)
                .withFilter(Expression.eq(Expression.get("walk"), Expression.literal(false)))
                .withProperties(
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineColor("#FFFFFF"),
                    PropertyFactory.lineWidth(7.5f),
                ),
        )
        addLayerBelowLabels(
            LineLayer(LAYER_JOURNEY_RIDE, SRC_JOURNEY)
                .withFilter(Expression.eq(Expression.get("walk"), Expression.literal(false)))
                .withProperties(
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineWidth(5.0f),
                ),
        )
        addLayerBelowLabels(
            SymbolLayer(LAYER_JOURNEY_ARROWS, SRC_JOURNEY)
                .withFilter(Expression.eq(Expression.get("walk"), Expression.literal(false)))
                .withProperties(
                    PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                    PropertyFactory.iconImage("route-arrow"),
                    PropertyFactory.iconSize(0.85f),
                    PropertyFactory.symbolSpacing(90f),
                    PropertyFactory.iconAllowOverlap(false),
                ),
        )
        style.addSource(GeoJsonSource(SRC_JOURNEY_PINS, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            CircleLayer(LAYER_JOURNEY_PINS, SRC_JOURNEY_PINS).withProperties(
                PropertyFactory.circleColor(
                    Expression.match(
                        Expression.get("kind"),
                        Expression.literal("#0E4A7B"),
                        Expression.stop("start", "#16A34A"),
                        Expression.stop("transfer", "#0E4A7B"),
                        Expression.stop("via", "#0F766E"),
                        Expression.stop("end", "#DC2626"),
                    ),
                ),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2.4f),
                PropertyFactory.circleRadius(7.2f),
            ),
        )
        style.addLayer(
            SymbolLayer(LAYER_JOURNEY_PIN_LABELS, SRC_JOURNEY_PINS).withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                PropertyFactory.textSize(11.5f),
                PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textColor("#0F172A"),
                PropertyFactory.textHaloColor("#FFFFFF"),
                PropertyFactory.textHaloWidth(1.4f),
                PropertyFactory.textOptional(true),
            ),
        )

        // 2. Stop sources & layers
        val allStopsFeatures = overlay.data.stops.mapNotNull { stop ->
            val pt = safePoint(stop.longitude, stop.latitude) ?: return@mapNotNull null
            Feature.fromGeometry(pt).apply {
                addStringProperty("id", stop.id)
                addStringProperty("name", stop.name)
                addStringProperty("code", stop.code)
                if (stop.facing != null) {
                    addNumberProperty("facing", stop.facing)
                    addNumberProperty("arrowRot", stop.facing - 90)
                }
            }
        }
        style.addSource(GeoJsonSource(SRC_STOPS, FeatureCollection.fromFeatures(allStopsFeatures)))
        style.addSource(GeoJsonSource(SRC_SELECTED_STOP, FeatureCollection.fromFeatures(emptyArray())))
        style.addSource(GeoJsonSource(SRC_HIGHLIGHT_STOPS, FeatureCollection.fromFeatures(emptyArray())))
        style.addSource(GeoJsonSource(SRC_TERMINALS, FeatureCollection.fromFeatures(emptyArray())))

        val stopsCircle = CircleLayer(LAYER_STOPS, SRC_STOPS).withProperties(
            PropertyFactory.circleColor("#FFFFFF"),
            PropertyFactory.circleStrokeColor("#334155"),
            PropertyFactory.circleStrokeWidth(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(13, 1.2f),
                    Expression.stop(16, 2.0f),
                ),
            ),
            PropertyFactory.circleRadius(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(13, 2.5f),
                    Expression.stop(15, 4.2f),
                    Expression.stop(17, 6.0f),
                ),
            ),
        ).apply { minZoom = 13.5f }
        style.addLayer(stopsCircle)

        val stopArrows = SymbolLayer(LAYER_STOP_ARROWS, SRC_STOPS)
            .withFilter(Expression.has("arrowRot"))
            .withProperties(
                PropertyFactory.iconImage("stop-arrow"),
                PropertyFactory.iconRotate(Expression.get("arrowRot")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconSize(0.75f),
            ).apply { minZoom = 14.5f }
        style.addLayer(stopArrows)

        val stopNames = SymbolLayer(LAYER_STOP_NAMES, SRC_STOPS).withProperties(
            PropertyFactory.textField(Expression.get("name")),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(11.0f),
            PropertyFactory.textOffset(arrayOf(0f, 1.15f)),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textColor("#1E293B"),
            PropertyFactory.textHaloColor("#FFFFFF"),
            PropertyFactory.textHaloWidth(1.2f),
            PropertyFactory.textOptional(true),
        ).apply { minZoom = 15.0f }
        style.addLayer(stopNames)

        style.addLayer(
            CircleLayer(LAYER_HIGHLIGHT_STOPS, SRC_HIGHLIGHT_STOPS).withProperties(
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleStrokeColor("#0E4A7B"),
                PropertyFactory.circleStrokeWidth(2.4f),
                PropertyFactory.circleRadius(5.5f),
            ),
        )

        // The first and last stop of the route in focus, in colours the lateness numbers and alerts do not use.
        style.addLayer(
            CircleLayer(LAYER_TERMINAL_START, SRC_TERMINALS)
                .withFilter(Expression.eq(Expression.get("start"), Expression.literal(true)))
                .withProperties(*terminalRing(1f, TERMINAL_START_COLOR)),
        )
        style.addLayer(
            CircleLayer(LAYER_TERMINAL_END, SRC_TERMINALS)
                .withFilter(Expression.eq(Expression.get("end"), Expression.literal(true)))
                .withProperties(*terminalRing(0.72f, "#000000")),
        )
        style.addLayer(
            SymbolLayer(LAYER_TERMINAL_LABELS, SRC_TERMINALS)
                .withFilter(Expression.neq(Expression.get("label"), Expression.literal("")))
                .withProperties(
                    PropertyFactory.textField(Expression.get("label")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                    PropertyFactory.textSize(12f),
                    PropertyFactory.textOffset(arrayOf(0f, -1.4f)),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_BOTTOM),
                    PropertyFactory.textAllowOverlap(true),
                    PropertyFactory.textIgnorePlacement(true),
                    PropertyFactory.textColor("#0F172A"),
                    PropertyFactory.textHaloColor("#FFFFFF"),
                    PropertyFactory.textHaloWidth(1.8f),
                ),
        )

        style.addLayer(
            CircleLayer(LAYER_SELECTED_STOP, SRC_SELECTED_STOP).withProperties(
                PropertyFactory.circleColor("#0E4A7B"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3.0f),
                PropertyFactory.circleRadius(8.0f),
            ),
        )

        // 3. Bus layers (idle, per-route live + dead-reckoned dashed rings, highlights, stale, selected)
        style.addSource(GeoJsonSource(SRC_BUS_IDLE, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            CircleLayer("bus-idle-ring", SRC_BUS_IDLE).withProperties(
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleRadius(12.5f),
                PropertyFactory.circleOpacity(0.9f),
            ),
        )
        style.addLayer(
            CircleLayer("bus-idle-dot", SRC_BUS_IDLE).withProperties(
                PropertyFactory.circleColor("#64748B"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(1.8f),
                PropertyFactory.circleRadius(10.0f),
            ),
        )
        style.addLayer(
            SymbolLayer("bus-idle-label", SRC_BUS_IDLE).withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                PropertyFactory.textSize(10.0f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ),
        )
        style.addLayer(
            SymbolLayer("bus-idle-tag", SRC_BUS_IDLE)
                .withFilter(Expression.has("tag"))
                .withProperties(
                    PropertyFactory.textField(Expression.get("tag")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                    PropertyFactory.textSize(9.5f),
                    PropertyFactory.textOffset(arrayOf(0f, 1.55f)),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                    PropertyFactory.textColor("#334155"),
                    PropertyFactory.textHaloColor("#FFFFFF"),
                    PropertyFactory.textHaloWidth(1.2f),
                    PropertyFactory.textAllowOverlap(true),
                ),
        )
        busLayerIds.add("bus-idle-dot")
        busLayerIds.add("bus-idle-label")

        style.addSource(GeoJsonSource(SRC_BUS_OFF_ROUTE, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            CircleLayer(LAYER_OFF_ROUTE, SRC_BUS_OFF_ROUTE).withProperties(
                PropertyFactory.circleColor("rgba(245, 158, 11, 0.18)"),
                PropertyFactory.circleStrokeColor("#D97706"),
                PropertyFactory.circleStrokeWidth(2.0f),
                PropertyFactory.circleRadius(17.5f),
            ),
        )

        style.addSource(GeoJsonSource(SRC_BUS_HIGHLIGHTS, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            CircleLayer(LAYER_BUS_LATE, SRC_BUS_HIGHLIGHTS)
                .withFilter(Expression.eq(Expression.get("hl"), Expression.literal("late")))
                .withProperties(
                    PropertyFactory.circleColor("rgba(220, 38, 38, 0.18)"),
                    PropertyFactory.circleStrokeColor("#DC2626"),
                    PropertyFactory.circleStrokeWidth(2.2f),
                    PropertyFactory.circleRadius(17.5f),
                ),
        )
        style.addLayer(
            CircleLayer(LAYER_BUS_EARLY, SRC_BUS_HIGHLIGHTS)
                .withFilter(Expression.eq(Expression.get("hl"), Expression.literal("early")))
                .withProperties(
                    PropertyFactory.circleColor("rgba(37, 99, 235, 0.18)"),
                    PropertyFactory.circleStrokeColor("#2563EB"),
                    PropertyFactory.circleStrokeWidth(2.2f),
                    PropertyFactory.circleRadius(17.5f),
                ),
        )

        for (route in overlay.orderedRoutes) {
            val bSrcId = busSourceId(route.id)
            val routeCssColor = RouteColors.toCssHex(RouteColors.parseHex(route.colorHex))
            style.addSource(GeoJsonSource(bSrcId, FeatureCollection.fromFeatures(emptyArray())))

            val estId = "bus-estimate-${route.id}"
            style.addLayer(
                SymbolLayer(estId, bSrcId)
                    .withFilter(Expression.eq(Expression.get("estimated"), Expression.literal(true)))
                    .withProperties(
                        PropertyFactory.iconImage(Expression.get("ringImg")),
                        PropertyFactory.iconSize(1.0f),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                    ),
            )

            val ringId = "bus-ring-${route.id}"
            style.addLayer(
                CircleLayer(ringId, bSrcId)
                    .withFilter(Expression.eq(Expression.get("estimated"), Expression.literal(false)))
                    .withProperties(
                        PropertyFactory.circleColor("#FFFFFF"),
                        PropertyFactory.circleRadius(14.5f),
                    ),
            )

            val dotId = "bus-dot-${route.id}"
            style.addLayer(
                CircleLayer(dotId, bSrcId).withProperties(
                    PropertyFactory.circleColor(routeCssColor),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleRadius(12.5f),
                ),
            )

            val labelId = "bus-label-${route.id}"
            style.addLayer(
                SymbolLayer(labelId, bSrcId).withProperties(
                    PropertyFactory.textField(Expression.get("label")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                    PropertyFactory.textSize(10.5f),
                    PropertyFactory.textColor("#FFFFFF"),
                    PropertyFactory.textAllowOverlap(true),
                    PropertyFactory.textIgnorePlacement(true),
                ),
            )

            val tagId = "bus-tag-${route.id}"
            style.addLayer(
                SymbolLayer(tagId, bSrcId)
                    .withFilter(Expression.has("tag"))
                    .withProperties(
                        PropertyFactory.textField(Expression.get("tag")),
                        PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                        PropertyFactory.textSize(9.5f),
                        PropertyFactory.textOffset(arrayOf(0f, 1.55f)),
                        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                        PropertyFactory.textColor("#1E293B"),
                        PropertyFactory.textHaloColor("#FFFFFF"),
                        PropertyFactory.textHaloWidth(1.2f),
                        PropertyFactory.textAllowOverlap(true),
                    ),
            )

            busLayerIds.add(dotId)
            busLayerIds.add(ringId)
            busLayerIds.add(labelId)
        }

        style.addSource(GeoJsonSource(SRC_BUS_STALE, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            CircleLayer(LAYER_BUS_STALE, SRC_BUS_STALE).withProperties(
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleOpacity(0.45f),
                PropertyFactory.circleRadius(13.5f),
            ),
        )

        style.addSource(GeoJsonSource(SRC_SELECTED_BUS, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            SymbolLayer(LAYER_SELECTED_BUS_ESTIMATE, SRC_SELECTED_BUS)
                .withFilter(Expression.eq(Expression.get("estimated"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.iconImage(Expression.get("ringImg")),
                    PropertyFactory.iconSize(1.2f),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
        )
        style.addLayer(
            CircleLayer(LAYER_SELECTED_BUS, SRC_SELECTED_BUS).withProperties(
                PropertyFactory.circleColor(Expression.get("fill")),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3.2f),
                PropertyFactory.circleRadius(15.5f),
            ),
        )
        style.addLayer(
            SymbolLayer(LAYER_SELECTED_BUS_LABEL, SRC_SELECTED_BUS).withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                PropertyFactory.textSize(11.5f),
                PropertyFactory.textColor(Expression.get("text")),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ),
        )
        busLayerIds.add(LAYER_SELECTED_BUS)
        busLayerIds.add(LAYER_SELECTED_BUS_LABEL)
    }

    private fun createRouteCasingLayer(
        layerId: String,
        sourceId: String,
        tier: String,
    ): LineLayer = LineLayer(layerId, sourceId)
        .withFilter(Expression.eq(Expression.get("tier"), Expression.literal(tier)))
        .withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineColor("#FFFFFF"),
            PropertyFactory.lineWidth(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(10, 2.8f),
                    Expression.stop(14, 5.2f),
                    Expression.stop(17, 7.8f),
                ),
            ),
            PropertyFactory.lineOffset(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(11, Expression.product(Expression.get("lane"), Expression.literal(1.6f))),
                    Expression.stop(15, Expression.product(Expression.get("lane"), Expression.literal(3.4f))),
                    Expression.stop(17, Expression.product(Expression.get("lane"), Expression.literal(4.6f))),
                ),
            ),
        )

    private fun createRouteFillLayer(
        layerId: String,
        sourceId: String,
        tier: String,
        colorHex: String,
    ): LineLayer = LineLayer(layerId, sourceId)
        .withFilter(Expression.eq(Expression.get("tier"), Expression.literal(tier)))
        .withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineColor(colorHex),
            PropertyFactory.lineWidth(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(10, Expression.product(Expression.get("thick"), Expression.literal(1.8f))),
                    Expression.stop(14, Expression.product(Expression.get("thick"), Expression.literal(3.4f))),
                    Expression.stop(17, Expression.product(Expression.get("thick"), Expression.literal(5.4f))),
                ),
            ),
            PropertyFactory.lineOffset(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(11, Expression.product(Expression.get("lane"), Expression.literal(1.6f))),
                    Expression.stop(15, Expression.product(Expression.get("lane"), Expression.literal(3.4f))),
                    Expression.stop(17, Expression.product(Expression.get("lane"), Expression.literal(4.6f))),
                ),
            ),
        )

    private fun buildRouteFeatures(
        routeId: String,
        overview: List<MapOverlayData.Line>,
        detail: List<MapOverlayData.Line>,
        fallbackLines: List<MapOverlayData.Line>,
    ): List<Feature> {
        val features = ArrayList<Feature>(overview.size + detail.size + fallbackLines.size)
        val sourceLines = if (overview.isNotEmpty()) overview else fallbackLines
        for (line in sourceLines) {
            val pts = line.coordinates.mapNotNull { safePoint(it.longitude, it.latitude) }
            if (pts.size < 2) continue
            features.add(
                Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                    addStringProperty("routeId", routeId)
                    addStringProperty("tier", "o")
                    addNumberProperty("dir", line.directionId)
                    addNumberProperty("lane", line.lane)
                    addNumberProperty("crowd", line.crowd)
                    addNumberProperty("thick", MapLayersMath.thickness(line.crowd))
                },
            )
        }
        for (line in detail) {
            val pts = line.coordinates.mapNotNull { safePoint(it.longitude, it.latitude) }
            if (pts.size < 2) continue
            features.add(
                Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                    addStringProperty("routeId", routeId)
                    addStringProperty("tier", "t")
                    addNumberProperty("dir", line.directionId)
                    addNumberProperty("lane", line.lane)
                    addNumberProperty("crowd", line.crowd)
                    addNumberProperty("thick", MapLayersMath.thickness(line.crowd))
                },
            )
        }
        return features
    }

    /** The rider's own position, drawn above everything else. */
    private fun addUserLocationLayers() {
        style.addSource(GeoJsonSource(SRC_USER, FeatureCollection.fromFeatures(emptyArray())))
        style.addLayer(
            CircleLayer(LAYER_USER_HALO, SRC_USER).withProperties(
                PropertyFactory.circleRadius(16f),
                PropertyFactory.circleColor(USER_COLOR),
                PropertyFactory.circleOpacity(0.2f),
            ),
        )
        style.addLayer(
            CircleLayer(LAYER_USER_DOT, SRC_USER).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor(USER_COLOR),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2.5f),
            ),
        )
    }

    fun updateUserLocation(state: MapState) {
        val here = state.userLocation
        if (here == shownUserLocation) return
        val source = style.getSourceAs<GeoJsonSource>(SRC_USER) ?: return
        val point = here?.let { safePoint(it.longitude, it.latitude) }
        source.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(point?.let { Feature.fromGeometry(it) })),
        )
        shownUserLocation = here
    }

    fun updateStyleAndFocus(state: MapState) {
        val key = FocusKey(
            focus = state.focus,
            prefs = state.prefs,
            alertRoutes = state.alertRoutes,
            journeyLines = state.journeyLines,
            journeyPins = state.journeyPins,
        )
        if (key == lastFocusKey) return
        lastFocusKey = key

        val theme = MapTheme.forMode(state.prefs.isDark)
        val casingHex = RouteColors.toCssHex(theme.routeCasing)
        val radius = state.prefs.markerSize.dp.toFloat()
        val ringScale = (radius / 13.0f).coerceAtLeast(0.75f)
        val selectedRingScale = ((radius + 2.5f) / 13.0f).coerceAtLeast(0.9f)
        val singleFocusedRoute = state.focus.routes.singleOrNull()
        val hasDirectionOrPatternFocus =
            singleFocusedRoute != null && (state.focus.direction != null || state.focus.headsign != null)

        // Restore any previously overridden route sources no longer filtered by direction/pattern
        val restoreIds = overriddenRouteSources.filter {
            !hasDirectionOrPatternFocus || it != singleFocusedRoute
        }
        for (rId in restoreIds) {
            defaultRouteFeatures[rId]?.let { defaultCol ->
                style.getSourceAs<GeoJsonSource>(routeSourceId(rId))?.setGeoJson(defaultCol)
            }
            overriddenRouteSources.remove(rId)
        }

        if (hasDirectionOrPatternFocus) {
            val polylines = overlay.polylines(
                route = singleFocusedRoute,
                direction = state.focus.direction,
                headsign = state.focus.headsign,
            )
            val filteredFeatures = polylines.mapNotNull { poly ->
                val pts = poly.mapNotNull { safePoint(it.longitude, it.latitude) }
                if (pts.size < 2) return@mapNotNull null
                Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                    addStringProperty("routeId", singleFocusedRoute)
                    addStringProperty("tier", "o")
                    addNumberProperty("lane", 0.0)
                    addNumberProperty("crowd", 1.0)
                    addNumberProperty("thick", 1.0)
                }
            }
            style.getSourceAs<GeoJsonSource>(routeSourceId(singleFocusedRoute))
                ?.setGeoJson(FeatureCollection.fromFeatures(filteredFeatures))
            overriddenRouteSources.add(singleFocusedRoute)
        }

        for (route in overlay.orderedRoutes) {
            val look = RouteLook.make(route, state)
            val vis = if (look.visible) Property.VISIBLE else Property.NONE
            val fillHex = RouteColors.toCssHex(look.fillColor)
            val textHex = RouteColors.toCssHex(look.textColor)
            val scale = look.widthScale.toFloat()
            val op = look.opacity.toFloat()
            val isRouteOverridden = route.id in overriddenRouteSources
            val useCrossfade = route.id in routesWithDetail && !isRouteOverridden

            val overviewOpacityExpr = if (useCrossfade) {
                Expression.interpolate(
                    Expression.linear(),
                    Expression.zoom(),
                    Expression.stop(15.85f, op),
                    Expression.stop(16.1f, 0.0f),
                )
            } else {
                Expression.literal(op)
            }

            val detailVis = if (useCrossfade) vis else Property.NONE
            val detailOpacityExpr = Expression.interpolate(
                Expression.linear(),
                Expression.zoom(),
                Expression.stop(15.85f, 0.0f),
                Expression.stop(16.1f, op),
            )

            style.getLayerAs<LineLayer>(routeCasingLayerId(route.id))?.setProperties(
                PropertyFactory.visibility(vis),
                PropertyFactory.lineColor(casingHex),
                PropertyFactory.lineOpacity(overviewOpacityExpr),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(10, 2.8f * scale),
                        Expression.stop(14, 5.2f * scale),
                        Expression.stop(17, 7.8f * scale),
                    ),
                ),
            )

            style.getLayerAs<LineLayer>(routeFillLayerId(route.id))?.let { fillLayer ->
                val dash = if (look.alerted) arrayOf(1.8f, 1.4f) else emptyArray()
                fillLayer.setProperties(
                    PropertyFactory.visibility(vis),
                    PropertyFactory.lineColor(fillHex),
                    PropertyFactory.lineOpacity(overviewOpacityExpr),
                    PropertyFactory.lineDasharray(dash),
                    PropertyFactory.lineWidth(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(10, Expression.product(Expression.get("thick"), Expression.literal(1.8f * scale))),
                            Expression.stop(14, Expression.product(Expression.get("thick"), Expression.literal(3.4f * scale))),
                            Expression.stop(17, Expression.product(Expression.get("thick"), Expression.literal(5.4f * scale))),
                        ),
                    ),
                )
            }

            style.getLayerAs<LineLayer>(routeDetailCasingLayerId(route.id))?.setProperties(
                PropertyFactory.visibility(detailVis),
                PropertyFactory.lineColor(casingHex),
                PropertyFactory.lineOpacity(detailOpacityExpr),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(10, 2.8f * scale),
                        Expression.stop(14, 5.2f * scale),
                        Expression.stop(17, 7.8f * scale),
                    ),
                ),
            )

            style.getLayerAs<LineLayer>(routeDetailFillLayerId(route.id))?.let { detailFill ->
                val dash = if (look.alerted) arrayOf(1.8f, 1.4f) else emptyArray()
                detailFill.setProperties(
                    PropertyFactory.visibility(detailVis),
                    PropertyFactory.lineColor(fillHex),
                    PropertyFactory.lineOpacity(detailOpacityExpr),
                    PropertyFactory.lineDasharray(dash),
                    PropertyFactory.lineWidth(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(10, Expression.product(Expression.get("thick"), Expression.literal(1.8f * scale))),
                            Expression.stop(14, Expression.product(Expression.get("thick"), Expression.literal(3.4f * scale))),
                            Expression.stop(17, Expression.product(Expression.get("thick"), Expression.literal(5.4f * scale))),
                        ),
                    ),
                )
            }

            style.getLayerAs<SymbolLayer>("bus-estimate-${route.id}")?.setProperties(
                PropertyFactory.iconSize(ringScale),
            )
            style.getLayerAs<CircleLayer>("bus-dot-${route.id}")?.setProperties(
                PropertyFactory.circleColor(fillHex),
                PropertyFactory.circleRadius(radius),
            )
            style.getLayerAs<CircleLayer>("bus-ring-${route.id}")?.setProperties(
                PropertyFactory.circleRadius(radius + 2.0f),
            )
            val busLabelVis = if (state.prefs.showRouteNameOnBuses) Property.VISIBLE else Property.NONE
            val labelTextHex = RouteColors.toCssHex(theme.labelText)
            val labelHaloHex = RouteColors.toCssHex(theme.labelHalo)
            style.getLayerAs<SymbolLayer>("bus-label-${route.id}")?.setProperties(
                PropertyFactory.textColor(textHex),
                PropertyFactory.visibility(busLabelVis),
            )
            style.getLayerAs<SymbolLayer>("bus-tag-${route.id}")?.setProperties(
                PropertyFactory.textColor(labelTextHex),
                PropertyFactory.textHaloColor(labelHaloHex),
            )
        }

        val labelTextHex = RouteColors.toCssHex(theme.labelText)
        val labelHaloHex = RouteColors.toCssHex(theme.labelHalo)
        val busLabelVis = if (state.prefs.showRouteNameOnBuses) Property.VISIBLE else Property.NONE
        style.getLayerAs<SymbolLayer>("bus-idle-label")?.setProperties(
            PropertyFactory.visibility(busLabelVis),
        )
        style.getLayerAs<SymbolLayer>("bus-idle-tag")?.setProperties(
            PropertyFactory.textColor(labelTextHex),
            PropertyFactory.textHaloColor(labelHaloHex),
        )
        style.getLayerAs<SymbolLayer>(LAYER_SELECTED_BUS_LABEL)?.setProperties(
            PropertyFactory.visibility(busLabelVis),
        )

        style.getLayerAs<SymbolLayer>(LAYER_SELECTED_BUS_ESTIMATE)?.setProperties(
            PropertyFactory.iconSize(selectedRingScale),
        )
        style.getLayerAs<CircleLayer>(LAYER_SELECTED_BUS)?.setProperties(
            PropertyFactory.circleRadius(radius + 2.5f),
        )
        style.getLayerAs<CircleLayer>(LAYER_BUS_STALE)?.setProperties(
            PropertyFactory.circleRadius(radius + 1.0f),
        )
        style.getLayerAs<CircleLayer>(LAYER_OFF_ROUTE)?.setProperties(
            PropertyFactory.circleRadius(radius + 4.5f),
        )
        style.getLayerAs<CircleLayer>(LAYER_BUS_LATE)?.setProperties(
            PropertyFactory.circleRadius(radius + 4.5f),
        )
        style.getLayerAs<CircleLayer>(LAYER_BUS_EARLY)?.setProperties(
            PropertyFactory.circleRadius(radius + 4.5f),
        )

        // Focused route arrows
        val arrowFeatures = ArrayList<Feature>()
        if (state.focus.routes.size == 1) {
            val focusedRouteId = state.focus.routes.first()
            val polylines = overlay.polylines(
                route = focusedRouteId,
                direction = state.focus.direction,
                headsign = state.focus.headsign,
            )
            for (poly in polylines) {
                val pts = poly.mapNotNull { safePoint(it.longitude, it.latitude) }
                if (pts.size >= 2) {
                    arrowFeatures.add(Feature.fromGeometry(LineString.fromLngLats(pts)))
                }
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_ROUTE_ARROWS)
            ?.setGeoJson(FeatureCollection.fromFeatures(arrowFeatures))

        // Journey lines & pins
        style.getLayerAs<LineLayer>(LAYER_JOURNEY_RIDE_CASING)?.setProperties(
            PropertyFactory.lineColor(casingHex),
        )
        val journeyFeatures = state.journeyLines.mapNotNull { j ->
            val pts = j.coordinates.mapNotNull { safePoint(it.longitude, it.latitude) }
            if (pts.size < 2) return@mapNotNull null
            Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                addBooleanProperty("walk", j.isWalking)
                addStringProperty("color", RouteColors.toCssHex(RouteColors.parseHex(j.colorHex)))
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_JOURNEY)
            ?.setGeoJson(FeatureCollection.fromFeatures(journeyFeatures))

        val pinFeatures = state.journeyPins.mapNotNull { pin ->
            val pt = safePoint(pin.coordinate.longitude, pin.coordinate.latitude) ?: return@mapNotNull null
            Feature.fromGeometry(pt).apply {
                addStringProperty("kind", pin.kind.wireName)
                addStringProperty("label", pin.label)
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_JOURNEY_PINS)
            ?.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))
        style.getLayerAs<SymbolLayer>(LAYER_JOURNEY_PIN_LABELS)?.setProperties(
            PropertyFactory.textColor(RouteColors.toCssHex(theme.labelText)),
            PropertyFactory.textHaloColor(RouteColors.toCssHex(theme.labelHalo)),
        )
    }

    fun updateStops(state: MapState) {
        val key = StopsKey(
            visibility = state.prefs.stopVisibility,
            showStopNames = state.prefs.showStopNames,
            isDark = state.prefs.isDark,
            selectedStopId = state.selectedStopId,
            highlightedStopIds = state.highlightedStopIds,
            focus = state.focus,
        )
        if (key == lastStopsKey) return
        lastStopsKey = key

        val theme = MapTheme.forMode(state.prefs.isDark)
        val stopsLayer = style.getLayerAs<CircleLayer>(LAYER_STOPS)
        val stopNamesLayer = style.getLayerAs<SymbolLayer>(LAYER_STOP_NAMES)
        val stopArrowsLayer = style.getLayerAs<SymbolLayer>(LAYER_STOP_ARROWS)

        val vis = if (state.prefs.stopVisibility == StopVisibility.HIDDEN) Property.NONE else Property.VISIBLE
        val namesVis = if (state.prefs.stopVisibility == StopVisibility.HIDDEN || !state.prefs.showStopNames) {
            Property.NONE
        } else {
            Property.VISIBLE
        }
        val minZ = if (state.prefs.stopVisibility == StopVisibility.ALWAYS) 11.0f else 13.5f

        stopsLayer?.apply {
            minZoom = minZ
            setProperties(
                PropertyFactory.visibility(vis),
                PropertyFactory.circleColor(RouteColors.toCssHex(theme.stopFill)),
                PropertyFactory.circleStrokeColor(RouteColors.toCssHex(theme.stopStroke)),
            )
        }
        stopArrowsLayer?.setProperties(PropertyFactory.visibility(vis))
        stopNamesLayer?.setProperties(
            PropertyFactory.visibility(namesVis),
            PropertyFactory.textColor(RouteColors.toCssHex(theme.labelText)),
            PropertyFactory.textHaloColor(RouteColors.toCssHex(theme.labelHalo)),
        )
        style.getLayerAs<CircleLayer>(LAYER_TERMINAL_END)?.setProperties(
            PropertyFactory.circleStrokeColor(RouteColors.toCssHex(theme.stopStroke)),
        )
        style.getLayerAs<SymbolLayer>(LAYER_TERMINAL_LABELS)?.setProperties(
            PropertyFactory.textColor(RouteColors.toCssHex(theme.labelText)),
            PropertyFactory.textHaloColor(RouteColors.toCssHex(theme.labelHalo)),
        )

        val selectedFeature = state.selectedStopId?.let { overlay.stops[it] }?.let { stop ->
            val pt = safePoint(stop.longitude, stop.latitude) ?: return@let null
            listOf(
                Feature.fromGeometry(pt).apply {
                    addStringProperty("id", stop.id)
                },
            )
        }.orEmpty()
        style.getSourceAs<GeoJsonSource>(SRC_SELECTED_STOP)
            ?.setGeoJson(FeatureCollection.fromFeatures(selectedFeature))

        val highlightIds = when {
            state.highlightedStopIds.isNotEmpty() -> state.highlightedStopIds
            state.focus.highlightedStops.isNotEmpty() -> state.focus.highlightedStops
            state.focus.headsignStops.isNotEmpty() -> state.focus.headsignStops
            state.focus.routes.size == 1 -> overlay.network.stops(
                route = state.focus.routes.first(),
                direction = state.focus.direction,
            )
            else -> emptySet()
        }
        val highlightFeatures = highlightIds.mapNotNull { id ->
            val stop = overlay.stops[id] ?: return@mapNotNull null
            val pt = safePoint(stop.longitude, stop.latitude) ?: return@mapNotNull null
            Feature.fromGeometry(pt).apply {
                addStringProperty("id", stop.id)
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_HIGHLIGHT_STOPS)
            ?.setGeoJson(FeatureCollection.fromFeatures(highlightFeatures))

        setTerminals(state, overlay, style)
    }

    /**
     * Rings the first and last stop of the route in focus (of one destination when one is chosen). A route with several
     * destinations in a direction labels each end with the pattern that starts or ends there ("D1", "D2").
     */
    private fun setTerminals(state: MapState, overlay: MapOverlay, style: Style) {
        val focus = state.focus
        val starts = HashMap<String, MutableList<String>>()
        val ends = HashMap<String, MutableList<String>>()
        val routeId = focus.routes.singleOrNull()
        if (routeId != null && focus.label == null && state.highlightedStopIds.isEmpty()) {
            val patterns = overlay.network.patternsOf(routeId, focus.direction)
                .filter { focus.headsign == null || it.headsign == focus.headsign }
            val several = patterns.groupingBy { it.direction }.eachCount()
            val name = overlay.routes[routeId]?.shortName ?: routeId
            for (pattern in patterns) {
                val label = if ((several[pattern.direction] ?: 0) > 1) pattern.number?.let { name + it }.orEmpty() else ""
                if (pattern.first.isNotEmpty()) starts.getOrPut(pattern.first) { mutableListOf() }.add(label)
                if (pattern.last.isNotEmpty()) ends.getOrPut(pattern.last) { mutableListOf() }.add(label)
            }
        }
        val features = (starts.keys + ends.keys).sorted().mapNotNull { stopId ->
            val stop = overlay.stops[stopId] ?: return@mapNotNull null
            val point = safePoint(stop.longitude, stop.latitude) ?: return@mapNotNull null
            val labels = (starts[stopId].orEmpty() + ends[stopId].orEmpty()).filter { it.isNotEmpty() }.distinct().sorted()
            Feature.fromGeometry(point).apply {
                addStringProperty("id", stop.id)
                addBooleanProperty("start", stopId in starts)
                addBooleanProperty("end", stopId in ends)
                addStringProperty("label", labels.joinToString(" "))
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_TERMINALS)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    fun updateBuses(
        state: MapState,
        schedule: Schedule?,
        vehicleDelays: Map<String, Double>,
        now: Instant,
        includeIdle: Boolean = true,
    ) {
        val byRoute = HashMap<String, MutableList<Feature>>()
        val highlightFeatures = ArrayList<Feature>()
        val offRouteFeatures = ArrayList<Feature>()
        val staleFeatures = ArrayList<Feature>()
        val selectedFeatures = ArrayList<Feature>()

        val ages = state.buses.mapNotNull { drawn ->
            drawn.vehicle.timestamp?.let { ts ->
                safeSecondsBetween(ts, now).takeIf { it.isFinite() }?.coerceAtLeast(0.0)
            }
        }
        val staleThreshold = MapLayersMath.staleLimit(ages)

        for (drawn in state.buses) {
            val pt = safePoint(drawn.coordinate.longitude, drawn.coordinate.latitude) ?: continue
            val v = drawn.vehicle
            val trip = schedule?.trips?.get(v.tripId)
            val routeId = (trip?.routeId ?: v.routeId).takeIf { it in overlay.routes } ?: continue
            val routeInfo = overlay.routes[routeId] ?: continue
            val directionId = trip?.directionId ?: v.directionId
            val headsign = trip?.headsign ?: ""
            val directionName = trip?.directionName ?: ""

            val patternNum = BusMetadata.pattern(headsign)
            val badgeLabel = if (patternNum != null) {
                "${routeInfo.shortName}\u00B7$patternNum"
            } else {
                routeInfo.shortName
            }
            val headingTag = BusMetadata.heading(directionName)
            val ringImg = MapLayersMath.ringImage(directionId)

            val isSelected = v.id == state.selectedVehicleId
            val shownNormally = FocusRules.focusShows(state.focus, v.id, routeId, directionId, headsign) &&
                !(routeId in state.prefs.hiddenRoutes && routeId !in state.focus.routes)

            if (isSelected) {
                val look = RouteLook.make(routeInfo, state)
                selectedFeatures.add(
                    Feature.fromGeometry(pt).apply {
                        addStringProperty("id", v.id)
                        addStringProperty("label", badgeLabel)
                        addStringProperty("fill", RouteColors.toCssHex(look.fillColor))
                        addStringProperty("text", RouteColors.toCssHex(look.textColor))
                        addBooleanProperty("estimated", drawn.estimated)
                        addStringProperty("ringImg", ringImg)
                    },
                )
            }

            if (!isSelected && !shownNormally) {
                continue
            }

            if (shownNormally) {
                val feature = Feature.fromGeometry(pt).apply {
                    addStringProperty("id", v.id)
                    addStringProperty("routeId", routeId)
                    addStringProperty("label", badgeLabel)
                    addBooleanProperty("estimated", drawn.estimated)
                    addStringProperty("ringImg", ringImg)
                    if (headingTag != null) {
                        addStringProperty("tag", headingTag)
                    }
                }
                byRoute.getOrPut(routeId) { ArrayList() }.add(feature)
            }

            val hl = state.focus.highlightedBuses[v.id]
            val delaySec = vehicleDelays[v.id]?.takeIf { it.isFinite() }
            when {
                hl == BusHighlight.LATE || (delaySec != null && delaySec > 300.0) -> {
                    highlightFeatures.add(
                        Feature.fromGeometry(pt).apply {
                            addStringProperty("id", v.id)
                            addStringProperty("hl", "late")
                        },
                    )
                }
                hl == BusHighlight.EARLY || (delaySec != null && delaySec < -120.0) -> {
                    highlightFeatures.add(
                        Feature.fromGeometry(pt).apply {
                            addStringProperty("id", v.id)
                            addStringProperty("hl", "early")
                        },
                    )
                }
            }

            if (v.id in state.offRouteVehicleIds) {
                offRouteFeatures.add(Feature.fromGeometry(pt).apply { addStringProperty("id", v.id) })
            }

            val ageSec = v.timestamp?.let { ts ->
                safeSecondsBetween(ts, now).takeIf { it.isFinite() }?.coerceAtLeast(0.0)
            } ?: 0.0
            if (ageSec > staleThreshold) {
                staleFeatures.add(Feature.fromGeometry(pt).apply { addStringProperty("id", v.id) })
            }
        }

        // If the selected vehicle is an idle/layover bus, highlight it on SRC_SELECTED_BUS so it never vanishes.
        if (selectedFeatures.isEmpty() && state.selectedVehicleId != null) {
            val selectedIdle = state.idleBuses.firstOrNull { it.vehicleId == state.selectedVehicleId }
            val pt = selectedIdle?.let { safePoint(it.coordinate.longitude, it.coordinate.latitude) }
            if (selectedIdle != null && pt != null) {
                selectedFeatures.add(
                    Feature.fromGeometry(pt).apply {
                        addStringProperty("id", selectedIdle.vehicleId)
                        addStringProperty("label", selectedIdle.nextRouteShortName ?: "!")
                        addStringProperty("fill", "#64748B")
                        addStringProperty("text", "#FFFFFF")
                        addBooleanProperty("estimated", false)
                        addStringProperty("ringImg", MapLayersMath.ringImage(null))
                    },
                )
            }
        }

        // Only serialize GeoJSON for route sources that have active buses or transitioned to empty.
        for (route in overlay.orderedRoutes) {
            val list = byRoute[route.id]
            val srcId = busSourceId(route.id)
            if (!list.isNullOrEmpty()) {
                nonEmptyBusSources.add(srcId)
                style.getSourceAs<GeoJsonSource>(srcId)
                    ?.setGeoJson(FeatureCollection.fromFeatures(list))
            } else if (nonEmptyBusSources.remove(srcId)) {
                style.getSourceAs<GeoJsonSource>(srcId)
                    ?.setGeoJson(EMPTY_COLLECTION)
            }
        }

        if (includeIdle) {
            val idleFeatures = if (state.focus.isActive) {
                emptyList()
            } else {
                state.idleBuses.mapNotNull { idle ->
                    if (idle.vehicleId == state.selectedVehicleId) return@mapNotNull null
                    val pt = safePoint(idle.coordinate.longitude, idle.coordinate.latitude) ?: return@mapNotNull null
                    Feature.fromGeometry(pt).apply {
                        addStringProperty("id", idle.vehicleId)
                        addStringProperty("label", idle.nextRouteShortName ?: "!")
                        idle.departureClock?.let { addStringProperty("tag", it) }
                    }
                }
            }
            style.getSourceAs<GeoJsonSource>(SRC_BUS_IDLE)
                ?.setGeoJson(FeatureCollection.fromFeatures(idleFeatures))
        }

        if (highlightFeatures.isNotEmpty() || hadHighlights) {
            hadHighlights = highlightFeatures.isNotEmpty()
            style.getSourceAs<GeoJsonSource>(SRC_BUS_HIGHLIGHTS)
                ?.setGeoJson(if (hadHighlights) FeatureCollection.fromFeatures(highlightFeatures) else EMPTY_COLLECTION)
        }
        if (offRouteFeatures.isNotEmpty() || hadOffRoute) {
            hadOffRoute = offRouteFeatures.isNotEmpty()
            style.getSourceAs<GeoJsonSource>(SRC_BUS_OFF_ROUTE)
                ?.setGeoJson(if (hadOffRoute) FeatureCollection.fromFeatures(offRouteFeatures) else EMPTY_COLLECTION)
        }
        if (staleFeatures.isNotEmpty() || hadStale) {
            hadStale = staleFeatures.isNotEmpty()
            style.getSourceAs<GeoJsonSource>(SRC_BUS_STALE)
                ?.setGeoJson(if (hadStale) FeatureCollection.fromFeatures(staleFeatures) else EMPTY_COLLECTION)
        }
        if (selectedFeatures.isNotEmpty() || hadSelectedBus) {
            hadSelectedBus = selectedFeatures.isNotEmpty()
            style.getSourceAs<GeoJsonSource>(SRC_SELECTED_BUS)
                ?.setGeoJson(if (hadSelectedBus) FeatureCollection.fromFeatures(selectedFeatures) else EMPTY_COLLECTION)
        }
    }

    /**
     * Queries interactive map layers around [screenPoint] using priority:
     * 1. Bus markers (`30dp` box)
     * 2. Stop dots (`26dp` box)
     * 3. Route polylines (`14dp` box)
     */
    fun queryTap(map: MapLibreMap, screenPoint: PointF): MapTap {
        if (busLayerIds.isNotEmpty()) {
            val busHalf = 15f * density
            val busBox = RectF(
                screenPoint.x - busHalf,
                screenPoint.y - busHalf,
                screenPoint.x + busHalf,
                screenPoint.y + busHalf,
            )
            val busHits = map.queryRenderedFeatures(busBox, *busLayerIds.toTypedArray())
            for (feature in busHits) {
                val id = feature.getStringProperty("id")
                if (!id.isNullOrBlank()) return MapTap.Bus(id)
            }
        }

        val stopHalf = 13f * density
        val stopBox = RectF(
            screenPoint.x - stopHalf,
            screenPoint.y - stopHalf,
            screenPoint.x + stopHalf,
            screenPoint.y + stopHalf,
        )
        val stopHits = map.queryRenderedFeatures(
            stopBox,
            LAYER_SELECTED_STOP,
            LAYER_TERMINAL_START,
            LAYER_TERMINAL_END,
            LAYER_HIGHLIGHT_STOPS,
            LAYER_STOPS,
        )
        for (feature in stopHits) {
            val id = feature.getStringProperty("id")
            if (!id.isNullOrBlank()) return MapTap.Stop(id)
        }

        if (routeLayerIds.isNotEmpty()) {
            val routeHalf = 7f * density
            val routeBox = RectF(
                screenPoint.x - routeHalf,
                screenPoint.y - routeHalf,
                screenPoint.x + routeHalf,
                screenPoint.y + routeHalf,
            )
            val routeHits = map.queryRenderedFeatures(routeBox, *routeLayerIds.toTypedArray())
            val hitRoutes = LinkedHashSet<String>()
            for (feature in routeHits) {
                val rId = feature.getStringProperty("routeId")
                if (!rId.isNullOrBlank()) hitRoutes.add(rId)
            }
            if (hitRoutes.isNotEmpty()) {
                return MapTap.Routes(hitRoutes.toList())
            }
        }

        return MapTap.Empty
    }

    /** A hollow ring that grows with the zoom level. */
    private fun terminalRing(scale: Float, color: String): Array<PropertyValue<*>> = arrayOf(
        PropertyFactory.circleOpacity(0f),
        PropertyFactory.circleStrokeColor(color),
        PropertyFactory.circleStrokeWidth(3.5f),
        PropertyFactory.circleRadius(
            Expression.interpolate(
                Expression.linear(),
                Expression.zoom(),
                Expression.stop(10, 6f * scale),
                Expression.stop(14, 11f * scale),
                Expression.stop(17, 15f * scale),
            ),
        ),
    )

    private fun safePoint(lon: Double, lat: Double): Point? {
        if (!lon.isFinite() || !lat.isFinite()) return null
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return null
        return Point.fromLngLat(lon, lat)
    }

    private fun createRouteArrowBitmap(scale: Float): Bitmap {
        val size = (16f * scale).roundToInt().coerceAtLeast(16)
        val bmp = createBitmap(size, size)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply {
            moveTo(size * 0.30f, size * 0.22f)
            lineTo(size * 0.72f, size * 0.50f)
            lineTo(size * 0.30f, size * 0.78f)
        }
        canvas.drawPath(path, paint)
        return bmp
    }

    private fun createStopArrowBitmap(scale: Float): Bitmap {
        val size = (18f * scale).roundToInt().coerceAtLeast(18)
        val bmp = createBitmap(size, size)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF334155.toInt()
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(size * 0.92f, size * 0.50f)
            lineTo(size * 0.62f, size * 0.32f)
            lineTo(size * 0.62f, size * 0.68f)
            close()
        }
        canvas.drawPath(path, paint)
        return bmp
    }

    private fun createDashedRingBitmap(scale: Float, strokeColor: Int): Bitmap {
        val size = (34f * scale).roundToInt().coerceAtLeast(34)
        val bmp = createBitmap(size, size)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
            pathEffect = DashPathEffect(floatArrayOf(4.2f * scale, 3.0f * scale), 0f)
        }
        val radius = (size * 0.5f) - (2.4f * scale)
        canvas.drawCircle(size * 0.5f, size * 0.5f, radius, paint)
        return bmp
    }

    private companion object {
        const val SRC_USER = "user-location-src"
        const val LAYER_USER_HALO = "user-location-halo"
        const val LAYER_USER_DOT = "user-location-dot"
        const val USER_COLOR = "#2563EB"

        const val SRC_ROUTE_ARROWS = "route-arrows-src"
        const val LAYER_ROUTE_ARROWS = "route-arrows"

        const val SRC_JOURNEY = "journey-src"
        const val SRC_JOURNEY_PINS = "journey-pins-src"
        const val LAYER_JOURNEY_WALK = "journey-walk"
        const val LAYER_JOURNEY_RIDE_CASING = "journey-ride-casing"
        const val LAYER_JOURNEY_RIDE = "journey-ride"
        const val LAYER_JOURNEY_ARROWS = "journey-arrows"
        const val LAYER_JOURNEY_PINS = "journey-pins"
        const val LAYER_JOURNEY_PIN_LABELS = "journey-pin-labels"

        const val SRC_STOPS = "stops-src"
        const val SRC_SELECTED_STOP = "selected-stop-src"
        const val SRC_HIGHLIGHT_STOPS = "highlight-stops-src"
        const val SRC_TERMINALS = "terminals-src"
        const val TERMINAL_START_COLOR = "#AF52DE"

        const val LAYER_STOPS = "stops"
        const val LAYER_STOP_ARROWS = "stop-arrows"
        const val LAYER_STOP_NAMES = "stop-names"
        const val LAYER_HIGHLIGHT_STOPS = "highlight-stops"
        const val LAYER_TERMINAL_START = "terminal-start"
        const val LAYER_TERMINAL_END = "terminal-end"
        const val LAYER_TERMINAL_LABELS = "terminal-labels"
        const val LAYER_SELECTED_STOP = "selected-stop"

        const val SRC_BUS_IDLE = "bus-idle-src"
        const val SRC_BUS_OFF_ROUTE = "bus-off-route-src"
        const val SRC_BUS_HIGHLIGHTS = "bus-highlights-src"
        const val SRC_BUS_STALE = "bus-stale-src"
        const val SRC_SELECTED_BUS = "selected-bus-src"

        const val LAYER_OFF_ROUTE = "off-route"
        const val LAYER_BUS_LATE = "bus-late"
        const val LAYER_BUS_EARLY = "bus-early"
        const val LAYER_BUS_STALE = "bus-stale"
        const val LAYER_SELECTED_BUS_ESTIMATE = "selected-bus-estimate"
        const val LAYER_SELECTED_BUS = "selected-bus"
        const val LAYER_SELECTED_BUS_LABEL = "selected-bus-label"

        fun routeSourceId(routeId: String): String = "route-src-$routeId"
        fun routeCasingLayerId(routeId: String): String = "route-casing-$routeId"
        fun routeFillLayerId(routeId: String): String = "route-$routeId"
        fun routeDetailCasingLayerId(routeId: String): String = "route-detail-casing-$routeId"
        fun routeDetailFillLayerId(routeId: String): String = "route-detail-$routeId"
        fun busSourceId(routeId: String): String = "bus-src-$routeId"

        private val EMPTY_COLLECTION: FeatureCollection = FeatureCollection.fromFeatures(emptyList())
    }
}
