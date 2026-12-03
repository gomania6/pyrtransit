package pl.poznan.pyrtransit.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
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
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.StrictLocationResult
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.PlatformLineDirection
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import pl.poznan.pyrtransit.domain.routing.TextSearchUtils
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.ui.components.LocalMapMaxFps
import pl.poznan.pyrtransit.ui.components.LocalShowMapLandmarks
import pl.poznan.pyrtransit.ui.components.OfflineMapStyleHelper
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import java.io.File
import java.util.UUID
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class TransferWalkPreview(
    val distanceMeters: Int,
    val walkDurationSec: Int,
    val polyline: List<Pair<Double, Double>>
)

class FavoriteTransfersViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val transitGraphRepository: TransitGraphRepository,
    private val pedestrianRouter: PedestrianRouter,
    private val mapDownloader: MapDownloader,
    private val locationProvider: LocationProvider
) : ViewModel() {

    val transfers: StateFlow<List<CustomTransfer>> = preferencesRepository.customTransfers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _platforms = MutableStateFlow<List<StopPlatformInfo>>(emptyList())
    val platforms: StateFlow<List<StopPlatformInfo>> = _platforms.asStateFlow()

    private val _isLoadingPlatforms = MutableStateFlow(false)
    val isLoadingPlatforms: StateFlow<Boolean> = _isLoadingPlatforms.asStateFlow()

    fun getLocalMapFile(): File? =
        mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }

    fun ensurePlatformsLoaded() {
        if (_platforms.value.isNotEmpty() || _isLoadingPlatforms.value) return
        viewModelScope.launch {
            _isLoadingPlatforms.value = true
            val loaded = runCatching { transitGraphRepository.getAllStopPlatforms() }
                .getOrDefault(emptyList())
            _platforms.value = loaded
            _isLoadingPlatforms.value = false
        }
    }

    suspend fun fetchCurrentGpsPair(): Pair<Double, Double>? {
        val loc = (locationProvider.getStrictCurrentLocation() as? StrictLocationResult.Success)?.location
        return loc?.let { it.latitude to it.longitude }
    }

    /**
     * Считает пешую дистанцию, трассу и время перехода между конкретными платформами
     * по `PedestrianGraph` (если доступен) или по координатам платформ
     * со скоростью `1.25 м/с` + `30 сек` буфера.
     */
    suspend fun computeWalkPreview(
        from: StopPlatformInfo,
        to: StopPlatformInfo
    ): TransferWalkPreview = withContext(Dispatchers.Default) {
        val routed = pedestrianRouter.routeFastSync(
            fromLat = from.latitude,
            fromLon = from.longitude,
            toLat = to.latitude,
            toLon = to.longitude,
            walkingSpeedMps = CustomTransfer.WALK_SPEED_MPS,
            isSameStopPlatformChange = from.stopName.equals(to.stopName, ignoreCase = true)
        )
        val distanceMeters = if (routed.isFromRoadGraph && routed.distanceMeters > 0) {
            routed.distanceMeters
        } else {
            GeoUtils.haversineMeters(from.latitude, from.longitude, to.latitude, to.longitude)
                .roundToInt()
                .coerceAtLeast(1)
        }
        val walkDurationSec = CustomTransfer.computeWalkDurationSec(distanceMeters.toDouble())
        val poly = routed.points.takeIf { it.size >= 2 }
            ?: listOf(from.latitude to from.longitude, to.latitude to to.longitude)
        TransferWalkPreview(
            distanceMeters = distanceMeters,
            walkDurationSec = walkDurationSec,
            polyline = poly
        )
    }

    fun saveCustomTransfer(
        fromPlatform: StopPlatformInfo,
        fromDirection: PlatformLineDirection?,
        toPlatform: StopPlatformInfo,
        toDirection: PlatformLineDirection?,
        walkDurationSec: Int
    ) {
        val entity = CustomTransfer(
            id = UUID.randomUUID().toString(),
            fromStopId = fromPlatform.stopId,
            fromStopName = fromPlatform.stopName,
            fromStopCode = fromPlatform.displayCode,
            fromRouteShortName = fromDirection?.routeShortName?.takeIf { it.isNotBlank() },
            fromHeadsign = fromDirection?.headsign?.takeIf { it.isNotBlank() },
            toStopId = toPlatform.stopId,
            toStopName = toPlatform.stopName,
            toStopCode = toPlatform.displayCode,
            toRouteShortName = toDirection?.routeShortName?.takeIf { it.isNotBlank() },
            toHeadsign = toDirection?.headsign?.takeIf { it.isNotBlank() },
            walkDurationSec = walkDurationSec.coerceAtLeast(CustomTransfer.WALK_BUFFER_SEC),
            isEnabled = true
        )
        viewModelScope.launch {
            preferencesRepository.addCustomTransfer(entity)
        }
    }

    fun toggleTransfer(id: String, enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setCustomTransferEnabled(id, enabled)
        }
    }

    fun removeTransfer(id: String) {
        viewModelScope.launch {
            preferencesRepository.removeCustomTransfer(id)
        }
    }
}

@Composable
fun FavoriteTransfersSubpage(
    viewModel: FavoriteTransfersViewModel = koinViewModel()
) {
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    val platforms by viewModel.platforms.collectAsStateWithLifecycle()
    val isLoadingPlatforms by viewModel.isLoadingPlatforms.collectAsStateWithLifecycle()
    val s = LocalStrings.current

    var showMapBuilder by remember { mutableStateOf(false) }

    LaunchedEffect(showMapBuilder) {
        if (showMapBuilder) {
            viewModel.ensurePlatformsLoaded()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (transfers.isEmpty()) {
                item(key = "empty_favorite_transfers") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.CompareArrows,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Text(
                                text = s.favoriteTransfersEmptyTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = s.favoriteTransfersEmptyBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = transfers,
                    key = { it.id }
                ) { transfer ->
                    FavoriteTransferCard(
                        transfer = transfer,
                        onToggle = { enabled -> viewModel.toggleTransfer(transfer.id, enabled) },
                        onDelete = { viewModel.removeTransfer(transfer.id) }
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Button(
                    onClick = { showMapBuilder = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AddLocationAlt,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = s.addTransferFromMapAction,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showMapBuilder) {
        FavoriteTransferMapBuilderDialog(
            localMapFile = remember { viewModel.getLocalMapFile() },
            platforms = platforms,
            isLoadingPlatforms = isLoadingPlatforms,
            onComputeWalk = { from, to -> viewModel.computeWalkPreview(from, to) },
            onRequestGps = { viewModel.fetchCurrentGpsPair() },
            onSave = { fromPlatform, fromDir, toPlatform, toDir, walkSec ->
                viewModel.saveCustomTransfer(fromPlatform, fromDir, toPlatform, toDir, walkSec)
                showMapBuilder = false
            },
            onDismiss = { showMapBuilder = false }
        )
    }
}

@Composable
private fun FavoriteTransferCard(
    transfer: CustomTransfer,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val fromPart = formatTransferLegSummary(
        routeShortName = transfer.fromRouteShortName,
        headsign = transfer.fromHeadsign,
        stopName = transfer.fromStopName,
        stopCode = transfer.fromStopCode,
        anyTripLabel = s.anyTripShortLabel
    )
    val toPart = formatTransferLegSummary(
        routeShortName = transfer.toRouteShortName,
        headsign = transfer.toHeadsign,
        stopName = transfer.toStopName,
        stopCode = transfer.toStopCode,
        anyTripLabel = s.anyTripShortLabel
    )
    val summaryLine = "$fromPart 🚶 ${transfer.walkMinutesRounded} ${s.minShort} → $toPart"

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (transfer.isEnabled) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            }
        ),
        border = BorderStroke(
            width = 0.8.dp,
            color = if (transfer.isEnabled) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (transfer.isEnabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = transfer.isEnabled,
                    onCheckedChange = onToggle
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = s.deleteSavedPlaceAction,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${transfer.fromStopName}${transfer.fromStopCode?.let { " [$it]" }.orEmpty()} → " +
                        "${transfer.toStopName}${transfer.toStopCode?.let { " [$it]" }.orEmpty()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatTransferLegSummary(
    routeShortName: String?,
    headsign: String?,
    stopName: String,
    stopCode: String?,
    anyTripLabel: String
): String {
    val lineAndDir = when {
        !routeShortName.isNullOrBlank() && !headsign.isNullOrBlank() -> "$routeShortName → $headsign"
        !routeShortName.isNullOrBlank() -> routeShortName
        else -> anyTripLabel
    }
    val codeSuffix = stopCode?.takeIf { it.isNotBlank() }?.let { " #$it" }.orEmpty()
    return "$lineAndDir ($stopName$codeSuffix)"
}

private const val SRC_FT_PLATFORMS = "ft-platforms-source"
private const val LAYER_FT_PLATFORMS_CIRCLES = "ft-platforms-circles-layer"
private const val LAYER_FT_PLATFORMS_SYMBOLS = "ft-platforms-symbols-layer"
private const val SRC_FT_RADIUS = "ft-radius-source"
private const val LAYER_FT_RADIUS = "ft-radius-layer"
private const val SRC_FT_WALK_LINE = "ft-walk-line-source"
private const val LAYER_FT_WALK_LINE = "ft-walk-line-layer"

private const val ICON_PLATFORM_ARROW = "ft_icon_arrow"
private const val ICON_PLATFORM_DOT = "ft_icon_dot"
private const val ICON_PLATFORM_NEAR_ARROW = "ft_icon_near_arrow"
private const val ICON_PLATFORM_NEAR_DOT = "ft_icon_near_dot"
private const val ICON_PLATFORM_FROM = "ft_icon_from"
private const val ICON_PLATFORM_TO = "ft_icon_to"

private enum class TransferBuilderStep {
    PICK_FROM,
    PICK_TO
}

/**
 * Интерактивный конструктор «Любимой пересадки» на офлайн-карте (MapLibre / PMTiles),
 * где каждая отдельная платформа (`stop_id`) отображается своим маркером с направлением.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FavoriteTransferMapBuilderDialog(
    localMapFile: File?,
    platforms: List<StopPlatformInfo>,
    isLoadingPlatforms: Boolean,
    onComputeWalk: suspend (StopPlatformInfo, StopPlatformInfo) -> TransferWalkPreview,
    onRequestGps: suspend () -> Pair<Double, Double>?,
    onSave: (StopPlatformInfo, PlatformLineDirection?, StopPlatformInfo, PlatformLineDirection?, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var step by remember { mutableStateOf(TransferBuilderStep.PICK_FROM) }
    var fromPlatform by remember { mutableStateOf<StopPlatformInfo?>(null) }
    var fromDirection by remember { mutableStateOf<PlatformLineDirection?>(null) }
    var toPlatform by remember { mutableStateOf<StopPlatformInfo?>(null) }
    var toDirection by remember { mutableStateOf<PlatformLineDirection?>(null) }
    var walkPreview by remember { mutableStateOf<TransferWalkPreview?>(null) }
    var tooFarMeters by remember { mutableStateOf<Int?>(null) }

    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }

    val searchMatches = remember(searchQuery, platforms) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            emptyList()
        } else {
            platforms.asSequence()
                .mapNotNull { p ->
                    val sc = TextSearchUtils.matchScore(q, p.stopName, p.displayCode.orEmpty())
                    if (sc > 0) p to sc else null
                }
                .sortedWith(compareByDescending<Pair<StopPlatformInfo, Int>> { it.second }.thenBy { it.first.stopName })
                .map { it.first }
                .distinctBy { it.stopName }
                .take(6)
                .toList()
        }
    }

    LaunchedEffect(fromPlatform?.stopId, toPlatform?.stopId) {
        val from = fromPlatform
        val to = toPlatform
        if (from != null && to != null) {
            walkPreview = onComputeWalk(from, to)
        } else {
            walkPreview = null
        }
    }

    val platformsById = remember(platforms) { platforms.associateBy { it.stopId } }
    val latestPlatformsById by rememberUpdatedState(platformsById)
    val latestStep by rememberUpdatedState(step)
    val latestFromPlatform by rememberUpdatedState(fromPlatform)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(30)
        }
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
    val maxMapFps = LocalMapMaxFps.current
    val latestMaxFps by rememberUpdatedState(maxMapFps)
    val styleJson = remember(localMapFile?.absolutePath, isDarkTheme) {
        OfflineMapStyleHelper.buildOfflineMapStyleJson(localMapFile, isDarkTheme)
    }
    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 26.dp.toPx() } }
    var styleInitialized by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            AndroidView(
                factory = { mapView },
                modifier = Modifier.fillMaxSize(),
                update = { mv ->
                    mv.getMapAsync { map ->
                        mapInstance = map

                        fun syncOverlays(style: Style) {
                            ensurePlatformIcons(style, isDarkTheme, density.density)

                            // 1. Все отдельные платформы (stop_id) со стрелкой направления
                            val curFrom = fromPlatform
                            val curTo = toPlatform
                            val features = ArrayList<Feature>(platforms.size)
                            for (p in platforms) {
                                val hasBearing = p.bearingDegrees != null
                                val iconId = when {
                                    curFrom != null && p.stopId == curFrom.stopId -> ICON_PLATFORM_FROM
                                    curTo != null && p.stopId == curTo.stopId -> ICON_PLATFORM_TO
                                    step == TransferBuilderStep.PICK_TO && curFrom != null -> {
                                        val d = GeoUtils.haversineMeters(
                                            curFrom.latitude, curFrom.longitude,
                                            p.latitude, p.longitude
                                        )
                                        if (d <= CustomTransfer.MAX_TRANSFER_DISTANCE_METERS) {
                                            if (hasBearing) ICON_PLATFORM_NEAR_ARROW else ICON_PLATFORM_NEAR_DOT
                                        } else {
                                            if (hasBearing) ICON_PLATFORM_ARROW else ICON_PLATFORM_DOT
                                        }
                                    }
                                    else -> if (hasBearing) ICON_PLATFORM_ARROW else ICON_PLATFORM_DOT
                                }
                                features.add(
                                    Feature.fromGeometry(Point.fromLngLat(p.longitude, p.latitude)).apply {
                                        addStringProperty("id", p.stopId)
                                        addStringProperty("icon", iconId)
                                        addNumberProperty("bearing", p.bearingDegrees ?: 0f)
                                    }
                                )
                            }
                            val platformCollection = FeatureCollection.fromFeatures(features)
                            val existingPlatforms = style.getSourceAs<GeoJsonSource>(SRC_FT_PLATFORMS)
                            if (existingPlatforms != null) {
                                existingPlatforms.setGeoJson(platformCollection)
                            } else {
                                style.addSource(GeoJsonSource(SRC_FT_PLATFORMS, platformCollection))
                                style.addLayer(
                                    CircleLayer(LAYER_FT_PLATFORMS_CIRCLES, SRC_FT_PLATFORMS)
                                        .withProperties(
                                            PropertyFactory.circleColor(if (isDarkTheme) "#34D399" else "#15803D"),
                                            PropertyFactory.circleRadius(5.0f),
                                            PropertyFactory.circleStrokeWidth(1.6f),
                                            PropertyFactory.circleStrokeColor(if (isDarkTheme) "#0B1215" else "#FFFFFF")
                                        ).apply {
                                            minZoom = 11.0f
                                            maxZoom = 13.4f
                                        }
                                )
                                style.addLayer(
                                    SymbolLayer(LAYER_FT_PLATFORMS_SYMBOLS, SRC_FT_PLATFORMS)
                                        .withProperties(
                                            PropertyFactory.iconImage(Expression.get("icon")),
                                            PropertyFactory.iconRotate(Expression.get("bearing")),
                                            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                                            PropertyFactory.iconAllowOverlap(true),
                                            PropertyFactory.iconIgnorePlacement(true)
                                        ).apply { minZoom = 13.2f }
                                )
                            }

                            // 2. Окружность радиуса 1200 м вокруг платформы высадки (на шаге 2)
                            val radiusCollection = if (step == TransferBuilderStep.PICK_TO && curFrom != null) {
                                val ringPts = buildCirclePolyline(
                                    centerLat = curFrom.latitude,
                                    centerLon = curFrom.longitude,
                                    radiusMeters = CustomTransfer.MAX_TRANSFER_DISTANCE_METERS
                                )
                                FeatureCollection.fromFeature(
                                    Feature.fromGeometry(LineString.fromLngLats(ringPts))
                                )
                            } else {
                                FeatureCollection.fromFeatures(emptyArray())
                            }
                            val existingRadius = style.getSourceAs<GeoJsonSource>(SRC_FT_RADIUS)
                            if (existingRadius != null) {
                                existingRadius.setGeoJson(radiusCollection)
                            } else {
                                style.addSource(GeoJsonSource(SRC_FT_RADIUS, radiusCollection))
                                style.addLayerBelow(
                                    LineLayer(LAYER_FT_RADIUS, SRC_FT_RADIUS).withProperties(
                                        PropertyFactory.lineColor(if (isDarkTheme) "#38BDF8" else "#0284C7"),
                                        PropertyFactory.lineWidth(2.0f),
                                        PropertyFactory.lineOpacity(0.55f),
                                        PropertyFactory.lineDasharray(arrayOf(3.0f, 3.0f))
                                    ),
                                    LAYER_FT_PLATFORMS_SYMBOLS
                                )
                            }

                            // 3. Пешая линия между выбранными платформами
                            val walkCoords = walkPreview?.polyline.orEmpty()
                            val walkCollection = if (walkCoords.size >= 2) {
                                FeatureCollection.fromFeature(
                                    Feature.fromGeometry(
                                        LineString.fromLngLats(walkCoords.map { (lat, lon) -> Point.fromLngLat(lon, lat) })
                                    )
                                )
                            } else {
                                FeatureCollection.fromFeatures(emptyArray())
                            }
                            val existingWalk = style.getSourceAs<GeoJsonSource>(SRC_FT_WALK_LINE)
                            if (existingWalk != null) {
                                existingWalk.setGeoJson(walkCollection)
                            } else {
                                style.addSource(GeoJsonSource(SRC_FT_WALK_LINE, walkCollection))
                                style.addLayerBelow(
                                    LineLayer(LAYER_FT_WALK_LINE, SRC_FT_WALK_LINE).withProperties(
                                        PropertyFactory.lineColor(if (isDarkTheme) "#FBBF24" else "#D97706"),
                                        PropertyFactory.lineWidth(4.5f),
                                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                                        PropertyFactory.lineDasharray(arrayOf(1.6f, 1.4f))
                                    ),
                                    LAYER_FT_PLATFORMS_SYMBOLS
                                )
                            }
                        }

                        if (!styleInitialized) {
                            styleInitialized = true
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(AppConfig.POZNAN_CENTER_LAT, AppConfig.POZNAN_CENTER_LON))
                                .zoom(14.5)
                                .build()

                            map.addOnCameraMoveStartedListener { mv.setMaximumFps(latestMaxFps) }
                            map.addOnCameraIdleListener { mv.setMaximumFps(30) }

                            map.addOnMapClickListener { latLng ->
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hitBox = RectF(
                                    screenPt.x - hitRadiusPx,
                                    screenPt.y - hitRadiusPx,
                                    screenPt.x + hitRadiusPx,
                                    screenPt.y + hitRadiusPx
                                )
                                val hits = map.queryRenderedFeatures(
                                    hitBox,
                                    LAYER_FT_PLATFORMS_SYMBOLS,
                                    LAYER_FT_PLATFORMS_CIRCLES
                                )
                                val tapped = hits
                                    .mapNotNull { it.getStringProperty("id")?.let(latestPlatformsById::get) }
                                    .minByOrNull { p ->
                                        GeoUtils.haversineMeters(latLng.latitude, latLng.longitude, p.latitude, p.longitude)
                                    }
                                    ?: return@addOnMapClickListener false

                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                when (latestStep) {
                                    TransferBuilderStep.PICK_FROM -> {
                                        fromPlatform = tapped
                                        fromDirection = null
                                        toPlatform = null
                                        toDirection = null
                                        tooFarMeters = null
                                        map.animateCamera(
                                            CameraUpdateFactory.newLatLngZoom(
                                                LatLng(tapped.latitude, tapped.longitude),
                                                maxOf(map.cameraPosition.zoom, 15.5)
                                            ),
                                            260
                                        )
                                    }
                                    TransferBuilderStep.PICK_TO -> {
                                        val origin = latestFromPlatform ?: return@addOnMapClickListener false
                                        if (tapped.stopId == origin.stopId) return@addOnMapClickListener true
                                        val straightMeters = GeoUtils.haversineMeters(
                                            origin.latitude, origin.longitude,
                                            tapped.latitude, tapped.longitude
                                        )
                                        if (straightMeters > CustomTransfer.MAX_TRANSFER_DISTANCE_METERS) {
                                            tooFarMeters = straightMeters.roundToInt()
                                        } else {
                                            tooFarMeters = null
                                            toPlatform = tapped
                                            toDirection = null
                                            val bounds = LatLngBounds.Builder()
                                                .include(LatLng(origin.latitude, origin.longitude))
                                                .include(LatLng(tapped.latitude, tapped.longitude))
                                                .build()
                                            runCatching {
                                                map.animateCamera(
                                                    CameraUpdateFactory.newLatLngBounds(bounds, 120, 180, 120, 380),
                                                    320
                                                )
                                            }
                                        }
                                    }
                                }
                                true
                            }

                            map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                                if (showLandmarks) {
                                    OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, isDarkTheme, density.density)
                                }
                                syncOverlays(loadedStyle)
                            }
                        } else {
                            val loadedStyle = map.style
                            if (loadedStyle != null && loadedStyle.isFullyLoaded) {
                                syncOverlays(loadedStyle)
                            }
                        }
                    }
                }
            )

            // Верхняя панель: назад, текущий шаг, поиск остановки и GPS
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (step == TransferBuilderStep.PICK_FROM) {
                                    s.transferStep1Title
                                } else {
                                    s.transferStep2Title
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (step == TransferBuilderStep.PICK_FROM) {
                                    s.transferStep1Hint
                                } else {
                                    s.transferStep2Hint
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { searchExpanded = !searchExpanded }) {
                            Icon(
                                imageVector = if (searchExpanded) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = s.transferSearchStopHint
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val gps = onRequestGps() ?: return@launch
                                    mapInstance?.animateCamera(
                                        CameraUpdateFactory.newLatLngZoom(LatLng(gps.first, gps.second), 15.5),
                                        320
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = s.mapPinMyLocationTooltip)
                        }
                    }
                }

                AnimatedVisibility(visible = searchExpanded) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(s.transferSearchStopHint) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (searchMatches.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                searchMatches.forEach { stop ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                searchExpanded = false
                                                searchQuery = ""
                                                mapInstance?.animateCamera(
                                                    CameraUpdateFactory.newLatLngZoom(
                                                        LatLng(stop.latitude, stop.longitude),
                                                        16.0
                                                    ),
                                                    320
                                                )
                                            }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stop.stopName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${s.zonePrefix} ${stop.zoneId}",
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

            if (isLoadingPlatforms) {
                Surface(
                    modifier = Modifier.align(Alignment.Center),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(s.transferLoadingPlatforms, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Нижняя панель выбора направления и подтверждения
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(12.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (step == TransferBuilderStep.PICK_FROM) {
                        val pickedFrom = fromPlatform
                        if (pickedFrom == null) {
                            Text(
                                text = s.transferStep1Hint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            PlatformHeaderRow(
                                badge = s.transferAlightFromLabel,
                                platform = pickedFrom,
                                accentPrimary = true
                            )
                            DirectionChipSelector(
                                directions = pickedFrom.alightingDirections,
                                selected = fromDirection,
                                anyLabel = s.anyTripFromPlatformLabel,
                                onSelect = { fromDirection = it }
                            )
                            Button(
                                onClick = {
                                    step = TransferBuilderStep.PICK_TO
                                    tooFarMeters = null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(s.transferNextStepAction, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    } else {
                        val pickedFrom = fromPlatform
                        val pickedTo = toPlatform

                        if (pickedFrom != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${s.transferAlightFromLabel}: " + formatTransferLegSummary(
                                            routeShortName = fromDirection?.routeShortName,
                                            headsign = fromDirection?.headsign,
                                            stopName = pickedFrom.stopName,
                                            stopCode = pickedFrom.displayCode,
                                            anyTripLabel = s.anyTripShortLabel
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            step = TransferBuilderStep.PICK_FROM
                                            toPlatform = null
                                            toDirection = null
                                            tooFarMeters = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(s.transferChangeStep1Action, fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        if (tooFarMeters != null) {
                            Text(
                                text = s.transferTooFarError(tooFarMeters!!),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        if (pickedTo == null) {
                            Text(
                                text = s.transferStep2Hint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            PlatformHeaderRow(
                                badge = s.transferBoardToLabel,
                                platform = pickedTo,
                                accentPrimary = false
                            )
                            val walk = walkPreview
                            if (walk != null) {
                                val mins = ((walk.walkDurationSec + 30) / 60).coerceAtLeast(1)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = s.transferWalkBadge(mins, walk.distanceMeters),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            DirectionChipSelector(
                                directions = pickedTo.boardingDirections,
                                selected = toDirection,
                                anyLabel = s.anyTripFromPlatformLabel,
                                onSelect = { toDirection = it }
                            )
                            Button(
                                onClick = {
                                    if (pickedFrom != null) {
                                        val walkSec = walkPreview?.walkDurationSec
                                            ?: CustomTransfer.computeWalkDurationSec(
                                                pickedFrom.latitude, pickedFrom.longitude,
                                                pickedTo.latitude, pickedTo.longitude
                                            )
                                        onSave(pickedFrom, fromDirection, pickedTo, toDirection, walkSec)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(s.transferSaveAction, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformHeaderRow(
    badge: String,
    platform: StopPlatformInfo,
    accentPrimary: Boolean
) {
    val s = LocalStrings.current
    val badgeBg = if (accentPrimary) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
    }
    val badgeFg = if (accentPrimary) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeFg,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        Text(
            text = platform.stopName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        platform.displayCode?.let { code ->
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = "${s.transferPlatformPrefix} $code",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectionChipSelector(
    directions: List<PlatformLineDirection>,
    selected: PlatformLineDirection?,
    anyLabel: String,
    onSelect: (PlatformLineDirection?) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = {
                Text(
                    text = anyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )
        directions.take(18).forEach { dir ->
            val isSelected = selected != null &&
                selected.routeShortName == dir.routeShortName &&
                selected.headsign == dir.headsign
            val label = if (dir.headsign.isNotBlank()) {
                "${dir.routeShortName} → ${dir.headsign}"
            } else {
                dir.routeShortName
            }
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(dir) },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

private fun ensurePlatformIcons(style: Style, isDarkTheme: Boolean, density: Float) {
    val scale = (density / 2.5f).coerceIn(0.8f, 1.5f)
    val strokeColor = if (isDarkTheme) android.graphics.Color.parseColor("#0B1215") else android.graphics.Color.WHITE
    if (style.getImage(ICON_PLATFORM_ARROW) == null) {
        style.addImage(
            ICON_PLATFORM_ARROW,
            createPlatformMarkerBitmap(
                fillColor = if (isDarkTheme) android.graphics.Color.parseColor("#64748B") else android.graphics.Color.parseColor("#475569"),
                strokeColor = strokeColor,
                withArrow = true,
                radiusPx = 11f * scale,
                scale = scale
            )
        )
    }
    if (style.getImage(ICON_PLATFORM_DOT) == null) {
        style.addImage(
            ICON_PLATFORM_DOT,
            createPlatformMarkerBitmap(
                fillColor = if (isDarkTheme) android.graphics.Color.parseColor("#64748B") else android.graphics.Color.parseColor("#475569"),
                strokeColor = strokeColor,
                withArrow = false,
                radiusPx = 10f * scale,
                scale = scale
            )
        )
    }
    if (style.getImage(ICON_PLATFORM_NEAR_ARROW) == null) {
        style.addImage(
            ICON_PLATFORM_NEAR_ARROW,
            createPlatformMarkerBitmap(
                fillColor = if (isDarkTheme) android.graphics.Color.parseColor("#38BDF8") else android.graphics.Color.parseColor("#0284C7"),
                strokeColor = strokeColor,
                withArrow = true,
                radiusPx = 13f * scale,
                scale = scale
            )
        )
    }
    if (style.getImage(ICON_PLATFORM_NEAR_DOT) == null) {
        style.addImage(
            ICON_PLATFORM_NEAR_DOT,
            createPlatformMarkerBitmap(
                fillColor = if (isDarkTheme) android.graphics.Color.parseColor("#38BDF8") else android.graphics.Color.parseColor("#0284C7"),
                strokeColor = strokeColor,
                withArrow = false,
                radiusPx = 11.5f * scale,
                scale = scale
            )
        )
    }
    if (style.getImage(ICON_PLATFORM_FROM) == null) {
        style.addImage(
            ICON_PLATFORM_FROM,
            createPlatformMarkerBitmap(
                fillColor = if (isDarkTheme) android.graphics.Color.parseColor("#34D399") else android.graphics.Color.parseColor("#15803D"),
                strokeColor = strokeColor,
                withArrow = true,
                radiusPx = 16f * scale,
                scale = scale
            )
        )
    }
    if (style.getImage(ICON_PLATFORM_TO) == null) {
        style.addImage(
            ICON_PLATFORM_TO,
            createPlatformMarkerBitmap(
                fillColor = if (isDarkTheme) android.graphics.Color.parseColor("#FBBF24") else android.graphics.Color.parseColor("#D97706"),
                strokeColor = strokeColor,
                withArrow = true,
                radiusPx = 16f * scale,
                scale = scale
            )
        )
    }
}

private fun createPlatformMarkerBitmap(
    fillColor: Int,
    strokeColor: Int,
    withArrow: Boolean,
    radiusPx: Float,
    scale: Float
): Bitmap {
    val arrowExtra = if (withArrow) 12f * scale else 0f
    val size = ((radiusPx + arrowExtra + 4f * scale) * 2f).toInt().coerceAtLeast(32)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f

    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = strokeColor
        style = Paint.Style.FILL
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = Paint.Style.FILL
    }

    if (withArrow) {
        val tipY = cy - radiusPx - arrowExtra * 0.85f
        val baseY = cy - radiusPx * 0.3f
        val halfW = radiusPx * 0.62f
        val strokePath = Path().apply {
            moveTo(cx, tipY - 2.5f * scale)
            lineTo(cx + halfW + 2.5f * scale, baseY)
            lineTo(cx - halfW - 2.5f * scale, baseY)
            close()
        }
        canvas.drawPath(strokePath, strokePaint)
        val fillPath = Path().apply {
            moveTo(cx, tipY)
            lineTo(cx + halfW, baseY)
            lineTo(cx - halfW, baseY)
            close()
        }
        canvas.drawPath(fillPath, fillPaint)
    }

    canvas.drawCircle(cx, cy, radiusPx + 2.5f * scale, strokePaint)
    canvas.drawCircle(cx, cy, radiusPx, fillPaint)

    val centerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, radiusPx * 0.34f, centerDot)
    return bmp
}

private fun buildCirclePolyline(
    centerLat: Double,
    centerLon: Double,
    radiusMeters: Double,
    segments: Int = 64
): List<Point> {
    val latDegPerMeter = 1.0 / 111_320.0
    val lonDegPerMeter = 1.0 / (111_320.0 * cos(Math.toRadians(centerLat)).coerceAtLeast(0.1))
    val pts = ArrayList<Point>(segments + 1)
    for (i in 0..segments) {
        val angle = 2.0 * Math.PI * i / segments
        val lat = centerLat + radiusMeters * sin(angle) * latDegPerMeter
        val lon = centerLon + radiusMeters * cos(angle) * lonDegPerMeter
        pts.add(Point.fromLngLat(lon, lat))
    }
    return pts
}
