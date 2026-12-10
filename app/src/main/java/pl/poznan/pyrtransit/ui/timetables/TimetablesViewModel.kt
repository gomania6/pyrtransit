package pl.poznan.pyrtransit.ui.timetables

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
import pl.poznan.pyrtransit.domain.routing.StaticDirectionTimetable
import pl.poznan.pyrtransit.domain.routing.StaticStopTimetable
import pl.poznan.pyrtransit.domain.routing.TextSearchUtils
import pl.poznan.pyrtransit.domain.routing.TimetableDayType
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
    val recentLineRefs: List<RecentTimetableLine> = emptyList(),
    val isRefreshingAlerts: Boolean = false,
    val searchQuery: String = "",
    val categoryFilter: LineCategoryFilter = LineCategoryFilter.TRAMS,

    val selectedRoute: RouteEntity? = null,
    val selectedDayType: TimetableDayType = TimetableDayType.TODAY,
    val isLoadingTimetable: Boolean = false,
    val directions: List<StaticDirectionTimetable> = emptyList(),
    val selectedDirectionIdx: Int = 0,
    val selectedStop: StaticStopTimetable? = null
) {
    val filteredRoutes: List<RouteEntity>
        get() {
            val q = TextSearchUtils.foldDiacritics(searchQuery)
            return allRoutes.filter { route ->
                if (q.isNotEmpty()) {
                    // При поиске ищем по всем линиям сразу, чтобы не переключать вкладку вручную
                    TextSearchUtils.foldDiacritics(route.shortName).contains(q) ||
                        TextSearchUtils.foldDiacritics(route.longName).contains(q)
                } else {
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

    init {
        loadRoutes()
        viewModelScope.launch { ztmAlertsRepository.refreshIfStale() }
        viewModelScope.launch {
            preferencesRepository.recentTimetableLines.collect { refs ->
                _uiState.update { it.copy(recentLineRefs = refs) }
            }
        }
        // Автоматически обновляем список линий, как только граф/расписание догрузилось или обновилось в фоне
        viewModelScope.launch {
            transitGraphRepository.graph.collect { graph ->
                if (graph != null) {
                    loadRoutes()
                }
            }
        }
    }

    fun loadRoutes() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRoutes = true) }
            val routes = transitGraphRepository.getAllRoutesSorted()
            _uiState.update { it.copy(isLoadingRoutes = false, allRoutes = routes) }
        }
    }

    fun refreshAlerts(force: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingAlerts = true) }
            runCatching { ztmAlertsRepository.refreshIfStale(force = force) }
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
            val segment = runCatching {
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
