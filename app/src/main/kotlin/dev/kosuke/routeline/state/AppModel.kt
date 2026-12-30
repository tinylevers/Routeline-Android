package dev.kosuke.routeline.state

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.MapCoverage
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Arrivals
import dev.kosuke.routeline.core.BusNextTrip
import dev.kosuke.routeline.core.CommuteWatch
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.DataUsage
import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.FeedSelection
import dev.kosuke.routeline.core.FleetCounts
import dev.kosuke.routeline.core.Geometry
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.LinkHealth
import dev.kosuke.routeline.core.LinkRate
import dev.kosuke.routeline.core.MAX_VIA_STOPS
import dev.kosuke.routeline.core.NextTrip
import dev.kosuke.routeline.core.PlanOptions
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.core.PollingPolicy
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.core.PublishLag
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.RealtimeClient
import dev.kosuke.routeline.core.RealtimeFeed
import dev.kosuke.routeline.core.RouteNetwork
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.ServiceDate
import dev.kosuke.routeline.core.ServiceStatus
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.StopBoard
import dev.kosuke.routeline.core.StopCodes
import dev.kosuke.routeline.core.TimetableIndex
import dev.kosuke.routeline.core.TimetableSwitch
import dev.kosuke.routeline.core.TripPlanner
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.TripStopEta
import dev.kosuke.routeline.core.isCancelled
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.core.ViaStop
import dev.kosuke.routeline.core.WatchEvaluator
import dev.kosuke.routeline.core.WatchKind
import dev.kosuke.routeline.core.WatchNotice
import dev.kosuke.routeline.core.WatchRule
import dev.kosuke.routeline.core.distanceFromRoute
import dev.kosuke.routeline.core.planViaArriveBy
import dev.kosuke.routeline.core.planViaDepartAt
import dev.kosuke.routeline.core.shapeSegment
import dev.kosuke.routeline.map.BusAnimator
import dev.kosuke.routeline.map.BusHighlight
import dev.kosuke.routeline.map.CameraRequest
import dev.kosuke.routeline.map.DrawnBus
import dev.kosuke.routeline.map.FocusRules
import dev.kosuke.routeline.map.IdleMark
import dev.kosuke.routeline.map.JourneyLine
import dev.kosuke.routeline.map.JourneyPin
import dev.kosuke.routeline.map.JourneyPinKind
import dev.kosuke.routeline.map.FocusLabel
import dev.kosuke.routeline.map.FocusReturn
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.map.MapPreferences
import dev.kosuke.routeline.map.MapTap
import dev.kosuke.routeline.map.OverlayStore
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.plan.PlanTimeMode
import dev.kosuke.routeline.plan.PlanVia
import dev.kosuke.routeline.support.AndroidNetworkMonitor
import dev.kosuke.routeline.support.DataMeter
import dev.kosuke.routeline.support.LocationController
import dev.kosuke.routeline.support.NetworkStatusClassifier
import dev.kosuke.routeline.support.OkHttpTransport
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.PreferencesStore
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.SavedTrip
import dev.kosuke.routeline.support.SharedPrefsKeyValueStore
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.TimetableDownloadOutcome
import dev.kosuke.routeline.support.TimetableStorageLock
import dev.kosuke.routeline.support.safeSecondsBetween
import dev.kosuke.routeline.ui.AppMode
import dev.kosuke.routeline.watch.DepartureReminderScheduler
import dev.kosuke.routeline.watch.ReminderLedger
import dev.kosuke.routeline.watch.RouteWatchScheduler
import dev.kosuke.routeline.watch.WatchNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** Active detail sheet displayed over the map or inside the wide side panel. */
sealed class ActiveSheet {
    data class Stop(
        val stopId: String,
        val showFullTimetable: Boolean = false,
        val showHiddenRoutes: Boolean = false,
    ) : ActiveSheet()

    data class Bus(
        val vehicleId: String,
        val returnToStopId: String? = null,
    ) : ActiveSheet()

    data class Trip(
        val tripId: String,
        val serviceDate: ServiceDate,
        val returnToStopId: String? = null,
    ) : ActiveSheet()

    data class Journey(
        val journey: dev.kosuke.routeline.core.Journey,
        val fromLabel: String,
        val toLabel: String,
    ) : ActiveSheet()

    data class Punctuality(
        val routeId: String,
        val stopId: String?,
        val returnToStopId: String? = null,
        val initialDayType: DayType? = null,
        val initialWholeRoute: Boolean? = null,
    ) : ActiveSheet()
}

/** Minimized or map-plotted journey state for docking and map overlays. */
data class DockedJourney(
    val journey: Journey,
    val fromLabel: String,
    val toLabel: String,
)

/** Slot role for one of up to three timetables kept on the device. */
enum class TimetableRole {
    ACTIVE,
    NEXT,
    PREVIOUS,
}

/** A stored GTFS timetable paired with its lightweight trip index and current live-bus match rate. */
data class StoredTimetable(
    val role: TimetableRole,
    val index: TimetableIndex,
    val rate: LinkRate = LinkRate(0, 0),
)

/** Live-bus mismatch state surfaced via the map's TimetableChip. */
data class TimetableMismatch(
    val active: LinkRate,
    val betterRole: TimetableRole?,
    val betterStart: ServiceDate?,
    val betterEnd: ServiceDate?,
    val betterRate: LinkRate? = null,
)

/** Feedback message shown after a manual "Check for a new timetable" tap. */
/** Pages under Settings. */
enum class SettingsPage {
    TRIP_OPTIONS,
    SAVED_PLACES,
    FAVORITE_STOPS,
}

enum class TimetableUpdateResult {
    UPDATED,
    STAGED_NEXT,
    UP_TO_DATE,
    FAILED,

    /** A timetable is here but cannot be opened, so the previous one stays in use. */
    UNREADABLE,
}

/** In-memory camera viewport preserved across Activity configuration changes (e.g. rotation). */
data class CameraSnapshot(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
)

/** Complete observable UI state emitted by [AppModel]. */
data class AppUiState(
    val isLoadingSchedule: Boolean = true,
    val schedule: Schedule? = null,
    val overlay: MapOverlay? = null,
    val punctuality: PunctualityTable = PunctualityTable.EMPTY,
    val preferences: Preferences = Preferences(),
    val dataUsage: DataUsage = DataUsage(),
    val isOnline: Boolean = true,
    val isMetered: Boolean = false,
    val isDataSaver: Boolean = false,
    val vehicles: List<VehicleSample> = emptyList(),
    val drawnBuses: List<DrawnBus> = emptyList(),
    val idleBuses: List<IdleMark> = emptyList(),
    val predictions: List<TripPrediction> = emptyList(),
    val alerts: List<ServiceAlert> = emptyList(),
    val serviceStatus: ServiceStatus? = null,
    val fleetCounts: FleetCounts = FleetCounts(),
    val vehicleDelays: Map<String, Double> = emptyMap(),
    val nextTripsByVehicle: Map<String, NextTrip> = emptyMap(),
    val offRouteVehicleIds: Set<String> = emptySet(),
    val alertRoutes: Set<String> = emptySet(),
    val feedTimestamp: Instant? = null,
    val lastVehicleSuccessAt: Instant? = null,
    val lastPredictionSuccessAt: Instant? = null,
    /** When a feed newer than the one before last arrived, by the phone's clock. */
    val feedChangedAt: Instant? = null,
    val isFeedFailing: Boolean = false,
    val feedErrorMessage: String? = null,
    val focus: MapFocus = MapFocus(),
    val activeSheet: ActiveSheet? = null,
    val dockedStopId: String? = null,
    val dockedVehicleId: String? = null,
    val dockedJourney: DockedJourney? = null,
    val shownJourney: DockedJourney? = null,
    val routeChooserCandidates: List<String> = emptyList(),
    val showLiveSummary: Boolean = false,
    val showDataSettings: Boolean = false,
    val appMode: AppMode = AppMode.MAP,
    val showRoutesSheet: Boolean = false,
    val showSearchSheet: Boolean = false,
    val showSettings: Boolean = false,
    val showLicenses: Boolean = false,
    val showMyBuses: Boolean = false,
    val showTimetables: Boolean = false,
    val locationDenied: Boolean = false,
    /** "My location" was asked for far from the city; shown for a few seconds. */
    val outsideMapNotice: Boolean = false,
    val locationServicesOff: Boolean = false,
    val userLocation: Coordinate? = null,
    val storedTimetables: List<StoredTimetable> = emptyList(),
    val timetableMismatch: TimetableMismatch? = null,
    val pinnedTimetable: String? = null,
    val timetableUpdateResult: TimetableUpdateResult? = null,
    /** The page open under Settings that has no flag of its own. */
    val settingsPage: SettingsPage? = null,
    /** True when that page was opened from elsewhere, so that leaving it closes Settings. */
    val settingsPageOnly: Boolean = false,
    val droppedPin: Coordinate? = null,
    val planFrom: PlaceChoice = PlaceChoice.MyLocation,
    val planTo: PlaceChoice? = null,
    val planVias: List<PlanVia> = emptyList(),
    val planTimeMode: PlanTimeMode = PlanTimeMode.LEAVE_NOW,
    val planTargetInstant: Instant = Instant.now(),
    val planJourneys: List<Journey> = emptyList(),
    val planHasSearched: Boolean = false,
    val isPlanning: Boolean = false,
    val planNeedsLocation: Boolean = false,
    /** Set when looking for earlier or later journeys found nothing new, so that the button goes away. */
    val planNoEarlier: Boolean = false,
    val planNoLater: Boolean = false,
    val planIsLoadingMore: Boolean = false,
    val isRefreshingTimetable: Boolean = false,
    /** The kept timetable being put into use, while its schedule loads. */
    val switchingTimetable: TimetableRole? = null,
    val scheduledReminderIds: Set<String> = emptySet(),
    val nearbyStopIds: List<String> = emptyList(),
    val stopBoardEarlierSeconds: Long = 0L,
    val stopBoardWindowSeconds: Long = StopBoard.DEFAULT_WINDOW_SECONDS,
    val inSessionCamera: CameraSnapshot? = null,
    val cameraRequest: CameraRequest? = null,
    val now: Instant = Instant.now(),
)

/**
 * Core application state holder managing static GTFS loading, `OverlayStore` caching,
 * fast vehicle position polling with `PublishLag` + 30s watchdog, separate non-blocking
 * prediction/alert polling, `BusAnimator`, sheet/dock navigation, and `DataMeter`.
 */
class AppModel(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val kvStore = SharedPrefsKeyValueStore(appContext)
    val preferencesStore = PreferencesStore(kvStore)
    val dataMeter = DataMeter.shared(appContext)
    val networkMonitor = AndroidNetworkMonitor(appContext)
    val busAnimator = BusAnimator()

    private val overlayStore = OverlayStore(appContext.filesDir)
    private val transport = OkHttpTransport()
    private val publishLag = PublishLag()
    private val cameraReqCounter = AtomicLong(1L)

    private val reminderLedger = ReminderLedger(kvStore)
    private val locationController = LocationController(appContext)
    private var pendingLocateUntilMs: Long = 0L
    private var nearbyOrigin: Coordinate? = null

    private val realtimeClient = RealtimeClient(
        transport = transport,
        onTransfer = { feed, bytes ->
            dataMeter.record(
                kind = DataKind.from(feed),
                bytes = bytes,
                metered = networkMonitor.isMetered.value,
            )
        },
    )

    private val _uiState = MutableStateFlow(
        AppUiState(
            preferences = preferencesStore.values,
            dataUsage = dataMeter.usage,
            isOnline = networkMonitor.isOnline.value,
            isMetered = networkMonitor.isMetered.value,
            isDataSaver = networkMonitor.isDataSaver.value,
            pinnedTimetable = kvStore.getString(PINNED_TIMETABLE_KEY)?.takeIf { it.isNotBlank() },
        ),
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    private val recomputeMutex = Mutex()
    private val timetableMutex = TimetableStorageLock.mutex
    private val watchNotifier = WatchNotifier(appContext, kvStore)
    private var timetableIndices: Map<TimetableRole, TimetableIndex> = emptyMap()
    private var lastLinkCheckElapsedMs: Long = 0L
    private var adoptStreak: Int = 0
    private var mismatchStreak: Int = 0
    private var dismissedMismatch: Boolean = false
    private var inspectingTimetables: Boolean = false
    private var backgroundPauseJob: Job? = null

    private val activeTimetableFile: File get() = File(appContext.filesDir, "mmt_gtfs.zip")
    private val nextTimetableFile: File get() = File(appContext.filesDir, "mmt_gtfs.next.zip")
    private val prevTimetableFile: File get() = File(appContext.filesDir, "mmt_gtfs.prev.zip")
    private val swapTimetableFile: File get() = File(appContext.filesDir, "mmt_gtfs.swap.zip")

    private fun fileForRole(role: TimetableRole): File = when (role) {
        TimetableRole.ACTIVE -> activeTimetableFile
        TimetableRole.NEXT -> nextTimetableFile
        TimetableRole.PREVIOUS -> prevTimetableFile
    }
    private var cachedPlanner: TripPlanner? = null
    private var vehiclePollJob: Job? = null
    private var slowPollJob: Job? = null
    private var watchdogJob: Job? = null
    private var planJob: Job? = null
    private val planGeneration = AtomicLong(0L)
    private var nextVehiclePollDeadlineMs: Long = Long.MAX_VALUE
    private var lastAlertFetchElapsedMs: Long = 0L
    private var lastPredictionFetchElapsedMs: Long = 0L
    private var learnedFeedPeriodSeconds: Double = 30.0
    private var lastObservedFeedTimestamp: Instant? = null
    private var isPausedInBackground: Boolean = false

    init {
        observeStores()
        observeLocation()
        loadInitialData()
        startPollingLoops()
    }

    private fun observeLocation() {
        scope.launch {
            locationController.fix.collect { fix ->
                onLocationFix(fix?.let { Coordinate(it.latitude, it.longitude) })
            }
        }
    }

    /** Updates the map dot and finishes whatever was waiting for a position. */
    private fun onLocationFix(here: Coordinate?) {
        _uiState.update { it.copy(userLocation = here) }
        if (here == null) return
        if (SystemClock.elapsedRealtime() < pendingLocateUntilMs) {
            pendingLocateUntilMs = 0L
            flyToUser(here)
        }
        if (_uiState.value.planNeedsLocation) runPlanSearch()
        val previous = nearbyOrigin
        if (previous == null || Geometry.distance(previous, here) > NEARBY_REFRESH_METERS) {
            refreshNearbyStops()
        }
    }

    private fun observeStores() {
        scope.launch {
            var lastPrefs = preferencesStore.values
            preferencesStore.flow.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
                if (prefs != lastPrefs) {
                    val slowChanged = prefs.saveMobileData != lastPrefs.saveMobileData ||
                        prefs.predictionsOnWiFi != lastPrefs.predictionsOnWiFi ||
                        prefs.predictionsOnMobile != lastPrefs.predictionsOnMobile
                    val vehicleChanged = prefs.updateInterval != lastPrefs.updateInterval
                    val animChanged = prefs.estimateBusPositions != lastPrefs.estimateBusPositions ||
                        prefs.smoothBusMovement != lastPrefs.smoothBusMovement
                    val watchChanged = prefs.watchEnabled != lastPrefs.watchEnabled ||
                        prefs.watchRules != lastPrefs.watchRules ||
                        prefs.watchLate != lastPrefs.watchLate ||
                        prefs.watchEarly != lastPrefs.watchEarly ||
                        prefs.watchAlerts != lastPrefs.watchAlerts ||
                        prefs.watchLateMinutes != lastPrefs.watchLateMinutes ||
                        prefs.watchEarlyMinutes != lastPrefs.watchEarlyMinutes
                    lastPrefs = prefs

                    if (!isPausedInBackground) {
                        if (slowChanged || watchChanged) restartSlowLoop()
                        if (vehicleChanged) restartVehicleLoop()
                    }
                    if (animChanged) {
                        scope.launch { recomputeDerivedRealtime() }
                    }
                    if (watchChanged) {
                        RouteWatchScheduler.sync(appContext, prefs)
                        if (!prefs.watchEnabled || prefs.watchRules.isEmpty()) {
                            watchNotifier.clearCommuteNotices()
                        }
                    }
                }
            }
        }
        scope.launch {
            dataMeter.flow.collect { usage ->
                _uiState.update { it.copy(dataUsage = usage) }
            }
        }
        scope.launch {
            var wasOnline = networkMonitor.isOnline.value
            networkMonitor.isOnline.collect { online ->
                val becameOnline = !wasOnline && online
                wasOnline = online
                _uiState.update { it.copy(isOnline = online) }
                if (becameOnline && !isPausedInBackground) {
                    restartVehicleLoop()
                    restartSlowLoop()
                }
            }
        }
        scope.launch {
            networkMonitor.isMetered.collect { metered ->
                _uiState.update { it.copy(isMetered = metered) }
            }
        }
        scope.launch {
            networkMonitor.isDataSaver.collect { saver ->
                _uiState.update { it.copy(isDataSaver = saver) }
            }
        }
    }

    private fun loadInitialData() {
        scope.launch(Dispatchers.Default) {
            // 1. Instant cached map overlay if available
            val cachedOverlay = overlayStore.load()
            if (cachedOverlay != null) {
                _uiState.update { it.copy(overlay = cachedOverlay) }
            }

            // 2. Load punctuality table from assets if available
            val punctuality = loadPunctualityFromAssets()
            _uiState.update { it.copy(punctuality = punctuality) }

            // 3. Extract seed GTFS zip if missing and parse Schedule under timetableMutex so
            // early manual refresh/switch actions cannot race with cold start.
            val gtfsZip = activeTimetableFile
            val schedule = timetableMutex.withLock {
                val extractedSeed = ensureSeedGtfsExtracted(gtfsZip)
                // Download headers restored from a backup describe a newer file than the bundled one.
                if (extractedSeed) transport.forgetTimetableHeaders(kvStore)
                val loaded = try {
                    if (gtfsZip.isFile && gtfsZip.length() > 0L) {
                        Schedule.loadZip(gtfsZip.toPath())
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                }
                if (loaded != null && extractedSeed) {
                    val today = ServiceDate.from(Instant.now(), loaded.timeZone)
                    if (loaded.feedEnd == null || today <= loaded.feedEnd!!) {
                        transport.markTimetableChecked(kvStore)
                    }
                }
                loaded
            }

            if (schedule != null) {
                // TripPlanner is built lazily on first trip search to reduce startup memory & latency.
                val overlay = if (cachedOverlay != null &&
                    cachedOverlay.data.feedVersion == schedule.feedVersion &&
                    !cachedOverlay.isOutdated
                ) {
                    cachedOverlay
                } else {
                    val network = RouteNetwork.from(schedule)
                    val builtData = MapOverlayData.fromSchedule(schedule, network)
                    overlayStore.save(builtData)
                    MapOverlay(builtData)
                }

                _uiState.update { state ->
                    state.copy(
                        isLoadingSchedule = false,
                        schedule = schedule,
                        overlay = overlay,
                    )
                }
                refreshNearbyStops()
                recomputeDerivedRealtime()
            }

            RouteWatchScheduler.sync(appContext, preferencesStore.values)
            timetableMutex.withLock {
                loadTimetableIndicesUnlocked()
            }

            // 4. Conditional background timetable update check
            checkTimetableUpdate(gtfsZip, schedule)
            // With no usable timetable on the phone, the first download is still part of loading.
            _uiState.update { it.copy(isLoadingSchedule = false) }
        }
    }

    @SuppressLint("LogNotTimber")
    private fun loadPunctualityFromAssets(): PunctualityTable = try {
        appContext.assets.open("punctuality/punctuality.json")
            .bufferedReader(Charsets.UTF_8)
            .use { PunctualityTable.decodeJson(it.readText()) }
    } catch (e: Exception) {
        Log.w("Routeline", "Failed to load punctuality.json from assets", e)
        PunctualityTable.EMPTY
    }

    private fun ensureSeedGtfsExtracted(targetZip: File): Boolean {
        if (targetZip.isFile && targetZip.length() > 0L) return false
        return try {
            targetZip.parentFile?.mkdirs()
            val tmp = File(targetZip.parentFile, "${targetZip.name}.seed.tmp")
            appContext.assets.open("seed/mmt_gtfs.zip").use { input ->
                tmp.outputStream().buffered().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            if (!tmp.renameTo(targetZip)) {
                tmp.copyTo(targetZip, overwrite = true)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            // Seed asset missing or unreadable.
            false
        }
    }

    private fun moveFileAtomic(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            try {
                Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                source.copyTo(destination, overwrite = true)
                source.delete()
            }
        }
    }

    private fun loadTimetableIndicesUnlocked() {
        val loaded = LinkedHashMap<TimetableRole, TimetableIndex>()
        for (role in TimetableRole.entries) {
            val file = fileForRole(role)
            if (!file.isFile || file.length() == 0L) continue
            try {
                loaded[role] = TimetableIndex.loadZip(file.toPath())
            } catch (_: Exception) {
                // Corrupt staged archive: ignore.
            }
        }
        timetableIndices = loaded
        publishStoredTimetablesUnlocked(_uiState.value.vehicles)
    }

    private fun publishStoredTimetablesUnlocked(vehicles: List<VehicleSample>) {
        val buses = vehicles
            .filter { it.tripId.isNotBlank() }
            .map { it.tripId to it.routeId }
        val snapshot = timetableIndices
        val stored = TimetableRole.entries.mapNotNull { role ->
            val index = snapshot[role] ?: return@mapNotNull null
            StoredTimetable(
                role = role,
                index = index,
                rate = LinkHealth.rate(buses, index),
            )
        }
        _uiState.update { it.copy(storedTimetables = stored) }
    }

    private suspend fun checkTimetableLinks(force: Boolean = false) = withContext(Dispatchers.Default) {
        timetableMutex.withLock {
            val nowMs = SystemClock.elapsedRealtime()
            if (!force && !inspectingTimetables && lastLinkCheckElapsedMs > 0L && (nowMs - lastLinkCheckElapsedMs) < LINK_CHECK_INTERVAL_MS) {
                return@withLock
            }
            val state = _uiState.value
            val snapshot = timetableIndices
            val activeIndex = snapshot[TimetableRole.ACTIVE] ?: return@withLock
            lastLinkCheckElapsedMs = nowMs

            val buses = state.vehicles
                .filter { it.tripId.isNotBlank() }
                .map { it.tripId to it.routeId }
            val activeRate = LinkHealth.rate(buses, activeIndex)

            val otherEntries = listOf(TimetableRole.NEXT, TimetableRole.PREVIOUS).mapNotNull { role ->
                snapshot[role]?.let { role to it }
            }
            val otherRoles = otherEntries.map { it.first }
            val otherRates = otherEntries.map { LinkHealth.rate(buses, it.second) }
            publishStoredTimetablesUnlocked(state.vehicles)

            // Check automatic promotion of a staged NEXT timetable.
            val nextIndex = snapshot[TimetableRole.NEXT]
            if (nextIndex != null) {
                val zone = state.schedule?.timeZone ?: java.time.ZoneId.of("America/Chicago")
                val today = ServiceDate.from(Instant.now(), zone)
                val nextRate = LinkHealth.rate(buses, nextIndex)
                val activeExpired = activeIndex.end != null && activeIndex.end!! < today
                val pinned = state.pinnedTimetable
                val activePinKey = activeIndex.feedVersion.ifBlank { "manual" }
                val respectPin = pinned != null && pinned == activePinKey && !activeExpired

                val shouldAdopt = !respectPin && TimetableSwitch.shouldAdopt(
                    nextStart = nextIndex.start,
                    nextRate = nextRate,
                    activeEnd = activeIndex.end,
                    activeRate = activeRate,
                    today = today,
                    zoneId = zone,
                )
                if (shouldAdopt) {
                    adoptStreak++
                    val quietExpired = activeExpired && activeRate.total < LinkHealth.FEWEST_BUSES
                    if (adoptStreak >= 2 || quietExpired) {
                        adoptStreak = 0
                        switchTimetableUnlocked(TimetableRole.NEXT, byHand = false)
                        return@withLock
                    }
                } else {
                    adoptStreak = 0
                }
            } else {
                adoptStreak = 0
            }

            when (val verdict = LinkHealth.verdict(activeRate, otherRates)) {
                LinkHealth.Verdict.Unknown -> Unit
                LinkHealth.Verdict.Healthy -> {
                    mismatchStreak = 0
                    dismissedMismatch = false
                    if (_uiState.value.timetableMismatch != null) {
                        _uiState.update { it.copy(timetableMismatch = null) }
                    }
                }
                is LinkHealth.Verdict.Mismatch -> {
                    mismatchStreak++
                    if (mismatchStreak >= 3 && !dismissedMismatch) {
                        val betterRole = verdict.better?.let { otherRoles.getOrNull(it) }
                        val betterIdx = betterRole?.let { snapshot[it] }
                        _uiState.update {
                            it.copy(
                                timetableMismatch = TimetableMismatch(
                                    active = activeRate,
                                    betterRole = betterRole,
                                    betterStart = betterIdx?.start,
                                    betterEnd = betterIdx?.end,
                                    betterRate = verdict.better?.let { otherRates.getOrNull(it) },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun inspectTimetables(inspecting: Boolean) {
        scope.launch(Dispatchers.Default) {
            timetableMutex.withLock {
                inspectingTimetables = inspecting
                if (inspecting) {
                    loadTimetableIndicesUnlocked()
                }
            }
            if (inspecting) {
                checkTimetableLinks(force = true)
            }
        }
    }

    fun switchTimetable(role: TimetableRole, byHand: Boolean = true) {
        if (role == TimetableRole.ACTIVE) return
        scope.launch(Dispatchers.Default) {
            timetableMutex.withLock {
                switchTimetableUnlocked(role, byHand = byHand)
            }
        }
    }

    private suspend fun switchTimetableUnlocked(role: TimetableRole, byHand: Boolean) {
        val targetFile = fileForRole(role)
        val activeFile = activeTimetableFile
        if (!targetFile.isFile || targetFile.length() == 0L) return

        val targetIndex = try {
            TimetableIndex.loadZip(targetFile.toPath())
        } catch (_: Exception) {
            return
        }

        // Preserve the currently active zip in the opposite slot so the rider can always switch back.
        val oldActiveDest = when (role) {
            TimetableRole.NEXT -> prevTimetableFile
            TimetableRole.PREVIOUS -> nextTimetableFile
            TimetableRole.ACTIVE -> return
        }

        _uiState.update { it.copy(switchingTimetable = role) }
        val previousPin = _uiState.value.pinnedTimetable
        val hadActive = activeFile.isFile && activeFile.length() > 0L
        // Only three fit: the one in that place goes. Forget what the City said about its file, or the next check is
        // told "not changed" and never brings it back.
        val dropsStored = hadActive && oldActiveDest.isFile
        moveFileAtomic(targetFile, swapTimetableFile)
        if (hadActive) {
            moveFileAtomic(activeFile, oldActiveDest)
        }
        moveFileAtomic(swapTimetableFile, activeFile)
        if (dropsStored) transport.forgetTimetableHeaders(kvStore)

        val newPin = if (byHand) targetIndex.feedVersion.ifBlank { "manual" } else null
        kvStore.putString(PINNED_TIMETABLE_KEY, newPin)
        adoptStreak = 0
        mismatchStreak = 0
        dismissedMismatch = false
        _uiState.update {
            it.copy(
                pinnedTimetable = newPin,
                timetableMismatch = null,
                timetableUpdateResult = null,
            )
        }

        if (!reloadScheduleFromZip(activeFile)) {
            // Put the working timetable back and drop the archive that cannot be read, so that the
            // automatic switch does not try it again on every position update.
            activeFile.delete()
            if (hadActive) moveFileAtomic(oldActiveDest, activeFile)
            kvStore.putString(PINNED_TIMETABLE_KEY, previousPin)
            _uiState.update {
                it.copy(pinnedTimetable = previousPin, timetableUpdateResult = TimetableUpdateResult.UNREADABLE)
            }
        }
        loadTimetableIndicesUnlocked()
        _uiState.update { it.copy(switchingTimetable = null) }
    }

    fun chooseTimetableAutomatically() {
        scope.launch(Dispatchers.Default) {
            timetableMutex.withLock {
                kvStore.putString(PINNED_TIMETABLE_KEY, null)
                dismissedMismatch = false
                _uiState.update { it.copy(pinnedTimetable = null) }
            }
            checkTimetableLinks(force = true)
        }
    }

    fun dismissTimetableMismatch() {
        scope.launch(Dispatchers.Default) {
            timetableMutex.withLock {
                dismissedMismatch = true
                _uiState.update { it.copy(timetableMismatch = null) }
            }
        }
    }

    private suspend fun checkTimetableUpdate(gtfsZip: File, currentSchedule: Schedule?) {
        timetableMutex.withLock {
            val now = Instant.now()
            val expired = currentSchedule?.feedEnd?.let { end ->
                val today = ServiceDate.from(now, currentSchedule.timeZone)
                today > end
            } ?: (currentSchedule == null)

            val outcome = try {
                transport.downloadTimetableToTemp(
                    stagingDir = appContext.filesDir,
                    activeZip = gtfsZip,
                    store = kvStore,
                    dataMeter = dataMeter,
                    isMetered = networkMonitor.isMetered.value,
                    timetableOnlyOnWiFi = preferencesStore.values.timetableOnlyOnWiFi,
                    expired = expired,
                    forced = false,
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimetableDownloadOutcome.Failed
            }

            if (outcome is TimetableDownloadOutcome.Downloaded) {
                installDownloadedTimetable(
                    downloaded = outcome.payload,
                    currentSchedule = _uiState.value.schedule,
                    preferImmediate = false,
                )
            }
        }
    }

    private suspend fun installDownloadedTimetable(
        downloaded: dev.kosuke.routeline.support.DownloadedTimetable,
        currentSchedule: Schedule?,
        preferImmediate: Boolean,
    ): TimetableUpdateResult {
        val activeIndex = timetableIndices[TimetableRole.ACTIVE]
        val newIndex = downloaded.index

        // Same version & trip count already active: nothing to replace.
        if (activeIndex != null &&
            activeIndex.feedVersion.isNotBlank() &&
            activeIndex.feedVersion == newIndex.feedVersion &&
            activeIndex.tripCount == newIndex.tripCount
        ) {
            downloaded.tempFile.delete()
            transport.saveTimetableHeaders(kvStore, downloaded.etag, downloaded.lastModified)
            return TimetableUpdateResult.UP_TO_DATE
        }

        val zone = currentSchedule?.timeZone ?: java.time.ZoneId.of("America/Chicago")
        val today = ServiceDate.from(Instant.now(), zone)
        val shouldReplaceByDate = FeedSelection.shouldReplace(
            currentStart = currentSchedule?.feedStart ?: activeIndex?.start,
            currentEnd = currentSchedule?.feedEnd ?: activeIndex?.end,
            newStart = newIndex.start,
            today = today,
        )

        val buses = _uiState.value.vehicles.filter { it.tripId.isNotBlank() }.map { it.tripId to it.routeId }
        val activeFitsNow = activeIndex != null &&
            buses.size >= LinkHealth.FEWEST_BUSES &&
            LinkHealth.rate(buses, activeIndex).share >= LinkHealth.HEALTHY_SHARE
        val newFitsNow = buses.size >= LinkHealth.FEWEST_BUSES &&
            LinkHealth.rate(buses, newIndex).share >= LinkHealth.FIT_SHARE
        val activeExpired = activeIndex?.end?.let { it < today } ?: false
        val pinned = _uiState.value.pinnedTimetable
        val activePinKey = activeIndex?.feedVersion?.ifBlank { "manual" }
        val respectPin = !preferImmediate && pinned != null && activePinKey != null &&
            pinned == activePinKey && !activeExpired

        val replaceNow = currentSchedule == null ||
            (!respectPin && shouldReplaceByDate && (preferImmediate || !activeFitsNow || newFitsNow))

        if (!replaceNow) {
            // Stage as NEXT without disrupting today's live buses or stop boards.
            transport.saveTimetableHeaders(kvStore, downloaded.etag, downloaded.lastModified)
            moveFileAtomic(downloaded.tempFile, nextTimetableFile)
            loadTimetableIndicesUnlocked()
            return TimetableUpdateResult.STAGED_NEXT
        }

        val hadActive = activeTimetableFile.isFile && activeTimetableFile.length() > 0L
        if (hadActive) {
            activeTimetableFile.copyTo(prevTimetableFile, overwrite = true)
        }
        moveFileAtomic(downloaded.tempFile, activeTimetableFile)
        if (!reloadScheduleFromZip(activeTimetableFile)) {
            if (hadActive) moveFileAtomic(prevTimetableFile, activeTimetableFile) else activeTimetableFile.delete()
            loadTimetableIndicesUnlocked()
            // Without the cache headers the file is fetched again, at the next daily check.
            transport.markTimetableChecked(kvStore)
            return TimetableUpdateResult.UNREADABLE
        }
        transport.saveTimetableHeaders(kvStore, downloaded.etag, downloaded.lastModified)
        kvStore.putString(PINNED_TIMETABLE_KEY, null)
        mismatchStreak = 0
        adoptStreak = 0
        dismissedMismatch = false
        _uiState.update {
            it.copy(
                pinnedTimetable = null,
                timetableMismatch = null,
            )
        }
        loadTimetableIndicesUnlocked()
        return TimetableUpdateResult.UPDATED
    }

    /** Loads [gtfsZip] as the current timetable. On failure the one on screen stays and this returns false. */
    private suspend fun reloadScheduleFromZip(gtfsZip: File): Boolean {
        // Release old planner & schedule references before loading the replacement archive so two
        // full GTFS schedules are never resident in heap simultaneously; keep a recovery fallback.
        val previousSchedule = _uiState.value.schedule
        cachedPlanner = null
        // "Loading", so that the gap is not taken for a timetable that could not be read.
        val wasLoading = _uiState.value.isLoadingSchedule
        _uiState.update { it.copy(schedule = null, isLoadingSchedule = true) }

        val loaded = try {
            val schedule = Schedule.loadZip(gtfsZip.toPath())
            val builtData = MapOverlayData.fromSchedule(schedule, RouteNetwork.from(schedule))
            overlayStore.save(builtData)
            schedule to MapOverlay(builtData)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
        if (loaded == null) {
            // Restore previous schedule if replacement failed to load so the app never stays blank.
            _uiState.update { it.copy(schedule = previousSchedule, isLoadingSchedule = wasLoading) }
            return false
        }

        val (updatedSchedule, newOverlay) = loaded
        _uiState.update {
            it.copy(
                schedule = updatedSchedule,
                overlay = newOverlay,
                isLoadingSchedule = wasLoading,
            )
        }
        refreshNearbyStops()
        recomputeDerivedRealtime()
        return true
    }

    fun refreshTimetableNow() {
        if (_uiState.value.isRefreshingTimetable) return
        scope.launch(Dispatchers.Default) {
            timetableMutex.withLock {
                if (_uiState.value.isRefreshingTimetable) return@withLock
                _uiState.update {
                    it.copy(
                        isRefreshingTimetable = true,
                        timetableUpdateResult = null,
                    )
                }
                try {
                    val outcome = try {
                        transport.downloadTimetableToTemp(
                            stagingDir = appContext.filesDir,
                            activeZip = activeTimetableFile,
                            store = kvStore,
                            dataMeter = dataMeter,
                            isMetered = networkMonitor.isMetered.value,
                            timetableOnlyOnWiFi = false,
                            expired = true,
                            forced = true,
                        )
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        TimetableDownloadOutcome.Failed
                    }

                    val result = when (outcome) {
                        is TimetableDownloadOutcome.Downloaded -> installDownloadedTimetable(
                            downloaded = outcome.payload,
                            currentSchedule = _uiState.value.schedule,
                            preferImmediate = _uiState.value.timetableMismatch != null,
                        )
                        TimetableDownloadOutcome.NotModified -> TimetableUpdateResult.UP_TO_DATE
                        TimetableDownloadOutcome.Skipped -> TimetableUpdateResult.UP_TO_DATE
                        TimetableDownloadOutcome.Failed -> TimetableUpdateResult.FAILED
                    }
                    _uiState.update { it.copy(timetableUpdateResult = result) }
                } finally {
                    _uiState.update { it.copy(isRefreshingTimetable = false) }
                }
            }
        }
    }

    private fun startPollingLoops() {
        if (isPausedInBackground) return
        restartVehicleLoop()
        restartSlowLoop()
        startWatchdogLoop()
    }

    fun onBackground() {
        locationController.stop()
        if (!preferencesStore.values.pauseLiveInBackground || isPausedInBackground) return
        // Short grace period so configuration changes (screen rotation) do not tear down and
        // immediately burst-restart all live polling loops.
        backgroundPauseJob?.cancel()
        backgroundPauseJob = scope.launch {
            delay(BACKGROUND_PAUSE_GRACE_MS)
            if (isPausedInBackground) return@launch
            isPausedInBackground = true
            vehiclePollJob?.cancel()
            vehiclePollJob = null
            slowPollJob?.cancel()
            slowPollJob = null
            watchdogJob?.cancel()
            watchdogJob = null
        }
    }

    fun onForeground() {
        networkMonitor.refreshState()
        locationController.start()
        val waiting = reminderLedger.pending(Instant.now())
        // Android drops the alarms of an app that was force-stopped, so set them again.
        waiting.forEach { DepartureReminderScheduler.setAlarm(appContext, it) }
        _uiState.update { it.copy(scheduledReminderIds = waiting.mapTo(mutableSetOf()) { r -> r.journeyId }) }
        // The app can stay alive for days, so a launch is not the only time to look for a new timetable.
        // The download itself is limited to once a day.
        // This also retries a first download that failed.
        val state = _uiState.value
        if (!state.isLoadingSchedule) {
            scope.launch(Dispatchers.Default) { checkTimetableUpdate(activeTimetableFile, state.schedule) }
        }
        backgroundPauseJob?.cancel()
        backgroundPauseJob = null
        if (isPausedInBackground) {
            isPausedInBackground = false
            startPollingLoops()
        } else {
            checkPoll()
        }
    }

    /**
     * Fast vehicle polling loop: NEVER slowed down by `Save mobile data`!
     */
    private fun restartVehicleLoop() {
        if (isPausedInBackground) return
        vehiclePollJob?.cancel()
        nextVehiclePollDeadlineMs = SystemClock.elapsedRealtime() + 30_000L
        vehiclePollJob = scope.launch {
            while (isActive) {
                if (!networkMonitor.isOnline.value) {
                    nextVehiclePollDeadlineMs = Long.MAX_VALUE
                    networkMonitor.isOnline.first { it }
                }
                nextVehiclePollDeadlineMs = SystemClock.elapsedRealtime() + 30_000L
                val waitSec = fetchVehiclesOnce()
                val waitMs = (waitSec * 1_000.0).roundToInt().coerceIn(2_000, 60_000).toLong()
                nextVehiclePollDeadlineMs = SystemClock.elapsedRealtime() + maxOf(30_000L, waitMs + 15_000L)
                delay(waitMs)
            }
        }
    }

    /**
     * Separate non-blocking slow loop for `TRIPS` predictions and `ALERTS` (> 60s),
     * respecting Wi-Fi vs metered connection and `Save mobile data`.
     */
    private fun restartSlowLoop() {
        if (isPausedInBackground) return
        slowPollJob?.cancel()
        slowPollJob = scope.launch {
            while (isActive) {
                if (!networkMonitor.isOnline.value) {
                    networkMonitor.isOnline.first { it }
                }
                val prefs = preferencesStore.values
                val metered = networkMonitor.isMetered.value
                val choice = if (metered) prefs.predictionsOnMobile else prefs.predictionsOnWiFi
                val urgent = _uiState.value.activeSheet != null || _uiState.value.showLiveSummary
                val zone = _uiState.value.schedule?.timeZone ?: java.time.ZoneId.of("America/Chicago")
                val now = Instant.now()
                val watchingOpenRule = prefs.watchEnabled &&
                    prefs.watchRules.any { it.enabled && it.isOpen(now, zone) }
                val slowdown = networkMonitor.slowdown(prefs.saveMobileData)
                val intervalSec = PollingPolicy.predictionIntervalSeconds(
                    choice = choice,
                    urgent = urgent,
                    slowdown = slowdown,
                    watching = watchingOpenRule,
                )

                if (intervalSec.isFinite() && intervalSec > 0.0) {
                    fetchPredictionsAndAlertsOnce()
                    delay((intervalSec * 1_000.0).roundToInt().coerceIn(15_000, 600_000).toLong())
                } else {
                    // Manual mode: check again in 15s in case user changes settings
                    delay(15_000L)
                }
            }
        }
    }

    /**
     * Watchdog checking that the vehicle polling loop has not stalled beyond its expected deadline.
     */
    private fun startWatchdogLoop() {
        if (isPausedInBackground) return
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive) {
                delay(15_000L)
                _uiState.update { it.copy(now = Instant.now()) }
                checkPoll()
            }
        }
    }

    fun checkPoll() {
        if (isPausedInBackground || !networkMonitor.isOnline.value) return
        val nowMs = SystemClock.elapsedRealtime()
        if (vehiclePollJob?.isActive != true || nowMs > nextVehiclePollDeadlineMs) {
            restartVehicleLoop()
        }
    }

    private suspend fun fetchVehiclesOnce(): Double {
        val prefs = preferencesStore.values
        return try {
            val snap = realtimeClient.fetch(RealtimeFeed.VEHICLES)
            val localNow = Instant.now()
            // The server's clock says how old the feed already was; everything on screen goes by the phone's.
            val referenceNow = snap.serverDate ?: localNow
            val feedTs = snap.feedTimestamp ?: referenceNow
            val ageSec = safeSecondsBetween(feedTs, referenceNow).takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            publishLag.note(ageSec)

            val prevFeedTs = lastObservedFeedTimestamp
            if (prevFeedTs != null && feedTs.isAfter(prevFeedTs)) {
                val delta = safeSecondsBetween(prevFeedTs, feedTs)
                if (delta.isFinite() && delta in 10.0..90.0) {
                    learnedFeedPeriodSeconds = 0.7 * learnedFeedPeriodSeconds + 0.3 * delta
                }
            }
            lastObservedFeedTimestamp = feedTs

            _uiState.update { state ->
                state.copy(
                    vehicles = snap.vehicles,
                    feedTimestamp = feedTs,
                    lastVehicleSuccessAt = Instant.now(),
                    feedChangedAt = if (prevFeedTs != null && feedTs.isAfter(prevFeedTs)) Instant.now() else state.feedChangedAt,
                    isFeedFailing = false,
                    feedErrorMessage = null,
                    isOnline = true,
                    now = Instant.now(),
                )
            }
            recomputeDerivedRealtime()
            checkTimetableLinks()

            if (prefs.updateInterval > 0) {
                PollingPolicy.vehicleIntervalSeconds(prefs.updateInterval, publishLag.estimate)
            } else {
                val period = learnedFeedPeriodSeconds.coerceIn(15.0, 45.0)
                val targetAge = period + publishLag.estimate
                (targetAge - ageSec).coerceIn(3.5, 30.0)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val isOffline = NetworkStatusClassifier.isConnectivityError(e) || !networkMonitor.isOnline.value
            val now = Instant.now()
            _uiState.update { state ->
                state.copy(
                    isOnline = !isOffline,
                    isFeedFailing = !isOffline,
                    feedErrorMessage = if (isOffline) "Offline" else (e.message ?: "Feed error"),
                    now = now,
                )
            }
            10.0
        }
    }

    private suspend fun fetchPredictionsAndAlertsOnce(forceAlerts: Boolean = false) {
        val nowMs = SystemClock.elapsedRealtime()
        try {
            val tripSnap = realtimeClient.fetch(RealtimeFeed.TRIPS)
            lastPredictionFetchElapsedMs = nowMs
            _uiState.update { state ->
                state.copy(
                    predictions = tripSnap.predictions,
                    lastPredictionSuccessAt = Instant.now(),
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Non-blocking: keep previous predictions if trip update fetch fails
        }

        if (forceAlerts || lastAlertFetchElapsedMs == 0L || (nowMs - lastAlertFetchElapsedMs) > 60_000L) {
            try {
                val alertSnap = realtimeClient.fetch(RealtimeFeed.ALERTS)
                lastAlertFetchElapsedMs = SystemClock.elapsedRealtime()
                _uiState.update { state ->
                    state.copy(alerts = alertSnap.alerts)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Keep previous alerts
            }
        }

        recomputeDerivedRealtime()
        evaluateCommuteWatchInForeground()
    }

    private suspend fun evaluateCommuteWatchInForeground() = withContext(Dispatchers.Default) {
        val state = _uiState.value
        val prefs = state.preferences
        val schedule = state.schedule ?: return@withContext
        if (!prefs.watchEnabled || prefs.watchRules.isEmpty()) {
            watchNotifier.clearCommuteNotices()
            return@withContext
        }

        val now = Instant.now()
        val openRules = prefs.watchRules.filter { it.enabled && it.isOpen(now, schedule.timeZone) }
        if (openRules.isEmpty()) {
            // Reconcile/remove any previously posted commute notices whose window has closed without
            // allocating full route name/color maps.
            watchNotifier.deliverCommuteNotices(
                notices = emptyList(),
                schedule = schedule,
                routeNames = emptyMap(),
                routeColors = emptyMap(),
                timeText = TimeText(
                    zoneId = schedule.timeZone,
                    clockFormat = prefs.clockFormat,
                    arrivalStyle = prefs.arrivalStyle,
                    isSystem24Hour = DateFormat.is24HourFormat(appContext),
                ),
                now = now,
            )
            return@withContext
        }

        // Without current predictions there is nothing to compare against. Leave the posted notices alone,
        // or they would be removed here and announced again a moment later.
        val predictedAt = state.lastPredictionSuccessAt
        if (predictedAt == null || predictedAt.isBefore(now.minusSeconds(MAX_PREDICTION_AGE_SECONDS))) {
            return@withContext
        }

        val orderedRoutes = schedule.routes.values.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val orderedRouteIds = orderedRoutes.map { it.id }
        val routeNames = schedule.routes.mapValues { it.value.shortName }
        val routeColors = schedule.routes.mapValues { (_, r) ->
            RouteColors.fillHex(r.id, r.colorHex, prefs.routePalette, orderedRouteIds)
        }

        val noticeKinds = buildSet {
            if (prefs.watchLate) add(WatchNotice.Kind.LATE)
            if (prefs.watchEarly) add(WatchNotice.Kind.EARLY)
            add(WatchNotice.Kind.CANCELLED)
        }
        val notices = if (openRules.isNotEmpty()) {
            CommuteWatch.notices(
                rules = openRules,
                schedule = schedule,
                predictions = state.predictions,
                vehicles = state.vehicles,
                now = now,
                lateAfter = prefs.watchLateMinutes * 60.0,
                earlyAfter = prefs.watchEarlyMinutes * 60.0,
                kinds = noticeKinds,
            )
        } else {
            emptyList()
        }

        val timeText = TimeText(
            zoneId = schedule.timeZone,
            clockFormat = prefs.clockFormat,
            arrivalStyle = prefs.arrivalStyle,
            isSystem24Hour = DateFormat.is24HourFormat(appContext),
        )
        watchNotifier.deliverCommuteNotices(
            notices = notices,
            schedule = schedule,
            routeNames = routeNames,
            routeColors = routeColors,
            timeText = timeText,
            now = now,
        )

        if (prefs.watchAlerts && openRules.isNotEmpty() && state.alerts.isNotEmpty()) {
            val routesByStop = state.overlay?.network?.routesByStop.orEmpty()
            val openRouteIds = buildSet {
                for (rule in openRules) {
                    if (rule.routeIds.isNotEmpty()) {
                        addAll(rule.routeIds)
                    } else {
                        addAll(routesByStop[rule.stopId].orEmpty())
                    }
                }
            }
            val alertEvents = WatchEvaluator.evaluate(
                status = null,
                alerts = state.alerts,
                now = now,
                routes = openRouteIds,
                kinds = setOf(WatchKind.ALERT),
            )
            if (alertEvents.isNotEmpty()) {
                watchNotifier.notifyWatchEvents(
                    events = alertEvents,
                    routeNames = routeNames,
                    routeColors = routeColors,
                    now = now,
                )
            }
        }
    }

    fun ensurePredictions() {
        val elapsed = SystemClock.elapsedRealtime() - lastPredictionFetchElapsedMs
        if (lastPredictionFetchElapsedMs == 0L || elapsed > 25_000L) {
            scope.launch {
                fetchPredictionsAndAlertsOnce()
            }
        }
    }

    fun refreshNow() {
        scope.launch {
            launch { fetchVehiclesOnce() }
            launch { fetchPredictionsAndAlertsOnce(forceAlerts = true) }
        }
    }

    /** Lightweight focus-only recomputation updating [AppUiState.fleetCounts] without re-running full realtime pipelines. */
    private fun recomputeFleetCounts() {
        _uiState.update { state ->
            val schedule = state.schedule
            val focusedRoute = state.focus.routes.singleOrNull()
            val counts = if (schedule != null) {
                ServiceStatusBuilder.fleetCounts(
                    schedule = schedule,
                    vehicles = state.vehicles,
                    vehicleDelays = state.vehicleDelays,
                    routeId = focusedRoute,
                    directionId = state.focus.direction,
                    headsign = state.focus.headsign,
                )
            } else {
                FleetCounts(total = state.vehicles.count { it.tripId.isNotBlank() })
            }
            state.copy(fleetCounts = counts)
        }
    }

    private suspend fun recomputeDerivedRealtime() = withContext(Dispatchers.Default) {
        recomputeMutex.withLock {
            val state = _uiState.value
            val schedule = state.schedule
            val now = Instant.now()
            val nowSec = SystemClock.elapsedRealtime() / 1_000.0

            val activeVehicles = state.vehicles.filter { it.tripId.isNotBlank() }
            val unassignedVehicles = state.vehicles.filter { it.tripId.isBlank() }

            busAnimator.update(
                vehicles = activeVehicles,
                schedule = schedule,
                estimate = state.preferences.estimateBusPositions,
                smooth = state.preferences.smoothBusMovement,
                nowSeconds = nowSec,
                wall = now,
            )
            val animFrame = busAnimator.positions(nowSec)

            val status = if (schedule != null) {
                ServiceStatusBuilder.build(
                    schedule = schedule,
                    predictions = state.predictions,
                    vehicles = state.vehicles,
                    now = now,
                )
            } else {
                null
            }

            val delaysMap = HashMap<String, Double>()
            if (status != null) {
                for (r in status.routes) {
                    for (bd in r.busDelays) {
                        delaysMap[bd.vehicleId] = bd.seconds
                    }
                }
            }

            val focusedRoute = state.focus.routes.singleOrNull()
            val fleetCounts = if (schedule != null) {
                ServiceStatusBuilder.fleetCounts(
                    schedule = schedule,
                    vehicles = state.vehicles,
                    vehicleDelays = delaysMap,
                    routeId = focusedRoute,
                    directionId = state.focus.direction,
                    headsign = state.focus.headsign,
                )
            } else {
                FleetCounts(total = activeVehicles.size)
            }

            val nextTrips = if (schedule != null) {
                BusNextTrip.ofAll(state.vehicles, state.predictions, schedule, now)
            } else {
                emptyMap()
            }
            val idleList = ArrayList<IdleMark>()
            if (schedule != null) {
                val idleClock = TimeText(
                    zoneId = schedule.timeZone,
                    clockFormat = state.preferences.clockFormat,
                    isSystem24Hour = DateFormat.is24HourFormat(appContext),
                )
                for (v in unassignedVehicles) {
                    val next = nextTrips[v.id]
                    val routeShort = next?.routeId?.let { schedule.routes[it]?.shortName ?: it }
                    val departureClock = next?.let { idleClock.clock(it.departure) }
                    idleList.add(
                        IdleMark(
                            vehicleId = v.id,
                            coordinate = Coordinate(v.latitude, v.longitude),
                            nextRouteShortName = routeShort,
                            departureClock = departureClock,
                        ),
                    )
                }
            }

            val offRouteIds = HashSet<String>()
            if (schedule != null) {
                for (v in activeVehicles) {
                    val dist = schedule.distanceFromRoute(v)
                    if (dist != null && dist > 75.0) {
                        offRouteIds.add(v.id)
                    }
                }
            }

            val activeAlerts = state.alerts.filter { it.isActive(now) || it.isUpcoming(now) }
            val alertRouteIds = activeAlerts.flatMap { it.routeIds }.toSet()

            val ageSec = state.feedTimestamp?.let { ts ->
                safeSecondsBetween(ts, now).takeIf { it.isFinite() }?.coerceAtLeast(0.0)
            }

            _uiState.update { cur ->
                val resolvedFleetCounts = if (cur.focus == state.focus) {
                    fleetCounts
                } else if (schedule != null) {
                    ServiceStatusBuilder.fleetCounts(
                        schedule = schedule,
                        vehicles = state.vehicles,
                        vehicleDelays = delaysMap,
                        routeId = cur.focus.routes.singleOrNull(),
                        directionId = cur.focus.direction,
                        headsign = cur.focus.headsign,
                    )
                } else {
                    fleetCounts
                }
                val next = cur.copy(
                    drawnBuses = animFrame.list,
                    idleBuses = idleList,
                    serviceStatus = status,
                    fleetCounts = resolvedFleetCounts,
                    vehicleDelays = delaysMap,
                    nextTripsByVehicle = nextTrips,
                    offRouteVehicleIds = offRouteIds,
                    alertRoutes = alertRouteIds,
                    now = now,
                )
                next
            }
        }
    }

    // --- Map Tap & Sheet / Focus / Dock Navigation ---

    fun handleMapTap(tap: MapTap) {
        when (tap) {
            is MapTap.Bus -> selectBus(tap.vehicleId, fly = true)
            is MapTap.Stop -> selectStop(tap.stopId, fly = true)
            is MapTap.Routes -> {
                if (tap.routeIds.size == 1) {
                    focusRoute(tap.routeIds.first(), fit = false)
                } else if (tap.routeIds.size > 1) {
                    _uiState.update { it.copy(routeChooserCandidates = tap.routeIds) }
                }
            }
            MapTap.Empty -> {
                _uiState.update { it.copy(routeChooserCandidates = emptyList()) }
            }
        }
    }

    fun dismissRouteChooser() {
        _uiState.update { it.copy(routeChooserCandidates = emptyList()) }
    }

    private fun AppUiState.preservingJourneyOnReplace(): DockedJourney? =
        (activeSheet as? ActiveSheet.Journey)?.let { DockedJourney(it.journey, it.fromLabel, it.toLabel) }
            ?: dockedJourney

    private fun AppUiState.withSyncedShownJourney(): AppUiState {
        val syncedShown = when {
            activeSheet is ActiveSheet.Journey ->
                DockedJourney(activeSheet.journey, activeSheet.fromLabel, activeSheet.toLabel)
            dockedJourney != null ->
                shownJourney ?: dockedJourney
            else -> null
        }
        return copy(shownJourney = syncedShown)
    }

    fun selectStop(stopId: String, fly: Boolean = true) {
        ensurePredictions()
        preferencesStore.noteRecentStop(stopId)
        val state = _uiState.value
        val stop = state.overlay?.stops?.get(stopId)
        val camReq = if (fly && stop != null) {
            CameraRequest.FlyTo(
                id = cameraReqCounter.getAndIncrement(),
                coordinate = Coordinate(stop.latitude, stop.longitude),
                minimumZoom = 15.0,
                bottomInsetDp = 340.0,
            )
        } else {
            state.cameraRequest
        }
        _uiState.update { cur ->
            cur.copy(
                activeSheet = ActiveSheet.Stop(stopId = stopId),
                dockedStopId = if (cur.dockedStopId == stopId) null else cur.dockedStopId,
                dockedJourney = cur.preservingJourneyOnReplace(),
                stopBoardEarlierSeconds = 0L,
                stopBoardWindowSeconds = StopBoard.DEFAULT_WINDOW_SECONDS,
                routeChooserCandidates = emptyList(),
                showSearchSheet = false,
                cameraRequest = camReq,
            ).withSyncedShownJourney()
        }
    }

    fun selectBus(vehicleId: String, returnToStopId: String? = null, fly: Boolean = true) {
        ensurePredictions()
        val state = _uiState.value
        val vehicle = state.vehicles.firstOrNull { it.id == vehicleId }
        val schedule = state.schedule
        val overlay = state.overlay

        val trip = vehicle?.tripId?.let { schedule?.trips?.get(it) }
        val routeId = trip?.routeId ?: vehicle?.routeId
        val newFocus = if (routeId != null && routeId.isNotEmpty() && overlay != null) {
            FocusRules.tripFocus(
                routeId = routeId,
                directionId = trip?.directionId ?: vehicle?.directionId,
                headsign = trip?.headsign,
                patterns = overlay.network.patterns,
            )
        } else {
            state.focus
        }

        val camReq = if (fly && vehicle != null) {
            // The marker is drawn where the bus is estimated to be by now, which can be hundreds of metres past its
            // last report: go there, or the bus just tapped is off the screen.
            val drawn = busAnimator.positions(SystemClock.elapsedRealtime() / 1_000.0).list
                .firstOrNull { it.vehicle.id == vehicle.id }
                ?.coordinate
            CameraRequest.FlyTo(
                id = cameraReqCounter.getAndIncrement(),
                coordinate = drawn ?: Coordinate(vehicle.latitude, vehicle.longitude),
                minimumZoom = 14.0,
                bottomInsetDp = 340.0,
            )
        } else {
            state.cameraRequest
        }

        _uiState.update { cur ->
            cur.copy(
                activeSheet = ActiveSheet.Bus(vehicleId = vehicleId, returnToStopId = returnToStopId),
                dockedVehicleId = if (cur.dockedVehicleId == vehicleId) null else cur.dockedVehicleId,
                dockedJourney = cur.preservingJourneyOnReplace(),
                focus = newFocus,
                routeChooserCandidates = emptyList(),
                cameraRequest = camReq,
            ).withSyncedShownJourney()
        }
        recomputeFleetCounts()
    }

    fun selectTrip(arrival: Arrival, returnToStopId: String? = null) {
        val vehicle = arrival.vehicle
        if (vehicle != null) {
            selectBus(vehicle.id, returnToStopId = returnToStopId, fly = true)
            return
        }
        ensurePredictions()
        val overlay = _uiState.value.overlay
        val trip = _uiState.value.schedule?.trips?.get(arrival.tripId)
        val newFocus = if (overlay != null) {
            MapFocus(
                routes = setOf(arrival.routeId),
                direction = trip?.directionId,
                headsign = arrival.headsign.takeIf { it.isNotBlank() },
            )
        } else {
            _uiState.value.focus
        }
        _uiState.update { cur ->
            cur.copy(
                activeSheet = ActiveSheet.Trip(
                    tripId = arrival.tripId,
                    serviceDate = arrival.serviceDate,
                    returnToStopId = returnToStopId,
                ),
                dockedJourney = cur.preservingJourneyOnReplace(),
                focus = newFocus,
            ).withSyncedShownJourney()
        }
        recomputeFleetCounts()
    }

    fun focusRoute(
        routeId: String,
        directionId: Int? = null,
        headsign: String? = null,
        fit: Boolean = true,
        returnTo: FocusReturn? = null,
    ) {
        val state = _uiState.value
        val overlay = state.overlay ?: return
        val patterns = overlay.network.patternsOf(routeId, directionId)
        val matchedPattern = if (headsign != null) {
            patterns.firstOrNull { it.headsign == headsign }
        } else {
            null
        }
        val focus = MapFocus(
            routes = setOf(routeId),
            direction = directionId,
            headsign = matchedPattern?.headsign,
            headsignStops = matchedPattern?.stops?.toSet().orEmpty(),
            fromBus = false,
            returnTo = returnTo,
        )
        val coords = overlay.coordinates(
            route = routeId,
            direction = directionId,
            headsign = matchedPattern?.headsign,
        )
        val camReq = if (fit && coords.size >= 2) {
            CameraRequest.FitBounds(
                id = cameraReqCounter.getAndIncrement(),
                coordinates = coords,
                bottomInsetDp = if (state.activeSheet != null) 340.0 else 60.0,
            )
        } else {
            state.cameraRequest
        }
        _uiState.update {
            it.copy(
                focus = focus,
                routeChooserCandidates = emptyList(),
                cameraRequest = camReq,
            )
        }
        recomputeFleetCounts()

    }

    fun clearFocus() {
        _uiState.update { it.copy(focus = MapFocus()) }
        recomputeFleetCounts()
    }

    fun closeSheet() {
        _uiState.update { cur ->
            val clearFromBusFocus = cur.focus.fromBus && cur.activeSheet is ActiveSheet.Bus
            cur.copy(
                activeSheet = null,
                focus = if (clearFromBusFocus) MapFocus() else cur.focus,
            ).withSyncedShownJourney()
        }
        recomputeFleetCounts()
    }

    fun minimizeSheet(isWide: Boolean = false) {
        _uiState.update { cur ->
            val next = when (val sheet = cur.activeSheet) {
                is ActiveSheet.Stop -> cur.copy(
                    activeSheet = null,
                    dockedStopId = sheet.stopId,
                )
                is ActiveSheet.Bus -> cur.copy(
                    activeSheet = null,
                    dockedVehicleId = sheet.vehicleId,
                )
                is ActiveSheet.Trip -> cur.copy(activeSheet = null)
                is ActiveSheet.Journey -> {
                    val docked = DockedJourney(sheet.journey, sheet.fromLabel, sheet.toLabel)
                    cur.copy(
                        activeSheet = null,
                        dockedJourney = docked,
                        shownJourney = docked,
                        // A phone's planner covers the whole map, so go to where the dock is.
                        appMode = if (isWide) cur.appMode else AppMode.MAP,
                    )
                }
                is ActiveSheet.Punctuality -> cur.copy(activeSheet = null)
                null -> cur
            }
            next.withSyncedShownJourney()
        }
    }

    fun reopenDockedStop() {
        val stopId = _uiState.value.dockedStopId ?: return
        selectStop(stopId, fly = true)
    }

    fun reopenDockedBus() {
        val vehicleId = _uiState.value.dockedVehicleId ?: return
        selectBus(vehicleId, fly = true)
    }

    fun reopenDockedJourney() {
        val docked = _uiState.value.dockedJourney ?: return
        _uiState.update { cur ->
            cur.copy(
                activeSheet = ActiveSheet.Journey(docked.journey, docked.fromLabel, docked.toLabel),
                dockedJourney = null,
                shownJourney = docked,
            ).withSyncedShownJourney()
        }
    }

    fun closeDockedStop() {
        _uiState.update { it.copy(dockedStopId = null) }
    }

    fun closeDockedBus() {
        _uiState.update { cur ->
            val clearFocus = cur.focus.fromBus
            cur.copy(
                dockedVehicleId = null,
                focus = if (clearFocus) MapFocus() else cur.focus,
            )
        }
        recomputeFleetCounts()
    }

    fun closeDockedJourney() {
        clearJourney()
    }

    fun clearJourney() {
        _uiState.update { cur ->
            cur.copy(
                activeSheet = if (cur.activeSheet is ActiveSheet.Journey) null else cur.activeSheet,
                dockedJourney = null,
                shownJourney = null,
            )
        }
    }

    fun openPunctualityDetail(
        routeId: String,
        stopId: String?,
        returnToStopId: String? = stopId,
        initialDayType: DayType? = null,
        initialWholeRoute: Boolean? = null,
    ) {
        _uiState.update { cur ->
            cur.copy(
                activeSheet = ActiveSheet.Punctuality(
                    routeId = routeId,
                    stopId = stopId,
                    returnToStopId = returnToStopId,
                    initialDayType = initialDayType,
                    initialWholeRoute = initialWholeRoute,
                ),
                dockedJourney = cur.preservingJourneyOnReplace(),
            ).withSyncedShownJourney()
        }
    }

    fun toggleFullTimetable(show: Boolean) {
        _uiState.update { cur ->
            val sheet = cur.activeSheet as? ActiveSheet.Stop ?: return@update cur
            cur.copy(activeSheet = sheet.copy(showFullTimetable = show))
        }
    }

    fun toggleShowHiddenRoutesInStopSheet() {
        _uiState.update { cur ->
            val sheet = cur.activeSheet as? ActiveSheet.Stop ?: return@update cur
            cur.copy(activeSheet = sheet.copy(showHiddenRoutes = !sheet.showHiddenRoutes))
        }
    }

    fun showEarlierDepartures() {
        _uiState.update { it.copy(stopBoardEarlierSeconds = StopBoard.earlier(it.stopBoardEarlierSeconds)) }
    }

    fun showLaterDepartures() {
        _uiState.update { it.copy(stopBoardWindowSeconds = StopBoard.later(it.stopBoardWindowSeconds)) }
    }

    /** Back to the departures around now. */
    fun resetBoard() {
        _uiState.update {
            it.copy(
                stopBoardEarlierSeconds = 0L,
                stopBoardWindowSeconds = StopBoard.DEFAULT_WINDOW_SECONDS,
            )
        }
    }

    fun setShowLiveSummary(show: Boolean) {
        if (show) ensurePredictions()
        _uiState.update { it.copy(showLiveSummary = show) }
    }

    fun setShowDataSettings(show: Boolean) {
        _uiState.update { it.copy(showDataSettings = show) }
    }

    fun setAppMode(mode: AppMode) {
        if (mode == AppMode.INFO) {
            ensurePredictions()
        }
        if (mode == AppMode.PLAN && _uiState.value.planFrom is PlaceChoice.MyLocation) {
            refreshNearbyStops()
        }
        _uiState.update { cur ->
            cur.copy(
                appMode = mode,
                showRoutesSheet = false,
                showSearchSheet = false,
                showSettings = false,
                showDataSettings = false,
                showLicenses = false,
                showMyBuses = false,
                showTimetables = false,
            )
        }
    }

    fun setShowRoutesSheet(show: Boolean) {
        if (show) ensurePredictions()
        _uiState.update { it.copy(showRoutesSheet = show) }
    }

    fun setShowSearchSheet(show: Boolean) {
        if (show) refreshNearbyStops()
        _uiState.update { it.copy(showSearchSheet = show) }
    }

    fun setShowSettings(show: Boolean) {
        if (!show) inspectTimetables(false)
        _uiState.update {
            it.copy(
                showSettings = show,
                showLicenses = if (!show) false else it.showLicenses,
                showDataSettings = if (!show) false else it.showDataSettings,
                showMyBuses = if (!show) false else it.showMyBuses,
                showTimetables = if (!show) false else it.showTimetables,
                settingsPage = if (!show) null else it.settingsPage,
                settingsPageOnly = if (!show) false else it.settingsPageOnly,
                timetableUpdateResult = if (!show) null else it.timetableUpdateResult,
            )
        }
    }

    fun setSettingsPage(page: SettingsPage?) {
        _uiState.update { it.copy(settingsPage = page) }
    }

    /** The saved places and trips, opened from the planner. */
    fun openSavedPlaces() {
        _uiState.update {
            it.copy(showSettings = true, settingsPage = SettingsPage.SAVED_PLACES, settingsPageOnly = true)
        }
    }

    fun closeSettingsPage() {
        if (_uiState.value.settingsPageOnly) setShowSettings(false) else setSettingsPage(null)
    }

    fun setShowLicenses(show: Boolean) {
        _uiState.update { it.copy(showLicenses = show) }
    }

    fun setShowMyBuses(show: Boolean) {
        _uiState.update { it.copy(showMyBuses = show) }
    }

    fun setShowTimetables(show: Boolean) {
        inspectTimetables(show)
        _uiState.update {
            it.copy(
                showTimetables = show,
                timetableUpdateResult = if (!show) null else it.timetableUpdateResult,
            )
        }
    }

    fun reportLocationServicesOff() {
        _uiState.update { it.copy(locationServicesOff = true) }
    }

    fun dismissLocationServicesOff() {
        _uiState.update { it.copy(locationServicesOff = false) }
    }

    fun reportLocationDenied() {
        _uiState.update { it.copy(locationDenied = true) }
    }

    fun dismissLocationDenied() {
        _uiState.update { it.copy(locationDenied = false) }
    }

    fun saveWatchRule(rule: WatchRule) {
        preferencesStore.saveWatchRule(rule)
    }

    fun deleteWatchRule(ruleId: String) {
        preferencesStore.deleteWatchRule(ruleId)
    }

    fun toggleWatchRule(ruleId: String) {
        preferencesStore.toggleWatchRule(ruleId)
    }

    fun setDroppedPin(coordinate: Coordinate?) {
        _uiState.update { it.copy(droppedPin = coordinate) }
    }

    /** Rings the buses that are running late or early, on all routes or one, and hides the others. */
    fun showDelays(routeId: String?, late: Boolean, early: Boolean, returnTo: FocusReturn?) {
        val state = _uiState.value
        val buses = LinkedHashMap<String, BusHighlight>()
        for (row in state.serviceStatus?.routes.orEmpty()) {
            if (routeId != null && row.routeId != routeId) continue
            if (late) row.lateVehicleIds.forEach { buses[it] = BusHighlight.LATE }
            if (early) row.earlyVehicleIds.forEach { buses[it] = BusHighlight.EARLY }
        }
        if (buses.isEmpty()) {
            if (routeId != null) focusRoute(routeId, returnTo = returnTo)
            return
        }
        val shown = state.vehicles.filter { it.id in buses }
        val routes = shown.mapTo(LinkedHashSet()) { it.routeId }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
        if (routes.isEmpty()) return
        showFocus(
            MapFocus(
                routes = routes,
                highlightedBuses = buses,
                label = FocusLabel.Delays(late, early),
                returnTo = returnTo,
            ),
            routes.flatMap { state.overlay?.coordinates(it).orEmpty() } + shown.map { Coordinate(it.latitude, it.longitude) },
        )
    }

    /** "Show on map" for an alert: its routes, and the stops its text names, ringed. */
    fun focusAlert(alert: ServiceAlert, returnTo: FocusReturn?) {
        val overlay = _uiState.value.overlay ?: return
        val routes = alert.routeIds.filterTo(LinkedHashSet()) { it in overlay.routes }
        if (routes.isEmpty()) return
        val codes = overlay.data.stops.filter { it.code.isNotEmpty() }.associateBy { it.code }
        val stops = LinkedHashSet(alert.stopIds.filter { it in overlay.stops })
        StopCodes.find(alert.header + " " + alert.detail).forEach { code -> codes[code]?.let { stops.add(it.id) } }
        showFocus(
            MapFocus(routes = routes, highlightedStops = stops, label = FocusLabel.Alert(alert.header), returnTo = returnTo),
            routes.flatMap { overlay.coordinates(it) },
        )
    }

    /** Puts a focus on the map, in front of whatever was covering it. */
    private fun showFocus(focus: MapFocus, coordinates: List<Coordinate>) {
        val camera = if (coordinates.isEmpty()) {
            null
        } else {
            CameraRequest.FitBounds(id = cameraReqCounter.getAndIncrement(), coordinates = coordinates, bottomInsetDp = 80.0)
        }
        _uiState.update {
            it.copy(
                focus = focus,
                activeSheet = null,
                appMode = AppMode.MAP,
                routeChooserCandidates = emptyList(),
                cameraRequest = camera ?: it.cameraRequest,
            ).withSyncedShownJourney()
        }
        recomputeFleetCounts()
    }

    /** Lets go of the focus and goes back to where it was started. */
    fun returnFromFocus() {
        val target = _uiState.value.focus.returnTo
        clearFocus()
        when (target) {
            FocusReturn.SERVICE_INFO -> setAppMode(AppMode.INFO)
            FocusReturn.ROUTES -> setShowRoutesSheet(true)
            null -> Unit
        }
    }

    // --- Trip Planner Operations ---

    fun setPlanFrom(choice: PlaceChoice) {
        _uiState.update { it.copy(planFrom = choice) }
        planAgain()
    }

    fun setPlanTo(choice: PlaceChoice) {
        _uiState.update { it.copy(planTo = choice) }
        planAgain()
    }

    fun swapPlanEnds() {
        val current = _uiState.value
        val to = current.planTo ?: return
        _uiState.update { it.copy(planFrom = to, planTo = current.planFrom, planVias = current.planVias.reversed()) }
        planAgain()
    }

    fun addPlanVia() {
        if (_uiState.value.planVias.size >= MAX_VIA_STOPS) return
        _uiState.update { it.copy(planVias = it.planVias + PlanVia()) }
        clearPlanResults()
    }

    fun updatePlanViaPlace(viaId: String, place: PlaceChoice) {
        _uiState.update { cur ->
            cur.copy(planVias = cur.planVias.map { if (it.id == viaId) it.copy(place = place) else it })
        }
        planAgain()
    }

    fun updatePlanViaDwell(viaId: String, dwellMinutes: Int) {
        _uiState.update { cur ->
            cur.copy(planVias = cur.planVias.map { if (it.id == viaId) it.copy(dwellMinutes = dwellMinutes) else it })
        }
        clearPlanResults()
    }

    fun removePlanVia(viaId: String) {
        _uiState.update { cur -> cur.copy(planVias = cur.planVias.filterNot { it.id == viaId }) }
        clearPlanResults()
    }

    fun setPlanTimeMode(mode: PlanTimeMode) {
        _uiState.update { cur ->
            val target = if (cur.planTimeMode == PlanTimeMode.LEAVE_NOW) {
                Instant.now().plusSeconds(PLAN_DEFAULT_AHEAD_SECONDS)
            } else {
                cur.planTargetInstant
            }
            cur.copy(planTimeMode = mode, planTargetInstant = target)
        }
        // A time of your own waits for the button; leaving now is planned at once.
        if (mode == PlanTimeMode.LEAVE_NOW) planAgain() else clearPlanResults()
    }

    fun setPlanTargetInstant(instant: Instant) {
        _uiState.update { it.copy(planTargetInstant = instant) }
        clearPlanResults()
    }

    fun startDirectionsTo(point: PlanPoint) {
        _uiState.update {
            val destination = PlaceChoice.Point(point)
            it.copy(
                planFrom = if (it.planFrom == destination) PlaceChoice.MyLocation else it.planFrom,
                planTo = destination,
                activeSheet = null,
                appMode = AppMode.PLAN,
                droppedPin = null,
                showSearchSheet = false,
            ).withSyncedShownJourney()
        }
        planAgain()
    }

    fun startDirectionsFrom(point: PlanPoint) {
        _uiState.update {
            val start = PlaceChoice.Point(point)
            it.copy(
                planFrom = start,
                planTo = if (it.planTo == start) null else it.planTo,
                activeSheet = null,
                appMode = AppMode.PLAN,
                droppedPin = null,
                showSearchSheet = false,
            ).withSyncedShownJourney()
        }
        planAgain()
    }

    fun openSavedTrip(saved: SavedTrip) {
        val restoredVias = saved.vias.map {
            PlanVia(place = it.end.toChoice(), dwellMinutes = it.dwellMinutes)
        }
        _uiState.update {
            it.copy(
                planFrom = saved.from.toChoice(),
                planTo = saved.to.toChoice(),
                planVias = restoredVias,
                planTimeMode = PlanTimeMode.LEAVE_NOW,
                planTargetInstant = Instant.now(),
                appMode = AppMode.PLAN,
                activeSheet = null,
            ).withSyncedShownJourney()
        }
        planAgain()
    }

    private val canSearch: Boolean
        get() = _uiState.value.planTo != null && _uiState.value.planVias.all { it.place != null }

    /** Drops the journeys found for what was asked before. */
    private fun clearPlanResults() {
        planJob?.cancel()
        planGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                planJourneys = emptyList(),
                planHasSearched = false,
                isPlanning = false,
                planNeedsLocation = false,
                planNoEarlier = false,
                planNoLater = false,
                planIsLoadingMore = false,
            )
        }
    }

    private fun planAgain() {
        clearPlanResults()
        if (canSearch) runPlanSearch()
    }

    /** `null` when the choice is the rider's position and none is known. */
    private fun resolvePlacePoint(choice: PlaceChoice): PlanPoint? = when (choice) {
        is PlaceChoice.Point -> choice.point
        is PlaceChoice.MyLocation -> currentLocation()?.let {
            PlanPoint(
                name = ContextCompat.getContextForLanguage(appContext).getString(R.string.plan_my_location),
                coordinate = it,
                stopId = null,
            )
        }
    }

    private fun buildPlanOptions(prefs: Preferences): PlanOptions = PlanOptions(
        maxWalkMeters = prefs.maxWalkMeters.toDouble(),
        walkSpeed = prefs.walkSpeed.metersPerSecond,
        minTransferSeconds = prefs.transferSeconds.toDouble(),
        maxRides = prefs.maxTransfers + 1,
        accessibleOnly = prefs.accessibleOnly,
    )

    fun runPlanSearch() {
        val state = _uiState.value
        val toChoice = state.planTo ?: return
        if (!canSearch) return
        val schedule = state.schedule ?: return
        val planner = cachedPlanner ?: TripPlanner(schedule).also { cachedPlanner = it }
        val prefs = state.preferences

        ensurePredictions()
        preferencesStore.noteRecentTrip(state.planFrom, toChoice, state.planVias)

        val fromPoint = resolvePlacePoint(state.planFrom)
        val toPoint = resolvePlacePoint(toChoice)
        val resolvedVias = state.planVias.mapNotNull { v ->
            v.place?.let { resolvePlacePoint(it) }
                ?.let { ViaStop(point = it, dwellSeconds = v.dwellMinutes * 60.0) }
        }
        val viaUnresolved = resolvedVias.size != state.planVias.count { it.place != null }
        if (fromPoint == null || toPoint == null || viaUnresolved) {
            planJob?.cancel()
            planGeneration.incrementAndGet()
            _uiState.update {
                it.copy(
                    planJourneys = emptyList(),
                    planHasSearched = false,
                    isPlanning = false,
                    planNeedsLocation = true,
                )
            }
            // A position that arrives later reruns this search.
            locationController.start()
            return
        }
        val anchor = if (state.planTimeMode == PlanTimeMode.LEAVE_NOW) Instant.now() else state.planTargetInstant
        val options = buildPlanOptions(prefs)
        val predictions = state.predictions
        val vehicles = state.vehicles

        planJob?.cancel()
        val gen = planGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                isPlanning = true,
                planNeedsLocation = false,
                planIsLoadingMore = false,
                // Earlier and later buses are only offered for a trip without stops on the way.
                planNoEarlier = resolvedVias.isNotEmpty(),
                planNoLater = resolvedVias.isNotEmpty(),
            )
        }
        planJob = scope.launch(Dispatchers.Default) {
            try {
                val results = if (resolvedVias.isEmpty()) {
                    when (state.planTimeMode) {
                        PlanTimeMode.LEAVE_NOW, PlanTimeMode.DEPART_AT ->
                            planner.planDepartAt(fromPoint, toPoint, anchor, options, predictions, vehicles)
                        PlanTimeMode.ARRIVE_BY ->
                            planner.planArriveBy(fromPoint, toPoint, anchor, options, predictions, vehicles, Instant.now())
                    }
                } else {
                    when (state.planTimeMode) {
                        PlanTimeMode.LEAVE_NOW, PlanTimeMode.DEPART_AT ->
                            planner.planViaDepartAt(fromPoint, resolvedVias, toPoint, anchor, options, predictions, vehicles)
                        PlanTimeMode.ARRIVE_BY ->
                            planner.planViaArriveBy(fromPoint, resolvedVias, toPoint, anchor, options, predictions, vehicles, Instant.now())
                    }
                }

                if (gen == planGeneration.get()) {
                    _uiState.update {
                        it.copy(
                            planJourneys = results,
                            planHasSearched = true,
                            isPlanning = false,
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (gen == planGeneration.get()) {
                    _uiState.update {
                        it.copy(
                            planJourneys = emptyList(),
                            planHasSearched = true,
                            isPlanning = false,
                        )
                    }
                }
            } finally {
                if (gen == planGeneration.get()) {
                    _uiState.update { it.copy(isPlanning = false) }
                }
            }
        }
    }

    fun loadEarlierJourneys() {
        val earliest = _uiState.value.planJourneys.minOfOrNull { it.arrival } ?: return
        loadMore(earlier = true) { planner, from, to, state, options ->
            planner.planArriveBy(
                from = from,
                to = to,
                arriveBy = earliest.minusSeconds(60L),
                options = options,
                predictions = state.predictions,
                vehicles = state.vehicles,
                earliestStart = Instant.now().minusSeconds(6L * 3_600L),
            )
        }
    }

    fun loadLaterJourneys() {
        val latest = _uiState.value.planJourneys.maxOfOrNull { it.departure } ?: return
        loadMore(earlier = false) { planner, from, to, state, options ->
            planner.planDepartAt(
                from = from,
                to = to,
                departAt = latest.plusSeconds(90L),
                options = options,
                predictions = state.predictions,
                vehicles = state.vehicles,
            )
        }
    }

    /** Adds the journeys [search] finds that are not shown yet; when there are none, that button goes away. */
    private fun loadMore(
        earlier: Boolean,
        search: (TripPlanner, PlanPoint, PlanPoint, AppUiState, PlanOptions) -> List<Journey>,
    ) {
        val state = _uiState.value
        val toChoice = state.planTo ?: return
        if (state.planIsLoadingMore || state.planVias.isNotEmpty()) return
        val schedule = state.schedule ?: return
        val planner = cachedPlanner ?: TripPlanner(schedule).also { cachedPlanner = it }
        val fromPoint = resolvePlacePoint(state.planFrom) ?: return
        val toPoint = resolvePlacePoint(toChoice) ?: return
        val options = buildPlanOptions(state.preferences)

        planJob?.cancel()
        val gen = planGeneration.incrementAndGet()
        _uiState.update { it.copy(planIsLoadingMore = true) }
        planJob = scope.launch(Dispatchers.Default) {
            try {
                val found = search(planner, fromPoint, toPoint, state, options)
                if (gen == planGeneration.get()) {
                    _uiState.update { cur ->
                        val known = cur.planJourneys.mapTo(HashSet()) { it.id }
                        val fresh = found.filter { it.id !in known && it.rides.isNotEmpty() }
                        cur.copy(
                            planJourneys = cur.planJourneys + fresh,
                            planNoEarlier = cur.planNoEarlier || (earlier && fresh.isEmpty()),
                            planNoLater = cur.planNoLater || (!earlier && fresh.isEmpty()),
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("Routeline", "Could not load more journeys", e)
            } finally {
                if (gen == planGeneration.get()) {
                    _uiState.update { it.copy(planIsLoadingMore = false) }
                }
            }
        }
    }

    fun openJourneyDetail(journey: Journey, fromLabel: String, toLabel: String) {
        val docked = DockedJourney(journey, fromLabel, toLabel)
        // The steps cover the lower half of a phone: fit the journey into the map left above them.
        val camera = journeyCamera(journey, bottomInsetDp = 340.0, isWide = false)
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.Journey(journey, fromLabel, toLabel),
                dockedJourney = null,
                shownJourney = docked,
                cameraRequest = camera ?: it.cameraRequest,
            )
        }
    }

    private fun journeyCamera(journey: Journey, bottomInsetDp: Double, isWide: Boolean): CameraRequest? {
        val schedule = _uiState.value.schedule
        val coordinates = if (schedule != null) {
            journey.polylines(schedule).flatMap { it.coordinates }
        } else {
            journey.legs.flatMap { leg ->
                when (leg) {
                    is JourneyLeg.Walk -> listOf(leg.leg.from.coordinate, leg.leg.to.coordinate)
                    is JourneyLeg.Ride -> listOf(leg.leg.fromStop.coordinate, leg.leg.toStop.coordinate)
                }
            }
        }
        if (coordinates.isEmpty()) return null
        return CameraRequest.FitBounds(
            id = cameraReqCounter.getAndIncrement(),
            coordinates = coordinates,
            bottomInsetDp = bottomInsetDp,
            wide = isWide,
        )
    }

    fun showJourneyOnMap(journey: Journey, fromLabel: String, toLabel: String, isWide: Boolean) {
        val docked = DockedJourney(journey, fromLabel, toLabel)
        val camReq = journeyCamera(journey, bottomInsetDp = if (isWide) 60.0 else 120.0, isWide = isWide)
            ?: _uiState.value.cameraRequest
        _uiState.update { cur ->
            cur.copy(
                shownJourney = docked,
                dockedJourney = if (isWide && cur.activeSheet is ActiveSheet.Journey) null else docked,
                activeSheet = if (isWide) cur.activeSheet else null,
                appMode = if (isWide) cur.appMode else AppMode.MAP,
                cameraRequest = camReq,
            )
        }
    }

    fun buildJourneyOverlay(isDark: Boolean): Pair<List<JourneyLine>, List<JourneyPin>> {
        val state = _uiState.value
        val shown = state.shownJourney
            ?: (state.activeSheet as? ActiveSheet.Journey)?.let { DockedJourney(it.journey, it.fromLabel, it.toLabel) }
            ?: return emptyList<JourneyLine>() to emptyList()

        val journey = shown.journey
        val schedule = state.schedule
        val overlay = state.overlay
        val orderedIds = overlay?.orderedRoutes?.map { it.id }.orEmpty()

        val lines = journey.legs.map { leg ->
            when (leg) {
                is JourneyLeg.Walk -> JourneyLine(
                    routeId = null,
                    colorHex = "64748B",
                    coordinates = listOf(leg.leg.from.coordinate, leg.leg.to.coordinate),
                    isWalking = true,
                )
                is JourneyLeg.Ride -> {
                    val agencyHex = overlay?.routes?.get(leg.leg.routeId)?.colorHex ?: RouteColors.DEFAULT_HEX
                    val hex = RouteColors.fillHex(
                        routeId = leg.leg.routeId,
                        agencyColorHex = agencyHex,
                        palette = state.preferences.routePalette,
                        orderedRouteIds = orderedIds,
                    )
                    val resolvedHex = if (isDark) {
                        RouteColors.toHex(RouteColors.forDarkMap(RouteColors.parseHex(hex)))
                    } else {
                        hex
                    }
                    val coords = schedule?.shapeSegment(leg.leg.tripId, leg.leg.fromStop, leg.leg.toStop)
                        ?: listOf(leg.leg.fromStop.coordinate, leg.leg.toStop.coordinate)
                    JourneyLine(
                        routeId = leg.leg.routeId,
                        colorHex = resolvedHex,
                        coordinates = coords,
                        isWalking = false,
                    )
                }
            }
        }

        val pins = mutableListOf<JourneyPin>()
        val firstLeg = journey.legs.firstOrNull()
        val lastLeg = journey.legs.lastOrNull()
        if (firstLeg != null) {
            val startPt = when (firstLeg) {
                is JourneyLeg.Walk -> firstLeg.leg.from
                is JourneyLeg.Ride -> firstLeg.leg.fromStop
            }
            pins.add(JourneyPin(JourneyPinKind.START, shown.fromLabel, startPt.coordinate))
        }

        val stopoverIndices = journey.stopovers.mapTo(HashSet()) { it.afterLeg }
        var prevRideLegIdx: Int? = null
        for (i in journey.legs.indices) {
            val leg = journey.legs[i]
            if (leg is JourneyLeg.Ride) {
                val hadStopover = prevRideLegIdx != null && (prevRideLegIdx until i).any { it in stopoverIndices }
                if (prevRideLegIdx != null && !hadStopover) {
                    pins.add(
                        JourneyPin(
                            kind = JourneyPinKind.TRANSFER,
                            label = leg.leg.fromStop.name,
                            coordinate = leg.leg.fromStop.coordinate,
                        ),
                    )
                }
                prevRideLegIdx = i
            }
        }
        for (stay in journey.stopovers) {
            pins.add(JourneyPin(JourneyPinKind.VIA, stay.place.name, stay.place.coordinate))
        }
        if (lastLeg != null) {
            val endPt = when (lastLeg) {
                is JourneyLeg.Walk -> lastLeg.leg.to
                is JourneyLeg.Ride -> lastLeg.leg.toStop
            }
            pins.add(JourneyPin(JourneyPinKind.END, shown.toLabel, endPt.coordinate))
        }

        return lines to pins
    }

    fun toggleDepartureReminder(journey: Journey, timeText: TimeText): Boolean {
        val active = journey.id in _uiState.value.scheduledReminderIds
        if (active) {
            DepartureReminderScheduler.cancel(appContext, journey.id)
            reminderLedger.remove(journey.id)
            _uiState.update { it.copy(scheduledReminderIds = it.scheduledReminderIds - journey.id) }
            return false
        }
        val overlay = _uiState.value.overlay
        val reminder = DepartureReminderScheduler.schedule(
            context = appContext,
            journey = journey,
            timeText = timeText,
            routeName = { rId -> overlay?.routes?.get(rId)?.shortName ?: rId },
            leadMinutes = _uiState.value.preferences.reminderLeadMinutes,
        )
        if (reminder != null) {
            reminderLedger.add(reminder)
            _uiState.update { it.copy(scheduledReminderIds = it.scheduledReminderIds + journey.id) }
        }
        return reminder != null
    }

    fun refreshNearbyStops() {
        val overlay = _uiState.value.overlay ?: return
        val origin = currentLocation()
        nearbyOrigin = origin
        if (origin == null) {
            _uiState.update { it.copy(nearbyStopIds = emptyList()) }
            return
        }
        val nearest = overlay.data.stops
            .asSequence()
            .map { it.id to Geometry.distance(origin, Coordinate(it.latitude, it.longitude)) }
            .sortedBy { it.second }
            .take(15)
            .map { it.first }
            .toList()
        _uiState.update { it.copy(nearbyStopIds = nearest) }
    }

    fun noteInSessionCamera(latitude: Double, longitude: Double, zoom: Double) {
        if (!latitude.isFinite() || !longitude.isFinite() || !zoom.isFinite()) return
        _uiState.update {
            it.copy(inSessionCamera = CameraSnapshot(latitude, longitude, zoom))
        }
    }

    fun consumeCameraRequest(requestId: Long) {
        _uiState.update { cur ->
            if (cur.cameraRequest?.id == requestId) cur.copy(cameraRequest = null) else cur
        }
    }

    fun saveCameraPosition(latitude: Double, longitude: Double, zoom: Double) {
        noteInSessionCamera(latitude, longitude, zoom)
        if (!preferencesStore.values.rememberMapPosition) return
        preferencesStore.update {
            it.copy(
                lastLatitude = latitude,
                lastLongitude = longitude,
                lastZoom = zoom,
            )
        }
    }

    // --- Queries for Active Sheets ---

    /** The board of a stop: without the routes the rider hides, unless they asked to see them or are looking at one. */
    fun stopBoard(stopId: String, includeHiddenRoutes: Boolean): StopBoard.Board {
        val state = _uiState.value
        val schedule = state.schedule ?: return StopBoard.Board()
        val board = StopBoard.build(
            schedule = schedule,
            stopId = stopId,
            now = state.now,
            windowSeconds = state.stopBoardWindowSeconds,
            earlierSeconds = state.stopBoardEarlierSeconds,
            predictions = state.predictions,
            vehicles = state.vehicles,
        )
        val hidden = state.preferences.hiddenRoutes
        if (includeHiddenRoutes || hidden.isEmpty()) return board
        return board.copy(arrivals = board.arrivals.filter { it.routeId !in hidden || it.routeId in state.focus.routes })
    }

    /** Alerts in force that concern this stop, directly, by its number in the text, or through a route shown for it. */
    fun alertsForStop(stopId: String, visibleRouteIds: List<String>): List<ServiceAlert> {
        val state = _uiState.value
        val stopCode = state.overlay?.stops?.get(stopId)?.code.orEmpty()
        return state.alerts.filter { alert ->
            if (!alert.isActive(state.now)) return@filter false
            val matchesStopId = stopId in alert.stopIds
            val matchesCode = stopCode.isNotEmpty() &&
                (stopCode in StopCodes.find(alert.header) || stopCode in StopCodes.find(alert.detail))
            val matchesRoute = alert.routeIds.any { it in visibleRouteIds }
            matchesStopId || matchesCode || matchesRoute
        }
    }

    fun alertsForRoute(routeId: String): List<ServiceAlert> {
        val state = _uiState.value
        return state.alerts.filter { alert -> alert.isActive(state.now) && routeId in alert.routeIds }
    }

    fun tripStops(
        tripId: String,
        serviceDate: ServiceDate? = null,
        currentSequence: Int? = null,
    ): List<TripStopEta> {
        val state = _uiState.value
        val schedule = state.schedule ?: return emptyList()
        val expectedDate = (serviceDate ?: schedule.serviceDate(tripId, state.now))?.value?.toString()
        val pred = state.predictions.firstOrNull { p ->
            p.tripId == tripId && (p.startDate.isEmpty() || expectedDate == null || p.startDate == expectedDate)
        }
        return Arrivals.tripStops(
            schedule = schedule,
            tripId = tripId,
            now = state.now,
            prediction = pred,
            currentSequence = currentSequence,
            serviceDate = serviceDate,
        )
    }

    /** Whether the city says this run of a trip does not happen. */
    fun isCancelled(tripId: String, serviceDate: ServiceDate): Boolean {
        val date = serviceDate.value.toString()
        return _uiState.value.predictions.any { p ->
            p.tripId == tripId && (p.startDate.isEmpty() || p.startDate == date) && p.isCancelled
        }
    }

    /** The rider's position, or `null` when it is unknown. Never a substitute such as the city centre. */
    fun currentLocation(): Coordinate? =
        locationController.fix.value?.let { Coordinate(it.latitude, it.longitude) }

    fun hasLocationPermission(): Boolean = locationController.hasPermission()

    /** Starts updates once permission is there, and says so when location is off for the whole device. */
    fun startLocation() {
        if (!locationController.hasPermission()) return
        if (!locationController.isEnabled()) reportLocationServicesOff()
        locationController.start()
    }

    /**
     * Centres the map on the rider, as soon as a position is known. Returns `false` when the location permission
     * is still missing.
     */
    fun locateMe(): Boolean {
        if (!locationController.hasPermission()) return false
        startLocation()
        val here = currentLocation()
        if (here != null) {
            flyToUser(here)
        } else if (locationController.isEnabled()) {
            pendingLocateUntilMs = SystemClock.elapsedRealtime() + PENDING_LOCATE_MS
        }
        return true
    }

    private var outsideMapJob: Job? = null

    private fun flyToUser(here: Coordinate) {
        // Far from the city the map has nothing to show: say so and stay, instead of moving into blank grey.
        outsideMapJob?.cancel()
        if (!MapCoverage.contains(here)) {
            _uiState.update { it.copy(outsideMapNotice = true) }
            outsideMapJob = scope.launch {
                delay(OUTSIDE_MAP_NOTICE_MS)
                _uiState.update { it.copy(outsideMapNotice = false) }
            }
            return
        }
        _uiState.update { it.copy(outsideMapNotice = false) }
        val sheetOpen = _uiState.value.activeSheet != null
        _uiState.update {
            it.copy(
                cameraRequest = CameraRequest.FlyTo(
                    id = cameraReqCounter.getAndIncrement(),
                    coordinate = here,
                    minimumZoom = 15.0,
                    bottomInsetDp = if (sheetOpen) 340.0 else 0.0,
                ),
            )
        }
    }

    fun buildMapPreferences(isDark: Boolean): MapPreferences {
        val prefs = _uiState.value.preferences
        return MapPreferences(
            isDark = isDark,
            palette = prefs.routePalette,
            lineWidthScale = prefs.routeLineWidth,
            stopVisibility = prefs.stopVisibility,
            markerSize = prefs.markerSize,
            focusStyle = prefs.focusStyle,
            focusFade = prefs.focusFade,
            hiddenRoutes = prefs.hiddenRoutes,
            estimateBusPositions = prefs.estimateBusPositions,
            smoothBusMovement = prefs.smoothBusMovement,
            showRouteNameOnBuses = prefs.showRouteNameOnBuses,
            showStopNames = prefs.showStopNames,
        )
    }

    fun close() {
        backgroundPauseJob?.cancel()
        vehiclePollJob?.cancel()
        slowPollJob?.cancel()
        watchdogJob?.cancel()
        planJob?.cancel()
        networkMonitor.close()
    }

    private companion object {
        const val PINNED_TIMETABLE_KEY = "timetable.pinned"

        /** A time of the rider's own starts a quarter of an hour from now. */
        const val PLAN_DEFAULT_AHEAD_SECONDS = 15L * 60
        const val LINK_CHECK_INTERVAL_MS = 15_000L
        const val MAX_PREDICTION_AGE_SECONDS = 180L
        const val PENDING_LOCATE_MS = 15_000L
        const val OUTSIDE_MAP_NOTICE_MS = 5_000L
        const val NEARBY_REFRESH_METERS = 100.0
        const val BACKGROUND_PAUSE_GRACE_MS = 1_500L
    }
}

/**
 * Android [AndroidViewModel] wrapper preserving [AppModel] across configuration changes.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    val model: AppModel = AppModel(application, viewModelScope)

    override fun onCleared() {
        model.close()
        super.onCleared()
    }
}
