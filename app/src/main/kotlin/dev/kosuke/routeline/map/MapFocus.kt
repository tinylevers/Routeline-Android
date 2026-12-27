package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.RoutePattern
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

/** Schedule adherence highlight state for focused vehicles. */
enum class BusHighlight {
    LATE,
    EARLY,
}

/** How non-focused routes are styled while a route or trip is focused. */
@Serializable
enum class FocusStyle {
    @SerialName("hide")
    HIDE,

    @SerialName("dim")
    DIM,
}

/** A focus that is more than a set of routes. */
sealed interface FocusLabel {
    data class Delays(val late: Boolean, val early: Boolean) : FocusLabel

    data class Alert(val header: String) : FocusLabel
}

/** The screen a focus was started from. */
enum class FocusReturn { SERVICE_INFO, ROUTES }

/** Current route, direction, pattern, or delay-filtered focus applied to the map. */
data class MapFocus(
    val routes: Set<String> = emptySet(),
    val direction: Int? = null,
    val headsign: String? = null,
    val headsignStops: Set<String> = emptySet(),
    val fromBus: Boolean = false,
    val highlightedBuses: Map<String, BusHighlight> = emptyMap(),
    /** What is being shown, when it is not just routes. */
    val label: FocusLabel? = null,
    /** Stops ringed in addition to the routes, such as the ones an alert names. */
    val highlightedStops: Set<String> = emptySet(),
    /** Where "Back" goes, when the focus was started somewhere that covers the map. */
    val returnTo: FocusReturn? = null,
) {
    val isActive: Boolean
        get() = routes.isNotEmpty() || highlightedBuses.isNotEmpty()

    companion object {
        fun route(id: String, direction: Int? = null): MapFocus =
            MapFocus(routes = setOf(id), direction = direction)
    }
}

/** Rules for deriving a [MapFocus] from a selected bus trip and filtering visible vehicles. */
object FocusRules {
    /**
     * Builds a [MapFocus] for a selected bus on [routeId] and [directionId]. When that
     * direction has multiple destination patterns and [headsign] matches one, narrows focus
     * to that pattern's stops.
     */
    fun tripFocus(
        routeId: String,
        directionId: Int?,
        headsign: String?,
        patterns: List<RoutePattern>,
    ): MapFocus {
        val dirPatterns = patterns.filter {
            it.route == routeId && (directionId == null || it.direction == directionId)
        }
        val matched = if (dirPatterns.size >= 2 && !headsign.isNullOrBlank()) {
            dirPatterns.firstOrNull { it.headsign == headsign }
        } else {
            null
        }
        return MapFocus(
            routes = setOf(routeId),
            direction = directionId,
            headsign = matched?.headsign,
            headsignStops = matched?.stops?.toSet().orEmpty(),
            fromBus = true,
        )
    }

    /**
     * Returns true when a vehicle marker should be shown on its route layer under [focus].
     * When [MapFocus.fromBus] is true, the selected bus is rendered on the dedicated
     * selected-bus layer, so regular route bus markers are hidden.
     */
    fun focusShows(
        focus: MapFocus,
        vehicleId: String,
        routeId: String,
        directionId: Int?,
        headsign: String?,
    ): Boolean {
        if (!focus.isActive) return true
        if (focus.fromBus) return false
        if (focus.highlightedBuses.isNotEmpty()) {
            return vehicleId in focus.highlightedBuses
        }
        if (routeId !in focus.routes) return false
        if (focus.direction != null && directionId != focus.direction) return false
        if (focus.headsign != null && headsign != focus.headsign) return false
        return true
    }
}

/** Extracts compact pattern numbers and cardinal heading abbreviations for bus markers. */
object BusMetadata {
    /** Returns the leading digits before `-` in [headsign] (e.g. `"2"` for `"2-AIRPORT"`), or `null`. */
    fun pattern(headsign: String): String? {
        val dash = headsign.indexOf('-')
        if (dash <= 0) return null
        val prefix = headsign.substring(0, dash)
        return if (prefix.all { it in '0'..'9' }) prefix else null
    }

    /** Returns a short cardinal/directional tag (`"E"`, `"W"`, `"N"`, `"S"`, `"In"`, `"Out"`), or `null`. */
    fun heading(directionName: String): String? =
        when (directionName.trim().lowercase(Locale.US)) {
            "eastbound" -> "E"
            "westbound" -> "W"
            "northbound" -> "N"
            "southbound" -> "S"
            "inbound" -> "In"
            "outbound" -> "Out"
            else -> null
        }
}
