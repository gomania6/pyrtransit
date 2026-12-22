package pl.poznan.pyrtransit.ui.results

import kotlinx.coroutines.flow.combine
import pl.poznan.pyrtransit.data.local.toTripEntry
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.time.TransitTime
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withTimeoutOrNull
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
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.CachedRouteResults
import pl.poznan.pyrtransit.domain.routing.DropReason
import pl.poznan.pyrtransit.domain.routing.DroppedRouteDiagnostic
import pl.poznan.pyrtransit.domain.routing.EngineSearchTrace
import pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker
import pl.poznan.pyrtransit.domain.routing.OfflineFirstRouteSearchPipeline
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.RaptorData
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.RaptorSchedule
import pl.poznan.pyrtransit.domain.routing.RouteCacheKey
import pl.poznan.pyrtransit.domain.routing.RouteCacheStatus
import pl.poznan.pyrtransit.domain.routing.RouteSearchDiagnostics
import pl.poznan.pyrtransit.domain.routing.RouteStage
import pl.poznan.pyrtransit.domain.routing.RouteTimeline
import pl.poznan.pyrtransit.domain.routing.RouteTimelineSnapshot
import pl.poznan.pyrtransit.domain.routing.RealTimeTransferValidator
import pl.poznan.pyrtransit.domain.routing.SessionCacheLookup
import pl.poznan.pyrtransit.domain.routing.ShownRouteDiagnostic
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
    /** Фоновая ревалидация (Stale-While-Revalidate / ручное обновление) без очистки текущего списка карточек. */
    val isRefreshingInBackground: Boolean = false,
    val isLoadingEarlier: Boolean = false,
    val isLoadingLater: Boolean = false,
    val hasLoadedEarlier: Boolean = false,
    val isNowMode: Boolean = true,
    val noMoreEarlier: Boolean = false,
    val noMoreLater: Boolean = false,
    val referenceNowSec: Int = LocalTime.now(TransitTime.WARSAW_ZONE).toSecondOfDay(),
    val journeys: List<TransitJourney> = emptyList(),
    val searchDurationMs: Long = 0L,
    val error: RouteSearchError? = null,
    val directWalkDistanceMeters: Int = 0,
    val directWalkMinutes: Int = 0,
    val hasActiveFilters: Boolean = false,
    val timelineSnapshot: RouteTimelineSnapshot? = null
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

    // Пробрасываем горячие StateFlow напрямую без stateIn(..., Offline / 0L / emptyList),
    // чтобы при переключении экранов не было 1-2 кадровой вспышки Offline / пустых маркеров.
    val realtimeStatus: StateFlow<RealtimeStatus> = realtimeRepository.status

    val liveVehicles: StateFlow<List<LiveVehicle>> = realtimeRepository.vehicles

    val lastUpdatedTimestamp: StateFlow<Long> = realtimeRepository.lastUpdatedTimestamp

    val corridorTrafficSnapshot: StateFlow<CorridorTrafficSnapshot> =
        realtimeRepository.corridorTrafficSnapshot

    val isFavoriteRoute = combine(
        transitGraphRepository.activeSearchRequest,
        preferencesRepository.favoriteRoutes
    ) { request, favorites ->
        val id = request?.toTripEntry(favorite = true)?.id
        favorites.any { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setFavoriteRoute(save: Boolean) {
        val entry = activeRequest?.toTripEntry(favorite = true) ?: return
        viewModelScope.launch {
            preferencesRepository.setFavoriteRoute(entry.id, entry.takeIf { save })
        }
    }

    val considerRushHourTraffic: StateFlow<Boolean> = preferencesRepository.appSettings
        .map { it.tripSettings.considerRushHourTraffic }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val tripSettings: StateFlow<TripSettings> = preferencesRepository.appSettings
        .map { it.tripSettings }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripSettings())

    val isDeveloperModeEnabled: StateFlow<Boolean> = preferencesRepository.appSettings
        .map { it.isDeveloperModeEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun getDelayForStop(tripId: String?, stopId: String?): Int? =
        realtimeRepository.getDelayForStop(tripId = tripId, stopId = stopId)

    private fun buildLiveTripDelaysSnapshot(status: RealtimeStatus): Map<String, Int> {
        if (!RealtimeRepository.isRealtimeFresh(status, realtimeRepository.lastUpdatedTimestamp.value)) {
            return emptyMap()
        }
        val vehicles = realtimeRepository.vehicles.value
        val delays = realtimeRepository.tripDelaysSec
        return buildMap((vehicles.size + delays.size) * 2) {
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

    /** Карта всех отслеживаемых рейсов (`tripId` и его суффикс без префикса сервиса -> `liveDelaySec`) */
    val liveTripDelays: StateFlow<Map<String, Int>> = realtimeRepository.status
        .map { status -> buildLiveTripDelaysSnapshot(status) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            buildLiveTripDelaysSnapshot(realtimeRepository.status.value)
        )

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
    private var osrmRefineJob: kotlinx.coroutines.Job? = null
    private var realtimeBgRefreshJob: kotlinx.coroutines.Job? = null

    /** Монотонный номер поискового запроса: защита от записи устаревших фоновых ответов. */
    @Volatile
    private var searchGeneration: Long = 0L
    @Volatile
    private var currentTimeline: RouteTimeline? = null

    /**
     * Вызывается из UI после того, как Compose отрисовал первый кадр с карточками маршрутов
     * (метрика Time to First Render, отдельная от Time to First Routes).
     */
    fun onFirstContentRendered() {
        val tl = currentTimeline ?: return
        tl.mark(RouteStage.UI_FIRST_CONTENT_RENDERED)
        val snap = tl.publishToHistory()
        _uiState.update { it.copy(timelineSnapshot = snap) }
    }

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
                        searchActiveRequest(forceRefresh = true, resetResults = true)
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
        val today = LocalDate.now(TransitTime.WARSAW_ZONE)
        if (request.plannedTime.resolveDate(today) != today) return

        val graph = activeDayGraph ?: transitGraphRepository.graph.value
        val nowSec = LocalTime.now(TransitTime.WARSAW_ZONE).toSecondOfDay()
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
                vehicles = if (realtimeRepository.isRealtimeFresh()) realtimeRepository.vehicles.value else emptyList()
            )
        } else {
            revalidated
        }
        val filtered = if (request.plannedTime.isNow) {
            // Новая задержка меняет порядок, но не должна вытеснять соседние рейсы.
            cutoffFiltered.distinctBy { it.id }
        } else applyFinalParetoCleanup(cutoffFiltered)
        if (filtered != currentState.journeys) {
            _uiState.update { it.copy(journeys = filtered, referenceNowSec = nowSec) }
        }
    }

    private fun applyFinalParetoCleanup(
        journeys: List<TransitJourney>,
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        val walkAheadPruned = GeneralizedCostRanker.pruneWalkAheadSameTrip(journeys.distinctBy { it.id }, droppedOut)
        val temporalClean = GeneralizedCostRanker.pruneStrictTemporalDominance(walkAheadPruned, droppedOut)
        val perTripLimited = GeneralizedCostRanker.limitVariantsPerFirstTrip(temporalClean, currentTripSettings, droppedOut = droppedOut)
        val today = LocalDate.now(TransitTime.WARSAW_ZONE)
        return GeneralizedCostRanker.sortChronologically(
            journeys = perTripLimited,
            settings = currentTripSettings,
            todayDate = today,
            delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) }
        )
    }

    private fun buildSearchDiagnostics(
        request: RouteSearchRequest,
        targetDate: LocalDate,
        queryTimeSec: Int,
        settings: TripSettings,
        graph: RaptorSchedule,
        engineTrace: EngineSearchTrace?,
        postDropped: List<DroppedRouteDiagnostic>,
        shownJourneys: List<TransitJourney>
    ): RouteSearchDiagnostics {
        val queryMode = when {
            request.plannedTime.isNow -> "isNow"
            request.plannedTime.mode == TimeQueryMode.ARRIVE_BY -> "arriveBy"
            else -> "plannedTime"
        }
        val rtTs = realtimeRepository.lastUpdatedTimestamp.value
        val rtAgeSec = if (rtTs > 0L) ((System.currentTimeMillis() - rtTs) / 1_000L).coerceAtLeast(0L) else null
        val rtStatusVal = realtimeRepository.status.value
        val rtStatusLabel = when (rtStatusVal) {
            is RealtimeStatus.Live -> "Live"
            is RealtimeStatus.Connecting -> "Connecting"
            is RealtimeStatus.Offline -> "Offline"
        }
        val liveDelaysMap = realtimeRepository.tripDelaysSec
        val liveVehiclesList = realtimeRepository.vehicles.value
        var liveMatchedCount = 0
        val shownDiag = shownJourneys.mapIndexed { idx, j ->
            val firstLeg = j.transitLegs.firstOrNull()
            val stopDelay = firstLeg?.let { realtimeRepository.getDelayForStop(it.tripId, it.boardingStop.stopId) }
            val matchedVeh = firstLeg?.let {
                pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver.findVehicleForLeg(it, liveVehiclesList)
            }
            val coreId = firstLeg?.tripId?.substringAfter('_', "")
            val hasRt = !j.isFutureDay && firstLeg != null && (
                stopDelay != null ||
                    matchedVeh != null ||
                    liveDelaysMap.containsKey(firstLeg.tripId) ||
                    (!coreId.isNullOrEmpty() && liveDelaysMap.containsKey(coreId)) ||
                    firstLeg.delaySeconds != 0
                )
            if (hasRt) liveMatchedCount++
            ShownRouteDiagnostic(
                rank = idx + 1,
                lines = GeneralizedCostRanker.lineChainSignature(j).ifBlank { "WALK" },
                departureSec = j.departureTimeSec,
                arrivalSec = j.arrivalTimeSec,
                transferCount = j.transferCount,
                initialWalkSec = GeneralizedCostRanker.initialWalkSec(j),
                finalWalkSec = GeneralizedCostRanker.finalWalkSec(j),
                generalizedCost = GeneralizedCostRanker.score(j, settings),
                isLiveMatched = hasRt,
                liveDelaySec = stopDelay ?: firstLeg?.delaySeconds
            )
        }
        val mergedDrops = RouteSearchDiagnostics.selectTopDropped(
            (engineTrace?.droppedRoutes.orEmpty()) + postDropped
        )
        return RouteSearchDiagnostics(
            queryMode = queryMode,
            queryTimeSec = queryTimeSec,
            serviceDate = targetDate.toString(),
            dayProfile = RouteSearchDiagnostics.dayProfileFor(targetDate),
            routePreference = settings.routePreference.name,
            maxAccessWalkMinutes = settings.maxAccessWalkMinutes,
            sparseOriginExpanded = engineTrace?.sparseOriginExpanded ?: false,
            originRadiusMeters = engineTrace?.originRadiusMeters ?: 0,
            originWalkLimitSec = engineTrace?.originWalkLimitSec ?: 0,
            sparseEgressExpanded = engineTrace?.sparseEgressExpanded ?: false,
            egressRadiusMeters = engineTrace?.egressRadiusMeters ?: 0,
            egressWalkLimitSec = engineTrace?.egressWalkLimitSec ?: 0,
            originStops = engineTrace?.originStops.orEmpty(),
            egressStops = engineTrace?.egressStops.orEmpty(),
            rawCount = engineTrace?.rawCount ?: shownJourneys.size,
            afterFinalizeCount = engineTrace?.afterFinalizeCount ?: shownJourneys.size,
            afterRankerCount = shownJourneys.size,
            shownRoutes = shownDiag,
            topDroppedRoutes = mergedDrops,
            scheduleGraphHash = java.lang.Long.toHexString(graph.graphVersionHash),
            scheduleServiceDate = graph.serviceDateYyyymmdd.toString(),
            rtStatus = rtStatusLabel,
            rtAgeSec = rtAgeSec,
            liveMatchedRoutesCount = liveMatchedCount
        )
    }

    private fun physicalJourneySignature(journey: TransitJourney, todayDate: LocalDate): String {
        val date = journey.resolveDepartureDate(todayDate)
        val chain = journey.transitLegs.joinToString(">") { leg ->
            "${leg.routeShortName}@${leg.boardingStop.stopId}:${leg.startTimeSec}->${leg.alightingStop.stopId}:${leg.endTimeSec}"
        }
        return "$date|${journey.transitDepartureTimeSec}|$chain"
    }

    fun hasLocationPermission(): Boolean = locationProvider.hasLocationPermission()

    fun checkGpsReadiness(): GpsReadiness = locationProvider.checkGpsReadiness()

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
                    isLoading = it.journeys.isEmpty(),
                    isRefreshingInBackground = it.journeys.isNotEmpty(),
                    isLoadingEarlier = false,
                    isLoadingLater = false,
                    error = null
                )
            }
            var originLat = cachedOriginLat
            var originLon = cachedOriginLon
            if (!hasResolvedGpsOrigin) {
                locationProvider.getLastKnownLocationSync()?.let { syncLoc ->
                    originLat = syncLoc.latitude
                    originLon = syncLoc.longitude
                    cachedOriginLat = originLat
                    cachedOriginLon = originLon
                    hasResolvedGpsOrigin = true
                }
            }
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
                        _uiState.update { it.copy(isLoading = false, isRefreshingInBackground = false) }
                        return@launch
                    }
                }
            }
            val nearbyStops = suspendRunCatching { transitGraphRepository.getAllStopGroups() }.getOrDefault(emptyList())
            val resolvedOrigin = reverseGeocoder.reverseGeocode(
                lat = originLat,
                lon = originLon,
                nearbyStops = nearbyStops
            )
            val swapped = currentReq.copy(
                from = currentReq.to,
                to = RouteEndpoint.Address(resolvedOrigin)
            )
            transitGraphRepository.setActiveSearchRequest(swapped)
            searchActiveRequest(forceRefresh = true)
        }
    }

    fun refreshByUser() {
        if (activeRequest == null) return
        transitGraphRepository.recordUserSearch()
        searchActiveRequest(forceRefresh = true)
    }

    fun searchActiveRequest(forceRefresh: Boolean = false, resetResults: Boolean = false) {
        val request = transitGraphRepository.activeSearchRequest.value ?: activeRequest ?: return
        val isSameActiveRequest = !resetResults && activeRequest == request
        activeRequest = request
        if (forceRefresh) {
            userLoadedEarlier = false
        }
        _uiState.update {
            it.copy(
                hasLoadedEarlier = userLoadedEarlier,
                isNowMode = request.plannedTime.isNow
            )
        }

        searchJob?.cancel()
        earlierJob?.cancel()
        laterJob?.cancel()
        osrmRefineJob?.cancel()
        // Профилировщик критического пути: стартует синхронно при вызове (до диспатча корутины)
        val timeline = RouteTimeline(requestId = ++searchGeneration)
        currentTimeline = timeline
        RouteTimeline.latest.set(timeline)
        val generation = searchGeneration
        searchJob = viewModelScope.launch {
            val nowSec = LocalTime.now(TransitTime.WARSAW_ZONE).toSecondOfDay()
            val settings = preferencesRepository.getAppSettings().tripSettings
            currentTripSettings = settings
            val querySummary = "${request.from?.displayName ?: "GPS"} → ${request.to.displayName}"
            timeline.setMetadata(
                querySummary = querySummary,
                cacheStatus = RouteCacheStatus.MISS,
                activeFiltersCount = settings.activeFiltersCount
            )
            val tPrepStartNs = System.nanoTime()

            val today = LocalDate.now(TransitTime.WARSAW_ZONE)
            val planned = request.plannedTime
            val targetDate = planned.resolveDate(today)
            val initialDayOffset = ChronoUnit.DAYS.between(today, targetDate).toInt().coerceAtLeast(0)
            val queryTimeSec = planned.timeSec ?: if (initialDayOffset == 0) {
                (nowSec - RoutingConfig.NOW_MODE_LOOKBACK_SEC)
                    .coerceAtLeast(0)
            } else {
                8 * 3600
            }
            val currentRtTs = realtimeRepository.lastUpdatedTimestamp.value
            val isLiveQuery = initialDayOffset == 0 && (planned.isNow || currentRtTs > 0L)
            val nowEpochMs = System.currentTimeMillis()

            // Для GPS-старта мгновенно подхватываем кэшированные координаты из LocationProvider,
            // чтобы при пересоздании ViewModel (после «Назад» → повторный выбор плитки) ключ кэша совпал за 0 мс.
            var gpsFromSyncCache = false
            if (request.from == null) {
                locationProvider.getLastKnownLocationSync()?.let { syncGps ->
                    cachedOriginLat = syncGps.latitude
                    cachedOriginLon = syncGps.longitude
                    hasResolvedGpsOrigin = true
                    gpsFromSyncCache = true
                }
            }

            // 1. Сессионный In-Memory LRU-кэш (0 мс при Fresh < 2 мин; Stale-While-Revalidate без спиннера при >= 2 мин)
            val activeGraphForCache = if (initialDayOffset == 0 && planned.timeSec == null) {
                transitGraphRepository.graph.value
            } else {
                activeDayGraph?.takeIf {
                    it.serviceDateYyyymmdd == pl.poznan.pyrtransit.data.gtfs.ServiceCalendarResolver.toYyyymmdd(targetDate)
                }
            }
            val cacheOriginLat = request.from?.latitude ?: cachedOriginLat
            val cacheOriginLon = request.from?.longitude ?: cachedOriginLon
            val sessionLookup = activeGraphForCache?.let { g ->
                val key = RouteCacheKey.from(
                    request = request,
                    originLat = cacheOriginLat,
                    originLon = cacheOriginLon,
                    targetDate = targetDate,
                    queryTimeSec = queryTimeSec,
                    tripSettings = settings,
                    gtfsGraphVersionHash = g.graphVersionHash
                )
                transitGraphRepository.routeCache.lookupSession(
                    key = key,
                    nowEpochMs = nowEpochMs,
                    isNowMode = planned.isNow,
                    forceRefresh = forceRefresh
                )
            } ?: SessionCacheLookup.Miss

            suspend fun prepareCachedJourneys(cached: CachedRouteResults): List<TransitJourney> {
                val filtered = if (request.plannedTime.isNow) {
                    GeneralizedCostRanker.filterDepartedInNowMode(
                        journeys = cached.journeys,
                        nowSec = nowSec,
                        delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                        vehicles = realtimeRepository.vehicles.value
                    )
                } else {
                    cached.journeys
                }
                if (filtered.isEmpty()) return emptyList()
                val dayGraph = if (cached.loadedDayOffset == 0) {
                    transitGraphRepository.graph.value ?: transitGraphRepository.ensureLoadedForToday()
                } else {
                    transitGraphRepository.buildGraphForDate(today.plusDays(cached.loadedDayOffset.toLong()))
                }
                val realtimeValidated = filtered.mapNotNull { j ->
                    if (j.isFutureDay) {
                        j
                    } else {
                        RealTimeTransferValidator.validateOrRebook(
                            journey = j,
                            data = dayGraph,
                            delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                            tripSettings = settings,
                            referenceNowSec = nowSec
                        )
                    }
                }
                return if (planned.isNow) realtimeValidated else applyFinalParetoCleanup(realtimeValidated)
            }

            fun withVisibleCards(incoming: List<TransitJourney>): List<TransitJourney> {
                if (!planned.isNow) return incoming
                val visible = _uiState.value.journeys
                val combined = mergeWaitingJourneys(visible, incoming, today)
                return GeneralizedCostRanker.filterDepartedInNowMode(
                    journeys = combined,
                    nowSec = LocalTime.now(TransitTime.WARSAW_ZONE).toSecondOfDay(),
                    maxPastSec = 0,
                    delayLookup = { trip, stop -> realtimeRepository.getDelayForStop(trip, stop) },
                    vehicles = if (realtimeRepository.isRealtimeFresh()) realtimeRepository.vehicles.value else emptyList()
                )
            }

            var hasVisibleCardsForSwr = false
            when (sessionLookup) {
                is SessionCacheLookup.Fresh -> {
                    val cached = sessionLookup.results
                    val finalCached = prepareCachedJourneys(cached)
                        .let { if (isSameActiveRequest) withVisibleCards(it) else it }
                    if (finalCached.isNotEmpty()) {
                        cachedOriginLat = cached.originLat
                        cachedOriginLon = cached.originLon
                        if (request.from == null) hasResolvedGpsOrigin = true
                        loadedDayOffset = cached.loadedDayOffset
                        maxDayOffset = cached.maxDayOffset
                        lastSearchTargetDate = targetDate
                        lastSearchQueryTimeSec = queryTimeSec
                        lastSearchContainsRealtime = cached.containsRealtimeData
                        activeDayGraph = if (loadedDayOffset == 0) {
                            transitGraphRepository.graph.value ?: transitGraphRepository.ensureLoadedForToday()
                        } else {
                            transitGraphRepository.buildGraphForDate(today.plusDays(loadedDayOffset.toLong()))
                        }
                        timeline.setMetadata(
                            querySummary = querySummary,
                            cacheStatus = RouteCacheStatus.HIT,
                            activeFiltersCount = settings.activeFiltersCount
                        )
                        timeline.recordPrepDurationMs((System.nanoTime() - tPrepStartNs) / 1_000_000L)
                        timeline.recordRoutesCount(finalCached.size)
                        timeline.mark(RouteStage.FIRST_ROUTES_EMITTED, "(cache fresh)")
                        val freshSnap = timeline.publishToHistory()
                        _uiState.update {
                            it.copy(
                                fromStopName = request.from?.displayName,
                                viaStopName = request.via?.displayName,
                                targetStopName = request.to.displayName,
                                isLoading = false,
                                isRefreshingInBackground = false,
                                isLoadingEarlier = false,
                                isLoadingLater = false,
                                noMoreEarlier = cached.noMoreEarlier,
                                noMoreLater = cached.noMoreLater,
                                referenceNowSec = nowSec,
                                journeys = finalCached,
                                searchDurationMs = 0L,
                                error = null,
                                hasActiveFilters = settings.hasActiveFilters,
                                timelineSnapshot = freshSnap
                            )
                        }
                        if (initialDayOffset == 0 && (currentRtTs == 0L || (nowEpochMs - currentRtTs) > REALTIME_BG_REFRESH_MIN_AGE_MS)) {
                            if (realtimeBgRefreshJob?.isActive != true) {
                                realtimeBgRefreshJob = viewModelScope.launch {
                                    val tRt0 = System.nanoTime()
                                    suspendRunCatching { realtimeRepository.refreshOnce() }
                                    timeline.recordGtfsRtDurationMs((System.nanoTime() - tRt0) / 1_000_000L)
                                    timeline.mark(RouteStage.GTFS_RT_REFRESH_FINISHED)
                                    val updatedSnap = timeline.publishToHistory()
                                    if (generation == searchGeneration) {
                                        _uiState.update { it.copy(timelineSnapshot = updatedSnap) }
                                    }
                                }
                            }
                        }
                        return@launch
                    }
                }
                is SessionCacheLookup.Stale -> {
                    // Stale-While-Revalidate: мгновенно показываем кэшированные карточки без спиннера,
                    // параллельно ниже пересчитываем актуальные рейсы на текущее время.
                    val cached = sessionLookup.results
                    val staleCards = prepareCachedJourneys(cached)
                        .let { if (isSameActiveRequest) withVisibleCards(it) else it }
                    if (staleCards.isNotEmpty()) {
                        hasVisibleCardsForSwr = true
                        timeline.setMetadata(
                            querySummary = querySummary,
                            cacheStatus = RouteCacheStatus.STALE_REFRESH,
                            activeFiltersCount = settings.activeFiltersCount
                        )
                        timeline.recordRoutesCount(staleCards.size)
                        timeline.mark(RouteStage.FIRST_ROUTES_EMITTED, "(cache stale, revalidating)")
                        val staleSnap = timeline.publishToHistory()
                        _uiState.update {
                            it.copy(
                                fromStopName = request.from?.displayName,
                                viaStopName = request.via?.displayName,
                                targetStopName = request.to.displayName,
                                isLoading = false,
                                isRefreshingInBackground = true,
                                isLoadingEarlier = false,
                                isLoadingLater = false,
                                noMoreEarlier = cached.noMoreEarlier,
                                noMoreLater = cached.noMoreLater,
                                referenceNowSec = nowSec,
                                journeys = staleCards,
                                searchDurationMs = cached.searchDurationMs,
                                error = null,
                                hasActiveFilters = settings.hasActiveFilters,
                                timelineSnapshot = staleSnap
                            )
                        }
                    }
                }
                SessionCacheLookup.Miss -> {
                    // Защита от сброса текущего списка в пустой Loading при перерисовке/ручном обновлении
                    if (isSameActiveRequest && _uiState.value.journeys.isNotEmpty()) {
                        hasVisibleCardsForSwr = true
                        _uiState.update {
                            it.copy(
                                fromStopName = request.from?.displayName,
                                viaStopName = request.via?.displayName,
                                targetStopName = request.to.displayName,
                                isLoading = false,
                                isRefreshingInBackground = true,
                                isLoadingEarlier = false,
                                isLoadingLater = false,
                                referenceNowSec = nowSec,
                                error = null,
                                hasActiveFilters = settings.hasActiveFilters
                            )
                        }
                    }
                }
            }

            if (!hasVisibleCardsForSwr) {
                _uiState.update {
                    it.copy(
                        fromStopName = request.from?.displayName,
                        viaStopName = request.via?.displayName,
                        targetStopName = request.to.displayName,
                        isLoading = true,
                        isRefreshingInBackground = false,
                        isLoadingEarlier = false,
                        isLoadingLater = false,
                        noMoreEarlier = false,
                        noMoreLater = false,
                        referenceNowSec = nowSec,
                        error = null,
                        hasActiveFilters = settings.hasActiveFilters
                    )
                }
            }

            lastSearchTargetDate = targetDate
            lastSearchQueryTimeSec = queryTimeSec
            lastSearchContainsRealtime = isLiveQuery

            val graph = if (initialDayOffset == 0 && planned.timeSec == null) {
                transitGraphRepository.ensureLoadedForToday()
            } else {
                transitGraphRepository.buildGraphForDate(targetDate, timeOfDaySec = queryTimeSec)
            }
            timeline.mark(RouteStage.GRAPH_READY)
            loadedDayOffset = initialDayOffset
            maxDayOffset = initialDayOffset + 2
            activeDayGraph = graph
            if (graph == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshingInBackground = false,
                        journeys = emptyList(),
                        error = RouteSearchError.SCHEDULE_NOT_LOADED
                    )
                }
                return@launch
            }

            when (val from = request.from) {
                null -> {
                    // Local-first: если координаты GPS уже известны (кэш LocationProvider / прошлый поиск),
                    // НЕ ждём новый fix (до ~1.9 с) — берём известную позицию, а уточнение делаем в фоне.
                    val knownGps = gpsFromSyncCache && (cachedOriginLat != 0.0 || cachedOriginLon != 0.0)
                    if (knownGps) {
                        val usedLat = cachedOriginLat
                        val usedLon = cachedOriginLon
                        viewModelScope.launch {
                            val fresh = (suspendRunCatching { locationProvider.getStrictCurrentLocation() }.getOrNull()
                                as? StrictLocationResult.Success)?.location ?: return@launch
                            val movedM = GeoUtils.haversineMeters(usedLat, usedLon, fresh.latitude, fresh.longitude)
                            if (movedM > GPS_REFINE_RESEARCH_METERS && generation == searchGeneration) {
                                cachedOriginLat = fresh.latitude
                                cachedOriginLon = fresh.longitude
                                searchActiveRequest(forceRefresh = true)
                            }
                        }
                    } else when (val locRes = locationProvider.getStrictCurrentLocation()) {
                        is StrictLocationResult.Success -> {
                            cachedOriginLat = locRes.location.latitude
                            cachedOriginLon = locRes.location.longitude
                            hasResolvedGpsOrigin = true
                        }
                        StrictLocationResult.PermissionMissing -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    isRefreshingInBackground = false,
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
                                    isRefreshingInBackground = false,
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
                                    isRefreshingInBackground = false,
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

            val rtFreshForInstantSearch = currentRtTs > 0L && (nowEpochMs - currentRtTs) <= REALTIME_CACHE_MAX_AGE_MS
            val activeDelays = if (initialDayOffset == 0 && rtFreshForInstantSearch) {
                realtimeRepository.tripDelaysSec
            } else {
                emptyMap()
            }

            // Неблокирующее фоновое обновление GTFS-RT: никогда не задерживает первичный рендер RAPTOR
            if (initialDayOffset == 0 && (currentRtTs == 0L || (nowEpochMs - currentRtTs) > REALTIME_BG_REFRESH_MIN_AGE_MS)) {
                if (realtimeBgRefreshJob?.isActive != true) {
                    realtimeBgRefreshJob = viewModelScope.launch {
                        val tRt0 = System.nanoTime()
                        suspendRunCatching { realtimeRepository.refreshOnce() }
                        timeline.recordGtfsRtDurationMs((System.nanoTime() - tRt0) / 1_000_000L)
                        timeline.mark(RouteStage.GTFS_RT_REFRESH_FINISHED)
                        val updatedSnap = timeline.publishToHistory()
                        if (generation == searchGeneration) {
                            _uiState.update { it.copy(timelineSnapshot = updatedSnap) }
                        }
                    }
                }
            }

            timeline.mark(RouteStage.COORDINATES_RESOLVED)
            timeline.recordPrepDurationMs((System.nanoTime() - tPrepStartNs) / 1_000_000L)

            // Общая локальная постобработка (пешие участки без сети -> RT-валидация -> фильтр «сейчас» -> Pareto).
            // Используется и для быстрой «первой отрисовки», и для полного результата — бизнес-логика не дублируется.
            suspend fun postProcess(
                input: List<TransitJourney>,
                droppedOut: MutableList<DroppedRouteDiagnostic>? = null
            ): List<TransitJourney> {
                var r = reconcileJourneysWithPedestrianRouter(
                    journeys = input,
                    settings = settings,
                    referenceTimeSec = queryTimeSec,
                    allowOnlineFallback = false
                )
                if (initialDayOffset == 0 && activeDelays.isNotEmpty()) {
                    val currentGraph = activeDayGraph
                    r = r.mapNotNull { j ->
                        if (j.isFutureDay) {
                            j
                        } else {
                            val validated = RealTimeTransferValidator.validateOrRebook(
                                journey = j,
                                data = currentGraph,
                                delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                                tripSettings = settings,
                                referenceNowSec = nowSec
                            )
                            if (validated == null) {
                                droppedOut?.add(
                                    GeneralizedCostRanker.toDroppedDiagnostic(j, DropReason.TRANSFER_BUFFER, "rt_rebook")
                                )
                            }
                            validated
                        }
                    }
                }
                if (planned.isNow) {
                    r = GeneralizedCostRanker.filterDepartedInNowMode(
                        journeys = r,
                        nowSec = nowSec,
                        delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                        vehicles = realtimeRepository.vehicles.value,
                        droppedOut = droppedOut
                    )
                }
                val cleaned = applyFinalParetoCleanup(r, droppedOut)
                return if (request.via == null) GeneralizedCostRanker.pruneWastefulTransfers(cleaned, settings)
                    else cleaned
            }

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

            // Быстрая первая отрисовка: пока на экране нет карточек, сначала считаем «дешёвый» Pass 1
            // (2 среза без Stage 2, при необходимости — 1-пробный фоллбэк на расширенный пеший радиус или завтрашнее утро)
            // и немедленно отдаём карточки в UI; полный поиск догрузит остальные варианты в фоне без спиннера.
            val firstPaintEligible = !hasVisibleCardsForSwr &&
                viaEndpoint == null &&
                !(planned.mode == TimeQueryMode.ARRIVE_BY && planned.timeSec != null) &&
                !(planned.mode == TimeQueryMode.DEPART_AT && RaptorBinaryStore.isNightWindowSec(queryTimeSec))
            var pass1UsedRelaxed15 = false
            var pass1UsedExtendedWalk = false
            if (firstPaintEligible) {
                timeline.mark(RouteStage.RAPTOR_STARTED, "(first paint, limit=$FIRST_PAINT_LIMIT)")
                val tPass1Ns = System.nanoTime()
                var quickRaw = withContext(Dispatchers.Default) {
                    raptorEngine.searchUpcomingJourneys(
                        data = graph,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        departureTimeSec = queryTimeSec,
                        tripDelays = activeDelays,
                        tripSettings = settings,
                        limit = FIRST_PAINT_LIMIT,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName,
                        fastFirstPass = true
                    ).map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
                }
                if (quickRaw.isEmpty() && directDistMeters > WALK_ONLY_THRESHOLD_METERS) {
                    val hasTighterWalk = settings.maxAccessWalkMinutes < RoutingConfig.ACCESS_WALK_LIMIT_15_MIN
                    if (hasTighterWalk) {
                        val relaxed15 = settings.copy(
                            maxAccessWalkMinutes = RoutingConfig.ACCESS_WALK_LIMIT_15_MIN,
                            maxOriginWalkMeters = RoutingConfig.DAY_MAX_WALK_METERS.toInt()
                        )
                        val relaxedRaw = withContext(Dispatchers.Default) {
                            raptorEngine.searchUpcomingJourneys(
                                data = graph,
                                originStopId = originStopId,
                                originLat = cachedOriginLat,
                                originLon = cachedOriginLon,
                                targetStopId = targetStopId,
                                departureTimeSec = queryTimeSec,
                                tripDelays = activeDelays,
                                tripSettings = relaxed15,
                                limit = FIRST_PAINT_LIMIT,
                                originName = originName,
                                targetLat = targetLat,
                                targetLon = targetLon,
                                targetName = targetDisplayName,
                                fastFirstPass = true,
                                maxRangeProbesOverride = 1
                            ).map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
                        }
                        if (relaxedRaw.isNotEmpty()) {
                            quickRaw = relaxedRaw
                            pass1UsedRelaxed15 = true
                        }
                    }
                    if (quickRaw.isEmpty() && !RoutingConfig.isNightWalkWindowSec(queryTimeSec)) {
                        val extendedRaw = withContext(Dispatchers.Default) {
                            raptorEngine.searchUpcomingJourneys(
                                data = graph,
                                originStopId = originStopId,
                                originLat = cachedOriginLat,
                                originLon = cachedOriginLon,
                                targetStopId = targetStopId,
                                departureTimeSec = queryTimeSec,
                                tripDelays = activeDelays,
                                tripSettings = settings,
                                limit = FIRST_PAINT_LIMIT,
                                originName = originName,
                                targetLat = targetLat,
                                targetLon = targetLon,
                                targetName = targetDisplayName,
                                allowExtendedAccessWalkFallback = true,
                                fastFirstPass = true,
                                maxRangeProbesOverride = 1
                            ).map { shiftJourneyByDays(it, initialDayOffset, targetDate) }
                        }
                        if (extendedRaw.isNotEmpty()) {
                            quickRaw = extendedRaw
                            pass1UsedExtendedWalk = true
                        }
                    }
                }
                if (quickRaw.isEmpty() && tomorrowGraphForMidnight != null) {
                    val tomorrowQuick = withContext(Dispatchers.Default) {
                        raptorEngine.searchUpcomingJourneys(
                            data = tomorrowGraphForMidnight,
                            originStopId = originStopId,
                            originLat = cachedOriginLat,
                            originLon = cachedOriginLon,
                            targetStopId = targetStopId,
                            departureTimeSec = 0,
                            tripDelays = emptyMap(),
                            tripSettings = settings,
                            limit = FIRST_PAINT_LIMIT,
                            originName = originName,
                            targetLat = targetLat,
                            targetLon = targetLon,
                            targetName = targetDisplayName,
                            fastFirstPass = true,
                            maxRangeProbesOverride = 1
                        ).map { shiftJourneyByDays(it, initialDayOffset + 1, targetDate.plusDays(1)) }
                    }
                    if (tomorrowQuick.isNotEmpty()) {
                        quickRaw = tomorrowQuick
                    }
                }
                val pass1EngineTrace = raptorEngine.lastSearchTrace
                timeline.recordPass1DurationMs((System.nanoTime() - tPass1Ns) / 1_000_000L)
                timeline.mark(RouteStage.RAPTOR_FINISHED, "(first paint, ${quickRaw.size} routes)")
                val tPost1Ns = System.nanoTime()
                val pass1PostDrops = ArrayList<DroppedRouteDiagnostic>(8)
                val quick = postProcess(quickRaw, pass1PostDrops)
                timeline.recordPostDurationMs((System.nanoTime() - tPost1Ns) / 1_000_000L)
                timeline.mark(RouteStage.WALK_RECONCILED)
                if (quick.isNotEmpty() && generation == searchGeneration) {
                    hasVisibleCardsForSwr = true
                    timeline.recordRoutesCount(quick.size)
                    timeline.setSearchDiagnostics(
                        buildSearchDiagnostics(
                            request = request,
                            targetDate = targetDate,
                            queryTimeSec = queryTimeSec,
                            settings = settings,
                            graph = graph,
                            engineTrace = pass1EngineTrace,
                            postDropped = pass1PostDrops,
                            shownJourneys = quick
                        )
                    )
                    timeline.mark(RouteStage.FIRST_ROUTES_EMITTED, "(first paint)")
                    val pass1Snap = timeline.publishToHistory()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshingInBackground = true,
                            journeys = quick,
                            searchDurationMs = quick.firstOrNull()?.searchDurationMs ?: 0L,
                            error = null,
                            timelineSnapshot = pass1Snap
                        )
                    }
                    // Уступаем Main-потоку, чтобы Compose немедленно отрисовал первый кадр с карточками
                    // до запуска тяжёлого Full-поиска в фоне.
                    kotlinx.coroutines.yield()
                }
            }

            val tFullStartNs = System.nanoTime()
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
                    val effectiveFullSettings = if (pass1UsedRelaxed15) {
                        settings.copy(
                            maxAccessWalkMinutes = RoutingConfig.ACCESS_WALK_LIMIT_15_MIN,
                            maxOriginWalkMeters = RoutingConfig.DAY_MAX_WALK_METERS.toInt()
                        )
                    } else {
                        settings
                    }
                    raptorEngine.searchUpcomingJourneys(
                        data = graph,
                        originStopId = originStopId,
                        originLat = cachedOriginLat,
                        originLon = cachedOriginLon,
                        targetStopId = targetStopId,
                        departureTimeSec = queryTimeSec,
                        tripDelays = activeDelays,
                        tripSettings = effectiveFullSettings,
                        limit = INITIAL_RESULTS_LIMIT,
                        originName = originName,
                        targetLat = targetLat,
                        targetLon = targetLon,
                        targetName = targetDisplayName,
                        allowExtendedAccessWalkFallback = pass1UsedExtendedWalk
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
                val hasTighterWalkLimit = settings.maxAccessWalkMinutes < RoutingConfig.ACCESS_WALK_LIMIT_15_MIN
                if (hasTighterWalkLimit) {
                    val relaxed15Settings = settings.copy(
                        maxAccessWalkMinutes = RoutingConfig.ACCESS_WALK_LIMIT_15_MIN,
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

            // Этап 0 (0 мс сети): мгновенный локальный расчёт пеших участков (кэш / офлайн OSM A* / haversine * 1.25),
            // RT-валидация, фильтр «сейчас» и Pareto — в общем postProcess
            val fullEngineTrace = raptorEngine.lastSearchTrace
            timeline.recordFullDurationMs((System.nanoTime() - tFullStartNs) / 1_000_000L)
            timeline.mark(RouteStage.RAPTOR_FINISHED, "(full, ${results.size} routes)")
            val tPostFullNs = System.nanoTime()
            val fullPostDrops = ArrayList<DroppedRouteDiagnostic>(8)
            results = postProcess(results, fullPostDrops)
            timeline.recordPostDurationMs((System.nanoTime() - tPostFullNs) / 1_000_000L)
            timeline.mark(RouteStage.WALK_RECONCILED)
            if (generation != searchGeneration) return@launch

            // Ночной режим (22:00–05:00): при дистанции <= 2.5 км и отсутствии ночного транспорта разрешаем чисто пеший маршрут
            val isNightWindow = RoutingConfig.isNightWalkWindowSec(queryTimeSec)
            val compareWalk = planned.mode == TimeQueryMode.DEPART_AT &&
                results.firstOrNull()?.let { GeneralizedCostRanker.hasCostlyTransfer(it) } == true
            if ((results.isEmpty() || compareWalk) &&
                viaEndpoint == null &&
                directDistMeters <= RoutingConfig.NIGHT_WALK_ONLY_MAX_METERS &&
                isNightWindow
            ) {
                val directRoute = pedestrianRouter.routeFastSync(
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
                val walk = shiftJourneyByDays(walkJourney, initialDayOffset, targetDate)
                if (results.isEmpty()) {
                    results = listOf(walk)
                } else if (directRoute.isFromRoadGraph &&
                    walkDur <= settings.effectiveAccessWalkDurationLimitSec(isNightWindow) &&
                    walk.arrivalTimeSec <= results.first().arrivalTimeSec) {
                    // Keep the transit option for passengers who cannot walk the whole way.
                    results = listOf(walk) + results
                }
            }

            if (hasVisibleCardsForSwr && planned.isNow) {
                results = withVisibleCards(results)
            }
            val durationMs = results.firstOrNull()?.searchDurationMs ?: 0L
            val isTooClose = results.isEmpty() && directDistMeters <= WALK_ONLY_THRESHOLD_METERS
            val (walkMetersEst, walkMinsEst) = if (isTooClose) {
                val directRoute = pedestrianRouter.routeFastSync(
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
            val firstEmit = !hasVisibleCardsForSwr
            timeline.recordRoutesCount(results.size)
            timeline.setSearchDiagnostics(
                buildSearchDiagnostics(
                    request = request,
                    targetDate = targetDate,
                    queryTimeSec = queryTimeSec,
                    settings = settings,
                    graph = activeDayGraph ?: graph,
                    engineTrace = fullEngineTrace,
                    postDropped = fullPostDrops,
                    shownJourneys = results
                )
            )
            timeline.mark(
                if (firstEmit) RouteStage.FIRST_ROUTES_EMITTED else RouteStage.FULL_RESULTS_EMITTED,
                "(full, ${results.size} routes)"
            )
            if (results.isNotEmpty()) {
                timeline.mark(RouteStage.FULL_RESULTS_EMITTED)
            }
            val fullSnap = timeline.publishToHistory()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshingInBackground = false,
                    journeys = results,
                    searchDurationMs = durationMs,
                    error = when {
                        results.isNotEmpty() -> null
                        isTooClose -> RouteSearchError.TOO_CLOSE_WALK
                        else -> RouteSearchError.NO_ROUTES_FOUND
                    },
                    directWalkDistanceMeters = walkMetersEst,
                    directWalkMinutes = walkMinsEst,
                    timelineSnapshot = fullSnap
                )
            }
            if (results.isNotEmpty()) {
                persistCache(request, settings, results, durationMs, nowSec, noMoreEarlier = false, noMoreLater = false)
                // Этап 1 (фоново, без спиннера, таймаут 2000 мс): уточняем пешие подходы через OSRM
                launchBackgroundOsrmRefinement(
                    request = request,
                    settings = settings,
                    referenceTimeSec = queryTimeSec
                )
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
        userLoadedEarlier = true
        _uiState.update { it.copy(isLoadingEarlier = true, hasLoadedEarlier = true) }

        earlierJob?.cancel()
        earlierJob = viewModelScope.launch {
            val today = LocalDate.now(TransitTime.WARSAW_ZONE)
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
            earlier = reconcileJourneysWithPedestrianRouter(
                journeys = earlier,
                settings = currentTripSettings,
                referenceTimeSec = current.referenceNowSec,
                allowOnlineFallback = false
            )

            _uiState.update { state ->
                val existingSigs = state.journeys.mapTo(HashSet(state.journeys.size * 2)) {
                    physicalJourneySignature(it, today)
                }
                val newEarlier = earlier.filter { physicalJourneySignature(it, today) !in existingSigs }
                val merged = (applyFinalParetoCleanup(newEarlier) + state.journeys).distinctBy { it.id }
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
            if (earlier.isNotEmpty()) {
                launchBackgroundOsrmRefinement(
                    request = request,
                    settings = currentTripSettings,
                    referenceTimeSec = current.referenceNowSec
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
            val warsawZone = TransitTime.WARSAW_ZONE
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
            later = reconcileJourneysWithPedestrianRouter(
                journeys = later,
                settings = currentTripSettings,
                referenceTimeSec = current.referenceNowSec,
                allowOnlineFallback = false
            )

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
            if (later.isNotEmpty()) {
                launchBackgroundOsrmRefinement(
                    request = request,
                    settings = currentTripSettings,
                    referenceTimeSec = current.referenceNowSec
                )
            }
        }
    }

    /**
     * Фоновое неблокирующее уточнение пеших подходов через OSRM (строгий таймаут 2000 мс):
     * - выполняется только для пар координат, не покрытых офлайн-графом `pedestrian_graph.bin` или кэшем;
     * - никогда не показывает спиннер повторно и плавно обновляет карточки на экране.
     */
    private fun launchBackgroundOsrmRefinement(
        request: RouteSearchRequest,
        settings: TripSettings,
        referenceTimeSec: Int
    ) {
        val currentJourneys = _uiState.value.journeys
        if (currentJourneys.isEmpty()) return
        if (!OfflineFirstRouteSearchPipeline.needsOnlineWalkRefinement(currentJourneys, pedestrianRouter, settings)) {
            return
        }

        osrmRefineJob?.cancel()
        val refineGeneration = searchGeneration
        val refineTimeline = currentTimeline
        osrmRefineJob = viewModelScope.launch {
            val tOsrm0 = System.nanoTime()
            val refined = withTimeoutOrNull(OSRM_BACKGROUND_TIMEOUT_MS) {
                reconcileJourneysWithPedestrianRouter(
                    journeys = currentJourneys,
                    settings = settings,
                    referenceTimeSec = referenceTimeSec,
                    allowOnlineFallback = true
                )
            }
            refineTimeline?.recordOsrmDurationMs((System.nanoTime() - tOsrm0) / 1_000_000L)
            refineTimeline?.mark(
                RouteStage.OSRM_REFINEMENT_FINISHED,
                if (refined == null) "(timeout, local estimate kept)" else ""
            )
            val osrmSnap = refineTimeline?.publishToHistory()
            if (osrmSnap != null && refineGeneration == searchGeneration) {
                _uiState.update { it.copy(timelineSnapshot = osrmSnap) }
            }
            if (refined == null) return@launch

            // Защита от гонок: старый фоновый ответ не перезаписывает более новый поиск
            if (activeRequest != request || refineGeneration != searchGeneration || _uiState.value.isLoading) return@launch
            val refinedById = refined.associateBy { it.id }
            var anyUpdated = false
            _uiState.update { state ->
                val merged = state.journeys.map { existing ->
                    val updated = refinedById[existing.id]
                    if (updated != null && updated != existing) {
                        anyUpdated = true
                        updated
                    } else {
                        existing
                    }
                }
                if (!anyUpdated) {
                    state
                } else {
                    persistCache(
                        request = request,
                        settings = settings,
                        journeys = merged,
                        searchDurationMs = state.searchDurationMs,
                        referenceNowSec = state.referenceNowSec,
                        noMoreEarlier = state.noMoreEarlier,
                        noMoreLater = state.noMoreLater
                    )
                    state.copy(journeys = merged)
                }
            }
        }
    }

    /**
     * Единый источник истины для всех пеших участков: прогоняет каждый `WalkLeg` через
     * [OfflineFirstRouteSearchPipeline.reconcileWalkLegs] (офлайн OSM A* / общий кэш,
     * либо фоново OSRM при [allowOnlineFallback] = true).
     */
    private suspend fun reconcileJourneysWithPedestrianRouter(
        journeys: List<TransitJourney>,
        settings: TripSettings,
        referenceTimeSec: Int,
        allowOnlineFallback: Boolean = false
    ): List<TransitJourney> = OfflineFirstRouteSearchPipeline.reconcileWalkLegs(
        journeys = journeys,
        pedestrianRouter = pedestrianRouter,
        settings = settings,
        referenceTimeSec = referenceTimeSec,
        allowOnlineFallback = allowOnlineFallback
    )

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
            val today = LocalDate.now(TransitTime.WARSAW_ZONE)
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
        private const val LATER_RESULTS_LIMIT = 8
        private const val WALK_ONLY_THRESHOLD_METERS = 700.0
        const val REALTIME_CACHE_MAX_AGE_MS = 180_000L
        const val REALTIME_BG_REFRESH_MIN_AGE_MS = 20_000L
        const val OSRM_BACKGROUND_TIMEOUT_MS = 2_000L
        /** Если свежий GPS-fix ушёл дальше этого от кэшированного — фоново пересчитываем (без очистки списка). */
        const val GPS_REFINE_RESEARCH_METERS = 150.0
        /** Лимит «первой отрисовки»: меньше зондов Range-RAPTOR (10 вместо 18) и меньший stage-2 таргет. */
        const val FIRST_PAINT_LIMIT = 4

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
            zoneId: ZoneId = TransitTime.WARSAW_ZONE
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

        internal fun mergeWaitingJourneys(
            visible: List<TransitJourney>,
            incoming: List<TransitJourney>,
            today: LocalDate
        ): List<TransitJourney> {
            // Задержка меняет времена и id, но не рейс и остановки посадки/высадки.
            val ids = HashSet<String>()
            val trips = HashSet<String>()
            return (incoming + visible.filter { it.transitLegs.isNotEmpty() }).filter { journey ->
                val key = journey.transitLegs.joinToString("|", prefix = "${journey.resolveDepartureDate(today)}|") {
                    "${it.tripId}@${it.boardingStop.stopId}>${it.alightingStop.stopId}"
                }
                ids.add(journey.id) && trips.add(key)
            }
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
