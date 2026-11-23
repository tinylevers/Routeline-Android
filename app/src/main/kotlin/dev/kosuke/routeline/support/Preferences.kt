package dev.kosuke.routeline.support

import android.content.Context
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.map.FocusStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/** App theme appearance preference. */
@Serializable
enum class AppearanceMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** When transit stop dots are shown on the map. */
@Serializable
enum class StopVisibility {
    ZOOMED,
    ALWAYS,
    HIDDEN,
}

/** Bus marker badge size preset. */
@Serializable
enum class MarkerSize(val dp: Double) {
    SMALL(9.5),
    MEDIUM(13.0),
    LARGE(16.0),
}

/** 12-hour vs 24-hour clock display preference. */
@Serializable
enum class ClockFormat {
    SYSTEM,
    TWELVE_HOUR,
    TWENTY_FOUR_HOUR,
}

/** Relative countdown minutes vs absolute wall-clock arrival display. */
@Serializable
enum class ArrivalStyle {
    COUNTDOWN,
    CLOCK,
}

/** Persisted user preferences with iOS-matching defaults and value sanitization. */
@Serializable
data class Preferences(
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val routePalette: RoutePalette = RoutePalette.AGENCY,
    val routeLineWidth: Double = 1.0,
    val stopVisibility: StopVisibility = StopVisibility.ZOOMED,
    val markerSize: MarkerSize = MarkerSize.MEDIUM,
    val focusStyle: FocusStyle = FocusStyle.DIM,
    val focusFade: Double = 0.08,
    val clockFormat: ClockFormat = ClockFormat.SYSTEM,
    val arrivalStyle: ArrivalStyle = ArrivalStyle.COUNTDOWN,
    val updateInterval: Int = 0,
    val smoothBusMovement: Boolean = true,
    val estimateBusPositions: Boolean = true,
    val pauseLiveInBackground: Boolean = true,
    val saveMobileData: Boolean = true,
    val predictionsOnWiFi: PredictionRefresh = PredictionRefresh.AUTOMATIC,
    val predictionsOnMobile: PredictionRefresh = PredictionRefresh.AUTOMATIC,
    val timetableOnlyOnWiFi: Boolean = true,
    val showDelayDetails: Boolean = true,
    val showScheduledTimes: Boolean = false,
    val rememberMapPosition: Boolean = true,
    val favoriteStops: Set<String> = emptySet(),
    val hiddenRoutes: Set<String> = emptySet(),
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastZoom: Double? = null,
) {
    fun sanitized(): Preferences = copy(
        routeLineWidth = if (routeLineWidth.isFinite()) routeLineWidth.coerceIn(0.6, 1.6) else 1.0,
        focusFade = if (focusFade.isFinite()) focusFade.coerceIn(0.02, 0.3) else 0.08,
        updateInterval = if (updateInterval == 30 || updateInterval == 60) updateInterval else 0,
    )
}

/** Minimal key-value storage abstraction for JVM unit tests and Android `SharedPreferences`. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

/** Thread-safe in-memory [KeyValueStore] for unit tests. */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = ConcurrentHashMap<String, String>()

    override fun getString(key: String): String? = map[key]

    override fun putString(key: String, value: String?) {
        if (value == null) {
            map.remove(key)
        } else {
            map[key] = value
        }
    }
}

/** Android `SharedPreferences`-backed [KeyValueStore]. */
class SharedPrefsKeyValueStore(
    context: Context,
    name: String = "routeline_preferences",
) : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }
}

/** Observable store managing [Preferences] persistence and value sanitization. */
class PreferencesStore(
    private val store: KeyValueStore,
) {
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<Preferences> = _flow.asStateFlow()

    val values: Preferences
        get() = _flow.value

    fun isFavorite(stopId: String): Boolean = stopId in _flow.value.favoriteStops

    fun toggleFavorite(stopId: String) {
        update { current ->
            val next = if (stopId in current.favoriteStops) {
                current.favoriteStops - stopId
            } else {
                current.favoriteStops + stopId
            }
            current.copy(favoriteStops = next)
        }
    }

    fun isHiddenRoute(routeId: String): Boolean = routeId in _flow.value.hiddenRoutes

    fun toggleHiddenRoute(routeId: String) {
        update { current ->
            val next = if (routeId in current.hiddenRoutes) {
                current.hiddenRoutes - routeId
            } else {
                current.hiddenRoutes + routeId
            }
            current.copy(hiddenRoutes = next)
        }
    }

    @Synchronized
    fun update(transform: (Preferences) -> Preferences) {
        val sanitized = transform(_flow.value).sanitized()
        _flow.value = sanitized
        store.putString(PREFS_KEY, json.encodeToString(Preferences.serializer(), sanitized))
    }

    private fun load(): Preferences {
        val raw = store.getString(PREFS_KEY) ?: return Preferences()
        return try {
            json.decodeFromString(Preferences.serializer(), raw).sanitized()
        } catch (_: Exception) {
            Preferences()
        }
    }

    private companion object {
        const val PREFS_KEY = "preferences_v1"
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
