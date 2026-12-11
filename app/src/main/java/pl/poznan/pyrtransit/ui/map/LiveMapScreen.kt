package pl.poznan.pyrtransit.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Tram
import pl.poznan.pyrtransit.ui.components.drawTransitVectorIconOnCanvas
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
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
import pl.poznan.pyrtransit.data.location.UserLocation
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.routing.MapStopCluster
import pl.poznan.pyrtransit.ui.components.DirectionArrowIcon
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.components.LocalMapMaxFps
import pl.poznan.pyrtransit.ui.components.LocalShowMapLandmarks
import pl.poznan.pyrtransit.ui.components.OfflineMapStyleHelper
import pl.poznan.pyrtransit.ui.components.RealtimeStatusBadge
import pl.poznan.pyrtransit.ui.components.SalesPointBottomCard
import pl.poznan.pyrtransit.ui.components.SalesPointsMapLayerHelper
import pl.poznan.pyrtransit.ui.components.VehicleEquipmentChipsRow
import pl.poznan.pyrtransit.ui.components.VehicleFleetNumberPill
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.liveMapTapStopOrVehicleHint
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.NightBusOnWhite
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import java.io.File

@Composable
fun LiveMapScreen(
    viewModel: LiveMapViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val realtimeStatus by viewModel.realtimeStatus.collectAsStateWithLifecycle()
    val s = LocalStrings.current

    LaunchedEffect(Unit) {
        viewModel.refreshLocalMapFile()
    }
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isGlass = isLiquidGlassTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Полноэкранная оффлайн-карта со всем живым транспортом, объединёнными остановками и полупрозрачной линией маршрута
        LiveVehiclesMapView(
            localMapFile = state.localMapFile,
            isDarkTheme = isDarkTheme,
            vehicles = state.filteredVehicles,
            selectedVehicle = state.selectedVehicle,
            stopClusters = state.visibleStopClusters,
            selectedStopClusterId = state.selectedStopClusterId,
            salesPoints = state.salesPoints,
            selectedSalesPointId = state.selectedSalesPoint?.id,
            userLocation = state.userLocation,
            onMapReady = { map -> mapRef = map },
            onVehicleTapped = { vehicleId -> viewModel.selectVehicleById(vehicleId) },
            onStopTapped = { stopOrClusterId -> viewModel.selectStopById(stopOrClusterId) },
            onSalesPointTapped = { pointId -> viewModel.selectSalesPointById(pointId) },
            onEmptyMapTapped = { viewModel.clearSelection() },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Верхняя панель: поиск по линии, статус Live и фильтры (Все / Трамваи / Автобусы)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassSurface(
                originalShape = RoundedCornerShape(14.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                originalShadowElevation = 6.dp,
                originalBorder = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant),
                variant = GlassSurfaceVariant.ELEVATED,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (state.lineQuery.isEmpty()) {
                            Text(
                                text = s.liveMapSearchHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = state.lineQuery,
                            onValueChange = viewModel::onLineQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.lineQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.onLineQueryChange("") },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = s.clear,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    RealtimeStatusBadge(status = realtimeStatus)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val chipColors = FilterChipDefaults.filterChipColors(
                    containerColor = if (isGlass) glassPalette.glassSurfaceElevated else MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                )
                FilterChip(
                    selected = state.filter == LiveMapVehicleFilter.ALL,
                    onClick = { viewModel.setFilter(LiveMapVehicleFilter.ALL) },
                    label = {
                        Text(
                            text = "${s.filterAll} (${state.allVehicles.size})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = chipColors
                )
                FilterChip(
                    selected = state.filter == LiveMapVehicleFilter.TRAMS,
                    onClick = { viewModel.setFilter(LiveMapVehicleFilter.TRAMS) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Tram, contentDescription = null, modifier = Modifier.size(15.dp))
                    },
                    label = {
                        Text(
                            text = s.filterTrams,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = chipColors
                )
                FilterChip(
                    selected = state.filter == LiveMapVehicleFilter.BUSES,
                    onClick = { viewModel.setFilter(LiveMapVehicleFilter.BUSES) },
                    leadingIcon = {
                        Icon(Icons.Rounded.DirectionsBus, contentDescription = null, modifier = Modifier.size(15.dp))
                    },
                    label = {
                        Text(
                            text = s.filterBuses,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = chipColors
                )
            }
        }

        // 3. Правые кнопки: Моя геопозиция и Обновить
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isGlass) {
                GlassSurface(
                    onClick = {
                        viewModel.refreshUserLocation { loc ->
                            mapRef?.animateCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder()
                                        .target(LatLng(loc.latitude, loc.longitude))
                                        .zoom(14.5)
                                        .build()
                                ),
                                450
                            )
                        }
                    },
                    glassShape = CircleShape,
                    variant = GlassSurfaceVariant.ELEVATED,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.MyLocation,
                            contentDescription = s.myLocation,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                GlassSurface(
                    onClick = { viewModel.refreshNow() },
                    glassShape = CircleShape,
                    variant = GlassSurfaceVariant.ELEVATED,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = s.refresh,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            } else {
                SmallFloatingActionButton(
                    onClick = {
                        viewModel.refreshUserLocation { loc ->
                            mapRef?.animateCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder()
                                        .target(LatLng(loc.latitude, loc.longitude))
                                        .zoom(14.5)
                                        .build()
                                ),
                                450
                            )
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = s.myLocation)
                }
                SmallFloatingActionButton(
                    onClick = { viewModel.refreshNow() },
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = s.refresh)
                }
            }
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
            GlassSurface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + floatingBottom),
                originalShape = RoundedCornerShape(50),
                glassShape = RoundedCornerShape(50),
                originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                originalBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                variant = GlassSurfaceVariant.ELEVATED
            ) {
                Text(
                    text = if (state.allVehicles.isEmpty() && state.allStopClusters.isEmpty() && realtimeStatus is RealtimeStatus.Offline) {
                        s.liveMapNoVehicles
                    } else {
                        s.liveMapTapStopOrVehicleHint
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // 5. Интерактивное виртуальное табло остановки
        val stopBoard = state.selectedStopBoard
        if (stopBoard != null) {
            StopBoardBottomSheet(
                board = stopBoard,
                selectedLineFilter = state.selectedStopLineFilter,
                onDismiss = { viewModel.closeStopBoard() },
                onRefreshSilent = { viewModel.refreshSelectedStopBoard(silent = true) },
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

    val delayMin = info.vehicle.delaySeconds / 60
    val (scheduleStatusText, statusColor) = when {
        delayMin >= 1 -> s.vehicleLateBy(delayMin) to DelayRed
        delayMin <= -1 -> s.vehicleEarlyBy(-delayMin) to DelayAmber
        else -> s.vehicleOnSchedule to LiveGreen
    }

    val accentHex = when {
        info.vehicle.isNight -> "#EAEFF5"
        info.vehicle.isTram -> if (MaterialTheme.colorScheme.background.luminance() < 0.5f) "#34D399" else "#15803D"
        else -> if (MaterialTheme.colorScheme.background.luminance() < 0.5f) "#38BDF8" else "#0284C7"
    }
    val accent = Color(android.graphics.Color.parseColor(accentHex))
    val isLightAccent = accent.luminance() > 0.42f

    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        originalShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
        glassShape = RoundedCornerShape(24.dp),
        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        originalShadowElevation = 10.dp,
        originalBorder = BorderStroke(1.1.dp, accent.copy(alpha = 0.72f)),
        variant = GlassSurfaceVariant.ELEVATED,
        glassAccentColor = accent
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(34.dp)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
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
        }
    }
}

@Composable
private fun LiveVehiclesMapView(
    localMapFile: File?,
    isDarkTheme: Boolean,
    vehicles: List<EnrichedMapVehicle>,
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
        }
    }
    val lifecycleState = remember(mapView) {
        object {
            var started = false
            var resumed = false
            var destroyed = false
        }
    }
    DisposableEffect(mapView) {
        onDispose {
            if (!lifecycleState.destroyed) {
                lifecycleState.destroyed = true
                if (lifecycleState.resumed) {
                    lifecycleState.resumed = false
                    mapView.onPause()
                }
                if (lifecycleState.started) {
                    lifecycleState.started = false
                    mapView.onStop()
                }
                mapView.onDestroy()
            }
        }
    }
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            if (lifecycleState.destroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> if (!lifecycleState.started) {
                    lifecycleState.started = true
                    mapView.onStart()
                }
                Lifecycle.Event.ON_RESUME -> if (!lifecycleState.resumed) {
                    if (!lifecycleState.started) {
                        lifecycleState.started = true
                        mapView.onStart()
                    }
                    lifecycleState.resumed = true
                    mapView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> if (lifecycleState.resumed) {
                    lifecycleState.resumed = false
                    mapView.onPause()
                }
                Lifecycle.Event.ON_STOP -> if (lifecycleState.started) {
                    if (lifecycleState.resumed) {
                        lifecycleState.resumed = false
                        mapView.onPause()
                    }
                    lifecycleState.started = false
                    mapView.onStop()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val showLandmarks = LocalShowMapLandmarks.current
    val maxMapFps = LocalMapMaxFps.current
    val latestMaxFps by rememberUpdatedState(maxMapFps)
    val styleJson = remember(localMapFile?.absolutePath, isDarkTheme) {
        OfflineMapStyleHelper.buildOfflineMapStyleJson(localMapFile, isDarkTheme)
    }
    val styleKey = remember(styleJson, showLandmarks) { "$styleJson|$showLandmarks" }
    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 22.dp.toPx() } }
    var appliedStyleJson by remember(mapView) { mutableStateOf<String?>(null) }
    var initializedCamera by remember(mapView) { mutableStateOf(false) }
    var clickListenerAttached by remember(mapView) { mutableStateOf(false) }
    val stopsRenderCache = remember(mapView) { StopsOverlayCache() }
    val salesPointsCache = remember(mapView) { SalesPointsMapLayerHelper.OverlayCache() }

    val latestVehicles by rememberUpdatedState(vehicles)
    val latestSelectedVehicle by rememberUpdatedState(selectedVehicle)
    val latestStopClusters by rememberUpdatedState(stopClusters)
    val latestSelectedStopClusterId by rememberUpdatedState(selectedStopClusterId)
    val latestSalesPoints by rememberUpdatedState(salesPoints)
    val latestSelectedSalesPointId by rememberUpdatedState(selectedSalesPointId)
    val latestUserLocation by rememberUpdatedState(userLocation)
    val latestShowLandmarks by rememberUpdatedState(showLandmarks)
    val latestIsDarkTheme by rememberUpdatedState(isDarkTheme)

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv ->
            if (lifecycleState.destroyed) return@AndroidView
            mv.getMapAsync { map ->
                if (lifecycleState.destroyed) return@getMapAsync
                latestOnMapReady(map)
                if (!initializedCamera) {
                    initializedCamera = true
                    val startLat = userLocation?.latitude ?: AppConfig.POZNAN_CENTER_LAT
                    val startLon = userLocation?.longitude ?: AppConfig.POZNAN_CENTER_LON
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(startLat, startLon))
                        .zoom(13.2)
                        .build()
                }
                if (!clickListenerAttached) {
                    clickListenerAttached = true
                    map.addOnCameraMoveStartedListener {
                        mv.setMaximumFps(latestMaxFps)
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
                        val vehHit = map.queryRenderedFeatures(hitBox, LAYER_ALL_VEHICLES).firstOrNull()
                        val vehicleId = vehHit?.getStringProperty("vehicleId")
                        if (!vehicleId.isNullOrBlank()) {
                            latestOnVehicleTapped(vehicleId)
                            return@addOnMapClickListener true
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
                            return@addOnMapClickListener true
                        }
                        if (stopHit != null) {
                            latestOnStopTapped(stopHit.first)
                            return@addOnMapClickListener true
                        }
                        latestOnEmptyTapped()
                        false
                    }
                }

                val currentStyle = map.style
                if (appliedStyleJson != styleKey) {
                    appliedStyleJson = styleKey
                    stopsRenderCache.reset()
                    salesPointsCache.reset()
                    map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                        if (lifecycleState.destroyed) return@setStyle
                        if (latestShowLandmarks) {
                            OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, latestIsDarkTheme, density.density)
                        }
                        renderLiveMapOverlay(
                            style = loadedStyle,
                            isDarkTheme = latestIsDarkTheme,
                            hasGlyphs = localMapFile != null && localMapFile.exists(),
                            vehicles = latestVehicles,
                            selected = latestSelectedVehicle,
                            stopClusters = latestStopClusters,
                            selectedStopClusterId = latestSelectedStopClusterId,
                            stopsCache = stopsRenderCache,
                            salesPoints = latestSalesPoints,
                            selectedSalesPointId = latestSelectedSalesPointId,
                            salesPointsCache = salesPointsCache,
                            userLocation = latestUserLocation,
                            density = density.density
                        )
                    }
                } else if (currentStyle != null && currentStyle.isFullyLoaded) {
                    renderLiveMapOverlay(
                        style = currentStyle,
                        isDarkTheme = isDarkTheme,
                        hasGlyphs = localMapFile != null && localMapFile.exists(),
                        vehicles = vehicles,
                        selected = selectedVehicle,
                        stopClusters = stopClusters,
                        selectedStopClusterId = selectedStopClusterId,
                        stopsCache = stopsRenderCache,
                        salesPoints = salesPoints,
                        selectedSalesPointId = selectedSalesPointId,
                        salesPointsCache = salesPointsCache,
                        userLocation = userLocation,
                        density = density.density
                    )
                }
            }
        }
    )
}

private class StopsOverlayCache {
    var lastStopsRef: List<MapStopCluster>? = null
    var lastDarkTheme: Boolean? = null

    fun reset() {
        lastStopsRef = null
        lastDarkTheme = null
    }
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

private fun renderLiveMapOverlay(
    style: Style,
    isDarkTheme: Boolean,
    hasGlyphs: Boolean,
    vehicles: List<EnrichedMapVehicle>,
    selected: SelectedMapVehicleInfo?,
    stopClusters: List<MapStopCluster>,
    selectedStopClusterId: String?,
    stopsCache: StopsOverlayCache,
    salesPoints: List<SalesPoint>,
    selectedSalesPointId: Int?,
    salesPointsCache: SalesPointsMapLayerHelper.OverlayCache,
    userLocation: UserLocation?,
    density: Float
) {
    fun resolveVehicleHex(v: EnrichedMapVehicle): String = when {
        v.isNight -> "#EAEFF5"
        v.isTram -> if (isDarkTheme) "#34D399" else "#15803D"
        else -> if (isDarkTheme) "#38BDF8" else "#0284C7"
    }

    // 0. Объединённые остановки общественного транспорта (1 кружок на одно название)
    val existingAllStopsSource = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_STOPS)
    val needsStopsUpdate = existingAllStopsSource == null ||
        stopsCache.lastStopsRef !== stopClusters ||
        stopsCache.lastDarkTheme != isDarkTheme
    if (needsStopsUpdate) {
        stopsCache.lastStopsRef = stopClusters
        stopsCache.lastDarkTheme = isDarkTheme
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
        val allStopsCollection = FeatureCollection.fromFeatures(allStopFeatures)
        if (existingAllStopsSource != null) {
            existingAllStopsSource.setGeoJson(allStopsCollection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_ALL_STOPS, allStopsCollection))
            style.addLayer(
                CircleLayer(LAYER_ALL_STOPS, SOURCE_ALL_STOPS).withProperties(
                    PropertyFactory.circleRadius(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(12.0, 4.2f),
                            Expression.stop(14.0, 6.2f),
                            Expression.stop(16.5, 8.0f)
                        )
                    ),
                    PropertyFactory.circleColor(if (isDarkTheme) "#0F172A" else "#FFFFFF"),
                    PropertyFactory.circleOpacity(0.96f),
                    PropertyFactory.circleStrokeColor(Expression.get("color")),
                    PropertyFactory.circleStrokeWidth(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(12.0, 1.8f),
                            Expression.stop(14.5, 2.6f)
                        )
                    )
                ).apply {
                    minZoom = 12.0f
                }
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
    }

    // 1. Полупрозрачная линия маршрута выбранного автобуса/трамвая
    val routeFeatures = if (selected != null && selected.routeCoordinates.size >= 2) {
        val pts = selected.routeCoordinates.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        val selColor = resolveVehicleHex(selected.vehicle)
        listOf(
            Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                addStringProperty("color", selColor)
            }
        )
    } else {
        emptyList()
    }
    val routeCollection = FeatureCollection.fromFeatures(routeFeatures)
    val existingRouteSource = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_ROUTE)
    if (existingRouteSource != null) {
        existingRouteSource.setGeoJson(routeCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_SELECTED_ROUTE, routeCollection))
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

    // 2. Остановки вдоль выбранного маршрута
    val stopFeatures = if (selected != null) {
        val colorHex = resolveVehicleHex(selected.vehicle)
        selected.routeStops.map { stop ->
            Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                addStringProperty("color", colorHex)
                addStringProperty("stopId", stop.stopId)
            }
        }
    } else {
        emptyList()
    }
    val stopCollection = FeatureCollection.fromFeatures(stopFeatures)
    val existingStopsSource = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_STOPS)
    if (existingStopsSource != null) {
        existingStopsSource.setGeoJson(stopCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_SELECTED_STOPS, stopCollection))
        style.addLayer(
            CircleLayer(LAYER_SELECTED_STOPS, SOURCE_SELECTED_STOPS).withProperties(
                PropertyFactory.circleRadius(4.2f),
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleOpacity(0.85f),
                PropertyFactory.circleStrokeColor(Expression.get("color")),
                PropertyFactory.circleStrokeWidth(2.2f)
            )
        )
    }

    // 2b. Подсветка выбранной остановки, для которой открыто табло
    val selectedStopObj = if (!selectedStopClusterId.isNullOrBlank()) {
        stopClusters.firstOrNull { it.clusterId == selectedStopClusterId }
    } else {
        null
    }
    val selectedStopPinFeatures = if (selectedStopObj != null) {
        listOf(Feature.fromGeometry(Point.fromLngLat(selectedStopObj.longitude, selectedStopObj.latitude)))
    } else {
        emptyList()
    }
    val selectedStopPinCollection = FeatureCollection.fromFeatures(selectedStopPinFeatures)
    val existingSelectedStopPin = style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_STOP_PIN)
    if (existingSelectedStopPin != null) {
        existingSelectedStopPin.setGeoJson(selectedStopPinCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_SELECTED_STOP_PIN, selectedStopPinCollection))
        style.addLayer(
            CircleLayer(LAYER_SELECTED_STOP_HALO, SOURCE_SELECTED_STOP_PIN).withProperties(
                PropertyFactory.circleRadius(14.0f),
                PropertyFactory.circleColor("#FBBF24"),
                PropertyFactory.circleOpacity(0.28f)
            )
        )
        style.addLayer(
            CircleLayer(LAYER_SELECTED_STOP_DOT, SOURCE_SELECTED_STOP_PIN).withProperties(
                PropertyFactory.circleRadius(7.8f),
                PropertyFactory.circleColor("#FBBF24"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2.6f)
            )
        )
    }

    // 3. Точка местоположения пользователя
    val userFeatures = if (userLocation != null && !userLocation.isFallbackCenter) {
        listOf(Feature.fromGeometry(Point.fromLngLat(userLocation.longitude, userLocation.latitude)))
    } else {
        emptyList()
    }
    val userCollection = FeatureCollection.fromFeatures(userFeatures)
    val existingUserSource = style.getSourceAs<GeoJsonSource>(SOURCE_USER_LOC)
    if (existingUserSource != null) {
        existingUserSource.setGeoJson(userCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_USER_LOC, userCollection))
        style.addLayer(
            CircleLayer(LAYER_USER_LOC, SOURCE_USER_LOC).withProperties(
                PropertyFactory.circleRadius(7.0f),
                PropertyFactory.circleColor("#D97706"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2.8f)
            )
        )
    }

    // 4. Все активные автобусы и трамваи в реальном времени
    val selectedId = selected?.vehicle?.vehicleId
    val vehicleFeatures = ArrayList<Feature>(vehicles.size)
    // Отрисовываем выбранную машину последней, чтобы она была поверх остальных
    val ordered = if (selectedId != null) {
        vehicles.sortedBy { if (it.vehicleId == selectedId) 1 else 0 }
    } else {
        vehicles
    }
    for (v in ordered) {
        val isSelected = v.vehicleId == selectedId
        val vehColorHex = resolveVehicleHex(v)
        val iconId = "lm_${if (v.isTram) "t" else "b"}_${vehColorHex.removePrefix("#")}_${if (isSelected) "s" else "n"}_${v.lineLabel}"
        if (style.getImage(iconId) == null) {
            style.addImage(
                iconId,
                createCompactVehicleBitmap(
                    label = v.lineLabel,
                    isTram = v.isTram,
                    colorHex = vehColorHex,
                    isSelected = isSelected,
                    density = density
                )
            )
        }
        vehicleFeatures.add(
            Feature.fromGeometry(Point.fromLngLat(v.longitude, v.latitude)).apply {
                addStringProperty("icon", iconId)
                addStringProperty("vehicleId", v.vehicleId)
            }
        )
    }
    val vehicleCollection = FeatureCollection.fromFeatures(vehicleFeatures)
    val existingVehSource = style.getSourceAs<GeoJsonSource>(SOURCE_ALL_VEHICLES)
    if (existingVehSource != null) {
        existingVehSource.setGeoJson(vehicleCollection)
    } else {
        style.addSource(GeoJsonSource(SOURCE_ALL_VEHICLES, vehicleCollection))
        style.addLayer(
            SymbolLayer(LAYER_ALL_VEHICLES, SOURCE_ALL_VEHICLES).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    // 5. Слой билетоматов и пунктов продаж ZTM (minZoom = 15.5f, только при сильном приближении)
    SalesPointsMapLayerHelper.renderSalesPointsLayer(
        style = style,
        points = salesPoints,
        isDarkTheme = isDarkTheme,
        density = density,
        selectedPointId = selectedSalesPointId,
        cache = salesPointsCache,
        belowLayerId = LAYER_ALL_VEHICLES
    )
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

private const val SOURCE_ALL_STOPS = "offdojade-livemap-all-stops-source"
private const val LAYER_ALL_STOPS = "offdojade-livemap-all-stops-layer"
private const val LAYER_ALL_STOP_LABELS = "offdojade-livemap-all-stops-labels-layer"
private const val SOURCE_SELECTED_ROUTE = "offdojade-livemap-route-source"
private const val LAYER_SELECTED_ROUTE = "offdojade-livemap-route-layer"
private const val SOURCE_SELECTED_STOPS = "offdojade-livemap-stops-source"
private const val LAYER_SELECTED_STOPS = "offdojade-livemap-stops-layer"
private const val SOURCE_SELECTED_STOP_PIN = "offdojade-livemap-selected-stop-pin-source"
private const val LAYER_SELECTED_STOP_HALO = "offdojade-livemap-selected-stop-halo-layer"
private const val LAYER_SELECTED_STOP_DOT = "offdojade-livemap-selected-stop-dot-layer"
private const val SOURCE_USER_LOC = "offdojade-livemap-user-source"
private const val LAYER_USER_LOC = "offdojade-livemap-user-layer"
private const val SOURCE_ALL_VEHICLES = "offdojade-livemap-vehicles-source"
private const val LAYER_ALL_VEHICLES = "offdojade-livemap-vehicles-layer"
