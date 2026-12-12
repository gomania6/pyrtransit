package pl.poznan.pyrtransit.ui.details

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.VehicleTelemetry
import pl.poznan.pyrtransit.domain.routing.RaptorData
import pl.poznan.pyrtransit.domain.routing.ShapeSlicer
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.domain.routing.TransitLegInsight
import pl.poznan.pyrtransit.domain.sales.JourneySalesPointHint
import pl.poznan.pyrtransit.domain.sales.SalesPointFinder
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot
import java.io.File

/**
 * Адаптивная высококонтрастная палитра сегментов маршрута PyrTransit:
 * - Тёмная тема: изумрудно-мятный (#34D399), тёплый янтарный (#FBBF24), небесно-голубой (#38BDF8)
 * - Светлая тема: глубокий зелёный (#15803D), тёмно-янтарный (#D97706), насыщенный синий (#0284C7)
 */
object RouteLegColors {
    const val NIGHT_BUS_HEX = "#EAEFF5"
    const val RAIL_LIGHT_HEX = "#DC2626"
    const val RAIL_DARK_HEX = "#F87171"

    val LIGHT_HEX_PALETTE = listOf(
        "#15803D", // 1-й сегмент: глубокий зелёный
        "#D97706", // 2-й сегмент: тёмно-янтарный
        "#0284C7", // 3-й сегмент: глубокий небесно-синий
        "#7E22CE", // 4-й сегмент: глубокий фиолетовый (высокий контраст с 1-м зелёным)
        "#B45309", // 5-й сегмент: насыщенный янтарный
        "#0369A1"  // 6-й сегмент: глубокий лазурный
    )

    val DARK_HEX_PALETTE = listOf(
        "#34D399", // 1-й сегмент: сочный изумрудно-мятный
        "#FBBF24", // 2-й сегмент: тёплый янтарный
        "#38BDF8", // 3-й сегмент: яркий небесно-голубой
        "#C084FC", // 4-й сегмент: яркий сиренево-фиолетовый с тёмными глифами
        "#FB923C", // 5-й сегмент: яркий янтарно-оранжевый
        "#60A5FA"  // 6-й сегмент: мягкий яркий синий
    )

    fun hexForLeg(
        transitLegIndex: Int,
        shortName: String = "",
        isTram: Boolean = false,
        isRail: Boolean = false,
        isDarkTheme: Boolean = true
    ): String {
        if (isRail) return if (isDarkTheme) RAIL_DARK_HEX else RAIL_LIGHT_HEX
        val palette = if (isDarkTheme) DARK_HEX_PALETTE else LIGHT_HEX_PALETTE
        return palette[transitLegIndex.coerceAtLeast(0) % palette.size]
    }
}

@Immutable
data class RouteShapePolyline(
    val legIndex: Int,
    val isTram: Boolean,
    val isRail: Boolean = false,
    val colorHex: String,
    val coordinates: List<Pair<Double, Double>>
)

@Immutable
data class RouteDetailsUiState(
    val journey: TransitJourney? = null,
    /** Активные участки маршрута транспорта (от посадки до высадки — полная непрозрачность) */
    val polylines: List<RouteShapePolyline> = emptyList(),
    /** Полупрозрачная трасса транспорта вне нужного маршрута (максимум до 1 ближайшей остановки) */
    val outsidePolylines: List<RouteShapePolyline> = emptyList(),
    /** Пешие участки (до остановки, пересадки, до адреса) — отображаются пунктирной линией */
    val walkPolylines: List<List<Pair<Double, Double>>> = emptyList(),
    /** Альтернативные линии и примерный интервал для каждого транзитного сегмента (ключ = tripId) */
    val legInsights: Map<String, TransitLegInsight> = emptyMap(),
    val localMapFile: File? = null,
    /** Активные билетоматы и пункты продаж ZTM для слоя `sales-points-layer` */
    val salesPoints: List<SalesPoint> = emptyList(),
    /** Ближайший активный билетомат/пункт продаж у посадки (<=300 м) или пересадки (<=200 м) */
    val nearbySalesPoint: JourneySalesPointHint? = null,
    /** Ближайшая открытая точка продаж для каждой остановки по пути маршрута (`stopId -> hint`) */
    val salesPointsByStopId: Map<String, JourneySalesPointHint> = emptyMap(),
    /** Выбранный на карте или из карточки тарифа билетомат/пункт продаж */
    val selectedSalesPoint: SalesPoint? = null,
    /** Короткий пешеходный пунктир от остановки до выбранного билетомата */
    val salesPointWalkPolyline: List<Pair<Double, Double>> = emptyList()
)

class RouteDetailsViewModel(
    private val transitGraphRepository: TransitGraphRepository,
    private val realtimeRepository: RealtimeRepository,
    private val mapDownloader: MapDownloader,
    private val pedestrianRouter: PedestrianRouter,
    private val preferencesRepository: PreferencesRepository,
    private val salesPointsRepository: SalesPointsRepository
) : ViewModel() {

    private var salesPointWalkJob: Job? = null
    private var realtimeRefreshJob: Job? = null

    private val _uiState = MutableStateFlow(RouteDetailsUiState())
    val uiState: StateFlow<RouteDetailsUiState> = _uiState.asStateFlow()

    private val _isRefreshingRealtime = MutableStateFlow(false)
    val isRefreshingRealtime: StateFlow<Boolean> = _isRefreshingRealtime.asStateFlow()

    val liveVehicles: StateFlow<List<LiveVehicle>> = realtimeRepository.vehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val realtimeStatus: StateFlow<RealtimeStatus> = realtimeRepository.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RealtimeStatus.Offline())

    val lastUpdatedTimestamp: StateFlow<Long> = realtimeRepository.lastUpdatedTimestamp
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val vehicleDictionaryVersion: StateFlow<Int> = realtimeRepository.vehicleDictionaryVersion
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val corridorTrafficSnapshot: StateFlow<CorridorTrafficSnapshot> =
        realtimeRepository.corridorTrafficSnapshot

    val considerRushHourTraffic: StateFlow<Boolean> = preferencesRepository.appSettings
        .map { it.tripSettings.considerRushHourTraffic }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun getTripDelaySeconds(tripId: String?, stopId: String? = null): Int? =
        realtimeRepository.getDelayForStop(tripId = tripId, stopId = stopId)

    fun getVehicleTelemetryForLeg(leg: JourneyLeg.TransitLeg): VehicleTelemetry? =
        realtimeRepository.getVehicleTelemetryForTrip(tripId = leg.tripId, isTram = leg.isTram)

    fun resolveTelemetryForVehicle(vehicle: LiveVehicle, isTram: Boolean): VehicleTelemetry =
        realtimeRepository.resolveTelemetryForVehicle(vehicle = vehicle, isTramHint = isTram)

    /**
     * Обновляет живые позиции транспорта и задержки GTFS-RT во время просмотра маршрута.
     * Вызывается периодически (раз в 15 с) и по кнопке ручного обновления на карте.
     */
    fun refreshRealtimeNow(silent: Boolean = false) {
        if (realtimeRefreshJob?.isActive == true) return
        realtimeRefreshJob = viewModelScope.launch {
            if (!silent) _isRefreshingRealtime.value = true
            try {
                runCatching { realtimeRepository.refreshOnce() }
                applyLiveDelaysToCurrentJourney()
            } finally {
                if (!silent) _isRefreshingRealtime.value = false
            }
        }
    }

    init {
        loadSelectedJourney()
        // Сразу при входе в детали поездки обновляем живые опоздания GTFS-RT,
        // а затем автоматически подтягиваем свежие задержки на каждый цикл опроса
        viewModelScope.launch {
            runCatching { realtimeRepository.refreshOnce() }
        }
        viewModelScope.launch {
            realtimeRepository.lastUpdatedTimestamp.collect {
                applyLiveDelaysToCurrentJourney()
            }
        }
        viewModelScope.launch {
            if (salesPointsRepository.salesPoints.value.isEmpty()) {
                runCatching { salesPointsRepository.syncIfStale(force = false) }
            }
        }
        viewModelScope.launch {
            salesPointsRepository.salesPoints.collect { points ->
                val currentJourney = _uiState.value.journey
                val (hint, byStop) = if (currentJourney != null && points.isNotEmpty()) {
                    withContext(Dispatchers.Default) {
                        SalesPointFinder.findBestForJourney(points = points, journey = currentJourney) to
                            SalesPointFinder.findByStopsForJourney(points = points, journey = currentJourney)
                    }
                } else {
                    null to emptyMap()
                }
                _uiState.update { state ->
                    state.copy(
                        salesPoints = points,
                        nearbySalesPoint = hint,
                        salesPointsByStopId = byStop
                    )
                }
            }
        }
    }

    fun focusSalesPointFromHint(hint: JourneySalesPointHint) {
        salesPointWalkJob?.cancel()
        val straightFallback = listOf(hint.stopLat to hint.stopLon, hint.point.lat to hint.point.lon)
        _uiState.update { state ->
            state.copy(
                selectedSalesPoint = hint.point,
                salesPointWalkPolyline = straightFallback
            )
        }
        salesPointWalkJob = viewModelScope.launch {
            val walkSpeed = runCatching {
                preferencesRepository.getAppSettings().tripSettings.walkingPace.speedMps
            }.getOrDefault(PedestrianRouter.DEFAULT_WALKING_SPEED_MPS)
            val routed = runCatching {
                pedestrianRouter.findPath(
                    fromLat = hint.stopLat,
                    fromLon = hint.stopLon,
                    toLat = hint.point.lat,
                    toLon = hint.point.lon,
                    walkingSpeedMps = walkSpeed,
                    allowOnlineFallback = false
                ).points
            }.getOrNull()
            if (!routed.isNullOrEmpty() && routed.size >= 2) {
                _uiState.update { state ->
                    if (state.selectedSalesPoint?.id == hint.point.id) {
                        state.copy(salesPointWalkPolyline = routed)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun selectSalesPointById(pointId: Int) {
        val target = _uiState.value.salesPoints.firstOrNull { it.id == pointId } ?: return
        salesPointWalkJob?.cancel()
        _uiState.update { state ->
            state.copy(
                selectedSalesPoint = target,
                salesPointWalkPolyline = if (state.selectedSalesPoint?.id == pointId) {
                    state.salesPointWalkPolyline
                } else {
                    emptyList()
                }
            )
        }
    }

    fun clearSelectedSalesPoint() {
        salesPointWalkJob?.cancel()
        _uiState.update { state ->
            if (state.selectedSalesPoint == null && state.salesPointWalkPolyline.isEmpty()) {
                state
            } else {
                state.copy(
                    selectedSalesPoint = null,
                    salesPointWalkPolyline = emptyList()
                )
            }
        }
    }

    private fun applyLiveDelaysToCurrentJourney() {
        _uiState.update { state ->
            val current = state.journey ?: return@update state
            // Живые задержки GTFS-RT относятся только к сегодняшним рейсам
            if (current.isFutureDay) return@update state
            var changed = false
            val updatedLegs = current.legs.map { leg ->
                if (leg is JourneyLeg.TransitLeg) {
                    val boardDelay = getTripDelaySeconds(leg.tripId, leg.boardingStop.stopId)
                    if (boardDelay != null) {
                        var stopsChanged = boardDelay != leg.delaySeconds
                        val updatedStops = leg.stops.map { stop ->
                            val stopDelay = getTripDelaySeconds(leg.tripId, stop.stopId) ?: boardDelay
                            val newEff = stop.scheduledTimeSec + stopDelay
                            if (newEff != stop.effectiveTimeSec) stopsChanged = true
                            stop.copy(effectiveTimeSec = newEff)
                        }
                        if (stopsChanged) {
                            changed = true
                            val firstStop = updatedStops.firstOrNull() ?: leg.boardingStop
                            val lastStop = updatedStops.lastOrNull() ?: leg.alightingStop
                            leg.copy(
                                delaySeconds = boardDelay,
                                startTimeSec = firstStop.effectiveTimeSec,
                                endTimeSec = lastStop.effectiveTimeSec,
                                stops = updatedStops
                            )
                        } else {
                            leg
                        }
                    } else {
                        leg
                    }
                } else {
                    leg
                }
            }
            if (!changed) return@update state

            // Синхронизируем стартовый и конечный пешие участки с обновлённым временем транспорта,
            // чтобы общее время поездки и время прибытия оставались точными
            val syncedLegs = updatedLegs.mapIndexed { idx, leg ->
                if (leg is JourneyLeg.WalkLeg) {
                    val walkDur = leg.durationSec.coerceAtLeast(GeoUtils.walkingTimeSeconds(leg.distanceMeters.toDouble()))
                    val nextTransit = updatedLegs.getOrNull(idx + 1) as? JourneyLeg.TransitLeg
                    val prevTransit = updatedLegs.getOrNull(idx - 1) as? JourneyLeg.TransitLeg
                    when {
                        idx == 0 && nextTransit != null -> leg.copy(
                            startTimeSec = nextTransit.startTimeSec - walkDur,
                            endTimeSec = nextTransit.startTimeSec
                        )
                        idx == updatedLegs.lastIndex && prevTransit != null -> leg.copy(
                            startTimeSec = prevTransit.endTimeSec,
                            endTimeSec = prevTransit.endTimeSec + walkDur
                        )
                        prevTransit != null -> leg.copy(
                            startTimeSec = prevTransit.endTimeSec,
                            endTimeSec = prevTransit.endTimeSec + walkDur
                        )
                        else -> leg
                    }
                } else {
                    leg
                }
            }

            val firstLeg = syncedLegs.firstOrNull()
            val lastLeg = syncedLegs.lastOrNull()
            val updatedTicket = ZtmTicketCalculator.calculateForLegs(
                legs = syncedLegs,
                isUlgowy = current.ticketRecommendation.isUlgowy
            )
            val updatedJourney = current.copy(
                legs = syncedLegs,
                departureTimeSec = firstLeg?.startTimeSec ?: current.departureTimeSec,
                arrivalTimeSec = lastLeg?.endTimeSec ?: current.arrivalTimeSec,
                ticketRecommendation = updatedTicket
            )
            state.copy(journey = updatedJourney)
        }
    }

    private fun loadSelectedJourney() {
        viewModelScope.launch {
            val journey = transitGraphRepository.selectedJourney.value
            val mapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }

            val activeLines = ArrayList<RouteShapePolyline>()
            val outsideLines = ArrayList<RouteShapePolyline>()
            val walkLines = ArrayList<List<Pair<Double, Double>>>()
            val insights = HashMap<String, TransitLegInsight>()

            if (journey != null) {
                var transitLegIndex = 0
                for (leg in journey.legs) {
                    when (leg) {
                        is JourneyLeg.WalkLeg -> {
                            if (leg.distanceMeters > 15) {
                                val pts = leg.polyline.takeIf { it.size >= 2 }
                                    ?: listOf(leg.fromLat to leg.fromLon, leg.toLat to leg.toLon)
                                walkLines.add(pts)
                            }
                        }

                        is JourneyLeg.TransitLeg -> {
                            val journeyDayOffset = if (journey.isFutureDay) {
                                journey.id.removePrefix("d").substringBefore('_').toIntOrNull() ?: 0
                            } else {
                                0
                            }
                            insights[leg.tripId] = transitGraphRepository.computeLegInsight(
                                boardingStopId = leg.boardingStop.stopId,
                                alightingStopId = leg.alightingStop.stopId,
                                routeShortName = leg.routeShortName,
                                departureTimeSec = leg.boardingStop.scheduledTimeSec,
                                tripId = leg.tripId,
                                dayOffset = journeyDayOffset
                            )
                            val colorHex = RouteLegColors.hexForLeg(
                                transitLegIndex = transitLegIndex,
                                shortName = leg.routeShortName,
                                isTram = leg.isTram,
                                isRail = leg.isRail
                            )
                            val rawShape = transitGraphRepository.getShapePoints(leg.shapeId)
                                .map { it.lat to it.lon }
                            val legStopCoords = leg.stops.map { it.latitude to it.longitude }
                            val (prevStop, nextStop) = transitGraphRepository.getAdjacentStopsForTrip(
                                tripId = leg.tripId,
                                boardingStopId = leg.boardingStop.stopId,
                                alightingStopId = leg.alightingStop.stopId
                            )
                            val sliced = ShapeSlicer.slice(
                                shapePoints = rawShape,
                                legStops = legStopCoords,
                                prevStop = prevStop,
                                nextStop = nextStop
                            )
                            if (sliced.activeCoordinates.size >= 2) {
                                activeLines.add(
                                    RouteShapePolyline(
                                        legIndex = transitLegIndex,
                                        isTram = leg.isTram,
                                        isRail = leg.isRail,
                                        colorHex = colorHex,
                                        coordinates = sliced.activeCoordinates
                                    )
                                )
                            }
                            sliced.outsideSegments.forEach { seg ->
                                if (seg.size >= 2) {
                                    outsideLines.add(
                                        RouteShapePolyline(
                                            legIndex = transitLegIndex,
                                            isTram = leg.isTram,
                                            isRail = leg.isRail,
                                            colorHex = colorHex,
                                            coordinates = seg
                                        )
                                    )
                                }
                            }
                            transitLegIndex++
                        }
                    }
                }
            }

            val currentPoints = salesPointsRepository.salesPoints.value
            val (initialHint, initialByStop) = if (journey != null && currentPoints.isNotEmpty()) {
                withContext(Dispatchers.Default) {
                    SalesPointFinder.findBestForJourney(points = currentPoints, journey = journey) to
                        SalesPointFinder.findByStopsForJourney(points = currentPoints, journey = journey)
                }
            } else {
                null to emptyMap()
            }
            _uiState.update {
                it.copy(
                    journey = journey,
                    polylines = activeLines,
                    outsidePolylines = outsideLines,
                    walkPolylines = walkLines,
                    legInsights = insights,
                    localMapFile = mapFile,
                    salesPoints = currentPoints,
                    nearbySalesPoint = initialHint,
                    salesPointsByStopId = initialByStop
                )
            }

            // Прокладываем реальные пешеходные траектории по графу OSM (`PedestrianRouter.findPath`)
            // для каждого пешего подхода и каждой пересадки >= 15 м (если полилиния отсутствует
            // или была двухточечной прямой). Откат на прямую — только если < 15 м или путь не найден.
            val currentJourney = _uiState.value.journey
            val walkSpeed = runCatching {
                preferencesRepository.getAppSettings().tripSettings.walkingPace.speedMps
            }.getOrDefault(PedestrianRouter.DEFAULT_WALKING_SPEED_MPS)
            if (currentJourney != null) {
                val indexedWalkLegs = currentJourney.legs.mapIndexedNotNull { idx, leg ->
                    if (leg is JourneyLeg.WalkLeg) {
                        val straight = GeoUtils.haversineMeters(leg.fromLat, leg.fromLon, leg.toLat, leg.toLon)
                        if (leg.distanceMeters >= 15 || straight >= 15.0) idx to leg else null
                    } else {
                        null
                    }
                }
                // Также проверяем пересадки между двумя подряд TransitLeg без явного WalkLeg
                val implicitTransfers = ArrayList<Pair<Pair<Double, Double>, Pair<Double, Double>>>()
                for (i in 0 until currentJourney.legs.lastIndex) {
                    val prev = currentJourney.legs[i] as? JourneyLeg.TransitLeg ?: continue
                    val next = currentJourney.legs[i + 1] as? JourneyLeg.TransitLeg ?: continue
                    val dist = GeoUtils.haversineMeters(
                        prev.alightingStop.latitude, prev.alightingStop.longitude,
                        next.boardingStop.latitude, next.boardingStop.longitude
                    )
                    if (dist >= 15.0) {
                        implicitTransfers.add(
                            (prev.alightingStop.latitude to prev.alightingStop.longitude) to
                                (next.boardingStop.latitude to next.boardingStop.longitude)
                        )
                    }
                }

                val needsRouting = indexedWalkLegs.any { (_, leg) -> leg.polyline.size <= 2 } ||
                    implicitTransfers.isNotEmpty()
                if (needsRouting) {
                    val routedResults = coroutineScope {
                        indexedWalkLegs.map { (legIdx, leg) ->
                            async {
                                if (leg.polyline.size > 2) {
                                    legIdx to pl.poznan.pyrtransit.data.location.PedestrianRoute(
                                        points = leg.polyline,
                                        distanceMeters = leg.distanceMeters,
                                        durationSeconds = leg.durationSec,
                                        isFromRoadGraph = true
                                    )
                                } else {
                                    val res = pedestrianRouter.findPath(
                                        fromLat = leg.fromLat,
                                        fromLon = leg.fromLon,
                                        toLat = leg.toLat,
                                        toLon = leg.toLon,
                                        walkingSpeedMps = walkSpeed,
                                        allowOnlineFallback = true
                                    )
                                    legIdx to res
                                }
                            }
                        }.awaitAll()
                    }
                    val implicitPolylines = coroutineScope {
                        implicitTransfers.map { (fromPt, toPt) ->
                            async {
                                pedestrianRouter.findPath(
                                    fromLat = fromPt.first,
                                    fromLon = fromPt.second,
                                    toLat = toPt.first,
                                    toLon = toPt.second,
                                    walkingSpeedMps = walkSpeed,
                                    allowOnlineFallback = true
                                ).points
                            }
                        }.awaitAll()
                    }

                    val routedByLegIdx = routedResults.toMap()
                    _uiState.update { state ->
                        val j = state.journey ?: return@update state
                        val newLegs = j.legs.mapIndexed { idx, leg ->
                            val res = routedByLegIdx[idx]
                            if (leg is JourneyLeg.WalkLeg && res != null) {
                                val nextTransit = j.legs.getOrNull(idx + 1) as? JourneyLeg.TransitLeg
                                when {
                                    idx == 0 -> leg.copy(
                                        distanceMeters = res.distanceMeters,
                                        startTimeSec = leg.endTimeSec - res.durationSeconds,
                                        polyline = res.points
                                    )
                                    idx == j.legs.lastIndex -> leg.copy(
                                        distanceMeters = res.distanceMeters,
                                        endTimeSec = leg.startTimeSec + res.durationSeconds,
                                        polyline = res.points
                                    )
                                    else -> {
                                        val maxEnd = nextTransit?.startTimeSec ?: (leg.startTimeSec + res.durationSeconds)
                                        val clampedEnd = (leg.startTimeSec + res.durationSeconds).coerceAtMost(maxEnd)
                                        leg.copy(
                                            distanceMeters = res.distanceMeters,
                                            endTimeSec = clampedEnd.coerceAtLeast(leg.startTimeSec),
                                            polyline = res.points
                                        )
                                    }
                                }
                            } else {
                                leg
                            }
                        }
                        val allWalkPolys = buildList {
                            routedResults.forEach { (_, r) ->
                                if (r.points.size >= 2) add(r.points)
                            }
                            implicitPolylines.forEach { pts ->
                                if (pts.size >= 2) add(pts)
                            }
                        }
                        state.copy(
                            journey = j.copy(
                                legs = newLegs,
                                departureTimeSec = newLegs.firstOrNull()?.startTimeSec ?: j.departureTimeSec,
                                arrivalTimeSec = newLegs.lastOrNull()?.endTimeSec ?: j.arrivalTimeSec
                            ),
                            walkPolylines = allWalkPolys
                        )
                    }
                }
            }
            applyLiveDelaysToCurrentJourney()
        }
    }
}
