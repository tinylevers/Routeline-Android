package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.support.MapTheme
import dev.kosuke.routeline.support.MarkerSize
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.StopVisibility

/** Subset of user preferences affecting map layer styling. */
data class MapPreferences(
    val isDark: Boolean = false,
    val palette: RoutePalette = RoutePalette.AGENCY,
    val lineWidthScale: Double = 1.0,
    val stopVisibility: StopVisibility = StopVisibility.ZOOMED,
    val markerSize: MarkerSize = MarkerSize.MEDIUM,
    val focusStyle: FocusStyle = FocusStyle.DIM,
    val focusFade: Double = 0.08,
    val hiddenRoutes: Set<String> = emptySet(),
    val estimateBusPositions: Boolean = true,
    val smoothBusMovement: Boolean = true,
    val showRouteNameOnBuses: Boolean = true,
    val showStopNames: Boolean = true,
)

/** Unassigned or layover vehicle waiting for its next scheduled trip. */
data class IdleMark(
    val vehicleId: String,
    val coordinate: Coordinate,
    val nextRouteShortName: String? = null,
    val minutesUntilDeparture: Int? = null,
)

/** Polyline segment drawn for a planned multi-leg journey. */
data class JourneyLine(
    val routeId: String?,
    val colorHex: String,
    val coordinates: List<Coordinate>,
    val isWalking: Boolean = false,
)

/** Role of a highlighted point marker on a plotted trip-planner journey. */
enum class JourneyPinKind(val wireName: String) {
    START("start"),
    TRANSFER("transfer"),
    VIA("via"),
    END("end"),
}

/** Point marker plotted at the start, transfer, stopover, or end of a planned journey. */
data class JourneyPin(
    val kind: JourneyPinKind,
    val label: String,
    val coordinate: Coordinate,
)

/** Complete immutable state snapshot consumed by the MapLibre layer controller. */
data class MapState(
    val overlay: MapOverlay? = null,
    val focus: MapFocus = MapFocus(),
    val prefs: MapPreferences = MapPreferences(),
    val selectedStopId: String? = null,
    val selectedVehicleId: String? = null,
    val highlightedStopIds: Set<String> = emptySet(),
    val alertRoutes: Set<String> = emptySet(),
    val offRouteVehicleIds: Set<String> = emptySet(),
    val buses: List<DrawnBus> = emptyList(),
    val idleBuses: List<IdleMark> = emptyList(),
    val journeyLines: List<JourneyLine> = emptyList(),
    val journeyPins: List<JourneyPin> = emptyList(),
    val nowSeconds: Double = 0.0,
    val userLocation: Coordinate? = null,
)

/** Resolved visibility, opacity, line width scale, and ARGB colors for a single route layer. */
data class RouteLook(
    val routeId: String,
    val visible: Boolean,
    val focused: Boolean,
    val alerted: Boolean,
    val opacity: Double,
    val widthScale: Double,
    val fillColor: Int,
    val textColor: Int,
    val casingColor: Int,
) {
    companion object {
        fun make(route: MapOverlayData.RouteInfo, state: MapState): RouteLook {
            val hasFocus = state.focus.isActive
            val isFocused = hasFocus && route.id in state.focus.routes
            val isHidden = route.id in state.prefs.hiddenRoutes && !isFocused

            val visible = when {
                isHidden -> false
                !hasFocus -> true
                isFocused -> true
                state.prefs.focusStyle == FocusStyle.HIDE -> false
                else -> true
            }

            val opacity = when {
                !visible -> 0.0
                !hasFocus || isFocused -> 1.0
                else -> state.prefs.focusFade.coerceIn(0.02, 0.3)
            }

            val widthScale = state.prefs.lineWidthScale * (if (isFocused) 1.5 else 1.0)
            val orderedIds = state.overlay?.orderedRouteIds.orEmpty()
            val baseHex = RouteColors.fillHex(
                routeId = route.id,
                agencyColorHex = route.colorHex,
                palette = state.prefs.palette,
                orderedRouteIds = orderedIds,
            )
            val rawFill = RouteColors.parseHex(baseHex)
            val fillColor = if (state.prefs.isDark) RouteColors.forDarkMap(rawFill) else rawFill
            val textColor = RouteColors.textOn(fillColor)
            val casingColor = MapTheme.forMode(state.prefs.isDark).routeCasing

            return RouteLook(
                routeId = route.id,
                visible = visible,
                focused = isFocused,
                alerted = route.id in state.alertRoutes,
                opacity = opacity,
                widthScale = widthScale,
                fillColor = fillColor,
                textColor = textColor,
                casingColor = casingColor,
            )
        }
    }
}
