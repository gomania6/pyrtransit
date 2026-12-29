package pl.poznan.pyrtransit.ui.map

import pl.poznan.pyrtransit.ui.components.MapInstallPanel
import pl.poznan.pyrtransit.ui.components.rememberInstalledMap
import pl.poznan.pyrtransit.ui.localization.outsideOfflineMap
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import java.io.File
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Tram
import pl.poznan.pyrtransit.ui.components.drawTransitVectorIconOnCanvas
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.di.appViewModel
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
import pl.poznan.pyrtransit.data.location.UserLocation
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.routing.MapStopCluster
import pl.poznan.pyrtransit.domain.routing.VehicleUpcomingStop
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.components.DirectionArrowIcon
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.LineBadge
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.components.LocalMapMaxFps
import pl.poznan.pyrtransit.ui.components.LocalShowMapLandmarks
import pl.poznan.pyrtransit.ui.components.OfflineMapStyleHelper
import pl.poznan.pyrtransit.ui.components.RealtimeStatusBadge
import pl.poznan.pyrtransit.ui.components.SalesPointBottomCard
import pl.poznan.pyrtransit.ui.components.SalesPointsMapLayerHelper
import pl.poznan.pyrtransit.ui.components.VehicleEquipmentChipsRow
import pl.poznan.pyrtransit.ui.components.VehicleFleetNumberPill
import pl.poznan.pyrtransit.ui.components.earlyWarningAccentColor
import pl.poznan.pyrtransit.ui.designsystem.PyrIconButton
import pl.poznan.pyrtransit.ui.designsystem.PyrSegmentOption
import pl.poznan.pyrtransit.ui.designsystem.PyrSegmentedRow
import pl.poznan.pyrtransit.ui.designsystem.PyrSheetCard
import pl.poznan.pyrtransit.ui.designsystem.PyrTextField
import pl.poznan.pyrtransit.ui.designsystem.PyrToastBanner
import pl.poznan.pyrtransit.ui.designsystem.PyrToastMessage
import pl.poznan.pyrtransit.ui.designsystem.PyrToastTone
import pl.poznan.pyrtransit.ui.designsystem.PyrTokens
import pl.poznan.pyrtransit.ui.designsystem.PyrTooltip
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.earlyDepartureBadge
import pl.poznan.pyrtransit.ui.localization.liveMapTapStopOrVehicleHint
import pl.poznan.pyrtransit.ui.localization.vehicleTerminusBadge
import pl.poznan.pyrtransit.ui.localization.vehicleUpcomingStopsHeader
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.NightBusOnWhite
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

@Composable
fun LiveMapScreen(
    viewModel: LiveMapViewModel = appViewModel()
) {
    val installedMap = rememberInstalledMap(includeCoverage = true)
    if (installedMap == null) {
        MapInstallPanel(
            Modifier.fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = LocalFloatingNavBarBottomPadding.current)
                .verticalScroll(rememberScrollState())
        )
        return
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val realtimeStatus by viewModel.realtimeStatus.collectAsStateWithLifecycle()
    val lastUpdatedTimestamp by viewModel.lastUpdatedTimestamp.collectAsStateWithLifecycle()
    val s = LocalStrings.current
    val screenLifecycleOwner = LocalLifecycleOwner.current
    var shouldShowMapVehicles by remember {
        mutableStateOf(
            pl.poznan.pyrtransit.data.realtime.RealtimeRepository.shouldShowMapVehicles(
                status = realtimeStatus,
                lastUpdatedEpochMs = lastUpdatedTimestamp
            )
        )
    }
    LaunchedEffect(screenLifecycleOwner, realtimeStatus, lastUpdatedTimestamp) {
        screenLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val nowMs = System.currentTimeMillis()
                val nextShow = pl.poznan.pyrtransit.data.realtime.RealtimeRepository.shouldShowMapVehicles(
                    status = realtimeStatus,
                    lastUpdatedEpochMs = lastUpdatedTimestamp,
                    nowEpochMs = nowMs
                )
                if (shouldShowMapVehicles != nextShow) {
                    shouldShowMapVehicles = nextShow
                }
                if (!nextShow) break
                val remainingMs = if (lastUpdatedTimestamp > 0L) {
                    (lastUpdatedTimestamp + pl.poznan.pyrtransit.data.realtime.RealtimeRepository.OFFLINE_MAP_VEHICLE_HIDE_TIMEOUT_MS - nowMs)
                        .coerceAtLeast(1_000L)
                } else {
                    15_000L
                }
                delay(minOf(remainingMs, 30_000L))
            }
        }
    }
    val mapVehicles = remember(shouldShowMapVehicles, state.filteredVehicles) {
        if (shouldShowMapVehicles) state.filteredVehicles else emptyList()
    }

    DisposableEffect(screenLifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> viewModel.setScreenActive(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.setScreenActive(false)
                else -> Unit
            }
        }
        screenLifecycleOwner.lifecycle.addObserver(observer)
        if (screenLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.setScreenActive(true)
        }
        onDispose {
            screenLifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setScreenActive(false)
        }
    }

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isGlass = isLiquidGlassTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var toastMessage by remember { mutableStateOf<PyrToastMessage?>(null) }
    val tokens = PyrTokens.current

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Полноэкранная оффлайн-карта со всем живым транспортом, объединёнными остановками и полупрозрачной линией маршрута
        LiveVehiclesMapView(
            localMapFile = installedMap.file,
            isDarkTheme = isDarkTheme,
            vehicles = mapVehicles,
            filterKey = "${state.filter.name}|${state.lineQuery.trim()}",
            selectedVehicle = state.selectedVehicle,
            stopClusters = state.visibleStopClusters,
            selectedStopClusterId = state.selectedStopClusterId,
            salesPoints = state.salesPoints,
            selectedSalesPointId = state.selectedSalesPoint?.id,
            userLocation = state.userLocation?.takeIf { installedMap.coverage?.contains(it.latitude, it.longitude) != false },
            onMapReady = { map -> mapRef = map },
            onVehicleTapped = { vehicleId -> viewModel.selectVehicleById(vehicleId) },
            onStopTapped = { stopOrClusterId -> viewModel.selectStopById(stopOrClusterId) },
            onSalesPointTapped = { pointId -> viewModel.selectSalesPointById(pointId) },
            onEmptyMapTapped = { viewModel.clearSelection() },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Верхняя панель: поиск по линии (`PyrTextField`), статус Live и фильтры (`PyrSegmentedRow`)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PyrTextField(
                value = state.lineQuery,
                onValueChange = viewModel::onLineQueryChange,
                placeholder = s.liveMapSearchHint,
                elevated = true,
                trailingContent = {
                    RealtimeStatusBadge(status = realtimeStatus)
                }
            )

            AnimatedVisibility(
                visible = state.lineQuery.isNotBlank() && state.lineSuggestions.isNotEmpty(),
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120))
            ) {
                val trimmedQuery = state.lineQuery.trim()
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(
                        items = state.lineSuggestions,
                        key = { "${it.shortName}_${it.isTram}_${it.isRail}" }
                    ) { suggestion ->
                        val isExactSelected = suggestion.shortName.equals(trimmedQuery, ignoreCase = true)
                        Surface(
                            onClick = { viewModel.onLineQueryChange(suggestion.shortName) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isExactSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else if (isGlass) {
                                glassPalette.glassSurfaceElevated
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                            },
                            shadowElevation = if (isExactSelected) 4.dp else 2.dp,
                            border = BorderStroke(
                                width = if (isExactSelected) 1.6.dp else 0.7.dp,
                                color = if (isExactSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                LineBadge(
                                    shortName = suggestion.shortName,
                                    isTram = suggestion.isTram,
                                    colorHex = suggestion.colorHex,
                                    isRail = suggestion.isRail
                                )
                                if (suggestion.activeVehicleCount > 0) {
                                    Text(
                                        text = "${suggestion.activeVehicleCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isExactSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(end = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val allCount = if (state.lineQuery.isBlank()) {
                state.allVehicles.size
            } else {
                state.queryMatchedAllModesCount
            }
            PyrSegmentedRow(
                options = listOf(
                    PyrSegmentOption(
                        value = LiveMapVehicleFilter.ALL,
                        label = "${s.filterAll} ($allCount)"
                    ),
                    PyrSegmentOption(
                        value = LiveMapVehicleFilter.TRAMS,
                        label = s.filterTrams,
                        icon = Icons.Rounded.Tram
                    ),
                    PyrSegmentOption(
                        value = LiveMapVehicleFilter.BUSES,
                        label = s.filterBuses,
                        icon = Icons.Rounded.DirectionsBus
                    )
                ),
                selected = state.filter,
                onSelect = viewModel::setFilter,
                scrollable = true,
                elevated = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 3. Правые кнопки (`PyrIconButton`): Моя геопозиция и Обновить
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PyrIconButton(
                icon = Icons.Default.MyLocation,
                contentDescription = s.myLocation,
                onClick = {
                    viewModel.refreshUserLocation { loc ->
                        val outside = installedMap.coverage?.contains(loc.latitude, loc.longitude) == false
                        if (outside) {
                            toastMessage = PyrToastMessage(text = s.outsideOfflineMap, tone = PyrToastTone.Info)
                        }
                        val target = if (outside) {
                            LatLng(AppConfig.POZNAN_CENTER_LAT, AppConfig.POZNAN_CENTER_LON)
                        } else LatLng(loc.latitude, loc.longitude)
                        mapRef?.animateCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder()
                                    .target(target)
                                    .zoom(if (outside) 13.2 else 14.5)
                                    .build()
                            ),
                            450
                        )
                    }
                },
                size = 44.dp,
                iconSize = 21.dp,
                tint = tokens.accentPrimary,
                containerColor = tokens.surfaceElevated.copy(alpha = 0.95f),
                elevated = true
            )
            PyrIconButton(
                icon = Icons.Default.Refresh,
                contentDescription = s.refresh,
                onClick = {
                    viewModel.refreshNow()
                    toastMessage = PyrToastMessage(
                        text = s.refresh,
                        tone = PyrToastTone.Info
                    )
                },
                size = 44.dp,
                iconSize = 21.dp,
                tint = tokens.textPrimary,
                containerColor = tokens.surfaceElevated.copy(alpha = 0.95f),
                elevated = true
            )
        }

        // 4. Нижняя карточка выбранного транспорта (куда едет, остановка, задержка) или подсказка
        val selected = state.selectedVehicle
        AnimatedVisibility(
            visible = selected != null,
            enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp + floatingBottom)
        ) {
            if (selected != null) {
                SelectedLiveVehicleCard(
                    info = selected,
                    onDismiss = { viewModel.clearSelection() }
                )
            }
        }

        // 4b. Нижняя карточка выбранного билетомата / пункта продаж ZTM
        val selectedSalesPoint = state.selectedSalesPoint
        AnimatedVisibility(
            visible = selectedSalesPoint != null && selected == null && state.selectedStopBoard == null,
            enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp + floatingBottom)
        ) {
            if (selectedSalesPoint != null) {
                SalesPointBottomCard(
                    point = selectedSalesPoint,
                    onDismiss = { viewModel.clearSelection() }
                )
            }
        }

        if (selected == null && state.selectedStopBoard == null && selectedSalesPoint == null) {
            PyrTooltip(
                text = if (state.allVehicles.isEmpty() && state.allStopClusters.isEmpty() && realtimeStatus is RealtimeStatus.Offline) {
                    s.liveMapNoVehicles
                } else {
                    s.liveMapTapStopOrVehicleHint
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + floatingBottom)
            )
        }

        PyrToastBanner(
            message = toastMessage,
            onDismiss = { toastMessage = null },
            bottomOffset = if (selected != null || selectedSalesPoint != null) {
                128.dp + floatingBottom
            } else {
                64.dp + floatingBottom
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
        )

        // 5. Интерактивное виртуальное табло остановки
        val stopBoard = state.selectedStopBoard
        if (stopBoard != null) {
            StopBoardBottomSheet(
                board = stopBoard,
                selectedLineFilter = state.selectedStopLineFilter,
                isRefreshing = state.isRefreshingStopBoard,
                onDismiss = { viewModel.closeStopBoard() },
                onRefreshSilent = { viewModel.refreshSelectedStopBoard(silent = true) },
                onForceRefresh = { viewModel.forceRefreshSelectedStopBoard() },
                onSelectLineFilter = { line ->
                    viewModel.setStopBoardLineFilter(line)
                },
                onLocateVehicle = { vehicleId ->
                    val loc = viewModel.findVehicleLocation(vehicleId)
                    viewModel.selectVehicleById(vehicleId)
                    if (loc != null) {
                        mapRef?.animateCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder()
                                    .target(LatLng(loc.first, loc.second))
                                    .zoom(15.2)
                                    .build()
                            ),
                            450
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun SelectedLiveVehicleCard(
    info: SelectedMapVehicleInfo,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    var nowMs by remember(info.vehicle.vehicleId, info.lastUpdatedEpochMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, info.vehicle.vehicleId, info.lastUpdatedEpochMs) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    val ageSec = ((nowMs - info.lastUpdatedEpochMs) / 1000L).coerceAtLeast(0L)
    val ageMins = ageSec / 60L
    val remSec = ageSec % 60L
    val updatedAgoText = if (ageMins > 0L) {
        s.updatedMinSecAgo(ageMins, remSec)
    } else {
        s.updatedSecAgo(remSec)
    }

    val delayMin = TimeFormatUtils.roundDelayMinutes(info.vehicle.delaySeconds)
    val earlyAccent = earlyWarningAccentColor()
    val (scheduleStatusText, statusColor) = when {
        info.vehicle.delaySeconds >= 60 -> s.vehicleLateBy(delayMin.coerceAtLeast(1)) to DelayRed
        info.vehicle.delaySeconds <= -60 -> s.earlyDepartureBadge((-delayMin).coerceAtLeast(1)) to earlyAccent
        else -> s.vehicleOnSchedule to LiveGreen
    }

    val accentHex = when {
        info.vehicle.isNight -> "#EAEFF5"
        info.vehicle.isTram -> if (MaterialTheme.colorScheme.background.luminance() < 0.5f) "#34D399" else "#15803D"
        else -> if (MaterialTheme.colorScheme.background.luminance() < 0.5f) "#38BDF8" else "#0284C7"
    }
    val accent = Color(android.graphics.Color.parseColor(accentHex))
    val isLightAccent = accent.luminance() > 0.42f

    PyrSheetCard(
        modifier = modifier,
        accentBorderColor = accent,
        showDragHandle = true,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (info.vehicle.isTram) Icons.Rounded.Tram else Icons.Rounded.DirectionsBus,
                            contentDescription = null,
                            tint = if (isLightAccent) NightBusOnWhite else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = info.vehicle.lineLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isLightAccent) NightBusOnWhite else Color.White,
                            maxLines = 1
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (info.headsign.isNotBlank()) {
                            DirectionArrowIcon(
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                size = 16.dp
                            )
                            Text(
                                text = info.headsign,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        } else {
                            Text(
                                text = "${if (info.vehicle.isTram) s.modeTram else s.modeBus} ${info.vehicle.lineLabel}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (info.vehicle.vehicleNumber != null) {
                            VehicleFleetNumberPill(vehicleNumber = info.vehicle.vehicleNumber)
                        }
                    }

                    val stopLine = when {
                        !info.currentStopName.isNullOrBlank() && !info.nextStopName.isNullOrBlank() ->
                            "${s.liveMapCurrentStop(info.currentStopName)} → ${info.nextStopName}"
                        !info.currentStopName.isNullOrBlank() ->
                            s.liveMapCurrentStop(info.currentStopName)
                        !info.nextStopName.isNullOrBlank() ->
                            s.liveMapCurrentStop(info.nextStopName)
                        else -> null
                    }
                    if (stopLine != null) {
                        Text(
                            text = stopLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = scheduleStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                            maxLines = 1
                        )
                        Text(
                            text = "• $updatedAgoText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = s.close,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (VehicleEquipmentMask.isKnown(info.vehicle.equipmentMask)) {
                VehicleEquipmentChipsRow(
                    equipmentMask = info.vehicle.equipmentMask,
                    isTram = info.vehicle.isTram,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Раскрывающийся список предстоящих остановок строго по текущему trip_id борта
            if (info.upcomingStops.isNotEmpty()) {
                var stopsExpanded by remember(info.vehicle.vehicleId, info.vehicle.tripId) {
                    mutableStateOf(false)
                }
                val nowTimeSec = remember(nowMs) {
                    java.time.Instant.ofEpochMilli(nowMs)
                        .atZone(java.time.ZoneId.of("Europe/Warsaw"))
                        .toLocalTime()
                        .toSecondOfDay()
                }
                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { stopsExpanded = !stopsExpanded }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = s.vehicleUpcomingStopsHeader(info.upcomingStops.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = if (stopsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AnimatedVisibility(visible = stopsExpanded) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 196.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        itemsIndexed(
                            items = info.upcomingStops,
                            key = { _, stop -> "${stop.stopId}_${stop.stopSequence}" }
                        ) { index, stop ->
                            VehicleUpcomingStopRow(
                                stop = stop,
                                isFirst = index == 0,
                                isLast = index == info.upcomingStops.lastIndex,
                                nowTimeSec = nowTimeSec,
                                accentColor = accent,
                                earlyAccent = earlyAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleUpcomingStopRow(
    stop: VehicleUpcomingStop,
    isFirst: Boolean,
    isLast: Boolean,
    nowTimeSec: Int,
    accentColor: Color,
    earlyAccent: Color
) {
    val s = LocalStrings.current
    val deltaSec = stop.predictedArrivalSec - nowTimeSec
    val relLabel = when {
        deltaSec <= 30 -> "< 1 ${s.minShort}"
        else -> s.inMinutes(((deltaSec + 30) / 60).coerceAtLeast(1))
    }
    val hasDelayShift = stop.isRealtimePrediction && kotlin.math.abs(stop.delaySeconds) >= 60
    val timeColor = when {
        !stop.isRealtimePrediction -> MaterialTheme.colorScheme.onSurface
        stop.delaySeconds >= 60 -> DelayRed
        stop.delaySeconds <= -60 -> earlyAccent
        else -> LiveGreen
    }
    val dotColor = when {
        stop.isTerminus -> DelayAmber
        isFirst -> accentColor
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(14.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            if (!isFirst) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .width(2.dp)
                        .fillMaxHeight(0.5f)
                        .background(accentColor.copy(alpha = 0.45f))
                )
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .width(2.dp)
                        .fillMaxHeight(0.5f)
                        .background(accentColor.copy(alpha = 0.45f))
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(if (isFirst || stop.isTerminus) 10.dp else 7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stop.stopName,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isFirst || stop.isTerminus) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (stop.isTerminus) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = DelayAmber.copy(alpha = 0.16f),
                        border = BorderStroke(0.6.dp, DelayAmber.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = s.vehicleTerminusBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = DelayAmber,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(vertical = 5.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = relLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isFirst) FontWeight.Bold else FontWeight.SemiBold,
                color = timeColor,
                maxLines = 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (hasDelayShift) {
                    Text(
                        text = TimeFormatUtils.formatClock(stop.scheduledArrivalSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = TextDecoration.LineThrough,
                        maxLines = 1
                    )
                }
                Text(
                    text = TimeFormatUtils.formatClock(stop.predictedArrivalSec),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (hasDelayShift) timeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun LiveVehiclesMapView(
    localMapFile: File,
    isDarkTheme: Boolean,
    vehicles: List<EnrichedMapVehicle>,
    filterKey: String,
    selectedVehicle: SelectedMapVehicleInfo?,
    stopClusters: List<MapStopCluster>,
    selectedStopClusterId: String?,
    salesPoints: List<SalesPoint>,
    selectedSalesPointId: Int?,
    userLocation: UserLocation?,
    onMapReady: (MapLibreMap) -> Unit,
    onVehicleTapped: (String) -> Unit,
    onStopTapped: (String) -> Unit,
    onSalesPointTapped: (Int) -> Unit,
    onEmptyMapTapped: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnVehicleTapped by rememberUpdatedState(onVehicleTapped)
    val latestOnStopTapped by rememberUpdatedState(onStopTapped)
    val latestOnSalesPointTapped by rememberUpdatedState(onSalesPointTapped)
    val latestOnEmptyTapped by rememberUpdatedState(onEmptyMapTapped)
    val latestOnMapReady by rememberUpdatedState(onMapReady)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(30)
            MapLibrePowerHelper.enableOnDemandRendering(this)
        }
    }

    var mapInstance by remember(mapView) { mutableStateOf<MapLibreMap?>(null) }
    var activeStyle by remember(mapView) { mutableStateOf<Style?>(null) }
    var currentViewport by remember(mapView) { mutableStateOf<MapViewportBounds?>(null) }

    val listenerRefs = remember(mapView) {
        object {
            var moveStarted: MapLibreMap.OnCameraMoveStartedListener? = null
            var move: MapLibreMap.OnCameraMoveListener? = null
            var idle: MapLibreMap.OnCameraIdleListener? = null
            var click: MapLibreMap.OnMapClickListener? = null
        }
    }

    val lifecycleState = BindMapViewLifecycle(
        mapView = mapView,
        lifecycleOwner = lifecycleOwner,
        onBeforeDestroy = {
            activeStyle = null
            val m = mapInstance
            if (m != null) {
                listenerRefs.moveStarted?.let { runCatching { m.removeOnCameraMoveStartedListener(it) } }
                listenerRefs.move?.let { runCatching { m.removeOnCameraMoveListener(it) } }
                listenerRefs.idle?.let { runCatching { m.removeOnCameraIdleListener(it) } }
                listenerRefs.click?.let { runCatching { m.removeOnMapClickListener(it) } }
            }
            listenerRefs.moveStarted = null
            listenerRefs.move = null
            listenerRefs.idle = null
            listenerRefs.click = null
            mapInstance = null
        }
    )

    val cameraMoveSignals = remember(mapView) {
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }

    // Дебаунс обновления VisibleRegion во время сдвига/зума камеры (~120 мс), строго внутри STARTED
    LaunchedEffect(lifecycleOwner, mapView) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            cameraMoveSignals
                .debounce(MapViewportCuller.CAMERA_MOVE_DEBOUNCE_MS)
                .collect {
                    val m = mapInstance ?: return@collect
                    if (lifecycleState.isDestroyed) return@collect
                    runCatching {
                        val bounds = m.projection.visibleRegion.latLngBounds
                        currentViewport = MapViewportBounds.fromMapLibre(bounds, m.cameraPosition.zoom)
                    }
                }
        }
    }

    val showLandmarks = LocalShowMapLandmarks.current
    val maxMapFps = LocalMapMaxFps.current
    val latestMaxFps by rememberUpdatedState(maxMapFps)
    val styleJson = remember(localMapFile.absolutePath, isDarkTheme) {
        OfflineMapStyleHelper.buildOfflineMapStyleJson(localMapFile, isDarkTheme)
    }
    val styleKey = remember(styleJson, showLandmarks) { "$styleJson|$showLandmarks" }
    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 22.dp.toPx() } }
    var appliedStyleJson by remember(mapView) { mutableStateOf<String?>(null) }
    var initializedCamera by remember(mapView) { mutableStateOf(false) }
    var clickListenerAttached by remember(mapView) { mutableStateOf(false) }
    val overlayCache = remember(mapView) { LiveMapOverlayCache() }
    val salesPointsCache = remember(mapView) { SalesPointsMapLayerHelper.OverlayCache() }

    val latestShowLandmarks by rememberUpdatedState(showLandmarks)
    val latestIsDarkTheme by rememberUpdatedState(isDarkTheme)

    // Фоновая подготовка GeoJSON (Dispatchers.Default) + дедупликация сигнатур + VisibleRegion culling + dirty repaint
    LaunchedEffect(
        activeStyle,
        vehicles,
        filterKey,
        selectedVehicle,
        stopClusters,
        selectedStopClusterId,
        salesPoints,
        selectedSalesPointId,
        userLocation,
        currentViewport,
        isDarkTheme,
        localMapFile.absolutePath
    ) {
        val style = activeStyle ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        if (lifecycleState.isDestroyed || !style.isFullyLoaded) return@LaunchedEffect

        val hasStopsSource = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_STOPS) != null
        val hasRouteSource = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_ROUTE) != null
        val hasSelectedStopsSource = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_STOPS) != null
        val hasSelectedStopPinSource = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_STOP_PIN) != null
        val hasUserSource = style.getSourceAs<GeoJsonSource>(SOURCE_USER_LOC) != null
        val hasVehiclesSource = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_VEHICLES) != null

        val prepared = withContext(Dispatchers.Default) {
            prepareLiveMapGeoJsonBatch(
                isDarkTheme = isDarkTheme,
                vehicles = vehicles,
                filterKey = filterKey,
                selected = selectedVehicle,
                stopClusters = stopClusters,
                selectedStopClusterId = selectedStopClusterId,
                userLocation = userLocation,
                viewport = currentViewport,
                cache = overlayCache,
                hasStopsSource = hasStopsSource,
                hasRouteSource = hasRouteSource,
                hasSelectedStopsSource = hasSelectedStopsSource,
                hasSelectedStopPinSource = hasSelectedStopPinSource,
                hasUserSource = hasUserSource,
                hasVehiclesSource = hasVehiclesSource
            )
        }
        if (lifecycleState.isDestroyed || !style.isFullyLoaded) return@LaunchedEffect

        val anyChanged = applyPreparedLiveMapOverlay(
            style = style,
            isDarkTheme = isDarkTheme,
            hasGlyphs = localMapFile.exists(),
            prepared = prepared,
            cache = overlayCache,
            salesPoints = salesPoints,
            selectedSalesPointId = selectedSalesPointId,
            salesPointsCache = salesPointsCache,
            density = density.density
        )
        if (anyChanged) {
            MapLibrePowerHelper.requestDirtyRepaint(mapView, map)
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv ->
            if (lifecycleState.isDestroyed) return@AndroidView
            mv.getMapAsync { map ->
                if (lifecycleState.isDestroyed) return@getMapAsync
                if (mapInstance !== map) {
                    mapInstance = map
                    val marginPx = (8 * context.resources.displayMetrics.density).toInt()
                    val topOffsetPx = (128 * context.resources.displayMetrics.density).toInt()
                    OfflineMapStyleHelper.configureMapAttribution(
                        mapView = mv,
                        map = map,
                        gravity = android.view.Gravity.TOP or android.view.Gravity.START,
                        leftPx = marginPx,
                        topPx = topOffsetPx
                    )
                }
                latestOnMapReady(map)
                if (!initializedCamera) {
                    initializedCamera = true
                    val startLat = userLocation?.latitude ?: AppConfig.POZNAN_CENTER_LAT
                    val startLon = userLocation?.longitude ?: AppConfig.POZNAN_CENTER_LON
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(startLat, startLon))
                        .zoom(13.2)
                        .build()
                    runCatching {
                        val b = map.projection.visibleRegion.latLngBounds
                        currentViewport = MapViewportBounds.fromMapLibre(b, map.cameraPosition.zoom)
                    }
                    MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                }
                if (!clickListenerAttached) {
                    clickListenerAttached = true
                    val moveStartedListener = MapLibreMap.OnCameraMoveStartedListener {
                        mv.setMaximumFps(latestMaxFps)
                    }
                    val moveListener = MapLibreMap.OnCameraMoveListener {
                        cameraMoveSignals.tryEmit(Unit)
                    }
                    val idleListener = MapLibreMap.OnCameraIdleListener {
                        mv.setMaximumFps(30)
                        runCatching {
                            val bounds = map.projection.visibleRegion.latLngBounds
                            currentViewport = MapViewportBounds.fromMapLibre(bounds, map.cameraPosition.zoom)
                        }
                        MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                    }
                    val clickListener = MapLibreMap.OnMapClickListener { latLng ->
                        val screenPt = map.projection.toScreenLocation(latLng)
                        val hitBox = RectF(
                            screenPt.x - hitRadiusPx,
                            screenPt.y - hitRadiusPx,
                            screenPt.x + hitRadiusPx,
                            screenPt.y + hitRadiusPx
                        )
                        val vehHit = map.queryRenderedFeatures(hitBox, LAYER_ALL_VEHICLES).firstOrNull()
                        val vehicleId = vehHit?.getStringProperty("vehicleId")
                        if (!vehicleId.isNullOrBlank()) {
                            latestOnVehicleTapped(vehicleId)
                            return@OnMapClickListener true
                        }
                        val salesHit = SalesPointsMapLayerHelper.pickNearestSalesPointHit(map, screenPt, hitBox)
                        val stopHits = map.queryRenderedFeatures(
                            hitBox,
                            LAYER_SELECTED_STOPS,
                            LAYER_ALL_STOPS
                        )
                        val stopHit = if (stopHits.isNotEmpty()) {
                            pickNearestStopIdWithDist(map, screenPt, stopHits)
                        } else {
                            null
                        }
                        if (salesHit != null && (stopHit == null || salesHit.second <= stopHit.second)) {
                            latestOnSalesPointTapped(salesHit.first)
                            return@OnMapClickListener true
                        }
                        if (stopHit != null) {
                            latestOnStopTapped(stopHit.first)
                            return@OnMapClickListener true
                        }
                        latestOnEmptyTapped()
                        false
                    }
                    listenerRefs.moveStarted = moveStartedListener
                    listenerRefs.move = moveListener
                    listenerRefs.idle = idleListener
                    listenerRefs.click = clickListener
                    map.addOnCameraMoveStartedListener(moveStartedListener)
                    map.addOnCameraMoveListener(moveListener)
                    map.addOnCameraIdleListener(idleListener)
                    map.addOnMapClickListener(clickListener)
                }

                if (appliedStyleJson != styleKey) {
                    appliedStyleJson = styleKey
                    activeStyle = null
                    overlayCache.reset()
                    salesPointsCache.reset()
                    map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                        if (lifecycleState.isDestroyed) return@setStyle
                        if (latestShowLandmarks) {
                            OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, latestIsDarkTheme, density.density)
                        }
                        activeStyle = loadedStyle
                        runCatching {
                            val b = map.projection.visibleRegion.latLngBounds
                            currentViewport = MapViewportBounds.fromMapLibre(b, map.cameraPosition.zoom)
                        }
                        MapLibrePowerHelper.requestDirtyRepaint(mv, map)
                    }
                }
            }
        }
    )
}

private class LiveMapOverlayCache {
    val stopsTracker = GeoJsonSourceTracker()
    val routeTracker = GeoJsonSourceTracker()
    val selectedStopsTracker = GeoJsonSourceTracker()
    val selectedStopPinTracker = GeoJsonSourceTracker()
    val userLocTracker = GeoJsonSourceTracker()
    val vehiclesTracker = GeoJsonSourceTracker()

    fun reset() {
        stopsTracker.reset()
        routeTracker.reset()
        selectedStopsTracker.reset()
        selectedStopPinTracker.reset()
        userLocTracker.reset()
        vehiclesTracker.reset()
    }
}

private data class PreparedVehicleIconSpec(
    val iconId: String,
    val label: String,
    val isTram: Boolean,
    val colorHex: String,
    val isSelected: Boolean
)

private data class PreparedVehicleArrowSpec(
    val arrowIconId: String,
    val colorHex: String,
    val isSelected: Boolean
)

private data class PreparedLiveMapGeoJsonBatch(
    val stopsCollection: FeatureCollection?,
    val stopsSignature: Long,
    val routeCollection: FeatureCollection?,
    val routeSignature: Long,
    val selectedStopsCollection: FeatureCollection?,
    val selectedStopsSignature: Long,
    val selectedStopPinCollection: FeatureCollection?,
    val selectedStopPinSignature: Long,
    val userCollection: FeatureCollection?,
    val userSignature: Long,
    val vehiclesCollection: FeatureCollection?,
    val vehicleArrowsCollection: FeatureCollection?,
    val vehiclesSignature: Long,
    val vehicleIconSpecs: List<PreparedVehicleIconSpec>,
    val vehicleArrowSpecs: List<PreparedVehicleArrowSpec>
) {
    val hasAnyGeoJsonUpdate: Boolean
        get() = stopsCollection != null ||
            routeCollection != null ||
            selectedStopsCollection != null ||
            selectedStopPinCollection != null ||
            userCollection != null ||
            vehiclesCollection != null
}

private fun resolveLiveVehicleHex(v: EnrichedMapVehicle, isDarkTheme: Boolean): String = when {
    v.isNight -> "#EAEFF5"
    v.isTram -> if (isDarkTheme) "#34D399" else "#15803D"
    else -> if (isDarkTheme) "#38BDF8" else "#0284C7"
}

private fun prepareLiveMapGeoJsonBatch(
    isDarkTheme: Boolean,
    vehicles: List<EnrichedMapVehicle>,
    filterKey: String,
    selected: SelectedMapVehicleInfo?,
    stopClusters: List<MapStopCluster>,
    selectedStopClusterId: String?,
    userLocation: UserLocation?,
    viewport: MapViewportBounds?,
    cache: LiveMapOverlayCache,
    hasStopsSource: Boolean,
    hasRouteSource: Boolean,
    hasSelectedStopsSource: Boolean,
    hasSelectedStopPinSource: Boolean,
    hasUserSource: Boolean,
    hasVehiclesSource: Boolean
): PreparedLiveMapGeoJsonBatch {
    // 0. Остановки (обновляем только при изменении списка кластеров или темы)
    val stopsSig = MapGeoJsonDeduplicator.stopClustersSignature(stopClusters, isDarkTheme)
    val stopsCollection = if (cache.stopsTracker.needsUpdate(stopsSig, hasStopsSource)) {
        val tramStopColor = if (isDarkTheme) "#34D399" else "#15803D"
        val busStopColor = if (isDarkTheme) "#38BDF8" else "#0284C7"
        val railStopColor = if (isDarkTheme) "#F87171" else "#DC2626"
        val allStopFeatures = ArrayList<Feature>(stopClusters.size)
        for (c in stopClusters) {
            val stopColor = when {
                c.hasRail -> railStopColor
                c.hasTram -> tramStopColor
                else -> busStopColor
            }
            allStopFeatures.add(
                Feature.fromGeometry(Point.fromLngLat(c.longitude, c.latitude)).apply {
                    addStringProperty("stopId", c.clusterId)
                    addStringProperty("name", c.stopName)
                    addStringProperty("color", stopColor)
                }
            )
        }
        FeatureCollection.fromFeatures(allStopFeatures)
    } else {
        null
    }

    // 1. Линия и остановки выбранного борта
    val routeSig = MapGeoJsonDeduplicator.selectedRouteSignature(selected, isDarkTheme)
    val routeCollection = if (cache.routeTracker.needsUpdate(routeSig, hasRouteSource)) {
        val routeFeatures = if (selected != null && selected.routeCoordinates.size >= 2) {
            val pts = selected.routeCoordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            val selColor = resolveLiveVehicleHex(selected.vehicle, isDarkTheme)
            listOf(
                Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                    addStringProperty("color", selColor)
                }
            )
        } else {
            emptyList()
        }
        FeatureCollection.fromFeatures(routeFeatures)
    } else {
        null
    }

    val selectedStopsCollection = if (cache.selectedStopsTracker.needsUpdate(routeSig, hasSelectedStopsSource)) {
        val stopFeatures = if (selected != null) {
            val colorHex = resolveLiveVehicleHex(selected.vehicle, isDarkTheme)
            selected.routeStops.map { stop ->
                Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                    addStringProperty("color", colorHex)
                    addStringProperty("stopId", stop.stopId)
                }
            }
        } else {
            emptyList()
        }
        FeatureCollection.fromFeatures(stopFeatures)
    } else {
        null
    }

    // 2. Подсветка выбранной остановки
    val selectedStopPinSig = MapGeoJsonDeduplicator.selectedStopPinSignature(selectedStopClusterId, stopClusters)
    val selectedStopPinCollection = if (cache.selectedStopPinTracker.needsUpdate(selectedStopPinSig, hasSelectedStopPinSource)) {
        val selectedStopObj = if (!selectedStopClusterId.isNullOrBlank()) {
            stopClusters.firstOrNull { it.clusterId == selectedStopClusterId }
        } else {
            null
        }
        val pinFeatures = if (selectedStopObj != null) {
            listOf(Feature.fromGeometry(Point.fromLngLat(selectedStopObj.longitude, selectedStopObj.latitude)))
        } else {
            emptyList()
        }
        FeatureCollection.fromFeatures(pinFeatures)
    } else {
        null
    }

    // 3. Точка пользователя
    val userSig = MapGeoJsonDeduplicator.userLocationSignature(userLocation)
    val userCollection = if (cache.userLocTracker.needsUpdate(userSig, hasUserSource)) {
        val userFeatures = if (userLocation != null && !userLocation.isFallbackCenter) {
            listOf(Feature.fromGeometry(Point.fromLngLat(userLocation.longitude, userLocation.latitude)))
        } else {
            emptyList()
        }
        FeatureCollection.fromFeatures(userFeatures)
    } else {
        null
    }

    // 4. Живые маркеры транспорта с VisibleRegion culling (+18% буфер при zoom >= 13.5) и дедупликацией сигнатуры
    val selectedId = selected?.vehicle?.vehicleId
    val culledVehicles = MapViewportCuller.cullVehicles(
        vehicles = vehicles,
        viewport = viewport,
        selectedVehicleId = selectedId
    )
    val vehiclesSig = MapGeoJsonDeduplicator.vehiclesSignature(
        vehicles = culledVehicles,
        selectedVehicleId = selectedId,
        isDarkTheme = isDarkTheme,
        filterKey = filterKey
    )
    var vehicleIconSpecs: List<PreparedVehicleIconSpec> = emptyList()
    var vehicleArrowSpecs: List<PreparedVehicleArrowSpec> = emptyList()
    var vehicleArrowsCollection: FeatureCollection? = null
    val vehiclesCollection = if (cache.vehiclesTracker.needsUpdate(vehiclesSig, hasVehiclesSource)) {
        val ordered = if (selectedId != null) {
            culledVehicles.sortedBy { if (it.vehicleId == selectedId) 1 else 0 }
        } else {
            culledVehicles
        }
        val features = ArrayList<Feature>(ordered.size)
        val arrowFeatures = ArrayList<Feature>(ordered.size)
        val specsById = LinkedHashMap<String, PreparedVehicleIconSpec>(ordered.size)
        val arrowSpecsById = LinkedHashMap<String, PreparedVehicleArrowSpec>(12)
        for (v in ordered) {
            val isSelected = v.vehicleId == selectedId
            val vehColorHex = resolveLiveVehicleHex(v, isDarkTheme)
            val iconId = "lm_${if (v.isTram) "t" else "b"}_${vehColorHex.removePrefix("#")}_${if (isSelected) "s" else "n"}_${v.lineLabel}"
            if (iconId !in specsById) {
                specsById[iconId] = PreparedVehicleIconSpec(
                    iconId = iconId,
                    label = v.lineLabel,
                    isTram = v.isTram,
                    colorHex = vehColorHex,
                    isSelected = isSelected
                )
            }
            val pt = Point.fromLngLat(v.longitude, v.latitude)
            features.add(
                Feature.fromGeometry(pt).apply {
                    addStringProperty("icon", iconId)
                    addStringProperty("vehicleId", v.vehicleId)
                }
            )
            // Стрелка направления рисуется ТОЛЬКО при достоверно определённом bearingDegrees (включая 0f = север!)
            val bearingDeg = v.bearing
            if (bearingDeg != null && bearingDeg.isFinite() && bearingDeg in 0f..360f) {
                val arrowIconId = "lm_arr_${vehColorHex.removePrefix("#")}_${if (isSelected) "s" else "n"}"
                if (arrowIconId !in arrowSpecsById) {
                    arrowSpecsById[arrowIconId] = PreparedVehicleArrowSpec(
                        arrowIconId = arrowIconId,
                        colorHex = vehColorHex,
                        isSelected = isSelected
                    )
                }
                arrowFeatures.add(
                    Feature.fromGeometry(pt).apply {
                        addStringProperty("arrowIcon", arrowIconId)
                        addNumberProperty("bearing", bearingDeg)
                    }
                )
            }
        }
        vehicleIconSpecs = specsById.values.toList()
        vehicleArrowSpecs = arrowSpecsById.values.toList()
        vehicleArrowsCollection = FeatureCollection.fromFeatures(arrowFeatures)
        FeatureCollection.fromFeatures(features)
    } else {
        null
    }

    return PreparedLiveMapGeoJsonBatch(
        stopsCollection = stopsCollection,
        stopsSignature = stopsSig,
        routeCollection = routeCollection,
        routeSignature = routeSig,
        selectedStopsCollection = selectedStopsCollection,
        selectedStopsSignature = routeSig,
        selectedStopPinCollection = selectedStopPinCollection,
        selectedStopPinSignature = selectedStopPinSig,
        userCollection = userCollection,
        userSignature = userSig,
        vehiclesCollection = vehiclesCollection,
        vehicleArrowsCollection = vehicleArrowsCollection,
        vehiclesSignature = vehiclesSig,
        vehicleIconSpecs = vehicleIconSpecs,
        vehicleArrowSpecs = vehicleArrowSpecs
    )
}

private fun applyPreparedLiveMapOverlay(
    style: Style,
    isDarkTheme: Boolean,
    hasGlyphs: Boolean,
    prepared: PreparedLiveMapGeoJsonBatch,
    cache: LiveMapOverlayCache,
    salesPoints: List<SalesPoint>,
    selectedSalesPointId: Int?,
    salesPointsCache: SalesPointsMapLayerHelper.OverlayCache,
    density: Float
): Boolean {
    var anyChanged = false

    if (prepared.stopsCollection != null) {
        val existing = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_STOPS)
        if (existing != null) {
            existing.setGeoJson(prepared.stopsCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_ALL_STOPS, prepared.stopsCollection))
            style.addLayer(
                PyrMapMarkerHelper.createUnifiedStopCircleLayer(
                    layerId = LAYER_ALL_STOPS,
                    sourceId = SOURCE_ALL_STOPS,
                    minZoomLevel = 12.0f,
                    emphasized = false
                )
            )
            if (hasGlyphs) {
                style.addLayer(
                    SymbolLayer(LAYER_ALL_STOP_LABELS, SOURCE_ALL_STOPS).withProperties(
                        PropertyFactory.textField(Expression.get("name")),
                        PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                        PropertyFactory.textSize(10.5f),
                        PropertyFactory.textOffset(arrayOf(0f, 1.25f)),
                        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                        PropertyFactory.textColor(if (isDarkTheme) "#E2E8F0" else "#0F172A"),
                        PropertyFactory.textHaloColor(if (isDarkTheme) "#0B1215" else "#FFFFFF"),
                        PropertyFactory.textHaloWidth(1.4f),
                        PropertyFactory.textAllowOverlap(false),
                        PropertyFactory.textIgnorePlacement(false)
                    ).apply {
                        minZoom = 15.0f
                    }
                )
            }
        }
        cache.stopsTracker.markApplied(prepared.stopsSignature)
        anyChanged = true
    }

    if (prepared.routeCollection != null) {
        val existing = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_ROUTE)
        if (existing != null) {
            existing.setGeoJson(prepared.routeCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_SELECTED_ROUTE, prepared.routeCollection))
            style.addLayer(
                LineLayer(LAYER_SELECTED_ROUTE, SOURCE_SELECTED_ROUTE).withProperties(
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineOpacity(0.56f),
                    PropertyFactory.lineWidth(5.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }
        cache.routeTracker.markApplied(prepared.routeSignature)
        anyChanged = true
    }

    if (prepared.selectedStopsCollection != null) {
        val existing = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_STOPS)
        if (existing != null) {
            existing.setGeoJson(prepared.selectedStopsCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_SELECTED_STOPS, prepared.selectedStopsCollection))
            style.addLayer(
                PyrMapMarkerHelper.createUnifiedStopCircleLayer(
                    layerId = LAYER_SELECTED_STOPS,
                    sourceId = SOURCE_SELECTED_STOPS,
                    emphasized = false
                )
            )
        }
        cache.selectedStopsTracker.markApplied(prepared.selectedStopsSignature)
        anyChanged = true
    }

    if (prepared.selectedStopPinCollection != null) {
        val existing = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_STOP_PIN)
        if (existing != null) {
            existing.setGeoJson(prepared.selectedStopPinCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_SELECTED_STOP_PIN, prepared.selectedStopPinCollection))
            style.addLayer(
                PyrMapMarkerHelper.createSelectedStopHaloLayer(
                    layerId = LAYER_SELECTED_STOP_HALO,
                    sourceId = SOURCE_SELECTED_STOP_PIN,
                    accentHex = if (isDarkTheme) "#34D399" else "#15803D"
                )
            )
            style.addLayer(
                PyrMapMarkerHelper.createSelectedStopDotLayer(
                    layerId = LAYER_SELECTED_STOP_DOT,
                    sourceId = SOURCE_SELECTED_STOP_PIN
                )
            )
        }
        cache.selectedStopPinTracker.markApplied(prepared.selectedStopPinSignature)
        anyChanged = true
    }

    if (prepared.userCollection != null) {
        val existing = style.getSourceAs<GeoJsonSource>(SOURCE_USER_LOC)
        if (existing != null) {
            existing.setGeoJson(prepared.userCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_USER_LOC, prepared.userCollection))
            style.addLayer(
                CircleLayer(LAYER_USER_LOC, SOURCE_USER_LOC).withProperties(
                    PropertyFactory.circleRadius(7.0f),
                    PropertyFactory.circleColor("#D97706"),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(2.8f)
                )
            )
        }
        cache.userLocTracker.markApplied(prepared.userSignature)
        anyChanged = true
    }

    if (prepared.vehiclesCollection != null) {
        for (arrowSpec in prepared.vehicleArrowSpecs) {
            if (style.getImage(arrowSpec.arrowIconId) == null) {
                style.addImage(
                    arrowSpec.arrowIconId,
                    createVehicleDirectionPointerBitmap(
                        colorHex = arrowSpec.colorHex,
                        isSelected = arrowSpec.isSelected,
                        density = density
                    )
                )
            }
        }
        for (spec in prepared.vehicleIconSpecs) {
            if (style.getImage(spec.iconId) == null) {
                style.addImage(
                    spec.iconId,
                    createCompactVehicleBitmap(
                        label = spec.label,
                        isTram = spec.isTram,
                        colorHex = spec.colorHex,
                        isSelected = spec.isSelected,
                        density = density
                    )
                )
            }
        }

        // Внешний указатель направления движения (поворачивается по bearing с iconRotationAlignment = MAP)
        val arrowsCol = prepared.vehicleArrowsCollection ?: FeatureCollection.fromFeatures(emptyList())
        val existingArrows = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_VEHICLE_ARROWS)
        if (existingArrows != null) {
            existingArrows.setGeoJson(arrowsCol)
        } else {
            style.addSource(GeoJsonSource(SOURCE_ALL_VEHICLE_ARROWS, arrowsCol))
            style.addLayer(
                SymbolLayer(LAYER_ALL_VEHICLE_ARROWS, SOURCE_ALL_VEHICLE_ARROWS).withProperties(
                    PropertyFactory.iconImage(Expression.get("arrowIcon")),
                    PropertyFactory.iconRotate(Expression.get("bearing")),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true)
                )
            )
        }

        // Круглый значок с номером линии поверх стрелки — всегда горизонтальный и читаемый
        val existing = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_VEHICLES)
        if (existing != null) {
            existing.setGeoJson(prepared.vehiclesCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_ALL_VEHICLES, prepared.vehiclesCollection))
            style.addLayer(
                SymbolLayer(LAYER_ALL_VEHICLES, SOURCE_ALL_VEHICLES).withProperties(
                    PropertyFactory.iconImage(Expression.get("icon")),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true)
                )
            )
        }
        cache.vehiclesTracker.markApplied(prepared.vehiclesSignature)
        anyChanged = true
    }

    // 5. Слой билетоматов и пунктов продаж ZTM (minZoom = 15.5f, внутренний кэш в SalesPointsMapLayerHelper)
    val prevSalesSelected = salesPointsCache.lastSelectedId
    val prevSalesRef = salesPointsCache.lastPointsRef
    SalesPointsMapLayerHelper.renderSalesPointsLayer(
        style = style,
        points = salesPoints,
        isDarkTheme = isDarkTheme,
        density = density,
        selectedPointId = selectedSalesPointId,
        cache = salesPointsCache,
        belowLayerId = LAYER_ALL_VEHICLE_ARROWS
    )
    if (prevSalesSelected != salesPointsCache.lastSelectedId || prevSalesRef !== salesPointsCache.lastPointsRef) {
        anyChanged = true
    }

    return anyChanged
}

private fun pickNearestStopIdWithDist(
    map: MapLibreMap,
    tapScreenPt: android.graphics.PointF,
    features: List<Feature>
): Pair<String, Float>? {
    var bestId: String? = null
    var bestDistSq = Float.MAX_VALUE
    for (f in features) {
        val id = f.getStringProperty("stopId")?.takeIf { it.isNotBlank() } ?: continue
        val pt = f.geometry() as? Point
        if (pt != null) {
            val sp = map.projection.toScreenLocation(LatLng(pt.latitude(), pt.longitude()))
            val dx = sp.x - tapScreenPt.x
            val dy = sp.y - tapScreenPt.y
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestId = id
            }
        } else if (bestId == null) {
            bestId = id
            bestDistSq = 0f
        }
    }
    return bestId?.let { it to bestDistSq }
}

private fun createCompactVehicleBitmap(
    label: String,
    isTram: Boolean,
    colorHex: String,
    isSelected: Boolean,
    density: Float
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.4f)
    val baseSize = if (isSelected) 82f else 62f
    val size = (baseSize * scale).toInt().coerceAtLeast(48)
    val cx = size / 2f
    val cy = size / 2f
    val radius = size / 2f - (if (isSelected) 5.5f else 4f) * scale

    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val parsedBg = android.graphics.Color.parseColor(colorHex)
    val r = android.graphics.Color.red(parsedBg) / 255f
    val g = android.graphics.Color.green(parsedBg) / 255f
    val b = android.graphics.Color.blue(parsedBg) / 255f
    val isLightBg = (0.299f * r + 0.587f * g + 0.114f * b) > 0.52f
    val fgInt = if (isLightBg) android.graphics.Color.parseColor("#0B1215") else android.graphics.Color.WHITE
    val borderInt = when {
        isSelected -> android.graphics.Color.parseColor("#FBBF24")
        isLightBg -> android.graphics.Color.parseColor("#111827")
        else -> android.graphics.Color.WHITE
    }

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = parsedBg
        style = Paint.Style.FILL
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderInt
        style = Paint.Style.STROKE
        strokeWidth = (if (isSelected) 5.5f else 3.5f) * scale
    }
    canvas.drawCircle(cx, cy, radius, bgPaint)
    canvas.drawCircle(cx, cy, radius, borderPaint)

    // Залитая иконка автобуса/трамвая (Icons.Rounded) сверху + номер линии снизу
    val iconSize = (if (isSelected) 28f else 20f) * scale
    val iconTop = cy - radius + (if (isSelected) 9f else 6.5f) * scale
    drawTransitVectorIconOnCanvas(
        canvas = canvas,
        isTram = isTram,
        isRail = false,
        left = cx - iconSize / 2f,
        top = iconTop,
        sizePx = iconSize,
        tintColor = fgInt
    )

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgInt
        val baseFont = when {
            label.length >= 4 -> if (isSelected) 16.5f else 12.5f
            label.length == 3 -> if (isSelected) 20.5f else 15.5f
            else -> if (isSelected) 23f else 18f
        }
        textSize = baseFont * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val textY = cy + radius - (if (isSelected) 13.5f else 9.5f) * scale
    canvas.drawText(label, cx, textY, textPaint)

    return bitmap
}

/**
 * Компактный направленный треугольник-указатель по внешнему контуру значка транспорта (0° = строго вверх / север).
 * Рендерится в отдельном `SymbolLayer` с `iconRotate = bearing` и `iconRotationAlignment = MAP`,
 * чтобы номер маршрута на круглом значке всегда оставался строго горизонтальным.
 */
private fun createVehicleDirectionPointerBitmap(
    colorHex: String,
    isSelected: Boolean,
    density: Float
): Bitmap {
    val scale = (density / 2.5f).coerceIn(0.75f, 1.4f)
    val baseBadgeSize = if (isSelected) 82f else 62f
    val badgeRadius = (baseBadgeSize * scale) / 2f - (if (isSelected) 5.5f else 4f) * scale
    val arrowHeight = (if (isSelected) 19f else 15f) * scale
    val arrowHalfWidth = (if (isSelected) 12.5f else 9.5f) * scale
    val canvasSize = ((badgeRadius + arrowHeight + 6f * scale) * 2f).toInt().coerceAtLeast(72)
    val cx = canvasSize / 2f
    val cy = canvasSize / 2f

    val bitmap = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val parsedBg = android.graphics.Color.parseColor(colorHex)
    val r = android.graphics.Color.red(parsedBg) / 255f
    val g = android.graphics.Color.green(parsedBg) / 255f
    val b = android.graphics.Color.blue(parsedBg) / 255f
    val isLightBg = (0.299f * r + 0.587f * g + 0.114f * b) > 0.52f
    val fillInt = if (isSelected) android.graphics.Color.parseColor("#FBBF24") else parsedBg
    val strokeInt = if (isLightBg && !isSelected) android.graphics.Color.parseColor("#111827") else android.graphics.Color.WHITE

    val tipY = cy - badgeRadius - arrowHeight + 2.5f * scale
    val baseY = cy - badgeRadius + 3.5f * scale

    val path = Path().apply {
        moveTo(cx, tipY)
        lineTo(cx + arrowHalfWidth, baseY)
        lineTo(cx - arrowHalfWidth, baseY)
        close()
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillInt
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = strokeInt
        style = Paint.Style.STROKE
        strokeWidth = (if (isSelected) 3.4f else 2.6f) * scale
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(path, fillPaint)
    canvas.drawPath(path, strokePaint)
    return bitmap
}

private const val SOURCE_ALL_STOPS = "pyrtransit-livemap-all-stops-source"
private const val LAYER_ALL_STOPS = "pyrtransit-livemap-all-stops-layer"
private const val LAYER_ALL_STOP_LABELS = "pyrtransit-livemap-all-stops-labels-layer"
private const val SOURCE_SELECTED_ROUTE = "pyrtransit-livemap-route-source"
private const val LAYER_SELECTED_ROUTE = "pyrtransit-livemap-route-layer"
private const val SOURCE_SELECTED_STOPS = "pyrtransit-livemap-stops-source"
private const val LAYER_SELECTED_STOPS = "pyrtransit-livemap-stops-layer"
private const val SOURCE_SELECTED_STOP_PIN = "pyrtransit-livemap-selected-stop-pin-source"
private const val LAYER_SELECTED_STOP_HALO = "pyrtransit-livemap-selected-stop-halo-layer"
private const val LAYER_SELECTED_STOP_DOT = "pyrtransit-livemap-selected-stop-dot-layer"
private const val SOURCE_USER_LOC = "pyrtransit-livemap-user-source"
private const val LAYER_USER_LOC = "pyrtransit-livemap-user-layer"
private const val SOURCE_ALL_VEHICLE_ARROWS = "pyrtransit-livemap-vehicle-arrows-source"
private const val LAYER_ALL_VEHICLE_ARROWS = "pyrtransit-livemap-vehicle-arrows-layer"
private const val SOURCE_ALL_VEHICLES = "pyrtransit-livemap-vehicles-source"
private const val LAYER_ALL_VEHICLES = "pyrtransit-livemap-vehicles-layer"
