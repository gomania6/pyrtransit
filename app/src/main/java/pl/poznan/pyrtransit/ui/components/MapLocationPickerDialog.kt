package pl.poznan.pyrtransit.ui.components

import android.graphics.RectF
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.rounded.Commute
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.location.ReverseGeocoder
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.routing.StaticStopTimetable
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.map.MapLibrePowerHelper
import pl.poznan.pyrtransit.ui.map.PyrMapMarkerHelper
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import java.io.File
import java.util.Locale

private const val SOURCE_PICKER_STOPS = "offdojade-picker-stops-source"
private const val LAYER_PICKER_STOPS = "offdojade-picker-stops-layer"

private const val SOURCE_TIMETABLE_LINE = "offdojade-timetable-line-source"
private const val LAYER_TIMETABLE_LINE = "offdojade-timetable-line-layer"
private const val SOURCE_TIMETABLE_STOPS = "offdojade-timetable-stops-source"
private const val LAYER_TIMETABLE_STOPS = "offdojade-timetable-stops-layer"

/**
 * Полноэкранный диалог выбора остановки или произвольной точки на оффлайн-карте.
 */
@Composable
fun MapLocationPickerDialog(
    title: String,
    localMapFile: File?,
    initialLat: Double,
    initialLon: Double,
    stopGroups: List<StopGroup>,
    onReverseGeocode: (suspend (Double, Double) -> AddressResult)? = null,
    onPickStop: (StopGroup) -> Unit,
    onPickLocation: (AddressResult) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var centerLatLng by remember { mutableStateOf(LatLng(initialLat, initialLon)) }
    var tappedStop by remember { mutableStateOf<StopGroup?>(null) }
    var snappedStop by remember {
        mutableStateOf(
            ReverseGeocoder.findNearestStopWithin(
                initialLat,
                initialLon,
                stopGroups,
                ReverseGeocoder.STOP_SNAP_RADIUS_METERS
            )
        )
    }
    var hasUserInteracted by remember { mutableStateOf(false) }
    var lastHapticStopId by remember { mutableStateOf<String?>(null) }
    var resolvedAddress by remember { mutableStateOf<AddressResult?>(null) }
    var isResolvingAddress by remember { mutableStateOf(false) }

    val activeStop = tappedStop ?: snappedStop

    // Пересчитываем «примагниченную» остановку, когда список остановок догрузился
    LaunchedEffect(stopGroups) {
        if (tappedStop == null) {
            snappedStop = ReverseGeocoder.findNearestStopWithin(
                centerLatLng.latitude,
                centerLatLng.longitude,
                stopGroups,
                ReverseGeocoder.STOP_SNAP_RADIUS_METERS
            )
        }
    }

    // Лёгкий тактильный отклик при попадании прицела в радиус 20 м от остановки (или тапе по ней)
    LaunchedEffect(activeStop?.primaryStopId) {
        val currentId = activeStop?.primaryStopId
        if (currentId == null) {
            lastHapticStopId = null
        } else if (hasUserInteracted && currentId != lastHapticStopId) {
            lastHapticStopId = currentId
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Обратный геокодинг ближайшего адреса запускаем только если в радиусе 20 м нет остановки
    LaunchedEffect(centerLatLng, activeStop?.primaryStopId, onReverseGeocode) {
        if (activeStop != null || onReverseGeocode == null) {
            isResolvingAddress = false
            return@LaunchedEffect
        }
        isResolvingAddress = true
        val res = runCatching {
            onReverseGeocode(centerLatLng.latitude, centerLatLng.longitude)
        }.getOrNull()
        resolvedAddress = res
        isResolvingAddress = false
    }

    val stopsById = remember(stopGroups) { stopGroups.associateBy { it.primaryStopId } }
    val latestStopsById by rememberUpdatedState(stopsById)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(30)
            MapLibrePowerHelper.enableOnDemandRendering(this)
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
    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 24.dp.toPx() } }
    var styleInitialized by remember { mutableStateOf(false) }
    var renderedStopGroups by remember { mutableStateOf<List<StopGroup>?>(null) }
    val latestStopGroups by rememberUpdatedState(stopGroups)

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
                        val leftPx = (8 * context.resources.displayMetrics.density).toInt()
                        val topPx = (76 * context.resources.displayMetrics.density).toInt()
                        OfflineMapStyleHelper.configureMapAttribution(
                            map = map,
                            gravity = android.view.Gravity.TOP or android.view.Gravity.START,
                            leftPx = leftPx,
                            topPx = topPx
                        )
                        fun syncStopsSource(style: Style, groups: List<StopGroup>) {
                            if (renderedStopGroups === groups && style.getSource(SOURCE_PICKER_STOPS) != null) return
                            renderedStopGroups = groups
                            val features = groups.map { stop ->
                                Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                                    addStringProperty("id", stop.primaryStopId)
                                    addStringProperty("name", stop.displayName)
                                }
                            }
                            val collection = FeatureCollection.fromFeatures(features)
                            val existing = style.getSourceAs<GeoJsonSource>(SOURCE_PICKER_STOPS)
                            if (existing != null) {
                                existing.setGeoJson(collection)
                            } else {
                                style.addSource(GeoJsonSource(SOURCE_PICKER_STOPS, collection))
                                style.addLayer(
                                    PyrMapMarkerHelper.createUnifiedStopCircleLayer(
                                        layerId = LAYER_PICKER_STOPS,
                                        sourceId = SOURCE_PICKER_STOPS,
                                        minZoomLevel = 13.0f,
                                        emphasized = false
                                    )
                                )
                            }
                        }

                        if (!styleInitialized) {
                            styleInitialized = true
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(initialLat, initialLon))
                                .zoom(14.0)
                                .build()

                            map.addOnCameraMoveStartedListener { reason ->
                                mv.setMaximumFps(latestMaxFps)
                                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                                    hasUserInteracted = true
                                    tappedStop = null
                                }
                            }
                            map.addOnCameraMoveListener {
                                if (tappedStop == null) {
                                    map.cameraPosition.target?.let { target ->
                                        snappedStop = ReverseGeocoder.findNearestStopWithin(
                                            target.latitude,
                                            target.longitude,
                                            latestStopGroups,
                                            ReverseGeocoder.STOP_SNAP_RADIUS_METERS
                                        )
                                    }
                                }
                            }
                            map.addOnCameraIdleListener {
                                mv.setMaximumFps(30)
                                map.cameraPosition.target?.let { target ->
                                    centerLatLng = target
                                    if (tappedStop == null) {
                                        snappedStop = ReverseGeocoder.findNearestStopWithin(
                                            target.latitude,
                                            target.longitude,
                                            latestStopGroups,
                                            ReverseGeocoder.STOP_SNAP_RADIUS_METERS
                                        )
                                    }
                                }
                            }

                            map.addOnMapClickListener { latLng ->
                                hasUserInteracted = true
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hitBox = RectF(
                                    screenPt.x - hitRadiusPx,
                                    screenPt.y - hitRadiusPx,
                                    screenPt.x + hitRadiusPx,
                                    screenPt.y + hitRadiusPx
                                )
                                val hit = map.queryRenderedFeatures(hitBox, LAYER_PICKER_STOPS).firstOrNull()
                                val stopId = hit?.getStringProperty("id")
                                val found = if (stopId != null) latestStopsById[stopId] else null
                                tappedStop = found
                                found != null
                            }

                            map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                                if (showLandmarks) {
                                    OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, isDarkTheme, density.density)
                                }
                                syncStopsSource(loadedStyle, latestStopGroups)
                            }
                        } else {
                            val loadedStyle = map.style
                            if (loadedStyle != null && loadedStyle.isFullyLoaded) {
                                syncStopsSource(loadedStyle, stopGroups)
                            }
                        }
                    }
                }
            )

            // Центральный маркер выбора точки (кончик пина строго по центру карты)
            val isStopSelected = activeStop != null
            val pinHaloSize by animateDpAsState(
                targetValue = if (isStopSelected) 22.dp else 0.dp,
                animationSpec = tween(180),
                label = "pinSnapHaloSize"
            )
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center
            ) {
                if (pinHaloSize > 0.dp) {
                    Box(
                        modifier = Modifier
                            .size(pinHaloSize)
                            .background(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                                shape = CircleShape
                            )
                            .border(
                                width = 1.6.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            )
                    )
                }
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .offset(y = (-20).dp)
                        .size(40.dp)
                )
            }

            // Верхняя панель с кнопкой Назад и заголовком
            GlassSurface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                originalShape = RoundedCornerShape(14.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                originalBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                variant = GlassSurfaceVariant.ELEVATED,
                glassTintOverride = LocalLiquidGlassPalette.current.glassDialogContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Нижняя карточка подтверждения выбранной остановки или точки
            val cardBorderColor by animateColorAsState(
                targetValue = if (isStopSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                animationSpec = tween(180),
                label = "pickerCardBorderColor"
            )
            val cardBorderWidth by animateDpAsState(
                targetValue = if (isStopSelected) 2.dp else 0.8.dp,
                animationSpec = tween(180),
                label = "pickerCardBorderWidth"
            )
            val cardContainerColor by animateColorAsState(
                targetValue = if (isStopSelected) {
                    lerp(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.primaryContainer,
                        if (isDarkTheme) 0.30f else 0.24f
                    ).copy(alpha = 0.98f)
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                },
                animationSpec = tween(180),
                label = "pickerCardContainerColor"
            )
            GlassSurface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(14.dp),
                originalShape = RoundedCornerShape(16.dp),
                glassShape = RoundedCornerShape(26.dp),
                originalColor = cardContainerColor,
                originalBorder = BorderStroke(cardBorderWidth, cardBorderColor),
                variant = GlassSurfaceVariant.ELEVATED,
                glassAccentColor = if (isStopSelected) MaterialTheme.colorScheme.primary else null,
                glassBorderWidth = if (isStopSelected) 1.8.dp else 1.dp,
                glassTintOverride = LocalLiquidGlassPalette.current.glassDialogContainer
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val stop = activeStop
                    if (stop != null) {
                        val stopIcon = when {
                            stop.hasTram && stop.hasBus -> Icons.Rounded.Commute
                            stop.hasRail && !stop.hasTram && !stop.hasBus -> Icons.Rounded.Train
                            stop.hasTram -> Icons.Rounded.Tram
                            else -> Icons.Rounded.DirectionsBus
                        }
                        val zonesText = "${s.zonePrefix} ${stop.zones.sorted().joinToString("/").ifEmpty { "A" }}"
                        val subtitleText = if (stop.lines.isNotEmpty()) {
                            val shownLines = stop.lines.take(8).joinToString(", ")
                            val moreSuffix = if (stop.lines.size > 8) " +${stop.lines.size - 8}" else ""
                            "$zonesText • ${s.linesShortPrefix} $shownLines$moreSuffix"
                        } else {
                            zonesText
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = stopIcon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = stop.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = s.mapPickerStopBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Button(
                            onClick = { onPickStop(stop) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stop.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        val coordsText = String.format(
                            Locale.US,
                            "%.5f, %.5f",
                            centerLatLng.latitude,
                            centerLatLng.longitude
                        )
                        val effectiveAddress = resolvedAddress ?: AddressResult(
                            id = "map_${centerLatLng.latitude}_${centerLatLng.longitude}",
                            displayName = coordsText,
                            subtitle = "Poznań",
                            latitude = centerLatLng.latitude,
                            longitude = centerLatLng.longitude
                        )
                        val hasNamedAddress = effectiveAddress.displayName != coordsText
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isResolvingAddress && !hasNamedAddress) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (hasNamedAddress && !effectiveAddress.isPoi) {
                                                Icons.Default.Home
                                            } else {
                                                Icons.Default.LocationOn
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        hasNamedAddress -> effectiveAddress.displayName
                                        isResolvingAddress -> s.resolvingAddressLabel
                                        else -> s.pickThisLocation
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (hasNamedAddress) {
                                        "${effectiveAddress.subtitle} • $coordsText"
                                    } else {
                                        coordsText
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Button(
                            onClick = { onPickLocation(effectiveAddress) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (hasNamedAddress) effectiveAddress.displayName else s.pickThisLocation,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Интерактивная оффлайн-карта остановок выбранной линии для экрана статичных расписаний.
 * Нажатие на любую остановку сразу открывает её расписание (кроме конечной без отправлений).
 */
@Composable
fun TimetableStopsMapView(
    stops: List<StaticStopTimetable>,
    lineColorHex: String,
    localMapFile: File?,
    onSelectStop: (StaticStopTimetable) -> Unit,
    modifier: Modifier = Modifier,
    routePolyline: List<Pair<Double, Double>> = emptyList()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var selectedStopBanner by remember(stops) { mutableStateOf<StaticStopTimetable?>(null) }
    val stopsById = remember(stops) { stops.associateBy { it.stopId } }
    val latestStopsById by rememberUpdatedState(stopsById)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(30)
            MapLibrePowerHelper.enableOnDemandRendering(this)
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
    val latestShowLandmarks by rememberUpdatedState(showLandmarks)
    val latestIsDarkTheme by rememberUpdatedState(isDarkTheme)
    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 24.dp.toPx() } }
    var appliedStyleJson by remember { mutableStateOf<String?>(null) }
    var clickListenerAttached by remember { mutableStateOf(false) }
    var lastFittedStops by remember { mutableStateOf<List<StaticStopTimetable>?>(null) }

    val validStops = remember(stops) {
        stops.filter { it.latitude != 0.0 && it.longitude != 0.0 }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { mv ->
                mv.getMapAsync { map ->
                    if (!clickListenerAttached) {
                        val leftPx = (8 * context.resources.displayMetrics.density).toInt()
                        val topPx = (12 * context.resources.displayMetrics.density).toInt()
                        OfflineMapStyleHelper.configureMapAttribution(
                            map = map,
                            gravity = android.view.Gravity.TOP or android.view.Gravity.START,
                            leftPx = leftPx,
                            topPx = topPx
                        )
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
                            val hit = map.queryRenderedFeatures(hitBox, LAYER_TIMETABLE_STOPS).firstOrNull()
                            val stopId = hit?.getStringProperty("id")
                            val found = if (stopId != null) latestStopsById[stopId] else null
                            selectedStopBanner = found
                            found != null
                        }
                    }

                    fun updateOverlay(style: Style) {
                        val lineSourceCoords = if (routePolyline.size >= 2) {
                            routePolyline
                        } else {
                            validStops.map { it.latitude to it.longitude }
                        }
                        val linePoints = lineSourceCoords.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
                        val lineCollection = if (linePoints.size >= 2) {
                            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(linePoints)))
                        } else {
                            FeatureCollection.fromFeatures(emptyArray())
                        }
                        val existingLine = style.getSourceAs<GeoJsonSource>(SOURCE_TIMETABLE_LINE)
                        if (existingLine != null) {
                            existingLine.setGeoJson(lineCollection)
                            style.getLayerAs<LineLayer>(LAYER_TIMETABLE_LINE)?.setProperties(
                                PropertyFactory.lineColor(lineColorHex)
                            )
                        } else {
                            style.addSource(GeoJsonSource(SOURCE_TIMETABLE_LINE, lineCollection))
                            style.addLayer(
                                LineLayer(LAYER_TIMETABLE_LINE, SOURCE_TIMETABLE_LINE).withProperties(
                                    PropertyFactory.lineColor(lineColorHex),
                                    PropertyFactory.lineWidth(4.5f),
                                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                                )
                            )
                        }

                        val stopFeatures = validStops.map { stop ->
                            Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                                addStringProperty("id", stop.stopId)
                                addStringProperty("name", stop.stopName)
                            }
                        }
                        val stopCollection = FeatureCollection.fromFeatures(stopFeatures)
                        val existingStops = style.getSourceAs<GeoJsonSource>(SOURCE_TIMETABLE_STOPS)
                        if (existingStops != null) {
                            existingStops.setGeoJson(stopCollection)
                        } else {
                            style.addSource(GeoJsonSource(SOURCE_TIMETABLE_STOPS, stopCollection))
                            style.addLayer(
                                PyrMapMarkerHelper.createUnifiedStopCircleLayer(
                                    layerId = LAYER_TIMETABLE_STOPS,
                                    sourceId = SOURCE_TIMETABLE_STOPS,
                                    emphasized = true
                                )
                            )
                        }

                        if (lastFittedStops !== stops) {
                            lastFittedStops = stops
                            if (validStops.size >= 2) {
                                val builder = LatLngBounds.Builder()
                                validStops.forEach { builder.include(LatLng(it.latitude, it.longitude)) }
                                runCatching {
                                    map.moveCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 72))
                                }
                            } else {
                                val center = validStops.firstOrNull()?.let { LatLng(it.latitude, it.longitude) }
                                    ?: LatLng(AppConfig.POZNAN_CENTER_LAT, AppConfig.POZNAN_CENTER_LON)
                                map.cameraPosition = CameraPosition.Builder().target(center).zoom(13.0).build()
                            }
                        }
                    }

                    val currentStyle = map.style
                    if (appliedStyleJson != styleKey) {
                        appliedStyleJson = styleKey
                        map.setStyle(Style.Builder().fromJson(styleJson)) { loadedStyle ->
                            if (latestShowLandmarks) {
                                OfflineMapStyleHelper.addPoznanLandmarksLayer(loadedStyle, latestIsDarkTheme, density.density)
                            }
                            updateOverlay(loadedStyle)
                        }
                    } else if (currentStyle != null && currentStyle.isFullyLoaded) {
                        updateOverlay(currentStyle)
                    }
                }
            }
        )

        selectedStopBanner?.let { stop ->
            val s = LocalStrings.current
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(14.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stop.stopName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${s.zonePrefix} ${stop.zoneId}" +
                                if (stop.platformCode.isNotBlank()) " • ${s.platformPrefix} ${stop.platformCode}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!stop.isTerminal) {
                        Button(
                            onClick = { onSelectStop(stop) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(s.timetables)
                        }
                    }
                }
            }
        }
    }
}
