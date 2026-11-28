package pl.poznan.offdojade.ui.details

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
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
import pl.poznan.offdojade.config.AppConfig
import pl.poznan.offdojade.data.notifications.OffDojadeNotifications
import pl.poznan.offdojade.data.notifications.TripTrackingService
import pl.poznan.offdojade.data.realtime.DepartureStatus
import pl.poznan.offdojade.data.realtime.DepartureStatusResolver
import pl.poznan.offdojade.data.realtime.LiveVehicle
import pl.poznan.offdojade.data.realtime.RealtimeStatus
import pl.poznan.offdojade.domain.model.JourneyLeg
import pl.poznan.offdojade.domain.model.TransitJourney
import pl.poznan.offdojade.domain.model.TransportMode
import pl.poznan.offdojade.data.gtfs.GeoUtils
import pl.poznan.offdojade.domain.routing.RaptorData
import pl.poznan.offdojade.domain.routing.TransitLegInsight
import pl.poznan.offdojade.ui.components.AnimatedLiveSignal
import pl.poznan.offdojade.ui.components.LocalMapMaxFps
import pl.poznan.offdojade.ui.components.LocalShowMapLandmarks
import pl.poznan.offdojade.ui.components.OfflineMapStyleHelper
import pl.poznan.offdojade.ui.components.TicketRecommendationCard
import pl.poznan.offdojade.ui.components.TimeFormatUtils
import pl.poznan.offdojade.ui.localization.LocalStrings
import pl.poznan.offdojade.ui.theme.DelayAmber
import pl.poznan.offdojade.ui.theme.DelayRed
import pl.poznan.offdojade.ui.theme.LiveGreen
import pl.poznan.offdojade.ui.theme.NightBusOnWhite
import pl.poznan.offdojade.ui.theme.NightBusWhite
import pl.poznan.offdojade.ui.theme.OfflineGray
import java.io.File
import java.time.LocalTime
import java.time.ZoneId

private data class SelectedVehiclePopup(
    val label: String,
    val isTram: Boolean,
    val delaySeconds: Int,
    val lastUpdatedEpochMs: Long,
    val colorHex: String
)

private data class SelectedStopPopup(
    val stopName: String,
    val timeText: String,
    val routeName: String,
    val zoneId: String,
    val isOnDemand: Boolean,
    val colorHex: String
)

private sealed interface TimelineDisplayItem {
    data class WalkOrWait(
        val walkLeg: JourneyLeg.WalkLeg?,
        val walkSeconds: Int,
        val waitSeconds: Int,
        val isPlatformChange: Boolean = false,
        val nextPlatformCode: String = ""
    ) : TimelineDisplayItem

    data class Transit(
        val leg: JourneyLeg.TransitLeg,
        val legIndex: Int,
        val accentColor: Color
    ) : TimelineDisplayItem
}

private fun parseHexColor(hex: String): Color =
    Color(android.graphics.Color.parseColor(hex))

private fun buildTimelineItems(
    journey: TransitJourney,
    isDarkTheme: Boolean
): List<TimelineDisplayItem> {
    val result = ArrayList<TimelineDisplayItem>(journey.legs.size + 2)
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
                result.add(
                    TimelineDisplayItem.WalkOrWait(
                        walkLeg = leg,
                        walkSeconds = realWalkSec,
                        waitSeconds = waitSec,
                        isPlatformChange = isPlatformChange,
                        nextPlatformCode = nextTransit?.boardingStop?.platformCode.orEmpty()
                    )
                )
            }

            is JourneyLeg.TransitLeg -> {
                val prevTransit = journey.legs.getOrNull(i - 1) as? JourneyLeg.TransitLeg
                if (prevTransit != null) {
                    // Пересадка на той же остановке — точная разница отображаемых минут
                    val totalDisplayedMins =
                        ((leg.startTimeSec / 60) - (prevTransit.endTimeSec / 60)).coerceAtLeast(0)
                    result.add(
                        TimelineDisplayItem.WalkOrWait(
                            walkLeg = null,
                            walkSeconds = 0,
                            waitSeconds = totalDisplayedMins * 60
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
                result.add(TimelineDisplayItem.Transit(leg = leg, legIndex = transitIdx, accentColor = color))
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
    viewModel: RouteDetailsViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveVehicles by viewModel.liveVehicles.collectAsStateWithLifecycle()
    val realtimeStatus by viewModel.realtimeStatus.collectAsStateWithLifecycle()
    val lastUpdatedTimestamp by viewModel.lastUpdatedTimestamp.collectAsStateWithLifecycle()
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
    var nowSec by remember {
        mutableIntStateOf(LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay())
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowSec = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
        }
    }

    // Панель таймлайна справа: true = раскрыта (~90%), false = свёрнута (~88dp, открыта карта)
    var isPanelExpanded by remember { mutableStateOf(true) }
    var selectedVehicle by remember { mutableStateOf<SelectedVehiclePopup?>(null) }
    var selectedStop by remember { mutableStateOf<SelectedStopPopup?>(null) }

    val fallbackFeedUpdatedMs = lastUpdatedTimestamp.takeIf { it > 0L }
        ?: (realtimeStatus as? RealtimeStatus.Live)?.lastUpdatedEpochMs
        ?: System.currentTimeMillis()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (journey != null) {
                            val isTrackingThis = trackedJourneyId == journey.id
                            IconButton(
                                onClick = {
                                    if (isTrackingThis) {
                                        TripTrackingService.stop(context)
                                    } else if (
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        !OffDojadeNotifications.canPostNotifications(context)
                                    ) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        TripTrackingService.start(context)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isTrackingThis) {
                                        Icons.Default.NotificationsActive
                                    } else {
                                        Icons.Default.NotificationsNone
                                    },
                                    contentDescription = s.mapAndDetailsTitle,
                                    tint = if (isTrackingThis) {
                                        LiveGreen
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                            IconButton(onClick = { isPanelExpanded = !isPanelExpanded }) {
                                Icon(
                                    imageVector = if (isPanelExpanded) Icons.Default.ChevronRight else Icons.Default.ChevronLeft,
                                    contentDescription = if (isPanelExpanded) s.close else s.mapAndDetailsTitle
                                )
                            }
                        }
                    }
                )

                if (journey != null) {
                    JourneyHeaderSummary(
                        journey = journey,
                        referenceNowSec = nowSec,
                        liveVehicles = liveVehicles,
                        getTripDelaySec = { tripId, stopId ->
                            @Suppress("UNUSED_EXPRESSION")
                            lastUpdatedTimestamp
                            viewModel.getTripDelaySeconds(tripId, stopId)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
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
                Text(s.selectRouteFromList)
            }
            return@Scaffold
        }

        val isDarkMap = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val timelineItems = remember(journey, isDarkMap) { buildTimelineItems(journey, isDarkMap) }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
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

            // 1. Полноэкранная карта MapLibre на заднем плане (адаптируется под светлую/тёмную тему)
            OfflineRouteMapView(
                localMapFile = state.localMapFile,
                isDarkTheme = isDarkMap,
                isCoveredByPanel = isPanelExpanded,
                journey = journey,
                polylines = state.polylines,
                outsidePolylines = state.outsidePolylines,
                walkPolylines = state.walkPolylines,
                liveVehicles = liveVehicles,
                fallbackFeedUpdatedMs = fallbackFeedUpdatedMs,
                getTripDelaySec = { tripId, stopId -> viewModel.getTripDelaySeconds(tripId, stopId) },
                onVehicleClicked = { popup ->
                    selectedVehicle = popup
                    if (popup != null) selectedStop = null
                },
                onStopClicked = { stopPopup ->
                    selectedStop = stopPopup
                    if (stopPopup != null) selectedVehicle = null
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
                // Бейдж карты в левом верхнем углу, когда карта открыта
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                ) {
                    Text(
                        text = if (state.localMapFile != null) s.pmTilesOffline else s.baseMap,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                // Всплывающая карточка при нажатии на кружок автобуса/трамвая на карте
                AnimatedVisibility(
                    visible = selectedVehicle != null,
                    enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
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
            }

            // 2. Выдвижная правая панель таймлайна (без перелома текста при открытии/закрытии)
            val density = LocalDensity.current
            val panelSwipeThresholdPx = remember(density) { with(density) { 28.dp.toPx() } }
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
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
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 10.dp,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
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
                            ExpandedTimelinePanel(
                                journey = journey,
                                items = timelineItems,
                                legInsights = state.legInsights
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
                                onExpand = { isPanelExpanded = true }
                            )
                        }
                    }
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
    var nowMs by remember(popup.lastUpdatedEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(popup.lastUpdatedEpochMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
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
    val (scheduleStatusText, statusColor) = when {
        delayMin >= 1 -> s.vehicleLateBy(delayMin) to DelayRed
        delayMin <= -1 -> s.vehicleEarlyBy(-delayMin) to MaterialTheme.colorScheme.tertiary
        else -> s.vehicleOnSchedule to LiveGreen
    }

    val accent = parseHexColor(popup.colorHex)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                    imageVector = if (popup.isTram) Icons.Default.Tram else Icons.Default.DirectionsBus,
                    contentDescription = null,
                    tint = if (accent.luminance() > 0.42f) Color(0xFF0B1215) else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${if (popup.isTram) s.modeTram else s.modeBus} ${popup.label}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyHeaderSummary(
    journey: TransitJourney,
    referenceNowSec: Int,
    liveVehicles: List<LiveVehicle> = emptyList(),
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
    val busDepSec = resolvedDep?.predictedDepartureSec ?: journey.transitDepartureTimeSec
    val delayDeltaFromSnapshot = if (firstTransit != null && resolvedDep != null) {
        resolvedDep.liveDelaySec - firstTransit.delaySeconds
    } else {
        0
    }
    val predictedArrSec = journey.arrivalTimeSec + delayDeltaFromSnapshot
    val liveDelayMins = (resolvedDep?.liveDelaySec ?: 0) / 60

    val depStatus = resolvedDep?.status ?: run {
        val d = busDepSec - referenceNowSec
        if (d < 0) DepartureStatus.Departed(((-d) + 30) / 60) else DepartureStatus.Upcoming(d / 60)
    }
    val isDeparted = depStatus is DepartureStatus.Departed
    val isApproaching = depStatus is DepartureStatus.Approaching
    val deltaMins = when (depStatus) {
        is DepartureStatus.Upcoming -> depStatus.minutesUntilDeparture
        DepartureStatus.Approaching -> 0
        is DepartureStatus.Departed -> depStatus.minutesAgo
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
                    AnimatedLiveSignal(isDelayed = isDelayed)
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
                            shape = RoundedCornerShape(7.dp),
                            color = if (isNightLine) NightBusWhite else legColor.copy(alpha = if (isDarkTheme) 0.22f else 0.14f),
                            border = BorderStroke(1.3.dp, if (isNightLine) NightBusWhite else legColor)
                        ) {
                            Text(
                                text = leg.routeShortName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isNightLine) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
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
                SmallTimePill(
                    text = TimeFormatUtils.formatClock(busDepSec),
                    bgColor = MaterialTheme.colorScheme.primaryContainer,
                    textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (liveDelayMins >= 1) {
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
            }
        }
    }
}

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
        val dotRadius = 1.6.dp.toPx()
        val step = 5.5.dp.toPx()
        val cx = size.width / 2f
        var y = dotRadius + 1.5.dp.toPx()
        while (y <= size.height - dotRadius - 1.5.dp.toPx()) {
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
    legInsights: Map<String, TransitLegInsight>
) {
    val expandedLegs = remember { mutableStateMapOf<Int, Boolean>() }

    val totalTransitLegs = journey.transitLegs.size

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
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
                        items.getOrNull(index + 1) is TimelineDisplayItem.Transit
                )
                is TimelineDisplayItem.Transit -> JakdojadeTransitLegBlock(
                    leg = item.leg,
                    accent = item.accentColor,
                    insight = legInsights[item.leg.tripId],
                    expanded = expandedLegs[index] == true,
                    onToggleExpand = { expandedLegs[index] = !(expandedLegs[index] == true) },
                    nextWalkOrWait = nextWalk,
                    isFirstTransitLeg = item.legIndex == 0,
                    isLastTransitLeg = item.legIndex == totalTransitLegs - 1
                )
            }
        }

        if (!journey.ticketRecommendation.hasNonZtmPksLeg) {
            item(key = "ticket_card") {
                Spacer(Modifier.height(14.dp))
                TicketRecommendationCard(ticket = journey.ticketRecommendation)
            }
        }
    }
}

@Composable
private fun CollapsedTimelineRail(
    items: List<TimelineDisplayItem>,
    onExpand: () -> Unit
) {
    val s = LocalStrings.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onExpand),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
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
                    val walkTint = MaterialTheme.colorScheme.tertiary
                    val dotColor = if (needsWalk) {
                        walkTint.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (index > 0) {
                            VerticalDottedLine(color = dotColor, height = 14.dp)
                        }
                        Icon(
                            imageVector = if (needsWalk) Icons.AutoMirrored.Filled.DirectionsWalk else Icons.Default.Schedule,
                            contentDescription = null,
                            tint = if (needsWalk) walkTint else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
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
                            VerticalDottedLine(color = dotColor, height = 14.dp)
                        }
                    }
                }

                is TimelineDisplayItem.Transit -> {
                    val leg = item.leg
                    val accent = item.accentColor
                    val hasTimeShift = kotlin.math.abs(leg.delaySeconds) >= 60
                    val shiftColor = if (leg.delaySeconds >= 60) DelayRed else MaterialTheme.colorScheme.tertiary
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
                            strikethrough = hasTimeShift
                        )
                        if (hasTimeShift) {
                            Text(
                                text = TimeFormatUtils.formatClock(leg.boardingStop.effectiveTimeSec),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = shiftColor
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    leg.isRail -> Icons.Default.Train
                                    leg.isTram -> Icons.Default.Tram
                                    else -> Icons.Default.DirectionsBus
                                },
                                contentDescription = null,
                                tint = if (accent.luminance() > 0.42f) Color(0xFF0B1215) else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(54.dp)
                                .background(accent)
                        )

                        SmallTimePill(
                            text = TimeFormatUtils.formatClock(leg.alightingStop.scheduledTimeSec),
                            bgColor = if (isLastLeg) MaterialTheme.colorScheme.tertiaryContainer else neutralBg,
                            textColor = if (isLastLeg) MaterialTheme.colorScheme.onTertiaryContainer else neutralFg,
                            borderColor = if (isLastLeg) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f) else neutralBorder,
                            strikethrough = hasTimeShift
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
    isBetweenTransitLegs: Boolean
) {
    val s = LocalStrings.current
    val walkLeg = item.walkLeg
    val walkDistMeters = walkLeg?.distanceMeters ?: 0
    val needsWalk = walkLeg != null && walkDistMeters > 15
    val walkMins = if (needsWalk) ((item.walkSeconds + 30) / 60).coerceAtLeast(1) else 0
    val waitMins = (item.waitSeconds + 30) / 60

    val walkTint = MaterialTheme.colorScheme.tertiary
    val dotColor = if (needsWalk) {
        walkTint.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    if (isBetweenTransitLegs) {
        // Новый структурированный блок пересадки: тонкие разделители сверху/снизу + 2 строки с выравниванием минут справа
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
        val isTightTransfer = waitMins <= 2

        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 0.8.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.width(74.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (hasPrev) {
                        VerticalDottedLine(color = dotColor, height = 10.dp)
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
                    if (hasNext) {
                        VerticalDottedLine(color = dotColor, height = 10.dp)
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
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

                    // Компактная плашка предупреждения при короткой пересадке (waitMinutes <= 2)
                    if (isTightTransfer) {
                        val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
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
            }
            HorizontalDivider(
                thickness = 0.8.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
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
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.width(74.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (hasPrev) {
                VerticalDottedLine(
                    color = dotColor,
                    height = 14.dp
                )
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
            if (hasNext) {
                VerticalDottedLine(
                    color = dotColor,
                    height = 14.dp
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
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
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    nextWalkOrWait: TimelineDisplayItem.WalkOrWait? = null,
    isFirstTransitLeg: Boolean = true,
    isLastTransitLeg: Boolean = true
) {
    val s = LocalStrings.current
    val delayMins = leg.delaySeconds / 60
    val hasTimeShift = kotlin.math.abs(delayMins) >= 1
    val shiftColor = if (delayMins >= 1) DelayRed else MaterialTheme.colorScheme.tertiary
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val onTimeColor = if (isDark) LiveGreen else MaterialTheme.colorScheme.primary
    val (depStatusText, depStatusColor) = when {
        delayMins >= 1 -> s.departureDelayedBy(delayMins) to DelayRed
        delayMins <= -1 -> s.departureEarlyBy(-delayMins) to MaterialTheme.colorScheme.tertiary
        else -> s.departureOnSchedule to onTimeColor
    }

    val isLightAccent = accent.luminance() > 0.42f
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    text = depStatusText,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = depStatusColor
                )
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
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            leg.isRail -> Icons.Default.Train
                            leg.isTram -> Icons.Default.Tram
                            else -> Icons.Default.DirectionsBus
                        },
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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = if (isNightLine) NightBusWhite else accent.copy(alpha = if (isDark) 0.22f else 0.14f),
                            border = BorderStroke(1.2.dp, if (isNightLine) NightBusWhite else accent)
                        ) {
                            Text(
                                text = leg.routeShortName,
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isNightLine) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = "→ ${leg.headsign.ifBlank { s.onRoute }}",
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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

                // Примерная частота отправлений и альтернативные линии
                if (insight?.approxHeadwayMinutes != null) {
                    Text(
                        text = s.approxEveryMinutes(insight.approxHeadwayMinutes),
                        fontSize = 11.5.sp,
                        lineHeight = 14.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(18.dp)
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
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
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
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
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
                    .padding(bottom = if (nextWalkOrWait != null) 4.dp else 0.dp)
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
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

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f))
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
    liveVehicles: List<LiveVehicle>,
    fallbackFeedUpdatedMs: Long,
    getTripDelaySec: (String?, String?) -> Int?,
    onVehicleClicked: (SelectedVehiclePopup?) -> Unit,
    onStopClicked: (SelectedStopPopup?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnVehicleClicked by rememberUpdatedState(onVehicleClicked)
    val latestOnStopClicked by rememberUpdatedState(onStopClicked)
    val latestIsCovered by rememberUpdatedState(isCoveredByPanel)
    val maxMapFps = LocalMapMaxFps.current
    val latestMaxFps by rememberUpdatedState(maxMapFps)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(30)
        }
    }

    // При перекрытии карты панелью или включённом лимите 30 FPS ограничиваем рендер (энергосбережение GPU)
    LaunchedEffect(isCoveredByPanel, maxMapFps) {
        mapView.setMaximumFps(if (isCoveredByPanel) 30 else maxMapFps)
    }

    DisposableEffect(lifecycleOwner, mapView) {
        var destroyed = false
        fun destroyOnce() {
            if (!destroyed) {
                destroyed = true
                mapView.onPause()
                mapView.onStop()
                mapView.onDestroy()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (destroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> destroyOnce()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            destroyOnce()
        }
    }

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

    val relevantTripIds = remember(journey) {
        journey.transitLegs.map { it.tripId }.toSet()
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv ->
            mv.getMapAsync { map ->
                if (!clickListenerAttached) {
                    clickListenerAttached = true
                    map.addOnCameraMoveStartedListener {
                        mv.setMaximumFps(if (latestIsCovered) 30 else latestMaxFps)
                    }
                    map.addOnCameraIdleListener {
                        mv.setMaximumFps(30)
                    }
                    map.addOnMapClickListener { latLng ->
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
                            latestOnVehicleClicked(
                                SelectedVehiclePopup(
                                    label = label,
                                    isTram = isTram,
                                    delaySeconds = delaySec,
                                    lastUpdatedEpochMs = updatedMs,
                                    colorHex = colorHex
                                )
                            )
                            return@addOnMapClickListener true
                        }
                        val stopHit = map.queryRenderedFeatures(hitBox, LAYER_ROUTE_ENDPOINTS, LAYER_ROUTE_STOPS).firstOrNull()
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
                                return@addOnMapClickListener true
                            }
                        }
                        latestOnVehicleClicked(null)
                        latestOnStopClicked(null)
                        false
                    }
                }

                val currentStyle = map.style
                if (currentStyle == null || !currentStyle.isFullyLoaded || appliedStyleJson != styleKey) {
                    appliedStyleJson = styleKey
                    map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                        if (showLandmarks) {
                            OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, isDarkTheme, density.density)
                        }
                        renderRouteOverlay(
                            style = loadedStyle,
                            isDarkTheme = isDarkTheme,
                            journey = journey,
                            polylines = polylines,
                            outsidePolylines = outsidePolylines,
                            walkPolylines = walkPolylines,
                            liveVehicles = liveVehicles,
                            relevantTripIds = relevantTripIds,
                            fallbackFeedUpdatedMs = fallbackFeedUpdatedMs,
                            getTripDelaySec = getTripDelaySec,
                            density = density.density
                        )
                        fitCameraToJourney(
                            map = map,
                            journey = journey,
                            polylines = polylines,
                            walkPolylines = walkPolylines,
                            basePaddingPx = basePaddingPx,
                            rightPaddingPx = rightRailPaddingPx
                        )
                    }
                } else {
                    renderRouteOverlay(
                        style = currentStyle,
                        isDarkTheme = isDarkTheme,
                        journey = journey,
                        polylines = polylines,
                        outsidePolylines = outsidePolylines,
                        walkPolylines = walkPolylines,
                        liveVehicles = liveVehicles,
                        relevantTripIds = relevantTripIds,
                        fallbackFeedUpdatedMs = fallbackFeedUpdatedMs,
                        getTripDelaySec = getTripDelaySec,
                        density = density.density
                    )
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
    liveVehicles: List<LiveVehicle>,
    relevantTripIds: Set<String>,
    fallbackFeedUpdatedMs: Long,
    getTripDelaySec: (String?, String?) -> Int?,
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

    // 2. Активные полилинии маршрута (от посадки до высадки — 100% непрозрачность)
    val lineFeatures = polylines.mapNotNull { poly ->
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
    val walkLineHex = if (isDarkTheme) "#FBBF24" else "#D97706"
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
                    PropertyFactory.circleRadius(5.0f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor(Expression.get("color")),
                    PropertyFactory.circleStrokeWidth(2.5f)
                ).apply { minZoom = 13.2f }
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

    // 5. Живые маркеры транспорта (автобусы и трамваи) — СТРОГО по 1 конкретному транспорту на сегмент:
    // 1) Точное совпадение по trip_id;
    // 2) Совпадение по core trip_id (после `_`, на случай отличия префикса service_id);
    // 3) Если рейс едет сейчас / в ближайшие 25 мин — ОДИН ближайший транспорт этой линии,
    //    идущий в том же направлении (проверка азимута ±100°) в радиусе 2 км от остановки посадки.
    val nowSecOfDay = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
    val matchedPairs = ArrayList<Pair<LiveVehicle, Pair<Int, JourneyLeg.TransitLeg>>>()
    val usedVehicleIds = HashSet<String>()
    if (!journey.isFutureDay) journey.transitLegs.forEachIndexed { idx, leg ->
        val legCore = leg.tripId.substringAfter('_', "")
        val matched = liveVehicles.firstOrNull { it.tripId == leg.tripId && it.vehicleId !in usedVehicleIds }
            ?: (if (legCore.isNotEmpty()) {
                liveVehicles.firstOrNull {
                    it.vehicleId !in usedVehicleIds &&
                        it.tripId?.substringAfter('_', "") == legCore
                }
            } else {
                null
            })
            ?: run {
                val depDeltaSec = (leg.boardingStop.effectiveTimeSec % 86_400) - nowSecOfDay
                if (depDeltaSec !in -900..1_500) return@run null
                val lineNorm = leg.routeShortName.trim().uppercase()
                val nextStop = leg.stops.getOrNull(1) ?: leg.alightingStop
                val legBearingDeg = computeBearingDegrees(
                    leg.boardingStop.latitude, leg.boardingStop.longitude,
                    nextStop.latitude, nextStop.longitude
                )
                val sameLine = liveVehicles
                    .filter { v ->
                        v.vehicleId !in usedVehicleIds &&
                            (v.routeId?.trim()?.uppercase() == lineNorm ||
                                v.label.substringBefore('/').trim().uppercase() == lineNorm)
                    }
                    .map { v ->
                        val dist = GeoUtils.haversineMeters(
                            v.latitude, v.longitude,
                            leg.boardingStop.latitude, leg.boardingStop.longitude
                        )
                        val vBearing = v.bearing
                        val aligned = vBearing == null || vBearing <= 0f ||
                            angularDiffDegrees(vBearing.toDouble(), legBearingDeg) <= 100.0
                        Triple(v, dist, aligned)
                    }
                    .filter { (_, dist, aligned) -> dist <= 2_000.0 && aligned }
                    .minByOrNull { (_, dist, _) -> dist }
                sameLine?.first
            }

        if (matched != null) {
            usedVehicleIds.add(matched.vehicleId)
            matchedPairs.add(matched to (idx to leg))
        }
    }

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
        val updatedMs = fallbackFeedUpdatedMs

        val iconId = "veh_circle_${if (isTram) "t" else "b"}_${colorHex.removePrefix("#")}_$label"
        if (style.getImage(iconId) == null) {
            style.addImage(
                iconId,
                createVehicleCircleBitmap(
                    label = label,
                    isTram = isTram,
                    colorHex = colorHex,
                    density = density
                )
            )
        }
        Feature.fromGeometry(Point.fromLngLat(v.longitude, v.latitude)).apply {
            addStringProperty("icon", iconId)
            addStringProperty("label", label)
            addBooleanProperty("isTram", isTram)
            addNumberProperty("delaySec", delaySec)
            addNumberProperty("updatedMs", updatedMs)
            addStringProperty("colorHex", colorHex)
        }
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
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }
}

/**
 * Генерирует круглый маркер транспорта со значком трамвая/автобуса и номером линии внутри кружка.
 */
private fun createVehicleCircleBitmap(
    label: String,
    isTram: Boolean,
    colorHex: String,
    density: Float = 2.5f
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
    val size = (86f * scale).toInt().coerceAtLeast(64)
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

    // Тень + цветной круг + контрастная обводка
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

    // Значок трамвая / автобуса в верхней половине кружка
    val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * scale
    }
    val iconFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        style = Paint.Style.FILL
    }
    val ix = cx - 11f * scale
    val iy = 18f * scale
    val bodyRect = RectF(ix, iy, ix + 22f * scale, iy + 22f * scale)
    canvas.drawRoundRect(bodyRect, 3.5f * scale, 3.5f * scale, iconStroke)
    canvas.drawRect(ix + 3.5f * scale, iy + 3.5f * scale, ix + 18.5f * scale, iy + 12f * scale, iconFill)
    canvas.drawCircle(ix + 5.5f * scale, iy + 17f * scale, 1.8f * scale, iconFill)
    canvas.drawCircle(ix + 16.5f * scale, iy + 17f * scale, 1.8f * scale, iconFill)
    if (isTram) {
        canvas.drawLine(cx, iy, cx, iy - 5f * scale, iconStroke)
        canvas.drawLine(cx - 5f * scale, iy - 5f * scale, cx + 5f * scale, iy - 5f * scale, iconStroke)
    } else {
        canvas.drawCircle(ix + 5.5f * scale, iy + 24.5f * scale, 2f * scale, iconFill)
        canvas.drawCircle(ix + 16.5f * scale, iy + 24.5f * scale, 2f * scale, iconFill)
    }

    // Номер линии в нижней половине кружка
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        textSize = (if (label.length >= 3) 22f else 25f) * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(label, cx, size - 15f * scale, textPaint)

    return bitmap
}

private fun fitCameraToJourney(
    map: org.maplibre.android.maps.MapLibreMap,
    journey: TransitJourney,
    polylines: List<RouteShapePolyline>,
    walkPolylines: List<List<Pair<Double, Double>>>,
    basePaddingPx: Int = 64,
    rightPaddingPx: Int = 64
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
        runCatching {
            map.moveCamera(
                CameraUpdateFactory.newLatLngBounds(
                    builder.build(),
                    basePaddingPx,
                    basePaddingPx,
                    rightPaddingPx,
                    basePaddingPx
                )
            )
        }
    } else {
        val center = allPoints.firstOrNull()
            ?: LatLng(AppConfig.POZNAN_CENTER_LAT, AppConfig.POZNAN_CENTER_LON)
        map.cameraPosition = CameraPosition.Builder().target(center).zoom(13.0).build()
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
private const val SOURCE_ROUTE_STOPS = "offdojade-route-stops-source"
private const val LAYER_ROUTE_STOPS = "offdojade-route-stops-layer"
private const val SOURCE_ROUTE_ENDPOINTS = "offdojade-route-endpoints-source"
private const val LAYER_ROUTE_ENDPOINTS = "offdojade-route-endpoints-layer"
private const val SOURCE_LIVE_VEHICLES = "offdojade-live-vehicles-source"
private const val LAYER_LIVE_VEHICLES = "offdojade-live-vehicles-layer"
