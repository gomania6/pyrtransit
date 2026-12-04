package pl.poznan.pyrtransit.ui.components

import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import pl.poznan.pyrtransit.data.location.CoordinateParser
import pl.poznan.pyrtransit.data.location.ReverseGeocoder
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import java.io.File
import java.util.Locale

private const val SOURCE_PIN_PICKER_STOPS = "pyrtransit-pin-picker-stops-source"
private const val LAYER_PIN_PICKER_STOPS = "pyrtransit-pin-picker-stops-layer"

/**
 * Результат интерактивного выбора точки на карте для пользовательской метки или быстрого слота.
 */
data class MapPinSelection(
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val snappedStop: StopGroup? = null
)

/**
 * Полноэкранный интерактивный выбор точки на оффлайн-карте MapLibre (`poznan.pmtiles`)
 * с неподвижным центральным пином (с подъёмом при перетаскивании), автоопределением
 * адреса/остановки на `onCameraIdle`, центрированием по GPS и быстрым поиском / вставкой координат.
 */
@Composable
fun MapPinPickerDialog(
    title: String,
    localMapFile: File?,
    initialLat: Double,
    initialLon: Double,
    initialName: String = "",
    stopGroups: List<StopGroup>,
    onReverseGeocode: suspend (Double, Double) -> AddressResult,
    onSearchAddresses: suspend (String) -> List<AddressResult>,
    onSearchStops: suspend (String) -> List<StopGroup>,
    onRequestMyLocation: suspend () -> Pair<Double, Double>?,
    onSave: (MapPinSelection) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboardManager = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var centerLatLng by remember { mutableStateOf(LatLng(initialLat, initialLon)) }
    var isCameraMoving by remember { mutableStateOf(false) }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }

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

    var placeName by remember(initialName) { mutableStateOf(initialName) }
    var hasUserEditedName by remember(initialName) { mutableStateOf(initialName.isNotBlank()) }

    // Поиск / вставка координат в верхней панели
    var isSearchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchStopResults by remember { mutableStateOf<List<StopGroup>>(emptyList()) }
    var searchAddressResults by remember { mutableStateOf<List<AddressResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var clipboardNotice by remember { mutableStateOf<String?>(null) }
    var isLocatingGps by remember { mutableStateOf(false) }

    val parsedSearchCoords = remember(searchQuery) { CoordinateParser.parse(searchQuery) }

    LaunchedEffect(clipboardNotice) {
        if (clipboardNotice != null) {
            delay(2_400L)
            clipboardNotice = null
        }
    }

    // Поиск адресов и остановок в раскрытой строке поиска
    LaunchedEffect(searchQuery, isSearchExpanded) {
        if (!isSearchExpanded) {
            searchStopResults = emptyList()
            searchAddressResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        val trimmed = searchQuery.trim()
        if (trimmed.length < 2 || parsedSearchCoords != null) {
            searchStopResults = emptyList()
            searchAddressResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(120L)
        val stops = runCatching { onSearchStops(trimmed) }.getOrDefault(emptyList())
        val addresses = runCatching { onSearchAddresses(trimmed) }.getOrDefault(emptyList())
        searchStopResults = stops
        searchAddressResults = addresses
        isSearching = false
    }

    // Пересчитываем «примагниченную» остановку, когда список остановок догрузился
    LaunchedEffect(stopGroups) {
        snappedStop = ReverseGeocoder.findNearestStopWithin(
            centerLatLng.latitude,
            centerLatLng.longitude,
            stopGroups,
            ReverseGeocoder.STOP_SNAP_RADIUS_METERS
        )
    }

    // Тактильный отклик при попадании пина на остановку
    LaunchedEffect(snappedStop?.primaryStopId) {
        val currentId = snappedStop?.primaryStopId
        if (currentId == null) {
            lastHapticStopId = null
        } else if (hasUserInteracted && currentId != lastHapticStopId) {
            lastHapticStopId = currentId
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Автоопределение ближайшего адреса или остановки на onCameraIdle
    LaunchedEffect(centerLatLng, snappedStop?.primaryStopId) {
        val stop = snappedStop
        if (stop != null) {
            isResolvingAddress = false
            if (!hasUserEditedName) {
                placeName = stop.displayName
            }
            return@LaunchedEffect
        }
        isResolvingAddress = true
        val res = runCatching {
            onReverseGeocode(centerLatLng.latitude, centerLatLng.longitude)
        }.getOrNull()
        resolvedAddress = res
        isResolvingAddress = false
        val autoTitle = res?.displayName?.trim().orEmpty()
        if (!hasUserEditedName && autoTitle.isNotEmpty()) {
            placeName = autoTitle
        }
    }

    fun flyTo(lat: Double, lon: Double, zoom: Double = 16.0) {
        val target = LatLng(lat, lon)
        val map = mapInstance
        if (map != null) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(target, zoom), 420)
        } else {
            centerLatLng = target
        }
    }

    val stopsById = remember(stopGroups) { stopGroups.associateBy { it.primaryStopId } }
    val latestStopsById by rememberUpdatedState(stopsById)
    val latestStopGroups by rememberUpdatedState(stopGroups)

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
    val hitRadiusPx = remember(density) { with(density) { 24.dp.toPx() } }
    var styleInitialized by remember { mutableStateOf(false) }
    var renderedStopGroups by remember { mutableStateOf<List<StopGroup>?>(null) }

    // Реальная высота системной навигационной панели из rootView Activity (на Xiaomi/HyperOS внутри Dialog navigationBarsPadding() может быть 0)
    val hostRootView = LocalView.current.rootView
    val rootNavBarBottomDp = remember(hostRootView, density) {
        val px = ViewCompat.getRootWindowInsets(hostRootView)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())
            ?.bottom ?: 0
        with(density) { px.toDp() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogNavBarBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomCardPadding = if (dialogNavBarBottomDp > 0.dp) {
            16.dp
        } else {
            maxOf(rootNavBarBottomDp + 16.dp, 32.dp)
        }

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

                        fun syncStopsSource(style: Style, groups: List<StopGroup>) {
                            if (renderedStopGroups === groups && style.getSource(SOURCE_PIN_PICKER_STOPS) != null) return
                            renderedStopGroups = groups
                            val features = groups.map { stop ->
                                Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                                    addStringProperty("id", stop.primaryStopId)
                                    addStringProperty("name", stop.displayName)
                                }
                            }
                            val collection = FeatureCollection.fromFeatures(features)
                            val existing = style.getSourceAs<GeoJsonSource>(SOURCE_PIN_PICKER_STOPS)
                            if (existing != null) {
                                existing.setGeoJson(collection)
                            } else {
                                style.addSource(GeoJsonSource(SOURCE_PIN_PICKER_STOPS, collection))
                                style.addLayer(
                                    CircleLayer(LAYER_PIN_PICKER_STOPS, SOURCE_PIN_PICKER_STOPS)
                                        .withProperties(
                                            PropertyFactory.circleColor(if (isDarkTheme) "#34D399" else "#15803D"),
                                            PropertyFactory.circleRadius(5.8f),
                                            PropertyFactory.circleStrokeWidth(2.0f),
                                            PropertyFactory.circleStrokeColor(if (isDarkTheme) "#0B1215" else "#FFFFFF")
                                        ).apply { minZoom = 13.0f }
                                )
                            }
                        }

                        if (!styleInitialized) {
                            styleInitialized = true
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(initialLat, initialLon))
                                .zoom(15.2)
                                .build()

                            map.addOnCameraMoveStartedListener { reason ->
                                mv.setMaximumFps(latestMaxFps)
                                isCameraMoving = true
                                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                                    hasUserInteracted = true
                                }
                            }
                            map.addOnCameraMoveListener {
                                map.cameraPosition.target?.let { target ->
                                    snappedStop = ReverseGeocoder.findNearestStopWithin(
                                        target.latitude,
                                        target.longitude,
                                        latestStopGroups,
                                        ReverseGeocoder.STOP_SNAP_RADIUS_METERS
                                    )
                                }
                            }
                            map.addOnCameraIdleListener {
                                mv.setMaximumFps(30)
                                isCameraMoving = false
                                map.cameraPosition.target?.let { target ->
                                    centerLatLng = target
                                    snappedStop = ReverseGeocoder.findNearestStopWithin(
                                        target.latitude,
                                        target.longitude,
                                        latestStopGroups,
                                        ReverseGeocoder.STOP_SNAP_RADIUS_METERS
                                    )
                                }
                            }

                            // Тап по остановке плавно центрирует карту прямо на неё
                            map.addOnMapClickListener { latLng ->
                                hasUserInteracted = true
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hitBox = RectF(
                                    screenPt.x - hitRadiusPx,
                                    screenPt.y - hitRadiusPx,
                                    screenPt.x + hitRadiusPx,
                                    screenPt.y + hitRadiusPx
                                )
                                val hit = map.queryRenderedFeatures(hitBox, LAYER_PIN_PICKER_STOPS).firstOrNull()
                                val stopId = hit?.getStringProperty("id")
                                val found = if (stopId != null) latestStopsById[stopId] else null
                                if (found != null) {
                                    map.animateCamera(
                                        CameraUpdateFactory.newLatLng(LatLng(found.latitude, found.longitude)),
                                        320
                                    )
                                    true
                                } else {
                                    false
                                }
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

            // Неподвижный центральный пин с лёгкой анимацией подъёма при перетаскивании карты
            val isStopSnapped = snappedStop != null
            val pinLiftDp by animateDpAsState(
                targetValue = if (isCameraMoving) 11.dp else 0.dp,
                animationSpec = tween(150),
                label = "pinLift"
            )
            val shadowWidthDp by animateDpAsState(
                targetValue = if (isCameraMoving) 8.dp else 14.dp,
                animationSpec = tween(150),
                label = "pinShadowWidth"
            )
            val shadowAlpha by animateFloatAsState(
                targetValue = if (isCameraMoving) 0.22f else 0.45f,
                animationSpec = tween(150),
                label = "pinShadowAlpha"
            )
            val pinHaloSize by animateDpAsState(
                targetValue = if (isStopSnapped && !isCameraMoving) 24.dp else 0.dp,
                animationSpec = tween(180),
                label = "pinSnapHalo"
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
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                shape = CircleShape
                            )
                            .border(
                                width = 1.6.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            )
                    )
                }
                // Точка-тень строго под кончиком пина
                Box(
                    modifier = Modifier
                        .width(shadowWidthDp)
                        .height(5.dp)
                        .alpha(shadowAlpha)
                        .clip(CircleShape)
                        .background(Color.Black)
                )
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .offset(y = (-21).dp - pinLiftDp)
                        .size(42.dp)
                )
            }

            // Верхняя плавающая панель: Назад + заголовок + Поиск адреса/координат + Вставить из буфера
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    originalShape = RoundedCornerShape(14.dp),
                    glassShape = RoundedCornerShape(24.dp),
                    originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    originalBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    variant = GlassSurfaceVariant.ELEVATED,
                    glassTintOverride = LocalLiquidGlassPalette.current.glassDialogContainer
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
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
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                                    val parsed = CoordinateParser.parse(clip)
                                    if (parsed != null) {
                                        hasUserInteracted = true
                                        isSearchExpanded = false
                                        focusManager.clearFocus()
                                        flyTo(parsed.latitude, parsed.longitude, zoom = 16.0)
                                    } else {
                                        clipboardNotice = s.mapPinClipboardNoCoords
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = s.pasteFromClipboardAction,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    isSearchExpanded = !isSearchExpanded
                                    if (!isSearchExpanded) {
                                        searchQuery = ""
                                        focusManager.clearFocus()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isSearchExpanded) Icons.Default.Close else Icons.Default.Search,
                                    contentDescription = s.mapPinSearchTooltip,
                                    tint = if (isSearchExpanded) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = isSearchExpanded,
                            enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                            exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = {
                                        Text(
                                            text = s.mapPinSearchHint,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    singleLine = true,
                                    trailingIcon = {
                                        if (searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { searchQuery = "" }) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = s.clear,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (parsedSearchCoords != null) {
                                    Surface(
                                        onClick = {
                                            hasUserInteracted = true
                                            isSearchExpanded = false
                                            searchQuery = ""
                                            focusManager.clearFocus()
                                            flyTo(parsedSearchCoords.latitude, parsedSearchCoords.longitude, zoom = 16.0)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.LocationOn,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = s.mapPinJumpToCoords,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = parsedSearchCoords.format(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                } else if (isSearching) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    }
                                } else if (searchAddressResults.isNotEmpty() || searchStopResults.isNotEmpty()) {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 210.dp)
                                    ) {
                                        items(searchAddressResults, key = { "pin_addr_${it.id}" }) { addr ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        hasUserInteracted = true
                                                        isSearchExpanded = false
                                                        searchQuery = ""
                                                        focusManager.clearFocus()
                                                        flyTo(addr.latitude, addr.longitude, zoom = 16.2)
                                                    }
                                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (addr.isPoi) Icons.Default.Place else Icons.Default.Home,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.tertiary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = addr.displayName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (addr.subtitle.isNotBlank()) {
                                                        Text(
                                                            text = addr.subtitle,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        }
                                        items(searchStopResults, key = { "pin_stop_${it.primaryStopId}" }) { group ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        hasUserInteracted = true
                                                        isSearchExpanded = false
                                                        searchQuery = ""
                                                        focusManager.clearFocus()
                                                        flyTo(group.latitude, group.longitude, zoom = 16.2)
                                                    }
                                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.LocationOn,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = group.displayName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${s.zonePrefix} ${group.zones.joinToString("/").ifEmpty { "A" }}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = clipboardNotice != null,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150))
                ) {
                    GlassSurface(
                        originalShape = RoundedCornerShape(10.dp),
                        glassShape = RoundedCornerShape(50),
                        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        originalBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                        variant = GlassSurfaceVariant.ELEVATED
                    ) {
                        Text(
                            text = clipboardNotice.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Нижний блок: кнопка «Моё местоположение» + карточка названия и сохранения метки
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = bottomCardPadding
                    ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Кнопка центрирования карты по текущему GPS
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    GlassSurface(
                        onClick = {
                            if (isLocatingGps) return@GlassSurface
                            isLocatingGps = true
                            scope.launch {
                                val loc = runCatching { onRequestMyLocation() }.getOrNull()
                                isLocatingGps = false
                                if (loc != null) {
                                    hasUserInteracted = true
                                    flyTo(loc.first, loc.second, zoom = 16.0)
                                }
                            }
                        },
                        originalShape = CircleShape,
                        glassShape = CircleShape,
                        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                        originalShadowElevation = 4.dp,
                        originalBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                        variant = GlassSurfaceVariant.ELEVATED,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (isLocatingGps) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = s.mapPinMyLocationTooltip,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                // Карточка названия метки, координат и кнопки «Сохранить метку»
                val cardBorderColor by animateColorAsState(
                    targetValue = if (isStopSnapped) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    animationSpec = tween(180),
                    label = "pinCardBorderColor"
                )
                val cardContainerColor by animateColorAsState(
                    targetValue = if (isStopSnapped) {
                        lerp(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.primaryContainer,
                            if (isDarkTheme) 0.24f else 0.18f
                        ).copy(alpha = 0.97f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                    },
                    animationSpec = tween(180),
                    label = "pinCardContainerColor"
                )

                val coordsText = remember(centerLatLng) {
                    String.format(Locale.US, "%.5f, %.5f", centerLatLng.latitude, centerLatLng.longitude)
                }
                val detectedPlaceSubtitle = remember(snappedStop, resolvedAddress) {
                    snappedStop?.let { stop ->
                        "${stop.displayName} (${s.zonePrefix} ${stop.zones.joinToString("/").ifEmpty { "A" }})"
                    } ?: resolvedAddress?.displayName?.takeIf { it.isNotBlank() }
                }

                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    originalShape = RoundedCornerShape(16.dp),
                    glassShape = RoundedCornerShape(26.dp),
                    originalColor = cardContainerColor,
                    originalBorder = BorderStroke(if (isStopSnapped) 1.5.dp else 0.8.dp, cardBorderColor),
                    variant = GlassSurfaceVariant.ELEVATED,
                    glassAccentColor = if (isStopSnapped) MaterialTheme.colorScheme.primary else null,
                    glassBorderWidth = if (isStopSnapped) 1.6.dp else 1.dp,
                    glassTintOverride = LocalLiquidGlassPalette.current.glassDialogContainer
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = placeName,
                            onValueChange = { newValue ->
                                placeName = newValue
                                hasUserEditedName = newValue.isNotBlank()
                            },
                            label = {
                                Text(
                                    text = s.placeNameFieldLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 12.5.sp
                                )
                            },
                            placeholder = {
                                Text(
                                    text = detectedPlaceSubtitle ?: s.mapPinMoveHint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.5.sp
                                )
                            },
                            singleLine = true,
                            trailingIcon = {
                                if (placeName.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            placeName = ""
                                            hasUserEditedName = false
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = s.clear,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isResolvingAddress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.6.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = if (isStopSnapped) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            val metaLine = buildString {
                                append(coordsText)
                                val det = detectedPlaceSubtitle
                                if (!det.isNullOrBlank() && !det.equals(placeName.trim(), ignoreCase = true)) {
                                    append(" • ")
                                    append(det)
                                }
                            }
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onDelete != null) {
                                OutlinedButton(
                                    onClick = onDelete,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = s.deleteSavedPlaceAction,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    val stop = snappedStop
                                    val resolvedTitle = placeName.trim().ifEmpty {
                                        stop?.displayName
                                            ?: resolvedAddress?.displayName?.takeIf { it.isNotBlank() }
                                            ?: coordsText
                                    }
                                    val resolvedSub = stop?.displayName
                                        ?: resolvedAddress?.displayName?.takeIf { it.isNotBlank() && it != resolvedTitle }
                                        ?: resolvedAddress?.subtitle?.takeIf { it.isNotBlank() }
                                        ?: coordsText
                                    onSave(
                                        MapPinSelection(
                                            name = resolvedTitle,
                                            subtitle = resolvedSub,
                                            latitude = centerLatLng.latitude,
                                            longitude = centerLatLng.longitude,
                                            snappedStop = stop
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = s.saveCoordinatesAction,
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.SemiBold,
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
}
