package dev.kosuke.routeline.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.kosuke.routeline.R
import dev.kosuke.routeline.applyAppLanguage
import dev.kosuke.routeline.core.StopBoard
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.FleetCounts
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.map.BusHighlight
import dev.kosuke.routeline.map.MapContainer
import dev.kosuke.routeline.map.MapDefaults
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapState
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.state.ActiveSheet
import dev.kosuke.routeline.state.AppModel
import dev.kosuke.routeline.state.SettingsPage
import dev.kosuke.routeline.state.AppUiState
import dev.kosuke.routeline.state.TimetableMismatch
import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import dev.kosuke.routeline.support.safeSecondsBetween
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Root map screen keeping ONE single [MapContainer] permanently mounted across all mode changes,
 * sheet openings/closings, and phone-to-wide layout transitions (`< 700dp` <-> `>= 700dp`).
 */
@Composable
fun RootScreen(
    model: AppModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val uiState by model.uiState.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val isDark = when (uiState.preferences.appearanceMode) {
        AppearanceMode.DARK -> true
        AppearanceMode.LIGHT -> false
        AppearanceMode.SYSTEM -> systemDark
    }

    fun performHaptic() {
        if (uiState.preferences.hapticFeedback) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    DisposableEffect(lifecycleOwner, model) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.onForeground()
                Lifecycle.Event.ON_STOP -> model.onBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val isSystem24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val zoneId = uiState.schedule?.timeZone ?: ZoneId.of("America/Chicago")
    val timeText = remember(zoneId, uiState.preferences.clockFormat, uiState.preferences.arrivalStyle, isSystem24Hour) {
        TimeText(
            zoneId = zoneId,
            clockFormat = uiState.preferences.clockFormat,
            arrivalStyle = uiState.preferences.arrivalStyle,
            isSystem24Hour = isSystem24Hour,
        )
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            model.startLocation()
            model.refreshNearbyStops()
            val latest = model.uiState.value
            val usesMyLocation = latest.planFrom is PlaceChoice.MyLocation ||
                latest.planTo is PlaceChoice.MyLocation ||
                latest.planVias.any { it.place is PlaceChoice.MyLocation }
            if (latest.appMode == AppMode.PLAN) {
                if (usesMyLocation && latest.planTo != null) {
                    model.runPlanSearch()
                }
            } else {
                model.locateMe()
            }
        } else {
            model.reportLocationDenied()
        }
    }

    var pendingNotifAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showNotificationsOff by remember { mutableStateOf(false) }
    fun runIfNotificationsOn(action: () -> Unit) {
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) action() else showNotificationsOff = true
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            pendingNotifAction?.let(::runIfNotificationsOn)
        } else {
            showNotificationsOff = true
        }
        pendingNotifAction = null
    }

    fun ensureNotificationPermission(onReady: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runIfNotificationsOn(onReady)
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            runIfNotificationsOn(onReady)
        } else {
            pendingNotifAction = onReady
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestLocationPermissionIfMissing() {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    fun turnOnLocation() {
        if (model.hasLocationPermission()) model.startLocation() else requestLocationPermissionIfMissing()
    }

    val selectedStopId = (uiState.activeSheet as? ActiveSheet.Stop)?.stopId ?: uiState.dockedStopId
    val selectedVehicleId = (uiState.activeSheet as? ActiveSheet.Bus)?.vehicleId ?: uiState.dockedVehicleId

    val (journeyLines, journeyPins) = remember(
        uiState.shownJourney,
        uiState.activeSheet,
        uiState.schedule,
        uiState.overlay,
        uiState.preferences.routePalette,
        isDark,
    ) {
        model.buildJourneyOverlay(isDark)
    }

    val mapState = remember(
        uiState.overlay,
        uiState.focus,
        uiState.preferences,
        isDark,
        selectedStopId,
        selectedVehicleId,
        uiState.alertRoutes,
        uiState.offRouteVehicleIds,
        uiState.drawnBuses,
        uiState.idleBuses,
        journeyLines,
        journeyPins,
        uiState.userLocation,
    ) {
        MapState(
            overlay = uiState.overlay,
            focus = uiState.focus,
            prefs = model.buildMapPreferences(isDark),
            selectedStopId = selectedStopId,
            selectedVehicleId = selectedVehicleId,
            alertRoutes = uiState.alertRoutes,
            offRouteVehicleIds = uiState.offRouteVehicleIds,
            buses = uiState.drawnBuses,
            idleBuses = uiState.idleBuses,
            journeyLines = journeyLines,
            journeyPins = journeyPins,
            userLocation = uiState.userLocation,
        )
    }

    val rememberedLat = if (uiState.preferences.rememberMapPosition) uiState.preferences.lastLatitude else null
    val rememberedLon = if (uiState.preferences.rememberMapPosition) uiState.preferences.lastLongitude else null
    val rememberedZoom = if (uiState.preferences.rememberMapPosition) uiState.preferences.lastZoom else null
    val initialLat = uiState.inSessionCamera?.latitude ?: rememberedLat ?: MapDefaults.MADISON_LATITUDE
    val initialLon = uiState.inSessionCamera?.longitude ?: rememberedLon ?: MapDefaults.MADISON_LONGITUDE
    val initialZoom = uiState.inSessionCamera?.zoom ?: rememberedZoom ?: MapDefaults.MADISON_ZOOM

    val sheetIdentity = when (val sheet = uiState.activeSheet) {
        is ActiveSheet.Stop -> "stop:${sheet.stopId}"
        is ActiveSheet.Bus -> "bus:${sheet.vehicleId}"
        is ActiveSheet.Trip -> "trip:${sheet.tripId}:${sheet.serviceDate.value}"
        is ActiveSheet.Journey -> "journey:${sheet.journey.id}"
        is ActiveSheet.Punctuality -> "punct:${sheet.routeId}:${sheet.stopId}"
        null -> null
    }
    var isSheetExpanded by rememberSaveable(sheetIdentity) {
        mutableStateOf(uiState.activeSheet is ActiveSheet.Punctuality)
    }

    val activeAlertsCount = remember(uiState.alerts, uiState.now) {
        uiState.alerts.count { it.isActive(uiState.now) }
    }

    val busCount = uiState.serviceStatus?.busesOnRoad ?: uiState.vehicles.count { it.tripId.isNotBlank() }
    val isFeedLate = (uiState.feedAgeSeconds ?: 0.0) > 75.0
    val localizedStatusText = localizedStatusPillText(
        ageSeconds = uiState.feedAgeSeconds,
        buses = busCount,
        offline = !uiState.isOnline,
        failing = uiState.isFeedFailing,
        late = isFeedLate,
    )

    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var showTimetableMismatchDialog by remember { mutableStateOf(false) }

    BackHandler(
        enabled = drawerState.isOpen ||
            uiState.showMyBuses ||
            uiState.showTimetables ||
            uiState.showLicenses ||
            uiState.showSettings ||
            uiState.showDataSettings ||
            uiState.showRoutesSheet ||
            uiState.showSearchSheet ||
            uiState.activeSheet != null ||
            uiState.appMode != AppMode.MAP,
    ) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            uiState.showDataSettings -> model.setShowDataSettings(false)
            uiState.showMyBuses -> model.setShowMyBuses(false)
            uiState.showTimetables -> model.setShowTimetables(false)
            uiState.showLicenses -> model.setShowLicenses(false)
            uiState.settingsPage != null -> model.closeSettingsPage()
            uiState.showSettings -> model.setShowSettings(false)
            uiState.showRoutesSheet -> model.setShowRoutesSheet(false)
            uiState.showSearchSheet -> model.setShowSearchSheet(false)
            uiState.activeSheet is ActiveSheet.Punctuality -> {
                val p = uiState.activeSheet as ActiveSheet.Punctuality
                if (p.returnToStopId != null) {
                    model.selectStop(p.returnToStopId, fly = false)
                } else {
                    model.closeSheet()
                }
            }
            uiState.activeSheet != null -> model.closeSheet()
            uiState.appMode != AppMode.MAP -> model.setAppMode(AppMode.MAP)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            RoutelineDrawerContent(
                mode = uiState.appMode,
                alertCount = activeAlertsCount,
                onSelectMode = { mode ->
                    scope.launch { drawerState.close() }
                    model.setAppMode(mode)
                },
                onOpenRoutes = {
                    scope.launch { drawerState.close() }
                    model.setShowRoutesSheet(true)
                },
                onOpenSearch = {
                    scope.launch { drawerState.close() }
                    model.setShowSearchSheet(true)
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    model.setShowSettings(true)
                },
            )
        },
        modifier = modifier.fillMaxSize(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val widthDp = maxWidth.value.toDouble()
            val isCompact = maxHeight < 480.dp
            val isWide = WideLayout.isWide(widthDp, isCompact = isCompact)
            LaunchedEffect(isWide) {
                if (isWide && drawerState.isOpen) {
                    drawerState.close()
                }
            }
            val showsWidePanel = isWide && WideLayout.showsPanel(uiState.appMode, uiState.activeSheet != null)
            val leadingInsetDp = when {
                showsWidePanel -> WideLayout.leadingInsetDp(widthDp)
                isWide -> WideLayout.panelOriginDp
                else -> 0.0
            }

            val restingSheetHeight = minOf(340.dp, maxHeight * 0.50f).coerceAtLeast(180.dp)
            val expandedSheetHeight = (maxHeight * 0.84f).coerceAtLeast(restingSheetHeight)
            val sheetHeight by animateDpAsState(
                targetValue = if (isSheetExpanded) expandedSheetHeight else restingSheetHeight,
                label = "detailSheetHeight",
            )

            // 1. Always-mounted full-screen MapContainer (never recreated across layout/mode changes)
            MapContainer(
                mapState = mapState,
                schedule = uiState.schedule,
                vehicleDelays = uiState.vehicleDelays,
                busAnimator = model.busAnimator,
                initialLatitude = initialLat,
                initialLongitude = initialLon,
                initialZoom = initialZoom,
                cameraRequest = uiState.cameraRequest,
                onMapTap = model::handleMapTap,
                onCameraMoved = model::saveCameraPosition,
                onCameraSnapshot = model::noteInSessionCamera,
                onCameraRequestHandled = model::consumeCameraRequest,
                leadingInsetDp = leadingInsetDp,
                isWide = isWide,
                onMapLongPress = { lat, lon ->
                    performHaptic()
                    model.setDroppedPin(Coordinate(lat, lon))
                },
                modifier = Modifier.fillMaxSize(),
            )

            // 2. Wide Rail + Panel OR Phone top bar + full-screen mode overlay
            if (isWide) {
                WideRail(
                    mode = uiState.appMode,
                    alertCount = activeAlertsCount,
                    onSelectMode = model::setAppMode,
                    onOpenRoutes = { model.setShowRoutesSheet(true) },
                    onOpenSearch = { model.setShowSearchSheet(true) },
                    onOpenSettings = { model.setShowSettings(true) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = WideLayout.RAIL_MARGIN_DP.dp, top = 12.dp),
                )

                if (showsWidePanel) {
                    val panelW = WideLayout.panelWidthDp(widthDp).dp
                    WidePanel(
                        hasDetailSheet = uiState.activeSheet != null,
                        onPutAwayDetail = {
                            performHaptic()
                            model.minimizeSheet()
                        },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(
                                start = WideLayout.panelOriginDp.dp,
                                top = 12.dp,
                                bottom = 16.dp,
                            )
                            .width(panelW)
                            .fillMaxHeight(),
                    ) {
                        val activeSheet = uiState.activeSheet
                        when {
                            activeSheet != null -> ActiveSheetContent(
                                activeSheet = activeSheet,
                                uiState = uiState,
                                model = model,
                                timeText = timeText,
                                isDark = isDark,
                                isWide = true,
                                onHaptic = ::performHaptic,
                                onEnsureNotificationPermission = ::ensureNotificationPermission,
                                onRequestLocationPermission = ::requestLocationPermissionIfMissing,
                                onTurnOnLocation = ::turnOnLocation,
                            )
                            uiState.appMode == AppMode.INFO -> InfoScreen(
                                statusPillText = localizedStatusText,
                                serviceStatus = uiState.serviceStatus,
                                alerts = uiState.alerts,
                                schedule = uiState.schedule,
                                overlay = uiState.overlay,
                                punctuality = uiState.punctuality,
                                predictions = uiState.predictions,
                                vehicles = uiState.vehicles,
                                preferences = uiState.preferences,
                                now = uiState.now,
                                timeText = timeText,
                                isDark = isDark,
                                showCloseButton = false,
                                onRefreshNow = model::refreshNow,
                                onFocusLateBuses = { model.focusLateBuses(closeModeToMap = false) },
                                onFocusEarlyBuses = { model.focusEarlyBuses(closeModeToMap = false) },
                                onFocusRouteDelays = { rId ->
                                    model.focusLateBuses(routeId = rId, closeModeToMap = false)
                                },
                                onShowAlertOnMap = { alert ->
                                    model.focusAlertOnMap(alert, closeModeToMap = false)
                                },
                                onSelectStop = { sId -> model.selectStop(sId, fly = true) },
                                onSelectSilentTrip = { st ->
                                    model.selectTrip(
                                        Arrival(
                                            tripId = st.tripId,
                                            routeId = st.routeId,
                                            headsign = st.headsign,
                                            serviceDate = st.serviceDate,
                                            sequence = 1,
                                            scheduled = st.scheduledStart,
                                            predicted = null,
                                            status = Arrival.Status.SCHEDULED,
                                            vehicle = null,
                                            cancelled = false,
                                        ),
                                    )
                                },
                                onClose = { model.setAppMode(AppMode.MAP) },
                            )
                            uiState.appMode == AppMode.PLAN -> PlanScreenHost(
                                uiState = uiState,
                                model = model,
                                timeText = timeText,
                                isDark = isDark,
                                showCloseButton = false,
                                onRequestLocationPermission = ::requestLocationPermissionIfMissing,
                                onTurnOnLocation = ::turnOnLocation,
                            )
                        }
                    }
                }
            }

            // 3. Top-left MenuButton (phone) + StatusPill, FocusChip, RouteChooser & FailureBanner
            val topStartInset = if (isWide) leadingInsetDp.dp else 12.dp
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = topStartInset, top = 12.dp, end = 72.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!isWide) {
                        MenuButton(
                            onClick = { scope.launch { drawerState.open() } },
                            alertCount = activeAlertsCount,
                        )
                    }
                    LiveStatusPill(
                        feedTimestamp = uiState.feedTimestamp,
                        fallbackAgeSeconds = uiState.feedAgeSeconds,
                        busCount = busCount,
                        isOnline = uiState.isOnline,
                        isFailing = uiState.isFeedFailing,
                        onClick = { model.setShowLiveSummary(true) },
                    )
                }

                if (uiState.isLoadingSchedule && uiState.overlay == null) {
                    LoadingChip()
                }

                if (uiState.timetableMismatch != null) {
                    TimetableChip(
                        mismatch = uiState.timetableMismatch!!,
                        onClick = { showTimetableMismatchDialog = true },
                    )
                }

                if (uiState.focus.isActive) {
                    if (uiState.focus.highlightedBuses.isNotEmpty() && uiState.focus.routes.size != 1) {
                        val hasLate = uiState.focus.highlightedBuses.values.any { it == BusHighlight.LATE }
                        val count = uiState.focus.highlightedBuses.size
                        HighlightFocusChip(
                            text = if (hasLate) {
                                stringResource(R.string.focus_late_buses_count, count)
                            } else {
                                stringResource(R.string.focus_early_buses_count, count)
                            },
                            isLate = hasLate,
                            onClear = model::clearFocus,
                        )
                    } else if (uiState.focus.routes.size > 1) {
                        MultiRouteFocusChip(
                            routeIds = uiState.focus.routes.toList(),
                            overlay = uiState.overlay,
                            palette = uiState.preferences.routePalette,
                            isDark = isDark,
                            onClear = model::clearFocus,
                        )
                    } else if (uiState.focus.routes.isNotEmpty()) {
                        val focusedRouteId = uiState.focus.routes.first()
                        FocusChip(
                            routeId = focusedRouteId,
                            focus = uiState.focus,
                            overlay = uiState.overlay,
                            isAlerted = focusedRouteId in uiState.alertRoutes,
                            palette = uiState.preferences.routePalette,
                            isDark = isDark,
                            onSelectDirectionAndHeadsign = { dir, headsign ->
                                model.focusRoute(
                                    routeId = focusedRouteId,
                                    directionId = dir,
                                    headsign = headsign,
                                    fit = true,
                                )
                            },
                            onClear = model::clearFocus,
                        )
                    }
                }

                if (uiState.routeChooserCandidates.size > 1) {
                    RouteChooser(
                        routeIds = uiState.routeChooserCandidates,
                        overlay = uiState.overlay,
                        palette = uiState.preferences.routePalette,
                        isDark = isDark,
                        onChooseRoute = { rId -> model.focusRoute(rId, fit = false) },
                        onDismiss = model::dismissRouteChooser,
                    )
                }

                if (uiState.isFeedFailing && uiState.isOnline) {
                    FailureBanner(onRetry = model::refreshNow)
                }
            }

            // 4. Top-right floating action buttons (Find a stop, Routes, My Location)
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 12.dp),
            ) {
                SmallFloatingActionButton(
                    onClick = { model.setShowSearchSheet(true) },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.nav_find_stop),
                    )
                }

                SmallFloatingActionButton(
                    onClick = { model.setShowRoutesSheet(true) },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = stringResource(R.string.nav_routes),
                    )
                }

                SmallFloatingActionButton(
                    onClick = {
                        if (!model.locateMe()) {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = stringResource(R.string.action_my_location),
                    )
                }
            }

            // 5. Bottom-right Dock chips (only rendered when no detail sheet is open)
            if (uiState.activeSheet == null) {
                val dockedStop = uiState.dockedStopId?.let { uiState.overlay?.stops?.get(it) }
                val dockedVehicle = uiState.dockedVehicleId?.let { vId ->
                    uiState.vehicles.firstOrNull { it.id == vId }
                }
                val dockedTrip = dockedVehicle?.tripId?.let { uiState.schedule?.trips?.get(it) }
                Dock(
                    dockedStop = dockedStop,
                    dockedVehicleId = uiState.dockedVehicleId,
                    dockedVehicleRouteId = dockedTrip?.routeId ?: dockedVehicle?.routeId,
                    dockedVehicleHeadsign = dockedTrip?.headsign,
                    overlay = uiState.overlay,
                    palette = uiState.preferences.routePalette,
                    isDark = isDark,
                    onReopenStop = model::reopenDockedStop,
                    onCloseStop = model::closeDockedStop,
                    onReopenBus = model::reopenDockedBus,
                    onCloseBus = model::closeDockedBus,
                    dockedJourney = uiState.dockedJourney,
                    onReopenJourney = model::reopenDockedJourney,
                    onCloseJourney = model::closeDockedJourney,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 12.dp, bottom = 16.dp),
                )
            }

            // 6. Phone full-screen mode overlays (Info / Plan) when no detail sheet is open
            if (!isWide && uiState.appMode != AppMode.MAP && uiState.activeSheet == null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding(),
                    ) {
                        when (uiState.appMode) {
                            AppMode.INFO -> InfoScreen(
                                statusPillText = localizedStatusText,
                                serviceStatus = uiState.serviceStatus,
                                alerts = uiState.alerts,
                                schedule = uiState.schedule,
                                overlay = uiState.overlay,
                                punctuality = uiState.punctuality,
                                predictions = uiState.predictions,
                                vehicles = uiState.vehicles,
                                preferences = uiState.preferences,
                                now = uiState.now,
                                timeText = timeText,
                                isDark = isDark,
                                showCloseButton = true,
                                onRefreshNow = model::refreshNow,
                                onFocusLateBuses = { model.focusLateBuses(closeModeToMap = true) },
                                onFocusEarlyBuses = { model.focusEarlyBuses(closeModeToMap = true) },
                                onFocusRouteDelays = { rId ->
                                    model.focusLateBuses(routeId = rId, closeModeToMap = true)
                                },
                                onShowAlertOnMap = { alert ->
                                    model.focusAlertOnMap(alert, closeModeToMap = true)
                                },
                                onSelectStop = { sId -> model.selectStop(sId, fly = true) },
                                onSelectSilentTrip = { st ->
                                    model.selectTrip(
                                        Arrival(
                                            tripId = st.tripId,
                                            routeId = st.routeId,
                                            headsign = st.headsign,
                                            serviceDate = st.serviceDate,
                                            sequence = 1,
                                            scheduled = st.scheduledStart,
                                            predicted = null,
                                            status = Arrival.Status.SCHEDULED,
                                            vehicle = null,
                                            cancelled = false,
                                        ),
                                    )
                                },
                                onClose = { model.setAppMode(AppMode.MAP) },
                            )
                            AppMode.PLAN -> PlanScreenHost(
                                uiState = uiState,
                                model = model,
                                timeText = timeText,
                                isDark = isDark,
                                showCloseButton = true,
                                onRequestLocationPermission = ::requestLocationPermissionIfMissing,
                                onTurnOnLocation = ::turnOnLocation,
                            )
                            AppMode.MAP -> Unit
                        }
                    }
                }
            }

            // 7. Phone non-blocking bottom detail sheet overlay (keeps map above interactive!)
            val activeSheet = uiState.activeSheet
            if (!isWide && activeSheet != null) {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    tonalElevation = 8.dp,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHeight),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                    ) {
                        val dragThresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    onClickLabel = stringResource(
                                        if (isSheetExpanded) R.string.action_collapse else R.string.action_expand,
                                    ),
                                ) { isSheetExpanded = !isSheetExpanded }
                                .pointerInput(isSheetExpanded, dragThresholdPx) {
                                    var dragTotal = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { dragTotal = 0f },
                                        onVerticalDrag = { _, dragAmount -> dragTotal += dragAmount },
                                        onDragEnd = {
                                            if (dragTotal < -dragThresholdPx) {
                                                isSheetExpanded = true
                                            } else if (dragTotal > dragThresholdPx) {
                                                if (isSheetExpanded) {
                                                    isSheetExpanded = false
                                                } else {
                                                    performHaptic()
                                                    model.minimizeSheet()
                                                }
                                            }
                                        },
                                    )
                                }
                                .padding(vertical = 12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                        }

                        ActiveSheetContent(
                            activeSheet = activeSheet,
                            uiState = uiState,
                            model = model,
                            timeText = timeText,
                            isDark = isDark,
                            isWide = false,
                            onHaptic = ::performHaptic,
                            onEnsureNotificationPermission = ::ensureNotificationPermission,
                            onRequestLocationPermission = ::requestLocationPermissionIfMissing,
                            onTurnOnLocation = ::turnOnLocation,
                        )
                    }
                }
            }
        }
    }

    // Dropped Pin Dialog (from Map Long-Press)
    val pinCoord = uiState.droppedPin
    if (pinCoord != null) {
        val pinLabel = stringResource(R.string.dropped_pin_title)
        AlertDialog(
            onDismissRequest = { model.setDroppedPin(null) },
            title = { Text(pinLabel) },
            text = {
                Text(stringResource(R.string.dropped_pin_coords, pinCoord.latitude, pinCoord.longitude))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.startDirectionsTo(
                            PlanPoint(
                                name = "$pinLabel (${String.format(Locale.US, "%.4f, %.4f", pinCoord.latitude, pinCoord.longitude)})",
                                coordinate = pinCoord,
                            ),
                        )
                    },
                ) {
                    Text(stringResource(R.string.dropped_pin_to_here))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            model.startDirectionsFrom(
                                PlanPoint(
                                    name = "$pinLabel (${String.format(Locale.US, "%.4f, %.4f", pinCoord.latitude, pinCoord.longitude)})",
                                    coordinate = pinCoord,
                                ),
                            )
                        },
                    ) {
                        Text(stringResource(R.string.dropped_pin_from_here))
                    }
                    TextButton(onClick = { model.setDroppedPin(null) }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
        )
    }

    // Modal Sheets: Routes, Search, Settings, Licenses
    if (uiState.showRoutesSheet) {
        ResponsiveModalDialog(onDismiss = { model.setShowRoutesSheet(false) }) {
            RoutesSheet(
                overlay = uiState.overlay,
                schedule = uiState.schedule,
                punctuality = uiState.punctuality,
                vehicles = uiState.vehicles,
                vehicleDelays = uiState.vehicleDelays,
                alertRoutes = uiState.alertRoutes,
                preferences = uiState.preferences,
                now = uiState.now,
                timeText = timeText,
                isDark = isDark,
                onFocusRouteDirection = { routeId, dir ->
                    model.focusRoute(routeId, directionId = dir, fit = true)
                    model.setShowRoutesSheet(false)
                },
                onToggleFavoriteRoute = model.preferencesStore::toggleFavoriteRoute,
                onToggleHiddenRoute = model.preferencesStore::toggleHiddenRoute,
                onShowAllRoutes = {
                    model.preferencesStore.update { it.copy(hiddenRoutes = emptySet()) }
                },
                onHideAllRoutes = {
                    val allIds = uiState.overlay?.orderedRoutes?.map { it.id }?.toSet().orEmpty()
                    model.preferencesStore.update { it.copy(hiddenRoutes = allIds) }
                },
                onClose = { model.setShowRoutesSheet(false) },
            )
        }
    }

    if (uiState.showSearchSheet) {
        ResponsiveModalDialog(onDismiss = { model.setShowSearchSheet(false) }) {
            SearchSheet(
                overlay = uiState.overlay,
                preferences = uiState.preferences,
                nearbyStopIds = uiState.nearbyStopIds,
                isDark = isDark,
                onSelectStop = { stopId ->
                    model.setShowSearchSheet(false)
                    model.selectStop(stopId, fly = true)
                },
                onSelectRoute = { routeId ->
                    model.setShowSearchSheet(false)
                    model.focusRoute(routeId, fit = true)
                },
                onClose = { model.setShowSearchSheet(false) },
            )
        }
    }

    if (uiState.showSettings) {
        val savedData = SavedDataActions(
            moveFavoriteStop = model.preferencesStore::moveFavoriteStop,
            removeFavoriteStop = model.preferencesStore::toggleFavorite,
            updatePlace = model.preferencesStore::updatePlace,
            removePlace = model.preferencesStore::removePlace,
            moveSavedTrip = model.preferencesStore::moveSavedTrip,
            removeSavedTrip = model.preferencesStore::removeSavedTrip,
            clearRecentTrips = model.preferencesStore::clearRecentTrips,
        )
        ResponsiveModalDialog(
            onDismiss = {
                when {
                    uiState.showMyBuses -> model.setShowMyBuses(false)
                    uiState.showTimetables -> model.setShowTimetables(false)
                    uiState.showLicenses -> model.setShowLicenses(false)
                    uiState.showDataSettings -> model.setShowDataSettings(false)
                    uiState.settingsPage != null -> model.closeSettingsPage()
                    else -> model.setShowSettings(false)
                }
            },
        ) {
            when {
                uiState.showMyBuses -> {
                    MyBusesScreen(
                        preferences = uiState.preferences,
                        overlay = uiState.overlay,
                        nearbyStopIds = uiState.nearbyStopIds,
                        timeText = timeText,
                        isDark = isDark,
                        onUpdatePreferences = model.preferencesStore::update,
                        onEnsureNotificationPermission = ::ensureNotificationPermission,
                        onSaveRule = model::saveWatchRule,
                        onDeleteRule = model::deleteWatchRule,
                        onToggleRule = model::toggleWatchRule,
                        onBack = { model.setShowMyBuses(false) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.showTimetables -> {
                    TimetablesScreen(
                        storedTimetables = uiState.storedTimetables,
                        pinnedTimetable = uiState.pinnedTimetable,
                        isRefreshingTimetable = uiState.isRefreshingTimetable,
                        updateResult = uiState.timetableUpdateResult,
                        schedule = uiState.schedule,
                        preferences = uiState.preferences,
                        onSwitchTimetable = { role -> model.switchTimetable(role, byHand = true) },
                        onChooseAutomatically = model::chooseTimetableAutomatically,
                        onRefreshTimetable = model::refreshTimetableNow,
                        onBack = { model.setShowTimetables(false) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.showLicenses -> {
                    LicensesScreen(
                        onBack = { model.setShowLicenses(false) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.showDataSettings -> {
                    DataSettingsScreen(
                        preferences = uiState.preferences,
                        dataUsage = uiState.dataUsage,
                        onUpdatePreferences = { transform -> model.preferencesStore.update(transform) },
                        onResetMeter = model.dataMeter::reset,
                        onBack = { model.setShowDataSettings(false) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.settingsPage == SettingsPage.TRIP_OPTIONS -> {
                    TripOptionsScreen(
                        preferences = uiState.preferences,
                        onUpdatePreferences = model.preferencesStore::update,
                        onBack = { model.setSettingsPage(null) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.settingsPage == SettingsPage.FAVORITE_STOPS -> {
                    FavoriteStopsScreen(
                        preferences = uiState.preferences,
                        overlay = uiState.overlay,
                        actions = savedData,
                        onBack = { model.setSettingsPage(null) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.settingsPage == SettingsPage.SAVED_PLACES -> {
                    SavedPlacesScreen(
                        preferences = uiState.preferences,
                        actions = savedData,
                        placePicker = { onPick, onDismiss ->
                            PlacePickerDialog(
                                title = stringResource(R.string.places_location_title),
                                allowsMyLocation = false,
                                overlay = uiState.overlay,
                                preferences = uiState.preferences,
                                isOnline = uiState.isOnline,
                                locationDenied = uiState.locationDenied,
                                onRequestLocationPermission = ::requestLocationPermissionIfMissing,
                                onSavePlace = model.preferencesStore::savePlace,
                                onPick = { choice -> if (choice is PlaceChoice.Point) onPick(choice.point) },
                                onDismiss = onDismiss,
                            )
                        },
                        onBack = model::closeSettingsPage,
                        onClose = { model.setShowSettings(false) },
                    )
                }
                else -> {
                    SettingsSheet(
                        preferences = uiState.preferences,
                        schedule = uiState.schedule,
                        isRefreshingTimetable = uiState.isRefreshingTimetable,
                        updateResult = uiState.timetableUpdateResult,
                        onUpdatePreferences = model.preferencesStore::update,
                        onChangeLanguage = { lang ->
                            model.preferencesStore.update { it.copy(language = lang) }
                            applyAppLanguage(lang)
                        },
                        onEnsureNotificationPermission = ::ensureNotificationPermission,
                        onRefreshTimetable = model::refreshTimetableNow,
                        onResetSettings = {
                            model.preferencesStore.resetKeepingSavedData()
                            applyAppLanguage(AppLanguage.SYSTEM)
                        },
                        navigation = SettingsNavigation(
                            dataSettings = { model.setShowDataSettings(true) },
                            myBuses = { model.setShowMyBuses(true) },
                            timetables = { model.setShowTimetables(true) },
                            tripOptions = { model.setSettingsPage(SettingsPage.TRIP_OPTIONS) },
                            savedPlaces = { model.setSettingsPage(SettingsPage.SAVED_PLACES) },
                            favoriteStops = { model.setSettingsPage(SettingsPage.FAVORITE_STOPS) },
                            about = { model.setShowLicenses(true) },
                        ),
                        onClose = { model.setShowSettings(false) },
                    )
                }
            }
        }
    }

    val mismatch = uiState.timetableMismatch
    if (showTimetableMismatchDialog && mismatch != null) {
        val fallbackBetterLabel = when (mismatch.betterRole) {
            dev.kosuke.routeline.state.TimetableRole.NEXT -> stringResource(R.string.timetables_role_next)
            dev.kosuke.routeline.state.TimetableRole.PREVIOUS -> stringResource(R.string.timetables_role_previous)
            else -> null
        }
        val betterLabel = formatServiceDateRange(mismatch.betterStart, mismatch.betterEnd) ?: fallbackBetterLabel
        AlertDialog(
            onDismissRequest = { showTimetableMismatchDialog = false },
            title = { Text(stringResource(R.string.timetable_mismatch_title)) },
            text = {
                Text(
                    text = if (mismatch.betterRole != null && betterLabel != null) {
                        stringResource(
                            R.string.timetable_mismatch_body_switch,
                            mismatch.active.matched,
                            mismatch.active.total,
                            betterLabel,
                        )
                    } else {
                        stringResource(
                            R.string.timetable_mismatch_body_update,
                            mismatch.active.matched,
                            mismatch.active.total,
                        )
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTimetableMismatchDialog = false
                        if (mismatch.betterRole != null) {
                            model.switchTimetable(mismatch.betterRole, byHand = true)
                        } else {
                            model.refreshTimetableNow()
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            if (mismatch.betterRole != null) {
                                R.string.timetable_mismatch_switch
                            } else {
                                R.string.timetable_mismatch_update
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showTimetableMismatchDialog = false
                        model.dismissTimetableMismatch()
                    },
                ) {
                    Text(stringResource(R.string.timetable_mismatch_keep))
                }
            },
        )
    }

    if (uiState.locationDenied) {
        AlertDialog(
            onDismissRequest = model::dismissLocationDenied,
            title = { Text(stringResource(R.string.location_denied_title)) },
            text = { Text(stringResource(R.string.location_denied_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.dismissLocationDenied()
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        runCatching { context.startActivity(intent) }
                    },
                ) {
                    Text(stringResource(R.string.location_denied_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = model::dismissLocationDenied) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (uiState.locationServicesOff) {
        AlertDialog(
            onDismissRequest = model::dismissLocationServicesOff,
            title = { Text(stringResource(R.string.location_off_title)) },
            text = { Text(stringResource(R.string.location_off_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.dismissLocationServicesOff()
                        runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                    },
                ) {
                    Text(stringResource(R.string.location_denied_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = model::dismissLocationServicesOff) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showNotificationsOff) {
        AlertDialog(
            onDismissRequest = { showNotificationsOff = false },
            title = { Text(stringResource(R.string.notifications_off_title)) },
            text = { Text(stringResource(R.string.notifications_off_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNotificationsOff = false
                        openNotificationSettings(context)
                    },
                ) {
                    Text(stringResource(R.string.location_denied_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNotificationsOff = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Dialogs
    if (uiState.showLiveSummary) {
        LiveSummaryCard(
            statusText = localizedStatusText,
            fleetCounts = uiState.fleetCounts,
            isOnline = uiState.isOnline,
            onRefreshNow = {
                model.refreshNow()
                model.setShowLiveSummary(false)
            },
            onDismiss = { model.setShowLiveSummary(false) },
        )
    }

    if (uiState.showDataSettings && !uiState.showSettings) {
        DataSettingsSheet(
            preferences = uiState.preferences,
            dataUsage = uiState.dataUsage,
            onUpdatePreferences = { transform -> model.preferencesStore.update(transform) },
            onResetMeter = model.dataMeter::reset,
            onDismiss = { model.setShowDataSettings(false) },
        )
    }
}

@Composable
private fun PlanScreenHost(
    uiState: AppUiState,
    model: AppModel,
    timeText: TimeText,
    isDark: Boolean,
    showCloseButton: Boolean,
    onRequestLocationPermission: () -> Unit,
    onTurnOnLocation: () -> Unit,
) {
    val isSaved = remember(
        uiState.planFrom,
        uiState.planTo,
        uiState.planVias,
        uiState.preferences.savedTrips,
    ) {
        val to = uiState.planTo ?: return@remember false
        model.preferencesStore.isSavedTrip(uiState.planFrom, to, uiState.planVias)
    }

    PlanScreen(
        state = PlanState(
            from = uiState.planFrom,
            to = uiState.planTo,
            vias = uiState.planVias,
            timeMode = uiState.planTimeMode,
            targetInstant = uiState.planTargetInstant,
            journeys = uiState.planJourneys,
            hasSearched = uiState.planHasSearched,
            needsLocation = uiState.planNeedsLocation,
            isPlanning = uiState.isPlanning,
            isLoadingMore = uiState.planIsLoadingMore,
            noEarlier = uiState.planNoEarlier,
            noLater = uiState.planNoLater,
            timetableReady = uiState.schedule != null,
            isSavedTrip = isSaved,
        ),
        actions = PlanActions(
            setFrom = model::setPlanFrom,
            setTo = model::setPlanTo,
            swap = model::swapPlanEnds,
            addVia = model::addPlanVia,
            setViaPlace = model::updatePlanViaPlace,
            setViaDwell = model::updatePlanViaDwell,
            removeVia = model::removePlanVia,
            setTimeMode = model::setPlanTimeMode,
            setTargetInstant = model::setPlanTargetInstant,
            toggleSaved = {
                uiState.planTo?.let { model.preferencesStore.toggleSavedTrip(uiState.planFrom, it, uiState.planVias) }
            },
            openTrip = { trip ->
                onRequestLocationPermission()
                model.openSavedTrip(trip)
            },
            search = model::runPlanSearch,
            loadEarlier = model::loadEarlierJourneys,
            loadLater = model::loadLaterJourneys,
            openJourney = model::openJourneyDetail,
            savePlace = model.preferencesStore::savePlace,
            removePlace = model.preferencesStore::removePlace,
            directionsTo = { point ->
                onRequestLocationPermission()
                model.startDirectionsTo(point)
            },
            directionsFrom = model::startDirectionsFrom,
            editPlaces = model::openSavedPlaces,
            removeTrip = model.preferencesStore::removeSavedTrip,
            moveTrip = model.preferencesStore::moveSavedTrip,
            updatePreferences = model.preferencesStore::update,
            requestLocationPermission = onRequestLocationPermission,
            turnOnLocation = onTurnOnLocation,
            close = { model.setAppMode(AppMode.MAP) },
        ),
        overlay = uiState.overlay,
        preferences = uiState.preferences,
        timeText = timeText,
        now = uiState.now,
        isOnline = uiState.isOnline,
        locationDenied = uiState.locationDenied,
        showCloseButton = showCloseButton,
    )
}

@Composable
private fun ActiveSheetContent(
    activeSheet: ActiveSheet,
    uiState: AppUiState,
    model: AppModel,
    timeText: TimeText,
    isDark: Boolean,
    isWide: Boolean,
    onHaptic: () -> Unit,
    onEnsureNotificationPermission: (onGranted: () -> Unit) -> Unit,
    onRequestLocationPermission: () -> Unit,
    onTurnOnLocation: () -> Unit,
) {
    when (activeSheet) {
        is ActiveSheet.Stop -> {
            val stop = uiState.overlay?.stops?.get(activeSheet.stopId)
            if (stop != null) {
                val routesAtStop = uiState.overlay.network.routesByStop[stop.id].orEmpty()
                val board = remember(
                    stop.id,
                    activeSheet.showFullTimetable,
                    activeSheet.showHiddenRoutes,
                    uiState.schedule,
                    uiState.predictions,
                    uiState.vehicles,
                    uiState.now,
                    uiState.stopBoardEarlierSeconds,
                    uiState.stopBoardWindowSeconds,
                    uiState.preferences.hiddenRoutes,
                    uiState.focus.routes,
                ) {
                    if (activeSheet.showFullTimetable) {
                        StopBoard.Board()
                    } else {
                        model.stopBoard(stop.id, activeSheet.showHiddenRoutes)
                    }
                }
                val alerts = remember(stop.id, routesAtStop, activeSheet.showHiddenRoutes, uiState.preferences.hiddenRoutes, uiState.alerts, uiState.now) {
                    val shown = if (activeSheet.showHiddenRoutes) {
                        routesAtStop
                    } else {
                        routesAtStop.filter { it !in uiState.preferences.hiddenRoutes }
                    }
                    model.alertsForStop(stop.id, shown)
                }
                StopSheet(
                    stop = stop,
                    showFullTimetable = activeSheet.showFullTimetable,
                    showHiddenRoutes = activeSheet.showHiddenRoutes,
                    board = board,
                    alerts = alerts,
                    schedule = uiState.schedule,
                    overlay = uiState.overlay,
                    punctuality = uiState.punctuality,
                    predictions = uiState.predictions,
                    vehicles = uiState.vehicles,
                    preferences = uiState.preferences,
                    userLocation = uiState.userLocation,
                    isFavorite = stop.id in uiState.preferences.favoriteStops,
                    hasEarlierWindow = uiState.stopBoardEarlierSeconds > 0L,
                    boardIsExtended = uiState.stopBoardEarlierSeconds > 0L ||
                        uiState.stopBoardWindowSeconds > StopBoard.DEFAULT_WINDOW_SECONDS,
                    canShowEarlier = uiState.stopBoardEarlierSeconds < StopBoard.LONGEST_EARLIER_SECONDS,
                    canShowLater = uiState.stopBoardWindowSeconds < StopBoard.LONGEST_WINDOW_SECONDS,
                    now = uiState.now,
                    timeText = timeText,
                    isDark = isDark,
                    onToggleFavorite = {
                        onHaptic()
                        model.preferencesStore.toggleFavorite(stop.id)
                    },
                    onToggleFullTimetable = model::toggleFullTimetable,
                    onToggleShowHiddenRoutes = model::toggleShowHiddenRoutesInStopSheet,
                    onShowEarlier = model::showEarlierDepartures,
                    onShowLater = model::showLaterDepartures,
                    onResetBoard = model::resetBoard,
                    onRefresh = model::refreshNow,
                    onSelectArrival = { arr -> model.selectTrip(arr, returnToStopId = stop.id) },
                    onSelectTimetableEntry = { dep, liveArr ->
                        val target = liveArr ?: Arrival(
                            tripId = dep.tripId,
                            routeId = dep.routeId,
                            headsign = dep.headsign,
                            serviceDate = dep.serviceDate,
                            sequence = dep.sequence,
                            scheduled = dep.time,
                            predicted = null,
                            status = Arrival.Status.SCHEDULED,
                            vehicle = null,
                            cancelled = false,
                        )
                        model.selectTrip(target, returnToStopId = stop.id)
                    },
                    onMinimize = {
                        onHaptic()
                        model.minimizeSheet()
                    },
                    onClose = model::closeSheet,
                    onDirectionsToStop = {
                        onRequestLocationPermission()
                        model.startDirectionsTo(
                            PlanPoint(
                                name = stop.name,
                                coordinate = Coordinate(stop.latitude, stop.longitude),
                                stopId = stop.id,
                            ),
                        )
                    },
                    onOpenPunctuality = { rId, sId, dayType, wholeRoute ->
                        model.openPunctualityDetail(
                            routeId = rId,
                            stopId = sId,
                            returnToStopId = stop.id,
                            initialDayType = dayType,
                            initialWholeRoute = wholeRoute,
                        )
                    },
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = activeSheet.stopId,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = model::closeSheet) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }
            }
        }

        is ActiveSheet.Bus -> {
            val vehicle = uiState.vehicles.firstOrNull { it.id == activeSheet.vehicleId }
            val tripId = vehicle?.tripId.orEmpty()
            val routeId = (uiState.schedule?.trips?.get(tripId)?.routeId ?: vehicle?.routeId).orEmpty()
            val stops = remember(tripId, vehicle?.currentStopSequence, uiState.schedule, uiState.predictions, uiState.now) {
                if (tripId.isNotEmpty()) {
                    model.tripStops(
                        tripId = tripId,
                        currentSequence = vehicle?.currentStopSequence,
                    )
                } else {
                    emptyList()
                }
            }
            val alerts = remember(routeId, uiState.alerts, uiState.now) {
                if (routeId.isNotEmpty()) model.alertsForRoute(routeId) else emptyList()
            }
            BusSheet(
                vehicle = vehicle,
                schedule = uiState.schedule,
                overlay = uiState.overlay,
                delaySeconds = uiState.vehicleDelays[activeSheet.vehicleId],
                nextTrip = uiState.nextTripsByVehicle[activeSheet.vehicleId],
                isOffRoute = activeSheet.vehicleId in uiState.offRouteVehicleIds,
                alerts = alerts,
                tripStops = stops,
                returnToStopId = activeSheet.returnToStopId,
                timeText = timeText,
                preferences = uiState.preferences,
                onBackToStop = { stopId -> model.selectStop(stopId, fly = true) },
                onSelectStop = { stopId -> model.selectStop(stopId, fly = true) },
                onMinimize = {
                    onHaptic()
                    model.minimizeSheet()
                },
                onClose = model::closeSheet,
            )
        }

        is ActiveSheet.Trip -> {
            val stops = remember(activeSheet.tripId, activeSheet.serviceDate, uiState.schedule, uiState.predictions, uiState.now) {
                model.tripStops(
                    tripId = activeSheet.tripId,
                    serviceDate = activeSheet.serviceDate,
                )
            }
            TripSheet(
                tripId = activeSheet.tripId,
                schedule = uiState.schedule,
                overlay = uiState.overlay,
                tripStops = stops,
                returnToStopId = activeSheet.returnToStopId,
                now = uiState.now,
                timeText = timeText,
                preferences = uiState.preferences,
                onBackToStop = { stopId -> model.selectStop(stopId, fly = true) },
                onSelectStop = { stopId -> model.selectStop(stopId, fly = true) },
                onClose = model::closeSheet,
            )
        }

        is ActiveSheet.Journey -> {
            JourneySheet(
                journey = activeSheet.journey,
                fromLabel = activeSheet.fromLabel,
                toLabel = activeSheet.toLabel,
                overlay = uiState.overlay,
                punctuality = uiState.punctuality,
                timeText = timeText,
                palette = uiState.preferences.routePalette,
                reminderLeadMinutes = uiState.preferences.reminderLeadMinutes,
                isReminderSet = activeSheet.journey.id in uiState.scheduledReminderIds,
                onShowOnMap = {
                    model.showJourneyOnMap(
                        journey = activeSheet.journey,
                        fromLabel = activeSheet.fromLabel,
                        toLabel = activeSheet.toLabel,
                        isWide = isWide,
                    )
                },
                onToggleReminder = { model.toggleDepartureReminder(activeSheet.journey, timeText) },
                onEnsureNotificationPermission = onEnsureNotificationPermission,
                onSelectStop = { stopId -> model.selectStop(stopId, fly = true) },
                onMinimize = {
                    onHaptic()
                    model.minimizeSheet()
                },
                onClose = model::closeSheet,
            )
        }

        is ActiveSheet.Punctuality -> {
            PunctualityDetailSheet(
                routeId = activeSheet.routeId,
                stopId = activeSheet.stopId,
                overlay = uiState.overlay,
                punctuality = uiState.punctuality,
                now = uiState.now,
                timeText = timeText,
                palette = uiState.preferences.routePalette,
                isDark = isDark,
                hasBackTarget = activeSheet.returnToStopId != null,
                initialDayType = activeSheet.initialDayType,
                initialWholeRoute = activeSheet.initialWholeRoute,
                onBack = {
                    val backId = activeSheet.returnToStopId
                    if (backId != null) {
                        model.selectStop(backId, fly = false)
                    } else {
                        model.closeSheet()
                    }
                },
                onClose = model::closeSheet,
            )
        }
    }
}

@Composable
private fun ResponsiveModalDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.92f),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiRouteFocusChip(
    routeIds: List<String>,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (rId in routeIds.take(6)) {
                    RouteBadge(
                        routeId = rId,
                        overlay = overlay,
                        palette = palette,
                    )
                }
            }
            IconButton(onClick = onClear) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_clear_focus),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun HighlightFocusChip(
    text: String,
    isLate: Boolean,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(if (isLate) Color(0xFFDC2626) else Color(0xFF2563EB)),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = onClear) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_clear_focus),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    isOnline: Boolean,
    isFailing: Boolean,
    isLate: Boolean,
    hasFeed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when {
        !isOnline || !hasFeed -> Color(0xFF94A3B8)
        isFailing || isLate -> Color(0xFFF59E0B)
        else -> Color(0xFF16A34A)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LiveSummaryCard(
    statusText: String,
    fleetCounts: FleetCounts,
    isOnline: Boolean,
    onRefreshNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.live_summary_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                ) {
                    FleetMetric(
                        label = stringResource(R.string.live_summary_buses_on_road),
                        count = fleetCounts.total,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FleetMetric(
                        label = stringResource(R.string.live_summary_on_time),
                        count = fleetCounts.onTime,
                        color = Color(0xFF16A34A),
                    )
                    FleetMetric(
                        label = stringResource(R.string.live_summary_late),
                        count = fleetCounts.late,
                        color = Color(0xFFDC2626),
                    )
                    FleetMetric(
                        label = stringResource(R.string.live_summary_early),
                        count = fleetCounts.early,
                        color = Color(0xFF2563EB),
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text(
                    text = if (!isOnline) {
                        stringResource(R.string.live_summary_offline_note)
                    } else {
                        stringResource(R.string.live_summary_dashed_ring_note)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onRefreshNow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.live_summary_refresh_now))
                }
            }
        }
    }
}

@Composable
private fun FleetMetric(
    label: String,
    count: Int,
    color: Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FocusChip(
    routeId: String,
    focus: MapFocus,
    overlay: MapOverlay?,
    isAlerted: Boolean,
    palette: RoutePalette,
    isDark: Boolean,
    onSelectDirectionAndHeadsign: (directionId: Int?, headsign: String?) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val variants = overlay?.network?.variantsOf(routeId).orEmpty()
    val patterns = overlay?.network?.patternsOf(routeId).orEmpty()
    val routeInfo = overlay?.routes?.get(routeId)

    val currentDirectionLabel = when {
        focus.headsign != null -> focus.headsign.prettyHeadsign()
        focus.direction != null -> variants.firstOrNull { it.direction == focus.direction }?.directionName
            ?.takeIf { it.isNotBlank() }?.let { localizedDirectionName(it) }
            ?: routeInfo?.longName.orEmpty()
        else -> routeInfo?.longName?.ifBlank { stringResource(R.string.focus_all_directions) }
            ?: stringResource(R.string.focus_all_directions)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            shadowElevation = 4.dp,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            ) {
                RouteBadge(
                    routeId = routeId,
                    overlay = overlay,
                    palette = palette,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { menuExpanded = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = currentDirectionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.focus_all_directions)) },
                        onClick = {
                            menuExpanded = false
                            onSelectDirectionAndHeadsign(null, null)
                        },
                    )
                    for (variant in variants) {
                        val dirTitle = variant.directionName.takeIf { it.isNotBlank() }
                            ?.let { localizedDirectionName(it) }
                            ?: variant.headsigns.firstOrNull()?.prettyHeadsign()
                            ?: stringResource(R.string.direction_fallback, variant.direction)
                        DropdownMenuItem(
                            text = { Text(text = dirTitle, fontWeight = FontWeight.SemiBold) },
                            onClick = {
                                menuExpanded = false
                                onSelectDirectionAndHeadsign(variant.direction, null)
                            },
                        )
                        val dirPatterns = patterns.filter { it.direction == variant.direction }
                        if (dirPatterns.size >= 2) {
                            for (pat in dirPatterns) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "   \u2022 ${pat.headsign.prettyHeadsign()}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onSelectDirectionAndHeadsign(variant.direction, pat.headsign)
                                    },
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_clear_focus),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (isAlerted) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                tonalElevation = 4.dp,
            ) {
                Text(
                    text = stringResource(R.string.focus_detour_dashed_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteChooser(
    routeIds: List<String>,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    onChooseRoute: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.route_chooser_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(22.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                for (rId in routeIds) {
                    RouteBadge(
                        routeId = rId,
                        overlay = overlay,
                        palette = palette,
                        modifier = Modifier.clickable { onChooseRoute(rId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FailureBanner(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.feed_error_banner),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f, fill = false),
            )
            TextButton(onClick = onRetry) {
                Text(
                    text = stringResource(R.string.action_retry),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun LiveStatusPill(
    feedTimestamp: Instant?,
    fallbackAgeSeconds: Double?,
    busCount: Int,
    isOnline: Boolean,
    isFailing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tick by remember(feedTimestamp) { mutableLongStateOf(0L) }
    LaunchedEffect(feedTimestamp) {
        if (feedTimestamp != null) {
            while (isActive) {
                delay(1_000L)
                tick++
            }
        }
    }
    val ageSeconds = remember(feedTimestamp, fallbackAgeSeconds, tick) {
        feedTimestamp?.let { ts ->
            safeSecondsBetween(ts, Instant.now()).takeIf { it.isFinite() }?.coerceAtLeast(0.0)
        } ?: fallbackAgeSeconds
    }
    val isLate = (ageSeconds ?: 0.0) > 75.0
    val text = localizedStatusPillText(
        ageSeconds = ageSeconds,
        buses = busCount,
        offline = !isOnline,
        failing = isFailing,
        late = isLate,
    )
    StatusPill(
        text = text,
        isOnline = isOnline,
        isFailing = isFailing,
        isLate = isLate,
        hasFeed = feedTimestamp != null,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun LoadingChip(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.loading_routes_stops),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun TimetableChip(
    mismatch: TimetableMismatch,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (mismatch.betterRole != null) {
        stringResource(R.string.timetable_chip_switch)
    } else {
        stringResource(R.string.timetable_chip_outdated)
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
