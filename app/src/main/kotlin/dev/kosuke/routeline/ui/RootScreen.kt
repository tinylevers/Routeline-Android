package dev.kosuke.routeline.ui

import android.Manifest
import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.FleetCounts
import dev.kosuke.routeline.map.MapContainer
import dev.kosuke.routeline.map.MapDefaults
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapState
import dev.kosuke.routeline.state.ActiveSheet
import dev.kosuke.routeline.state.AppModel
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.ZoneId

/**
 * Root map screen keeping [MapContainer] permanently mounted in a single full-screen [Box]
 * while overlaying status pills, route focus controls, dock chips, and the non-blocking
 * draggable bottom detail sheet.
 */
@Composable
fun RootScreen(
    model: AppModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by model.uiState.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val isDark = when (uiState.preferences.appearanceMode) {
        AppearanceMode.DARK -> true
        AppearanceMode.LIGHT -> false
        AppearanceMode.SYSTEM -> systemDark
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
            model.locateMe(context)
        }
    }

    val selectedStopId = (uiState.activeSheet as? ActiveSheet.Stop)?.stopId ?: uiState.dockedStopId
    val selectedVehicleId = (uiState.activeSheet as? ActiveSheet.Bus)?.vehicleId ?: uiState.dockedVehicleId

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
        )
    }

    val initialLat = uiState.preferences.lastLatitude ?: MapDefaults.MADISON_LATITUDE
    val initialLon = uiState.preferences.lastLongitude ?: MapDefaults.MADISON_LONGITUDE
    val initialZoom = uiState.preferences.lastZoom ?: MapDefaults.MADISON_ZOOM

    val sheetIdentity = when (val sheet = uiState.activeSheet) {
        is ActiveSheet.Stop -> "stop:${sheet.stopId}"
        is ActiveSheet.Bus -> "bus:${sheet.vehicleId}"
        is ActiveSheet.Trip -> "trip:${sheet.tripId}:${sheet.serviceDate.value}"
        null -> null
    }
    var isSheetExpanded by remember(sheetIdentity) { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxHeight = this.maxHeight
        val restingSheetHeight = 340.dp
        val expandedSheetHeight = (maxHeight * 0.84f).coerceAtLeast(restingSheetHeight)
        val sheetHeight by animateDpAsState(
            targetValue = if (isSheetExpanded) expandedSheetHeight else restingSheetHeight,
            label = "detailSheetHeight",
        )

        // 1. Always-mounted full-screen MapContainer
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
            modifier = Modifier.fillMaxSize(),
        )

        // 2. Top-left StatusPill, FocusChip, RouteChooser & FailureBanner
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 12.dp, end = 72.dp),
        ) {
            StatusPill(
                text = uiState.statusPillText,
                isOnline = uiState.isOnline,
                isFailing = uiState.isFeedFailing,
                isLate = (uiState.feedAgeSeconds ?: 0.0) > 75.0,
                hasFeed = uiState.feedTimestamp != null,
                onClick = { model.setShowLiveSummary(true) },
            )

            if (uiState.focus.isActive && uiState.focus.routes.isNotEmpty()) {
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

        // 3. Top-right floating action buttons (Refresh, Data/Settings, My Location)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 12.dp),
        ) {
            SmallFloatingActionButton(
                onClick = model::refreshNow,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.action_refresh),
                )
            }

            SmallFloatingActionButton(
                onClick = { model.setShowDataSettings(true) },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Icon(
                    imageVector = Icons.Default.DataSaverOn,
                    contentDescription = stringResource(R.string.action_data_settings),
                )
            }

            SmallFloatingActionButton(
                onClick = {
                    if (!model.locateMe(context)) {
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

        // 4. Bottom-right Dock chips (only rendered when no detail sheet is open)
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
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 16.dp),
            )
        }

        // 5. Non-blocking bottom detail sheet overlay (keeps map above interactive!)
        val activeSheet = uiState.activeSheet
        if (activeSheet != null) {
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
                    // Drag handle bar (drag up to expand, drag down to collapse or minimize, tap to toggle)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isSheetExpanded = !isSheetExpanded }
                            .pointerInput(isSheetExpanded) {
                                var dragTotal = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { dragTotal = 0f },
                                    onVerticalDrag = { _, dragAmount ->
                                        dragTotal += dragAmount
                                    },
                                    onDragEnd = {
                                        if (dragTotal < -48f) {
                                            isSheetExpanded = true
                                        } else if (dragTotal > 48f) {
                                            if (isSheetExpanded) {
                                                isSheetExpanded = false
                                            } else {
                                                model.minimizeSheet()
                                            }
                                        }
                                    },
                                )
                            }
                            .padding(vertical = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }

                    when (activeSheet) {
                        is ActiveSheet.Stop -> {
                            val stop = uiState.overlay?.stops?.get(activeSheet.stopId)
                            if (stop != null) {
                                val routesAtStop = uiState.overlay?.network?.routesByStop?.get(stop.id).orEmpty()
                                val arrivals = remember(
                                    stop.id,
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
                                    model.upcomingArrivals(stop.id, activeSheet.showHiddenRoutes)
                                }
                                val alerts = remember(stop.id, routesAtStop, uiState.alerts, uiState.now) {
                                    model.alertsForStop(stop.id, routesAtStop)
                                }
                                StopSheet(
                                    stop = stop,
                                    showFullTimetable = activeSheet.showFullTimetable,
                                    showHiddenRoutes = activeSheet.showHiddenRoutes,
                                    arrivals = arrivals,
                                    alerts = alerts,
                                    schedule = uiState.schedule,
                                    overlay = uiState.overlay,
                                    punctuality = uiState.punctuality,
                                    predictions = uiState.predictions,
                                    vehicles = uiState.vehicles,
                                    preferences = uiState.preferences,
                                    isFavorite = stop.id in uiState.preferences.favoriteStops,
                                    hasEarlierWindow = uiState.stopBoardEarlierSeconds > 0L,
                                    now = uiState.now,
                                    timeText = timeText,
                                    isDark = isDark,
                                    onToggleFavorite = { model.preferencesStore.toggleFavorite(stop.id) },
                                    onToggleFullTimetable = model::toggleFullTimetable,
                                    onToggleShowHiddenRoutes = model::toggleShowHiddenRoutesInStopSheet,
                                    onShowEarlier = model::showEarlierDepartures,
                                    onShowLater = model::showLaterDepartures,
                                    onResetBoard = model::resetBoard,
                                    onFocusRoute = { rId -> model.focusRoute(rId, fit = true) },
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
                                    onMinimize = model::minimizeSheet,
                                    onClose = model::closeSheet,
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
                                vehicleId = activeSheet.vehicleId,
                                vehicle = vehicle,
                                schedule = uiState.schedule,
                                overlay = uiState.overlay,
                                delaySeconds = uiState.vehicleDelays[activeSheet.vehicleId],
                                nextTrip = uiState.nextTripsByVehicle[activeSheet.vehicleId],
                                isOffRoute = activeSheet.vehicleId in uiState.offRouteVehicleIds,
                                alerts = alerts,
                                tripStops = stops,
                                returnToStopId = activeSheet.returnToStopId,
                                now = uiState.now,
                                timeText = timeText,
                                palette = uiState.preferences.routePalette,
                                isDark = isDark,
                                onBackToStop = { stopId -> model.selectStop(stopId, fly = true) },
                                onSelectStop = { stopId -> model.selectStop(stopId, fly = true) },
                                onMinimize = model::minimizeSheet,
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
                                palette = uiState.preferences.routePalette,
                                isDark = isDark,
                                onBackToStop = { stopId -> model.selectStop(stopId, fly = true) },
                                onSelectStop = { stopId -> model.selectStop(stopId, fly = true) },
                                onClose = model::closeSheet,
                            )
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (uiState.showLiveSummary) {
        LiveSummaryCard(
            statusText = uiState.statusPillText,
            fleetCounts = uiState.fleetCounts,
            isOnline = uiState.isOnline,
            onRefreshNow = {
                model.refreshNow()
                model.setShowLiveSummary(false)
            },
            onDismiss = { model.setShowLiveSummary(false) },
        )
    }

    if (uiState.showDataSettings) {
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
            ?.ifBlank { routeInfo?.longName.orEmpty() }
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
                    isDark = isDark,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { menuExpanded = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = currentDirectionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                        val dirTitle = variant.directionName.ifBlank {
                            variant.headsigns.firstOrNull()?.prettyHeadsign() ?: "Direction ${variant.direction}"
                        }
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
                        isDark = isDark,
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
