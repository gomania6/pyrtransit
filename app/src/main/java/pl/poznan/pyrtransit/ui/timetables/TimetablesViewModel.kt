package pl.poznan.pyrtransit.ui.timetables

import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.local.RecentTimetableLine
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.ZtmAlertsRepository
import pl.poznan.pyrtransit.data.realtime.ZtmServiceAlert
import java.io.File
import pl.poznan.pyrtransit.domain.routing.ScheduleStopSearchItem
import pl.poznan.pyrtransit.domain.routing.StaticDirectionTimetable
import pl.poznan.pyrtransit.domain.routing.StaticStopTimetable
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoard
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoardBuilder
import pl.poznan.pyrtransit.domain.routing.TimetableDayType
import pl.poznan.pyrtransit.domain.routing.TimetablesSearchEngine
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot

enum class LineCategoryFilter {
    TRAMS,
    BUSES,
    RAIL
}

@Immutable
data class TimetablesUiState(
    val isLoadingRoutes: Boolean = true,
    val allRoutes: List<RouteEntity> = emptyList(),
    val allSearchStops: List<ScheduleStopSearchItem> = emptyList(),
    val recentLineRefs: List<RecentTimetableLine> = emptyList(),
    val isRefreshingAlerts: Boolean = false,
    val searchQuery: String = "",
    val categoryFilter: LineCategoryFilter = LineCategoryFilter.TRAMS,

    val selectedRoute: RouteEntity? = null,
    val selectedDayType: TimetableDayType = TimetableDayType.TODAY,
    val isLoadingTimetable: Boolean = false,
    val directions: List<StaticDirectionTimetable> = emptyList(),
    val selectedDirectionIdx: Int = 0,
    val selectedStop: StaticStopTimetable? = null,

    val selectedVirtualStopItem: ScheduleStopSearchItem? = null,
    val selectedVirtualStopBoard: StopVirtualBoard? = null,
    val selectedVirtualStopLineFilter: String? = null,
    val isLoadingVirtualStopBoard: Boolean = false,
    val isRefreshingVirtualStopBoard: Boolean = false
) {
    val filteredRoutes: List<RouteEntity>
        get() {
            if (searchQuery.isNotBlank()) {
                return TimetablesSearchEngine.searchLines(allRoutes, searchQuery)
            }
            return allRoutes.filter { route ->
                val isRailType = route.routeType == 2 ||
                    route.routeType == 100 ||
                    route.routeType == 109 ||
                    route.routeId.startsWith("rail_")
                when (categoryFilter) {
                    LineCategoryFilter.TRAMS -> route.routeType == 0
                    LineCategoryFilter.BUSES -> route.routeType != 0 && !isRailType
                    LineCategoryFilter.RAIL -> isRailType
                }
            }
        }

    val filteredStops: List<ScheduleStopSearchItem>
        get() = if (searchQuery.isBlank()) {
            emptyList()
        } else {
            TimetablesSearchEngine.searchStops(
                stops = allSearchStops,
                rawQuery = searchQuery,
                limit = TimetablesSearchEngine.MAX_STOP_RESULTS
            )
        }

    val routesByShortName: Map<String, RouteEntity>
        get() = buildMap(allRoutes.size) {
            allRoutes.forEach { route ->
                val key = route.shortName.trim().uppercase()
                if (key.isNotEmpty() && key !in this) {
                    put(key, route)
                }
            }
        }

    val recentRoutes: List<RouteEntity>
        get() {
            if (recentLineRefs.isEmpty() || allRoutes.isEmpty()) return emptyList()
            val byId = allRoutes.associateBy { it.routeId }
            val byShort = routesByShortName
            val seen = HashSet<String>()
            val out = ArrayList<RouteEntity>(recentLineRefs.size)
            for (ref in recentLineRefs) {
                val match = byId[ref.routeId] ?: byShort[ref.shortName.trim().uppercase()] ?: continue
                if (seen.add(match.routeId)) {
                    out.add(match)
                    if (out.size >= PreferencesRepository.MAX_RECENT_TIMETABLE_LINES) break
                }
            }
            return out
        }

    val currentDirection: StaticDirectionTimetable?
        get() = directions.getOrNull(selectedDirectionIdx)
}

class TimetablesViewModel(
    private val transitGraphRepository: TransitGraphRepository,
    private val mapDownloader: MapDownloader,
    private val ztmAlertsRepository: ZtmAlertsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pedestrianRouter: PedestrianRouter,
    private val realtimeRepository: RealtimeRepository
) : ViewModel() {

    fun getLocalMapFile(): File? =
        mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }

    private val _uiState = MutableStateFlow(TimetablesUiState())
    val uiState: StateFlow<TimetablesUiState> = _uiState.asStateFlow()

    val ztmAlerts: StateFlow<List<ZtmServiceAlert>> = ztmAlertsRepository.alerts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val corridorTrafficSnapshot: StateFlow<CorridorTrafficSnapshot> =
        realtimeRepository.corridorTrafficSnapshot

    private var timetableJob: Job? = null
    private var virtualBoardJob: Job? = null
    private var virtualBoardTickerJob: Job? = null
    private var isScreenActive: Boolean = false

    fun setScreenActive(active: Boolean) {
        if (isScreenActive == active) return
        isScreenActive = active
        if (!active) {
            virtualBoardTickerJob?.cancel()
            virtualBoardTickerJob = null
        } else {
            val openStop = _uiState.value.selectedVirtualStopItem
            if (openStop != null) {
                refreshVirtualStopBoard(silent = true)
                startVirtualBoardAutoRefresh(openStop)
            }
        }
    }

    init {
        loadRoutes()
        viewModelScope.launch { ztmAlertsRepository.refreshIfStale() }
        viewModelScope.launch {
            preferencesRepository.recentTimetableLines.collect { refs ->
                _uiState.update { it.copy(recentLineRefs = refs) }
            }
        }
        // Автоматически обновляем список линий и офлайн-индекс остановок при загрузке/обновлении графа
        viewModelScope.launch {
            transitGraphRepository.graph.collect { graph ->
                if (graph != null) {
                    loadRoutes()
                }
            }
        }
        // При поступлении свежих GTFS-RT пакетов обновляем открытое виртуальное табло остановки
        viewModelScope.launch {
            realtimeRepository.lastUpdatedTimestamp.collect { ts ->
                if (ts > 0L && isScreenActive && _uiState.value.selectedVirtualStopBoard != null) {
                    refreshVirtualStopBoard(silent = true)
                }
            }
        }
    }

    fun loadRoutes() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRoutes = true) }
            val (routes, searchStops) = withContext(Dispatchers.Default) {
                val allRoutes = transitGraphRepository.getAllRoutesSorted()
                val platforms = suspendRunCatching { transitGraphRepository.getAllStopPlatforms() }.getOrDefault(emptyList())
                val dedupedStops = TimetablesSearchEngine.deduplicateStops(platforms)
                allRoutes to dedupedStops
            }
            _uiState.update {
                it.copy(
                    isLoadingRoutes = false,
                    allRoutes = routes,
                    allSearchStops = searchStops
                )
            }
        }
    }

    fun refreshAlerts(force: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingAlerts = true) }
            suspendRunCatching { ztmAlertsRepository.refreshIfStale(force = force) }
            _uiState.update { it.copy(isRefreshingAlerts = false) }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onCategoryChange(filter: LineCategoryFilter) {
        _uiState.update { it.copy(categoryFilter = filter) }
    }

    fun selectRoute(route: RouteEntity) {
        _uiState.update {
            it.copy(
                selectedRoute = route,
                selectedDirectionIdx = 0,
                selectedStop = null
            )
        }
        viewModelScope.launch {
            preferencesRepository.recordRecentTimetableLine(route.routeId, route.shortName)
        }
        loadTimetable(route, _uiState.value.selectedDayType)
    }

    /**
     * Переходит прямо в статическое расписание линии по её номеру (например, из карточки объявления ZTM).
     */
    fun selectRouteByShortName(lineShortName: String): Boolean {
        val key = lineShortName.trim().uppercase()
        if (key.isEmpty()) return false
        val route = _uiState.value.routesByShortName[key] ?: return false
        selectRoute(route)
        return true
    }

    fun clearSelectedRoute() {
        timetableJob?.cancel()
        _uiState.update {
            it.copy(
                selectedRoute = null,
                isLoadingTimetable = false,
                directions = emptyList(),
                selectedStop = null
            )
        }
    }

    fun selectDayType(dayType: TimetableDayType) {
        val state = _uiState.value
        val route = state.selectedRoute ?: return
        val preserveStopId = state.selectedStop?.stopId
        val preserveDirIdx = state.selectedDirectionIdx
        _uiState.update { it.copy(selectedDayType = dayType) }
        loadTimetable(
            route = route,
            dayType = dayType,
            preferredDirectionIdx = preserveDirIdx,
            preferredStopId = preserveStopId
        )
    }

    fun selectDirection(index: Int) {
        _uiState.update { it.copy(selectedDirectionIdx = index, selectedStop = null) }
    }

    fun selectStop(stop: StaticStopTimetable) {
        _uiState.update { it.copy(selectedStop = stop) }
    }

    fun clearSelectedStop() {
        _uiState.update { it.copy(selectedStop = null) }
    }

    fun openVirtualStopBoard(stopItem: ScheduleStopSearchItem) {
        virtualBoardJob?.cancel()
        virtualBoardTickerJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVirtualStopItem = stopItem,
                selectedVirtualStopLineFilter = null,
                isLoadingVirtualStopBoard = true,
                isRefreshingVirtualStopBoard = false
            )
        }
        virtualBoardJob = viewModelScope.launch {
            val board = suspendRunCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = stopItem.primaryStopId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = stopItem.stopIds,
                    routeShortNameFilter = null
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedVirtualStopItem?.primaryStopId == stopItem.primaryStopId) {
                    state.copy(
                        selectedVirtualStopBoard = board,
                        isLoadingVirtualStopBoard = false
                    )
                } else {
                    state.copy(isLoadingVirtualStopBoard = false)
                }
            }
        }
        startVirtualBoardAutoRefresh(stopItem)
    }

    fun setVirtualStopBoardLineFilter(lineShortName: String?) {
        _uiState.update { state ->
            val next = if (lineShortName != null && state.selectedVirtualStopLineFilter.equals(lineShortName, ignoreCase = true)) {
                null
            } else {
                lineShortName
            }
            state.copy(selectedVirtualStopLineFilter = next)
        }
        if (_uiState.value.selectedVirtualStopItem != null) {
            refreshVirtualStopBoard(silent = true)
        }
    }

    fun refreshVirtualStopBoard(silent: Boolean = false) {
        val stopItem = _uiState.value.selectedVirtualStopItem ?: return
        val lineFilter = _uiState.value.selectedVirtualStopLineFilter
        virtualBoardJob?.cancel()
        if (!silent) {
            _uiState.update { it.copy(isLoadingVirtualStopBoard = true) }
        }
        virtualBoardJob = viewModelScope.launch {
            val board = suspendRunCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = stopItem.primaryStopId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = stopItem.stopIds,
                    routeShortNameFilter = lineFilter
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedVirtualStopItem?.primaryStopId == stopItem.primaryStopId) {
                    val prunedFallback = state.selectedVirtualStopBoard?.let { existing ->
                        existing.copy(
                            departures = StopVirtualBoardBuilder.filterActiveDepartures(
                                departures = existing.departures,
                                nowEpochMs = System.currentTimeMillis(),
                                lineFilter = state.selectedVirtualStopLineFilter
                            )
                        )
                    }
                    state.copy(
                        selectedVirtualStopBoard = board ?: prunedFallback,
                        isLoadingVirtualStopBoard = false,
                        isRefreshingVirtualStopBoard = false
                    )
                } else {
                    state.copy(isLoadingVirtualStopBoard = false, isRefreshingVirtualStopBoard = false)
                }
            }
        }
    }

    fun forceRefreshVirtualStopBoard() {
        val stopItem = _uiState.value.selectedVirtualStopItem ?: return
        virtualBoardJob?.cancel()
        _uiState.update { it.copy(isRefreshingVirtualStopBoard = true) }
        virtualBoardJob = viewModelScope.launch {
            suspendRunCatching { realtimeRepository.refreshOnce() }
            val lineFilter = _uiState.value.selectedVirtualStopLineFilter
            val board = suspendRunCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = stopItem.primaryStopId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = stopItem.stopIds,
                    routeShortNameFilter = lineFilter
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedVirtualStopItem?.primaryStopId == stopItem.primaryStopId) {
                    state.copy(
                        selectedVirtualStopBoard = board ?: state.selectedVirtualStopBoard,
                        isLoadingVirtualStopBoard = false,
                        isRefreshingVirtualStopBoard = false
                    )
                } else {
                    state.copy(isLoadingVirtualStopBoard = false, isRefreshingVirtualStopBoard = false)
                }
            }
        }
    }

    fun closeVirtualStopBoard() {
        virtualBoardJob?.cancel()
        virtualBoardTickerJob?.cancel()
        virtualBoardTickerJob = null
        _uiState.update {
            it.copy(
                selectedVirtualStopItem = null,
                selectedVirtualStopBoard = null,
                selectedVirtualStopLineFilter = null,
                isLoadingVirtualStopBoard = false,
                isRefreshingVirtualStopBoard = false
            )
        }
    }

    private fun startVirtualBoardAutoRefresh(stopItem: ScheduleStopSearchItem) {
        virtualBoardTickerJob?.cancel()
        if (!isScreenActive) return
        virtualBoardTickerJob = viewModelScope.launch {
            while (isActive && isScreenActive) {
                delay(15_000L)
                if (!isScreenActive) break
                val cur = _uiState.value.selectedVirtualStopItem
                if (cur?.primaryStopId != stopItem.primaryStopId) break
                if (realtimeRepository.isUiForeground || realtimeRepository.isAppInForeground) {
                    suspendRunCatching { realtimeRepository.refreshOnce() }
                }
                refreshVirtualStopBoard(silent = true)
            }
        }
    }

    private fun loadTimetable(
        route: RouteEntity,
        dayType: TimetableDayType,
        preferredDirectionIdx: Int = 0,
        preferredStopId: String? = null
    ) {
        timetableJob?.cancel()
        timetableJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTimetable = true, directions = emptyList()) }
            val rawDirs = transitGraphRepository.loadStaticTimetableForRoute(route, dayType)
            val dirs = withContext(Dispatchers.IO) {
                rawDirs.map { dir ->
                    if (dir.routeShapePoints.size >= 2 || dir.referenceStopPoints.size < 2) {
                        dir
                    } else {
                        dir.copy(routeShapePoints = buildRoadGraphFallbackPolyline(dir.referenceStopPoints))
                    }
                }
            }
            val safeDirIdx = preferredDirectionIdx.coerceIn(0, (dirs.lastIndex).coerceAtLeast(0))
            val preferredDirStop = if (preferredStopId != null) {
                dirs.getOrNull(safeDirIdx)?.stops?.firstOrNull { it.stopId == preferredStopId }
            } else {
                null
            }
            val matchedStop = preferredDirStop ?: if (preferredStopId != null) {
                dirs.firstNotNullOfOrNull { d -> d.stops.firstOrNull { it.stopId == preferredStopId } }
            } else {
                null
            }
            val resolvedDirIdx = when {
                preferredDirStop != null -> safeDirIdx
                matchedStop != null -> dirs.indexOfFirst { d -> d.stops.any { it.stopId == matchedStop.stopId } }
                    .takeIf { it >= 0 } ?: safeDirIdx
                else -> safeDirIdx
            }
            _uiState.update {
                it.copy(
                    isLoadingTimetable = false,
                    directions = dirs,
                    selectedDirectionIdx = resolvedDirIdx,
                    selectedStop = if (preferredStopId != null) matchedStop else null
                )
            }
        }
    }

    private suspend fun buildRoadGraphFallbackPolyline(
        stopCoords: List<Pair<Double, Double>>
    ): List<Pair<Double, Double>> {
        if (stopCoords.size < 2) return stopCoords
        val out = ArrayList<Pair<Double, Double>>(stopCoords.size * 6)
        for (i in 0 until stopCoords.lastIndex) {
            val from = stopCoords[i]
            val to = stopCoords[i + 1]
            val segment = suspendRunCatching {
                pedestrianRouter.findPath(
                    fromLat = from.first,
                    fromLon = from.second,
                    toLat = to.first,
                    toLon = to.second,
                    allowOnlineFallback = false
                ).points
            }.getOrNull().orEmpty()
            val pts = if (segment.size >= 2) segment else listOf(from, to)
            for (pt in pts) {
                if (out.isEmpty() || out.last() != pt) {
                    out.add(pt)
                }
            }
        }
        return out
    }
}
