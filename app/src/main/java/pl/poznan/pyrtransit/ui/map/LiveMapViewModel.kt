package pl.poznan.pyrtransit.ui.map

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    val lastUpdatedEpochMs: Long
)

@Immutable
data class LiveMapUiState(
    val localMapFile: File? = null,
    val userLocation: UserLocation? = null,
    val filter: LiveMapVehicleFilter = LiveMapVehicleFilter.ALL,
    val lineQuery: String = "",
    val allVehicles: List<EnrichedMapVehicle> = emptyList(),
    val filteredVehicles: List<EnrichedMapVehicle> = emptyList(),
    val selectedVehicle: SelectedMapVehicleInfo? = null,
    val allStopClusters: List<MapStopCluster> = emptyList(),
    val visibleStopClusters: List<MapStopCluster> = emptyList(),
    val selectedStopClusterId: String? = null,
    val selectedStopBoard: StopVirtualBoard? = null,
    val selectedStopLineFilter: String? = null,
    val isLoadingStopBoard: Boolean = false,
    val salesPoints: List<SalesPoint> = emptyList(),
    val selectedSalesPoint: SalesPoint? = null,
    val isRefreshing: Boolean = false
)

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

    val realtimeStatus: StateFlow<RealtimeStatus> = realtimeRepository.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RealtimeStatus.Offline())

    val lastUpdatedTimestamp: StateFlow<Long> = realtimeRepository.lastUpdatedTimestamp
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private var selectJob: Job? = null
    private var stopBoardJob: Job? = null

    init {
        viewModelScope.launch {
            transitGraphRepository.ensureLoadedForToday()
            val loc = locationProvider.getCurrentOrFallbackLocation()
            _uiState.update { it.copy(userLocation = loc) }
        }
        viewModelScope.launch {
            transitGraphRepository.graph.collect { graph ->
                if (graph != null) {
                    val clusters = withContext(Dispatchers.Default) {
                        val platforms = runCatching { transitGraphRepository.getAllStopPlatforms() }
                            .getOrDefault(emptyList())
                        StopVirtualBoardBuilder.clusterPlatformsByName(platforms)
                    }
                    _uiState.update { state ->
                        state.copy(
                            allStopClusters = clusters,
                            visibleStopClusters = applyStopFilter(clusters, state.filter, state.lineQuery)
                        )
                    }
                    if (_uiState.value.selectedStopBoard != null) {
                        refreshSelectedStopBoard(silent = true)
                    }
                }
            }
        }
        viewModelScope.launch {
            runCatching { realtimeRepository.refreshOnce() }
        }
        viewModelScope.launch {
            if (salesPointsRepository.salesPoints.value.isEmpty()) {
                runCatching { salesPointsRepository.syncIfStale(force = false) }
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
            combine(
                realtimeRepository.vehicles,
                realtimeRepository.lastUpdatedTimestamp,
                transitGraphRepository.graph,
                realtimeRepository.vehicleDictionaryVersion
            ) { rawVehicles, lastSyncMs, _, _ ->
                rawVehicles to lastSyncMs
            }.collect { (rawVehicles, lastSyncMs) ->
                val enriched = withContext(Dispatchers.Default) {
                    rawVehicles.map { v -> enrichVehicle(v) }
                }
                val currentSelectedId = _uiState.value.selectedVehicle?.vehicle?.vehicleId
                val effectiveSyncMs = lastSyncMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                _uiState.update { state ->
                    val filtered = applyFilter(enriched, state.filter, state.lineQuery)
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
                            prevSel.copy(
                                vehicle = mergedVeh,
                                currentStopName = updatedSnap?.currentStopName ?: prevSel.currentStopName,
                                nextStopName = updatedSnap?.nextStopName ?: prevSel.nextStopName,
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
                filteredVehicles = applyFilter(state.allVehicles, filter, state.lineQuery),
                visibleStopClusters = applyStopFilter(state.allStopClusters, filter, state.lineQuery)
            )
        }
    }

    fun onLineQueryChange(query: String) {
        _uiState.update { state ->
            state.copy(
                lineQuery = query,
                filteredVehicles = applyFilter(state.allVehicles, state.filter, query),
                visibleStopClusters = applyStopFilter(state.allStopClusters, state.filter, query)
            )
        }
    }

    fun refreshNow() {
        viewModelScope.launch {
            val latestMapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }
            _uiState.update { it.copy(isRefreshing = true, localMapFile = latestMapFile) }
            runCatching { realtimeRepository.refreshOnce() }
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
        selectJob?.cancel()
        _uiState.update {
            it.copy(
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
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

            _uiState.update { state ->
                state.copy(
                    selectedVehicle = SelectedMapVehicleInfo(
                        vehicle = target.copy(
                            isTram = snapshot?.isTram ?: target.isTram,
                            headsign = resolvedHeadsign
                        ),
                        headsign = resolvedHeadsign,
                        currentStopName = snapshot?.currentStopName,
                        nextStopName = snapshot?.nextStopName,
                        routeCoordinates = shapeCoords,
                        routeStops = snapshot?.stops.orEmpty(),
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
        _uiState.update {
            it.copy(
                selectedVehicle = null,
                selectedStopClusterId = resolvedClusterId,
                selectedStopLineFilter = null,
                isLoadingStopBoard = true,
                selectedSalesPoint = null
            )
        }
        stopBoardJob = viewModelScope.launch {
            val board = runCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = resolvedClusterId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = resolvedStopIds
                )
            }.getOrNull()
            _uiState.update { state ->
                state.copy(
                    selectedStopBoard = board,
                    isLoadingStopBoard = false
                )
            }
        }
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
    }

    fun refreshSelectedStopBoard(silent: Boolean = false) {
        val currentBoard = _uiState.value.selectedStopBoard ?: return
        val clusterId = _uiState.value.selectedStopClusterId ?: currentBoard.stopId
        val clusterStopIds = _uiState.value.allStopClusters
            .firstOrNull { it.clusterId == clusterId }
            ?.stopIds
        stopBoardJob?.cancel()
        if (!silent) {
            _uiState.update { it.copy(isLoadingStopBoard = true) }
        }
        stopBoardJob = viewModelScope.launch {
            val board = runCatching {
                transitGraphRepository.loadStopVirtualBoard(
                    stopId = clusterId,
                    includeAllSiblingPlatforms = true,
                    targetStopIdsOverride = clusterStopIds
                )
            }.getOrNull()
            _uiState.update { state ->
                if (state.selectedStopBoard?.stopId == currentBoard.stopId) {
                    state.copy(
                        selectedStopBoard = board ?: state.selectedStopBoard,
                        isLoadingStopBoard = false
                    )
                } else {
                    state.copy(isLoadingStopBoard = false)
                }
            }
        }
    }

    fun findVehicleLocation(vehicleId: String): Pair<Double, Double>? =
        _uiState.value.allVehicles.firstOrNull { it.vehicleId == vehicleId }
            ?.let { it.latitude to it.longitude }

    fun selectSalesPointById(pointId: Int) {
        val target = _uiState.value.salesPoints.firstOrNull { it.id == pointId } ?: return
        selectJob?.cancel()
        stopBoardJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVehicle = null,
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                selectedSalesPoint = target
            )
        }
    }

    fun clearSelection() {
        selectJob?.cancel()
        stopBoardJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVehicle = null,
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                selectedSalesPoint = null
            )
        }
    }

    fun closeStopBoard() {
        stopBoardJob?.cancel()
        _uiState.update {
            it.copy(
                selectedStopClusterId = null,
                selectedStopBoard = null,
                selectedStopLineFilter = null,
                isLoadingStopBoard = false,
                selectedSalesPoint = null
            )
        }
    }

    private fun enrichVehicle(v: LiveVehicle): EnrichedMapVehicle {
        val (line, isTram, headsign) = transitGraphRepository.resolveQuickHeadsignAndType(
            tripId = v.tripId,
            routeId = v.routeId,
            label = v.label
        )
        val isNight = TransportMode.isNightLine(line)
        val delaySec = resolveDelay(v.tripId)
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
            bearing = v.bearing,
            delaySeconds = delaySec,
            timestampEpochSec = v.timestampEpochSec,
            currentStopId = v.currentStopId,
            colorHex = colorHex,
            vehicleNumber = telemetry.vehicleNumber,
            equipmentMask = telemetry.equipmentMask
        )
    }

    private fun resolveDelay(tripId: String?, stopId: String? = null): Int =
        realtimeRepository.getDelayForStop(tripId = tripId, stopId = stopId) ?: 0

    private fun applyFilter(
        vehicles: List<EnrichedMapVehicle>,
        filter: LiveMapVehicleFilter,
        query: String
    ): List<EnrichedMapVehicle> {
        val trimmed = query.trim()
        return vehicles.filter { v ->
            val modeOk = when (filter) {
                LiveMapVehicleFilter.ALL -> true
                LiveMapVehicleFilter.TRAMS -> v.isTram
                LiveMapVehicleFilter.BUSES -> !v.isTram
            }
            val queryOk = trimmed.isEmpty() ||
                v.lineLabel.equals(trimmed, ignoreCase = true) ||
                v.lineLabel.startsWith(trimmed, ignoreCase = true) ||
                v.headsign.contains(trimmed, ignoreCase = true)
            modeOk && queryOk
        }
    }

    private fun applyStopFilter(
        clusters: List<MapStopCluster>,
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
        val matching = byMode.filter { c ->
            c.stopName.contains(trimmed, ignoreCase = true) ||
                c.boardingDirections.any { d ->
                    d.routeShortName.equals(trimmed, ignoreCase = true) ||
                        d.routeShortName.startsWith(trimmed, ignoreCase = true)
                }
        }
        return matching.ifEmpty { byMode }
    }
}
