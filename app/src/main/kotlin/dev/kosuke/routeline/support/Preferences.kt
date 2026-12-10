package dev.kosuke.routeline.support

import android.content.Context
import androidx.core.content.edit
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Geometry
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.core.WatchLine
import dev.kosuke.routeline.core.WatchRule
import dev.kosuke.routeline.map.FocusStyle
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.plan.PlanVia
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID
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

/** Per-app display language preference matching `locales_config.xml`. */
@Serializable
enum class AppLanguage(val localeTag: String) {
    SYSTEM(""),
    ENGLISH("en"),
    JAPANESE("ja");

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            val cleaned = tag?.trim().orEmpty().lowercase(Locale.US)
            return when {
                cleaned.isEmpty() -> SYSTEM
                cleaned == "en" || cleaned.startsWith("en-") || cleaned.startsWith("en_") -> ENGLISH
                cleaned == "ja" || cleaned.startsWith("ja-") || cleaned.startsWith("ja_") -> JAPANESE
                else -> SYSTEM
            }
        }
    }
}

/** Category for a user-saved location in the trip planner. */
@Serializable
enum class PlaceKind {
    HOME,
    WORK,
    OTHER,
}

/** Persisted place bookmark for quick trip planning. */
@Serializable
data class StoredPlace(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: PlaceKind,
    val latitude: Double,
    val longitude: Double,
    val stopId: String? = null,
) {
    fun toPlanPoint(): PlanPoint = PlanPoint(
        name = name,
        coordinate = Coordinate(latitude, longitude),
        stopId = stopId,
    )

    fun matches(other: StoredPlace): Boolean {
        val s1 = stopId?.takeIf { it.isNotBlank() }
        val s2 = other.stopId?.takeIf { it.isNotBlank() }
        if (s1 != null && s2 != null) return s1 == s2
        if (s1 != null || s2 != null) return false
        return Geometry.distance(
            Coordinate(latitude, longitude),
            Coordinate(other.latitude, other.longitude),
        ) <= PLACE_MATCH_METERS
    }

    private companion object {
        const val PLACE_MATCH_METERS = 20.0
    }
}

/** Persisted origin or destination endpoint for saved or recent trips. */
@Serializable
data class StoredEnd(
    val isMyLocation: Boolean,
    val place: StoredPlace? = null,
) {
    fun toChoice(): PlaceChoice =
        if (isMyLocation || place == null) {
            PlaceChoice.MyLocation
        } else {
            PlaceChoice.Point(place.toPlanPoint())
        }

    fun matches(other: StoredEnd): Boolean {
        if (isMyLocation != other.isMyLocation) return false
        if (isMyLocation) return true
        val p1 = place ?: return false
        val p2 = other.place ?: return false
        return p1.matches(p2)
    }

    companion object {
        fun from(choice: PlaceChoice): StoredEnd = when (choice) {
            is PlaceChoice.MyLocation -> StoredEnd(isMyLocation = true, place = null)
            is PlaceChoice.Point -> StoredEnd(
                isMyLocation = false,
                place = StoredPlace(
                    id = choice.point.stopId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                    name = choice.point.name,
                    kind = PlaceKind.OTHER,
                    latitude = choice.point.coordinate.latitude,
                    longitude = choice.point.coordinate.longitude,
                    stopId = choice.point.stopId,
                ),
            )
        }
    }
}

/** Persisted intermediate via stop for saved or recent trips. */
@Serializable
data class StoredVia(
    val end: StoredEnd,
    val dwellMinutes: Int,
) {
    fun matches(other: StoredVia): Boolean =
        dwellMinutes == other.dwellMinutes && end.matches(other.end)
}

/** Persisted saved or recent trip query. */
@Serializable
data class SavedTrip(
    val id: String = UUID.randomUUID().toString(),
    val from: StoredEnd,
    val to: StoredEnd,
    val vias: List<StoredVia> = emptyList(),
    val epochMillis: Long = System.currentTimeMillis(),
) {
    fun matches(
        from: StoredEnd,
        to: StoredEnd,
        vias: List<StoredVia> = emptyList(),
    ): Boolean = this.from.matches(from) &&
        this.to.matches(to) &&
        this.vias.size == vias.size &&
        this.vias.indices.all { this.vias[it].matches(vias[it]) }
}

/** Walking speed preset for trip planner access and transfers. */
@Serializable
enum class WalkSpeed(val metersPerSecond: Double) {
    SLOW(1.0),
    NORMAL(1.25),
    FAST(1.5),
}

/** Sort order for planned itineraries. */
@Serializable
enum class JourneySort {
    DEPARTURE,
    ARRIVAL,
    FEWEST_TRANSFERS,
    LEAST_WALKING,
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
    val language: AppLanguage = AppLanguage.SYSTEM,
    val showRouteNameOnBuses: Boolean = true,
    val showStopNames: Boolean = true,
    val hapticFeedback: Boolean = true,
    val walkSpeed: WalkSpeed = WalkSpeed.NORMAL,
    val maxWalkMeters: Int = 800,
    val maxTransfers: Int = 2,
    val transferSeconds: Int = 60,
    val accessibleOnly: Boolean = false,
    val journeySort: JourneySort = JourneySort.ARRIVAL,
    val reminderLeadMinutes: Int = 5,
    val savedPlaces: List<StoredPlace> = emptyList(),
    val savedTrips: List<SavedTrip> = emptyList(),
    val recentTrips: List<SavedTrip> = emptyList(),
    val favoriteRoutes: Set<String> = emptySet(),
    val recentStops: List<String> = emptyList(),
    val watchEnabled: Boolean = false,
    val watchRules: List<WatchRule> = emptyList(),
    val watchedRoutes: Set<String> = emptySet(),
    val watchedLines: Set<WatchLine> = emptySet(),
    val watchLate: Boolean = true,
    val watchEarly: Boolean = true,
    val watchAlerts: Boolean = true,
    val watchLateMinutes: Int = 5,
    val watchEarlyMinutes: Int = 2,
) {
    /** True when at least one commute rule or legacy route/line watch is configured. */
    val hasActiveWatch: Boolean
        get() = watchRules.any { it.enabled && it.days.isNotEmpty() } ||
            watchedRoutes.isNotEmpty() ||
            watchedLines.isNotEmpty()

    fun sanitized(): Preferences = copy(
        routeLineWidth = if (routeLineWidth.isFinite()) routeLineWidth.coerceIn(0.6, 1.6) else 1.0,
        focusFade = if (focusFade.isFinite()) focusFade.coerceIn(0.02, 0.3) else 0.08,
        updateInterval = if (updateInterval == 30 || updateInterval == 60) updateInterval else 0,
        watchLateMinutes = if (watchLateMinutes in VALID_WATCH_LATE_MINUTES) watchLateMinutes else 5,
        watchEarlyMinutes = if (watchEarlyMinutes in VALID_WATCH_EARLY_MINUTES) watchEarlyMinutes else 2,
        maxWalkMeters = if (maxWalkMeters in VALID_MAX_WALK_METERS) maxWalkMeters else 800,
        maxTransfers = maxTransfers.coerceIn(0, 3),
        transferSeconds = if (transferSeconds in VALID_TRANSFER_SECONDS) transferSeconds else 60,
        reminderLeadMinutes = if (reminderLeadMinutes in VALID_REMINDER_LEAD_MINUTES) reminderLeadMinutes else 5,
    )
}

private val VALID_WATCH_LATE_MINUTES = setOf(3, 5, 10, 15)
private val VALID_WATCH_EARLY_MINUTES = setOf(1, 2, 3, 5)
private val VALID_MAX_WALK_METERS = setOf(400, 800, 1_200, 2_000)
private val VALID_TRANSFER_SECONDS = setOf(60, 180, 300)
private val VALID_REMINDER_LEAD_MINUTES = setOf(2, 5, 10, 15)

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
        prefs.edit {
            if (value == null) remove(key) else putString(key, value)
        }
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

    fun isFavoriteRoute(routeId: String): Boolean = routeId in _flow.value.favoriteRoutes

    fun toggleFavoriteRoute(routeId: String) {
        update { current ->
            val next = if (routeId in current.favoriteRoutes) {
                current.favoriteRoutes - routeId
            } else {
                current.favoriteRoutes + routeId
            }
            current.copy(favoriteRoutes = next)
        }
    }

    fun placeOf(kind: PlaceKind): StoredPlace? =
        _flow.value.savedPlaces.firstOrNull { it.kind == kind }

    fun savePlace(point: PlanPoint, kind: PlaceKind, customName: String? = null) {
        val resolvedName = customName?.trim()?.takeIf { it.isNotEmpty() } ?: point.name
        val candidate = StoredPlace(
            name = resolvedName,
            kind = kind,
            latitude = point.coordinate.latitude,
            longitude = point.coordinate.longitude,
            stopId = point.stopId,
        )
        update { current ->
            val filtered = when (kind) {
                PlaceKind.HOME, PlaceKind.WORK -> current.savedPlaces.filterNot { it.kind == kind }
                PlaceKind.OTHER -> current.savedPlaces.filterNot {
                    it.kind == PlaceKind.OTHER && it.matches(candidate)
                }
            }
            current.copy(savedPlaces = listOf(candidate) + filtered)
        }
    }

    fun removePlace(id: String) {
        update { current ->
            current.copy(savedPlaces = current.savedPlaces.filterNot { it.id == id })
        }
    }

    fun isSavedTrip(
        from: PlaceChoice,
        to: PlaceChoice,
        vias: List<PlanVia> = emptyList(),
    ): Boolean {
        val storedFrom = StoredEnd.from(from)
        val storedTo = StoredEnd.from(to)
        val storedVias = vias.toStoredVias()
        return _flow.value.savedTrips.any { it.matches(storedFrom, storedTo, storedVias) }
    }

    fun toggleSavedTrip(
        from: PlaceChoice,
        to: PlaceChoice,
        vias: List<PlanVia> = emptyList(),
    ) {
        val storedFrom = StoredEnd.from(from)
        val storedTo = StoredEnd.from(to)
        val storedVias = vias.toStoredVias()
        update { current ->
            val existing = current.savedTrips.any { it.matches(storedFrom, storedTo, storedVias) }
            val next = if (existing) {
                current.savedTrips.filterNot { it.matches(storedFrom, storedTo, storedVias) }
            } else {
                listOf(
                    SavedTrip(
                        from = storedFrom,
                        to = storedTo,
                        vias = storedVias,
                    ),
                ) + current.savedTrips
            }
            current.copy(savedTrips = next)
        }
    }

    fun noteRecentTrip(
        from: PlaceChoice,
        to: PlaceChoice,
        vias: List<PlanVia> = emptyList(),
    ) {
        val storedFrom = StoredEnd.from(from)
        val storedTo = StoredEnd.from(to)
        val storedVias = vias.toStoredVias()
        update { current ->
            val remaining = current.recentTrips.filterNot {
                it.matches(storedFrom, storedTo, storedVias)
            }
            val entry = SavedTrip(
                from = storedFrom,
                to = storedTo,
                vias = storedVias,
            )
            current.copy(recentTrips = (listOf(entry) + remaining).take(MAX_RECENT_TRIPS))
        }
    }

    fun noteRecentStop(stopId: String) {
        if (stopId.isBlank()) return
        update { current ->
            val next = (listOf(stopId) + current.recentStops.filterNot { it == stopId })
                .take(MAX_RECENT_STOPS)
            current.copy(recentStops = next)
        }
    }

    fun saveWatchRule(rule: WatchRule) {
        update { current ->
            val existingIdx = current.watchRules.indexOfFirst { it.id == rule.id }
            val next = if (existingIdx >= 0) {
                current.watchRules.toMutableList().apply { this[existingIdx] = rule }
            } else {
                current.watchRules + rule
            }
            current.copy(watchRules = next)
        }
    }

    fun deleteWatchRule(ruleId: String) {
        update { current ->
            current.copy(watchRules = current.watchRules.filterNot { it.id == ruleId })
        }
    }

    fun toggleWatchRule(ruleId: String) {
        update { current ->
            current.copy(
                watchRules = current.watchRules.map { rule ->
                    if (rule.id == ruleId) rule.copy(enabled = !rule.enabled) else rule
                },
            )
        }
    }

    fun resetKeepingSavedData() {
        update { current ->
            Preferences(
                favoriteStops = current.favoriteStops,
                favoriteRoutes = current.favoriteRoutes,
                recentStops = current.recentStops,
                savedPlaces = current.savedPlaces,
                savedTrips = current.savedTrips,
                watchRules = current.watchRules,
                watchedRoutes = current.watchedRoutes,
                watchedLines = current.watchedLines,
                watchEnabled = false,
            )
        }
    }

    private fun List<PlanVia>.toStoredVias(): List<StoredVia> = mapNotNull { via ->
        val place = via.place ?: return@mapNotNull null
        StoredVia(end = StoredEnd.from(place), dwellMinutes = via.dwellMinutes)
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
        const val MAX_RECENT_TRIPS = 30
        const val MAX_RECENT_STOPS = 20
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
