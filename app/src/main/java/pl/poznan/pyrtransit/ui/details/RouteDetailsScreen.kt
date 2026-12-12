package pl.poznan.pyrtransit.ui.details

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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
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
import pl.poznan.pyrtransit.data.notifications.OffDojadeNotifications
import pl.poznan.pyrtransit.data.notifications.TripTrackingService
import pl.poznan.pyrtransit.data.realtime.DepartureStatus
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.model.VehicleTelemetry
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.navigation.VehicleTelemetryEngine
import pl.poznan.pyrtransit.domain.navigation.VirtualRiderTracker
import pl.poznan.pyrtransit.domain.routing.RaptorData
import pl.poznan.pyrtransit.domain.routing.RouteLineOffsetCalculator
import pl.poznan.pyrtransit.domain.routing.TransitLegInsight
import pl.poznan.pyrtransit.domain.sales.JourneySalesPointHint
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot
import pl.poznan.pyrtransit.domain.traffic.JourneyTrafficEvaluator
import pl.poznan.pyrtransit.domain.traffic.TrafficDelayWarning
import pl.poznan.pyrtransit.domain.traffic.TrafficWarningSource
import pl.poznan.pyrtransit.ui.components.AnimatedLiveSignal
import pl.poznan.pyrtransit.ui.components.DirectionArrowIcon
import pl.poznan.pyrtransit.ui.components.EarlyDepartureBadge
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.LocalMapMaxFps
import pl.poznan.pyrtransit.ui.components.LocalShowMapLandmarks
import pl.poznan.pyrtransit.ui.components.OfflineMapStyleHelper
import pl.poznan.pyrtransit.ui.components.SalesPointBottomCard
import pl.poznan.pyrtransit.ui.components.SalesPointsMapLayerHelper
import pl.poznan.pyrtransit.ui.components.TicketRecommendationCard
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.components.VehicleCompactEquipmentRow
import pl.poznan.pyrtransit.ui.components.VehicleEquipmentChipsRow
import pl.poznan.pyrtransit.ui.components.VehicleFleetNumberPill
import pl.poznan.pyrtransit.ui.components.drawTransitVectorIconOnCanvas
import pl.poznan.pyrtransit.ui.components.earlyWarningAccentColor
import pl.poznan.pyrtransit.ui.components.transitVehicleVectorIcon
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.domain.routing.VehicleBearingResolver
import pl.poznan.pyrtransit.ui.localization.earlyDepartureBadge
import pl.poznan.pyrtransit.ui.localization.routePinMetaLabel
import pl.poznan.pyrtransit.ui.localization.routePinStartLabel
import pl.poznan.pyrtransit.ui.map.BindMapViewLifecycle
import pl.poznan.pyrtransit.ui.map.GeoJsonSourceTracker
import pl.poznan.pyrtransit.ui.map.MapGeoJsonDeduplicator
import pl.poznan.pyrtransit.ui.map.MapLibrePowerHelper
import pl.poznan.pyrtransit.ui.localization.navGoButton
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.NightBusOnWhite
import pl.poznan.pyrtransit.ui.theme.NightBusWhite
import pl.poznan.pyrtransit.ui.theme.OfflineGray
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private data class SelectedVehiclePopup(
    val label: String,
    val isTram: Boolean,
    val delaySeconds: Int,
    val lastUpdatedEpochMs: Long,
    val colorHex: String,
    val vehicleNumber: Int? = null,
    val equipmentMask: Short = VehicleEquipmentMask.UNKNOWN
)

private data class SelectedStopPopup(
    val stopName: String,
    val timeText: String,
    val routeName: String,
    val zoneId: String,
    val isOnDemand: Boolean,
    val colorHex: String
)

private sealed interface MapCameraCommand {
    val nonce: Long

    data class FitAll(override val nonce: Long) : MapCameraCommand

    data class FocusTransfer(
        val lat: Double,
        val lon: Double,
        val zoom: Double = 17.5,
        override val nonce: Long
    ) : MapCameraCommand

    data class FocusTransitLeg(
        val legIndex: Int,
        val points: List<Pair<Double, Double>>,
        override val nonce: Long
    ) : MapCameraCommand
}

private sealed interface TimelineDisplayItem {
    data class WalkOrWait(
        val walkLeg: JourneyLeg.WalkLeg?,
        val walkSeconds: Int,
        val waitSeconds: Int,
        val isPlatformChange: Boolean = false,
        val nextPlatformCode: String = "",
        val focusLat: Double? = null,
        val focusLon: Double? = null,
        val isHighTrafficTransferRisk: Boolean = false,
        val isShortCrossPlatformTransfer: Boolean = false
    ) : TimelineDisplayItem

    data class Transit(
        val leg: JourneyLeg.TransitLeg,
        val legIndex: Int,
        val accentColor: Color,
        val trafficWarning: TrafficDelayWarning? = null
    ) : TimelineDisplayItem
}

private fun parseHexColor(hex: String): Color =
    Color(android.graphics.Color.parseColor(hex))

private fun buildTimelineItems(
    journey: TransitJourney,
    isDarkTheme: Boolean,
    todayDate: LocalDate,
    corridorSnapshot: CorridorTrafficSnapshot,
    considerRushHourTraffic: Boolean,
    liveDelayLookup: ((JourneyLeg.TransitLeg) -> Int?)? = null
): List<TimelineDisplayItem> {
    val result = ArrayList<TimelineDisplayItem>(journey.legs.size + 2)
    val travelDate = journey.resolveDepartureDate(todayDate)
    val isFutureDay = journey.isFutureDay || travelDate.isAfter(todayDate)

    // Предварительно оцениваем предупреждения о пробках по всем транзитным сегментам
    val warningByLegIndex = HashMap<Int, TrafficDelayWarning?>()
    for (i in journey.legs.indices) {
        val leg = journey.legs[i] as? JourneyLeg.TransitLeg ?: continue
        warningByLegIndex[i] = JourneyTrafficEvaluator.evaluateLeg(
            leg = leg,
            travelDate = travelDate,
            isFutureDay = isFutureDay,
            corridorSnapshot = corridorSnapshot,
            rushHourEnabled = considerRushHourTraffic,
            liveDelaySecOverride = liveDelayLookup?.invoke(leg)
        )
    }

    var transitIdx = 0
    for (i in journey.legs.indices) {
        when (val leg = journey.legs[i]) {
            is JourneyLeg.WalkLeg -> {
                val prevTransit = journey.legs.getOrNull(i - 1) as? JourneyLeg.TransitLeg
                val nextTransit = journey.legs.getOrNull(i + 1) as? JourneyLeg.TransitLeg
                val realWalkSec = leg.durationSec.coerceAtLeast(
                    if (leg.distanceMeters > 0) GeoUtils.walkingTimeSeconds(leg.distanceMeters.toDouble()) else 0
                )
                val isPlatformChange = prevTransit != null && nextTransit != null &&
                    (RaptorData.normalizeStopName(leg.fromName) == RaptorData.normalizeStopName(leg.toName) ||
                        leg.distanceMeters < 30)
                // Считаем пересадку в точных отображаемых минутах (как на капсулах 16:34 -> 16:38 = 4 мин),
                // используя единую длительность ходьбы из PedestrianRouter (без расхождений со списком маршрутов).
                val waitSec = if (prevTransit != null && nextTransit != null) {
                    val totalDisplayedMins =
                        ((nextTransit.startTimeSec / 60) - (prevTransit.endTimeSec / 60)).coerceAtLeast(0)
                    if (leg.distanceMeters < 15) {
                        totalDisplayedMins * 60
                    } else {
                        val walkMins = ((realWalkSec + 30) / 60).coerceAtLeast(1)
                        (totalDisplayedMins - walkMins).coerceAtLeast(0) * 60
                    }
                } else if (nextTransit != null) {
                    (nextTransit.startTimeSec - (leg.startTimeSec + realWalkSec)).coerceAtLeast(0)
                } else {
                    0
                }
                val midPoint = leg.polyline.takeIf { it.size >= 3 }?.let { it[it.size / 2] }
                val focusLat = midPoint?.first ?: ((leg.fromLat + leg.toLat) / 2.0)
                val focusLon = midPoint?.second ?: ((leg.fromLon + leg.toLon) / 2.0)
                val prevWarning = if (prevTransit != null && nextTransit != null) warningByLegIndex[i - 1] else null
                val waitMins = (waitSec + 30) / 60
                val isShortCrossPlatform = prevTransit != null && nextTransit != null &&
                    prevTransit.alightingStop.stopId != nextTransit.boardingStop.stopId &&
                    (nextTransit.startTimeSec - prevTransit.endTimeSec) in 0 until pl.poznan.pyrtransit.config.RoutingConfig.SHORT_TRANSFER_WARNING_MAX_SEC
                result.add(
                    TimelineDisplayItem.WalkOrWait(
                        walkLeg = leg,
                        walkSeconds = realWalkSec,
                        waitSeconds = waitSec,
                        isPlatformChange = isPlatformChange,
                        nextPlatformCode = nextTransit?.boardingStop?.platformCode.orEmpty(),
                        focusLat = focusLat,
                        focusLon = focusLon,
                        isHighTrafficTransferRisk = JourneyTrafficEvaluator.isHighRiskTrafficTransfer(
                            prevLegWarning = prevWarning,
                            transferWaitMinutes = waitMins
                        ),
                        isShortCrossPlatformTransfer = isShortCrossPlatform
                    )
                )
            }

            is JourneyLeg.TransitLeg -> {
                val prevTransit = journey.legs.getOrNull(i - 1) as? JourneyLeg.TransitLeg
                if (prevTransit != null) {
                    // Пересадка на той же остановке — точная разница отображаемых минут
                    val totalDisplayedMins =
                        ((leg.startTimeSec / 60) - (prevTransit.endTimeSec / 60)).coerceAtLeast(0)
                    val prevWarning = warningByLegIndex[i - 1]
                    val isShortCrossPlatform = prevTransit.alightingStop.stopId != leg.boardingStop.stopId &&
                        (leg.startTimeSec - prevTransit.endTimeSec) in 0 until pl.poznan.pyrtransit.config.RoutingConfig.SHORT_TRANSFER_WARNING_MAX_SEC
                    result.add(
                        TimelineDisplayItem.WalkOrWait(
                            walkLeg = null,
                            walkSeconds = 0,
                            waitSeconds = totalDisplayedMins * 60,
                            focusLat = (prevTransit.alightingStop.latitude + leg.boardingStop.latitude) / 2.0,
                            focusLon = (prevTransit.alightingStop.longitude + leg.boardingStop.longitude) / 2.0,
                            isHighTrafficTransferRisk = JourneyTrafficEvaluator.isHighRiskTrafficTransfer(
                                prevLegWarning = prevWarning,
                                transferWaitMinutes = totalDisplayedMins
                            ),
                            isShortCrossPlatformTransfer = isShortCrossPlatform
                        )
                    )
                }
                val color = parseHexColor(
                    RouteLegColors.hexForLeg(
                        transitLegIndex = transitIdx,
                        shortName = leg.routeShortName,
                        isTram = leg.isTram,
                        isRail = leg.isRail,
                        isDarkTheme = isDarkTheme
                    )
                )
                result.add(
                    TimelineDisplayItem.Transit(
                        leg = leg,
                        legIndex = transitIdx,
                        accentColor = color,
                        trafficWarning = warningByLegIndex[i]
                    )
                )
                transitIdx++
            }
        }
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RouteDetailsScreen(
    onBack: () -> Unit,
    onStartLiveNavigation: () -> Unit = {},
    viewModel: RouteDetailsViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveVehicles by viewModel.liveVehicles.collectAsStateWithLifecycle()
    val realtimeStatus by viewModel.realtimeStatus.collectAsStateWithLifecycle()
    val lastUpdatedTimestamp by viewModel.lastUpdatedTimestamp.collectAsStateWithLifecycle()
    val vehicleDictionaryVersion by viewModel.vehicleDictionaryVersion.collectAsStateWithLifecycle()
    val corridorTrafficSnapshot by viewModel.corridorTrafficSnapshot.collectAsStateWithLifecycle()
    val considerRushHourTraffic by viewModel.considerRushHourTraffic.collectAsStateWithLifecycle()
    val trackedJourneyId by TripTrackingService.trackedJourneyId.collectAsStateWithLifecycle()
    val journey = state.journey
    val context = LocalContext.current
    val s = LocalStrings.current

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && journey != null) {
            TripTrackingService.start(context)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowSec by remember {
        mutableIntStateOf(LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay())
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val warsaw = ZoneId.of("Europe/Warsaw")
            while (true) {
                nowSec = LocalTime.now(warsaw).toSecondOfDay()
                val nowMs = System.currentTimeMillis()
                val msToNextBoundary = 5_000L - (nowMs % 5_000L)
                delay(msToNextBoundary.coerceAtLeast(250L))
            }
        }
    }

    // Панель таймлайна справа: true = раскрыта (~90%), false = свёрнута (~88dp, открыта карта)
    var isPanelExpanded by remember { mutableStateOf(true) }
    var selectedVehicle by remember { mutableStateOf<SelectedVehiclePopup?>(null) }
    var selectedStop by remember { mutableStateOf<SelectedStopPopup?>(null) }
    var cameraCommand by remember { mutableStateOf<MapCameraCommand?>(null) }
    var cameraCommandNonce by remember { mutableLongStateOf(0L) }
    var isMapFocusedOnPart by remember { mutableStateOf(false) }

    val fallbackFeedUpdatedMs = lastUpdatedTimestamp.takeIf { it > 0L }
        ?: (realtimeStatus as? RealtimeStatus.Live)?.lastUpdatedEpochMs
        ?: System.currentTimeMillis()
    val isGlass = isLiquidGlassTheme
    val isZtm = isZtmPoznanTheme
    val glassPalette = LocalLiquidGlassPalette.current
    var glassTopHeaderHeightPx by remember { mutableIntStateOf(0) }

    val topHeaderContent: @Composable () -> Unit = {
        GlassTopBarSurface(
            originalColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isGlass) {
                        Modifier.onSizeChanged { glassTopHeaderHeightPx = it.height }
                    } else {
                        Modifier
                    }
                )
        ) {
            Column {
                TopAppBar(
                    colors = if (isGlass) {
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                            actionIconContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                        }
                    },
                    title = {
                        Text(
                            text = s.mapAndDetailsTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (journey != null) {
                            val isTrackingThis = trackedJourneyId == journey.id
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isTrackingThis) LiveGreen else MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .clickable {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            !OffDojadeNotifications.canPostNotifications(context)
                                        ) {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            TripTrackingService.start(context)
                                        }
                                        onStartLiveNavigation()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isTrackingThis) {
                                            Icons.Default.NotificationsActive
                                        } else {
                                            Icons.Default.NotificationsNone
                                        },
                                        contentDescription = s.navGoButton,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = s.navGoButton,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                            IconButton(onClick = { isPanelExpanded = !isPanelExpanded }) {
                                Icon(
                                    imageVector = if (isPanelExpanded) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                                    contentDescription = if (isPanelExpanded) s.close else s.mapAndDetailsTitle
                                )
                            }
                        }
                    }
                )

                if (journey != null) {
                    val headerTodayDate = remember { LocalDate.now(ZoneId.of("Europe/Warsaw")) }
                    val headerTrafficWarning = remember(
                        journey.id,
                        headerTodayDate,
                        corridorTrafficSnapshot,
                        considerRushHourTraffic,
                        lastUpdatedTimestamp
                    ) {
                        JourneyTrafficEvaluator.evaluateJourney(
                            journey = journey,
                            todayDate = headerTodayDate,
                            corridorSnapshot = corridorTrafficSnapshot,
                            rushHourEnabled = considerRushHourTraffic,
                            liveDelayLookup = { leg ->
                                viewModel.getTripDelaySeconds(leg.tripId, leg.boardingStop.stopId)
                            }
                        )
                    }
                    JourneyHeaderSummary(
                        journey = journey,
                        referenceNowSec = nowSec,
                        liveVehicles = liveVehicles,
                        trafficWarning = headerTrafficWarning,
                        getTripDelaySec = { tripId, stopId ->
                            @Suppress("UNUSED_EXPRESSION")
                            lastUpdatedTimestamp
                            viewModel.getTripDelaySeconds(tripId, stopId)
                        }
                    )
                    if (!isGlass && !isZtm) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            if (!isGlass) {
                topHeaderContent()
            }
        }
    ) { padding ->
        if (journey == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.selectRouteFromList,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            return@Scaffold
        }

        val isDarkMap = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val todayDate = remember { LocalDate.now(ZoneId.of("Europe/Warsaw")) }
        val timelineItems = remember(journey, isDarkMap, todayDate, corridorTrafficSnapshot, considerRushHourTraffic, lastUpdatedTimestamp) {
            buildTimelineItems(
                journey = journey,
                isDarkTheme = isDarkMap,
                todayDate = todayDate,
                corridorSnapshot = corridorTrafficSnapshot,
                considerRushHourTraffic = considerRushHourTraffic,
                liveDelayLookup = { leg ->
                    viewModel.getTripDelaySeconds(leg.tripId, leg.boardingStop.stopId)
                }
            )
        }

        val density = LocalDensity.current
        val glassTopClearance = if (isGlass) {
            with(density) { glassTopHeaderHeightPx.toDp() }
        } else {
            0.dp
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isGlass) Modifier else Modifier.padding(padding))
        ) {
            val totalWidth = maxWidth
            val expandedWidth = totalWidth * 0.90f
            val collapsedWidth = 88.dp
            val expandFraction by animateFloatAsState(
                targetValue = if (isPanelExpanded) 1f else 0f,
                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                label = "detailsPanelFraction"
            )
            val panelWidth = lerp(collapsedWidth, expandedWidth, expandFraction)

            fun focusTransferOnMap(lat: Double, lon: Double) {
                isPanelExpanded = false
                isMapFocusedOnPart = true
                cameraCommandNonce += 1L
                cameraCommand = MapCameraCommand.FocusTransfer(
                    lat = lat,
                    lon = lon,
                    zoom = 17.5,
                    nonce = cameraCommandNonce
                )
            }

            fun focusTransitLegOnMap(legIndex: Int) {
                val activeCoords = state.polylines
                    .firstOrNull { it.legIndex == legIndex }
                    ?.coordinates
                    ?.takeIf { it.size >= 2 }
                    ?: journey.transitLegs
                        .getOrNull(legIndex)
                        ?.stops
                        ?.map { it.latitude to it.longitude }
                        .orEmpty()
                if (activeCoords.isEmpty()) return
                isPanelExpanded = false
                isMapFocusedOnPart = true
                cameraCommandNonce += 1L
                cameraCommand = MapCameraCommand.FocusTransitLeg(
                    legIndex = legIndex,
                    points = activeCoords,
                    nonce = cameraCommandNonce
                )
            }

            fun focusSalesPointOnMap(hint: JourneySalesPointHint) {
                selectedVehicle = null
                selectedStop = null
                viewModel.focusSalesPointFromHint(hint)
                isPanelExpanded = false
                isMapFocusedOnPart = true
                cameraCommandNonce += 1L
                cameraCommand = MapCameraCommand.FocusTransfer(
                    lat = hint.point.lat,
                    lon = hint.point.lon,
                    zoom = 17.2,
                    nonce = cameraCommandNonce
                )
            }

            fun fitEntireRouteOnMap() {
                isMapFocusedOnPart = false
                viewModel.clearSelectedSalesPoint()
                cameraCommandNonce += 1L
                cameraCommand = MapCameraCommand.FitAll(nonce = cameraCommandNonce)
            }

            // 1. Полноэкранная карта MapLibre на заднем плане (адаптируется под светлую/тёмную тему)
            OfflineRouteMapView(
                localMapFile = state.localMapFile,
                isDarkTheme = isDarkMap,
                isCoveredByPanel = isPanelExpanded,
                journey = journey,
                polylines = state.polylines,
                outsidePolylines = state.outsidePolylines,
                walkPolylines = state.walkPolylines,
                salesPoints = state.salesPoints,
                selectedSalesPointId = state.selectedSalesPoint?.id,
                salesPointWalkPolyline = state.salesPointWalkPolyline,
                liveVehicles = liveVehicles,
                fallbackFeedUpdatedMs = fallbackFeedUpdatedMs,
                getTripDelaySec = { tripId, stopId -> viewModel.getTripDelaySeconds(tripId, stopId) },
                resolveVehicleTelemetry = { v, isTram ->
                    @Suppress("UNUSED_EXPRESSION")
                    vehicleDictionaryVersion
                    viewModel.resolveTelemetryForVehicle(v, isTram)
                },
                cameraCommand = cameraCommand,
                onUserCameraGesture = { isMapFocusedOnPart = true },
                onVehicleClicked = { popup ->
                    selectedVehicle = popup
                    if (popup != null) {
                        selectedStop = null
                        viewModel.clearSelectedSalesPoint()
                    }
                },
                onStopClicked = { stopPopup ->
                    selectedStop = stopPopup
                    if (stopPopup != null) {
                        selectedVehicle = null
                        viewModel.clearSelectedSalesPoint()
                    }
                },
                onSalesPointClicked = { pointId ->
                    if (pointId != null) {
                        selectedVehicle = null
                        selectedStop = null
                        viewModel.selectSalesPointById(pointId)
                    } else {
                        viewModel.clearSelectedSalesPoint()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Если панель раскрыта — клик по видимой полоске карты слева сворачивает панель
            if (isPanelExpanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(totalWidth - panelWidth)
                        .fillMaxHeight()
                        .clickable { isPanelExpanded = false }
                )
            } else {
                // Левый верхний угол карты: бейдж офлайн-карты + кнопка сброса масштаба ко всему маршруту
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = glassTopClearance + 10.dp, start = 10.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassSurface(
                        originalShape = RoundedCornerShape(8.dp),
                        glassShape = RoundedCornerShape(50),
                        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        variant = GlassSurfaceVariant.ELEVATED
                    ) {
                        Text(
                            text = if (state.localMapFile != null) s.pmTilesOffline else s.baseMap,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    AnimatedVisibility(
                        visible = isMapFocusedOnPart,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(150))
                    ) {
                        GlassSurface(
                            onClick = ::fitEntireRouteOnMap,
                            originalShape = RoundedCornerShape(12.dp),
                            glassShape = RoundedCornerShape(50),
                            originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            originalShadowElevation = 6.dp,
                            originalBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            variant = GlassSurfaceVariant.ELEVATED
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ZoomOutMap,
                                    contentDescription = s.fitEntireRouteTooltip,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = s.fitEntireRouteTooltip,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Всплывающая карточка при нажатии на кружок автобуса/трамвая на карте
                AnimatedVisibility(
                    visible = selectedVehicle != null,
                    enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                        .padding(start = 12.dp, bottom = 14.dp, end = 100.dp)
                ) {
                    val popup = selectedVehicle
                    if (popup != null) {
                        VehicleInfoPopupCard(
                            popup = popup.copy(
                                lastUpdatedEpochMs = lastUpdatedTimestamp.takeIf { it > 0L } ?: popup.lastUpdatedEpochMs
                            ),
                            onDismiss = { selectedVehicle = null }
                        )
                    }
                }

                // Всплывающая карточка при нажатии на кружок остановки на карте
                AnimatedVisibility(
                    visible = selectedStop != null && selectedVehicle == null,
                    enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                        .padding(start = 12.dp, bottom = 14.dp, end = 100.dp)
                ) {
                    val stopPopup = selectedStop
                    if (stopPopup != null) {
                        StopInfoPopupCard(
                            popup = stopPopup,
                            onDismiss = { selectedStop = null }
                        )
                    }
                }

                // Компактная карточка билетомата / пункта продаж при нажатии на маркер или строку в тарифе
                AnimatedVisibility(
                    visible = state.selectedSalesPoint != null && selectedVehicle == null && selectedStop == null,
                    enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                        .padding(start = 12.dp, bottom = 14.dp, end = 100.dp)
                ) {
                    val salesPoint = state.selectedSalesPoint
                    if (salesPoint != null) {
                        SalesPointBottomCard(
                            point = salesPoint,
                            onDismiss = { viewModel.clearSelectedSalesPoint() }
                        )
                    }
                }
            }

            // 2. Выдвижная правая панель таймлайна (без перелома текста при открытии/закрытии)
            val panelSwipeThresholdPx = remember(density) { with(density) { 28.dp.toPx() } }
            GlassSurface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(top = if (isGlass) glassTopClearance + 8.dp else 0.dp)
                    .width(panelWidth)
                    .fillMaxHeight()
                    .clipToBounds()
                    .pointerInput(isPanelExpanded, panelSwipeThresholdPx) {
                        var dragAccum = 0f
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (dragAccum > panelSwipeThresholdPx && isPanelExpanded) {
                                    isPanelExpanded = false
                                } else if (dragAccum < -panelSwipeThresholdPx && !isPanelExpanded) {
                                    isPanelExpanded = true
                                }
                                dragAccum = 0f
                            },
                            onHorizontalDrag = { _, dragAmount ->
                                dragAccum += dragAmount
                            }
                        )
                    },
                originalShape = RectangleShape,
                glassShape = RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp),
                originalColor = MaterialTheme.colorScheme.surface,
                originalShadowElevation = 10.dp,
                originalBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                variant = GlassSurfaceVariant.ELEVATED,
                glassTintOverride = glassPalette.glassSheetSurface
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (expandFraction > 0.02f) {
                        Box(
                            modifier = Modifier
                                .requiredWidth(expandedWidth)
                                .fillMaxHeight()
                                .align(Alignment.CenterStart)
                                .graphicsLayer {
                                    alpha = ((expandFraction - 0.12f) / 0.88f).coerceIn(0f, 1f)
                                }
                        ) {
                            val firstLegTelemetry = remember(
                                journey.id,
                                liveVehicles,
                                lastUpdatedTimestamp,
                                vehicleDictionaryVersion
                            ) {
                                if (journey.isFutureDay) {
                                    null
                                } else {
                                    journey.transitLegs.firstOrNull()?.let { viewModel.getVehicleTelemetryForLeg(it) }
                                }
                            }
                            val onboardTicketMachineNumber = firstLegTelemetry
                                ?.takeIf { it.hasTicketMachine }
                                ?.vehicleNumber

                            ExpandedTimelinePanel(
                                journey = journey,
                                items = timelineItems,
                                legInsights = state.legInsights,
                                nearbySalesPoint = state.nearbySalesPoint,
                                salesPointsByStopId = state.salesPointsByStopId,
                                onboardTicketMachineVehicleNumber = onboardTicketMachineNumber,
                                resolveLegTelemetry = { leg ->
                                    @Suppress("UNUSED_EXPRESSION")
                                    liveVehicles
                                    @Suppress("UNUSED_EXPRESSION")
                                    lastUpdatedTimestamp
                                    @Suppress("UNUSED_EXPRESSION")
                                    vehicleDictionaryVersion
                                    if (journey.isFutureDay) null else viewModel.getVehicleTelemetryForLeg(leg)
                                },
                                onNearbySalesPointClick = ::focusSalesPointOnMap,
                                onFocusTransfer = ::focusTransferOnMap,
                                onFocusTransitLeg = ::focusTransitLegOnMap
                            )
                        }
                    }
                    if (expandFraction < 0.98f) {
                        Box(
                            modifier = Modifier
                                .requiredWidth(collapsedWidth)
                                .fillMaxHeight()
                                .align(Alignment.CenterStart)
                                .graphicsLayer {
                                    alpha = (1f - expandFraction * 2.2f).coerceIn(0f, 1f)
                                }
                        ) {
                            CollapsedTimelineRail(
                                items = timelineItems,
                                onExpand = { isPanelExpanded = true },
                                onFocusTransfer = ::focusTransferOnMap,
                                onFocusTransitLeg = ::focusTransitLegOnMap
                            )
                        }
                    }
                }
            }

            // 3. В теме Liquid Glass верхняя стеклянная шапка парит прямо поверх полноэкранной карты
            if (isGlass) {
                Box(modifier = Modifier.align(Alignment.TopCenter)) {
                    topHeaderContent()
                }
            }
        }
    }
}

@Composable
private fun VehicleInfoPopupCard(
    popup: SelectedVehiclePopup,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Живой таймер "сколько минут и секунд назад" обновляется каждую секунду
    // и мгновенно сбрасывается в 0 сек при обновлении popup.lastUpdatedEpochMs
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMs by remember(popup.lastUpdatedEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(popup.lastUpdatedEpochMs, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val cur = System.currentTimeMillis()
                nowMs = cur
                val msToNextSec = 1_000L - (cur % 1_000L)
                delay(msToNextSec.coerceAtLeast(100L))
            }
        }
    }

    val s = LocalStrings.current
    val ageSec = ((nowMs - popup.lastUpdatedEpochMs) / 1000L).coerceAtLeast(0L)
    val ageMins = ageSec / 60L
    val remSec = ageSec % 60L
    val updatedAgoText = if (ageMins > 0L) {
        s.updatedMinSecAgo(ageMins, remSec)
    } else {
        s.updatedSecAgo(remSec)
    }

    val delayMin = popup.delaySeconds / 60
    val earlyAccent = earlyWarningAccentColor()
    val (scheduleStatusText, statusColor) = when {
        popup.delaySeconds >= 60 -> s.vehicleLateBy(delayMin) to DelayRed
        popup.delaySeconds <= -60 -> s.earlyDepartureBadge(-delayMin) to earlyAccent
        else -> s.vehicleOnSchedule to LiveGreen
    }

    val accent = parseHexColor(popup.colorHex)

    GlassSurface(
        modifier = modifier,
        originalShape = RoundedCornerShape(16.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        originalShadowElevation = 8.dp,
        originalBorder = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        variant = GlassSurfaceVariant.ELEVATED,
        glassAccentColor = accent
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = transitVehicleVectorIcon(isTram = popup.isTram, isRail = false),
                        contentDescription = null,
                        tint = if (accent.luminance() > 0.28f) Color(0xFF0B1215) else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${if (popup.isTram) s.modeTram else s.modeBus} ${popup.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (popup.vehicleNumber != null) {
                            VehicleFleetNumberPill(vehicleNumber = popup.vehicleNumber)
                        }
                    }
                    Text(
                        text = scheduleStatusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                    Text(
                        text = updatedAgoText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = s.close,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (VehicleEquipmentMask.isKnown(popup.equipmentMask)) {
                VehicleEquipmentChipsRow(
                    equipmentMask = popup.equipmentMask,
                    isTram = popup.isTram,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyHeaderSummary(
    journey: TransitJourney,
    referenceNowSec: Int,
    liveVehicles: List<LiveVehicle> = emptyList(),
    trafficWarning: TrafficDelayWarning? = null,
    getTripDelaySec: (String?, String?) -> Int? = { _, _ -> null }
) {
    val s = LocalStrings.current
    val firstTransit = journey.transitLegs.firstOrNull()
    val matchedVehicle = remember(firstTransit?.tripId, liveVehicles) {
        firstTransit?.let { DepartureStatusResolver.findVehicleForLeg(it, liveVehicles) }
    }
    val liveBoardDelay = firstTransit?.let { getTripDelaySec(it.tripId, it.boardingStop.stopId) }
    val resolvedDep = firstTransit?.let {
        DepartureStatusResolver.resolve(
            firstLeg = it,
            referenceNowSec = referenceNowSec,
            liveDelaySec = liveBoardDelay,
            matchedVehicle = matchedVehicle,
            isFutureDay = journey.isFutureDay
        )
    }
    val scheduledDepSec = resolvedDep?.scheduledDepartureSec ?: journey.transitDepartureTimeSec
    val busDepSec = resolvedDep?.predictedDepartureSec ?: journey.transitDepartureTimeSec
    val delayDeltaFromSnapshot = if (firstTransit != null && resolvedDep != null) {
        resolvedDep.liveDelaySec - firstTransit.delaySeconds
    } else {
        0
    }
    val predictedArrSec = journey.doorArrivalTimeSec + delayDeltaFromSnapshot
    val liveDelaySec = resolvedDep?.liveDelaySec ?: 0
    val liveDelayMins = liveDelaySec / 60
    val isEarlyDep = !journey.isFutureDay && liveDelaySec <= -60
    val isLateDep = !journey.isFutureDay && liveDelaySec >= 60

    val depStatus = resolvedDep?.status
        ?: DepartureStatusResolver.resolveStaticStatus(busDepSec - referenceNowSec)
    val isDeparted = depStatus is DepartureStatus.Departed
    val isApproaching = depStatus is DepartureStatus.Approaching
    val rawDeltaMins = when (depStatus) {
        is DepartureStatus.Upcoming -> depStatus.minutesUntilDeparture
        DepartureStatus.Approaching -> 0
        is DepartureStatus.Departed -> depStatus.minutesAgo
    }
    val currentLiveDelay = resolvedDep?.liveDelaySec ?: 0
    val stableState = remember(journey.id) { arrayOfNulls<Pair<Int, Int>>(1) }
    val deltaMins = if (depStatus is DepartureStatus.Upcoming) {
        val prev = stableState[0]
        val stabilized = DepartureStatusResolver.stabilizeCountdownMinutes(
            previousShownMinutes = prev?.first,
            rawRemainingSec = (busDepSec - referenceNowSec).coerceAtLeast(0),
            previousDelaySec = prev?.second,
            currentDelaySec = currentLiveDelay
        )
        stableState[0] = stabilized to currentLiveDelay
        stabilized
    } else {
        rawDeltaMins
    }
    val isOverHour = !isApproaching && deltaMins > 60
    val isDelayed = (resolvedDep?.isDelayed == true) || (!journey.isFutureDay && journey.transitLegs.any { leg ->
        val d = getTripDelaySec(leg.tripId, leg.boardingStop.stopId) ?: leg.delaySeconds
        kotlin.math.abs(d) >= 60
    })
    val hasRealtime = (resolvedDep?.hasRealtimeSignal == true) || (!journey.isFutureDay && journey.transitLegs.any { leg ->
        leg.delaySeconds != 0 ||
            DepartureStatusResolver.findVehicleForLeg(leg, liveVehicles) != null ||
            getTripDelaySec(leg.tripId, leg.boardingStop.stopId) != null
    })
    val isDepartingNow = isApproaching || (!isDeparted && !isOverHour && deltaMins == 0)
    val countdownColor = if (isDepartingNow) {
        val pulse = rememberInfiniteTransition(label = "headerDepartPulse")
        val animated by pulse.animateColor(
            initialValue = MaterialTheme.colorScheme.onSurface,
            targetValue = OfflineGray,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "headerDepartPulseColor"
        )
        animated
    } else if (isDeparted) {
        OfflineGray
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.widthIn(min = 90.dp, max = 114.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = when {
                        isDepartingNow -> s.approachingLabel
                        isDeparted -> s.departedLabel
                        isOverHour -> s.onSchedule
                        else -> s.departingCaption
                    },
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = if (isDepartingNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isDepartingNow) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!isDeparted && hasRealtime) {
                    AnimatedLiveSignal(
                        isDelayed = isLateDep || (isDelayed && !isEarlyDep),
                        isEarly = isEarlyDep
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (isOverHour) {
                    Text(
                        text = TimeFormatUtils.formatClock(busDepSec),
                        fontSize = 24.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDeparted) OfflineGray else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                } else {
                    Text(
                        text = when {
                            isDepartingNow -> "<1"
                            isDeparted -> "-${deltaMins.coerceAtLeast(1)}"
                            else -> "$deltaMins"
                        },
                        fontSize = if (isDeparted) 27.sp else 30.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 32.sp,
                        color = countdownColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.alignByBaseline()
                    )
                    Text(
                        text = s.minShort,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.alignByBaseline()
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    journey.transitLegs.forEachIndexed { idx, leg ->
                        val legColor = parseHexColor(
                            RouteLegColors.hexForLeg(
                                transitLegIndex = idx,
                                shortName = leg.routeShortName,
                                isTram = leg.isTram,
                                isRail = leg.isRail,
                                isDarkTheme = isDarkTheme
                            )
                        )
                        val isNightLine = TransportMode.isNightLine(leg.routeShortName)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isNightLine) NightBusWhite else legColor.copy(alpha = if (isDarkTheme) 0.22f else 0.14f),
                            border = BorderStroke(1.3.dp, if (isNightLine) NightBusWhite else legColor)
                        ) {
                            Text(
                                text = leg.routeShortName,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isNightLine) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = TimeFormatUtils.formatDuration(journey.totalDurationMinutes, s),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
            val firstWalkLeg = journey.legs.firstOrNull() as? JourneyLeg.WalkLeg
            val initialWalkMins = if (firstWalkLeg != null && firstWalkLeg.distanceMeters > 15) {
                ((firstWalkLeg.durationSec + 30) / 60).coerceAtLeast(1)
            } else {
                0
            }
            val transitDurationMins = ((journey.arrivalTimeSec - busDepSec + 30) / 60).coerceAtLeast(1)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (initialWalkMins > 0) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterVertically),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "$initialWalkMins ${s.minShort}",
                            fontSize = 10.5.sp,
                            lineHeight = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (isEarlyDep) {
                    val isDarkHeader = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val earlyAccent = earlyWarningAccentColor()
                    Text(
                        text = TimeFormatUtils.formatClock(scheduledDepSec),
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = TextDecoration.LineThrough,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    SmallTimePill(
                        text = TimeFormatUtils.formatClock(busDepSec),
                        bgColor = DelayAmber.copy(alpha = if (isDarkHeader) 0.22f else 0.16f),
                        textColor = earlyAccent,
                        borderColor = DelayAmber.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    EarlyDepartureBadge(
                        earlyMinutes = -liveDelayMins,
                        compact = true,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                } else {
                    SmallTimePill(
                        text = TimeFormatUtils.formatClock(busDepSec),
                        bgColor = MaterialTheme.colorScheme.primaryContainer,
                        textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (isLateDep) {
                        Text(
                            text = "+$liveDelayMins ${s.minShort}",
                            fontSize = 10.5.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = DelayRed,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }
                Text(
                    text = "· ${TimeFormatUtils.formatDuration(((predictedArrSec - busDepSec + 30) / 60).coerceAtLeast(1), s)} ·",
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                SmallTimePill(
                    text = TimeFormatUtils.formatClock(predictedArrSec),
                    bgColor = MaterialTheme.colorScheme.tertiaryContainer,
                    textColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f),
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (trafficWarning != null) {
                    val isDarkHeader = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val warnFg = if (isDarkHeader) DelayAmber else Color(0xFF9A5B00)
                    Surface(
                        modifier = Modifier.align(Alignment.CenterVertically),
                        shape = RoundedCornerShape(6.dp),
                        color = DelayAmber.copy(alpha = if (isDarkHeader) 0.18f else 0.14f),
                        border = BorderStroke(0.7.dp, DelayAmber.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = warnFg,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = s.trafficBadgeShort,
                                fontSize = 9.5.sp,
                                lineHeight = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = warnFg,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

private val TIMELINE_DOT_DIAMETER = 3.dp
private val TIMELINE_DOT_GAP = 6.dp
private val TIMELINE_ICON_GAP = 6.dp

@Composable
private fun VerticalDottedLine(
    color: Color,
    height: Dp? = null,
    modifier: Modifier = Modifier
) {
    val sizedModifier = if (height != null) {
        modifier.width(6.dp).height(height)
    } else {
        modifier.width(6.dp)
    }
    ComposeCanvas(modifier = sizedModifier) {
        val dotRadius = (TIMELINE_DOT_DIAMETER / 2f).toPx()
        val step = (TIMELINE_DOT_DIAMETER + TIMELINE_DOT_GAP).toPx()
        val cx = size.width / 2f
        val available = size.height - dotRadius * 2f
        if (available < 0f) return@ComposeCanvas
        val count = (available / step).toInt() + 1
        val totalSpan = (count - 1) * step
        var y = (size.height - totalSpan) / 2f
        repeat(count) {
            drawCircle(
                color = color,
                radius = dotRadius,
                center = Offset(cx, y)
            )
            y += step
        }
    }
}

@Composable
private fun ExpandedTimelinePanel(
    journey: TransitJourney,
    items: List<TimelineDisplayItem>,
    legInsights: Map<String, TransitLegInsight>,
    nearbySalesPoint: JourneySalesPointHint?,
    salesPointsByStopId: Map<String, JourneySalesPointHint>,
    onboardTicketMachineVehicleNumber: Int?,
    resolveLegTelemetry: (JourneyLeg.TransitLeg) -> VehicleTelemetry?,
    onNearbySalesPointClick: (JourneySalesPointHint) -> Unit,
    onFocusTransfer: (Double, Double) -> Unit,
    onFocusTransitLeg: (Int) -> Unit
) {
    val expandedLegs = remember { mutableStateMapOf<Int, Boolean>() }
    val isGlass = isLiquidGlassTheme

    val totalTransitLegs = journey.transitLegs.size

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        itemsIndexed(
            items = items,
            key = { index, item ->
                when (item) {
                    is TimelineDisplayItem.Transit -> "transit_${item.legIndex}_${item.leg.tripId}"
                    is TimelineDisplayItem.WalkOrWait -> "walk_${index}_${item.walkLeg?.toStopId ?: "wait"}"
                }
            }
        ) { index, item ->
            val nextWalk = items.getOrNull(index + 1) as? TimelineDisplayItem.WalkOrWait
            when (item) {
                is TimelineDisplayItem.WalkOrWait -> JakdojadeWalkOrWaitRow(
                    item = item,
                    hasPrev = index > 0,
                    hasNext = index < items.lastIndex,
                    isBetweenTransitLegs = items.getOrNull(index - 1) is TimelineDisplayItem.Transit &&
                        items.getOrNull(index + 1) is TimelineDisplayItem.Transit,
                    onClick = {
                        val lat = item.focusLat
                        val lon = item.focusLon
                        if (lat != null && lon != null) onFocusTransfer(lat, lon)
                    }
                )
                is TimelineDisplayItem.Transit -> JakdojadeTransitLegBlock(
                    leg = item.leg,
                    accent = item.accentColor,
                    insight = legInsights[item.leg.tripId],
                    trafficWarning = item.trafficWarning,
                    vehicleTelemetry = resolveLegTelemetry(item.leg),
                    salesPointsByStopId = salesPointsByStopId,
                    onFocusSalesPoint = onNearbySalesPointClick,
                    expanded = expandedLegs[index] == true,
                    onToggleExpand = { expandedLegs[index] = !(expandedLegs[index] == true) },
                    onFocusLeg = { onFocusTransitLeg(item.legIndex) },
                    onFocusStop = onFocusTransfer,
                    nextWalkOrWait = nextWalk,
                    isFirstTransitLeg = item.legIndex == 0,
                    isLastTransitLeg = item.legIndex == totalTransitLegs - 1
                )
            }
        }

        if (!journey.ticketRecommendation.hasNonZtmPksLeg) {
            item(key = "ticket_card") {
                Spacer(Modifier.height(14.dp))
                TicketRecommendationCard(
                    ticket = journey.ticketRecommendation,
                    nearbySalesPoint = nearbySalesPoint,
                    onNearbySalesPointClick = onNearbySalesPointClick,
                    onboardTicketMachineVehicleNumber = onboardTicketMachineVehicleNumber
                )
            }
        }

        val trafficWarnings = items.filterIsInstance<TimelineDisplayItem.Transit>()
            .mapNotNull { item ->
                item.trafficWarning?.let { warn -> item.leg to warn }
            }
        if (trafficWarnings.isNotEmpty()) {
            item(key = "traffic_details_card") {
                Spacer(Modifier.height(10.dp))
                TrafficDetailsInfoCard(warnings = trafficWarnings)
            }
        }
    }
}

@Composable
private fun TrafficDetailsInfoCard(
    warnings: List<Pair<JourneyLeg.TransitLeg, TrafficDelayWarning>>
) {
    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (isDark) DelayAmber else Color(0xFF9A5B00)
    val lines = warnings.map { (leg, warn) ->
        val corridor = warn.corridorName?.takeIf { it.isNotBlank() } ?: leg.routeShortName
        when (warn.source) {
            TrafficWarningSource.LIVE_CORRIDOR ->
                s.trafficLiveDetailsMessage(corridor, warn.maxDelayMinutes)
            TrafficWarningSource.RUSH_HOUR_PROFILE ->
                s.trafficRushHourDetailsMessage(corridor, warn.isEveningRush, warn.maxDelayMinutes)
        }
    }.distinct()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = DelayAmber.copy(alpha = if (isDark) 0.14f else 0.10f),
        border = BorderStroke(0.9.dp, DelayAmber.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = s.trafficDetailsTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
            lines.forEach { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun CollapsedTimelineRail(
    items: List<TimelineDisplayItem>,
    onExpand: () -> Unit,
    onFocusTransfer: (Double, Double) -> Unit,
    onFocusTransitLeg: (Int) -> Unit
) {
    val s = LocalStrings.current
    val isGlass = isLiquidGlassTheme
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item(key = "rail_expand_btn") {
            Surface(
                onClick = onExpand,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = s.mapAndDetailsTitle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(4.dp)
                        .size(18.dp)
                )
            }
        }
        itemsIndexed(
            items = items,
            key = { index, item ->
                when (item) {
                    is TimelineDisplayItem.Transit -> "rail_transit_${item.legIndex}_${item.leg.tripId}"
                    is TimelineDisplayItem.WalkOrWait -> "rail_walk_${index}_${item.walkLeg?.toStopId ?: "wait"}"
                }
            }
        ) { index, item ->
            when (item) {
                is TimelineDisplayItem.WalkOrWait -> {
                    val needsWalk = item.walkLeg != null && item.walkLeg.distanceMeters > 15
                    val waitMins = (item.waitSeconds + 30) / 60
                    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val walkTint = if (isDark) Color(0xFFC4CCD6) else Color(0xFF4B5563)
                    val dotColor = if (needsWalk) {
                        if (isDark) Color(0xFFA4AFBC) else Color(0xFF6B7280)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = item.focusLat != null && item.focusLon != null) {
                                val lat = item.focusLat
                                val lon = item.focusLon
                                if (lat != null && lon != null) onFocusTransfer(lat, lon)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TIMELINE_ICON_GAP)
                    ) {
                        if (index > 0) {
                            VerticalDottedLine(color = dotColor, height = 21.dp)
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(
                                    if (needsWalk) walkTint.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (needsWalk) Icons.AutoMirrored.Filled.DirectionsWalk else Icons.Default.Schedule,
                                contentDescription = null,
                                tint = if (needsWalk) walkTint else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (!needsWalk) {
                            Text(
                                text = if (waitMins > 0) "${s.waitShort} $waitMins${s.minShort}" else s.waitShort,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (index < items.lastIndex) {
                            VerticalDottedLine(color = dotColor, height = 21.dp)
                        }
                    }
                }

                is TimelineDisplayItem.Transit -> {
                    val leg = item.leg
                    val accent = item.accentColor
                    val hasTimeShift = kotlin.math.abs(leg.delaySeconds) >= 60
                    val shiftColor = if (leg.delaySeconds >= 60) DelayRed else earlyWarningAccentColor()
                    val totalTransit = items.count { it is TimelineDisplayItem.Transit }
                    val isFirstLeg = item.legIndex == 0
                    val isLastLeg = item.legIndex == totalTransit - 1
                    val neutralBg = MaterialTheme.colorScheme.surfaceVariant
                    val neutralFg = MaterialTheme.colorScheme.onSurface
                    val neutralBorder = MaterialTheme.colorScheme.outlineVariant
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SmallTimePill(
                            text = TimeFormatUtils.formatClock(leg.boardingStop.scheduledTimeSec),
                            bgColor = if (isFirstLeg) MaterialTheme.colorScheme.primaryContainer else neutralBg,
                            textColor = if (isFirstLeg) MaterialTheme.colorScheme.onPrimaryContainer else neutralFg,
                            borderColor = if (isFirstLeg) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else neutralBorder,
                            strikethrough = hasTimeShift,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onFocusTransfer(leg.boardingStop.latitude, leg.boardingStop.longitude) }
                        )
                        if (hasTimeShift) {
                            Text(
                                text = TimeFormatUtils.formatClock(leg.boardingStop.effectiveTimeSec),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = shiftColor
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onFocusTransitLeg(item.legIndex) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = transitVehicleVectorIcon(isTram = leg.isTram, isRail = leg.isRail),
                                    contentDescription = null,
                                    tint = if (accent.luminance() > 0.28f) Color(0xFF0B1215) else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(50.dp)
                                    .background(accent)
                            )
                        }

                        SmallTimePill(
                            text = TimeFormatUtils.formatClock(leg.alightingStop.scheduledTimeSec),
                            bgColor = if (isLastLeg) MaterialTheme.colorScheme.tertiaryContainer else neutralBg,
                            textColor = if (isLastLeg) MaterialTheme.colorScheme.onTertiaryContainer else neutralFg,
                            borderColor = if (isLastLeg) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f) else neutralBorder,
                            strikethrough = hasTimeShift,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onFocusTransfer(leg.alightingStop.latitude, leg.alightingStop.longitude) }
                        )
                        if (hasTimeShift) {
                            Text(
                                text = TimeFormatUtils.formatClock(leg.alightingStop.effectiveTimeSec),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = shiftColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JakdojadeWalkOrWaitRow(
    item: TimelineDisplayItem.WalkOrWait,
    hasPrev: Boolean,
    hasNext: Boolean,
    isBetweenTransitLegs: Boolean,
    onClick: () -> Unit = {}
) {
    val s = LocalStrings.current
    val walkLeg = item.walkLeg
    val walkDistMeters = walkLeg?.distanceMeters ?: 0
    val needsWalk = walkLeg != null && walkDistMeters > 15
    val walkMins = if (needsWalk) ((item.walkSeconds + 30) / 60).coerceAtLeast(1) else 0
    val waitMins = (item.waitSeconds + 30) / 60

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val walkTint = if (isDark) Color(0xFFC4CCD6) else Color(0xFF4B5563)
    val dotColor = if (needsWalk) {
        if (isDark) Color(0xFFA4AFBC) else Color(0xFF6B7280)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }

    if (isBetweenTransitLegs) {
        // Структурированный блок пересадки:
        // слева единый непрерывный Canvas с точками 3.dp и шагом 9.dp (симметричный зазор 6.dp вокруг кружка),
        // справа тонкие разделители сверху/снизу, 2 строки и нижний воздух 14.dp до следующей остановки посадки.
        val isShortPlatformShift = item.isPlatformChange || walkDistMeters < 30
        val row1Label = when {
            isShortPlatformShift -> s.changePlatformLabel
            else -> s.walkMetersLabel(walkDistMeters)
        }
        val row1DurationText = when {
            needsWalk -> "$walkMins ${s.minShort}"
            walkDistMeters > 0 -> "<1 ${s.minShort}"
            else -> "0 ${s.minShort}"
        }
        val showWalkRow = walkDistMeters > 0 || item.isPlatformChange
        val isTightTransfer = waitMins <= 2 || item.isShortCrossPlatformTransfer
        val bottomSpacerDp = 14.dp

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = item.focusLat != null && item.focusLon != null, onClick = onClick),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Единая вертикальная колонка точек с кружком по центру контентной части пересадки
            Box(
                modifier = Modifier
                    .width(74.dp)
                    .fillMaxHeight()
            ) {
                ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                    val dotRadius = (TIMELINE_DOT_DIAMETER / 2f).toPx()
                    val step = (TIMELINE_DOT_DIAMETER + TIMELINE_DOT_GAP).toPx()
                    val iconGap = TIMELINE_ICON_GAP.toPx()
                    val circleRadius = 17.dp.toPx()
                    val contentHeight = (size.height - bottomSpacerDp.toPx()).coerceAtLeast(circleRadius * 2f)
                    val circleCenterY = contentHeight / 2f
                    val cx = size.width / 2f

                    // Точки строго вверх от верхней кромки кружка (симметричный зазор 6.dp)
                    if (hasPrev) {
                        var yUp = circleCenterY - circleRadius - iconGap - dotRadius
                        while (yUp >= dotRadius) {
                            drawCircle(color = dotColor, radius = dotRadius, center = Offset(cx, yUp))
                            yUp -= step
                        }
                    }
                    // Точки строго вниз от нижней кромки кружка до самой границы следующей капсулы времени
                    if (hasNext) {
                        var yDown = circleCenterY + circleRadius + iconGap + dotRadius
                        while (yDown <= size.height - dotRadius) {
                            drawCircle(color = dotColor, radius = dotRadius, center = Offset(cx, yDown))
                            yDown += step
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomSpacerDp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (needsWalk) walkTint.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (needsWalk) Icons.AutoMirrored.Filled.DirectionsWalk else Icons.Default.Schedule,
                            contentDescription = null,
                            tint = if (needsWalk) walkTint else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                HorizontalDivider(
                    thickness = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 1-я строка: «Идти {distance} м» или «Смена платформы» | справа «{walkMins} мин»
                    if (showWalkRow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = row1Label,
                                fontSize = 12.5.sp,
                                lineHeight = 15.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = row1DurationText,
                                fontSize = 12.5.sp,
                                lineHeight = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // 2-я строка: «Ждать пересадку» | справа «{waitMins} мин»
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = s.waitForTransferLabel,
                            fontSize = 12.5.sp,
                            lineHeight = 15.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "$waitMins ${s.minShort}",
                            fontSize = 12.5.sp,
                            lineHeight = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    // Плашка предупреждения при высоком риске срыва пересадки из-за пробок (< 6 мин) или короткой пересадке (<= 2 мин)
                    if (item.isHighTrafficTransferRisk) {
                        val riskColor = if (isDark) Color(0xFFF87171) else DelayRed
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = riskColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.8.dp, riskColor.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = riskColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = s.trafficTightTransferRiskWarning,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = riskColor
                                )
                            }
                        }
                    } else if (isTightTransfer) {
                        val warnColor = if (isDark) DelayAmber else Color(0xFF9A5B00)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = DelayAmber.copy(alpha = 0.14f),
                            border = BorderStroke(0.7.dp, DelayAmber.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = warnColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = s.tightTransferWarning,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = warnColor
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Spacer(Modifier.height(bottomSpacerDp))
            }
        }
        return
    }

    // Стартовый или финальный пеший подход (до первой остановки / от конечной остановки до адреса)
    val titleText = if (needsWalk) s.walkMetersLabel(walkDistMeters) else s.waitOnly
    val subtitleText = if (walkLeg != null && needsWalk) {
        s.walkTo(walkLeg.toName)
    } else {
        s.transferSameStop
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = item.focusLat != null && item.focusLon != null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(74.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                val dotRadius = (TIMELINE_DOT_DIAMETER / 2f).toPx()
                val step = (TIMELINE_DOT_DIAMETER + TIMELINE_DOT_GAP).toPx()
                val iconGap = TIMELINE_ICON_GAP.toPx()
                val circleRadius = 17.dp.toPx()
                val circleCenterY = size.height / 2f
                val cx = size.width / 2f
                if (hasPrev) {
                    var yUp = circleCenterY - circleRadius - iconGap - dotRadius
                    while (yUp >= dotRadius) {
                        drawCircle(color = dotColor, radius = dotRadius, center = Offset(cx, yUp))
                        yUp -= step
                    }
                }
                if (hasNext) {
                    var yDown = circleCenterY + circleRadius + iconGap + dotRadius
                    while (yDown <= size.height - dotRadius) {
                        drawCircle(color = dotColor, radius = dotRadius, center = Offset(cx, yDown))
                        yDown += step
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (needsWalk) walkTint.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (needsWalk) Icons.AutoMirrored.Filled.DirectionsWalk else Icons.Default.Schedule,
                    contentDescription = null,
                    tint = if (needsWalk) walkTint else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = titleText,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
                if (needsWalk) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "$walkMins ${s.minShort}",
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Text(
                text = subtitleText,
                fontSize = 11.5.sp,
                lineHeight = 14.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JakdojadeTransitLegBlock(
    leg: JourneyLeg.TransitLeg,
    accent: Color,
    insight: TransitLegInsight?,
    trafficWarning: TrafficDelayWarning? = null,
    vehicleTelemetry: VehicleTelemetry? = null,
    salesPointsByStopId: Map<String, JourneySalesPointHint> = emptyMap(),
    onFocusSalesPoint: (JourneySalesPointHint) -> Unit = {},
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onFocusLeg: () -> Unit = {},
    onFocusStop: (Double, Double) -> Unit = { _, _ -> },
    nextWalkOrWait: TimelineDisplayItem.WalkOrWait? = null,
    isFirstTransitLeg: Boolean = true,
    isLastTransitLeg: Boolean = true
) {
    val s = LocalStrings.current
    val delayMins = leg.delaySeconds / 60
    val isLate = leg.delaySeconds >= 60
    val isEarly = leg.delaySeconds <= -60
    val hasTimeShift = isLate || isEarly
    val earlyAccent = earlyWarningAccentColor()
    val shiftColor = if (isLate) DelayRed else earlyAccent
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val onTimeColor = if (isDark) LiveGreen else MaterialTheme.colorScheme.primary
    val (depStatusText, depStatusColor) = when {
        isLate -> s.departureDelayedBy(delayMins) to DelayRed
        isEarly -> s.earlyDepartureBadge(-delayMins) to earlyAccent
        else -> s.departureOnSchedule to onTimeColor
    }

    val isLightAccent = accent.luminance() > 0.28f
    val isNightLine = TransportMode.isNightLine(leg.routeShortName)
    val neutralPillBg = MaterialTheme.colorScheme.surfaceVariant
    val neutralPillFg = MaterialTheme.colorScheme.onSurface
    val neutralPillBorder = MaterialTheme.colorScheme.outlineVariant
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "stopsChevronRotation"
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        // 1. Остановка посадки (непрерывная линия цвета сегмента уходит вниз без разрыва)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SmallTimePill(
                    text = TimeFormatUtils.formatClock(leg.boardingStop.scheduledTimeSec),
                    bgColor = if (isFirstTransitLeg) MaterialTheme.colorScheme.primaryContainer else neutralPillBg,
                    textColor = if (isFirstTransitLeg) MaterialTheme.colorScheme.onPrimaryContainer else neutralPillFg,
                    borderColor = if (isFirstTransitLeg) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else neutralPillBorder,
                    strikethrough = hasTimeShift
                )
                if (hasTimeShift) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = TimeFormatUtils.formatClock(leg.boardingStop.effectiveTimeSec),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = shiftColor
                    )
                }
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .weight(1f)
                        .defaultMinSize(minHeight = 8.dp)
                        .background(accent)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onFocusStop(leg.boardingStop.latitude, leg.boardingStop.longitude) }
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ZoneCircleBadge(zoneId = leg.boardingStop.zoneId)
                    if (leg.boardingStop.isOnDemand) {
                        OnDemandBadge()
                    }
                    Text(
                        text = leg.boardingStop.stopName,
                        fontSize = 14.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    salesPointsByStopId[leg.boardingStop.stopId]?.let { stopSalesHint ->
                        StopTicketIconBadge(onClick = { onFocusSalesPoint(stopSalesHint) })
                    }
                }
                if (isEarly) {
                    Spacer(Modifier.height(3.dp))
                    EarlyDepartureBadge(
                        earlyMinutes = -delayMins,
                        compact = false
                    )
                } else {
                    Text(
                        text = depStatusText,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = depStatusColor
                    )
                }
            }
        }

        // 2. Средняя часть: значок + сплошная линия на всю высоту до остановки высадки
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable(onClick = onFocusLeg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = transitVehicleVectorIcon(isTram = leg.isTram, isRail = leg.isRail),
                        contentDescription = null,
                        tint = if (isLightAccent) Color(0xFF0B1215) else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                        .background(accent)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onFocusLeg)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isNightLine) NightBusWhite else accent.copy(alpha = if (isDark) 0.22f else 0.14f),
                            border = BorderStroke(1.25.dp, if (isNightLine) NightBusWhite else accent)
                        ) {
                            Text(
                                text = leg.routeShortName,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isNightLine) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        DirectionArrowIcon(
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            size = 17.dp
                        )
                        Text(
                            text = leg.headsign.ifBlank { s.onRoute },
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = TimeFormatUtils.formatDuration(((leg.durationSec + 30) / 60).coerceAtLeast(1), s),
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Компактный ряд до 3 ключевых значков оснащения борта (низкий пол, кондиционер, билетомат)
                if (vehicleTelemetry != null && vehicleTelemetry.hasKnownEquipment) {
                    VehicleCompactEquipmentRow(
                        equipmentMask = vehicleTelemetry.equipmentMask,
                        isTram = leg.isTram
                    )
                }

                // Предупреждение о возможных задержках автобуса из-за пробок (лаконично, без дефисных диапазонов)
                if (trafficWarning != null) {
                    val warnColor = if (isDark) DelayAmber else Color(0xFF9A5B00)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = DelayAmber.copy(alpha = if (isDark) 0.16f else 0.13f),
                        border = BorderStroke(0.75.dp, DelayAmber.copy(alpha = 0.50f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = warnColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = s.trafficSegmentWarningShort,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = warnColor,
                                softWrap = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Примерная частота отправлений и альтернативные линии
                if (insight?.approxHeadwayMinutes != null) {
                    Text(
                        text = s.approxEveryMinutes(insight.approxHeadwayMinutes),
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        softWrap = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (insight != null && insight.alternativeLines.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = s.alternativesLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        insight.alternativeLines.forEach { alt ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = alt,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = leg.stops.size > 2, onClick = onToggleExpand)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${leg.stopsPassed} ${s.stopsShort}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (leg.stops.size > 2) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(chevronRotation)
                        )
                    }
                }
            }
        }

        // 2б. Плавное раскрытие/сворачивание промежуточных остановок в стиле Jakdojade (время слева, номер + зона B/C/D + ПТ + название)
        AnimatedVisibility(
            visible = expanded && leg.stops.size > 2,
            enter = expandVertically(
                animationSpec = tween(380, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top
            ) + fadeIn(tween(300)),
            exit = shrinkVertically(
                animationSpec = tween(380, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top
            ) + fadeOut(tween(240))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                leg.stops.subList(1, leg.stops.lastIndex).forEachIndexed { idx, midStop ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(74.dp)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(accent)
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Text(
                                    text = TimeFormatUtils.formatClock(midStop.effectiveTimeSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${idx + 1}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ZoneCircleBadge(zoneId = midStop.zoneId)
                            if (midStop.isOnDemand) {
                                OnDemandBadge()
                            }
                            Text(
                                text = midStop.stopName,
                                fontSize = 12.5.sp,
                                lineHeight = 15.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            salesPointsByStopId[midStop.stopId]?.let { stopSalesHint ->
                                StopTicketIconBadge(onClick = { onFocusSalesPoint(stopSalesHint) })
                            }
                        }
                    }
                }
            }
        }

        // Разделитель перед остановкой высадки с непрерывной линией слева
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(74.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .defaultMinSize(minHeight = 10.dp)
                        .background(accent)
                )
            }
            HorizontalDivider(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        // 3. Остановка высадки (пунктир к пересадке начинается сразу под капсулой времени без зазора)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SmallTimePill(
                    text = TimeFormatUtils.formatClock(leg.alightingStop.scheduledTimeSec),
                    bgColor = if (isLastTransitLeg) MaterialTheme.colorScheme.tertiaryContainer else neutralPillBg,
                    textColor = if (isLastTransitLeg) MaterialTheme.colorScheme.onTertiaryContainer else neutralPillFg,
                    borderColor = if (isLastTransitLeg) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f) else neutralPillBorder,
                    strikethrough = hasTimeShift
                )
                if (hasTimeShift) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = TimeFormatUtils.formatClock(leg.alightingStop.effectiveTimeSec),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = shiftColor
                    )
                }
                if (nextWalkOrWait != null) {
                    val nextNeedsWalk = nextWalkOrWait.walkLeg != null && nextWalkOrWait.walkLeg.distanceMeters > 15
                    val nextDotColor = if (nextNeedsWalk) {
                        if (isDark) Color(0xFFA4AFBC) else Color(0xFF6B7280)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                    VerticalDottedLine(
                        color = nextDotColor,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 6.dp)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onFocusStop(leg.alightingStop.latitude, leg.alightingStop.longitude) }
                    .padding(bottom = if (nextWalkOrWait != null) 12.dp else 0.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ZoneCircleBadge(zoneId = leg.alightingStop.zoneId)
                    if (leg.alightingStop.isOnDemand) {
                        OnDemandBadge()
                    }
                    Text(
                        text = leg.alightingStop.stopName,
                        fontSize = 14.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    salesPointsByStopId[leg.alightingStop.stopId]?.let { stopSalesHint ->
                        StopTicketIconBadge(onClick = { onFocusSalesPoint(stopSalesHint) })
                    }
                }
                val meta = buildList {
                    if (leg.alightingStop.platformCode.isNotBlank()) add("${s.platformPrefix} ${leg.alightingStop.platformCode}")
                    if (leg.alightingStop.zoneId.isNotBlank()) add("${s.zonePrefix} ${leg.alightingStop.zoneId}")
                }.joinToString(" • ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StopTicketIconBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val tint = if (isDark) LiveGreen else Color(0xFF15803D)
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = if (isDark) 0.16f else 0.11f),
        border = BorderStroke(0.6.dp, tint.copy(alpha = 0.40f))
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.ConfirmationNumber,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

/**
 * Круглый бейдж тарифной зоны (B / C / D) в стиле Jakdojade.
 * Зона A не отображается таким кружком.
 */
@Composable
private fun ZoneCircleBadge(zoneId: String) {
    val zone = zoneId.trim().uppercase()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (bgColor, fgColor) = when (zone) {
        "B" -> if (isDark) Color(0xFF34D399) to Color(0xFF0B1215) else Color(0xFF15803D) to Color.White
        "C" -> if (isDark) Color(0xFF38BDF8) to Color(0xFF0B1215) else Color(0xFF0284C7) to Color.White
        "D" -> if (isDark) Color(0xFFFBBF24) to Color(0xFF0B1215) else Color(0xFFD97706) to Color.White
        else -> return
    }
    Box(
        modifier = Modifier
            .size(21.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = zone,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = fgColor
        )
    }
}

/**
 * Круглый бейдж остановки по требованию (ПТ / NŻ — Przystanek na żądanie) в стиле Jakdojade.
 */
@Composable
private fun OnDemandBadge() {
    val s = LocalStrings.current
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 22.dp, minHeight = 21.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0xFFD5D9E0))
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = s.onDemandBadge,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF1A1E26),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun StopInfoPopupCard(
    popup: SelectedStopPopup,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val accent = parseHexColor(popup.colorHex)

    GlassSurface(
        modifier = modifier,
        originalShape = RoundedCornerShape(14.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        originalShadowElevation = 8.dp,
        originalBorder = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        variant = GlassSurfaceVariant.ELEVATED,
        glassAccentColor = accent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ZoneCircleBadge(zoneId = popup.zoneId)
                    if (popup.isOnDemand) {
                        OnDemandBadge()
                    }
                    Text(
                        text = popup.stopName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    text = "${popup.routeName} • ${popup.timeText}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = s.close,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SmallTimePill(
    text: String,
    bgColor: Color,
    textColor: Color = Color.White,
    borderColor: Color? = null,
    strikethrough: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bgColor,
        border = borderColor?.let { BorderStroke(0.8.dp, it) }
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = if (strikethrough) TextDecoration.LineThrough else TextDecoration.None,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun OfflineRouteMapView(
    localMapFile: File?,
    isDarkTheme: Boolean,
    isCoveredByPanel: Boolean,
    journey: TransitJourney,
    polylines: List<RouteShapePolyline>,
    outsidePolylines: List<RouteShapePolyline>,
    walkPolylines: List<List<Pair<Double, Double>>>,
    salesPoints: List<SalesPoint>,
    selectedSalesPointId: Int?,
    salesPointWalkPolyline: List<Pair<Double, Double>>,
    liveVehicles: List<LiveVehicle>,
    fallbackFeedUpdatedMs: Long,
    getTripDelaySec: (String?, String?) -> Int?,
    resolveVehicleTelemetry: (LiveVehicle, Boolean) -> VehicleTelemetry,
    cameraCommand: MapCameraCommand?,
    onUserCameraGesture: () -> Unit,
    onVehicleClicked: (SelectedVehiclePopup?) -> Unit,
    onStopClicked: (SelectedStopPopup?) -> Unit,
    onSalesPointClicked: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val s = LocalStrings.current
    val startPinLabel = s.routePinStartLabel
    val metaPinLabel = s.routePinMetaLabel
    val latestOnVehicleClicked by rememberUpdatedState(onVehicleClicked)
    val latestOnStopClicked by rememberUpdatedState(onStopClicked)
    val latestOnSalesPointClicked by rememberUpdatedState(onSalesPointClicked)
    val latestOnUserCameraGesture by rememberUpdatedState(onUserCameraGesture)
    val latestIsCovered by rememberUpdatedState(isCoveredByPanel)
    val maxMapFps = LocalMapMaxFps.current
    val latestMaxFps by rememberUpdatedState(maxMapFps)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(30)
            MapLibrePowerHelper.enableOnDemandRendering(this)
        }
    }

    // При перекрытии карты панелью или включённом лимите 30 FPS ограничиваем рендер (энергосбережение GPU)
    LaunchedEffect(isCoveredByPanel, maxMapFps) {
        mapView.setMaximumFps(if (isCoveredByPanel) 30 else maxMapFps)
    }

    var mapInstance by remember(mapView) { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    val listenerRefs = remember(mapView) {
        object {
            var moveStarted: org.maplibre.android.maps.MapLibreMap.OnCameraMoveStartedListener? = null
            var idle: org.maplibre.android.maps.MapLibreMap.OnCameraIdleListener? = null
            var click: org.maplibre.android.maps.MapLibreMap.OnMapClickListener? = null
        }
    }
    val lifecycleState = BindMapViewLifecycle(
        mapView = mapView,
        lifecycleOwner = lifecycleOwner,
        onBeforeDestroy = {
            val m = mapInstance
            if (m != null) {
                listenerRefs.moveStarted?.let { runCatching { m.removeOnCameraMoveStartedListener(it) } }
                listenerRefs.idle?.let { runCatching { m.removeOnCameraIdleListener(it) } }
                listenerRefs.click?.let { runCatching { m.removeOnMapClickListener(it) } }
            }
            listenerRefs.moveStarted = null
            listenerRefs.idle = null
            listenerRefs.click = null
            mapInstance = null
        }
    )

    val showLandmarks = LocalShowMapLandmarks.current
    val styleJson = remember(localMapFile?.absolutePath, isDarkTheme) {
        OfflineMapStyleHelper.buildOfflineMapStyleJson(localMapFile, isDarkTheme)
    }
    val styleKey = remember(styleJson, showLandmarks) { "$styleJson|$showLandmarks" }
    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 24.dp.toPx() } }
    val basePaddingPx = remember(density) { with(density) { 28.dp.toPx() }.toInt() }
    val rightRailPaddingPx = remember(density) { with(density) { (88.dp + 20.dp).toPx() }.toInt() }
    var appliedStyleJson by remember { mutableStateOf<String?>(null) }
    var clickListenerAttached by remember { mutableStateOf(false) }
    var lastHandledCommandNonce by remember { mutableLongStateOf(-1L) }
    val salesPointsCache = remember(mapView) { SalesPointsMapLayerHelper.OverlayCache() }
    val routeOverlayTracker = remember(mapView) { GeoJsonSourceTracker() }

    val relevantTripIds = remember(journey) {
        journey.transitLegs.map { it.tripId }.toSet()
    }

    LaunchedEffect(cameraCommand, mapInstance, polylines, walkPolylines) {
        val cmd = cameraCommand ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        if (cmd.nonce == lastHandledCommandNonce) return@LaunchedEffect
        lastHandledCommandNonce = cmd.nonce
        when (cmd) {
            is MapCameraCommand.FitAll -> fitCameraToJourney(
                map = map,
                journey = journey,
                polylines = polylines,
                walkPolylines = walkPolylines,
                basePaddingPx = basePaddingPx,
                rightPaddingPx = rightRailPaddingPx,
                animated = true
            )
            is MapCameraCommand.FocusTransfer -> {
                map.easeCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(cmd.lat, cmd.lon))
                            .zoom(cmd.zoom)
                            .build()
                    ),
                    550
                )
            }
            is MapCameraCommand.FocusTransitLeg -> {
                val latLngs = cmd.points.map { (lat, lon) -> LatLng(lat, lon) }
                val distinct = latLngs.distinctBy { "${"%.5f".format(it.latitude)},${"%.5f".format(it.longitude)}" }
                if (distinct.size >= 2) {
                    val builder = LatLngBounds.Builder()
                    distinct.forEach { builder.include(it) }
                    runCatching {
                        map.animateCamera(
                            CameraUpdateFactory.newLatLngBounds(
                                builder.build(),
                                basePaddingPx,
                                basePaddingPx,
                                rightRailPaddingPx,
                                basePaddingPx
                            ),
                            550
                        )
                    }
                } else if (distinct.isNotEmpty()) {
                    map.easeCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(distinct.first())
                                .zoom(16.0)
                                .build()
                        ),
                        550
                    )
                }
            }
        }
    }

    val latestJourney by rememberUpdatedState(journey)
    val latestPolylines by rememberUpdatedState(polylines)
    val latestOutsidePolylines by rememberUpdatedState(outsidePolylines)
    val latestWalkPolylines by rememberUpdatedState(walkPolylines)
    val latestSalesPoints by rememberUpdatedState(salesPoints)
    val latestSelectedSalesPointId by rememberUpdatedState(selectedSalesPointId)
    val latestSalesPointWalkPolyline by rememberUpdatedState(salesPointWalkPolyline)
    val latestLiveVehicles by rememberUpdatedState(liveVehicles)
    val latestRelevantTripIds by rememberUpdatedState(relevantTripIds)
    val latestFallbackFeedUpdatedMs by rememberUpdatedState(fallbackFeedUpdatedMs)
    val latestGetTripDelaySec by rememberUpdatedState(getTripDelaySec)
    val latestResolveVehicleTelemetry by rememberUpdatedState(resolveVehicleTelemetry)
    val latestShowLandmarks by rememberUpdatedState(showLandmarks)
    val latestIsDarkTheme by rememberUpdatedState(isDarkTheme)

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv ->
            if (lifecycleState.isDestroyed) return@AndroidView
            mv.getMapAsync { map ->
                if (lifecycleState.isDestroyed) return@getMapAsync
                if (mapInstance !== map) {
                    mapInstance = map
                }
                if (!clickListenerAttached) {
                    clickListenerAttached = true
                    val moveStartedListener = org.maplibre.android.maps.MapLibreMap.OnCameraMoveStartedListener { reason ->
                        mv.setMaximumFps(if (latestIsCovered) 30 else latestMaxFps)
                        if (reason == org.maplibre.android.maps.MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                            latestOnUserCameraGesture()
                        }
                    }
                    val idleListener = org.maplibre.android.maps.MapLibreMap.OnCameraIdleListener {
                        mv.setMaximumFps(30)
                        MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                    }
                    val clickListener = org.maplibre.android.maps.MapLibreMap.OnMapClickListener { latLng ->
                        val screenPt = map.projection.toScreenLocation(latLng)
                        val hitBox = RectF(
                            screenPt.x - hitRadiusPx,
                            screenPt.y - hitRadiusPx,
                            screenPt.x + hitRadiusPx,
                            screenPt.y + hitRadiusPx
                        )
                        val vehicleHit = map.queryRenderedFeatures(hitBox, LAYER_LIVE_VEHICLES).firstOrNull()
                        if (vehicleHit != null) {
                            val label = vehicleHit.getStringProperty("label") ?: "ZTM"
                            val isTram = vehicleHit.getBooleanProperty("isTram") ?: false
                            val delaySec = vehicleHit.getNumberProperty("delaySec")?.toInt() ?: 0
                            val updatedMs = vehicleHit.getNumberProperty("updatedMs")?.toLong()
                                ?: System.currentTimeMillis()
                            val colorHex = vehicleHit.getStringProperty("colorHex") ?: "#1B5E3C"
                            val rawVehNum = vehicleHit.getNumberProperty("vehicleNumber")?.toInt()
                            val vehicleNumber = rawVehNum?.takeIf { it >= 0 }
                            val equipmentMask = vehicleHit.getNumberProperty("equipmentMask")?.toInt()?.toShort()
                                ?: VehicleEquipmentMask.UNKNOWN
                            latestOnVehicleClicked(
                                SelectedVehiclePopup(
                                    label = label,
                                    isTram = isTram,
                                    delaySeconds = delaySec,
                                    lastUpdatedEpochMs = updatedMs,
                                    colorHex = colorHex,
                                    vehicleNumber = vehicleNumber,
                                    equipmentMask = equipmentMask
                                )
                            )
                            return@OnMapClickListener true
                        }
                        val salesHit = SalesPointsMapLayerHelper.pickNearestSalesPointHit(map, screenPt, hitBox)
                        val stopHit = map.queryRenderedFeatures(hitBox, LAYER_ROUTE_ENDPOINTS, LAYER_ROUTE_STOPS).firstOrNull()
                        val stopDistSq = (stopHit?.geometry() as? Point)?.let { pt ->
                            val sp = map.projection.toScreenLocation(LatLng(pt.latitude(), pt.longitude()))
                            val dx = sp.x - screenPt.x
                            val dy = sp.y - screenPt.y
                            dx * dx + dy * dy
                        } ?: Float.MAX_VALUE

                        if (salesHit != null && (stopHit == null || salesHit.second <= stopDistSq)) {
                            latestOnSalesPointClicked(salesHit.first)
                            return@OnMapClickListener true
                        }
                        if (stopHit != null) {
                            val stopName = stopHit.getStringProperty("name") ?: ""
                            if (stopName.isNotBlank()) {
                                latestOnStopClicked(
                                    SelectedStopPopup(
                                        stopName = stopName,
                                        timeText = stopHit.getStringProperty("time") ?: "",
                                        routeName = stopHit.getStringProperty("routeName") ?: "",
                                        zoneId = stopHit.getStringProperty("zone") ?: "A",
                                        isOnDemand = stopHit.getBooleanProperty("isOnDemand") ?: false,
                                        colorHex = stopHit.getStringProperty("color") ?: "#1B5E3C"
                                    )
                                )
                                return@OnMapClickListener true
                            }
                        }
                        latestOnVehicleClicked(null)
                        latestOnStopClicked(null)
                        latestOnSalesPointClicked(null)
                        false
                    }
                    listenerRefs.moveStarted = moveStartedListener
                    listenerRefs.idle = idleListener
                    listenerRefs.click = clickListener
                    map.addOnCameraMoveStartedListener(moveStartedListener)
                    map.addOnCameraIdleListener(idleListener)
                    map.addOnMapClickListener(clickListener)
                }

                val overlaySig = MapGeoJsonDeduplicator.rawLiveVehiclesSignature(
                    vehicles = liveVehicles.filter { v ->
                        val t = v.tripId
                        t != null && (t in relevantTripIds || t.substringAfter('_', "") in relevantTripIds)
                    },
                    isDarkTheme = isDarkTheme,
                    extraTag = "${journey.id}|${polylines.size}|${outsidePolylines.size}|${walkPolylines.size}|${salesPoints.size}|${selectedSalesPointId ?: -1}|${salesPointWalkPolyline.size}"
                )

                val currentStyle = map.style
                if (appliedStyleJson != styleKey) {
                    appliedStyleJson = styleKey
                    salesPointsCache.reset()
                    routeOverlayTracker.reset()
                    map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                        if (lifecycleState.isDestroyed) return@setStyle
                        if (latestShowLandmarks) {
                            OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, latestIsDarkTheme, density.density)
                        }
                        renderRouteOverlay(
                            style = loadedStyle,
                            isDarkTheme = latestIsDarkTheme,
                            journey = latestJourney,
                            polylines = latestPolylines,
                            outsidePolylines = latestOutsidePolylines,
                            walkPolylines = latestWalkPolylines,
                            salesPoints = latestSalesPoints,
                            selectedSalesPointId = latestSelectedSalesPointId,
                            salesPointWalkPolyline = latestSalesPointWalkPolyline,
                            salesPointsCache = salesPointsCache,
                            liveVehicles = latestLiveVehicles,
                            relevantTripIds = latestRelevantTripIds,
                            fallbackFeedUpdatedMs = latestFallbackFeedUpdatedMs,
                            getTripDelaySec = latestGetTripDelaySec,
                            resolveVehicleTelemetry = latestResolveVehicleTelemetry,
                            startPinLabel = startPinLabel,
                            metaPinLabel = metaPinLabel,
                            density = density.density
                        )
                        routeOverlayTracker.markApplied(overlaySig)
                        fitCameraToJourney(
                            map = map,
                            journey = latestJourney,
                            polylines = latestPolylines,
                            walkPolylines = latestWalkPolylines,
                            basePaddingPx = basePaddingPx,
                            rightPaddingPx = rightRailPaddingPx
                        )
                        MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                    }
                } else if (currentStyle != null && currentStyle.isFullyLoaded) {
                    val hasSource = currentStyle.getSource(SOURCE_LIVE_VEHICLES) != null
                    if (routeOverlayTracker.needsUpdate(overlaySig, hasSource)) {
                        renderRouteOverlay(
                            style = currentStyle,
                            isDarkTheme = isDarkTheme,
                            journey = journey,
                            polylines = polylines,
                            outsidePolylines = outsidePolylines,
                            walkPolylines = walkPolylines,
                            salesPoints = salesPoints,
                            selectedSalesPointId = selectedSalesPointId,
                            salesPointWalkPolyline = salesPointWalkPolyline,
                            salesPointsCache = salesPointsCache,
                            liveVehicles = liveVehicles,
                            relevantTripIds = relevantTripIds,
                            fallbackFeedUpdatedMs = fallbackFeedUpdatedMs,
                            getTripDelaySec = getTripDelaySec,
                            resolveVehicleTelemetry = resolveVehicleTelemetry,
                            startPinLabel = startPinLabel,
                            metaPinLabel = metaPinLabel,
                            density = density.density
                        )
                        routeOverlayTracker.markApplied(overlaySig)
                        MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                    }
                }
            }
        }
    )
}

private fun renderRouteOverlay(
    style: Style,
    isDarkTheme: Boolean,
    journey: TransitJourney,
    polylines: List<RouteShapePolyline>,
    outsidePolylines: List<RouteShapePolyline>,
    walkPolylines: List<List<Pair<Double, Double>>>,
    salesPoints: List<SalesPoint>,
    selectedSalesPointId: Int?,
    salesPointWalkPolyline: List<Pair<Double, Double>>,
    salesPointsCache: SalesPointsMapLayerHelper.OverlayCache,
    liveVehicles: List<LiveVehicle>,
    relevantTripIds: Set<String>,
    fallbackFeedUpdatedMs: Long,
    getTripDelaySec: (String?, String?) -> Int?,
    resolveVehicleTelemetry: (LiveVehicle, Boolean) -> VehicleTelemetry,
    startPinLabel: String = "Start",
    metaPinLabel: String = "Meta",
    density: Float = 2.5f
) {
    // 1. Полупрозрачные «хвосты» трассы вне активного участка (до посадки и после высадки)
    val outsideFeatures = outsidePolylines.mapNotNull { poly ->
        if (poly.coordinates.size < 2) return@mapNotNull null
        val points = poly.coordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        val themedHex = RouteLegColors.hexForLeg(
            transitLegIndex = poly.legIndex,
            isTram = poly.isTram,
            isRail = poly.isRail,
            isDarkTheme = isDarkTheme
        )
        Feature.fromGeometry(LineString.fromLngLats(points)).apply {
            addStringProperty("color", themedHex)
        }
    }
    val outsideCollection = FeatureCollection.fromFeatures(outsideFeatures)
    val existingOutsideSource = style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_OUTSIDE)
    if (existingOutsideSource != null) {
        existingOutsideSource.setGeoJson(outsideCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_OUTSIDE, outsideCollection))
        style.addLayer(
            LineLayer(LAYER_ROUTE_OUTSIDE, SOURCE_ROUTE_OUTSIDE).withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineOpacity(0.35f),
                PropertyFactory.lineWidth(4.0f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }

    // 2. Активные полилинии маршрута (от посадки до высадки — 100% непрозрачность + боковое смещение при наложении)
    val lineOffsetsDp = RouteLineOffsetCalculator.computeLineOffsetsDp(
        polylines = polylines.map { it.coordinates }
    )
    val lineFeatures = polylines.mapIndexedNotNull { polyIdx, poly ->
        if (poly.coordinates.size < 2) return@mapIndexedNotNull null
        val points = poly.coordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        val themedHex = RouteLegColors.hexForLeg(
            transitLegIndex = poly.legIndex,
            isTram = poly.isTram,
            isRail = poly.isRail,
            isDarkTheme = isDarkTheme
        )
        Feature.fromGeometry(LineString.fromLngLats(points)).apply {
            addStringProperty("color", themedHex)
            addNumberProperty("lineOffset", lineOffsetsDp.getOrElse(polyIdx) { 0f })
        }
    }
    val routeCollection = FeatureCollection.fromFeatures(lineFeatures)
    val existingRouteSource = style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_LINES)
    if (existingRouteSource != null) {
        existingRouteSource.setGeoJson(routeCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_LINES, routeCollection))
        style.addLayer(
            LineLayer(LAYER_ROUTE_LINES, SOURCE_ROUTE_LINES).withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineOpacity(1.0f),
                PropertyFactory.lineWidth(5.8f),
                PropertyFactory.lineOffset(Expression.get("lineOffset")),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }

    // 3. Пеший путь до остановки / пересадки — пунктирной линией
    val walkFeatures = walkPolylines.mapNotNull { seg ->
        if (seg.size < 2) return@mapNotNull null
        val points = seg.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        Feature.fromGeometry(LineString.fromLngLats(points))
    }
    val walkCollection = FeatureCollection.fromFeatures(walkFeatures)
    val walkLineHex = if (isDarkTheme) "#D4DCE6" else "#4B5563"
    val existingWalkSource = style.getSourceAs<GeoJsonSource>(SOURCE_WALK_LINES)
    if (existingWalkSource != null) {
        existingWalkSource.setGeoJson(walkCollection)
        (style.getLayer(LAYER_WALK_LINES) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(walkLineHex)
        )
    } else {
        style.addSource(GeoJsonSource(SOURCE_WALK_LINES, walkCollection))
        style.addLayer(
            LineLayer(LAYER_WALK_LINES, SOURCE_WALK_LINES).withProperties(
                PropertyFactory.lineColor(walkLineHex),
                PropertyFactory.lineWidth(4.0f),
                PropertyFactory.lineDasharray(arrayOf(1.5f, 2.0f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }

    // 3b. Короткий пешеходный пунктир от остановки до выбранного билетомата / пункта продаж
    val spWalkFeatures = if (salesPointWalkPolyline.size >= 2) {
        val pts = salesPointWalkPolyline.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        listOf(Feature.fromGeometry(LineString.fromLngLats(pts)))
    } else {
        emptyList()
    }
    val spWalkCollection = FeatureCollection.fromFeatures(spWalkFeatures)
    val spWalkHex = if (isDarkTheme) "#34D399" else "#15803D"
    val existingSpWalkSource = style.getSourceAs<GeoJsonSource>(SOURCE_SALES_POINT_WALK)
    if (existingSpWalkSource != null) {
        existingSpWalkSource.setGeoJson(spWalkCollection)
        (style.getLayer(LAYER_SALES_POINT_WALK) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(spWalkHex)
        )
    } else {
        style.addSource(GeoJsonSource(SOURCE_SALES_POINT_WALK, spWalkCollection))
        style.addLayer(
            LineLayer(LAYER_SALES_POINT_WALK, SOURCE_SALES_POINT_WALK).withProperties(
                PropertyFactory.lineColor(spWalkHex),
                PropertyFactory.lineWidth(3.8f),
                PropertyFactory.lineDasharray(arrayOf(1.2f, 1.8f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }

    // 4. Точки остановок маршрута:
    // - конечные/пересадочные остановки (LAYER_ROUTE_ENDPOINTS) видны на любом зуме;
    // - промежуточные остановки (LAYER_ROUTE_STOPS) появляются только при приближении (minZoom = 13.2f),
    //   чтобы при отдалении не сливаться в сплошную гусеницу!
    val endpointStopFeatures = ArrayList<Feature>()
    val midStopFeatures = ArrayList<Feature>()
    journey.transitLegs.forEachIndexed { legIdx, leg ->
        val colorHex = RouteLegColors.hexForLeg(
            transitLegIndex = legIdx,
            shortName = leg.routeShortName,
            isTram = leg.isTram,
            isRail = leg.isRail,
            isDarkTheme = isDarkTheme
        )
        leg.stops.forEachIndexed { sIdx, stop ->
            val feat = Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                addStringProperty("color", colorHex)
                addStringProperty("name", stop.stopName)
                addStringProperty("time", TimeFormatUtils.formatClock(stop.effectiveTimeSec))
                addStringProperty("routeName", leg.routeShortName)
                addStringProperty("zone", stop.zoneId)
                addBooleanProperty("isOnDemand", stop.isOnDemand)
            }
            if (sIdx == 0 || sIdx == leg.stops.lastIndex) {
                endpointStopFeatures.add(feat)
            } else {
                midStopFeatures.add(feat)
            }
        }
    }
    val midStopCollection = FeatureCollection.fromFeatures(midStopFeatures)
    val existingStopSource = style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_STOPS)
    if (existingStopSource != null) {
        existingStopSource.setGeoJson(midStopCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_STOPS, midStopCollection))
        style.addLayer(
            CircleLayer(LAYER_ROUTE_STOPS, SOURCE_ROUTE_STOPS)
                .withProperties(
                    PropertyFactory.circleRadius(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(11.5, 2.4f),
                            Expression.stop(13.2, 3.8f),
                            Expression.stop(15.0, 5.0f),
                            Expression.stop(17.0, 6.2f)
                        )
                    ),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor(Expression.get("color")),
                    PropertyFactory.circleStrokeWidth(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(11.5, 1.4f),
                            Expression.stop(14.5, 2.4f),
                            Expression.stop(17.0, 2.8f)
                        )
                    )
                ).apply { minZoom = 11.5f }
        )
    }
    val endpointCollection = FeatureCollection.fromFeatures(endpointStopFeatures)
    val existingEndpointSource = style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_ENDPOINTS)
    if (existingEndpointSource != null) {
        existingEndpointSource.setGeoJson(endpointCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_ENDPOINTS, endpointCollection))
        style.addLayer(
            CircleLayer(LAYER_ROUTE_ENDPOINTS, SOURCE_ROUTE_ENDPOINTS).withProperties(
                PropertyFactory.circleRadius(6.5f),
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleStrokeColor(Expression.get("color")),
                PropertyFactory.circleStrokeWidth(3.2f)
            )
        )
    }

    // 4b. Чёткие пины Start (зелёный) и Meta (янтарный/золотой) на концах построенного маршрута
    val startPoint: Pair<Double, Double>? = when (val first = journey.legs.firstOrNull()) {
        is JourneyLeg.WalkLeg -> first.fromLat to first.fromLon
        is JourneyLeg.TransitLeg -> first.boardingStop.latitude to first.boardingStop.longitude
        null -> null
    }
    val metaPoint: Pair<Double, Double>? = when (val last = journey.legs.lastOrNull()) {
        is JourneyLeg.WalkLeg -> last.toLat to last.toLon
        is JourneyLeg.TransitLeg -> last.alightingStop.latitude to last.alightingStop.longitude
        null -> null
    }
    val startMetaFeatures = ArrayList<Feature>(2)
    val startPinIconId = "route_pin_start_${if (isDarkTheme) "d" else "l"}_$startPinLabel"
    val metaPinIconId = "route_pin_meta_${if (isDarkTheme) "d" else "l"}_$metaPinLabel"
    if (startPoint != null) {
        if (style.getImage(startPinIconId) == null) {
            style.addImage(
                startPinIconId,
                createRouteEndpointPinBitmap(
                    label = startPinLabel,
                    isStart = true,
                    isDarkTheme = isDarkTheme,
                    density = density
                )
            )
        }
        startMetaFeatures.add(
            Feature.fromGeometry(Point.fromLngLat(startPoint.second, startPoint.first)).apply {
                addStringProperty("icon", startPinIconId)
            }
        )
    }
    if (metaPoint != null) {
        if (style.getImage(metaPinIconId) == null) {
            style.addImage(
                metaPinIconId,
                createRouteEndpointPinBitmap(
                    label = metaPinLabel,
                    isStart = false,
                    isDarkTheme = isDarkTheme,
                    density = density
                )
            )
        }
        startMetaFeatures.add(
            Feature.fromGeometry(Point.fromLngLat(metaPoint.second, metaPoint.first)).apply {
                addStringProperty("icon", metaPinIconId)
            }
        )
    }
    val startMetaCollection = FeatureCollection.fromFeatures(startMetaFeatures)
    val existingStartMetaSource = style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_START_META)
    if (existingStartMetaSource != null) {
        existingStartMetaSource.setGeoJson(startMetaCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_START_META, startMetaCollection))
        style.addLayer(
            SymbolLayer(LAYER_ROUTE_START_META, SOURCE_ROUTE_START_META).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconOffset(arrayOf(0f, -2f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    // 5. Живые маркеры транспорта (автобусы и трамваи) — СТРОГО по точному совпадению gtfsTripId:
    // Никакого fallback по route_short_name: если по trip_id позиции нет, или вагон едет во встречном
    // направлении / уже проехал остановку посадки пользователя, чужой маркер на карте не рисуем.
    val matchedPairs = ArrayList<Pair<LiveVehicle, Pair<Int, JourneyLeg.TransitLeg>>>()
    val usedVehicleIds = HashSet<String>()
    if (!journey.isFutureDay) journey.transitLegs.forEachIndexed { idx, leg ->
        val matched = DepartureStatusResolver.findVehicleForRouteMap(
            leg = leg,
            vehicles = liveVehicles,
            excludeVehicleIds = usedVehicleIds
        )
        if (matched != null) {
            usedVehicleIds.add(matched.vehicleId)
            matchedPairs.add(matched to (idx to leg))
        }
    }

    val nowMs = System.currentTimeMillis()
    val vehicleArrowFeatures = ArrayList<Feature>(matchedPairs.size)
    val vehicleFeatures = matchedPairs.map { (v, legPair) ->
        val (legIdx, leg) = legPair
        val label = leg.routeShortName
        val isTram = leg.isTram
        val colorHex = RouteLegColors.hexForLeg(
            transitLegIndex = legIdx,
            shortName = leg.routeShortName,
            isTram = leg.isTram,
            isRail = leg.isRail,
            isDarkTheme = isDarkTheme
        )
        val delaySec = getTripDelaySec(v.tripId, leg.boardingStop.stopId)
            ?: getTripDelaySec(leg.tripId, leg.boardingStop.stopId)
            ?: leg.delaySeconds
        val updatedMs = v.timestampEpochSec?.takeIf { it > 0L }?.let { it * 1_000L } ?: fallbackFeedUpdatedMs
        val ageMs = if (updatedMs > 0L) (nowMs - updatedMs).coerceAtLeast(0L) else 0L
        val alpha = if (ageMs > VehicleTelemetryEngine.STALE_TELEMETRY_MS) {
            VehicleTelemetryEngine.STALE_VEHICLE_ALPHA
        } else {
            1.0f
        }

        val legShape = polylines.firstOrNull { it.legIndex == legIdx }?.coordinates
            ?.takeIf { it.size >= 2 }
            ?: outsidePolylines.firstOrNull { it.legIndex == legIdx }?.coordinates
                ?.takeIf { it.size >= 2 }
            ?: leg.stops.map { it.latitude to it.longitude }
        val projected = if (legShape.size >= 2) {
            val cumDist = VirtualRiderTracker.buildCumulativeDistances(legShape)
            VehicleTelemetryEngine.projectOntoShapeConstrained(
                polyline = legShape,
                cumDist = cumDist,
                lat = v.latitude,
                lon = v.longitude,
                bearingDeg = v.bearing
            )
        } else {
            null
        }
        val snappedLat = if (projected != null && projected.distMeters <= 80.0) projected.lat else v.latitude
        val snappedLon = if (projected != null && projected.distMeters <= 80.0) projected.lon else v.longitude
        val resolvedBearing = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = v.bearing,
            hasExplicitBearing = v.bearing != null,
            speedMps = v.speedMps,
            currentLat = snappedLat,
            currentLon = snappedLon,
            shapePoints = legShape
        )

        if (resolvedBearing != null) {
            val arrowId = "rd_veh_arr_${colorHex.removePrefix("#")}"
            if (style.getImage(arrowId) == null) {
                style.addImage(
                    arrowId,
                    createRouteVehicleDirectionPointerBitmap(colorHex = colorHex, density = density)
                )
            }
            vehicleArrowFeatures.add(
                Feature.fromGeometry(Point.fromLngLat(snappedLon, snappedLat)).apply {
                    addStringProperty("arrowIcon", arrowId)
                    addNumberProperty("bearing", resolvedBearing)
                    addNumberProperty("alpha", alpha)
                }
            )
        }

        val iconId = "veh_circle_v2_${if (leg.isRail) "r" else if (isTram) "t" else "b"}_${colorHex.removePrefix("#")}_$label"
        if (style.getImage(iconId) == null) {
            style.addImage(
                iconId,
                createVehicleCircleBitmap(
                    label = label,
                    isTram = isTram,
                    isRail = leg.isRail,
                    colorHex = colorHex,
                    density = density
                )
            )
        }
        val telemetry = resolveVehicleTelemetry(v, isTram)
        Feature.fromGeometry(Point.fromLngLat(snappedLon, snappedLat)).apply {
            addStringProperty("icon", iconId)
            addStringProperty("label", label)
            addBooleanProperty("isTram", isTram)
            addNumberProperty("delaySec", delaySec)
            addNumberProperty("updatedMs", updatedMs)
            addStringProperty("colorHex", colorHex)
            addNumberProperty("alpha", alpha)
            addNumberProperty("vehicleNumber", telemetry.vehicleNumber ?: -1)
            addNumberProperty("equipmentMask", telemetry.equipmentMask.toInt())
        }
    }
    val arrowCollection = FeatureCollection.fromFeatures(vehicleArrowFeatures)
    val existingArrowSource = style.getSourceAs<GeoJsonSource>(SOURCE_LIVE_VEHICLE_ARROWS)
    if (existingArrowSource != null) {
        existingArrowSource.setGeoJson(arrowCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_LIVE_VEHICLE_ARROWS, arrowCollection))
        style.addLayer(
            SymbolLayer(LAYER_LIVE_VEHICLE_ARROWS, SOURCE_LIVE_VEHICLE_ARROWS).withProperties(
                PropertyFactory.iconImage(Expression.get("arrowIcon")),
                PropertyFactory.iconRotate(Expression.get("bearing")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconOpacity(Expression.get("alpha")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    val vehicleCollection = FeatureCollection.fromFeatures(vehicleFeatures)
    val existingVehicleSource = style.getSourceAs<GeoJsonSource>(SOURCE_LIVE_VEHICLES)
    if (existingVehicleSource != null) {
        existingVehicleSource.setGeoJson(vehicleCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_LIVE_VEHICLES, vehicleCollection))
        style.addLayer(
            SymbolLayer(LAYER_LIVE_VEHICLES, SOURCE_LIVE_VEHICLES).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconOpacity(Expression.get("alpha")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    // 6. Слой билетоматов и пунктов продаж ZTM (появляется только при сильном приближении minZoom = 15.5f)
    SalesPointsMapLayerHelper.renderSalesPointsLayer(
        style = style,
        points = salesPoints,
        isDarkTheme = isDarkTheme,
        density = density,
        selectedPointId = selectedSalesPointId,
        cache = salesPointsCache,
        belowLayerId = LAYER_ROUTE_START_META
    )
}

/**
 * Генерирует круглый маркер транспорта со значком трамвая/автобуса (`Icons.Rounded`) и номером линии внутри кружка.
 */
private fun createVehicleCircleBitmap(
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
    val borderInt = if (isLightBg) android.graphics.Color.parseColor("#0B1215") else android.graphics.Color.WHITE

    // Цветной круг + контрастная обводка
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = parsedBg
        style = Paint.Style.FILL
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderInt
        style = Paint.Style.STROKE
        strokeWidth = 5f * scale
    }
    canvas.drawCircle(cx, cy, radius, bgPaint)
    canvas.drawCircle(cx, cy, radius, borderPaint)

    // Единая залитая скруглённая иконка транспорта (`Icons.Rounded.DirectionsBus` / `Tram` / `Train`)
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

    // Номер линии в нижней половине кружка
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        textSize = (if (label.length >= 3) 22f else 25f) * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(label, cx, size - 14.5f * scale, textPaint)

    return bitmap
}

/**
 * Генерирует компактный пин `Start` (изумрудно-зелёный) или `Meta` (тёплый янтарно-золотой)
 * с треугольным хвостиком-указателем внизу (`iconAnchor = BOTTOM`).
 */
private fun createRouteEndpointPinBitmap(
    label: String,
    isStart: Boolean,
    isDarkTheme: Boolean,
    density: Float = 2.5f
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.8f, 1.45f)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isStart) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#111827")
        textSize = 24f * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val textWidth = textPaint.measureText(label)
    val padH = 18f * scale
    val pillW = (textWidth + padH * 2f).coerceAtLeast(84f * scale)
    val pillH = 44f * scale
    val tailH = 14f * scale
    val strokeW = 3.5f * scale
    val margin = 4f * scale

    val width = (pillW + margin * 2f).toInt().coerceAtLeast(92)
    val height = (pillH + tailH + margin * 2f).toInt().coerceAtLeast(64)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val bgColor = when {
        isStart && isDarkTheme -> android.graphics.Color.parseColor("#10B981")
        isStart -> android.graphics.Color.parseColor("#15803D")
        isDarkTheme -> android.graphics.Color.parseColor("#F59E0B")
        else -> android.graphics.Color.parseColor("#D97706")
    }
    if (!isStart && !isDarkTheme) {
        textPaint.color = android.graphics.Color.WHITE
    }

    val left = (width - pillW) / 2f
    val top = margin
    val right = left + pillW
    val bottom = top + pillH
    val cornerR = pillH / 2f
    val cx = width / 2f
    val tipY = bottom + tailH

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bgColor
        style = Paint.Style.FILL
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = strokeW
        strokeJoin = Paint.Join.ROUND
    }

    // Треугольный хвостик пина
    val tailPath = Path().apply {
        moveTo(cx - 11f * scale, bottom - 4f * scale)
        lineTo(cx, tipY)
        lineTo(cx + 11f * scale, bottom - 4f * scale)
        close()
    }
    canvas.drawPath(tailPath, borderPaint)
    canvas.drawPath(tailPath, bgPaint)

    // Капсула пина
    val pillRect = RectF(left, top, right, bottom)
    canvas.drawRoundRect(pillRect, cornerR, cornerR, bgPaint)
    canvas.drawRoundRect(pillRect, cornerR, cornerR, borderPaint)
    // Перекрываем шов между капсулой и хвостиком
    canvas.drawRect(cx - 8f * scale, bottom - strokeW, cx + 8f * scale, bottom + 1.5f * scale, bgPaint)

    val fm = textPaint.fontMetrics
    val textY = top + pillH / 2f - (fm.ascent + fm.descent) / 2f
    canvas.drawText(label, cx, textY, textPaint)
    return bitmap
}

/**
 * Направленный указатель по контуру маркера транспорта на экране деталей маршрута (0° = север).
 */
private fun createRouteVehicleDirectionPointerBitmap(
    colorHex: String,
    density: Float = 2.5f
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
    val badgeRadius = (88f * scale) / 2f - 5f * scale
    val arrowHeight = 19f * scale
    val arrowHalfWidth = 12.5f * scale
    val canvasSize = ((badgeRadius + arrowHeight + 6f * scale) * 2f).toInt().coerceAtLeast(96)
    val cx = canvasSize / 2f
    val cy = canvasSize / 2f

    val bitmap = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val parsedBg = android.graphics.Color.parseColor(colorHex)
    val r = android.graphics.Color.red(parsedBg) / 255f
    val g = android.graphics.Color.green(parsedBg) / 255f
    val b = android.graphics.Color.blue(parsedBg) / 255f
    val isLightBg = (0.299f * r + 0.587f * g + 0.114f * b) > 0.52f
    val strokeInt = if (isLightBg) android.graphics.Color.parseColor("#0B1215") else android.graphics.Color.WHITE

    val tipY = cy - badgeRadius - arrowHeight + 3f * scale
    val baseY = cy - badgeRadius + 4f * scale
    val path = Path().apply {
        moveTo(cx, tipY)
        lineTo(cx + arrowHalfWidth, baseY)
        lineTo(cx - arrowHalfWidth, baseY)
        close()
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = parsedBg
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = strokeInt
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * scale
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(path, fillPaint)
    canvas.drawPath(path, strokePaint)
    return bitmap
}

private fun fitCameraToJourney(
    map: org.maplibre.android.maps.MapLibreMap,
    journey: TransitJourney,
    polylines: List<RouteShapePolyline>,
    walkPolylines: List<List<Pair<Double, Double>>>,
    basePaddingPx: Int = 64,
    rightPaddingPx: Int = 64,
    animated: Boolean = false
) {
    val allPoints = buildList {
        polylines.forEach { poly ->
            poly.coordinates.forEach { (lat, lon) -> add(LatLng(lat, lon)) }
        }
        walkPolylines.forEach { seg ->
            seg.forEach { (lat, lon) -> add(LatLng(lat, lon)) }
        }
        if (isEmpty()) {
            journey.transitLegs.forEach { leg ->
                leg.stops.forEach { s -> add(LatLng(s.latitude, s.longitude)) }
            }
        }
    }

    if (allPoints.size >= 2) {
        val builder = LatLngBounds.Builder()
        allPoints.forEach { builder.include(it) }
        val update = CameraUpdateFactory.newLatLngBounds(
            builder.build(),
            basePaddingPx,
            basePaddingPx,
            rightPaddingPx,
            basePaddingPx
        )
        runCatching {
            if (animated) map.animateCamera(update, 550) else map.moveCamera(update)
        }
    } else {
        val center = allPoints.firstOrNull()
            ?: LatLng(AppConfig.POZNAN_CENTER_LAT, AppConfig.POZNAN_CENTER_LON)
        val camPos = CameraPosition.Builder().target(center).zoom(13.0).build()
        if (animated) {
            map.easeCamera(CameraUpdateFactory.newCameraPosition(camPos), 550)
        } else {
            map.cameraPosition = camPos
        }
    }
}

private fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLon = Math.toRadians(lon2 - lon1)
    val y = kotlin.math.sin(dLon) * kotlin.math.cos(phi2)
    val x = kotlin.math.cos(phi1) * kotlin.math.sin(phi2) -
        kotlin.math.sin(phi1) * kotlin.math.cos(phi2) * kotlin.math.cos(dLon)
    return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
}

private fun angularDiffDegrees(a: Double, b: Double): Double {
    val diff = kotlin.math.abs(a - b) % 360.0
    return if (diff > 180.0) 360.0 - diff else diff
}

private const val SOURCE_ROUTE_OUTSIDE = "offdojade-route-outside-source"
private const val LAYER_ROUTE_OUTSIDE = "offdojade-route-outside-layer"
private const val SOURCE_ROUTE_LINES = "offdojade-route-lines-source"
private const val LAYER_ROUTE_LINES = "offdojade-route-lines-layer"
private const val SOURCE_WALK_LINES = "offdojade-walk-lines-source"
private const val LAYER_WALK_LINES = "offdojade-walk-lines-layer"
private const val SOURCE_SALES_POINT_WALK = "offdojade-sales-point-walk-source"
private const val LAYER_SALES_POINT_WALK = "offdojade-sales-point-walk-layer"
private const val SOURCE_ROUTE_STOPS = "offdojade-route-stops-source"
private const val LAYER_ROUTE_STOPS = "offdojade-route-stops-layer"
private const val SOURCE_ROUTE_ENDPOINTS = "offdojade-route-endpoints-source"
private const val LAYER_ROUTE_ENDPOINTS = "offdojade-route-endpoints-layer"
private const val SOURCE_ROUTE_START_META = "offdojade-route-start-meta-source"
private const val LAYER_ROUTE_START_META = "offdojade-route-start-meta-layer"
private const val SOURCE_LIVE_VEHICLE_ARROWS = "offdojade-live-vehicle-arrows-source"
private const val LAYER_LIVE_VEHICLE_ARROWS = "offdojade-live-vehicle-arrows-layer"
private const val SOURCE_LIVE_VEHICLES = "offdojade-live-vehicles-source"
private const val LAYER_LIVE_VEHICLES = "offdojade-live-vehicles-layer"
