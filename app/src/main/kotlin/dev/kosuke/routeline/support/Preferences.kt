package dev.kosuke.routeline.support

import android.content.Context
import androidx.core.content.edit
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.core.ReferenceDateSerializer
import dev.kosuke.routeline.core.WatchRule
import dev.kosuke.routeline.map.FocusStyle
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.plan.PlanVia
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** App theme appearance preference. */
@Serializable
enum class AppearanceMode {
    @SerialName("system")
    SYSTEM,

    @SerialName("light")
    LIGHT,

    @SerialName("dark")
    DARK,
}

/** When transit stop dots are shown on the map. */
@Serializable
enum class StopVisibility {
    @SerialName("zoomed")
    ZOOMED,

    @SerialName("always")
    ALWAYS,

    @SerialName("hidden")
    HIDDEN,
}

/** Bus marker badge size preset. */
@Serializable
enum class MarkerSize(val dp: Double) {
    @SerialName("small")
    SMALL(9.5),

    @SerialName("medium")
    MEDIUM(13.0),

    @SerialName("large")
    LARGE(16.0),
}

/** 12-hour vs 24-hour clock display preference. */
@Serializable
enum class ClockFormat {
    @SerialName("system")
    SYSTEM,

    @SerialName("twelveHour")
    TWELVE_HOUR,

    @SerialName("twentyFourHour")
    TWENTY_FOUR_HOUR,
}

/** Relative countdown minutes vs absolute wall-clock arrival display. */
@Serializable
enum class ArrivalStyle {
    @SerialName("countdown")
    COUNTDOWN,

    @SerialName("clock")
    CLOCK,
}

/** Per-app display language preference matching `locales_config.xml`. */
@Serializable
enum class AppLanguage(val localeTag: String) {
    @SerialName("system")
    SYSTEM(""),

    @SerialName("en")
    ENGLISH("en"),

    @SerialName("ja")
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
    @SerialName("home")
    HOME,

    @SerialName("work")
    WORK,

    @SerialName("other")
    OTHER,
}

/** A place the rider saved: home, work, or any other. */
@Serializable
data class StoredPlace(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: PlaceKind = PlaceKind.OTHER,
    val latitude: Double,
    val longitude: Double,
    /** Set when the place is a bus stop. */
    @SerialName("stopID")
    val stopId: String? = null,
) {
    fun toPlanPoint(): PlanPoint = PlanPoint(
        name = name,
        coordinate = Coordinate(latitude, longitude),
        stopId = stopId,
    )

    /** Two places are the same when they are the same stop or the same spot, whatever id each copy was given. */
    fun matches(other: StoredPlace): Boolean {
        if (stopId != null && other.stopId != null) return stopId == other.stopId
        return abs(latitude - other.latitude) < SAME_SPOT_DEGREES && abs(longitude - other.longitude) < SAME_SPOT_DEGREES
    }

    private companion object {
        const val SAME_SPOT_DEGREES = 0.0002
    }
}

/** One end of a saved trip: the rider's location at the time, or a fixed place. */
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
        if (isMyLocation || other.isMyLocation) return isMyLocation == other.isMyLocation
        val p1 = place ?: return false
        val p2 = other.place ?: return false
        return p1.matches(p2)
    }

    companion object {
        fun from(choice: PlaceChoice): StoredEnd = when (choice) {
            is PlaceChoice.MyLocation -> StoredEnd(isMyLocation = true)
            is PlaceChoice.Point -> StoredEnd(
                isMyLocation = false,
                place = StoredPlace(
                    name = choice.point.name,
                    latitude = choice.point.coordinate.latitude,
                    longitude = choice.point.coordinate.longitude,
                    stopId = choice.point.stopId,
                ),
            )
        }
    }
}

/** A place stopped at on the way, and for how long. */
@Serializable
data class StoredVia(
    val end: StoredEnd,
    val dwellMinutes: Int,
) {
    fun matches(other: StoredVia): Boolean =
        dwellMinutes == other.dwellMinutes && end.matches(other.end)
}

/** A trip the rider keeps, or searched recently. */
@Serializable
data class SavedTrip(
    val id: String = UUID.randomUUID().toString(),
    val from: StoredEnd,
    val to: StoredEnd,
    // Left out when empty, as the iOS app does for a trip without stops on the way.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val vias: List<StoredVia> = emptyList(),
    @Serializable(with = ReferenceDateSerializer::class)
    val date: Instant = Instant.now(),
) {
    val usesMyLocation: Boolean
        get() = from.isMyLocation || to.isMyLocation || vias.any { it.end.isMyLocation }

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
    @SerialName("slow")
    SLOW(1.0),

    @SerialName("normal")
    NORMAL(1.25),

    @SerialName("fast")
    FAST(1.5),
}

/** Sort order for planned itineraries. */
@Serializable
enum class JourneySort {
    @SerialName("departure")
    DEPARTURE,

    @SerialName("arrival")
    ARRIVAL,

    @SerialName("fewestTransfers")
    FEWEST_TRANSFERS,

    @SerialName("leastWalking")
    LEAST_WALKING,
}

/**
 * Everything the rider can set, saved as one JSON value with the same keys, values and defaults as the iOS app, so that
 * the data reads the same in either app. A value that cannot be read falls back to its default without losing the rest.
 */
@Serializable
data class Preferences(
    @SerialName("appearance")
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val routePalette: RoutePalette = RoutePalette.AGENCY,
    val routeLineWidth: Double = 1.0,
    val stopVisibility: StopVisibility = StopVisibility.ZOOMED,
    val markerSize: MarkerSize = MarkerSize.MEDIUM,
    val focusStyle: FocusStyle = FocusStyle.HIDE,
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
    val showScheduledTimes: Boolean = true,
    val rememberMapPosition: Boolean = true,
    val favoriteStops: List<String> = emptyList(),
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
    val maxTransfers: Int = 3,
    val transferSeconds: Int = 60,
    val accessibleOnly: Boolean = false,
    val journeySort: JourneySort = JourneySort.DEPARTURE,
    val reminderLeadMinutes: Int = 5,
    val savedPlaces: List<StoredPlace> = emptyList(),
    val savedTrips: List<SavedTrip> = emptyList(),
    val recentTrips: List<SavedTrip> = emptyList(),
    val favoriteRoutes: List<String> = emptyList(),
    val recentStops: List<String> = emptyList(),
    val watchEnabled: Boolean = false,
    val watchRules: List<WatchRule> = emptyList(),
    val watchLate: Boolean = true,
    val watchEarly: Boolean = true,
    val watchAlerts: Boolean = true,
    val watchLateMinutes: Int = 5,
    val watchEarlyMinutes: Int = 2,
) {
    /** True when at least one of the rider's buses is switched on. */
    val hasActiveWatch: Boolean
        get() = watchRules.any { it.enabled && it.days.isNotEmpty() }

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

    /** Saves [point] under [customName] (or its own name). Home and Work exist once: a new one replaces the old. */
    fun savePlace(point: PlanPoint, kind: PlaceKind, customName: String? = null) {
        val candidate = StoredPlace(
            name = customName?.trim()?.takeIf { it.isNotEmpty() } ?: point.name,
            kind = kind,
            latitude = point.coordinate.latitude,
            longitude = point.coordinate.longitude,
            stopId = point.stopId,
        )
        update { current ->
            val kept = current.savedPlaces.filterNot {
                (kind != PlaceKind.OTHER && it.kind == kind) || (it.kind == PlaceKind.OTHER && it.matches(candidate))
            }
            current.copy(savedPlaces = kept + candidate)
        }
    }

    /**
     * Changes a saved place: its name, what it is (taking Home or Work from another place turns that one into an ordinary
     * place) or where it is.
     */
    fun updatePlace(id: String, name: String? = null, kind: PlaceKind? = null, point: PlanPoint? = null) {
        update { current ->
            if (current.savedPlaces.none { it.id == id }) return@update current
            current.copy(
                savedPlaces = current.savedPlaces.map { place ->
                    when {
                        place.id == id -> place.copy(
                            name = name ?: place.name,
                            kind = kind ?: place.kind,
                            latitude = point?.coordinate?.latitude ?: place.latitude,
                            longitude = point?.coordinate?.longitude ?: place.longitude,
                            stopId = if (point != null) point.stopId else place.stopId,
                        )
                        kind != null && kind != PlaceKind.OTHER && place.kind == kind -> place.copy(kind = PlaceKind.OTHER)
                        else -> place
                    }
                },
            )
        }
    }

    fun removePlace(id: String) {
        update { current ->
            current.copy(savedPlaces = current.savedPlaces.filterNot { it.id == id })
        }
    }

    fun moveFavoriteStop(from: Int, to: Int) {
        update { current -> current.copy(favoriteStops = current.favoriteStops.moved(from, to)) }
    }

    fun removeSavedTrip(id: String) {
        update { current -> current.copy(savedTrips = current.savedTrips.filterNot { it.id == id }) }
    }

    fun moveSavedTrip(from: Int, to: Int) {
        update { current -> current.copy(savedTrips = current.savedTrips.moved(from, to)) }
    }

    fun clearRecentTrips() {
        update { it.copy(recentTrips = emptyList()) }
    }

    private fun <T> List<T>.moved(from: Int, to: Int): List<T> {
        if (from !in indices || to !in indices || from == to) return this
        return toMutableList().apply { add(to, removeAt(from)) }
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
                current.savedTrips + SavedTrip(from = storedFrom, to = storedTo, vias = storedVias)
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
                recentTrips = current.recentTrips,
                watchRules = current.watchRules,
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

    private fun load(): Preferences = store.getString(PREFS_KEY)?.let(::decode) ?: Preferences()

    companion object {
        private const val PREFS_KEY = "preferences.v1"
        private const val MAX_RECENT_TRIPS = 30
        private const val MAX_RECENT_STOPS = 8
        internal val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        /** Reads saved preferences key by key, so that one unreadable value does not reset all the others. */
        fun decode(raw: String): Preferences {
            val saved = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return Preferences()
            val readable = saved.filter { (key, value) ->
                runCatching { json.decodeFromJsonElement(Preferences.serializer(), JsonObject(mapOf(key to value))) }.isSuccess
            }
            return runCatching { json.decodeFromJsonElement(Preferences.serializer(), JsonObject(readable)).sanitized() }
                .getOrDefault(Preferences())
        }
    }
}
