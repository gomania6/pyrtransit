package pl.poznan.pyrtransit.ui.results

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.GpsReadiness
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.ReverseGeocoder
import pl.poznan.pyrtransit.data.location.StrictLocationResult
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.CachedRouteResults
import pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.RaptorData
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.RaptorSchedule
import pl.poznan.pyrtransit.domain.routing.RouteCacheKey
import pl.poznan.pyrtransit.domain.routing.RealTimeTransferValidator
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.domain.routing.ViaRouteComposer
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class RouteSearchError {
    SCHEDULE_NOT_LOADED,
    NO_ROUTES_FOUND,
    TOO_CLOSE_WALK,
    GPS_PERMISSION_REQUIRED,
    GPS_DISABLED,
    GPS_UNAVAILABLE
}

@Immutable
data class RouteResultsUiState(
    val fromStopName: String? = null,
    val viaStopName: String? = null,
    val targetStopName: String = "",
    val isLoading: Boolean = true,
    val isLoadingEarlier: Boolean = false,
    val isLoadingLater: Boolean = false,
    val noMoreEarlier: Boolean = false,
    val noMoreLater: Boolean = false,
    val referenceNowSec: Int = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay(),
    val journeys: List<TransitJourney> = emptyList(),
    val searchDurationMs: Long = 0L,
    val error: RouteSearchError? = null,
    val directWalkDistanceMeters: Int = 0,
    val directWalkMinutes: Int = 0,
    val hasActiveFilters: Boolean = false
)

class RouteResultsViewModel(
    private val transitGraphRepository: TransitGraphRepository,
    private val raptorEngine: RaptorEngine,
    private val realtimeRepository: RealtimeRepository,
    private val locationProvider: LocationProvider,
    private val preferencesRepository: PreferencesRepository,
    private val pedestrianRouter: PedestrianRouter,
    private val reverseGeocoder: ReverseGeocoder
) : ViewModel() {

    private val _uiState = MutableStateFlow(RouteResultsUiState())
    val uiState: StateFlow<RouteResultsUiState> = _uiState.asStateFlow()

    val realtimeStatus: StateFlow<RealtimeStatus> = realtimeRepository.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RealtimeStatus.Offline())

    val liveVehicles: StateFlow<List<LiveVehicle>> = realtimeRepository.vehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val lastUpdatedTimestamp: StateFlow<Long> = realtimeRepository.lastUpdatedTimestamp
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val corridorTrafficSnapshot: StateFlow<CorridorTrafficSnapshot> =
        realtimeRepository.corridorTrafficSnapshot

    val considerRushHourTraffic: StateFlow<Boolean> = preferencesRepository.appSettings
        .map { it.tripSettings.considerRushHourTraffic }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val tripSettings: StateFlow<TripSettings> = preferencesRepository.appSettings
        .map { it.tripSettings }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripSettings())

    fun getDelayForStop(tripId: String?, stopId: String?): Int? =
        realtimeRepository.getDelayForStop(tripId = tripId, stopId = stopId)

    /** Карта всех отслеживаемых рейсов (`tripId` и его суффикс без префикса сервиса -> `liveDelaySec`) */
    val liveTripDelays: StateFlow<Map<String, Int>> = realtimeRepository.status
        .map {
            val vehicles = realtimeRepository.vehicles.value
            val delays = realtimeRepository.tripDelaysSec
            buildMap((vehicles.size + delays.size) * 2) {
                delays.forEach { (tripId, delay) ->
                    put(tripId, delay)
                    val core = tripId.substringAfter('_', "")
                    if (core.isNotEmpty() && core !in this) put(core, delay)
                }
                vehicles.forEach { v ->
                    val tid = v.tripId
                    if (!tid.isNullOrBlank()) {
                        if (tid !in this) put(tid, 0)
                        val core = tid.substringAfter('_', "")
                        if (core.isNotEmpty() && core !in this) put(core, 0)
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private var cachedOriginLat: Double = AppConfig.POZNAN_CENTER_LAT
    private var cachedOriginLon: Double = AppConfig.POZNAN_CENTER_LON
    private var hasResolvedGpsOrigin: Boolean = false
    private var userLoadedEarlier: Boolean = false
    private var currentTripSettings: TripSettings = TripSettings()
    private var activeRequest: RouteSearchRequest? = null
    private var loadedDayOffset: Int = 0
    private var maxDayOffset: Int = 2
    private var activeDayGraph: RaptorSchedule? = null
    private var lastSearchTargetDate: LocalDate? = null
    private var lastSearchQueryTimeSec: Int = 0
    private var lastSearchContainsRealtime: Boolean = false
    private var hasReceivedInitialSettings: Boolean = false
    private var searchJob: kotlinx.coroutines.Job? = null
    private var earlierJob: kotlinx.coroutines.Job? = null
    private var laterJob: kotlinx.coroutines.Job? = null
    private var swapJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.appSettings
                .map { it.tripSettings }
                .distinctUntilChanged()
                .collect { tripSettings ->
                    val isFirst = !hasReceivedInitialSettings
                    hasReceivedInitialSettings = true
                    val changed = !isFirst && tripSettings != currentTripSettings
                    currentTripSettings = tripSettings
                    _uiState.update { it.copy(hasActiveFilters = tripSettings.hasActiveFilters) }
                    if (changed && activeRequest != null) {
                        searchActiveRequest(forceRefresh = true)
                    }
                }
        }
        viewModelScope.launch {
            realtimeRepository.lastUpdatedTimestamp.collect { ts ->
                if (ts > 0L) {
                    revalidateCurrentJourneysWithRealtime()
                }
            }
        }
        viewModelScope.launch {
            transitGraphRepository.isReady.collect { ready ->
                if (ready && _uiState.value.error == RouteSearchError.SCHEDULE_NOT_LOADED && activeRequest != null) {
                    searchActiveRequest(forceRefresh = true)
                }
            }
        }
    }

    private fun revalidateCurrentJourneysWithRealtime() {
        val request = activeRequest ?: return
        val currentState = _uiState.value
        if (currentState.isLoading || currentState.journeys.isEmpty()) return
        val today = LocalDate.now(ZoneId.of("Europe/Warsaw"))
        if (request.plannedTime.resolveDate(today) != today) return

        val graph = activeDayGraph ?: transitGraphRepository.graph.value
        val nowSec = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
        val revalidated = currentState.journeys.mapNotNull { j ->
            if (j.isFutureDay) {
                j
            } else {
                RealTimeTransferValidator.validateOrRebook(
                    journey = j,
                    data = graph,
                    delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                    tripSettings = currentTripSettings,
                    referenceNowSec = nowSec
                )
            }
        }
        val cutoffFiltered = if (request.plannedTime.isNow && !userLoadedEarlier) {
            GeneralizedCostRanker.filterDepartedInNowMode(
                journeys = revalidated,
                nowSec = nowSec,
                delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                vehicles = realtimeRepository.vehicles.value
            )
        } else {
            revalidated
        }
        val filtered = applyFinalParetoCleanup(cutoffFiltered)
        if (filtered != currentState.journeys) {
            _uiState.update { it.copy(journeys = filtered, referenceNowSec = nowSec) }
        }
    }

    private fun applyFinalParetoCleanup(journeys: List<TransitJourney>): List<TransitJourney> {
        val walkAheadPruned = GeneralizedCostRanker.pruneWalkAheadSameTrip(journeys.distinctBy { it.id })
        val temporalClean = GeneralizedCostRanker.pruneStrictTemporalDominance(walkAheadPruned)
        val perTripLimited = GeneralizedCostRanker.limitVariantsPerFirstTrip(temporalClean, currentTripSettings)
        val today = LocalDate.now(ZoneId.of("Europe/Warsaw"))
        return GeneralizedCostRanker.sortChronologically(
            journeys = perTripLimited,
            settings = currentTripSettings,
            todayDate = today,
            delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) }
        )
    }

    private fun physicalJourneySignature(journey: TransitJourney, todayDate: LocalDate): String {
        val date = journey.resolveDepartureDate(todayDate)
        val chain = journey.transitLegs.joinToString(">") { leg ->
            "${leg.routeShortName}@${leg.boardingStop.stopId}:${leg.startTimeSec}->${leg.alightingStop.stopId}:${leg.endTimeSec}"
        }
        return "$date|${journey.transitDepartureTimeSec}|$chain"
    }

    suspend fun checkGpsReadiness(): GpsReadiness = locationProvider.checkGpsReadiness()

    /**
     * Быстрый реверс маршрута («Откуда» ↔ «Куда») прямо на экране результатов.
     * Поддерживает остановки, точные адреса и исходную GPS-позицию (через офлайн-геокодер).
     */
    fun swapOriginAndDestination() {
        if (_uiState.value.isLoading) return
        val currentReq = activeRequest ?: transitGraphRepository.activeSearchRequest.value ?: return
        val currentFrom = currentReq.from

        if (currentFrom != null) {
            val swapped = currentReq.copy(
                from = currentReq.to,
                to = currentFrom
            )
            activeRequest = swapped
            transitGraphRepository.setActiveSearchRequest(swapped)
            searchActiveRequest(forceRefresh = true)
            return
        }

        // Исходная точка была «Моё местоположение» (GPS) -> разворачиваем к текущим координатам пользователя
        swapJob?.cancel()
        earlierJob?.cancel()
        laterJob?.cancel()
        swapJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isLoadingEarlier = false,
                    isLoadingLater = false,
                    error = null
                )
            }
            var originLat = cachedOriginLat
            var originLon = cachedOriginLon
            if (!hasResolvedGpsOrigin) {
                when (val locRes = locationProvider.getStrictCurrentLocation()) {
                    is StrictLocationResult.Success -> {
                        originLat = locRes.location.latitude
                        originLon = locRes.location.longitude
                        cachedOriginLat = originLat
                        cachedOriginLon = originLon
                        hasResolvedGpsOrigin = true
                    }
                    else -> {
                        _uiState.update { it.copy(isLoading = false) }
                        return@launch
                    }
                }
            }
            val nearbyStops = runCatching { transitGraphRepository.getAllStopGroups() }.getOrDefault(emptyList())
            val resolvedOrigin = reverseGeocoder.reverseGeocode(
                lat = originLat,
                lon = originLon,
                nearbyStops = nearbyStops
            )
            val swapped = currentReq.copy(
                from = currentReq.to,
                to = RouteEndpoint.Address(resolvedOrigin)
            )
            activeRequest = swapped
            transitGraphRepository.setActiveSearchRequest(swapped)
            searchActiveRequest(forceRefresh = true)
        }
    }

    fun searchActiveRequest(forceRefresh: Boolean = false) {
        val request = transitGraphRepository.activeSearchRequest.value ?: activeRequest ?: return
        activeRequest = request
        if (forceRefresh) {
            userLoadedEarlier = false
        }

        searchJob?.cancel()
        earlierJob?.cancel()
        laterJob?.cancel()
        searchJob = viewModelScope.launch {
            val nowSec = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
            val settings = preferencesRepository.getAppSettings().tripSettings
            currentTripSettings = settings

            val today = LocalDate.now(ZoneId.of("Europe/Warsaw"))
            val planned = request.plannedTime
            val targetDate = planned.resolveDate(today)
            val initialDayOffset = ChronoUnit.DAYS.between(today, targetDate).toInt().coerceAtLeast(0)
            val queryTimeSec = planned.timeSec ?: if (initialDayOffset == 0) {
                (nowSec - pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver.STATIC_DEPARTURE_GRACE_SEC)
                    .coerceAtLeast(0)
            } else {
                8 * 3600
            }
            val currentRtTs = realtimeRepository.lastUpdatedTimestamp.value
            val isLiveQuery = initialDayOffset == 0 && (planned.isNow || currentRtTs > 0L)

            if (!forceRefresh) {
                val activeGraphForCache = if (initialDayOffset == 0 && planned.timeSec == null) {
                    transitGraphRepository.graph.value
                } else {
                    activeDayGraph?.takeIf {
                        it.serviceDateYyyymmdd == pl.poznan.pyrtransit.data.gtfs.ServiceCalendarResolver.toYyyymmdd(targetDate)
                    }
                }
                val cacheOriginLat = request.from?.latitude ?: cachedOriginLat
                val cacheOriginLon = request.from?.longitude ?: cachedOriginLon
                val structuredCached = activeGraphForCache?.let { g ->
                    val key = RouteCacheKey.from(
                        request = request,
                        originLat = cacheOriginLat,
                        originLon = cacheOriginLon,
                        targetDate = targetDate,
                        queryTimeSec = queryTimeSec,
                        tripSettings = settings,
                        gtfsGraphVersionHash = g.graphVersionHash
                    )
                    transitGraphRepository.routeCache.get(
                        key = key,
                        nowEpochMs = System.currentTimeMillis(),
                        currentRealtimeTimestampMs = currentRtTs,
                        isLiveQuery = isLiveQuery
                    )
                }
                val legacyCached = transitGraphRepository.cachedRouteResults?.takeIf { c ->
                    val graphMatches = activeGraphForCache == null ||
                        c.gtfsGraphVersionHash == 0L ||
                        c.gtfsGraphVersionHash == activeGraphForCache.graphVersionHash
                    val rtFresh = if (isLiveQuery || c.containsRealtimeData) {
                        c.realtimeFeedTimestampMs == currentRtTs &&
                            (System.currentTimeMillis() - c.cachedAtEpochMs) <=
                            pl.poznan.pyrtransit.domain.routing.RaptorRouteCache.DEFAULT_REALTIME_TTL_MS
                    } else {
                        (System.currentTimeMillis() - c.cachedAtEpochMs) <=
                            pl.poznan.pyrtransit.domain.routing.RaptorRouteCache.DEFAULT_STATIC_TTL_MS
                    }
                    graphMatches && rtFresh && c.request == request && c.tripSettings == settings
                }
                val cached = structuredCached ?: legacyCached
                val cachedValid = if (cached != null && request.plannedTime.isNow) {
                    GeneralizedCostRanker.filterDepartedInNowMode(
                        journeys = cached.journeys,
                        nowSec = nowSec,
                        delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                        vehicles = realtimeRepository.vehicles.value
                    )
                } else {
                    cached?.journeys.orEmpty()
                }
                if (cached != null && cachedValid.isNotEmpty()) {
                    cachedOriginLat = cached.originLat
                    cachedOriginLon = cached.originLon
                    if (request.from == null) hasResolvedGpsOrigin = true
                    loadedDayOffset = cached.loadedDayOffset
                    maxDayOffset = cached.maxDayOffset
                    lastSearchTargetDate = targetDate
                    lastSearchQueryTimeSec = queryTimeSec
                    lastSearchContainsRealtime = cached.containsRealtimeData
                    activeDayGraph = if (loadedDayOffset == 0) {
                        transitGraphRepository.ensureLoadedForToday()
                    } else {
                        transitGraphRepository.buildGraphForDate(today.plusDays(loadedDayOffset.toLong()))
                    }
                    val realtimeValidated = cachedValid.mapNotNull { j ->
                        if (j.isFutureDay) {
                            j
                        } else {
                            RealTimeTransferValidator.validateOrRebook(
                                journey = j,
                                data = activeDayGraph,
                                delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                                tripSettings = settings,
                                referenceNowSec = nowSec
                            )
                        }
                    }
                    val finalCached = applyFinalParetoCleanup(realtimeValidated)
                    if (finalCached.isNotEmpty()) {
                        _uiState.update {
                            it.copy(
                                fromStopName = request.from?.displayName,
                                viaStopName = request.via?.displayName,
                                targetStopName = request.to.displayName,
                                isLoading = false,
                                isLoadingEarlier = false,
                                isLoadingLater = false,
                                noMoreEarlier = cached.noMoreEarlier,
                                noMoreLater = cached.noMoreLater,
                                referenceNowSec = nowSec,
                                journeys = finalCached,
                                searchDurationMs = cached.searchDurationMs,
                                error = null,
                                hasActiveFilters = settings.hasActiveFilters
                            )
                        }
                        return@launch
                    }
                }
            }

            _uiState.update {
                it.copy(
                    fromStopName = request.from?.displayName,
                    viaStopName = request.via?.displayName,
                    targetStopName = request.to.displayName,
                    isLoading = true,
                    isLoadingEarlier = false,
                    isLoadingLater = false,
                    noMoreEarlier = false,
                    noMoreLater = false,
                    referenceNowSec = nowSec,
                    error = null,
                    hasActiveFilters = settings.hasActiveFilters
                )
            }

            lastSearchTargetDate = targetDate
            lastSearchQueryTimeSec = queryTimeSec
            lastSearchContainsRealtime = isLiveQuery

            val graph = if (initialDayOffset == 0 && planned.timeSec == null) {
                transitGraphRepository.ensureLoadedForToday()
            } else {
                transitGraphRepository.buildGraphForDate(targetDate, timeOfDaySec = queryTimeSec)
            }
            loadedDayOffset = initialDayOffset
            maxDayOffset = initialDayOffset + 2
            activeDayGraph = graph
            if (graph == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        journeys = emptyList(),
                        error = RouteSearchError.SCHEDULE_NOT_LOADED
                    )
                }
                return@launch
            }

            when (val from = request.from) {
                null -> {
                    when (val locRes = locationProvider.getStrictCurrentLocation()) {
                        is StrictLocationResult.Success -> {
                            cachedOriginLat = locRes.location.latitude
                            cachedOriginLon = locRes.location.longitude
                            hasResolvedGpsOrigin = true
                        }
                        StrictLocationResult.PermissionMissing -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    journeys = emptyList(),
                                    error = RouteSearchError.GPS_PERMISSION_REQUIRED
                                )
                            }
                            return@launch
                        }
                        StrictLocationResult.LocationDisabled -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    journeys = emptyList(),
                                    error = RouteSearchError.GPS_DISABLED
                                )
                            }
                            return@launch
                        }
                        StrictLocationResult.Unavailable -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    journeys = emptyList(),
                                    error = RouteSearchError.GPS_UNAVAILABLE
                                )
                            }
                            return@launch
                        }
                    }
                }
                is RouteEndpoint.Address -> {
                    cachedOriginLat = from.latitude
                    cachedOriginLon = from.longitude
                }
                is RouteEndpoint.Stop -> {
                    cachedOriginLat = from.latitude
                    cachedOriginLon = from.longitude
                }
            }

            val originStopId = (request.from as? RouteEndpoint.Stop)?.group?.primaryStopId
            val originName = request.from?.displayName ?: "GPS"
            val targetStopId = (request.to as? RouteEndpoint.Stop)?.group?.primaryStopId
            val targetLat = request.to.latitude.takeIf { it != 0.0 }
            val targetLon = request.to.longitude.takeIf { it != 0.0 }
            val targetDisplayName = request.to.displayName

            val (effOriginLat, effOriginLon) = resolveCoords(graph, originStopId, originName, cachedOriginLat, cachedOriginLon)
            val (effTargetLat, effTargetLon) = resolveCoords(graph, targetStopId, targetDisplayName, request.to.latitude, request.to.longitude)
            val directDistMeters = if (effOriginLat != 0.0 && effTargetLat != 0.0) {
                GeoUtils.haversineMeters(effOriginLat, effOriginLon, effTargetLat, effTargetLon)
            } else {
                Double.MAX_VALUE
            }

            val activeDelays = if (initialDayOffset == 0) realtimeRepository.tripDelaysSec else emptyMap()

            val viaEndpoint = request.via
            val tomorrowGraphForMidnight = if (viaEndpoint == null &&
                planned.mode == TimeQueryMode.DEPART_AT &&
                queryTimeSec >= 22 * 3600
            ) {
                transitGraphRepository.buildGraphForDate(targetDate.plusDays(1), timeOfDaySec = 0)
            } else {
                null
            }
            val overnightComplementGraph = if (viaEndpoint == null &&
                planned.mode == TimeQueryMode.DEPART_AT &&
                RaptorBinaryStore.isNightWindowSec(queryTimeSec)
            ) {
                transitGraphRepository.buildPrevOvernightGraphForDate(targetDate)
            } else {
                null
            }

            var results = withContext(Dispatchers.Default) {
                val raw = if (viaEndpoint != null) {
                    if (planned.mode == TimeQueryMode.ARRIVE_BY && planned.timeSec != null) {
                        ViaRouteComposer.searchArrivingByVia(
                            raptorEngine = raptorEngine,
                            data = graph,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            originName = originName,
                            via = viaEndpoint,
                            targetStopId = targetStopId,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            arriveByTimeSec = planned.timeSec,
                            viaPauseSec = request.viaPauseSec,
                            tripDelays = activeDelays,
                            tripSettings = settings,
                            limit = INITIAL_RESULTS_LIMIT,
                            pedestrianRouter = pedestrianRouter
                        )
                    } else {
                        ViaRouteComposer.searchUpcomingVia(
                            raptorEngine = raptorEngine,
                            data = graph,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            originName = originName,
                            via = viaEndpoint,
                            targetStopId = targetStopId,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            departureTimeSec = queryTimeSec,
                            viaPauseSec = request.viaPauseSec,
                            tripDelays = activeDelays,
                            tripSettings = settings,
                            limit = INITIAL_RESULTS_LIMIT,
                            pedestrianRouter = pedestrianRouter
                        )
                    }
                } else if (planned.mode == TimeQueryMode.ARRIVE_BY && planned.timeSec != null) {
                    raptorEngine.searchArrivingByJourneys(
                        data = graph,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        arriveByTimeSec = planned.timeSec,
                        tripDelays = activeDelays,
                        tripSettings = settings,
                        limit = INITIAL_RESULTS_LIMIT,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName
                    )
                } else if (tomorrowGraphForMidnight != null || overnightComplementGraph != null) {
                    raptorEngine.searchUpcomingDualSlot(
                        data = graph,
                        searchDate = targetDate,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        departureTimeSec = queryTimeSec,
                        tomorrowData = tomorrowGraphForMidnight,
                        overnightComplementData = overnightComplementGraph,
                        tripDelays = activeDelays,
                        tripSettings = settings,
                        limit = INITIAL_RESULTS_LIMIT,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName
                    )
                } else {
                    raptorEngine.searchUpcomingJourneys(
                        data = graph,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        departureTimeSec = queryTimeSec,
                        tripDelays = activeDelays,
                        tripSettings = settings,
                        limit = INITIAL_RESULTS_LIMIT,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName
                    )
                }
                raw.map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
            }
            if (tomorrowGraphForMidnight != null && results.any { extractDayOffset(it) > loadedDayOffset }) {
                loadedDayOffset = results.maxOf { extractDayOffset(it) }
                activeDayGraph = tomorrowGraphForMidnight
            }

            // Перед переходом на следующий день (00:00) обязательно исчерпываем варианты на ВЫБРАННЫЙ день:
            // 1) если пользовательский пеший лимит строже 15 мин — пробуем 15 мин на сегодня в queryTimeSec;
            // 2) если адрес пригородный и ближайшая остановка в узком радиусе не имеет рейсов (или выходной),
            //    пробуем расширенный пеший радиус на сегодня в queryTimeSec (тот же, что 00:00 всё равно дал бы завтра);
            // 3) если до вечера ещё далеко — сканируем более поздние окна сегодняшнего дня;
            // 4) и только если на весь выбранный день рейсов действительно нет — переходим на завтра с 00:00.
            if (results.isEmpty() && planned.mode == TimeQueryMode.DEPART_AT && (viaEndpoint != null || directDistMeters > WALK_ONLY_THRESHOLD_METERS)) {
                val hasTighterWalkLimit = settings.maxAccessWalkMinutes < RoutingConfig.MAX_ACCESS_WALK_MINUTES ||
                    settings.maxOriginWalkMeters < RoutingConfig.DAY_MAX_WALK_METERS.toInt()
                if (hasTighterWalkLimit) {
                    val relaxed15Settings = settings.copy(
                        maxAccessWalkMinutes = RoutingConfig.MAX_ACCESS_WALK_MINUTES,
                        maxOriginWalkMeters = RoutingConfig.DAY_MAX_WALK_METERS.toInt()
                    )
                    results = withContext(Dispatchers.Default) {
                        val rawRelaxed = if (viaEndpoint != null) {
                            ViaRouteComposer.searchUpcomingVia(
                                raptorEngine = raptorEngine,
                                data = graph,
                                originStopId = originStopId,
                                originLat = cachedOriginLat,
                                originLon = cachedOriginLon,
                                originName = originName,
                                via = viaEndpoint,
                                targetStopId = targetStopId,
                                targetLat = targetLat,
                                targetLon = targetLon,
                                targetName = targetDisplayName,
                                departureTimeSec = queryTimeSec,
                                viaPauseSec = request.viaPauseSec,
                                tripDelays = activeDelays,
                                tripSettings = relaxed15Settings,
                                limit = INITIAL_RESULTS_LIMIT,
                                pedestrianRouter = pedestrianRouter
                            )
                        } else {
                            raptorEngine.searchUpcomingJourneys(
                                data = graph,
                                originStopId = originStopId,
                                originLat = cachedOriginLat,
                                originLon = cachedOriginLon,
                                targetStopId = targetStopId,
                                departureTimeSec = queryTimeSec,
                                tripDelays = activeDelays,
                                tripSettings = relaxed15Settings,
                                limit = INITIAL_RESULTS_LIMIT,
                                originName = originName,
                                targetLat = targetLat,
                                targetLon = targetLon,
                                targetName = targetDisplayName
                            )
                        }
                        rawRelaxed.map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
                    }
                }

                if (results.isEmpty() && viaEndpoint == null && !RoutingConfig.isNightWalkWindowSec(queryTimeSec)) {
                    results = withContext(Dispatchers.Default) {
                        raptorEngine.searchUpcomingJourneys(
                            data = graph,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            targetStopId = targetStopId,
                            departureTimeSec = queryTimeSec,
                            tripDelays = activeDelays,
                            tripSettings = settings,
                            limit = INITIAL_RESULTS_LIMIT,
                            originName = originName,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            allowExtendedAccessWalkFallback = true
                        ).map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
                    }
                }

                if (results.isEmpty() && queryTimeSec < 21 * 3600) {
                    val laterTodayStartSec = (queryTimeSec + 3 * 3600).coerceAtMost(22 * 3600)
                    results = withContext(Dispatchers.Default) {
                        searchUpcomingAcrossDay(
                            data = graph,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            targetStopId = targetStopId,
                            initialDepartureTimeSec = laterTodayStartSec,
                            tripDelays = activeDelays,
                            tripSettings = settings,
                            limit = INITIAL_RESULTS_LIMIT,
                            excludeIds = emptySet(),
                            originName = originName,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            via = viaEndpoint,
                            viaPauseSec = request.viaPauseSec,
                            allowExtendedAccessWalkFallback = true
                        ).map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
                    }
                }
            }

            if (results.isEmpty() && planned.mode == TimeQueryMode.DEPART_AT && (viaEndpoint != null || directDistMeters > WALK_ONLY_THRESHOLD_METERS)) {
                val nextOffset = initialDayOffset + 1
                val nextDate = today.plusDays(nextOffset.toLong())
                val nextGraph = transitGraphRepository.buildGraphForDate(nextDate)
                if (nextGraph != null) {
                    loadedDayOffset = nextOffset
                    activeDayGraph = nextGraph
                    results = withContext(Dispatchers.Default) {
                        searchUpcomingAcrossDay(
                            data = nextGraph,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            targetStopId = targetStopId,
                            initialDepartureTimeSec = 0,
                            tripDelays = emptyMap(),
                            tripSettings = settings,
                            limit = INITIAL_RESULTS_LIMIT,
                            excludeIds = emptySet(),
                            originName = originName,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            via = viaEndpoint,
                            viaPauseSec = request.viaPauseSec
                        ).map { shiftJourneyByDays(it, nextOffset, nextDate) }
                    }
                }
            }

            results = reconcileJourneysWithPedestrianRouter(results, settings, queryTimeSec)
            if (initialDayOffset == 0 && activeDelays.isNotEmpty()) {
                val currentGraph = activeDayGraph
                results = results.mapNotNull { j ->
                    if (j.isFutureDay) {
                        j
                    } else {
                        RealTimeTransferValidator.validateOrRebook(
                            journey = j,
                            data = currentGraph,
                            delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                            tripSettings = settings,
                            referenceNowSec = nowSec
                        )
                    }
                }
            }
            if (planned.isNow) {
                results = GeneralizedCostRanker.filterDepartedInNowMode(
                    journeys = results,
                    nowSec = nowSec,
                    delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                    vehicles = realtimeRepository.vehicles.value
                )
            }
            results = applyFinalParetoCleanup(results)

            // Ночной режим (22:00–05:00): при дистанции <= 2.5 км и отсутствии ночного транспорта разрешаем чисто пеший маршрут
            val isNightWindow = RoutingConfig.isNightWalkWindowSec(queryTimeSec)
            if (results.isEmpty() &&
                viaEndpoint == null &&
                directDistMeters <= RoutingConfig.NIGHT_WALK_ONLY_MAX_METERS &&
                isNightWindow
            ) {
                val directRoute = pedestrianRouter.route(
                    fromLat = effOriginLat,
                    fromLon = effOriginLon,
                    toLat = effTargetLat,
                    toLon = effTargetLon,
                    walkingSpeedMps = settings.walkingPace.speedMps
                )
                val walkDur = directRoute.durationSeconds.coerceAtLeast(60)
                val walkLeg = JourneyLeg.WalkLeg(
                    fromName = originName,
                    toStopId = targetStopId.orEmpty(),
                    toName = targetDisplayName,
                    fromLat = effOriginLat,
                    fromLon = effOriginLon,
                    toLat = effTargetLat,
                    toLon = effTargetLon,
                    distanceMeters = directRoute.distanceMeters,
                    startTimeSec = queryTimeSec,
                    endTimeSec = queryTimeSec + walkDur,
                    polyline = directRoute.points
                )
                val freeTicket = ZtmTicketCalculator.calculateForLegs(
                    legs = listOf(walkLeg),
                    isUlgowy = settings.isUlgowyTicket
                ).copy(
                    recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first().copy(
                        pricePln = 0.0,
                        pricePlnZonesAbcd = 0.0
                    ),
                    pekaCostPln = 0.0,
                    cheapestChoice = CheapestTicketChoice.TIME_TICKET
                )
                val walkJourney = TransitJourney(
                    id = "night_walk_${queryTimeSec}",
                    legs = listOf(walkLeg),
                    departureTimeSec = queryTimeSec,
                    arrivalTimeSec = queryTimeSec + walkDur,
                    transferCount = 0,
                    ticketRecommendation = freeTicket,
                    catchability = null,
                    departureDate = targetDate
                )
                results = listOf(shiftJourneyByDays(walkJourney, initialDayOffset, targetDate))
            }

            val durationMs = results.firstOrNull()?.searchDurationMs ?: 0L
            val isTooClose = results.isEmpty() && directDistMeters <= WALK_ONLY_THRESHOLD_METERS
            val (walkMetersEst, walkMinsEst) = if (isTooClose) {
                val directRoute = pedestrianRouter.route(
                    fromLat = effOriginLat,
                    fromLon = effOriginLon,
                    toLat = effTargetLat,
                    toLon = effTargetLon,
                    walkingSpeedMps = settings.walkingPace.speedMps
                )
                directRoute.distanceMeters to ((directRoute.durationSeconds + 30) / 60).coerceAtLeast(1)
            } else {
                0 to 0
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    journeys = results,
                    searchDurationMs = durationMs,
                    error = when {
                        results.isNotEmpty() -> null
                        isTooClose -> RouteSearchError.TOO_CLOSE_WALK
                        else -> RouteSearchError.NO_ROUTES_FOUND
                    },
                    directWalkDistanceMeters = walkMetersEst,
                    directWalkMinutes = walkMinsEst
                )
            }
            if (results.isNotEmpty()) {
                persistCache(request, settings, results, durationMs, nowSec, noMoreEarlier = false, noMoreLater = false)
            }
        }
    }

    /**
     * Подгрузка уже отъехавших рейсов при прокрутке/нажатии вверх.
     */
    fun loadEarlierJourneys() {
        val current = _uiState.value
        val request = activeRequest ?: return
        if (current.isLoading || current.isLoadingEarlier || current.noMoreEarlier) return
        // Синхронно выставляем флаг до launch, чтобы исключить двойные запросы от свайпа/кликов
        _uiState.update { it.copy(isLoadingEarlier = true) }
        userLoadedEarlier = true

        earlierJob?.cancel()
        earlierJob = viewModelScope.launch {
            val today = LocalDate.now(ZoneId.of("Europe/Warsaw"))
            val earliestJourney = current.journeys.minWithOrNull(
                compareBy<TransitJourney>({ it.resolveDepartureDate(today) }, { it.departureTimeSec })
            )
            val earliestDate = earliestJourney?.resolveDepartureDate(today) ?: today
            val earliestDayOffset = ChronoUnit.DAYS.between(today, earliestDate).toInt().coerceAtLeast(0)
            val anchorSec = earliestJourney?.departureTimeSec ?: current.referenceNowSec
            val dayShiftSec = earliestDayOffset * 86_400
            val localAnchorSec = (anchorSec - dayShiftSec).coerceIn(0, 86_400)
            val dayGraph = if (earliestDayOffset == 0) {
                transitGraphRepository.ensureLoadedForToday()
            } else {
                transitGraphRepository.buildGraphForDate(earliestDate, timeOfDaySec = localAnchorSec)
            }
            if (dayGraph == null) {
                _uiState.update { it.copy(isLoadingEarlier = false, noMoreEarlier = true) }
                return@launch
            }
            val delaysForDay = if (earliestDayOffset == 0) realtimeRepository.tripDelaysSec else emptyMap()
            val existingLocalIds = unshiftedIdsForDay(current.journeys, earliestDayOffset)
            val existingLocalJourneys = current.journeys
                .filter { it.resolveDepartureDate(today) == earliestDate }
                .map { unshiftJourneyByDays(it, earliestDayOffset) }

            val originStopId = (request.from as? RouteEndpoint.Stop)?.group?.primaryStopId
            val originName = request.from?.displayName ?: "GPS"
            val targetStopId = (request.to as? RouteEndpoint.Stop)?.group?.primaryStopId
            val targetLat = request.to.latitude.takeIf { it != 0.0 }
            val targetLon = request.to.longitude.takeIf { it != 0.0 }
            val targetDisplayName = request.to.displayName
            val viaEndpoint = request.via

            var earlier = withContext(Dispatchers.Default) {
                val raw = if (viaEndpoint != null) {
                    ViaRouteComposer.searchEarlierVia(
                        raptorEngine = raptorEngine,
                        data = dayGraph,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        originName = originName,
                        via = viaEndpoint,
                        targetStopId = targetStopId,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName,
                        beforeDepartureSec = localAnchorSec,
                        viaPauseSec = request.viaPauseSec,
                        tripDelays = delaysForDay,
                        tripSettings = currentTripSettings,
                        limit = 5,
                        excludeIds = existingLocalIds,
                        pedestrianRouter = pedestrianRouter
                    )
                } else {
                    raptorEngine.searchEarlierJourneys(
                        data = dayGraph,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        beforeDepartureSec = localAnchorSec,
                        tripDelays = delaysForDay,
                        tripSettings = currentTripSettings,
                        limit = 5,
                        excludeIds = existingLocalIds,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName,
                        existingJourneys = existingLocalJourneys
                    )
                }
                raw.map { shiftJourneyByDays(it, earliestDayOffset, earliestDate) }
            }

            // Если на этом дне раньше 00:00 рейсов нет, а это день > 0 — подгружаем конец предыдущего дня
            if (earlier.isEmpty() && earliestDayOffset > 0) {
                val prevOffset = earliestDayOffset - 1
                val prevDate = today.plusDays(prevOffset.toLong())
                val prevGraph = if (prevOffset == 0) {
                    transitGraphRepository.ensureLoadedForToday()
                } else {
                    transitGraphRepository.buildGraphForDate(prevDate, timeOfDaySec = 23 * 3600)
                }
                if (prevGraph != null) {
                    val prevDelays = if (prevOffset == 0) realtimeRepository.tripDelaysSec else emptyMap()
                    val prevExistingIds = unshiftedIdsForDay(current.journeys, prevOffset)
                    earlier = withContext(Dispatchers.Default) {
                        val rawPrev = if (viaEndpoint != null) {
                            ViaRouteComposer.searchEarlierVia(
                                raptorEngine = raptorEngine,
                                data = prevGraph,
                                originStopId = originStopId,
                                originLat = cachedOriginLat,
                                originLon = cachedOriginLon,
                                originName = originName,
                                via = viaEndpoint,
                                targetStopId = targetStopId,
                                targetLat = targetLat,
                                targetLon = targetLon,
                                targetName = targetDisplayName,
                                beforeDepartureSec = 86_400,
                                viaPauseSec = request.viaPauseSec,
                                tripDelays = prevDelays,
                                tripSettings = currentTripSettings,
                                limit = 5,
                                excludeIds = prevExistingIds,
                                pedestrianRouter = pedestrianRouter
                            )
                        } else {
                            raptorEngine.searchEarlierJourneys(
                                data = prevGraph,
                                originStopId = originStopId,
                                originLat = cachedOriginLat,
                                originLon = cachedOriginLon,
                                targetStopId = targetStopId,
                                beforeDepartureSec = 86_400,
                                tripDelays = prevDelays,
                                tripSettings = currentTripSettings,
                                limit = 5,
                                excludeIds = prevExistingIds,
                                originName = originName,
                                targetLat = targetLat,
                                targetLon = targetLon,
                                targetName = targetDisplayName,
                                existingJourneys = emptyList()
                            )
                        }
                        rawPrev.map { shiftJourneyByDays(it, prevOffset, prevDate) }
                    }
                }
            }

            earlier = earlier.filter { it.departureTimeSec < anchorSec }
            earlier = reconcileJourneysWithPedestrianRouter(earlier, currentTripSettings, current.referenceNowSec)

            _uiState.update { state ->
                val existingSigs = state.journeys.mapTo(HashSet(state.journeys.size * 2)) {
                    physicalJourneySignature(it, today)
                }
                val newEarlier = earlier.filter { physicalJourneySignature(it, today) !in existingSigs }
                val merged = applyFinalParetoCleanup(newEarlier + state.journeys)
                    .distinctBy { physicalJourneySignature(it, today) }
                    .let {
                        GeneralizedCostRanker.sortChronologically(
                            journeys = it,
                            settings = currentTripSettings,
                            todayDate = today,
                            delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) }
                        )
                    }
                val noMore = earlier.isEmpty()
                persistCache(
                    request = request,
                    settings = currentTripSettings,
                    journeys = merged,
                    searchDurationMs = state.searchDurationMs,
                    referenceNowSec = state.referenceNowSec,
                    noMoreEarlier = noMore,
                    noMoreLater = state.noMoreLater
                )
                state.copy(
                    isLoadingEarlier = false,
                    noMoreEarlier = noMore,
                    journeys = merged
                )
            }
        }
    }

    /**
     * Подгрузка следующих (более поздних) 5 рейсов при прокрутке/нажатии вниз.
     * Если на сегодня рейсы закончились — автоматически загружает расписание следующего дня.
     */
    fun loadLaterJourneys() {
        val current = _uiState.value
        val request = activeRequest ?: return
        if (current.isLoading || current.isLoadingLater || current.noMoreLater) return
        val currentGraph = activeDayGraph ?: transitGraphRepository.graph.value ?: return
        // Синхронно выставляем флаг до launch, чтобы исключить двойные запросы от свайпа/кликов
        _uiState.update { it.copy(isLoadingLater = true) }

        laterJob?.cancel()
        laterJob = viewModelScope.launch {
            val warsawZone = ZoneId.of("Europe/Warsaw")
            val today = LocalDate.now(warsawZone)
            val anchor = computeLastShownAnchor(
                journeys = current.journeys,
                todayDate = today,
                fallbackTimeSec = current.referenceNowSec,
                fallbackDayOffset = loadedDayOffset,
                zoneId = warsawZone
            )
            val lastDepSec = anchor.lastShownDepartureSec
            val lastTransitDepSec = anchor.lastShownTransitDepartureSec
            val latestDate = anchor.lastShownDate
            val effectiveDayOffset = maxOf(
                loadedDayOffset,
                ChronoUnit.DAYS.between(today, latestDate).toInt().coerceAtLeast(0)
            )
            val activeGraphForOffset = if (effectiveDayOffset == loadedDayOffset) {
                currentGraph
            } else {
                transitGraphRepository.buildGraphForDate(latestDate) ?: currentGraph
            }
            loadedDayOffset = effectiveDayOffset
            activeDayGraph = activeGraphForOffset

            val originStopId = (request.from as? RouteEndpoint.Stop)?.group?.primaryStopId
            val originName = request.from?.displayName ?: "GPS"
            val targetStopId = (request.to as? RouteEndpoint.Stop)?.group?.primaryStopId
            val targetLat = request.to.latitude.takeIf { it != 0.0 }
            val targetLon = request.to.longitude.takeIf { it != 0.0 }
            val targetDisplayName = request.to.displayName
            val viaEndpoint = request.via

            val currentDayDate = today.plusDays(effectiveDayOffset.toLong())
            val dayShiftSec = effectiveDayOffset * 86_400
            // Запускаем дозагрузку строго с lastShownDepartureMillis + 1 мин (в секундах текущего дня)
            val localStartSec = (lastDepSec - dayShiftSec + 60).coerceAtLeast(0)
            val delaysForDay = if (effectiveDayOffset == 0) realtimeRepository.tripDelaysSec else emptyMap()
            val existingLocalIds = unshiftedIdsForDay(current.journeys, effectiveDayOffset)

            var later = withContext(Dispatchers.Default) {
                searchUpcomingAcrossDay(
                    data = activeGraphForOffset,
                    originStopId = originStopId,
                    originLat = cachedOriginLat,
                    originLon = cachedOriginLon,
                    targetStopId = targetStopId,
                    initialDepartureTimeSec = localStartSec,
                    tripDelays = delaysForDay,
                    tripSettings = currentTripSettings,
                    limit = LATER_RESULTS_LIMIT,
                    excludeIds = existingLocalIds,
                    originName = originName,
                    targetLat = targetLat,
                    targetLon = targetLon,
                    targetName = targetDisplayName,
                    via = viaEndpoint,
                    viaPauseSec = request.viaPauseSec
                ).map { shiftJourneyByDays(it, effectiveDayOffset, currentDayDate) }
            }

            // Если на текущий день в узком пешем радиусе рейсов не нашлось — пробуем расширенный пеший радиус
            // на том же дне до перехода на следующие сутки (для пригородных адресов).
            if (later.isEmpty() && viaEndpoint == null && !RoutingConfig.isNightWalkWindowSec(localStartSec)) {
                later = withContext(Dispatchers.Default) {
                    searchUpcomingAcrossDay(
                        data = activeGraphForOffset,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        initialDepartureTimeSec = localStartSec,
                        tripDelays = delaysForDay,
                        tripSettings = currentTripSettings,
                        limit = LATER_RESULTS_LIMIT,
                        excludeIds = existingLocalIds,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName,
                        via = viaEndpoint,
                        viaPauseSec = request.viaPauseSec,
                        allowExtendedAccessWalkFallback = true
                    ).map { shiftJourneyByDays(it, effectiveDayOffset, currentDayDate) }
                }
            }

            // Если рейсы на текущий день действительно закончились — переходим к следующему дню,
            // начиная после последнего уже показанного рейса (не дублируя ночные 24:00+ и не перескакивая через сутки).
            var nextDayGraphUnavailable = false
            if (later.isEmpty() && effectiveDayOffset < maxDayOffset) {
                val nextOffset = effectiveDayOffset + 1
                val nextDate = today.plusDays(nextOffset.toLong())
                val nextGraph = transitGraphRepository.buildGraphForDate(nextDate, timeOfDaySec = 0)
                if (nextGraph != null) {
                    val nextLocalStartSec = (lastDepSec - nextOffset * 86_400 + 60).coerceAtLeast(0)
                    val nextExistingIds = unshiftedIdsForDay(current.journeys, nextOffset)
                    val nextDayLater = withContext(Dispatchers.Default) {
                        searchUpcomingAcrossDay(
                            data = nextGraph,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            targetStopId = targetStopId,
                            initialDepartureTimeSec = nextLocalStartSec,
                            tripDelays = emptyMap(),
                            tripSettings = currentTripSettings,
                            limit = LATER_RESULTS_LIMIT,
                            excludeIds = nextExistingIds,
                            originName = originName,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            via = viaEndpoint,
                            viaPauseSec = request.viaPauseSec
                        ).map { shiftJourneyByDays(it, nextOffset, nextDate) }
                    }
                    loadedDayOffset = nextOffset
                    activeDayGraph = nextGraph
                    later = nextDayLater
                } else {
                    nextDayGraphUnavailable = true
                }
            }

            later = later.filter { j ->
                val jDate = j.resolveDepartureDate(today)
                jDate.isAfter(latestDate) ||
                    (jDate == latestDate &&
                        j.transitDepartureTimeSec >= lastTransitDepSec &&
                        (j.transitDepartureTimeSec > lastTransitDepSec || j.departureTimeSec > lastDepSec))
            }
            later = reconcileJourneysWithPedestrianRouter(later, currentTripSettings, current.referenceNowSec)

            _uiState.update { state ->
                // Append-only: чистим и сортируем ТОЛЬКО новую порцию рейсов,
                // сохраняя все ранее отрендеренные карточки пользователя нетронутыми на своих местах.
                val delayLookup: (String, String) -> Int? = { tripId, stopId ->
                    realtimeRepository.getDelayForStop(tripId, stopId)
                }
                val merged = appendLaterJourneys(
                    existingJourneys = state.journeys,
                    incomingLater = later,
                    settings = currentTripSettings,
                    todayDate = today,
                    delayLookup = delayLookup
                )
                val addedAny = merged.size > state.journeys.size
                val noMore = !addedAny && (loadedDayOffset >= maxDayOffset || nextDayGraphUnavailable)
                persistCache(
                    request = request,
                    settings = currentTripSettings,
                    journeys = merged,
                    searchDurationMs = state.searchDurationMs,
                    referenceNowSec = state.referenceNowSec,
                    noMoreEarlier = state.noMoreEarlier,
                    noMoreLater = noMore
                )
                state.copy(
                    isLoadingLater = false,
                    noMoreLater = noMore,
                    journeys = merged
                )
            }
        }
    }

    /**
     * Единый источник истины для всех пеших участков: прогоняет каждый `WalkLeg` через
     * [PedestrianRouter] (офлайн OSM A* / общий кэш), обновляет точную дистанцию в метрах,
     * время ходьбы, полилинию и сдвигает время выхода из дома, чтобы список маршрутов
     * и экран деталей всегда показывали идентичные минуты.
     */
    private suspend fun reconcileJourneysWithPedestrianRouter(
        journeys: List<TransitJourney>,
        settings: TripSettings,
        referenceTimeSec: Int
    ): List<TransitJourney> {
        if (journeys.isEmpty()) return journeys
        val walkSpeed = settings.walkingPace.speedMps

        // Собираем уникальные пары координат пеших участков по всему списку, чтобы не дублировать запросы
        val uniqueWalks = LinkedHashMap<String, JourneyLeg.WalkLeg>()
        for (j in journeys) {
            for (leg in j.legs) {
                if (leg is JourneyLeg.WalkLeg && leg.distanceMeters > 0) {
                    val key = walkPairKey(leg)
                    if (key !in uniqueWalks) uniqueWalks[key] = leg
                }
            }
        }
        if (uniqueWalks.isEmpty()) return journeys

        val resolvedByKey = coroutineScope {
            uniqueWalks.entries.map { (key, leg) ->
                async {
                    val sameStopPlatform =
                        RaptorData.normalizeStopName(leg.fromName) == RaptorData.normalizeStopName(leg.toName)
                    val routed = pedestrianRouter.route(
                        fromLat = leg.fromLat,
                        fromLon = leg.fromLon,
                        toLat = leg.toLat,
                        toLon = leg.toLon,
                        walkingSpeedMps = walkSpeed,
                        allowOnlineFallback = true,
                        isSameStopPlatformChange = sameStopPlatform
                    )
                    key to routed
                }
            }.awaitAll().toMap()
        }

        return journeys.map { journey ->
            val updatedLegs = journey.legs.mapIndexed { idx, leg ->
                if (leg is JourneyLeg.WalkLeg && leg.distanceMeters > 0) {
                    val routed = resolvedByKey[walkPairKey(leg)] ?: return@mapIndexed leg
                    val nextTransit = journey.legs.getOrNull(idx + 1) as? JourneyLeg.TransitLeg
                    val prevTransit = journey.legs.getOrNull(idx - 1) as? JourneyLeg.TransitLeg
                    val dur = routed.durationSeconds
                    when {
                        idx == 0 && nextTransit != null -> leg.copy(
                            distanceMeters = routed.distanceMeters,
                            startTimeSec = nextTransit.startTimeSec - dur,
                            endTimeSec = nextTransit.startTimeSec,
                            polyline = routed.points
                        )
                        prevTransit != null && nextTransit != null -> {
                            val clampedEnd = minOf(prevTransit.endTimeSec + dur, nextTransit.startTimeSec)
                                .coerceAtLeast(prevTransit.endTimeSec)
                            leg.copy(
                                distanceMeters = routed.distanceMeters,
                                startTimeSec = prevTransit.endTimeSec,
                                endTimeSec = clampedEnd,
                                polyline = routed.points
                            )
                        }
                        prevTransit != null -> leg.copy(
                            distanceMeters = routed.distanceMeters,
                            startTimeSec = prevTransit.endTimeSec,
                            endTimeSec = prevTransit.endTimeSec + dur,
                            polyline = routed.points
                        )
                        nextTransit != null -> {
                            val prevEnd = journey.legs.getOrNull(idx - 1)?.endTimeSec ?: leg.startTimeSec
                            val start = (nextTransit.startTimeSec - dur).coerceAtLeast(prevEnd)
                            leg.copy(
                                distanceMeters = routed.distanceMeters,
                                startTimeSec = start,
                                endTimeSec = nextTransit.startTimeSec.coerceAtLeast(start),
                                polyline = routed.points
                            )
                        }
                        else -> leg.copy(
                            distanceMeters = routed.distanceMeters,
                            endTimeSec = leg.startTimeSec + dur,
                            polyline = routed.points
                        )
                    }
                } else {
                    leg
                }
            }

            val firstWalk = updatedLegs.firstOrNull() as? JourneyLeg.WalkLeg
            val firstTransit = updatedLegs.filterIsInstance<JourneyLeg.TransitLeg>().firstOrNull()
            val updatedCatchability = if (firstWalk != null && firstTransit != null) {
                val secondsUntilDep = (firstTransit.startTimeSec - referenceTimeSec).coerceAtLeast(0)
                val margin = secondsUntilDep - firstWalk.durationSec
                val status = when {
                    margin >= 120 -> CatchabilityStatus.COMFORTABLE
                    margin >= 0 -> CatchabilityStatus.HURRY
                    else -> CatchabilityStatus.TOO_TIGHT
                }
                CatchabilityInfo(
                    walkDistanceMeters = firstWalk.distanceMeters,
                    walkTimeSeconds = firstWalk.durationSec,
                    secondsUntilDeparture = secondsUntilDep,
                    marginSeconds = margin,
                    status = status
                )
            } else {
                journey.catchability
            }

            journey.copy(
                legs = updatedLegs,
                departureTimeSec = updatedLegs.firstOrNull()?.startTimeSec ?: journey.departureTimeSec,
                arrivalTimeSec = updatedLegs.lastOrNull()?.endTimeSec ?: journey.arrivalTimeSec,
                catchability = updatedCatchability
            )
        }
    }

    private fun walkPairKey(leg: JourneyLeg.WalkLeg): String =
        "${leg.fromLat},${leg.fromLon}->${leg.toLat},${leg.toLon}|${leg.fromName == leg.toName}"

    /**
     * Сканирует оставшуюся часть суток в пределах одного [RaptorSchedule]: если ночной пробел
     * (например, `00:00–05:00` на крупном узле) исчерпал лимит итераций до первого утреннего рейса,
     * шагает дальше по тому же дню (`+4 ч`), не перепрыгивая преждевременно на следующие сутки.
     */
    private fun searchUpcomingAcrossDay(
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        targetStopId: String?,
        initialDepartureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        limit: Int,
        excludeIds: Set<String>,
        originName: String,
        targetLat: Double?,
        targetLon: Double?,
        targetName: String?,
        via: RouteEndpoint? = null,
        viaPauseSec: Int = RouteSearchRequest.DEFAULT_VIA_PAUSE_SEC,
        allowExtendedAccessWalkFallback: Boolean = false
    ): List<TransitJourney> {
        var cursorSec = initialDepartureTimeSec.coerceAtLeast(0)
        while (true) {
            val found = if (via != null) {
                ViaRouteComposer.searchUpcomingVia(
                    raptorEngine = raptorEngine,
                    data = data,
                    originStopId = originStopId,
                    originLat = originLat,
                    originLon = originLon,
                    originName = originName,
                    via = via,
                    targetStopId = targetStopId,
                    targetLat = targetLat,
                    targetLon = targetLon,
                    targetName = targetName,
                    departureTimeSec = cursorSec,
                    viaPauseSec = viaPauseSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings,
                    limit = limit,
                    excludeIds = excludeIds,
                    pedestrianRouter = pedestrianRouter
                )
            } else {
                raptorEngine.searchUpcomingJourneys(
                    data = data,
                    originStopId = originStopId,
                    originLat = originLat,
                    originLon = originLon,
                    targetStopId = targetStopId,
                    departureTimeSec = cursorSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings,
                    limit = limit,
                    excludeIds = excludeIds,
                    originName = originName,
                    targetLat = targetLat,
                    targetLon = targetLon,
                    targetName = targetName,
                    allowExtendedAccessWalkFallback = allowExtendedAccessWalkFallback
                )
            }
            if (found.isNotEmpty() || cursorSec >= 22 * 3600) {
                return found
            }
            cursorSec = (cursorSec + 4 * 3600).coerceAtMost(22 * 3600)
        }
    }

    private fun shiftJourneyByDays(
        journey: TransitJourney,
        dayOffset: Int,
        serviceDate: LocalDate
    ): TransitJourney {
        val localOvernightDays = Math.floorDiv(journey.transitDepartureTimeSec, 86_400).coerceAtLeast(0).toLong()
        val absoluteDepartureDate = serviceDate.plusDays(localOvernightDays)
        if (dayOffset <= 0) {
            return journey.copy(departureDate = absoluteDepartureDate)
        }
        val shift = dayOffset * 86_400
        val existingOffset = extractDayOffset(journey)
        val newId = if (existingOffset > 0) {
            val baseId = journey.id.removePrefix("d${existingOffset}_")
            "d${dayOffset + existingOffset}_$baseId"
        } else {
            "d${dayOffset}_${journey.id}"
        }
        return journey.copy(
            id = newId,
            departureTimeSec = journey.departureTimeSec + shift,
            arrivalTimeSec = journey.arrivalTimeSec + shift,
            departureDate = absoluteDepartureDate,
            legs = journey.legs.map { leg ->
                when (leg) {
                    is JourneyLeg.WalkLeg -> leg.copy(
                        startTimeSec = leg.startTimeSec + shift,
                        endTimeSec = leg.endTimeSec + shift
                    )
                    is JourneyLeg.TransitLeg -> leg.copy(
                        startTimeSec = leg.startTimeSec + shift,
                        endTimeSec = leg.endTimeSec + shift,
                        stops = leg.stops.map { stop ->
                            stop.copy(
                                scheduledTimeSec = stop.scheduledTimeSec + shift,
                                effectiveTimeSec = stop.effectiveTimeSec + shift
                            )
                        }
                    )
                }
            }
        )
    }

    fun selectJourney(journey: TransitJourney) {
        transitGraphRepository.selectJourney(journey)
    }

    private fun persistCache(
        request: RouteSearchRequest,
        settings: TripSettings,
        journeys: List<TransitJourney>,
        searchDurationMs: Long,
        referenceNowSec: Int,
        noMoreEarlier: Boolean,
        noMoreLater: Boolean
    ) {
        val nowMs = System.currentTimeMillis()
        val graphHash = activeDayGraph?.graphVersionHash ?: transitGraphRepository.graph.value?.graphVersionHash ?: 0L
        val rtTs = realtimeRepository.lastUpdatedTimestamp.value
        val hasRt = lastSearchContainsRealtime || (loadedDayOffset == 0 && (request.plannedTime.isNow || rtTs > 0L))
        val entry = CachedRouteResults(
            request = request,
            tripSettings = settings,
            journeys = journeys,
            searchDurationMs = searchDurationMs,
            referenceNowSec = referenceNowSec,
            loadedDayOffset = loadedDayOffset,
            maxDayOffset = maxDayOffset,
            noMoreEarlier = noMoreEarlier,
            noMoreLater = noMoreLater,
            originLat = cachedOriginLat,
            originLon = cachedOriginLon,
            gtfsGraphVersionHash = graphHash,
            cachedAtEpochMs = nowMs,
            realtimeFeedTimestampMs = rtTs,
            containsRealtimeData = hasRt
        )
        transitGraphRepository.cachedRouteResults = entry
        if (graphHash != 0L) {
            val today = LocalDate.now(ZoneId.of("Europe/Warsaw"))
            val targetDate = lastSearchTargetDate ?: request.plannedTime.resolveDate(today)
            val cacheKey = RouteCacheKey.from(
                request = request,
                originLat = cachedOriginLat,
                originLon = cachedOriginLon,
                targetDate = targetDate,
                queryTimeSec = lastSearchQueryTimeSec,
                tripSettings = settings,
                gtfsGraphVersionHash = graphHash
            )
            transitGraphRepository.routeCache.put(
                key = cacheKey,
                results = entry,
                nowEpochMs = nowMs,
                realtimeFeedTimestampMs = rtTs,
                containsRealtimeData = hasRt
            )
        }
    }

    private fun resolveCoords(
        graph: RaptorSchedule,
        stopId: String?,
        stopName: String?,
        fallbackLat: Double,
        fallbackLon: Double
    ): Pair<Double, Double> {
        if (!stopId.isNullOrBlank()) {
            val idx = graph.stopIdToIndex[stopId]
            if (idx != null) {
                return graph.stopLats[idx] to graph.stopLons[idx]
            }
        }
        if (!stopName.isNullOrBlank() && !stopName.equals("GPS", ignoreCase = true)) {
            val norm = RaptorData.normalizeStopName(stopName)
            val idx = graph.stopIndicesByNormalizedName[norm]?.firstOrNull()
            if (idx != null) {
                return graph.stopLats[idx] to graph.stopLons[idx]
            }
        }
        return fallbackLat to fallbackLon
    }

    private fun extractDayOffset(journey: TransitJourney): Int {
        if (!journey.id.startsWith("d")) return 0
        val underscoreIdx = journey.id.indexOf('_')
        if (underscoreIdx <= 1) return 0
        return journey.id.substring(1, underscoreIdx).toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    private fun unshiftJourneyByDays(journey: TransitJourney, dayOffset: Int): TransitJourney {
        if (dayOffset <= 0) return journey
        val prefix = "d${dayOffset}_"
        val shift = dayOffset * 86_400
        return journey.copy(
            id = journey.id.removePrefix(prefix),
            departureTimeSec = (journey.departureTimeSec - shift).coerceAtLeast(0),
            arrivalTimeSec = (journey.arrivalTimeSec - shift).coerceAtLeast(0),
            legs = journey.legs.map { leg ->
                when (leg) {
                    is JourneyLeg.WalkLeg -> leg.copy(
                        startTimeSec = (leg.startTimeSec - shift).coerceAtLeast(0),
                        endTimeSec = (leg.endTimeSec - shift).coerceAtLeast(0)
                    )
                    is JourneyLeg.TransitLeg -> leg.copy(
                        startTimeSec = (leg.startTimeSec - shift).coerceAtLeast(0),
                        endTimeSec = (leg.endTimeSec - shift).coerceAtLeast(0),
                        stops = leg.stops.map { stop ->
                            stop.copy(
                                scheduledTimeSec = (stop.scheduledTimeSec - shift).coerceAtLeast(0),
                                effectiveTimeSec = (stop.effectiveTimeSec - shift).coerceAtLeast(0)
                            )
                        }
                    )
                }
            }
        )
    }

    private fun unshiftedIdsForDay(journeys: List<TransitJourney>, dayOffset: Int): Set<String> {
        if (dayOffset <= 0) return journeys.map { it.id }.toSet()
        val prefix = "d${dayOffset}_"
        return journeys.mapNotNull { j ->
            if (j.id.startsWith(prefix)) j.id.removePrefix(prefix) else null
        }.toSet()
    }

    companion object {
        private const val INITIAL_RESULTS_LIMIT = RoutingConfig.MAX_RESULTS_COUNT
        private const val LATER_RESULTS_LIMIT = 6
        private const val WALK_ONLY_THRESHOLD_METERS = 700.0

        internal data class LastShownDepartureAnchor(
            val lastShownDate: LocalDate,
            val lastShownDepartureSec: Int,
            val lastShownTransitDepartureSec: Int,
            val lastShownDepartureMillis: Long
        )

        internal fun computeLastShownAnchor(
            journeys: List<TransitJourney>,
            todayDate: LocalDate,
            fallbackTimeSec: Int,
            fallbackDayOffset: Int = 0,
            zoneId: ZoneId = ZoneId.of("Europe/Warsaw")
        ): LastShownDepartureAnchor {
            val lastCard = journeys.lastOrNull()
            val latest = lastCard ?: journeys.maxWithOrNull(
                compareBy<TransitJourney>(
                    { it.resolveDepartureDate(todayDate) },
                    { it.transitDepartureTimeSec },
                    { it.departureTimeSec }
                )
            )
            val date = latest?.resolveDepartureDate(todayDate) ?: todayDate.plusDays(fallbackDayOffset.toLong())
            val depSec = latest?.departureTimeSec ?: fallbackTimeSec
            val transitDepSec = latest?.transitDepartureTimeSec ?: depSec
            val modSec = ((depSec % 86_400) + 86_400) % 86_400
            val millis = date.atStartOfDay(zoneId).toInstant().toEpochMilli() + modSec * 1_000L
            return LastShownDepartureAnchor(
                lastShownDate = date,
                lastShownDepartureSec = depSec,
                lastShownTransitDepartureSec = transitDepSec,
                lastShownDepartureMillis = millis
            )
        }

        internal fun journeyPhysicalSignature(journey: TransitJourney, todayDate: LocalDate): String {
            val date = journey.resolveDepartureDate(todayDate)
            val chain = journey.transitLegs.joinToString(">") { leg ->
                "${leg.routeShortName}@${leg.boardingStop.stopId}:${leg.startTimeSec}->${leg.alightingStop.stopId}:${leg.endTimeSec}"
            }
            return "$date|${journey.transitDepartureTimeSec}|$chain"
        }

        /**
         * Append-only слияние для «Pokaż późniejsze»:
         * - сохраняет ВСЕ ранее показанные карточки [existingJourneys] нетронутыми и в исходном порядке;
         * - очищает и хронологически сортирует ТОЛЬКО новую порцию [incomingLater];
         * - отбрасывает дубликаты уже показанных карточек (по `id`, физической сигнатуре и цепочке `tripId`);
         * - добавляет уникальные более поздние связки строго в конец списка.
         */
        internal fun appendLaterJourneys(
            existingJourneys: List<TransitJourney>,
            incomingLater: List<TransitJourney>,
            settings: TripSettings,
            todayDate: LocalDate,
            delayLookup: ((tripId: String, stopId: String) -> Int?)? = null
        ): List<TransitJourney> {
            if (incomingLater.isEmpty()) return existingJourneys
            val existingIds = existingJourneys.mapTo(HashSet(existingJourneys.size * 2)) { it.id }
            val existingSigs = existingJourneys.mapTo(HashSet(existingJourneys.size * 2)) {
                journeyPhysicalSignature(it, todayDate)
            }
            val existingTripSigs = existingJourneys.mapNotNullTo(HashSet(existingJourneys.size * 2)) { j ->
                val chain = GeneralizedCostRanker.tripChainSignature(j)
                if (chain.isEmpty()) null else "${j.resolveDepartureDate(todayDate)}|$chain"
            }

            val dedupedIncoming = incomingLater.filter { cand ->
                if (cand.id in existingIds) return@filter false
                if (journeyPhysicalSignature(cand, todayDate) in existingSigs) return@filter false
                val tripChain = GeneralizedCostRanker.tripChainSignature(cand)
                if (tripChain.isNotEmpty() && "${cand.resolveDepartureDate(todayDate)}|$tripChain" in existingTripSigs) {
                    return@filter false
                }
                true
            }
            if (dedupedIncoming.isEmpty()) return existingJourneys

            val walkAheadPruned = GeneralizedCostRanker.pruneWalkAheadSameTrip(dedupedIncoming.distinctBy { it.id })
            val temporalClean = GeneralizedCostRanker.pruneStrictTemporalDominance(walkAheadPruned)
            val perTripLimited = GeneralizedCostRanker.limitVariantsPerFirstTrip(temporalClean, settings)
            val cleanedIncoming = GeneralizedCostRanker.sortChronologically(
                journeys = perTripLimited.distinctBy { journeyPhysicalSignature(it, todayDate) },
                settings = settings,
                todayDate = todayDate,
                delayLookup = delayLookup
            )
            return existingJourneys + cleanedIncoming
        }
    }
}
