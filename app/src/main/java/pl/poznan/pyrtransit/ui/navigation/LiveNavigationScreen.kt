package pl.poznan.pyrtransit.ui.navigation

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import pl.poznan.pyrtransit.ui.designsystem.PyrBottomSheet
import pl.poznan.pyrtransit.ui.designsystem.PyrButtonVariant
import pl.poznan.pyrtransit.ui.designsystem.PyrDialog
import pl.poznan.pyrtransit.ui.map.BindMapViewLifecycle
import pl.poznan.pyrtransit.ui.map.PyrMapMarkerHelper
import pl.poznan.pyrtransit.ui.map.GeoJsonSourceTracker
import pl.poznan.pyrtransit.ui.map.MapGeoJsonDeduplicator
import pl.poznan.pyrtransit.ui.map.MapLibrePowerHelper
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.notifications.BatteryOptimizationHelper
import pl.poznan.pyrtransit.data.notifications.OffDojadeNotifications
import pl.poznan.pyrtransit.data.notifications.TripTrackingService
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.model.VehicleTelemetry
import pl.poznan.pyrtransit.domain.navigation.EarlyInterceptProposal
import pl.poznan.pyrtransit.domain.navigation.NavigationState
import pl.poznan.pyrtransit.domain.navigation.PositionSource
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import pl.poznan.pyrtransit.domain.navigation.RerouteOption
import pl.poznan.pyrtransit.domain.navigation.RerouteProposal
import pl.poznan.pyrtransit.domain.navigation.RerouteTriggerReason
import pl.poznan.pyrtransit.domain.navigation.SmartBanner
import pl.poznan.pyrtransit.domain.navigation.SmartBannerResolver
import pl.poznan.pyrtransit.domain.navigation.TripPhase
import pl.poznan.pyrtransit.domain.navigation.VehicleTelemetryEngine
import pl.poznan.pyrtransit.domain.navigation.VirtualRiderTracker
import pl.poznan.pyrtransit.domain.navigation.WalkPaceStatus
import pl.poznan.pyrtransit.domain.routing.RouteLineOffsetCalculator
import pl.poznan.pyrtransit.ui.components.LocalMapMaxFps
import pl.poznan.pyrtransit.ui.components.LocalShowMapLandmarks
import pl.poznan.pyrtransit.ui.components.DirectionArrowIcon
import pl.poznan.pyrtransit.ui.components.EarlyDepartureBadge
import pl.poznan.pyrtransit.ui.components.OfflineMapStyleHelper
import pl.poznan.pyrtransit.ui.components.TicketRecommendationCard
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.components.VehicleCompactEquipmentRow
import pl.poznan.pyrtransit.ui.components.drawTransitVectorIconOnCanvas
import pl.poznan.pyrtransit.ui.details.RouteLegColors
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.navArrivalAndTransfers
import pl.poznan.pyrtransit.ui.localization.navArrivalDeltaText
import pl.poznan.pyrtransit.ui.localization.navArrivedSubtitle
import pl.poznan.pyrtransit.ui.localization.navBatteryDialogBody
import pl.poznan.pyrtransit.ui.localization.navBatteryDialogTitle
import pl.poznan.pyrtransit.ui.localization.navCloseAction
import pl.poznan.pyrtransit.ui.localization.navConfigureAction
import pl.poznan.pyrtransit.ui.localization.navContinueTripAction
import pl.poznan.pyrtransit.ui.localization.navCorridorLinesToggle
import pl.poznan.pyrtransit.ui.localization.navCountdownText
import pl.poznan.pyrtransit.ui.localization.navCurrentStopBadge
import pl.poznan.pyrtransit.ui.localization.navDirectShortcutBadge
import pl.poznan.pyrtransit.ui.localization.navEarlyInterceptText
import pl.poznan.pyrtransit.ui.localization.navFollowPositionTooltip
import pl.poznan.pyrtransit.ui.localization.navFullRouteSheetTitle
import pl.poznan.pyrtransit.ui.localization.navHeadlineAlight
import pl.poznan.pyrtransit.ui.localization.navHeadlineArrived
import pl.poznan.pyrtransit.ui.localization.navHeadlineFinalWalk
import pl.poznan.pyrtransit.ui.localization.navHeadlineToStop
import pl.poznan.pyrtransit.ui.localization.navHeadlineTransfer
import pl.poznan.pyrtransit.ui.localization.navImOnBoardAction
import pl.poznan.pyrtransit.ui.localization.navLaterAction
import pl.poznan.pyrtransit.ui.localization.navMeterUnit
import pl.poznan.pyrtransit.ui.localization.navMinUnit
import pl.poznan.pyrtransit.ui.localization.navPhaseTitle
import pl.poznan.pyrtransit.ui.localization.navPlatformLabel
import pl.poznan.pyrtransit.ui.localization.navPositionSourceLabel
import pl.poznan.pyrtransit.ui.localization.navPowerModeShort
import pl.poznan.pyrtransit.ui.localization.navRerouteFromStop
import pl.poznan.pyrtransit.ui.localization.navRerouteNoAlternatives
import pl.poznan.pyrtransit.ui.localization.navRerouteOptionTitle
import pl.poznan.pyrtransit.ui.localization.navRerouteOptionsButton
import pl.poznan.pyrtransit.ui.localization.navRerouteQuestion
import pl.poznan.pyrtransit.ui.localization.navRerouteScheduleNotLoaded
import pl.poznan.pyrtransit.ui.localization.navRerouteSheetTitle
import pl.poznan.pyrtransit.ui.localization.navRerouteShortAction
import pl.poznan.pyrtransit.ui.localization.navRerouteSubtitle
import pl.poznan.pyrtransit.ui.localization.navScheduleFallbackBanner
import pl.poznan.pyrtransit.ui.localization.navStopDialogBody
import pl.poznan.pyrtransit.ui.localization.navStopDialogTitle
import pl.poznan.pyrtransit.ui.localization.navStopShort
import pl.poznan.pyrtransit.ui.localization.navStopsRemainingLabel
import pl.poznan.pyrtransit.ui.localization.navTapForFullRouteHint
import pl.poznan.pyrtransit.ui.localization.navVehicleAwayMeters
import pl.poznan.pyrtransit.ui.localization.navWalkPaceComfortable
import pl.poznan.pyrtransit.ui.localization.navWalkPaceHurry
import pl.poznan.pyrtransit.ui.localization.navWalkPaceLateTitle
import pl.poznan.pyrtransit.ui.localization.navWalkPaceSwitchAction
import pl.poznan.pyrtransit.ui.localization.navWalkSegmentLabel
import pl.poznan.pyrtransit.ui.localization.navYesShort
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LiveGreen

private const val SRC_NAV_CORRIDOR_LINES = "pyr-nav-corridor-lines-src"
private const val LYR_NAV_CORRIDOR_LINES = "pyr-nav-corridor-lines-lyr"
private const val SRC_NAV_TRANSIT = "pyr-nav-transit-src"
private const val LYR_NAV_TRANSIT = "pyr-nav-transit-lyr"
private const val SRC_NAV_WALK = "pyr-nav-walk-src"
private const val LYR_NAV_WALK = "pyr-nav-walk-lyr"
private const val SRC_NAV_HIGHLIGHT_WALK = "pyr-nav-highlight-walk-src"
private const val LYR_NAV_HIGHLIGHT_WALK = "pyr-nav-highlight-walk-lyr"
private const val SRC_NAV_SHORTCUT_RAY = "pyr-nav-shortcut-ray-src"
private const val LYR_NAV_SHORTCUT_RAY = "pyr-nav-shortcut-ray-lyr"
private const val SRC_NAV_TRANSFER_MARKERS = "pyr-nav-transfer-markers-src"
private const val LYR_NAV_TRANSFER_MARKERS = "pyr-nav-transfer-markers-lyr"
private const val SRC_NAV_RIDER = "pyr-nav-rider-src"
private const val LYR_NAV_RIDER_CONE = "pyr-nav-rider-cone-lyr"
private const val LYR_NAV_RIDER_HALO = "pyr-nav-rider-halo-lyr"
private const val LYR_NAV_RIDER_DOT = "pyr-nav-rider-dot-lyr"
private const val SRC_NAV_VEHICLE_ARCS = "pyr-nav-vehicle-arcs-src"
private const val LYR_NAV_VEHICLE_ARCS = "pyr-nav-vehicle-arcs-lyr"
private const val SRC_NAV_VEHICLES = "pyr-nav-vehicles-src"
private const val LYR_NAV_VEHICLES = "pyr-nav-vehicles-lyr"
private const val IMG_NAV_RIDER_CONE = "pyr-nav-rider-cone-img"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveNavigationScreen(
    onBack: () -> Unit,
    viewModel: LiveNavigationViewModel = koinViewModel()
) {
    val navState by viewModel.navigationState.collectAsStateWithLifecycle()
    val mapData by viewModel.mapData.collectAsStateWithLifecycle()
    val showCorridorLines by viewModel.showCorridorLines.collectAsStateWithLifecycle()
    val liveVehicles by viewModel.liveVehicles.collectAsStateWithLifecycle()
    val vehicleDictionaryVersion by viewModel.vehicleDictionaryVersion.collectAsStateWithLifecycle()
    val rerouteSheet by viewModel.rerouteSheet.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val isSettingsLoaded by viewModel.isSettingsLoaded.collectAsStateWithLifecycle()
    val s = LocalStrings.current

    val context = LocalContext.current
    val isDark = when (appSettings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    var followCamera by remember { mutableStateOf(true) }
    var showStopConfirmDialog by remember { mutableStateOf(false) }
    var showBatteryOptDialog by remember { mutableStateOf(false) }
    var showFullRouteSheet by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        TripTrackingService.start(context)
    }

    LaunchedEffect(Unit) {
        viewModel.ensureTripStarted()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !OffDojadeNotifications.canPostNotifications(context)
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TripTrackingService.start(context)
        }
    }

    // При первом запуске режима «Еду» мягко проверяем оптимизацию батареи прошивки (HyperOS/MIUI/OneUI)
    LaunchedEffect(isSettingsLoaded, appSettings.batteryOptimizationPromptShown) {
        if (isSettingsLoaded &&
            !appSettings.batteryOptimizationPromptShown &&
            !BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
        ) {
            showBatteryOptDialog = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Полноэкранная карта MapLibre (PMTiles)
        LiveNavigationMapView(
            navState = navState,
            mapData = mapData,
            showCorridorLines = showCorridorLines,
            liveVehicles = liveVehicles,
            isDark = isDark,
            followCamera = followCamera,
            onUserDragMap = { followCamera = false }
        )

        // 2. Верхний HUD: кнопка назад, статус фазы, переключатель энергорежима, баннеры
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 4.dp
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = s.back
                        )
                    }
                }

                // Статус этапа поездки
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 4.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val phaseIcon = when (navState.phase) {
                            TripPhase.WALKING_TO_STOP, TripPhase.TRANSFER_WALK, TripPhase.FINAL_WALK ->
                                Icons.AutoMirrored.Filled.DirectionsWalk
                            TripPhase.WAITING_AT_STOP -> Icons.Default.Schedule
                            TripPhase.ON_BOARD -> Icons.Default.DirectionsBus
                            TripPhase.COMPLETED -> Icons.Default.CheckCircle
                        }
                        Icon(
                            imageVector = phaseIcon,
                            contentDescription = null,
                            tint = if (navState.phase == TripPhase.COMPLETED) LiveGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = s.navPhaseTitle(navState.phase),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Кнопка центрирования камеры
                Surface(
                    shape = CircleShape,
                    color = if (followCamera) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                    },
                    shadowElevation = 4.dp
                ) {
                    IconButton(onClick = { followCamera = true }) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = s.navFollowPositionTooltip,
                            tint = if (followCamera) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Быстрый переключатель профиля энергопотребления
            PowerModeQuickBar(
                selectedMode = navState.powerMode,
                positionSource = navState.positionSource,
                gpsRequired = navState.gpsRequired,
                onSelectMode = viewModel::setPowerMode
            )

            // Единая контекстная плашка (Smart Banner): не более одного приоритетного события одновременно
            val activeBanner = remember(navState) { SmartBannerResolver.resolve(navState) }
            SmartNavigationBanner(
                banner = activeBanner,
                onAcceptEarlyIntercept = viewModel::acceptEarlyIntercept,
                onDismissEarlyIntercept = viewModel::dismissEarlyIntercept,
                onOpenReroute = viewModel::openRerouteSheet,
                onSwitchToNextDeparture = viewModel::openNextDepartureReroute
            )
        }

        // 3. Нижняя карточка сопровождения поездки
        val currentTransitLeg = navState.journey?.transitLegs?.getOrNull(navState.currentTransitLegIndex)
        val activeLegTelemetry = remember(
            navState.trackedVehicleNumber,
            navState.trackedVehicleEquipmentMask,
            currentTransitLeg?.tripId,
            liveVehicles,
            vehicleDictionaryVersion
        ) {
            val fromLeg = currentTransitLeg?.let { viewModel.resolveLegVehicleTelemetry(it) }
            when {
                fromLeg != null && fromLeg.hasKnownEquipment -> fromLeg
                VehicleEquipmentMask.isKnown(navState.trackedVehicleEquipmentMask) -> VehicleTelemetry(
                    vehicleNumber = navState.trackedVehicleNumber,
                    equipmentMask = navState.trackedVehicleEquipmentMask,
                    isTram = currentTransitLeg?.isTram ?: false
                )
                else -> fromLeg
            }
        }
        LiveNavigationBottomPanel(
            navState = navState,
            activeVehicleTelemetry = activeLegTelemetry,
            corridorLineNames = mapData.corridorLineNames,
            showCorridorLines = showCorridorLines,
            onToggleCorridorLines = viewModel::toggleCorridorLines,
            onOpenFullRoute = {
                if (navState.journey != null) showFullRouteSheet = true
            },
            onConfirmOnBoard = viewModel::confirmOnBoardManually,
            onRequestStopTrip = {
                if (navState.phase == TripPhase.COMPLETED) {
                    viewModel.stopTrip()
                    TripTrackingService.stop(context)
                    onBack()
                } else {
                    showStopConfirmDialog = true
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(12.dp)
        )
    }

    // Нижнее меню с полным маршрутом (по нажатию на конечный пункт)
    if (showFullRouteSheet && navState.journey != null) {
        PyrBottomSheet(
            onDismissRequest = { showFullRouteSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            FullRouteSheetContent(
                journey = navState.journey!!,
                navState = navState,
                resolveLegTelemetry = { leg ->
                    @Suppress("UNUSED_EXPRESSION")
                    liveVehicles
                    @Suppress("UNUSED_EXPRESSION")
                    vehicleDictionaryVersion
                    viewModel.resolveLegVehicleTelemetry(leg)
                },
                onClose = { showFullRouteSheet = false }
            )
        }
    }

    // Компактный BottomSheet перестроения маршрута поверх карты
    if (rerouteSheet.isVisible) {
        PyrBottomSheet(
            onDismissRequest = viewModel::closeRerouteSheet,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            RerouteOptionsSheetContent(
                sheetState = rerouteSheet,
                onSelectOption = viewModel::applyRerouteOption,
                onClose = viewModel::closeRerouteSheet
            )
        }
    }

    // Диалог подтверждения завершения поездки (трасса не сбрасывается случайно)
    if (showStopConfirmDialog) {
        PyrDialog(
            title = s.navStopDialogTitle,
            message = s.navStopDialogBody,
            confirmText = s.navStopShort,
            dismissText = s.navContinueTripAction,
            confirmVariant = PyrButtonVariant.Danger,
            onDismissRequest = { showStopConfirmDialog = false },
            onConfirm = {
                showStopConfirmDialog = false
                viewModel.stopTrip()
                TripTrackingService.stop(context)
                onBack()
            }
        )
    }

    // Мягкий диалог оптимизации батареи ОС (HyperOS / MIUI / OneUI) при первом запуске
    if (showBatteryOptDialog) {
        val firmware = remember { BatteryOptimizationHelper.firmwareHintName() }
        PyrDialog(
            title = s.navBatteryDialogTitle,
            message = s.navBatteryDialogBody(firmware),
            confirmText = s.navConfigureAction,
            dismissText = s.navLaterAction,
            onDismissRequest = {
                showBatteryOptDialog = false
                viewModel.markBatteryOptimizationPromptShown()
            },
            onConfirm = {
                showBatteryOptDialog = false
                viewModel.markBatteryOptimizationPromptShown()
                BatteryOptimizationHelper.openBatteryOptimizationSettings(context)
            }
        )
    }
}

@Composable
private fun PowerModeQuickBar(
    selectedMode: PowerTrackingMode,
    positionSource: PositionSource,
    gpsRequired: Boolean,
    onSelectMode: (PowerTrackingMode) -> Unit
) {
    val s = LocalStrings.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PowerTrackingMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { onSelectMode(mode) },
                        label = {
                            Text(
                                text = s.navPowerModeShort(mode),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Text(
                text = s.navPositionSourceLabel(positionSource, gpsRequired),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun SmartNavigationBanner(
    banner: SmartBanner?,
    onAcceptEarlyIntercept: () -> Unit,
    onDismissEarlyIntercept: () -> Unit,
    onOpenReroute: () -> Unit,
    onSwitchToNextDeparture: () -> Unit
) {
    val s = LocalStrings.current
    AnimatedVisibility(visible = banner != null, enter = fadeIn(), exit = fadeOut()) {
        when (banner) {
            is SmartBanner.RerouteAlert -> RerouteAlertBanner(
                proposal = banner.proposal,
                onOpenOptions = onOpenReroute
            )
            is SmartBanner.EarlyIntercept -> EarlyInterceptBanner(
                proposal = banner.proposal,
                onAccept = onAcceptEarlyIntercept,
                onDismiss = onDismissEarlyIntercept
            )
            is SmartBanner.WalkPace -> WalkPaceBanner(
                status = banner.status,
                marginSeconds = banner.marginSeconds,
                onSwitchToNext = onSwitchToNextDeparture
            )
            SmartBanner.ScheduleFallback -> Surface(
                shape = RoundedCornerShape(14.dp),
                color = DelayAmber.copy(alpha = 0.94f),
                shadowElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = s.navScheduleFallbackBanner,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.Black
                    )
                }
            }
            null -> Unit
        }
    }
}

@Composable
private fun WalkPaceBanner(
    status: WalkPaceStatus,
    marginSeconds: Int,
    onSwitchToNext: () -> Unit
) {
    val s = LocalStrings.current
    val marginMin = (kotlin.math.abs(marginSeconds) / 60).coerceAtLeast(if (marginSeconds >= 0) 0 else 1)
    val bgColor = when (status) {
        WalkPaceStatus.COMFORTABLE -> LiveGreen.copy(alpha = 0.94f)
        WalkPaceStatus.HURRY -> DelayAmber.copy(alpha = 0.95f)
        WalkPaceStatus.LATE -> DelayRed.copy(alpha = 0.96f)
    }
    val fgColor = if (status == WalkPaceStatus.HURRY) Color.Black else Color.White
    val text = when (status) {
        WalkPaceStatus.COMFORTABLE -> s.navWalkPaceComfortable(marginMin)
        WalkPaceStatus.HURRY -> s.navWalkPaceHurry(marginMin)
        WalkPaceStatus.LATE -> s.navWalkPaceLateTitle
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        shadowElevation = 4.dp,
        modifier = if (status == WalkPaceStatus.LATE) {
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onSwitchToNext)
        } else {
            Modifier.fillMaxWidth()
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (status == WalkPaceStatus.COMFORTABLE) {
                    Icons.AutoMirrored.Filled.DirectionsWalk
                } else {
                    Icons.Default.Warning
                },
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (status == WalkPaceStatus.LATE) {
                Text(
                    text = s.navWalkPaceSwitchAction,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun EarlyInterceptBanner(
    proposal: EarlyInterceptProposal,
    onAccept: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = LiveGreen.copy(alpha = 0.95f),
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = s.navEarlyInterceptText(proposal.routeShortName, proposal.departureInMinutes),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onAccept,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(s.navYesShort, color = Color.White, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = s.navCloseAction, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun RerouteAlertBanner(
    proposal: RerouteProposal,
    onOpenOptions: () -> Unit
) {
    val s = LocalStrings.current
    val bgColor = if (proposal.isCritical) DelayRed else DelayAmber
    val contentColor = if (proposal.isCritical) Color.White else Color.Black

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        shadowElevation = 5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenOptions)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.AltRoute, contentDescription = null, tint = contentColor)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.navRerouteQuestion,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                Text(
                    text = s.navRerouteSubtitle(proposal),
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.92f)
                )
            }
            Text(
                text = s.navRerouteOptionsButton,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
        }
    }
}

@Composable
private fun LiveNavigationBottomPanel(
    navState: NavigationState,
    activeVehicleTelemetry: VehicleTelemetry?,
    corridorLineNames: List<String>,
    showCorridorLines: Boolean,
    onToggleCorridorLines: () -> Unit,
    onOpenFullRoute: () -> Unit,
    onConfirmOnBoard: () -> Unit,
    onRequestStopTrip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val journey = navState.journey
    val currentLeg = journey?.transitLegs?.getOrNull(navState.currentTransitLegIndex)
    val countdownLabel = s.navCountdownText(navState.countdownMinutes)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Заголовок текущего участка / конечный пункт (кликабельно — открывает полный маршрут снизу)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = journey != null, onClick = onOpenFullRoute)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (currentLeg != null && navState.phase != TripPhase.FINAL_WALK && navState.phase != TripPhase.COMPLETED) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = currentLeg.routeShortName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        val headline = when (navState.phase) {
                            TripPhase.WALKING_TO_STOP -> s.navHeadlineToStop(currentLeg?.boardingStop?.stopName.orEmpty())
                            TripPhase.WAITING_AT_STOP -> currentLeg?.headsign ?: s.navPhaseTitle(TripPhase.WAITING_AT_STOP)
                            TripPhase.ON_BOARD -> s.navHeadlineAlight(currentLeg?.alightingStop?.stopName.orEmpty())
                            TripPhase.TRANSFER_WALK -> s.navHeadlineTransfer(currentLeg?.boardingStop?.stopName.orEmpty())
                            TripPhase.FINAL_WALK -> s.navHeadlineFinalWalk
                            TripPhase.COMPLETED -> s.navHeadlineArrived
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = headline,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (journey != null) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = s.navTapForFullRouteHint,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        if (activeVehicleTelemetry != null &&
                            activeVehicleTelemetry.hasKnownEquipment &&
                            currentLeg != null &&
                            navState.phase != TripPhase.FINAL_WALK &&
                            navState.phase != TripPhase.COMPLETED
                        ) {
                            VehicleCompactEquipmentRow(
                                equipmentMask = activeVehicleTelemetry.equipmentMask,
                                isTram = currentLeg.isTram
                            )
                        }
                        val detail = when (navState.phase) {
                            TripPhase.WALKING_TO_STOP, TripPhase.TRANSFER_WALK, TripPhase.FINAL_WALK -> {
                                val dist = navState.distanceToTargetMeters?.toInt() ?: 0
                                val shortcutTag = if (navState.offGraphWalk.isUsingDirectShortcutRay) {
                                    " • ${s.navDirectShortcutBadge}"
                                } else {
                                    ""
                                }
                                "$dist ${s.navMeterUnit}$shortcutTag"
                            }
                            TripPhase.WAITING_AT_STOP -> {
                                navState.waitingVehicleDistanceMeters?.let { s.navVehicleAwayMeters(it.toInt()) }
                                    ?: s.navPlatformLabel(currentLeg?.boardingStop?.stopName.orEmpty())
                            }
                            TripPhase.ON_BOARD -> {
                                s.navStopsRemainingLabel(
                                    remaining = navState.stopsRemaining,
                                    total = navState.totalStopsInCurrentLeg.coerceAtLeast(1)
                                )
                            }
                            TripPhase.COMPLETED -> s.navArrivedSubtitle
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Таймер в минутах (формула ближайшей минуты)
                if (navState.phase != TripPhase.COMPLETED) {
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                        Text(
                            text = countdownLabel,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val navDelayMins = TimeFormatUtils.roundDelayMinutes(navState.currentLegDelaySec)
                        if (navState.currentLegDelaySec >= 60) {
                            Text(
                                text = "+${navDelayMins.coerceAtLeast(1)} ${s.navMinUnit}",
                                style = MaterialTheme.typography.labelSmall,
                                color = DelayRed,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else if (navState.currentLegDelaySec <= -60) {
                            EarlyDepartureBadge(
                                earlyMinutes = (-navDelayMins).coerceAtLeast(1),
                                compact = true
                            )
                        }
                    }
                }
            }

            // Прогресс-бар оставшихся остановок / маршрута
            val stopProgress = if (navState.phase == TripPhase.ON_BOARD && navState.totalStopsInCurrentLeg > 0) {
                ((navState.totalStopsInCurrentLeg - navState.stopsRemaining).toFloat() /
                    navState.totalStopsInCurrentLeg.toFloat()).coerceIn(0f, 1f)
            } else {
                (navState.progressPct / 100f).coerceIn(0f, 1f)
            }
            LinearProgressIndicator(
                progress = { stopProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            // В режиме ожидания — компактный переключатель подсветки попутных линий
            if (navState.phase == TripPhase.WAITING_AT_STOP && corridorLineNames.isNotEmpty()) {
                FilterChip(
                    selected = showCorridorLines,
                    onClick = onToggleCorridorLines,
                    label = {
                        Text(
                            text = s.navCorridorLinesToggle(corridorLineNames),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.AltRoute,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Кнопка «Я в салоне» в WAITING_AT_STOP (и при подходе / пересадке)
            if (navState.phase == TripPhase.WAITING_AT_STOP ||
                navState.phase == TripPhase.WALKING_TO_STOP ||
                navState.phase == TripPhase.TRANSFER_WALK
            ) {
                Button(
                    onClick = onConfirmOnBoard,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.DirectionsBus, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s.navImOnBoardAction, fontWeight = FontWeight.Bold)
                }
            }

            // Кнопка прекращения поездки (с подтверждением в диалоге)
            OutlinedButton(
                onClick = onRequestStopTrip,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
            ) {
                Text(s.navStopShort, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun FullRouteSheetContent(
    journey: TransitJourney,
    navState: NavigationState,
    resolveLegTelemetry: (JourneyLeg.TransitLeg) -> VehicleTelemetry?,
    onClose: () -> Unit
) {
    val s = LocalStrings.current
    val depClock = TimeFormatUtils.formatClock(journey.departureTimeSec)
    val arrClock = TimeFormatUtils.formatClock(journey.arrivalTimeSec)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = s.navFullRouteSheetTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$depClock – $arrClock • ${journey.displayedTotalDurationMinutes} ${s.navMinUnit}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onClose) {
                Text(s.navCloseAction)
            }
        }

        val firstLegOnboardTicketMachine = journey.transitLegs.firstOrNull()
            ?.let(resolveLegTelemetry)
            ?.takeIf { it.hasTicketMachine }
            ?.vehicleNumber
        TicketRecommendationCard(
            ticket = journey.ticketRecommendation,
            onboardTicketMachineVehicleNumber = firstLegOnboardTicketMachine
        )

        HorizontalDivider()

        val activeTransitLeg = journey.transitLegs.getOrNull(navState.currentTransitLegIndex)

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            itemsIndexed(journey.legs) { _, leg ->
                when (leg) {
                    is JourneyLeg.WalkLeg -> {
                        val walkMins = ((leg.durationSec + 30) / 60).coerceAtLeast(1)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = s.navWalkSegmentLabel(leg.distanceMeters, walkMins),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${leg.fromName} → ${leg.toName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    is JourneyLeg.TransitLeg -> {
                        val isCurrentLeg = activeTransitLeg?.tripId == leg.tripId &&
                            activeTransitLeg.boardingStop.stopId == leg.boardingStop.stopId
                        val transitIdx = journey.transitLegs.indexOf(leg)
                        val isPassedLeg = transitIdx in 0 until navState.currentTransitLegIndex

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isCurrentLeg) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            border = if (isCurrentLeg) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (isPassedLeg) 0.55f else 1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = leg.routeShortName,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                    DirectionArrowIcon(
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        size = 16.dp
                                    )
                                    Text(
                                        text = leg.headsign,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val legDelayMins = TimeFormatUtils.displayedDelayMinutes(
                                        leg.boardingStop.scheduledTimeSec,
                                        leg.boardingStop.effectiveTimeSec
                                    )
                                    if (leg.delaySeconds >= 60) {
                                        Text(
                                            text = "+${legDelayMins.coerceAtLeast(1)} ${s.navMinUnit}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DelayRed,
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else if (leg.delaySeconds <= -60) {
                                        EarlyDepartureBadge(
                                            earlyMinutes = (-legDelayMins).coerceAtLeast(1),
                                            compact = true
                                        )
                                    }
                                }

                                val legTelemetry = resolveLegTelemetry(leg)
                                if (legTelemetry != null && legTelemetry.hasKnownEquipment) {
                                    VehicleCompactEquipmentRow(
                                        equipmentMask = legTelemetry.equipmentMask,
                                        isTram = leg.isTram
                                    )
                                }

                                leg.stops.forEachIndexed { stopIdx, stop ->
                                    val isCurrentStop = isCurrentLeg && stopIdx == navState.currentStopIndex
                                    val isPassedStop = isPassedLeg || (isCurrentLeg && stopIdx < navState.currentStopIndex)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .alpha(if (isPassedStop) 0.55f else 1f)
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(if (isCurrentStop) 9.dp else 6.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isCurrentStop) LiveGreen else MaterialTheme.colorScheme.primary
                                                    )
                                            )
                                            Text(
                                                text = stop.stopName,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (isCurrentStop || stopIdx == 0 || stopIdx == leg.stops.lastIndex) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isCurrentStop) {
                                                Text(
                                                    text = s.navCurrentStopBadge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = LiveGreen,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        Text(
                                            text = TimeFormatUtils.formatClock(stop.effectiveTimeSec),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RerouteOptionsSheetContent(
    sheetState: RerouteSheetState,
    onSelectOption: (RerouteOption) -> Unit,
    onClose: () -> Unit
) {
    val s = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = s.navRerouteSheetTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        sheetState.proposal?.let { prop ->
            Text(
                text = s.navRerouteFromStop(prop.anchorStopName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        when {
            sheetState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            sheetState.error != null -> {
                val msg = when (sheetState.error) {
                    RerouteSheetError.SCHEDULE_NOT_LOADED -> s.navRerouteScheduleNotLoaded
                    RerouteSheetError.NO_ALTERNATIVES -> s.navRerouteNoAlternatives
                }
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }

            else -> {
                val options = sheetState.proposal?.options.orEmpty()
                options.forEachIndexed { idx, opt ->
                    RerouteOptionCard(
                        index = idx + 1,
                        option = opt,
                        onClick = { onSelectOption(opt) }
                    )
                }
            }
        }

        TextButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text(s.navCloseAction)
        }
    }
}

@Composable
private fun RerouteOptionCard(
    index: Int,
    option: RerouteOption,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    val tagTitle = s.navRerouteOptionTitle(index, option.tag)
    val lines = option.journey.transitLegs.joinToString(" → ") { it.routeShortName }
    val deltaText = s.navArrivalDeltaText(option.arrivalDeltaMinutes)
    val arrClock = TimeFormatUtils.formatClock(option.journey.arrivalTimeSec)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tagTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = deltaText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (option.arrivalDeltaMinutes <= 0) LiveGreen else DelayAmber
                )
            }
            Text(
                text = lines.ifBlank { s.navHeadlineFinalWalk },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = s.navArrivalAndTransfers(arrClock, option.journey.transferCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (option.ticketPriceLabel.isNotBlank()) {
                    Text(
                        text = option.ticketPriceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveNavigationMapView(
    navState: NavigationState,
    mapData: LiveNavigationMapData,
    showCorridorLines: Boolean,
    liveVehicles: List<LiveVehicle>,
    isDark: Boolean,
    followCamera: Boolean,
    onUserDragMap: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val showLandmarks = LocalShowMapLandmarks.current
    val mapMaxFps = LocalMapMaxFps.current
    val density = LocalDensity.current

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(mapMaxFps)
            MapLibrePowerHelper.enableOnDemandRendering(this)
        }
    }

    LaunchedEffect(mapMaxFps) {
        mapView.setMaximumFps(mapMaxFps)
    }

    var mapInstance by remember(mapView) { mutableStateOf<MapLibreMap?>(null) }
    var activeStyle by remember(mapView) { mutableStateOf<Style?>(null) }
    val interpVehicleTracker = remember(mapView) { GeoJsonSourceTracker() }
    val cameraListenerRef = remember(mapView) { arrayOfNulls<MapLibreMap.OnCameraMoveStartedListener>(1) }

    val lifecycleState = BindMapViewLifecycle(
        mapView = mapView,
        lifecycleOwner = lifecycleOwner,
        onBeforeDestroy = {
            activeStyle = null
            cameraListenerRef[0]?.let { l ->
                mapInstance?.let { m -> runCatching { m.removeOnCameraMoveStartedListener(l) } }
            }
            cameraListenerRef[0] = null
            mapInstance = null
        }
    )

    val styleJson = remember(mapData.localMapFile?.absolutePath, isDark) {
        OfflineMapStyleHelper.buildOfflineMapStyleJson(
            localMapFile = mapData.localMapFile,
            isDarkTheme = isDark
        )
    }
    val styleKey = remember(styleJson, showLandmarks) { "$styleJson|$showLandmarks" }

    var appliedStyleKey by remember { mutableStateOf<String?>(null) }
    var initializedCamera by remember { mutableStateOf(false) }
    var listenerAttached by remember { mutableStateOf(false) }
    var lastAnimatedLatLng by remember { mutableStateOf<LatLng?>(null) }
    var lastAnimatedZoom by remember { mutableStateOf(15.5) }
    val telemetryEngine = remember { VehicleTelemetryEngine() }

    val latestNavState by rememberUpdatedState(navState)
    val latestMapData by rememberUpdatedState(mapData)
    val latestShowCorridorLines by rememberUpdatedState(showCorridorLines)
    val latestLiveVehicles by rememberUpdatedState(liveVehicles)
    val latestIsDark by rememberUpdatedState(isDark)
    val latestShowLandmarks by rememberUpdatedState(showLandmarks)
    val latestFollowCamera by rememberUpdatedState(followCamera)

    // Интерполяция иконок транспорта по shape_id строго в состоянии STARTED с дедупликацией GeoJSON
    LaunchedEffect(lifecycleOwner, activeStyle, mapMaxFps) {
        val style = activeStyle ?: return@LaunchedEffect
        val minFrameMs = (1_000L / mapMaxFps.coerceIn(15, 60)).coerceAtLeast(16L)
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastPushMs = 0L
            while (true) {
                withFrameMillis {
                    if (lifecycleState.isDestroyed) return@withFrameMillis
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastPushMs >= minFrameMs && latestNavState.isActive) {
                        lastPushMs = nowMs
                        val updated = pushInterpolatedVehicleFeatures(
                            style = style,
                            navState = latestNavState,
                            liveVehicles = latestLiveVehicles,
                            isDarkTheme = latestIsDark,
                            density = density.density,
                            telemetryEngine = telemetryEngine,
                            nowMillis = nowMs,
                            tracker = interpVehicleTracker
                        )
                        if (updated) {
                            MapLibrePowerHelper.requestDirtyRepaint(mapView, mapInstance)
                        }
                    }
                }
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = Modifier.fillMaxSize(),
        update = { mv ->
            // Читаем актуальные значения в теле update, чтобы Compose триггерил обновление карты при любых изменениях
            val targetStyleKey = styleKey
            val targetStyleJson = styleJson
            val curNav = navState
            val curMapData = mapData
            val curShowCorridorLines = showCorridorLines
            val curVehicles = liveVehicles
            val curIsDark = isDark
            val curFollow = followCamera

            mv.getMapAsync { map ->
                if (lifecycleState.isDestroyed) return@getMapAsync
                if (mapInstance !== map) {
                    mapInstance = map
                    val leftPx = (8 * context.resources.displayMetrics.density).toInt()
                    val topPx = (84 * context.resources.displayMetrics.density).toInt()
                    OfflineMapStyleHelper.configureMapAttribution(
                        map = map,
                        gravity = android.view.Gravity.TOP or android.view.Gravity.START,
                        leftPx = leftPx,
                        topPx = topPx
                    )
                }
                if (!listenerAttached) {
                    listenerAttached = true
                    val listener = MapLibreMap.OnCameraMoveStartedListener { reason ->
                        if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                            onUserDragMap()
                        }
                    }
                    cameraListenerRef[0] = listener
                    map.addOnCameraMoveStartedListener(listener)
                }

                if (!initializedCamera) {
                    initializedCamera = true
                    val initialPos = curNav.estimatedPosition
                        ?: curNav.journey?.transitLegs?.firstOrNull()?.boardingStop?.let {
                            pl.poznan.pyrtransit.domain.navigation.GeoPoint(it.latitude, it.longitude)
                        }
                    val lat = initialPos?.latitude ?: AppConfig.POZNAN_CENTER_LAT
                    val lon = initialPos?.longitude ?: AppConfig.POZNAN_CENTER_LON
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(lat, lon))
                        .zoom(14.8)
                        .build()
                }

                val currentStyle = map.style
                if (appliedStyleKey != targetStyleKey) {
                    appliedStyleKey = targetStyleKey
                    activeStyle = null
                    interpVehicleTracker.reset()
                    map.setStyle(Style.Builder().fromJson(targetStyleJson)) { loadedStyle ->
                        if (lifecycleState.isDestroyed) return@setStyle
                        if (latestShowLandmarks) {
                            OfflineMapStyleHelper.addPoznanLandmarksLayer(
                                style = loadedStyle,
                                isDarkTheme = latestIsDark,
                                density = density.density
                            )
                        }
                        addNavigationLayers(loadedStyle, density.density)
                        updateNavigationSources(
                            style = loadedStyle,
                            navState = latestNavState,
                            mapData = latestMapData,
                            showCorridorLines = latestShowCorridorLines,
                            liveVehicles = latestLiveVehicles,
                            isDarkTheme = latestIsDark,
                            density = density.density,
                            telemetryEngine = telemetryEngine,
                            interpVehicleTracker = interpVehicleTracker
                        )
                        activeStyle = loadedStyle
                        MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                    }
                } else if (currentStyle != null) {
                    updateNavigationSources(
                        style = currentStyle,
                        navState = curNav,
                        mapData = curMapData,
                        showCorridorLines = curShowCorridorLines,
                        liveVehicles = curVehicles,
                        isDarkTheme = curIsDark,
                        density = density.density,
                        telemetryEngine = telemetryEngine,
                        interpVehicleTracker = interpVehicleTracker
                    )
                    MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                }

                val pos = curNav.estimatedPosition
                if (curFollow && pos != null) {
                    val targetZoom = if (curNav.isPreExitReleaseActive) 16.6 else 15.5
                    val last = lastAnimatedLatLng
                    val moved = last == null ||
                        kotlin.math.abs(last.latitude - pos.latitude) > 1e-6 ||
                        kotlin.math.abs(last.longitude - pos.longitude) > 1e-6 ||
                        kotlin.math.abs(lastAnimatedZoom - targetZoom) > 0.1
                    if (moved) {
                        val targetLatLng = LatLng(pos.latitude, pos.longitude)
                        lastAnimatedLatLng = targetLatLng
                        lastAnimatedZoom = targetZoom
                        val animMs = if (curNav.isPreExitReleaseActive) {
                            650
                        } else if (curNav.positionSource == PositionSource.DEVICE_GPS) {
                            300
                        } else {
                            450
                        }
                        val cam = CameraPosition.Builder()
                            .target(targetLatLng)
                            .zoom(targetZoom)
                            .build()
                        map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), animMs)
                    }
                }
            }
        }
    )
}

private fun updateNavigationSources(
    style: Style,
    navState: NavigationState,
    mapData: LiveNavigationMapData,
    showCorridorLines: Boolean,
    liveVehicles: List<LiveVehicle>,
    isDarkTheme: Boolean,
    density: Float,
    telemetryEngine: VehicleTelemetryEngine,
    interpVehicleTracker: GeoJsonSourceTracker? = null
) {
    // 0. Подсветка попутных линий в режиме ожидания (WAITING_AT_STOP)
    val corridorFeatures = if (showCorridorLines &&
        navState.phase == TripPhase.WAITING_AT_STOP &&
        mapData.corridorPolylines.isNotEmpty()
    ) {
        val corridorOffsets = RouteLineOffsetCalculator.computeLineOffsetsDp(
            polylines = mapData.corridorPolylines.map { it.coordinates },
            offsetDp = 3.0f
        )
        mapData.corridorPolylines.mapIndexedNotNull { idx, poly ->
            if (poly.coordinates.size < 2) return@mapIndexedNotNull null
            val pts = poly.coordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                addStringProperty("color", poly.colorHex)
                addNumberProperty("lineOffset", corridorOffsets.getOrElse(idx) { 2.5f })
            }
        }
    } else {
        emptyList()
    }
    (style.getSource(SRC_NAV_CORRIDOR_LINES) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(corridorFeatures))

    // 1. Транзитные линии маршрута с боковым смещением накладывающихся плеч (2–3 dp)
    val lineOffsetsDp = RouteLineOffsetCalculator.computeLineOffsetsDp(
        polylines = mapData.transitPolylines.map { it.coordinates }
    )
    val transitFeatures = mapData.transitPolylines.mapIndexedNotNull { idx, poly ->
        if (poly.coordinates.size < 2) return@mapIndexedNotNull null
        val pts = poly.coordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
            addStringProperty("color", poly.colorHex)
            addNumberProperty("lineOffset", lineOffsetsDp.getOrElse(idx) { 0f })
        }
    }
    (style.getSource(SRC_NAV_TRANSIT) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(transitFeatures))

    // 1b. Контрастные маркеры-разделители в точках пересадок между плечами
    val journey = navState.journey
    val transferFeatures = ArrayList<Feature>()
    if (journey != null && journey.transitLegs.size > 1) {
        for (i in 0 until journey.transitLegs.lastIndex) {
            val prevLeg = journey.transitLegs[i]
            val nextLeg = journey.transitLegs[i + 1]
            transferFeatures.add(
                Feature.fromGeometry(
                    Point.fromLngLat(prevLeg.alightingStop.longitude, prevLeg.alightingStop.latitude)
                ).apply {
                    addStringProperty(
                        "color",
                        RouteLegColors.hexForLeg(i, prevLeg.routeShortName, prevLeg.isTram, prevLeg.isRail, isDarkTheme)
                    )
                }
            )
            val gapMeters = pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(
                prevLeg.alightingStop.latitude,
                prevLeg.alightingStop.longitude,
                nextLeg.boardingStop.latitude,
                nextLeg.boardingStop.longitude
            )
            if (gapMeters > 25.0) {
                transferFeatures.add(
                    Feature.fromGeometry(
                        Point.fromLngLat(nextLeg.boardingStop.longitude, nextLeg.boardingStop.latitude)
                    ).apply {
                        addStringProperty(
                            "color",
                            RouteLegColors.hexForLeg(i + 1, nextLeg.routeShortName, nextLeg.isTram, nextLeg.isRail, isDarkTheme)
                        )
                    }
                )
            }
        }
    }
    (style.getSource(SRC_NAV_TRANSFER_MARKERS) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(transferFeatures))

    // 2. Пешие линии маршрута (скрываем отклонившийся участок при переходе на «народную тропу»)
    val rayFrom = navState.offGraphWalk.rayFrom
    val rayTo = navState.offGraphWalk.rayTo
    val skipActiveWalkForRay = navState.offGraphWalk.isUsingDirectShortcutRay && rayTo != null
    val walkFeatures = mapData.walkPolylines.mapNotNull { pts ->
        if (pts.size < 2) return@mapNotNull null
        if (skipActiveWalkForRay) {
            val endPt = pts.last()
            val dEnd = pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(
                endPt.first, endPt.second, rayTo!!.latitude, rayTo.longitude
            )
            if (dEnd <= 80.0) return@mapNotNull null
        }
        Feature.fromGeometry(LineString.fromLngLats(pts.map { (lat, lon) -> Point.fromLngLat(lon, lat) }))
    }
    (style.getSource(SRC_NAV_WALK) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(walkFeatures))

    // 2b. Подсветка предстоящего пешего перехода перед выходом (pre-exit release <= 180 м / 1 ост.)
    val highlightWalkFeatures = ArrayList<Feature>()
    if (navState.isPreExitReleaseActive && journey != null) {
        val curLeg = journey.transitLegs.getOrNull(navState.currentTransitLegIndex)
        val nextLeg = journey.transitLegs.getOrNull(navState.currentTransitLegIndex + 1)
        if (curLeg != null) {
            val matchedWalk = mapData.walkPolylines.firstOrNull { pts ->
                pts.size >= 2 && pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(
                    pts.first().first,
                    pts.first().second,
                    curLeg.alightingStop.latitude,
                    curLeg.alightingStop.longitude
                ) <= 120.0
            }
            if (matchedWalk != null) {
                highlightWalkFeatures.add(
                    Feature.fromGeometry(
                        LineString.fromLngLats(matchedWalk.map { (lat, lon) -> Point.fromLngLat(lon, lat) })
                    )
                )
            } else if (nextLeg != null) {
                highlightWalkFeatures.add(
                    Feature.fromGeometry(
                        LineString.fromLngLats(
                            listOf(
                                Point.fromLngLat(curLeg.alightingStop.longitude, curLeg.alightingStop.latitude),
                                Point.fromLngLat(nextLeg.boardingStop.longitude, nextLeg.boardingStop.latitude)
                            )
                        )
                    )
                )
            }
        }
    }
    (style.getSource(SRC_NAV_HIGHLIGHT_WALK) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(highlightWalkFeatures))

    // 3. Прямой пунктирный луч «народной тропы» при отклонении от графа OSRM
    val rayFeatures = if (navState.offGraphWalk.isUsingDirectShortcutRay && rayFrom != null && rayTo != null) {
        listOf(
            Feature.fromGeometry(
                LineString.fromLngLats(
                    listOf(
                        Point.fromLngLat(rayFrom.longitude, rayFrom.latitude),
                        Point.fromLngLat(rayTo.longitude, rayTo.latitude)
                    )
                )
            )
        )
    } else {
        emptyList()
    }
    (style.getSource(SRC_NAV_SHORTCUT_RAY) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(rayFeatures))

    // 4. Позиция пользователя и конус направления:
    //    в ON_BOARD скрыта (слияние маркеров) до «отпускания» (<= 180 м / 1 ост.) или досрочного выхода
    val pos = navState.estimatedPosition
    val riderFeatures = if (pos != null && navState.showUserMarker) {
        listOf(
            Feature.fromGeometry(Point.fromLngLat(pos.longitude, pos.latitude)).apply {
                addNumberProperty("bearing", navState.bearingDeg ?: 0f)
                addNumberProperty("coneOpacity", if (navState.bearingDeg != null) 0.9f else 0f)
            }
        )
    } else {
        emptyList()
    }
    (style.getSource(SRC_NAV_RIDER) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(riderFeatures))

    // 5. Обновление пакетов телеметрии транспорта из активного потока vehicle_positions.pb
    //    (привязанного к полному shape_id). Без fallback на координаты остановки посадки:
    //    если свежего пакета для trip_id нет, маркер транспорта скрывается на карте.
    val nowMillis = System.currentTimeMillis()
    val activeKeys = HashSet<String>()
    if (journey != null && !journey.isFutureDay) {
        val usedVehicleIds = HashSet<String>()
        for (idx in navState.currentTransitLegIndex until journey.transitLegs.size) {
            val leg = journey.transitLegs[idx]
            val matched = findFreshLiveVehicleForLeg(
                leg = leg,
                liveVehicles = liveVehicles,
                excludeVehicleIds = usedVehicleIds,
                nowMillis = nowMillis
            ) ?: continue

            usedVehicleIds.add(matched.vehicleId)
            val key = "leg_${idx}_${matched.vehicleId}"
            activeKeys.add(key)

            val isCurrentOnBoardLeg = idx == navState.currentTransitLegIndex && navState.phase == TripPhase.ON_BOARD
            // Используем полную трассу shape_id (включая участок подхода ДО остановки посадки),
            // чтобы иконка автобуса двигалась по реальному маршруту, а не прилипала к остановке посадки.
            val shape = mapData.fullTransitShapes[idx]?.takeIf { it.size >= 2 }
                ?: mapData.transitPolylines.firstOrNull { it.legIndex == idx }?.coordinates
                    ?.takeIf { it.size >= 2 }
                ?: leg.stops.map { it.latitude to it.longitude }
            val cumDist = VirtualRiderTracker.buildCumulativeDistances(shape)

            val nextStopForDecel = when {
                isCurrentOnBoardLeg && leg.stops.size >= 2 ->
                    leg.stops.getOrNull((navState.currentStopIndex + 1).coerceAtMost(leg.stops.lastIndex))
                !isCurrentOnBoardLeg && leg.stops.isNotEmpty() ->
                    leg.boardingStop
                else -> null
            }
            val nextStopS = nextStopForDecel?.let {
                val proj = VehicleTelemetryEngine.projectOntoShapeConstrained(
                    polyline = shape,
                    cumDist = cumDist,
                    lat = it.latitude,
                    lon = it.longitude,
                    bearingDeg = null,
                    minSMeters = 0.0
                )
                proj.sMeters.takeIf { proj.distMeters <= VehicleTelemetryEngine.MAX_SNAP_DISTANCE_METERS }
            }

            val useSmoothedLocal = isCurrentOnBoardLeg && navState.vehiclePositionOnShape != null &&
                !navState.earlyExitDetected && navState.positionSource == PositionSource.DEVICE_GPS
            val srcLat = if (useSmoothedLocal) navState.vehiclePositionOnShape!!.latitude else matched.latitude
            val srcLon = if (useSmoothedLocal) navState.vehiclePositionOnShape!!.longitude else matched.longitude
            val srcBearing = if (useSmoothedLocal) navState.vehicleBearingDeg ?: matched.bearing else matched.bearing
            val srcSpeed = if (useSmoothedLocal) navState.vehicleSpeedMps ?: matched.speedMps else matched.speedMps
            val packetEpochMs = if (useSmoothedLocal) {
                nowMillis
            } else {
                matched.timestampEpochSec?.takeIf { it > 0L }?.let { it * 1_000L } ?: nowMillis
            }

            telemetryEngine.updatePacket(
                vehicleKey = key,
                polyline = shape,
                cumDist = cumDist,
                lat = srcLat,
                lon = srcLon,
                bearingDeg = srcBearing,
                speedMps = srcSpeed,
                packetEpochMs = packetEpochMs,
                nowMillis = nowMillis,
                nextStopSMeters = nextStopS
            )
        }
    }
    telemetryEngine.retainKeys(activeKeys)
    pushInterpolatedVehicleFeatures(
        style = style,
        navState = navState,
        liveVehicles = liveVehicles,
        isDarkTheme = isDarkTheme,
        density = density,
        telemetryEngine = telemetryEngine,
        nowMillis = nowMillis,
        tracker = interpVehicleTracker
    )
}

/**
 * Ищет свежий реальный пакет борта в `vehicle_positions.pb` строго по `trip_id`.
 * Если рейс ещё не вышел на линию или пакет устарел (> 5 мин) — возвращает `null`
 * (никакого fallback на координаты остановки посадки).
 */
private fun findFreshLiveVehicleForLeg(
    leg: JourneyLeg.TransitLeg,
    liveVehicles: List<LiveVehicle>,
    excludeVehicleIds: Set<String>,
    nowMillis: Long
): LiveVehicle? {
    if (liveVehicles.isEmpty()) return null
    val candidate = DepartureStatusResolver.findVehicleForRouteMap(
        leg = leg,
        vehicles = liveVehicles,
        excludeVehicleIds = excludeVehicleIds
    ) ?: DepartureStatusResolver.findVehicleForLeg(
        leg = leg,
        vehicles = liveVehicles,
        excludeVehicleIds = excludeVehicleIds
    ) ?: liveVehicles.firstOrNull { v ->
        v.vehicleId !in excludeVehicleIds &&
            leg.tripId.contains('_') &&
            v.tripId?.substringAfter('_', "") == leg.tripId.substringAfter('_', "")
    } ?: return null

    if (candidate.latitude == 0.0 && candidate.longitude == 0.0) return null
    val packetSec = candidate.timestampEpochSec
    if (packetSec != null && packetSec > 0L) {
        val ageMs = nowMillis - packetSec * 1_000L
        if (ageMs > VehicleTelemetryEngine.MAX_LIVE_VEHICLE_AGE_MS) return null
    }
    return candidate
}

private fun pushInterpolatedVehicleFeatures(
    style: Style,
    navState: NavigationState,
    liveVehicles: List<LiveVehicle>,
    isDarkTheme: Boolean,
    density: Float,
    telemetryEngine: VehicleTelemetryEngine,
    nowMillis: Long,
    tracker: GeoJsonSourceTracker? = null
): Boolean {
    if (!style.isFullyLoaded) return false
    val journey = navState.journey
    val vehicleFeatures = ArrayList<Feature>()
    val arcFeatures = ArrayList<Feature>()
    val signaturePoints = ArrayList<Triple<String, Double, Double>>()

    if (journey != null && !journey.isFutureDay) {
        val usedVehicleIds = HashSet<String>()
        for (idx in navState.currentTransitLegIndex until journey.transitLegs.size) {
            val leg = journey.transitLegs[idx]
            val matched = findFreshLiveVehicleForLeg(
                leg = leg,
                liveVehicles = liveVehicles,
                excludeVehicleIds = usedVehicleIds,
                nowMillis = nowMillis
            ) ?: continue
            usedVehicleIds.add(matched.vehicleId)

            val isCurrentOnBoardLeg = idx == navState.currentTransitLegIndex && navState.phase == TripPhase.ON_BOARD
            val key = "leg_${idx}_${matched.vehicleId}"
            val sample = telemetryEngine.interpolateAt(key, nowMillis) ?: continue

            val colorHex = RouteLegColors.hexForLeg(
                transitLegIndex = idx,
                shortName = leg.routeShortName,
                isTram = leg.isTram,
                isRail = leg.isRail,
                isDarkTheme = isDarkTheme
            )
            val iconId = "nav_veh_${if (leg.isRail) "r" else if (leg.isTram) "t" else "b"}_${colorHex.removePrefix("#")}_${leg.routeShortName}"
            if (style.getImage(iconId) == null) {
                style.addImage(
                    iconId,
                    createNavVehicleBadgeBitmap(
                        label = leg.routeShortName,
                        isTram = leg.isTram,
                        isRail = leg.isRail,
                        colorHex = colorHex,
                        density = density
                    )
                )
            }

            val speedBucket = when {
                sample.speedMps < 1.2f -> 0
                sample.speedMps < 5.5f -> 1
                sample.speedMps < 11.5f -> 2
                else -> 3
            }
            val arcIconId = "nav_arc_${colorHex.removePrefix("#")}_$speedBucket"
            if (style.getImage(arcIconId) == null) {
                style.addImage(
                    arcIconId,
                    createNavVehicleSpeedArcBitmap(
                        colorHex = colorHex,
                        speedBucket = speedBucket,
                        density = density
                    )
                )
            }

            val alpha = if (isCurrentOnBoardLeg && navState.isVehicleTelemetryStale) {
                VehicleTelemetryEngine.STALE_VEHICLE_ALPHA
            } else {
                sample.alpha
            }
            val point = Point.fromLngLat(sample.lon, sample.lat)
            signaturePoints.add(Triple("$iconId|$speedBucket|${sample.bearingDeg?.toInt() ?: -1}", sample.lat, sample.lon))
            vehicleFeatures.add(
                Feature.fromGeometry(point).apply {
                    addStringProperty("icon", iconId)
                    addNumberProperty("alpha", alpha)
                }
            )
            if (sample.bearingDeg != null) {
                arcFeatures.add(
                    Feature.fromGeometry(point).apply {
                        addStringProperty("icon", arcIconId)
                        addNumberProperty("bearing", sample.bearingDeg)
                        addNumberProperty("alpha", alpha)
                    }
                )
            }
        }
    }

    val sig = MapGeoJsonDeduplicator.interpolatedPointsSignature(signaturePoints, isDarkTheme)
    val vehiclesSource = style.getSource(SRC_NAV_VEHICLES) as? GeoJsonSource
    if (tracker != null && !tracker.needsUpdate(sig, vehiclesSource != null)) {
        return false
    }

    (style.getSource(SRC_NAV_VEHICLE_ARCS) as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(arcFeatures))
    vehiclesSource?.setGeoJson(FeatureCollection.fromFeatures(vehicleFeatures))
    style.getLayer(LYR_NAV_VEHICLE_ARCS)?.setProperties(
        PropertyFactory.visibility(if (arcFeatures.isEmpty()) Property.NONE else Property.VISIBLE)
    )
    style.getLayer(LYR_NAV_VEHICLES)?.setProperties(
        PropertyFactory.visibility(if (vehicleFeatures.isEmpty()) Property.NONE else Property.VISIBLE)
    )
    tracker?.markApplied(sig)
    return true
}

private fun addNavigationLayers(style: Style, density: Float) {
    if (style.getImage(IMG_NAV_RIDER_CONE) == null) {
        style.addImage(IMG_NAV_RIDER_CONE, createRiderBearingConeBitmap(density))
    }
    if (style.getSource(SRC_NAV_CORRIDOR_LINES) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_CORRIDOR_LINES))
        style.addLayer(
            LineLayer(LYR_NAV_CORRIDOR_LINES, SRC_NAV_CORRIDOR_LINES).withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineOpacity(0.75f),
                PropertyFactory.lineOffset(Expression.get("lineOffset")),
                PropertyFactory.lineDasharray(arrayOf(2.4f, 1.4f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SRC_NAV_TRANSIT) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_TRANSIT))
        style.addLayer(
            LineLayer(LYR_NAV_TRANSIT, SRC_NAV_TRANSIT).withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineOffset(Expression.get("lineOffset")),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SRC_NAV_WALK) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_WALK))
        style.addLayer(
            LineLayer(LYR_NAV_WALK, SRC_NAV_WALK).withProperties(
                PropertyFactory.lineColor("#64748B"),
                PropertyFactory.lineWidth(3.5f),
                PropertyFactory.lineDasharray(arrayOf(2.0f, 2.0f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }
    if (style.getSource(SRC_NAV_HIGHLIGHT_WALK) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_HIGHLIGHT_WALK))
        style.addLayer(
            LineLayer(LYR_NAV_HIGHLIGHT_WALK, SRC_NAV_HIGHLIGHT_WALK).withProperties(
                PropertyFactory.lineColor("#F59E0B"),
                PropertyFactory.lineWidth(5.0f),
                PropertyFactory.lineDasharray(arrayOf(1.6f, 1.4f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }
    if (style.getSource(SRC_NAV_SHORTCUT_RAY) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_SHORTCUT_RAY))
        style.addLayer(
            LineLayer(LYR_NAV_SHORTCUT_RAY, SRC_NAV_SHORTCUT_RAY).withProperties(
                PropertyFactory.lineColor("#10B981"),
                PropertyFactory.lineWidth(4.0f),
                PropertyFactory.lineDasharray(arrayOf(1.5f, 1.5f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }
    if (style.getSource(SRC_NAV_TRANSFER_MARKERS) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_TRANSFER_MARKERS))
        style.addLayer(
            PyrMapMarkerHelper.createUnifiedStopCircleLayer(
                layerId = LYR_NAV_TRANSFER_MARKERS,
                sourceId = SRC_NAV_TRANSFER_MARKERS,
                emphasized = true
            )
        )
    }
    if (style.getSource(SRC_NAV_RIDER) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_RIDER))
        style.addLayer(
            SymbolLayer(LYR_NAV_RIDER_CONE, SRC_NAV_RIDER).withProperties(
                PropertyFactory.iconImage(IMG_NAV_RIDER_CONE),
                PropertyFactory.iconRotate(Expression.get("bearing")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconOpacity(Expression.get("coneOpacity")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
        style.addLayer(
            CircleLayer(LYR_NAV_RIDER_HALO, SRC_NAV_RIDER).withProperties(
                PropertyFactory.circleRadius(14f),
                PropertyFactory.circleColor("#2563EB"),
                PropertyFactory.circleOpacity(0.25f)
            )
        )
        style.addLayer(
            CircleLayer(LYR_NAV_RIDER_DOT, SRC_NAV_RIDER).withProperties(
                PropertyFactory.circleRadius(7.5f),
                PropertyFactory.circleColor("#2563EB"),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }
    if (style.getSource(SRC_NAV_VEHICLE_ARCS) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_VEHICLE_ARCS))
        style.addLayer(
            SymbolLayer(LYR_NAV_VEHICLE_ARCS, SRC_NAV_VEHICLE_ARCS).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconRotate(Expression.get("bearing")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconOpacity(Expression.get("alpha")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }
    if (style.getSource(SRC_NAV_VEHICLES) == null) {
        style.addSource(GeoJsonSource(SRC_NAV_VEHICLES))
        style.addLayer(
            SymbolLayer(LYR_NAV_VEHICLES, SRC_NAV_VEHICLES).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconOpacity(Expression.get("alpha")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }
}

private fun createRiderBearingConeBitmap(density: Float = 2.5f): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
    val size = (112f * scale).toInt().coerceAtLeast(80)
    val cx = size / 2f
    val cy = size / 2f
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val conePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(95, 37, 99, 235)
        style = Paint.Style.FILL
    }
    val coneRadius = size * 0.45f
    val rect = RectF(cx - coneRadius, cy - coneRadius, cx + coneRadius, cy + coneRadius)
    canvas.drawArc(rect, -118f, 56f, true, conePaint)
    return bitmap
}

private fun createNavVehicleSpeedArcBitmap(
    colorHex: String,
    speedBucket: Int,
    density: Float = 2.5f
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
    val size = (116f * scale).toInt().coerceAtLeast(84)
    val cx = size / 2f
    val cy = size / 2f
    val arcRadius = size / 2f - 7f * scale

    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val parsed = android.graphics.Color.parseColor(colorHex)

    val sweep = when (speedBucket) {
        0 -> 26f
        1 -> 58f
        2 -> 92f
        else -> 124f
    }
    val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = parsed
        style = Paint.Style.STROKE
        strokeWidth = 5.5f * scale
        strokeCap = Paint.Cap.ROUND
    }
    val rect = RectF(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)
    canvas.drawArc(rect, -90f - sweep / 2f, sweep, false, arcPaint)

    // Указатель направления (стрелочка вверху дуги — bearing 0°)
    val tipY = cy - arcRadius - 6.5f * scale
    val baseY = cy - arcRadius + 1.5f * scale
    val halfW = 5.2f * scale
    val tipPath = Path().apply {
        moveTo(cx, tipY)
        lineTo(cx - halfW, baseY)
        lineTo(cx + halfW, baseY)
        close()
    }
    val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = parsed
        style = Paint.Style.FILL
    }
    canvas.drawPath(tipPath, tipPaint)
    return bitmap
}

private fun createNavVehicleBadgeBitmap(
    label: String,
    isTram: Boolean,
    isRail: Boolean = false,
    colorHex: String,
    density: Float = 2.5f
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
    val size = (88f * scale).toInt().coerceAtLeast(66)
    val cx = size / 2f
    val cy = size / 2f
    val radius = size / 2f - 5f * scale

    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val parsedBg = android.graphics.Color.parseColor(colorHex)
    val r = android.graphics.Color.red(parsedBg) / 255f
    val g = android.graphics.Color.green(parsedBg) / 255f
    val b = android.graphics.Color.blue(parsedBg) / 255f
    val isLightBg = (0.299f * r + 0.587f * g + 0.114f * b) > 0.52f
    val fgInt = if (isLightBg) android.graphics.Color.parseColor("#0B1215") else android.graphics.Color.WHITE

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = parsedBg
        style = Paint.Style.FILL
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        style = Paint.Style.STROKE
        strokeWidth = 5f * scale
    }
    canvas.drawCircle(cx, cy, radius, bgPaint)
    canvas.drawCircle(cx, cy, radius, borderPaint)

    val iconSize = 31f * scale
    val iconLeft = cx - iconSize / 2f
    val iconTop = 13f * scale
    drawTransitVectorIconOnCanvas(
        canvas = canvas,
        isTram = isTram,
        isRail = isRail,
        left = iconLeft,
        top = iconTop,
        sizePx = iconSize,
        tintColor = fgInt
    )

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        textSize = (if (label.length >= 3) 22f else 25f) * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(label, cx, size - 14.5f * scale, textPaint)

    return bitmap
}
