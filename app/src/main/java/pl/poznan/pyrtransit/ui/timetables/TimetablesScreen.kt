package pl.poznan.pyrtransit.ui.timetables

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import java.time.ZoneId
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.koin.androidx.compose.koinViewModel
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.realtime.AlertTextSegment
import pl.poznan.pyrtransit.data.realtime.ZtmAlertsRepository
import pl.poznan.pyrtransit.data.realtime.ZtmServiceAlert
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.routing.ScheduleStopSearchItem
import pl.poznan.pyrtransit.domain.routing.StaticDepartureEntry
import pl.poznan.pyrtransit.domain.routing.StaticStopTimetable
import pl.poznan.pyrtransit.domain.routing.StaticVariantKind
import pl.poznan.pyrtransit.domain.routing.TimetableDayType
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficAnalyzer
import pl.poznan.pyrtransit.ui.components.DirectionArrowIcon
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.LineBadge
import pl.poznan.pyrtransit.ui.components.LiquidGlassScreenBackdrop
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.components.TimetableStopsMapView
import pl.poznan.pyrtransit.ui.components.adaptiveDialogContainerColor
import pl.poznan.pyrtransit.ui.components.adaptiveModalScrimColor
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.schedulesNoResults
import pl.poznan.pyrtransit.ui.localization.schedulesSearchPlaceholder
import pl.poznan.pyrtransit.ui.localization.schedulesSectionLines
import pl.poznan.pyrtransit.ui.localization.schedulesSectionStops
import pl.poznan.pyrtransit.ui.map.StopBoardBottomSheet
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.NightBusOnWhite
import pl.poznan.pyrtransit.ui.theme.NightBusWhite
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import java.io.File
import java.time.LocalTime
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimetablesScreen(
    onBack: () -> Unit,
    onOpenSync: () -> Unit,
    showBackButton: Boolean = true,
    viewModel: TimetablesViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ztmAlerts by viewModel.ztmAlerts.collectAsStateWithLifecycle()
    val corridorTrafficSnapshot by viewModel.corridorTrafficSnapshot.collectAsStateWithLifecycle()
    val s = LocalStrings.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showAlertsSheet by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> viewModel.setScreenActive(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.setScreenActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.setScreenActive(true)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setScreenActive(false)
        }
    }

    val selectedRouteTrafficWarning: pl.poznan.pyrtransit.domain.traffic.TrafficDelayWarning? = null

    val isNested = state.selectedStop != null || state.selectedRoute != null
    val handleBack: () -> Unit = {
        when {
            state.selectedStop != null -> viewModel.clearSelectedStop()
            state.selectedRoute != null -> viewModel.clearSelectedRoute()
            else -> onBack()
        }
    }

    BackHandler(enabled = isNested, onBack = handleBack)
    val isGlass = isLiquidGlassTheme
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassScreenBackdrop()

        Scaffold(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                GlassTopBarSurface(
                    originalColor = MaterialTheme.colorScheme.surface
                ) {
                    TopAppBar(
                        colors = if (isGlass) {
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent,
                                titleContentColor = MaterialTheme.colorScheme.onSurface,
                                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                                actionIconContentColor = MaterialTheme.colorScheme.onSurface
                            )
                        } else {
                            TopAppBarDefaults.topAppBarColors()
                        },
                        navigationIcon = {
                            if (showBackButton || isNested) {
                                IconButton(onClick = handleBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                                }
                            }
                        },
                        title = {
                            val titleText = when {
                                state.selectedStop != null -> state.selectedStop!!.stopName
                                state.selectedRoute != null -> "${s.timetables}: ${state.selectedRoute!!.shortName}"
                                else -> s.timetablesTitle
                            }
                            Text(
                                text = titleText,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            if (selectedRouteTrafficWarning != null) {
                                val isDarkHeader = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                val warnFg = if (isDarkHeader) DelayAmber else Color(0xFF9A5B00)
                                Surface(
                                    modifier = Modifier.padding(end = 6.dp),
                                    shape = RoundedCornerShape(50),
                                    color = DelayAmber.copy(alpha = if (isDarkHeader) 0.18f else 0.14f),
                                    border = BorderStroke(0.8.dp, DelayAmber.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = s.trafficBadgeShort,
                                            tint = warnFg,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "${s.trafficBadgeShort} ${selectedRouteTrafficWarning.compactRangeText} ${s.minShort}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = warnFg,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            ZtmAlertsHeaderPill(
                                alertsCount = ztmAlerts.size,
                                compact = isNested,
                                onClick = {
                                    showAlertsSheet = true
                                    viewModel.refreshAlerts(force = false)
                                },
                                modifier = Modifier.padding(end = 10.dp)
                            )
                        }
                    )
                }
            }
        ) { padding ->
        val viewLevel = when {
            state.selectedStop != null && state.selectedRoute != null -> 2
            state.selectedRoute != null -> 1
            else -> 0
        }
        AnimatedContent(
            targetState = viewLevel,
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInHorizontally(tween(240)) { it / 6 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 10 } + fadeOut(tween(160)))
                } else {
                    (slideInHorizontally(tween(240)) { -it / 6 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(200)) { it / 10 } + fadeOut(tween(160)))
                }
            },
            label = "timetablesLevelTransition",
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(bottom = floatingBottom)
        ) { level ->
            when (level) {
                2 -> {
                    val route = state.selectedRoute
                    val stop = state.selectedStop
                    if (route != null && stop != null) {
                        StopTimetableGrid(
                            route = route,
                            stop = stop,
                            dayType = state.selectedDayType,
                            onSelectDayType = viewModel::selectDayType,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                1 -> {
                    if (state.selectedRoute != null) {
                        RouteStopsView(
                            state = state,
                            localMapFile = remember(state.selectedRoute?.routeId) { viewModel.getLocalMapFile() },
                            onSelectDayType = viewModel::selectDayType,
                            onSelectDirection = viewModel::selectDirection,
                            onSelectStop = viewModel::selectStop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                else -> {
                    LinesBrowserView(
                        state = state,
                        onSearchChange = viewModel::onSearchQueryChange,
                        onCategoryChange = viewModel::onCategoryChange,
                        onSelectRoute = viewModel::selectRoute,
                        onSelectStopHub = viewModel::openVirtualStopBoard,
                        onOpenSync = onOpenSync,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        }
    }

    if (showAlertsSheet) {
        ZtmAlertsBottomSheet(
            alerts = ztmAlerts,
            routesByShortName = state.routesByShortName,
            isRefreshing = state.isRefreshingAlerts,
            onRefresh = { viewModel.refreshAlerts(force = true) },
            onSelectLine = { line ->
                if (viewModel.selectRouteByShortName(line)) {
                    showAlertsSheet = false
                }
            },
            onDismiss = { showAlertsSheet = false }
        )
    }

    val virtualStopBoard = state.selectedVirtualStopBoard
    if (virtualStopBoard != null) {
        StopBoardBottomSheet(
            board = virtualStopBoard,
            selectedLineFilter = state.selectedVirtualStopLineFilter,
            isRefreshing = state.isRefreshingVirtualStopBoard,
            onDismiss = { viewModel.closeVirtualStopBoard() },
            onRefreshSilent = { viewModel.refreshVirtualStopBoard(silent = true) },
            onForceRefresh = { viewModel.forceRefreshVirtualStopBoard() },
            onSelectLineFilter = { line -> viewModel.setVirtualStopBoardLineFilter(line) },
            onLocateVehicle = null
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinesBrowserView(
    state: TimetablesUiState,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (LineCategoryFilter) -> Unit,
    onSelectRoute: (RouteEntity) -> Unit,
    onSelectStopHub: (ScheduleStopSearchItem) -> Unit,
    onOpenSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current

    Column(modifier = modifier) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChange,
            placeholder = {
                Text(
                    text = s.schedulesSearchPlaceholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = s.clear)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        // Компактный ряд быстрых чипов 3–4 недавно просмотренных линий
        val recentRoutes = state.recentRoutes
        if (recentRoutes.isNotEmpty() && state.searchQuery.isBlank()) {
            RecentTimetableLinesRow(
                recentRoutes = recentRoutes,
                onSelectRoute = onSelectRoute,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
        }

        // Вкладки «Трамваи» / «Автобусы» / «Поезда» скрываются при активном поиске (ищем сразу по всем линиям и остановкам)
        if (state.searchQuery.isBlank()) {
            val isGlass = isLiquidGlassTheme
            val tabContainerColor = if (isGlass) {
                LocalLiquidGlassPalette.current.glassSurfaceSubtle
            } else {
                MaterialTheme.colorScheme.surface
            }
            val selectedTab = when (state.categoryFilter) {
                LineCategoryFilter.TRAMS -> 0
                LineCategoryFilter.BUSES -> 1
                LineCategoryFilter.RAIL -> 2
            }
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = tabContainerColor,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { onCategoryChange(LineCategoryFilter.TRAMS) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.Tram, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = s.filterTrams,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { onCategoryChange(LineCategoryFilter.BUSES) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.DirectionsBus, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = s.filterBuses,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { onCategoryChange(LineCategoryFilter.RAIL) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.Train, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = s.filterRail,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                )
            }
        }

        val matchingRoutes = state.filteredRoutes
        val matchingStops = state.filteredStops

        when {
            state.isLoadingRoutes -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state.allRoutes.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = s.scheduleNotLoadedTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = s.scheduleNotLoadedBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onOpenSync) {
                                Text(s.openSync)
                            }
                        }
                    }
                }
            }

            state.searchQuery.isNotBlank() -> {
                if (matchingRoutes.isEmpty() && matchingStops.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = s.schedulesNoResults,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (matchingRoutes.isNotEmpty()) {
                            item(key = "search_section_lines_header") {
                                Text(
                                    text = "${s.schedulesSectionLines} (${matchingRoutes.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            item(key = "search_section_lines_grid") {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    matchingRoutes.take(24).forEach { route ->
                                        val isNightBus = TransportMode.isNightLine(route.shortName)
                                        Surface(
                                            onClick = { onSelectRoute(route) },
                                            modifier = Modifier.defaultMinSize(minWidth = 54.dp, minHeight = 36.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isNightBus) NightBusWhite else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                width = 1.dp,
                                                color = if (isNightBus) {
                                                    NightBusWhite
                                                } else {
                                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                                }
                                            )
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    text = route.shortName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isNightBus) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (matchingStops.isNotEmpty()) {
                            item(key = "search_section_stops_header") {
                                Text(
                                    text = "${s.schedulesSectionStops} (${matchingStops.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = if (matchingRoutes.isNotEmpty()) 4.dp else 0.dp)
                                )
                            }
                            items(
                                items = matchingStops,
                                key = { "stop_hub_${it.primaryStopId}" }
                            ) { stopHub ->
                                ScheduleStopSearchCard(
                                    stop = stopHub,
                                    onClick = { onSelectStopHub(stopHub) }
                                )
                            }
                        }
                    }
                }
            }

            matchingRoutes.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = s.noLinesFound,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> {
                // Адаптивная сетка номеров линий (под узкие экраны и увеличенные шрифты)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 56.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(matchingRoutes, key = { it.routeId }) { route ->
                        val isNightBus = TransportMode.isNightLine(route.shortName)
                        Surface(
                            onClick = { onSelectRoute(route) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 38.dp),
                            shape = RoundedCornerShape(7.dp),
                            color = if (isNightBus) NightBusWhite else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isNightBus) {
                                    NightBusWhite
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                }
                            )
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = route.shortName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isNightBus) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleStopSearchCard(
    stop: ScheduleStopSearchItem,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    val modeIcon = when {
        stop.hasRail && !stop.hasTram && !stop.hasBus -> Icons.Default.Train
        stop.hasTram -> Icons.Default.Tram
        else -> Icons.Default.DirectionsBus
    }
    val zonesLabel = "${s.zonePrefix} ${stop.zones.joinToString("/").ifEmpty { "A" }}"
    val platformsSuffix = if (stop.platformCount > 1) s.mergedPlatformsSuffix(stop.platformCount) else ""

    GlassSurface(
        onClick = onClick,
        originalShape = RoundedCornerShape(14.dp),
        glassShape = RoundedCornerShape(18.dp),
        originalColor = MaterialTheme.colorScheme.surface,
        originalBorder = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = modeIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stop.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$zonesLabel$platformsSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (stop.lines.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        stop.lines.take(8).forEach { line ->
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                            ) {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        if (stop.lines.size > 8) {
                            Text(
                                text = "+${stop.lines.size - 8}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                }
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteStopsView(
    state: TimetablesUiState,
    localMapFile: File?,
    onSelectDayType: (TimetableDayType) -> Unit,
    onSelectDirection: (Int) -> Unit,
    onSelectStop: (StaticStopTimetable) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    var showMapView by remember(state.selectedRoute?.routeId) { mutableStateOf(false) }

    Column(modifier = modifier) {
        DayTypeSelectorRow(
            selected = state.selectedDayType,
            onSelect = onSelectDayType,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (state.isLoadingTimetable) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        if (state.directions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = s.noDeparturesThisDay,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        val isGlass = isLiquidGlassTheme
        val dirTabContainer = if (isGlass) {
            LocalLiquidGlassPalette.current.glassSurfaceSubtle
        } else {
            MaterialTheme.colorScheme.surface
        }
        if (state.directions.size > 2) {
            ScrollableTabRow(
                selectedTabIndex = state.selectedDirectionIdx.coerceIn(0, state.directions.lastIndex),
                edgePadding = 12.dp,
                containerColor = dirTabContainer,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                state.directions.forEachIndexed { index, dir ->
                    Tab(
                        selected = state.selectedDirectionIdx == index,
                        onClick = { onSelectDirection(index) },
                        selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                DirectionArrowIcon(
                                    tint = if (state.selectedDirectionIdx == index) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    size = 15.dp
                                )
                                Text(
                                    text = dir.headsign,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    )
                }
            }
        } else if (state.directions.size > 1) {
            TabRow(
                selectedTabIndex = state.selectedDirectionIdx.coerceIn(0, state.directions.lastIndex),
                containerColor = dirTabContainer,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                state.directions.forEachIndexed { index, dir ->
                    Tab(
                        selected = state.selectedDirectionIdx == index,
                        onClick = { onSelectDirection(index) },
                        selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                DirectionArrowIcon(
                                    tint = if (state.selectedDirectionIdx == index) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    size = 15.dp
                                )
                                Text(
                                    text = dir.headsign,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "${s.directionLabel}:",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DirectionArrowIcon(size = 16.dp)
                Text(
                    text = state.directions.first().headsign,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Переключатель «Список | Карта»
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !showMapView,
                onClick = { showMapView = false },
                label = { Text(s.stopsListTab) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            )
            FilterChip(
                selected = showMapView,
                onClick = { showMapView = true },
                label = { Text(s.stopsMapTab) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Map,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            )
        }

        val currentDir = state.currentDirection ?: return
        if (showMapView) {
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val rType = state.selectedRoute?.routeType ?: 3
            val isRail = rType == 2 || rType == 100 || rType == 109
            val lineColorHex = when {
                isRail -> if (isDark) "#F87171" else "#DC2626"
                rType == 0 -> if (isDark) "#34D399" else "#15803D"
                else -> if (isDark) "#38BDF8" else "#0284C7"
            }
            TimetableStopsMapView(
                stops = currentDir.stops,
                routePolyline = currentDir.routeShapePoints,
                lineColorHex = lineColorHex,
                localMapFile = localMapFile,
                onSelectStop = onSelectStop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(currentDir.stops, key = { it.stopId }) { stop ->
                    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val variantAccent = if (isDark) DelayAmber else Color(0xFF9A5B00)
                    Card(
                        onClick = { onSelectStop(stop) },
                        enabled = !stop.isTerminal,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = if (stop.isOptionalDetour) {
                            BorderStroke(1.dp, variantAccent.copy(alpha = 0.45f))
                        } else {
                            null
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            disabledContainerColor = MaterialTheme.colorScheme.surface,
                            disabledContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = stop.stopName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (stop.isOptionalDetour) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = DelayAmber.copy(alpha = if (isDark) 0.22f else 0.16f),
                                            border = BorderStroke(0.6.dp, variantAccent.copy(alpha = 0.5f))
                                        ) {
                                            Text(
                                                text = s.optionalDetourBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = variantAccent,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${s.zonePrefix} ${stop.zoneId}" +
                                        if (stop.platformCode.isNotBlank()) " • ${s.platformPrefix} ${stop.platformCode}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!stop.isTerminal) {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StopTimetableGrid(
    route: RouteEntity,
    stop: StaticStopTimetable,
    dayType: TimetableDayType,
    onSelectDayType: (TimetableDayType) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var nowSec by remember {
        mutableIntStateOf(LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay())
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            val warsaw = ZoneId.of("Europe/Warsaw")
            while (true) {
                nowSec = LocalTime.now(warsaw).toSecondOfDay()
                val nowMs = System.currentTimeMillis()
                val msToNextBoundary = 30_000L - (nowMs % 30_000L)
                delay(msToNextBoundary.coerceAtLeast(1_000L))
            }
        }
    }

    // Группируем отправления по часу (0..27 -> отображаем % 24)
    val byHour = remember(stop.departures) {
        stop.departures.groupBy { (it.departureTimeSec / 3600) % 24 }
            .entries
            .sortedBy { if (it.key < 4) it.key + 24 else it.key }
    }
    val nextDepartureSec = remember(stop.departures, nowSec, dayType) {
        if (dayType == TimetableDayType.TODAY) {
            stop.departures.firstOrNull { it.departureTimeSec >= nowSec }?.departureTimeSec
        } else {
            null
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LineBadge(
                shortName = route.shortName,
                isTram = route.routeType == 0,
                colorHex = route.routeColor,
                textColorHex = route.routeTextColor
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.departuresForStop(stop.stopName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${s.zonePrefix} ${stop.zoneId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        DayTypeSelectorRow(
            selected = dayType,
            onSelect = onSelectDayType,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        if (stop.isOptionalDetour) {
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val variantAccent = if (isDark) DelayAmber else Color(0xFF9A5B00)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = DelayAmber.copy(alpha = if (isDark) 0.18f else 0.13f),
                border = BorderStroke(0.8.dp, variantAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = s.optionalStopNotice,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = variantAccent,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (byHour.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = s.noDeparturesThisDay,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = s.hourColumn,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.width(44.dp)
                    )
                    Text(
                        text = s.minutesColumn,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                HorizontalDivider()
            }

            items(byHour, key = { it.key }) { (hour, entries) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surface,
                            RoundedCornerShape(10.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = String.format(Locale.US, "%02d", hour),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(44.dp)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        entries.forEach { entry ->
                            MinuteBadge(
                                entry = entry,
                                isNext = entry.departureTimeSec == nextDepartureSec
                            )
                        }
                    }
                }
            }

            if (stop.variantLegend.isNotEmpty()) {
                item(key = "variant_legend") {
                    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val variantAccent = if (isDark) DelayAmber else Color(0xFF9A5B00)
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ),
                        border = BorderStroke(0.8.dp, variantAccent.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            stop.variantLegend.forEach { note ->
                                val legendText = when (note.kind) {
                                    StaticVariantKind.DETOUR_VIA -> s.variantDetourLegend(note.code, note.targetLabel)
                                    StaticVariantKind.VARIANT_DESTINATION -> s.variantDestinationLegend(note.code, note.targetLabel)
                                }
                                Text(
                                    text = legendText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinuteBadge(
    entry: StaticDepartureEntry,
    isNext: Boolean
) {
    val minute = (entry.departureTimeSec % 3600) / 60
    val minuteText = String.format(Locale.US, "%02d", minute)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val codeColor = if (isNext) {
        MaterialTheme.colorScheme.onPrimary
    } else if (isDark) {
        DelayAmber
    } else {
        Color(0xFF9A5B00)
    }
    val annotatedLabel = remember(minuteText, entry.variantCode, isNext, isDark) {
        buildAnnotatedString {
            append(minuteText)
            val code = entry.variantCode
            if (!code.isNullOrBlank()) {
                withStyle(
                    SpanStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        baselineShift = BaselineShift.Superscript,
                        color = codeColor
                    )
                ) {
                    append(code)
                }
            }
        }
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = annotatedLabel,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isNext) FontWeight.ExtraBold else FontWeight.Medium,
            textDecoration = if (entry.isLowFloor) TextDecoration.Underline else TextDecoration.None,
            color = if (isNext) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayTypeSelectorRow(
    selected: TimetableDayType,
    onSelect: (TimetableDayType) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            TimetableDayType.TODAY to s.dayToday,
            TimetableDayType.WEEKDAY to s.dayWeekday,
            TimetableDayType.SATURDAY to s.daySaturday,
            TimetableDayType.SUNDAY to s.daySunday
        ).forEach { (type, label) ->
            FilterChip(
                selected = selected == type,
                onClick = { onSelect(type) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun ZtmAlertsHeaderPill(
    alertsCount: Int,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hasAlerts = alertsCount > 0
    val accent = if (hasAlerts) {
        if (isDark) DelayAmber else Color(0xFF9A5B00)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val containerColor = if (hasAlerts) {
        DelayAmber.copy(alpha = if (isDark) 0.18f else 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val borderColor = if (hasAlerts) {
        DelayAmber.copy(alpha = if (isDark) 0.55f else 0.5f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        border = BorderStroke(0.8.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 11.dp,
                vertical = 6.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Campaign,
                contentDescription = s.ztmAlertsTitle,
                tint = accent,
                modifier = Modifier.size(17.dp)
            )
            if (!compact) {
                Text(
                    text = s.ztmAlertsButtonLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (hasAlerts) {
                Surface(
                    shape = CircleShape,
                    color = accent
                ) {
                    Text(
                        text = alertsCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) Color(0xFF1A1400) else Color.White,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentTimetableLinesRow(
    recentRoutes: List<RouteEntity>,
    onSelectRoute: (RouteEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "recent_lines_label") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = s.recentLinesTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        items(recentRoutes, key = { "recent_${it.routeId}" }) { route ->
            val isNightBus = TransportMode.isNightLine(route.shortName)
            val isRail = route.routeType == 2 || route.routeType == 100 || route.routeType == 109
            val icon = when {
                isRail -> Icons.Default.Train
                route.routeType == 0 -> Icons.Default.Tram
                else -> Icons.Default.DirectionsBus
            }
            Surface(
                onClick = { onSelectRoute(route) },
                shape = RoundedCornerShape(10.dp),
                color = if (isNightBus) {
                    NightBusWhite
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    width = 0.8.dp,
                    color = if (isNightBus) {
                        NightBusWhite
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    }
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isNightBus) NightBusOnWhite else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = route.shortName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isNightBus) NightBusOnWhite else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ZtmAlertsBottomSheet(
    alerts: List<ZtmServiceAlert>,
    routesByShortName: Map<String, RouteEntity>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onSelectLine: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (isDark) DelayAmber else Color(0xFF9A5B00)
    val hasAnyClickableLine = remember(alerts, routesByShortName) {
        alerts.any { alert ->
            alert.affectedLines.any { it.trim().uppercase() in routesByShortName }
        }
    }

    val isGlass = isLiquidGlassTheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = adaptiveDialogContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = adaptiveModalScrimColor(),
        shape = RoundedCornerShape(
            topStart = if (isGlass) 28.dp else 24.dp,
            topEnd = if (isGlass) 28.dp else 24.dp
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Campaign,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.ztmAlertsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (alerts.isNotEmpty()) {
                        Text(
                            text = if (hasAnyClickableLine) {
                                "${s.ztmAlertsCount(alerts.size)} • ${s.ztmAlertTapLineHint}"
                            } else {
                                s.ztmAlertsCount(alerts.size)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = s.refresh
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = s.close
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            if (alerts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.ztmAlertsEmpty,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(alerts, key = { it.id }) { alert ->
                        ZtmAlertCard(
                            alert = alert,
                            routesByShortName = routesByShortName,
                            onSelectLine = onSelectLine
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZtmAlertCard(
    alert: ZtmServiceAlert,
    routesByShortName: Map<String, RouteEntity>,
    onSelectLine: (String) -> Unit
) {
    val s = LocalStrings.current
    val uriHandler = LocalUriHandler.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (isDark) DelayAmber else Color(0xFF9A5B00)
    val linkColor = MaterialTheme.colorScheme.primary

    val segments = remember(alert.description) {
        ZtmAlertsRepository.parseAlertTextSegments(alert.description)
    }
    val descriptionContainsAlertUrl = remember(segments, alert.url) {
        val targetUrl = alert.url?.trim() ?: return@remember false
        segments.any { it is AlertTextSegment.Link && it.url.equals(targetUrl, ignoreCase = true) }
    }

    GlassSurface(
        originalShape = RoundedCornerShape(14.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.35f else 0.45f),
        originalBorder = BorderStroke(0.75.dp, DelayAmber.copy(alpha = 0.4f)),
        variant = GlassSurfaceVariant.SUBTLE,
        glassAccentColor = DelayAmber,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (alert.affectedLines.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    alert.affectedLines.forEach { line ->
                        val matchedRoute = routesByShortName[line.trim().uppercase()]
                        val isClickable = matchedRoute != null
                        val isNight = TransportMode.isNightLine(line)
                        Surface(
                            onClick = { if (isClickable) onSelectLine(line) },
                            enabled = isClickable,
                            shape = RoundedCornerShape(7.dp),
                            color = when {
                                isNight && isClickable -> NightBusWhite
                                isClickable -> DelayAmber.copy(alpha = if (isDark) 0.24f else 0.18f)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = BorderStroke(
                                width = if (isClickable) 0.9.dp else 0.6.dp,
                                color = when {
                                    isNight && isClickable -> NightBusWhite
                                    isClickable -> accent.copy(alpha = 0.7f)
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isNight && isClickable -> NightBusOnWhite
                                        isClickable -> accent
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (isClickable) {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = if (isNight) NightBusOnWhite else accent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = alert.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (alert.publishedLabel.isNotBlank()) {
                Text(
                    text = alert.publishedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (alert.description.isNotBlank() && !alert.description.equals(alert.title, ignoreCase = true)) {
                LinkifiedAlertText(
                    segments = segments,
                    linkColor = linkColor,
                    onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } }
                )
            } else if (segments.any { it is AlertTextSegment.Link }) {
                LinkifiedAlertText(
                    segments = segments,
                    linkColor = linkColor,
                    onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } }
                )
            }

            val externalUrl = alert.url?.takeIf { it.isNotBlank() && !descriptionContainsAlertUrl }
            if (externalUrl != null) {
                Row(
                    modifier = Modifier
                        .clickable { runCatching { uriHandler.openUri(externalUrl) } }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = s.ztmAlertOpenWebsite,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = TextDecoration.Underline,
                        color = linkColor
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = linkColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkifiedAlertText(
    segments: List<AlertTextSegment>,
    linkColor: Color,
    onOpenUrl: (String) -> Unit
) {
    val annotated = remember(segments, linkColor) {
        buildAnnotatedString {
            segments.forEach { seg ->
                when (seg) {
                    is AlertTextSegment.Plain -> append(seg.text)
                    is AlertTextSegment.Link -> {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "ZTM_URL",
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = linkColor,
                                        textDecoration = TextDecoration.Underline,
                                        fontWeight = FontWeight.Medium
                                    )
                                ),
                                linkInteractionListener = { onOpenUrl(seg.url) }
                            )
                        ) {
                            append(seg.label)
                        }
                    }
                }
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface
    )
}
