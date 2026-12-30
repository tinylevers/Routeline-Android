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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.material.icons.filled.LocationOff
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import dev.kosuke.routeline.core.isDropOffOnly
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.FleetCounts
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.StopBoard
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.BusHighlight
import dev.kosuke.routeline.map.FocusReturn
import dev.kosuke.routeline.map.MapContainer
import dev.kosuke.routeline.map.MapDefaults
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapState
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.state.ActiveSheet
import dev.kosuke.routeline.state.AppModel
import dev.kosuke.routeline.state.AppUiState
import dev.kosuke.routeline.state.SettingsPage
import dev.kosuke.routeline.state.TimetableMismatch
import dev.kosuke.routeline.state.TimetableRole
import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.support.LiveStatusText
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import dev.kosuke.routeline.support.safeSecondsBetween
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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

    // The ones the service board lists: in force, and about a route that is shown.
    val activeAlertsCount = uiState.alerts.count { alert ->
        alert.isActive(uiState.now) &&
            (alert.routeIds.isEmpty() || alert.routeIds.any { it !in uiState.preferences.hiddenRoutes })
    }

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
            uiState.focus.isActive ||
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
            // The full timetable goes back to the live board it was opened from.
            (uiState.activeSheet as? ActiveSheet.Stop)?.showFullTimetable == true -> model.toggleFullTimetable(false)
            // A bus or a trip opened from a stop goes back to it, as its "back to stop" button does.
            (uiState.activeSheet as? ActiveSheet.Bus)?.returnToStopId != null ->
                model.selectStop((uiState.activeSheet as ActiveSheet.Bus).returnToStopId!!, fly = true)
            (uiState.activeSheet as? ActiveSheet.Trip)?.returnToStopId != null ->
                model.selectStop((uiState.activeSheet as ActiveSheet.Trip).returnToStopId!!, fly = true)
            uiState.activeSheet != null -> model.closeSheet()
            uiState.appMode == AppMode.MAP && uiState.focus.returnTo != null -> model.returnFromFocus()
            uiState.appMode == AppMode.MAP && uiState.focus.isActive -> model.clearFocus()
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

            // How far down the chips at the top reach, for a fit to stay clear of them.
            var topChipsBottomPx by remember { mutableFloatStateOf(0f) }
            val screenDensity = LocalDensity.current.density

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
                sheetCoverDp = if (!isWide && uiState.activeSheet != null) {
                    (if (isSheetExpanded) expandedSheetHeight else restingSheetHeight).value.toDouble()
                } else {
                    0.0
                },
                // The rail alone hides too little to count.
                panelCoverDp = if (showsWidePanel) leadingInsetDp else 0.0,
                topOverlayDp = {
                    if (uiState.focus.isActive) topChipsBottomPx / screenDensity.toDouble() else 0.0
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
                            model.minimizeSheet(isWide = true)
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
                                serviceStatus = uiState.serviceStatus,
                                alerts = uiState.alerts,
                                schedule = uiState.schedule,
                                overlay = uiState.overlay,
                                punctuality = uiState.punctuality,
                                predictions = uiState.predictions,
                                vehicles = uiState.vehicles,
                                preferences = uiState.preferences,
                                updatedAt = uiState.lastVehicleSuccessAt,
                                now = uiState.now,
                                timeText = timeText,
                                showCloseButton = false,
                                onRefreshNow = model::refreshNow,
                                onShowDelays = { routeId, late, early ->
                                    model.showDelays(routeId, late, early, returnTo = null)
                                },
                                onShowAlertOnMap = { alert -> model.focusAlert(alert, returnTo = null) },
                                onSelectStop = { sId -> model.selectStop(sId, fly = true) },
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

            // 3. Top-left MenuButton (phone); StatusPill, FocusChip, RouteChooser & FailureBanner centred between the buttons
            if (!isWide) {
                MenuButton(
                    onClick = { scope.launch { drawerState.open() } },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 12.dp, top = 12.dp),
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(start = if (isWide) leadingInsetDp.dp else 68.dp, top = 12.dp, end = if (isWide) 72.dp else 68.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { topChipsBottomPx = it.boundsInRoot().bottom },
            ) {
                // As tall as the menu button, so that the two sit level.
                Box(contentAlignment = Alignment.Center, modifier = Modifier.heightIn(min = 48.dp)) {
                    LiveStatusPill(
                        vehicles = uiState.vehicles,
                        isOnline = uiState.isOnline,
                        isFailing = uiState.isFeedFailing,
                        hasAnswered = uiState.lastVehicleSuccessAt != null,
                        onClick = { model.setShowLiveSummary(true) },
                    )
                }

                if (uiState.outsideMapNotice) {
                    OutsideMapChip()
                }

                if (uiState.isLoadingSchedule && uiState.overlay == null) {
                    LoadingChip()
                }

                if (uiState.timetableMismatch != null) {
                    TimetableChip(
                        isUpdating = uiState.isRefreshingTimetable || uiState.switchingTimetable != null,
                        onClick = { showTimetableMismatchDialog = true },
                    )
                }

                if (uiState.focus.isActive) {
                    FocusChip(
                        focus = uiState.focus,
                        overlay = uiState.overlay,
                        palette = uiState.preferences.routePalette,
                        schedule = uiState.schedule,
                        vehicles = uiState.vehicles,
                        vehicleDelays = uiState.vehicleDelays,
                        now = uiState.now,
                        timeText = timeText,
                        onSelect = { direction, headsign ->
                            val routeId = uiState.focus.routes.singleOrNull()
                            if (routeId != null) {
                                model.focusRoute(
                                    routeId = routeId,
                                    directionId = direction,
                                    headsign = headsign,
                                    returnTo = uiState.focus.returnTo,
                                )
                            }
                        },
                        onBack = model::returnFromFocus,
                        onClear = model::clearFocus,
                    )
                }

                if (uiState.routeChooserCandidates.size > 1) {
                    RouteChooser(
                        routeIds = uiState.routeChooserCandidates,
                        busCounts = uiState.routeChooserCandidates.associateWith { routeId ->
                            uiState.schedule?.let {
                                ServiceStatusBuilder.fleetCounts(it, uiState.vehicles, uiState.vehicleDelays, routeId)
                            } ?: FleetCounts()
                        },
                        overlay = uiState.overlay,
                        palette = uiState.preferences.routePalette,
                        isDark = isDark,
                        onChooseRoute = { rId -> model.focusRoute(rId, fit = false) },
                        onDismiss = model::dismissRouteChooser,
                    )
                }

                if (!uiState.isLoadingSchedule && uiState.schedule == null) {
                    FailureBanner(onRetry = model::refreshTimetableNow)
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
                    dockedVehicleDelaySeconds = uiState.dockedVehicleId?.let { uiState.vehicleDelays[it] },
                    overlay = uiState.overlay,
                    palette = uiState.preferences.routePalette,
                    timeText = timeText,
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
                        // Above the map's credit button.
                        .padding(end = 12.dp, bottom = 40.dp),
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
                                serviceStatus = uiState.serviceStatus,
                                alerts = uiState.alerts,
                                schedule = uiState.schedule,
                                overlay = uiState.overlay,
                                punctuality = uiState.punctuality,
                                predictions = uiState.predictions,
                                vehicles = uiState.vehicles,
                                preferences = uiState.preferences,
                                updatedAt = uiState.lastVehicleSuccessAt,
                                now = uiState.now,
                                timeText = timeText,
                                showCloseButton = true,
                                onRefreshNow = model::refreshNow,
                                onShowDelays = { routeId, late, early ->
                                    model.showDelays(routeId, late, early, returnTo = FocusReturn.SERVICE_INFO)
                                },
                                onShowAlertOnMap = { alert -> model.focusAlert(alert, returnTo = FocusReturn.SERVICE_INFO) },
                                onSelectStop = { sId ->
                                    model.setAppMode(AppMode.MAP)
                                    model.selectStop(sId, fly = true)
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
                        val handleName = stringResource(R.string.sheet_handle)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = handleName }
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
            // One under another, as the choices of the iOS menu are.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { model.startDirectionsTo(PlanPoint(name = pinLabel, coordinate = pinCoord)) }) {
                        Text(stringResource(R.string.dropped_pin_to_here))
                    }
                    TextButton(onClick = { model.startDirectionsFrom(PlanPoint(name = pinLabel, coordinate = pinCoord)) }) {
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
                focus = uiState.focus,
                now = uiState.now,
                timeText = timeText,
                onFocusRouteDirection = { routeId, dir ->
                    model.focusRoute(routeId, directionId = dir, fit = true, returnTo = FocusReturn.ROUTES)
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
                userLocation = uiState.userLocation,
                onSelectStop = { stopId ->
                    model.setShowSearchSheet(false)
                    model.selectStop(stopId, fly = true)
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
                        timeText = timeText,
                        isDark = isDark,
                        onUpdatePreferences = model.preferencesStore::update,
                        onEnsureNotificationPermission = ::ensureNotificationPermission,
                        isDropOffOnly = { stopId -> uiState.schedule?.isDropOffOnly(stopId) == true },
                        onSaveRule = model::saveWatchRule,
                        onDeleteRule = model::deleteWatchRule,
                        onToggleRule = model::toggleWatchRule,
                        onBack = { model.setShowMyBuses(false) },
                        onClose = { model.setShowSettings(false) },
                    )
                }
                uiState.showTimetables -> {
                    TimetablesScreen(
                        switching = uiState.switchingTimetable,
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
        TimetableMismatchDialog(
            mismatch = mismatch,
            onSwitch = { role ->
                // The buses say which one is right, so this is not a pin: the next change of season still moves on by itself.
                model.switchTimetable(role, byHand = false)
            },
            onUpdate = model::refreshTimetableNow,
            onKeep = model::dismissTimetableMismatch,
            onDismiss = { showTimetableMismatchDialog = false },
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
        LiveSummary(
            vehicles = uiState.vehicles,
            vehicleDelays = uiState.vehicleDelays,
            isOffline = !uiState.isOnline,
            isFailing = uiState.isFeedFailing,
            lastAnswerAt = uiState.lastVehicleSuccessAt,
            feedChangedAt = uiState.feedChangedAt,
            estimatesPositions = uiState.preferences.estimateBusPositions,
            onRefreshNow = model::refreshNow,
            onServiceInfo = {
                model.setShowLiveSummary(false)
                model.setAppMode(AppMode.INFO)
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
                // Only a trip that starts or ends where the rider is needs a position.
                if (trip.usesMyLocation) onRequestLocationPermission()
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
                    onSelectStop = { stopId -> model.selectStop(stopId, fly = true) },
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
                cancelled = model.isCancelled(activeSheet.tripId, activeSheet.serviceDate),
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
                    model.minimizeSheet(isWide)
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
internal fun ResponsiveModalDialog(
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
private fun RouteChooser(
    routeIds: List<String>,
    busCounts: Map<String, FleetCounts>,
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                            .clickable { onChooseRoute(rId) }
                            .heightIn(min = 40.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        RouteBadge(routeId = rId, overlay = overlay, palette = palette)
                        val counts = busCounts[rId] ?: FleetCounts()
                        if (counts.total > 0) {
                            FleetCountsView(counts)
                        } else {
                            val none = stringResource(R.string.route_chooser_no_buses)
                            Text(
                                "0",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clearAndSetSemantics { contentDescription = none },
                            )
                        }
                    }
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
                text = stringResource(R.string.timetable_load_failed),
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

/** One line that says how current the buses on the map are. Tapping it opens the details of the live feed. */
@Composable
private fun LiveStatusPill(
    vehicles: List<VehicleSample>,
    isOnline: Boolean,
    isFailing: Boolean,
    hasAnswered: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val age = LiveStatusText.positionAge(vehicles, rememberEverySecond())
    val line = LiveStatusText.line(age, vehicles.size, offline = !isOnline, failing = isFailing, answered = hasAnswered)
    val color = when {
        age == null && isOnline && !isFailing && !hasAnswered -> Color(0xFF94A3B8)
        line == LiveStatusText.Line.NoBuses -> Color(0xFF16A34A)
        !isOnline || isFailing || (age ?: 0.0) > LiveStatusText.LATE_SECONDS -> Color(0xFFF59E0B)
        else -> Color(0xFF16A34A)
    }
    val hint = stringResource(R.string.status_hint)
    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClickLabel = hint, onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
            Text(
                text = localizedStatusLine(line),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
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

/** Said when the rider's position is not on the map. */
@Composable
private fun OutsideMapChip(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        // Read out when it appears: nothing else happens to show that the button did anything.
        modifier = modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Icon(Icons.Default.LocationOff, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
                text = stringResource(R.string.outside_map),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun TimetableChip(
    isUpdating: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = !isUpdating, onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            if (isUpdating) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = StatusColors.late,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = stringResource(if (isUpdating) R.string.timetable_chip_updating else R.string.timetable_chip_mismatch),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What can be done when the buses on the map are not in the timetable in use. */
@Composable
private fun TimetableMismatchDialog(
    mismatch: TimetableMismatch,
    onSwitch: (TimetableRole) -> Unit,
    onUpdate: () -> Unit,
    onKeep: () -> Unit,
    onDismiss: () -> Unit,
) {
    val better = mismatch.betterRole
    val period = formatServiceDateRange(mismatch.betterStart, null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.timetable_mismatch_title)) },
        text = {
            Text(stringResource(R.string.timetable_mismatch_body, mismatch.active.matched, mismatch.active.total))
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (better != null && period != null) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onSwitch(better)
                        },
                    ) {
                        Text(
                            stringResource(
                                R.string.timetable_mismatch_switch,
                                period,
                                mismatch.betterRate?.matched ?: 0,
                                mismatch.betterRate?.total ?: 0,
                            ),
                            textAlign = TextAlign.End,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        onDismiss()
                        onUpdate()
                    },
                ) {
                    Text(stringResource(R.string.timetable_mismatch_update))
                }
                TextButton(
                    onClick = {
                        onDismiss()
                        onKeep()
                    },
                ) {
                    Text(stringResource(R.string.timetable_mismatch_keep))
                }
            }
        },
    )
}
