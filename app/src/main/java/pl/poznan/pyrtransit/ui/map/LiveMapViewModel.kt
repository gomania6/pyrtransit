package pl.poznan.pyrtransit.ui.map

import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.UserLocation
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.routing.LiveRouteStopPoint
import pl.poznan.pyrtransit.domain.routing.MapStopCluster
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoard
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoardBuilder
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.domain.routing.VehiclePositionHistoryTracker
import pl.poznan.pyrtransit.domain.routing.VehicleUpcomingStop
import java.io.File

enum class LiveMapVehicleFilter {
    ALL,
    TRAMS,
    BUSES
}

@Immutable
data class EnrichedMapVehicle(
    val vehicleId: String,
    val lineLabel: String,
    val isTram: Boolean,
    val isNight: Boolean,
    val headsign: String,
    val tripId: String?,
    val routeId: String?,
    val latitude: Double,
    val longitude: Double,
    val bearing: Float?,
    val delaySeconds: Int,
    val timestampEpochSec: Long?,
    val currentStopId: String?,
    val currentStopSequence: Int? = null,
    val colorHex: String,
    val vehicleNumber: Int? = null,
    val equipmentMask: Short = VehicleEquipmentMask.UNKNOWN
)

@Immutable
data class SelectedMapVehicleInfo(
    val vehicle: EnrichedMapVehicle,
    val headsign: String,
    val currentStopName: String?,
    val nextStopName: String?,
    val routeCoordinates: List<Pair<Double, Double>>,
    val routeStops: List<LiveRouteStopPoint>,
    val upcomingStops: List<VehicleUpcomingStop> = emptyList(),
    val lastUpdatedEpochMs: Long
)

@Immutable
data class LiveMapLineSuggestion(
    val shortName: String,
    val isTram: Boolean,
    val isRail: Boolean = false,
    val isNight: Boolean = false,
    val colorHex: String? = null,
    val activeVehicleCount: Int = 0
)

@Immutable
data class LiveMapUiState(
    val localMapFile: File? = null,
    val userLocation: UserLocation? = null,
    val filter: LiveMapVehicleFilter = LiveMapVehicleFilter.ALL,
    val lineQuery: String = "",
    val allRouteMeta: List<LiveMapLineSuggestion> = emptyList(),
    val lineSuggestions: List<LiveMapLineSuggestion> = emptyList(),
    val allVehicles: List<EnrichedMapVehicle> = emptyList(),
    val filteredVehicles: List<EnrichedMapVehicle> = emptyList(),
    val queryMatchedAllModesCount: Int = 0,
    val selectedVehicle: SelectedMapVehicleInfo? = null,
    val allStopClusters: List<MapStopCluster> = emptyList(),
    val visibleStopClusters: List<MapStopCluster> = emptyList(),
    val selectedStopClusterId: String? = null,
    val selectedStopBoard: StopVirtualBoard? = null,
    val selectedStopLineFilter: String? = null,
    val isLoadingStopBoard: Boolean = false,
    val isRefreshingStopBoard: Boolean = false,
    val salesPoints: List<SalesPoint> = emptyList(),
    val selectedSalesPoint: SalesPoint? = null,
    val isRefreshing: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class LiveMapViewModel(
    private val realtimeRepository: RealtimeRepository,
    private val transitGraphRepository: TransitGraphRepository,
    private val mapDownloader: MapDownloader,
    private val locationProvider: LocationProvider,
    private val salesPointsRepository: SalesPointsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LiveMapUiState(
            localMapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }
        )
    )
    val uiState: StateFlow<LiveMapUiState> = _uiState.asStateFlow()

    // Пробрасываем горячие StateFlow напрямую, чтобы при открытии карты маркеры не мигали через Offline/0L.
    val realtimeStatus: StateFlow<RealtimeStatus> = realtimeRepository.status

    val lastUpdatedTimestamp: StateFlow<Long> = realtimeRepository.lastUpdatedTimestamp

    /** Признак видимости экрана карты (ON_START..ON_STOP). При уходе с экрана все тикеры и пересчёты останавливаются. */
    private val _isScreenActive = MutableStateFlow(false)
    val isScreenActive: StateFlow<Boolean> = _isScreenActive.asStateFlow()

    private var selectJob: Job? = null
    private var stopBoardJob: Job? = null
    private var stopBoardTickerJob: Job? = null
    private var initialRefreshDone: Boolean = false
    private val bearingHistoryTracker = VehiclePositionHistoryTracker()

    /**
     * Управляет жизненным циклом фоновых подписок экрана карты:
     * при `active = false` (`ON_PAUSE`/`ON_STOP`/закрытие экрана) немедленно останавливает
     * тикер виртуального табло, отменяет незавершённые задачи и приостанавливает пересчёт маркеров;
     * при `active = true` возобновляет актуальные подписки без задержек.
     */
    fun setScreenActive(active: Boolean) {
        val prev = _isScreenActive.value
        if (prev == active) return
        _isScreenActive.value = active
        if (!active) {
            stopBoardTickerJob?.cancel()
            stopBoardTickerJob = null
            stopBoardJob?.cancel()
            stopBoardJob = null
            selectJob?.cancel()
            selectJob = null
        } else {
            if (!initialRefreshDone) {
                initialRefreshDone = true
                viewModelScope.launch {
                    suspendRunCatching { realtimeRepository.refreshOnce() }
                }
            }
            val openClusterId = _uiState.value.selectedStopClusterId
            if (openClusterId != null && _uiState.value.selectedStopBoard != null) {
                refreshSelectedStopBoard(silent = true)
                startStopBoardAutoRefresh(openClusterId)
            }
        }
    }

    init {
        viewModelScope.launch {
            transitGraphRepository.ensureLoadedForToday()
            val loc = locationProvider.getCurrentOrFallbackLocation()
            _uiState.update { it.copy(userLocation = loc) }
        }
        viewModelScope.launch {
            transitGraphRepository.graph.collect { graph ->
                if (graph != null) {
                    val (clusters, routeMeta) = withContext(Dispatchers.Default) {
                        val platforms = suspendRunCatching { transitGraphRepository.getAllStopPlatforms() }
                            .getOrDefault(emptyList())
                        val builtClusters = StopVirtualBoardBuilder.clusterPlatformsByName(platforms)
                        val routes = suspendRunCatching { transitGraphRepository.getAllRoutesSorted() }
                            .getOrDefault(emptyList())
                            .mapNotNull { r ->
                                val short = r.shortName.trim()
                                if (short.isEmpty()) return@mapNotNull null
                                val isTram = r.routeType == 0 || r.routeType == 900
                                val isRail = r.routeType == 2 || r.routeType == 100 || r.routeType == 109
                                LiveMapLineSuggestion(
                                    shortName = short,
                                    isTram = isTram,
                                    isRail = isRail,
                                    isNight = TransportMode.isNightLine(short),
                                    colorHex = r.routeColor
                                )
                            }
                            .distinctBy { it.shortName.uppercase() }
                        builtClusters to routes
                    }
                    _uiState.update { state ->
                        val filteredVeh = applyFilter(state.allVehicles, routeMeta, state.filter, state.lineQuery)
                        val allModesCount = if (state.lineQuery.isBlank()) {
                            state.allVehicles.size
                        } else {
                            applyFilter(state.allVehicles, routeMeta, LiveMapVehicleFilter.ALL, state.lineQuery).size
                        }
                        state.copy(
                            allRouteMeta = routeMeta,
                            lineSuggestions = buildLineSuggestions(routeMeta, state.allVehicles, state.filter, state.lineQuery),
                            filteredVehicles = filteredVeh,
                            queryMatchedAllModesCount = allModesCount,
                            allStopClusters = clusters,
                            visibleStopClusters = applyStopFilter(clusters, routeMeta, state.filter, state.lineQuery)
                        )
                    }
                    if (_uiState.value.selectedStopBoard != null) {
                        refreshSelectedStopBoard(silent = true)
                    }
                }
            }
        }
        viewModelScope.launch {
            if (salesPointsRepository.salesPoints.value.isEmpty()) {
                suspendRunCatching { salesPointsRepository.syncIfStale(force = false) }
            }
        }
        viewModelScope.launch {
            salesPointsRepository.salesPoints.collect { points ->
                _uiState.update { state ->
                    val currentSelId = state.selectedSalesPoint?.id
                    state.copy(
                        salesPoints = points,
                        selectedSalesPoint = if (currentSelId != null) {
                            points.firstOrNull { it.id == currentSelId }
                        } else {
                            null
                        }
                    )
                }
            }
        }
        viewModelScope.launch {
            _isScreenActive.flatMapLatest { active ->
                if (!active) {
                    emptyFlow()
                } else {
                    combine(
                        realtimeRepository.vehicles,
                        realtimeRepository.lastUpdatedTimestamp,
                        transitGraphRepository.graph,
                        realtimeRepository.vehicleDictionaryVersion
                    ) { rawVehicles, lastSyncMs, _, _ ->
                        rawVehicles to lastSyncMs
                    }
                }
            }.collect { (rawVehicles, lastSyncMs) ->
                val nowMs = System.currentTimeMillis()
                val enriched = withContext(Dispatchers.Default) {
                    rawVehicles.map { v -> enrichVehicle(v, nowMs) }
                }
                val currentSelectedId = _uiState.value.selectedVehicle?.vehicle?.vehicleId
                val effectiveSyncMs = lastSyncMs.takeIf { it > 0L } ?: nowMs
                val refreshedUpcomingStops = if (currentSelectedId != null) {
                    val updatedVeh = enriched.firstOrNull { it.vehicleId == currentSelectedId }
                    if (updatedVeh != null) {
                        withContext(Dispatchers.Default) {
                            transitGraphRepository.resolveUpcomingStopsForTrip(
                                tripId = updatedVeh.tripId,
                                currentStopId = updatedVeh.currentStopId,
                                currentStopSequence = updatedVeh.currentStopSequence,
                                vehicleLat = updatedVeh.latitude,
                                vehicleLon = updatedVeh.longitude
                            )
                        }
                    } else {
                        null
                    }
                } else {
                    null
                }
                _uiState.update { state ->
                    val filtered = applyFilter(enriched, state.allRouteMeta, state.filter, state.lineQuery)
                    val allModesCount = if (state.lineQuery.isBlank()) {
                        enriched.size
                    } else {
                        applyFilter(enriched, state.allRouteMeta, LiveMapVehicleFilter.ALL, state.lineQuery).size
                    }
                    val suggestions = buildLineSuggestions(state.allRouteMeta, enriched, state.filter, state.lineQuery)
                    val refreshedSelected = if (currentSelectedId != null) {
                        val updatedVeh = enriched.firstOrNull { it.vehicleId == currentSelectedId }
                        val prevSel = state.selectedVehicle
                        if (updatedVeh != null && prevSel != null) {
                            val mergedVeh = updatedVeh.copy(
                                isTram = prevSel.vehicle.isTram,
                                headsign = prevSel.vehicle.headsign.ifBlank { updatedVeh.headsign }
                            )
                            val updatedSnap = transitGraphRepository.resolveVehicleRouteSnapshot(
                                tripId = updatedVeh.tripId,
                                routeId = updatedVeh.routeId,
                                label = updatedVeh.lineLabel,
                                currentStopId = updatedVeh.currentStopId,
                                vehicleLat = updatedVeh.latitude,
                                vehicleLon = updatedVeh.longitude,
                                bearing = updatedVeh.bearing
                            )
                            val sanitizedDelay = sanitizeVehicleDelayAtTerminus(
                                delaySeconds = mergedVeh.delaySeconds,
                                currentStopSequence = updatedVeh.currentStopSequence,
                                currentStopName = updatedSnap?.currentStopName ?: prevSel.currentStopName,
                                firstRouteStopName = (updatedSnap?.stops ?: prevSel.routeStops).firstOrNull()?.stopName
                            )
                            prevSel.copy(
                                vehicle = mergedVeh.copy(delaySeconds = sanitizedDelay),
                                currentStopName = updatedSnap?.currentStopName ?: prevSel.currentStopName,
                                nextStopName = updatedSnap?.nextStopName ?: prevSel.nextStopName,
                                upcomingStops = refreshedUpcomingStops ?: prevSel.upcomingStops,
                                lastUpdatedEpochMs = effectiveSyncMs
                            )
                        } else {
                            prevSel
                        }
                    } else {
                        null
                    }
                    state.copy(
                        allVehicles = enriched,
                        filteredVehicles = filtered,
                        queryMatchedAllModesCount = allModesCount,
                        lineSuggestions = suggestions,
                        selectedVehicle = refreshedSelected
                    )
                }
                if (_uiState.value.selectedStopBoard != null) {
                    refreshSelectedStopBoard(silent = true)
                }
            }
        }
    }

    fun setFilter(filter: LiveMapVehicleFilter) {
        _uiState.update { state ->
            state.copy(
                filter = filter,
                filteredVehicles = applyFilter(state.allVehicles, state.allRouteMeta, filter, state.lineQuery),
                lineSuggestions = buildLineSuggestions(state.allRouteMeta, state.allVehicles, filter, state.lineQuery),
                visibleStopClusters = applyStopFilter(state.allStopClusters, state.allRouteMeta, filter, state.lineQuery)
            )
        }
    }

    fun onLineQueryChange(query: String) {
        _uiState.update { state ->
            val allModesCount = if (query.isBlank()) {
                state.allVehicles.size
            } else {
                applyFilter(state.allVehicles, state.allRouteMeta, LiveMapVehicleFilter.ALL, query).size
            }
            state.copy(
                lineQuery = query,
                filteredVehicles = applyFilter(state.allVehicles, state.allRouteMeta, state.filter, query),
                queryMatchedAllModesCount = allModesCount,
                lineSuggestions = buildLineSuggestions(state.allRouteMeta, state.allVehicles, state.filter, query),
                visibleStopClusters = applyStopFilter(state.allStopClusters, state.allRouteMeta, state.filter, query)
            )
        }
    }

    fun refreshNow() {
        viewModelScope.launch {
            val latestMapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }
            _uiState.update { it.copy(isRefreshing = true, localMapFile = latestMapFile) }
            suspendRunCatching { realtimeRepository.refreshOnce() }
            if (_uiState.value.selectedStopBoard != null) {
                refreshSelectedStopBoard(silent = true)
            }
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun refreshLocalMapFile() {
        val latestMapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }
        _uiState.update { it.copy(localMapFile = latestMapFile) }
    }

    fun refreshUserLocation(onLocated: (UserLocation) -> Unit = {}) {
        viewModelScope.launch {
            val loc = locationProvider.getFreshOrFallbackLocation()
            _uiState.update { it.copy(userLocation = loc) }
            onLocated(loc)
        }
    }

    fun selectVehicleById(vehicleId: String) {
        val target = _uiState.value.allVehicles.firstOrNull { it.vehicleId == vehicleId } ?: return
        stopBoardJob?.cancel()
        stopBoardTickerJob?.cancel()
        selectJob?.cancel()
        _uiState.update {
            it.copy(
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                isRefreshingStopBoard = false,
                selectedSalesPoint = null
            )
        }
        selectJob = viewModelScope.launch {
            val snapshot = withContext(Dispatchers.Default) {
                transitGraphRepository.resolveVehicleRouteSnapshot(
                    tripId = target.tripId,
                    routeId = target.routeId,
                    label = target.lineLabel,
                    currentStopId = target.currentStopId,
                    vehicleLat = target.latitude,
                    vehicleLon = target.longitude,
                    bearing = target.bearing
                )
            }

            val shapeCoords = if (snapshot != null && snapshot.shapeId.isNotBlank()) {
                val pts = transitGraphRepository.getShapePoints(snapshot.shapeId)
                if (pts.size >= 2) {
                    pts.map { it.lat to it.lon }
                } else {
                    snapshot.stops.map { it.latitude to it.longitude }
                }
            } else {
                snapshot?.stops?.map { it.latitude to it.longitude }.orEmpty()
            }

            val feedMs = realtimeRepository.lastUpdatedTimestamp.value.takeIf { it > 0L }
                ?: (realtimeRepository.status.value as? RealtimeStatus.Live)?.lastUpdatedEpochMs
                ?: System.currentTimeMillis()
            val resolvedHeadsign = snapshot?.headsign?.takeIf { it.isNotBlank() } ?: target.headsign

            val upcomingStops = withContext(Dispatchers.Default) {
                transitGraphRepository.resolveUpcomingStopsForTrip(
                    tripId = target.tripId,
                    currentStopId = target.currentStopId,
                    currentStopSequence = target.currentStopSequence,
                    vehicleLat = target.latitude,
                    vehicleLon = target.longitude
                )
            }

            val sanitizedDelay = sanitizeVehicleDelayAtTerminus(
                delaySeconds = target.delaySeconds,
                currentStopSequence = target.currentStopSequence,
                currentStopName = snapshot?.currentStopName,
                firstRouteStopName = snapshot?.stops?.firstOrNull()?.stopName
            )
            _uiState.update { state ->
                state.copy(
                    selectedVehicle = SelectedMapVehicleInfo(
                        vehicle = target.copy(
                            isTram = snapshot?.isTram ?: target.isTram,
                            headsign = resolvedHeadsign,
                            delaySeconds = sanitizedDelay
                        ),
                        headsign = resolvedHeadsign,
                        currentStopName = snapshot?.currentStopName,
                        nextStopName = snapshot?.nextStopName,
                        routeCoordinates = shapeCoords,
                        routeStops = snapshot?.stops.orEmpty(),
                        upcomingStops = upcomingStops,
                        lastUpdatedEpochMs = feedMs
                    )
                )
            }
        }
    }

    fun selectStopById(stopOrClusterId: String) {
        if (stopOrClusterId.isBlank()) return
        val cluster = _uiState.value.allStopClusters.firstOrNull {
            it.clusterId == stopOrClusterId || stopOrClusterId in it.stopIds
        }
        val resolvedClusterId = cluster?.clusterId ?: stopOrClusterId
        val resolvedStopIds = cluster?.stopIds

        selectJob?.cancel()
        stopBoardJob?.cancel()
        stopBoardTickerJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVehicle = null,
                selectedStopClusterId = resolvedClusterId,
                selectedStopLineFilter = null,
                isLoadingStopBoard = true,
                isRefreshingStopBoard = false,
                selectedSalesPoint = null
            )
        }
        stopBoardJob = viewModelScope.launch {
            val board = suspendRunCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = resolvedClusterId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = resolvedStopIds,
                    routeShortNameFilter = _uiState.value.selectedStopLineFilter
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedStopClusterId == resolvedClusterId) {
                    state.copy(
                        selectedStopBoard = board,
                        isLoadingStopBoard = false
                    )
                } else {
                    state.copy(isLoadingStopBoard = false)
                }
            }
        }
        startStopBoardAutoRefresh(resolvedClusterId)
    }

    fun setStopBoardLineFilter(lineShortName: String?) {
        _uiState.update { state ->
            val next = if (lineShortName != null && state.selectedStopLineFilter.equals(lineShortName, ignoreCase = true)) {
                null
            } else {
                lineShortName
            }
            state.copy(selectedStopLineFilter = next)
        }
        if (_uiState.value.selectedStopBoard != null) {
            refreshSelectedStopBoard(silent = true)
        }
    }

    fun forceRefreshSelectedStopBoard() {
        val currentState = _uiState.value
        val currentBoard = currentState.selectedStopBoard ?: return
        val clusterId = currentState.selectedStopClusterId ?: currentBoard.stopId
        val clusterStopIds = currentState.allStopClusters
            .firstOrNull { it.clusterId == clusterId }
            ?.stopIds
        stopBoardJob?.cancel()
        _uiState.update { it.copy(isRefreshingStopBoard = true) }
        stopBoardJob = viewModelScope.launch {
            suspendRunCatching { realtimeRepository.refreshOnce() }
            val lineFilter = _uiState.value.selectedStopLineFilter
            val board = suspendRunCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = clusterId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = clusterStopIds,
                    routeShortNameFilter = lineFilter
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedStopClusterId == clusterId) {
                    state.copy(
                        selectedStopBoard = board ?: pruneDepartedFromBoard(state.selectedStopBoard, System.currentTimeMillis(), state.selectedStopLineFilter),
                        isLoadingStopBoard = false,
                        isRefreshingStopBoard = false
                    )
                } else {
                    state.copy(isLoadingStopBoard = false, isRefreshingStopBoard = false)
                }
            }
        }
    }

    fun refreshSelectedStopBoard(silent: Boolean = false) {
        val currentBoard = _uiState.value.selectedStopBoard ?: return
        val clusterId = _uiState.value.selectedStopClusterId ?: currentBoard.stopId
        val clusterStopIds = _uiState.value.allStopClusters
            .firstOrNull { it.clusterId == clusterId }
            ?.stopIds
        val lineFilter = _uiState.value.selectedStopLineFilter
        stopBoardJob?.cancel()
        if (!silent) {
            _uiState.update { it.copy(isLoadingStopBoard = true) }
        }
        stopBoardJob = viewModelScope.launch {
            val board = suspendRunCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = clusterId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = clusterStopIds,
                    routeShortNameFilter = lineFilter
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedStopClusterId == clusterId && state.selectedStopBoard?.stopId == currentBoard.stopId) {
                    state.copy(
                        selectedStopBoard = board ?: pruneDepartedFromBoard(state.selectedStopBoard, System.currentTimeMillis(), state.selectedStopLineFilter),
                        isLoadingStopBoard = false,
                        isRefreshingStopBoard = false
                    )
                } else {
                    state.copy(isLoadingStopBoard = false, isRefreshingStopBoard = false)
                }
            }
        }
    }

    /**
     * Запускает тикер автообновления виртуального табло каждые 15 секунд, пока открыт BottomSheet остановки:
     * пересчитывает отправления относительно [System.currentTimeMillis], удаляет ушедшие (> 30 с назад),
     * подтягивает свежие пакеты `trip_updates.pb` / `vehicle_positions.pb` и сохраняет выбранный фильтр линии.
     */
    private fun startStopBoardAutoRefresh(clusterId: String) {
        stopBoardTickerJob?.cancel()
        if (!_isScreenActive.value) return
        stopBoardTickerJob = viewModelScope.launch {
            while (isActive && _isScreenActive.value) {
                delay(STOP_BOARD_AUTO_REFRESH_INTERVAL_MS)
                if (!_isScreenActive.value) break
                val cur = _uiState.value
                if (cur.selectedStopClusterId != clusterId) break
                val nowMs = System.currentTimeMillis()
                // Мгновенное отсечение ушедших рейсов (> 30 с назад) до завершения сетевого запроса
                _uiState.update { state ->
                    if (state.selectedStopClusterId == clusterId && state.selectedStopBoard != null) {
                        state.copy(
                            selectedStopBoard = pruneDepartedFromBoard(
                                board = state.selectedStopBoard,
                                nowEpochMs = nowMs,
                                lineFilter = state.selectedStopLineFilter
                            )
                        )
                    } else {
                        state
                    }
                }
                if (realtimeRepository.isUiForeground || realtimeRepository.isAppInForeground) {
                    suspendRunCatching { realtimeRepository.refreshOnce() }
                }
                if (!_isScreenActive.value || _uiState.value.selectedStopClusterId != clusterId) break
                refreshSelectedStopBoard(silent = true)
            }
        }
    }

    private fun pruneDepartedFromBoard(
        board: StopVirtualBoard?,
        nowEpochMs: Long,
        lineFilter: String?
    ): StopVirtualBoard? {
        if (board == null) return null
        val pruned = StopVirtualBoardBuilder.filterActiveDepartures(
            departures = board.departures,
            nowEpochMs = nowEpochMs,
            lineFilter = lineFilter
        )
        return if (pruned.size == board.departures.size) board else board.copy(departures = pruned)
    }

    fun findVehicleLocation(vehicleId: String): Pair<Double, Double>? =
        _uiState.value.allVehicles.firstOrNull { it.vehicleId == vehicleId }
            ?.let { it.latitude to it.longitude }

    fun selectSalesPointById(pointId: Int) {
        val target = _uiState.value.salesPoints.firstOrNull { it.id == pointId } ?: return
        selectJob?.cancel()
        stopBoardJob?.cancel()
        stopBoardTickerJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVehicle = null,
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                isRefreshingStopBoard = false,
                selectedSalesPoint = target
            )
        }
    }

    fun clearSelection() {
        selectJob?.cancel()
        stopBoardJob?.cancel()
        stopBoardTickerJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVehicle = null,
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                isRefreshingStopBoard = false,
                selectedSalesPoint = null
            )
        }
    }

    fun closeStopBoard() {
        stopBoardJob?.cancel()
        stopBoardTickerJob?.cancel()
        _uiState.update {
            it.copy(
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                isRefreshingStopBoard = false,
                selectedSalesPoint = null
            )
        }
    }

    private suspend fun enrichVehicle(v: LiveVehicle, nowEpochMs: Long): EnrichedMapVehicle {
        val (line, isTram, headsign) = transitGraphRepository.resolveQuickHeadsignAndType(
            tripId = v.tripId,
            routeId = v.routeId,
            label = v.label
        )
        val isNight = TransportMode.isNightLine(line)
        val rawDelaySec = resolveDelay(
            tripId = v.tripId,
            stopId = v.currentStopId,
            stopSequence = v.currentStopSequence
        )
        val delaySec = sanitizeVehicleDelayAtTerminus(
            delaySeconds = rawDelaySec,
            currentStopSequence = v.currentStopSequence,
            currentStopName = null,
            firstRouteStopName = null
        )
        // Трёхуровневое определение угла движения (GTFS-RT bearing включая 0° -> shape_id -> вектор >= 15 м -> null)
        val shapePointsForBearing = if (v.bearing == null && !v.tripId.isNullOrBlank()) {
            transitGraphRepository.resolveShapePointsForTrip(v.tripId)
        } else {
            emptyList()
        }
        val resolvedBearing = bearingHistoryTracker.resolveAndUpdate(
            vehicleId = v.vehicleId,
            gtfsBearing = v.bearing,
            speedMps = v.speedMps,
            lat = v.latitude,
            lon = v.longitude,
            nowEpochMs = nowEpochMs,
            shapePoints = shapePointsForBearing
        )
        val telemetry = realtimeRepository.resolveTelemetryForVehicle(v, isTramHint = isTram)
        val colorHex = when {
            isNight -> "#EAEFF5"
            isTram -> "#34D399"
            else -> "#38BDF8"
        }
        return EnrichedMapVehicle(
            vehicleId = v.vehicleId,
            lineLabel = line,
            isTram = isTram,
            isNight = isNight,
            headsign = headsign,
            tripId = v.tripId,
            routeId = v.routeId,
            latitude = v.latitude,
            longitude = v.longitude,
            bearing = resolvedBearing,
            delaySeconds = delaySec,
            timestampEpochSec = v.timestampEpochSec,
            currentStopId = v.currentStopId,
            currentStopSequence = v.currentStopSequence,
            colorHex = colorHex,
            vehicleNumber = telemetry.vehicleNumber,
            equipmentMask = telemetry.equipmentMask
        )
    }

    private fun resolveDelay(
        tripId: String?,
        stopId: String? = null,
        stopSequence: Int? = null
    ): Int = realtimeRepository.getDelayForStop(
        tripId = tripId,
        stopId = stopId,
        stopSequence = stopSequence
    ) ?: 0

    companion object {
        const val STOP_BOARD_AUTO_REFRESH_INTERVAL_MS: Long = 15_000L

        /**
         * Подавляет ложное «przed czasem» (`delaySeconds < 0`), пока транспорт стоит на начальной конечной остановке
         * (`currentStopSequence <= 1` или текущая остановка совпадает с первой остановкой маршрута, напр. `Górczyn PKM`).
         */
        fun sanitizeVehicleDelayAtTerminus(
            delaySeconds: Int,
            currentStopSequence: Int?,
            currentStopName: String?,
            firstRouteStopName: String?
        ): Int {
            if (delaySeconds >= 0) return delaySeconds
            if (currentStopSequence != null && currentStopSequence <= 1) return 0
            if (!currentStopName.isNullOrBlank() && !firstRouteStopName.isNullOrBlank() &&
                currentStopName.trim().equals(firstRouteStopName.trim(), ignoreCase = true)
            ) {
                return 0
            }
            return delaySeconds
        }

        /**
         * Умная фильтрация транспорта на карте:
         * 1. Сначала ищет **точное совпадение** (`routeShortName.equals(query.trim(), ignoreCase = true)`).
         *    Если в базе или в живом потоке есть маршрут с точным номером (напр. трамвай `"1"` или `"11"`),
         *    показывает **только его** (а не `10`, `11`, `163` и т.д.).
         * 2. Если точного совпадения нет (напр. пользователь ввёл `"16"` при наборе `"163"` или `"N2"`),
         *    использует строго **префиксный поиск** (`startsWith`), а не `contains`.
         */
        fun applyFilter(
            vehicles: List<EnrichedMapVehicle>,
            knownRoutes: List<LiveMapLineSuggestion>,
            filter: LiveMapVehicleFilter,
            query: String
        ): List<EnrichedMapVehicle> {
            val modeFiltered = vehicles.filter { v ->
                when (filter) {
                    LiveMapVehicleFilter.ALL -> true
                    LiveMapVehicleFilter.TRAMS -> v.isTram
                    LiveMapVehicleFilter.BUSES -> !v.isTram
                }
            }
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return modeFiltered

            val hasExactInRoutes = knownRoutes.any { r ->
                matchesMode(r, filter) && r.shortName.equals(trimmed, ignoreCase = true)
            }
            val hasExactInVehicles = modeFiltered.any { v ->
                v.lineLabel.equals(trimmed, ignoreCase = true)
            }
            if (hasExactInRoutes || hasExactInVehicles) {
                return modeFiltered.filter { it.lineLabel.equals(trimmed, ignoreCase = true) }
            }
            return modeFiltered.filter { it.lineLabel.startsWith(trimmed, ignoreCase = true) }
        }

        /**
         * Формирует отсортированный список чипов-подсказок под строкой поиска при непустом [query]:
         * первым — точное совпадение (`1`), далее по префиксу в естественном числовом порядке (`10`, `11`, `12`, `13`...).
         */
        fun buildLineSuggestions(
            knownRoutes: List<LiveMapLineSuggestion>,
            vehicles: List<EnrichedMapVehicle>,
            filter: LiveMapVehicleFilter,
            query: String,
            maxSuggestions: Int = 20
        ): List<LiveMapLineSuggestion> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return emptyList()

            val modeVehicles = vehicles.filter { v ->
                when (filter) {
                    LiveMapVehicleFilter.ALL -> true
                    LiveMapVehicleFilter.TRAMS -> v.isTram
                    LiveMapVehicleFilter.BUSES -> !v.isTram
                }
            }
            val activeCounts = HashMap<String, Int>()
            for (v in modeVehicles) {
                val key = v.lineLabel.trim().uppercase()
                if (key.isNotEmpty()) {
                    activeCounts[key] = (activeCounts[key] ?: 0) + 1
                }
            }

            val merged = LinkedHashMap<String, LiveMapLineSuggestion>()
            for (r in knownRoutes) {
                if (!matchesMode(r, filter)) continue
                val short = r.shortName.trim()
                if (short.isEmpty()) continue
                if (!short.equals(trimmed, ignoreCase = true) && !short.startsWith(trimmed, ignoreCase = true)) continue
                val key = short.uppercase()
                merged.putIfAbsent(
                    key,
                    r.copy(shortName = short, activeVehicleCount = activeCounts[key] ?: 0)
                )
            }
            for (v in modeVehicles) {
                val short = v.lineLabel.trim()
                if (short.isEmpty()) continue
                if (!short.equals(trimmed, ignoreCase = true) && !short.startsWith(trimmed, ignoreCase = true)) continue
                val key = short.uppercase()
                if (key !in merged) {
                    merged[key] = LiveMapLineSuggestion(
                        shortName = short,
                        isTram = v.isTram,
                        isRail = false,
                        isNight = v.isNight,
                        colorHex = v.colorHex,
                        activeVehicleCount = activeCounts[key] ?: 0
                    )
                }
            }

            return merged.values
                .sortedWith(
                    compareBy<LiveMapLineSuggestion>(
                        { if (it.shortName.equals(trimmed, ignoreCase = true)) 0 else 1 },
                        { naturalLineOrderKey(it.shortName) },
                        { it.shortName.length },
                        { it.shortName.uppercase() }
                    )
                )
                .take(maxSuggestions)
        }

        fun applyStopFilter(
            clusters: List<MapStopCluster>,
            knownRoutes: List<LiveMapLineSuggestion>,
            filter: LiveMapVehicleFilter,
            query: String
        ): List<MapStopCluster> {
            if (clusters.isEmpty()) return emptyList()
            val trimmed = query.trim()
            val byMode = when (filter) {
                LiveMapVehicleFilter.ALL -> clusters
                LiveMapVehicleFilter.TRAMS -> clusters.filter { it.hasTram }
                LiveMapVehicleFilter.BUSES -> clusters.filter { it.hasBus }
            }
            if (trimmed.isEmpty()) return byMode
            val hasExactRoute = knownRoutes.any { r ->
                matchesMode(r, filter) && r.shortName.equals(trimmed, ignoreCase = true)
            } || byMode.any { c ->
                c.boardingDirections.any { it.routeShortName.equals(trimmed, ignoreCase = true) }
            }
            val matching = if (hasExactRoute) {
                byMode.filter { c ->
                    c.boardingDirections.any { it.routeShortName.equals(trimmed, ignoreCase = true) }
                }
            } else {
                byMode.filter { c ->
                    c.stopName.contains(trimmed, ignoreCase = true) ||
                        c.boardingDirections.any { d ->
                            d.routeShortName.startsWith(trimmed, ignoreCase = true)
                        }
                }
            }
            return matching.ifEmpty { byMode }
        }

        private fun matchesMode(route: LiveMapLineSuggestion, filter: LiveMapVehicleFilter): Boolean = when (filter) {
            LiveMapVehicleFilter.ALL -> true
            LiveMapVehicleFilter.TRAMS -> route.isTram
            LiveMapVehicleFilter.BUSES -> !route.isTram && !route.isRail
        }

        private fun naturalLineOrderKey(shortName: String): Int {
            val digits = shortName.takeWhile { it.isDigit() }
            return digits.toIntOrNull() ?: Int.MAX_VALUE
        }
    }
}
