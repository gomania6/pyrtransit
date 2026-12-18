package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.WalkDistanceSource
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.NearbyStopBoard
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.CarrierGroup
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.model.UpcomingDeparture
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Сверхбыстрый движок маршрутизации **RAPTOR (Round-Based Public Transit Routing)**.
 * Работает исключительно с примитивными массивами [RaptorData] в памяти (< 50 мс на поиск),
 * учитывает живые задержки GTFS-RT (`effective_time = scheduled_time + delay_seconds`),
 * пользовательские фильтры [TripSettings], разнообразные виды доезда без кругов через весь город
 * и временное окно (ближайшие 5, ранее отъехавшие, позже).
 */
class RaptorEngine(
    private val pedestrianRouter: PedestrianRouter? = null,
    private val walkShortcutRepository: WalkShortcutRepository? = null,
    @Volatile var collectOriginDiagnostics: Boolean = false
) {

    private val threadLocalScratch = ThreadLocal<RaptorScratch>()

    /**
     * Диагностическая запись по одному кандидату начальной остановки для разбора выбора старта.
     * Заполняется только при [collectOriginDiagnostics] = true (в production отключена, без лишних логов и аллокаций).
     */
    data class OriginStopCandidateDiagnostic(
        val stopId: String,
        val stopName: String,
        val straightDistanceMeters: Int,
        val walkDistanceMeters: Int,
        val walkTimeSeconds: Int,
        val distanceSource: WalkDistanceSource,
        val includedInSeeds: Boolean,
        val availableDeparturesCount: Int,
        val earliestFeasibleDepartureSec: Int?,
        val waitTimeSeconds: Int?,
        val arrivalTimeSec: Int?,
        val transferCount: Int?,
        val generalizedCost: Double?,
        val exclusionReason: String? = null,
        val isWinner: Boolean = false,
        val selectionReason: String? = null
    )

    /**
     * Сводная диагностика выбора начальной остановки для последнего запроса маршрутизации.
     */
    data class OriginSelectionDiagnostics(
        val queryOriginLat: Double,
        val queryOriginLon: Double,
        val departureTimeSec: Int,
        val effectiveSearchRadiusMeters: Double,
        val usedOutOfRadiusFallback: Boolean,
        val candidates: List<OriginStopCandidateDiagnostic>,
        val winningStopId: String?,
        val winningReason: String?
    ) {
        fun formatSummary(): String = buildString {
            appendLine(
                "OriginSelectionDiagnostics(dep=${departureTimeSec}s, radius=${effectiveSearchRadiusMeters.toInt()}m, " +
                    "outOfRadiusFallback=$usedOutOfRadiusFallback, winner=$winningStopId, reason=$winningReason)"
            )
            for (c in candidates) {
                append("  - ${c.stopId} (${c.stopName}): walk=${c.walkDistanceMeters}m/${c.walkTimeSeconds}s ")
                append("[straight=${c.straightDistanceMeters}m, src=${c.distanceSource}, seed=${c.includedInSeeds}] ")
                append("deps=${c.availableDeparturesCount}, firstDep=${c.earliestFeasibleDepartureSec}, ")
                append("wait=${c.waitTimeSeconds}s, arr=${c.arrivalTimeSec}, tr=${c.transferCount}, ")
                append("cost=${c.generalizedCost?.let { "%.2f".format(it) }}")
                if (c.isWinner) append(" [WINNER: ${c.selectionReason}]")
                else if (c.exclusionReason != null) append(" [EXCLUDED: ${c.exclusionReason}]")
                appendLine()
            }
        }
    }

    @Volatile
    var lastOriginDiagnostics: OriginSelectionDiagnostics? = null
        private set

    /**
     * Профилирование последнего поискового запроса (в наносекундах) по 4 этапам:
     * 1) `geoSearchNs` — пространственный поиск остановок и расчёт стартовых/финишных подходов;
     * 2) `raptorCoreNs` — ядро Range-RAPTOR (сбор проб и раунды);
     * 3) `paretoAndPekaNs` — Парето-отсечка, ранжирование и расчёт тарифов PEKA;
     * 4) `stringPoolAndUiNs` — отложенная материализация строк, полилиний и моделей UI.
     */
    data class SearchTimingProfile(
        val geoSearchNs: Long,
        val raptorCoreNs: Long,
        val paretoAndPekaNs: Long,
        val stringPoolAndUiNs: Long
    ) {
        val totalNs: Long get() = geoSearchNs + raptorCoreNs + paretoAndPekaNs + stringPoolAndUiNs
        val geoSearchMs: Double get() = geoSearchNs / 1_000_000.0
        val raptorCoreMs: Double get() = raptorCoreNs / 1_000_000.0
        val paretoAndPekaMs: Double get() = paretoAndPekaNs / 1_000_000.0
        val stringPoolAndUiMs: Double get() = stringPoolAndUiNs / 1_000_000.0
        val totalMs: Double get() = totalNs / 1_000_000.0
    }

    @Volatile
    var lastSearchProfile: SearchTimingProfile? = null
        private set

    @Volatile
    var lastSearchTrace: EngineSearchTrace? = null
        private set

    private data class RawLeg(
        val isTransit: Boolean,
        val tripIdx: Int = -1,
        val patternIdx: Int = -1,
        val boardPos: Int = -1,
        val alightPos: Int = -1,
        val overnightShift: Int = 0,
        val delaySec: Int = 0,
        val fromStopIdx: Int = -1,
        val toStopIdx: Int = -1,
        val walkDistMeters: Int = 0,
        val walkSec: Int = 0,
        val startTimeSec: Int,
        val endTimeSec: Int,
        val isOriginWalk: Boolean = false,
        val isEgressWalk: Boolean = false,
        val isSameGroupPlatformChange: Boolean = false
    ) {
        val durationSec: Int get() = (endTimeSec - startTimeSec).coerceAtLeast(0)
        val stopsPassed: Int get() = if (isTransit) (alightPos - boardPos).coerceAtLeast(0) else 0
    }

    private class RawCandidate(
        val legs: List<RawLeg>,
        val departureTimeSec: Int,
        val arrivalTimeSec: Int,
        val transitDepartureTimeSec: Int,
        val transferCount: Int,
        val totalWalkSec: Int,
        val totalWalkMeters: Int,
        val initialWalkSec: Int,
        val initialWalkMeters: Int,
        val finalWalkSec: Int,
        val overshootPenaltySec: Int,
        val firstTripIdx: Int,
        val firstPatternIdx: Int,
        val lastTripIdx: Int,
        val hasRail: Boolean,
        val allTram: Boolean,
        val allNonRailBus: Boolean,
        val isBusIntoCityTramToTram: Boolean,
        val microHopCount: Int,
        val inVehicleSec: Int,
        val alternativeTag: JourneyAlternativeTag,
        val tripSig: String,
        val hubGroupKey: String,
        val lineChainSig: String,
        val singlePassMs: Long = 0L
    )

    private fun acquireScratch(stopCount: Int, patternCount: Int, maxRounds: Int): RaptorScratch {
        val existing = threadLocalScratch.get()
        if (existing != null &&
            existing.stopCount == stopCount &&
            existing.patternCount == patternCount &&
            existing.maxRounds >= maxRounds
        ) {
            return existing
        }
        val created = RaptorScratch(stopCount, patternCount, maxOf(maxRounds, AppConfig.RAPTOR_MAX_TRANSFERS + 1), PARETO_BAG_CAPACITY)
        threadLocalScratch.set(created)
        return created
    }

    private data class OriginAccess(
        val stopIdx: Int,
        val walkSeconds: Int,
        val distanceMeters: Int,
        val polyline: List<Pair<Double, Double>> = emptyList(),
        val straightDistanceMeters: Int = distanceMeters,
        val distanceSource: WalkDistanceSource = WalkDistanceSource.EXACT_STOP
    )

    private data class VirtualCustomFootpath(
        val toStopIdx: Int,
        val walkSeconds: Int,
        val distanceMeters: Int,
        val transfer: CustomTransfer
    )

    /**
     * Формирует карту строго односторонних виртуальных рёбер `fromStopIdx -> toStopIdx`
     * из активных пользовательских пересадок (`CustomTransfer`), не хардкодя остановки в ядре.
     */
    private fun buildVirtualFootpaths(
        data: RaptorSchedule,
        customTransfers: List<CustomTransfer>
    ): Map<Int, List<VirtualCustomFootpath>> {
        if (customTransfers.isEmpty()) return emptyMap()
        val result = HashMap<Int, MutableList<VirtualCustomFootpath>>(customTransfers.size * 2)
        for (transfer in customTransfers) {
            if (!transfer.isEnabled) continue
            val fromIdx = data.stopIdToIndex[transfer.fromStopId] ?: continue
            val toIdx = data.stopIdToIndex[transfer.toStopId] ?: continue
            if (fromIdx == toIdx || data.transferForbidden(fromIdx, toIdx)) continue
            val straightDist = GeoUtils.haversineMeters(
                data.stopLats[fromIdx], data.stopLons[fromIdx],
                data.stopLats[toIdx], data.stopLons[toIdx]
            ).roundToInt().coerceAtLeast(1)
            val walkSec = transfer.walkDurationSec.coerceAtLeast(30)
            result.getOrPut(fromIdx) { ArrayList(2) }.add(
                VirtualCustomFootpath(
                    toStopIdx = toIdx,
                    walkSeconds = walkSec,
                    distanceMeters = straightDist,
                    transfer = transfer
                )
            )
        }
        return result
    }

    private data class ResolvedQuery(
        val originAccesses: List<OriginAccess>,
        val originLat: Double,
        val originLon: Double,
        val originName: String,
        val targetStopIndices: IntArray,
        val targetLat: Double,
        val targetLon: Double,
        val targetName: String?,
        /** Пеший доход от конечной остановки до адреса назначения (пусто, если цель — сама остановка) */
        val targetEgressMap: Map<Int, OriginAccess> = emptyMap(),
        /** Разрешать ли расширение пешими переходами из стартовых платформ в раунде 0 */
        val allowOriginFootpathExpansion: Boolean = true,
        /** Диагностические метаданные отбора стартовых кандидатов (заполняются только при collectOriginDiagnostics = true) */
        val diagnosticExcludedOrigins: List<OriginStopCandidateDiagnostic> = emptyList(),
        val effectiveSearchRadiusMeters: Double = 0.0,
        val usedOutOfRadiusFallback: Boolean = false,
        /** Метаданные авторасширения редких зон для диагностической трассировки. */
        val sparseOriginExpanded: Boolean = false,
        val originRadiusMeters: Int = 0,
        val originWalkLimitSec: Int = 0,
        val sparseEgressExpanded: Boolean = false,
        val egressRadiusMeters: Int = 0,
        val egressWalkLimitSec: Int = 0
    )

    /**
     * Поиск маршрутов от GPS-координат пользователя (пеший подход до остановок в радиусе 600 м)
     * до целевой остановки [targetStopId] (автоматически учитывает все платформы с тем же названием).
     */
    fun searchFromCoordinates(
        data: RaptorSchedule,
        originLat: Double,
        originLon: Double,
        targetStopId: String,
        departureTimeSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        maxTransfers: Int = AppConfig.RAPTOR_MAX_TRANSFERS,
        maxOriginWalkMeters: Double = AppConfig.ORIGIN_WALK_MAX_DISTANCE_METERS,
        tripSettings: TripSettings = TripSettings()
    ): List<TransitJourney> {
        val tGeo0 = System.nanoTime()
        val resolved = resolveCoordinateQuery(
            data = data,
            originLat = originLat,
            originLon = originLon,
            targetStopId = targetStopId,
            maxOriginWalkMeters = maxOriginWalkMeters,
            tripSettings = tripSettings,
            referenceTimeSec = departureTimeSec
        ) ?: return emptyList()
        val geoNs = System.nanoTime() - tGeo0

        val effectiveMaxTransfers = minOf(maxTransfers, tripSettings.effectiveMaxTransfers)
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)
        val coreAcc = LongArray(1)
        val paretoAcc = LongArray(1)
        val rawRanked = searchDiverseRawAtTime(
            data = data,
            query = resolved,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = effectiveMaxTransfers,
            tripSettings = tripSettings,
            scratch = scratch,
            virtualFootpaths = virtualFootpaths,
            coreNsOut = coreAcc,
            paretoNsOut = paretoAcc
        )
        return materializeAndFinalizeJourneys(
            data = data,
            query = resolved,
            rawCandidates = rawRanked,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = rawRanked.size.coerceAtLeast(1),
            geoSearchNs = geoNs,
            raptorCoreNs = coreAcc[0],
            paretoBaseNs = paretoAcc[0],
            isEvening = isEveningOrNight(departureTimeSec)
        )
    }

    /**
     * Поиск маршрутов от остановки (Пункт А) [originStopId] до остановки (Пункт Б) [targetStopId].
     * Автоматически объединяет все платформы с одинаковым названием как для старта, так и для финиша.
     */
    fun searchFromStop(
        data: RaptorSchedule,
        originStopId: String,
        targetStopId: String,
        departureTimeSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        maxTransfers: Int = AppConfig.RAPTOR_MAX_TRANSFERS,
        tripSettings: TripSettings = TripSettings(),
        originName: String? = null,
        originLat: Double? = null,
        originLon: Double? = null,
        targetName: String? = null,
        targetLat: Double? = null,
        targetLon: Double? = null
    ): List<TransitJourney> {
        val tGeo0 = System.nanoTime()
        val resolved = resolveStopQuery(
            data = data,
            originStopId = originStopId,
            targetStopId = targetStopId,
            tripSettings = tripSettings,
            isEveningOrNight = isEveningOrNight(departureTimeSec),
            originName = originName,
            originLat = originLat,
            originLon = originLon,
            targetName = targetName,
            targetLat = targetLat,
            targetLon = targetLon
        ) ?: return emptyList()
        val geoNs = System.nanoTime() - tGeo0

        val effectiveMaxTransfers = minOf(maxTransfers, tripSettings.effectiveMaxTransfers)
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)
        val coreAcc = LongArray(1)
        val paretoAcc = LongArray(1)
        val rawRanked = searchDiverseRawAtTime(
            data = data,
            query = resolved,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = effectiveMaxTransfers,
            tripSettings = tripSettings,
            scratch = scratch,
            virtualFootpaths = virtualFootpaths,
            coreNsOut = coreAcc,
            paretoNsOut = paretoAcc
        )
        return materializeAndFinalizeJourneys(
            data = data,
            query = resolved,
            rawCandidates = rawRanked,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = rawRanked.size.coerceAtLeast(1),
            geoSearchNs = geoNs,
            raptorCoreNs = coreAcc[0],
            paretoBaseNs = paretoAcc[0],
            isEvening = isEveningOrNight(departureTimeSec)
        )
    }

    /**
     * Прямой multi-source поиск по заранее вычисленным массивам пар `(stop_id, walk_seconds)`
     * для старта и финиша (используется при выборе адреса или точки на карте через граф OSM).
     */
    fun searchFromMultiSource(
        data: RaptorSchedule,
        originStops: List<Pair<String, Int>>,
        targetStops: List<Pair<String, Int>>,
        departureTimeSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        maxTransfers: Int = AppConfig.RAPTOR_MAX_TRANSFERS,
        tripSettings: TripSettings = TripSettings(),
        originLat: Double? = null,
        originLon: Double? = null,
        originName: String = "Point",
        targetLat: Double? = null,
        targetLon: Double? = null,
        targetName: String? = null
    ): List<TransitJourney> {
        val tGeo0 = System.nanoTime()
        val walkSpeed = tripSettings.walkingPace.speedMps
        val originAccesses = originStops.mapNotNull { (stopId, walkSec) ->
            val idx = data.stopIdToIndex[stopId] ?: return@mapNotNull null
            val safeWalk = walkSec.coerceAtLeast(0)
            OriginAccess(
                stopIdx = idx,
                walkSeconds = safeWalk,
                distanceMeters = (safeWalk * walkSpeed).roundToInt()
            )
        }
        val targetAccesses = targetStops.mapNotNull { (stopId, walkSec) ->
            val idx = data.stopIdToIndex[stopId] ?: return@mapNotNull null
            val safeWalk = walkSec.coerceAtLeast(0)
            OriginAccess(
                stopIdx = idx,
                walkSeconds = safeWalk,
                distanceMeters = (safeWalk * walkSpeed).roundToInt()
            )
        }
        if (originAccesses.isEmpty() || targetAccesses.isEmpty()) return emptyList()

        val resolvedOriginLat = originLat ?: originAccesses.map { data.stopLats[it.stopIdx] }.average()
        val resolvedOriginLon = originLon ?: originAccesses.map { data.stopLons[it.stopIdx] }.average()
        val resolvedTargetLat = targetLat ?: targetAccesses.map { data.stopLats[it.stopIdx] }.average()
        val resolvedTargetLon = targetLon ?: targetAccesses.map { data.stopLons[it.stopIdx] }.average()

        val query = ResolvedQuery(
            originAccesses = originAccesses,
            originLat = resolvedOriginLat,
            originLon = resolvedOriginLon,
            originName = originName,
            targetStopIndices = targetAccesses.map { it.stopIdx }.toIntArray(),
            targetLat = resolvedTargetLat,
            targetLon = resolvedTargetLon,
            targetName = targetName,
            targetEgressMap = targetAccesses.filter { it.walkSeconds > 0 }.associateBy { it.stopIdx },
            allowOriginFootpathExpansion = true
        )
        val geoNs = System.nanoTime() - tGeo0

        val effectiveMaxTransfers = minOf(maxTransfers, tripSettings.effectiveMaxTransfers)
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)
        val coreAcc = LongArray(1)
        val paretoAcc = LongArray(1)
        val rawRanked = searchDiverseRawAtTime(
            data = data,
            query = query,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = effectiveMaxTransfers,
            tripSettings = tripSettings,
            scratch = scratch,
            virtualFootpaths = virtualFootpaths,
            coreNsOut = coreAcc,
            paretoNsOut = paretoAcc
        )
        return materializeAndFinalizeJourneys(
            data = data,
            query = query,
            rawCandidates = rawRanked,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = rawRanked.size.coerceAtLeast(1),
            geoSearchNs = geoNs,
            raptorCoreNs = coreAcc[0],
            paretoBaseNs = paretoAcc[0],
            isEvening = isEveningOrNight(departureTimeSec)
        )
    }

    /**
     * Поиск ближайших [limit] (по умолчанию 5) отправлений начиная с [departureTimeSec],
     * включая альтернативные виды доезда (например, прямой автобус и короткий трамвай с пересадкой).
     */
    fun searchUpcomingJourneys(
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        targetStopId: String?,
        departureTimeSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = 5,
        excludeIds: Set<String> = emptySet(),
        originName: String = "GPS",
        targetLat: Double? = null,
        targetLon: Double? = null,
        targetName: String? = null,
        allowExtendedAccessWalkFallback: Boolean = false,
        fastFirstPass: Boolean = false,
        maxRangeProbesOverride: Int? = null,
        maxStage2IterationsOverride: Int? = null
    ): List<TransitJourney> {
        val tGeo0 = System.nanoTime()
        val isEvening = isEveningOrNight(departureTimeSec)
        val resolved = resolveGeneralQuery(
            data = data,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            originName = originName,
            targetStopId = targetStopId,
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = targetName,
            tripSettings = tripSettings,
            isEveningOrNight = isEvening,
            referenceTimeSec = departureTimeSec,
            allowExtendedAccessWalkFallback = allowExtendedAccessWalkFallback,
            maxStopGroups = if (fastFirstPass) RoutingConfig.FAST_PASS_MAX_ACCESS_STOP_GROUPS else MAX_ACCESS_STOP_GROUPS
        ) ?: return emptyList()
        val geoNs = System.nanoTime() - tGeo0

        val effectiveMaxTransfers = if (isEvening && !tripSettings.avoidTransfers) {
            maxOf(tripSettings.effectiveMaxTransfers, 3)
        } else {
            tripSettings.effectiveMaxTransfers
        }
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)

        val collectedByTripSig = LinkedHashMap<String, RawCandidate>()
        val collectedByRouteKey = LinkedHashMap<String, RawCandidate>()
        val distinctFirstTrips = HashSet<Int>(limit * 3)
        val distinctLastTrips = HashSet<Int>(limit * 3)
        val isNightWindow = RoutingConfig.isNightWalkWindowSec(departureTimeSec)
        val maxWindowEnd = departureTimeSec + if (isEvening) EVENING_SEARCH_HORIZON_SEC else UPCOMING_SEARCH_HORIZON_SEC
        val stage2Target = maxOf(limit + 6, (limit * 3) / 2)
        val stage2LastTripTarget = limit
        val baseMaxProbes = maxRangeProbesOverride ?: if (fastFirstPass) {
            FAST_FIRST_PASS_PROBES
        } else if (limit <= 5) {
            minOf(MAX_RANGE_PROBES, 10)
        } else {
            MAX_RANGE_PROBES
        }
        val maxProbesForSearch = if (isNightWindow && !fastFirstPass && maxRangeProbesOverride == null) {
            minOf(baseMaxProbes, NIGHT_MAX_RANGE_PROBES)
        } else {
            baseMaxProbes
        }

        var hasTramOnlySoFar = false
        var hasBusOnlySoFar = false
        val coreAcc = LongArray(1)
        val paretoAcc = LongArray(1)
        val droppedTrace = ArrayList<DroppedRouteDiagnostic>(16)

        fun acceptUpcomingRaw(cand: RawCandidate) {
            val prevTrip = collectedByTripSig[cand.tripSig]
            if (prevTrip != null && !isBetterSameTripChainRaw(cand, prevTrip)) {
                return
            }
            collectedByTripSig[cand.tripSig] = cand
            if (cand.firstTripIdx >= 0) distinctFirstTrips.add(cand.firstTripIdx)
            if (cand.lastTripIdx >= 0) distinctLastTrips.add(cand.lastTripIdx)
            if (cand.allTram) hasTramOnlySoFar = true
            if (cand.allNonRailBus) hasBusOnlySoFar = true

            val existing = collectedByRouteKey[cand.hubGroupKey]
            val shouldReplaceGroup = when {
                existing == null -> true
                existing.tripSig == cand.tripSig -> isBetterSameTripChainRaw(cand, existing)
                existing.firstTripIdx >= 0 && existing.firstTripIdx == cand.firstTripIdx -> {
                    when {
                        cand.initialWalkSec != existing.initialWalkSec -> cand.initialWalkSec < existing.initialWalkSec
                        cand.initialWalkMeters != existing.initialWalkMeters -> cand.initialWalkMeters < existing.initialWalkMeters
                        else -> scoreRawCandidate(data, cand, tripSettings) < scoreRawCandidate(data, existing, tripSettings)
                    }
                }
                else -> scoreRawCandidate(data, cand, tripSettings) < scoreRawCandidate(data, existing, tripSettings)
            }
            if (shouldReplaceGroup) {
                collectedByRouteKey[cand.hubGroupKey] = cand
            }
        }

        // Этап 1: Обратный проход Range-RAPTOR в окне [T, T + 210 мин] (3.5 ч) от поздних отправлений к ранним
        // с переиспользованием tauBest (`rangeBestTransitArr`/`rangeBestFootpathArr`) для отсечения доминируемых ветвей.
        // Для быстрого первого прохода (`fastFirstPass = true`) используем строго 2–3 стартовых среза (t0, t0 + 10 мин)
        // без сканирования всего 210-минутного окна и без тяжёлых итераций Stage 2.
        scratch.prepareMasks(data, resolved, tripSettings)
        val tProbe0 = System.nanoTime()
        // В ночном окне (22:00–05:00) проверяем самое раннее реальное прибытие на целевые остановки:
        // 1) если за весь горизонт поиска к цели не приходит ни один разрешённый рейс — мгновенный выход (< 1 мс);
        // 2) если первый рейс к цели только через 2.5+ часа (например, запрос в 01:30, первый автобус в 04:45),
        //    сдвигаем старт сканирования ближе к первой реальной волне, не прогоняя пустые ночные пробы.
        val effectiveSearchStart = if (isNightWindow) {
            val earliestTargetArr = findEarliestTargetArrivalSec(
                data = data,
                query = resolved,
                afterSec = departureTimeSec,
                maxEndSec = maxWindowEnd,
                tripDelayByIdx = tripDelayByIdx,
                tripSettings = tripSettings,
                scratch = scratch
            )
            if (earliestTargetArr == Int.MAX_VALUE) {
                coreAcc[0] += (System.nanoTime() - tProbe0)
                return emptyList()
            }
            maxOf(departureTimeSec, earliestTargetArr - NIGHT_MAX_JOURNEY_LEAD_SEC)
        } else {
            departureTimeSec
        }
        val rangeWindowEnd = minOf(effectiveSearchStart + RANGE_RAPTOR_WINDOW_SEC, maxWindowEnd)
        val rangeProbeTimes = if (fastFirstPass) {
            val probeCount = maxProbesForSearch.coerceIn(1, 4)
            if (probeCount <= 1) {
                intArrayOf(effectiveSearchStart)
            } else {
                collectRangeDepartureProbes(
                    data = data,
                    query = resolved,
                    windowStartSec = effectiveSearchStart,
                    windowEndSec = minOf(effectiveSearchStart + FAST_FIRST_PASS_SLICE_STEP_SEC, maxWindowEnd),
                    tripDelayByIdx = tripDelayByIdx,
                    tripSettings = tripSettings,
                    scratch = scratch,
                    maxProbes = probeCount,
                    preferEarliest = true
                )
            }
        } else {
            collectRangeDepartureProbes(
                data = data,
                query = resolved,
                windowStartSec = effectiveSearchStart,
                windowEndSec = rangeWindowEnd,
                tripDelayByIdx = tripDelayByIdx,
                tripSettings = tripSettings,
                scratch = scratch,
                maxProbes = maxProbesForSearch
            )
        }
        coreAcc[0] += (System.nanoTime() - tProbe0)
        scratch.resetRangeBest()

        val effMaxDelaySec: Int
        val effMaxEarlySec: Int
        if (tripDelayByIdx == null) {
            effMaxDelaySec = 0
            effMaxEarlySec = 0
        } else if (tripDelays.isNotEmpty()) {
            effMaxDelaySec = data.liveMaxDelaySec(tripDelays).let {
                if (it > 0) it else tripDelays.values.maxOrNull()?.coerceIn(0, MAX_EXPECTED_DELAY_SEC) ?: 0
            }
            effMaxEarlySec = data.liveMaxEarlySec(tripDelays).let {
                if (it > 0) it else (tripDelays.values.minOrNull()?.let { m -> (-m).coerceIn(0, MAX_EXPECTED_EARLY_SEC) } ?: 0)
            }
        } else {
            effMaxDelaySec = MAX_EXPECTED_DELAY_SEC
            effMaxEarlySec = MAX_EXPECTED_EARLY_SEC
        }

        for (probeIdx in rangeProbeTimes.lastIndex downTo 0) {
            val probeSec = rangeProbeTimes[probeIdx]
            val batch = searchDiverseRawAtTime(
                data = data,
                query = resolved,
                departureTimeSec = probeSec,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = !fastFirstPass && probeIdx == 0,
                skipTramAlt = hasTramOnlySoFar,
                skipBusAlt = hasBusOnlySoFar,
                scratch = scratch,
                virtualFootpaths = virtualFootpaths,
                useRangeBestPruning = !fastFirstPass,
                recordRangeBest = !fastFirstPass,
                effMaxDelayOverride = effMaxDelaySec,
                effMaxEarlyOverride = effMaxEarlySec,
                coreNsOut = coreAcc,
                paretoNsOut = paretoAcc,
                deferFinalRanking = true,
                relaxBestTransferWait = fastFirstPass,
                droppedRawOut = droppedTrace
            )
            val tAccept0 = System.nanoTime()
            for (cand in batch) {
                acceptUpcomingRaw(cand)
            }
            paretoAcc[0] += (System.nanoTime() - tAccept0)
        }

        // Если быстрый Pass 1 на ближних 2 срезах (t0, t0+15м) не нашёл ни одного рейса
        // (например, пригородный автобус ходит раз в 45–60 мин), делаем 1 быструю пробу на t0 + 45 мин.
        if (fastFirstPass && collectedByRouteKey.isEmpty() && maxProbesForSearch >= 2) {
            val fallbackProbeSec = departureTimeSec + FAST_FIRST_PASS_FALLBACK_OFFSET_SEC
            val fallbackBatch = searchDiverseRawAtTime(
                data = data,
                query = resolved,
                departureTimeSec = fallbackProbeSec,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = false,
                skipTramAlt = true,
                skipBusAlt = true,
                scratch = scratch,
                virtualFootpaths = virtualFootpaths,
                useRangeBestPruning = false,
                recordRangeBest = false,
                effMaxDelayOverride = effMaxDelaySec,
                effMaxEarlyOverride = effMaxEarlySec,
                coreNsOut = coreAcc,
                paretoNsOut = paretoAcc,
                deferFinalRanking = true,
                relaxBestTransferWait = true
            )
            val tAccept0 = System.nanoTime()
            for (cand in fallbackBatch) {
                acceptUpcomingRaw(cand)
            }
            paretoAcc[0] += (System.nanoTime() - tAccept0)
        }

        // Этап 2: Если в базовом окне Range-RAPTOR набралось меньше целевых уникальных отправлений или
        // уникальных финальных рейсов (`distinctLastTrips < limit`, например пригородный автобус ходит раз в 20–30 мин
        // при частых городских подвозах) — продолжаем сканирование до maxWindowEnd (без rangeBest-ограничения).
        // Важно: если Этап 1 не нашёл ни одного маршрута или оставил дыру > MAX_UPCOMING_JUMP_SEC до rangeWindowEnd
        // (например, пригородные стыковки после 09:31 были отсечены в Stage 1), продолжаем с `afterLatest`,
        // а не перепрыгиваем сразу на 3.5 часа вперёд.
        val latestOriginDepInWindow = collectedByRouteKey.values.maxOfOrNull { it.departureTimeSec }
        val afterLatestOriginDep = (latestOriginDepInWindow ?: (effectiveSearchStart - 60)) + 60
        var cursorTime = if (collectedByRouteKey.isEmpty()) {
            if (!fastFirstPass && isNightWindow && rangeProbeTimes.isNotEmpty()) {
                rangeWindowEnd + 60
            } else {
                effectiveSearchStart
            }
        } else if (rangeProbeTimes.isNotEmpty() && (rangeWindowEnd + 60) - afterLatestOriginDep <= MAX_UPCOMING_JUMP_SEC) {
            maxOf(rangeWindowEnd + 60, afterLatestOriginDep)
        } else {
            afterLatestOriginDep
        }
        var iterations = 0
        var stagnantIterations = 0
        var consecutiveEmptyStage2 = 0
        val maxIterations = maxStage2IterationsOverride ?: if (fastFirstPass) {
            0
        } else if (isEvening) {
            EVENING_MAX_TIMELINE_ITERATIONS
        } else {
            MAX_TIMELINE_ITERATIONS
        }

        while (
            (distinctFirstTrips.size < stage2Target || distinctLastTrips.size < stage2LastTripTarget) &&
            cursorTime <= maxWindowEnd &&
            iterations < maxIterations
        ) {
            iterations++
            val batch = searchDiverseRawAtTime(
                data = data,
                query = resolved,
                departureTimeSec = cursorTime,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = collectedByRouteKey.isEmpty() && iterations == 1,
                skipTramAlt = hasTramOnlySoFar,
                skipBusAlt = hasBusOnlySoFar,
                scratch = scratch,
                virtualFootpaths = virtualFootpaths,
                useRangeBestPruning = false,
                recordRangeBest = false,
                effMaxDelayOverride = effMaxDelaySec,
                effMaxEarlyOverride = effMaxEarlySec,
                coreNsOut = coreAcc,
                paretoNsOut = paretoAcc,
                deferFinalRanking = true
            )
            if (batch.isEmpty()) {
                consecutiveEmptyStage2++
                if (consecutiveEmptyStage2 >= 3 && collectedByRouteKey.isNotEmpty()) {
                    break
                }
                val emptyAdvanceSec = when {
                    consecutiveEmptyStage2 >= 3 -> 60 * 60
                    consecutiveEmptyStage2 == 2 -> 30 * 60
                    else -> EMPTY_STEP_SEC
                }
                val tNext0 = System.nanoTime()
                val nextDep = findNextOriginDepartureSec(
                    data = data,
                    query = resolved,
                    afterSec = cursorTime + emptyAdvanceSec,
                    maxEndSec = maxWindowEnd,
                    tripDelayByIdx = tripDelayByIdx,
                    tripSettings = tripSettings
                )
                coreAcc[0] += (System.nanoTime() - tNext0)
                cursorTime = if (nextDep != Int.MAX_VALUE) nextDep else break
                continue
            }
            consecutiveEmptyStage2 = 0

            val tAccept0 = System.nanoTime()
            val prevFirstTripCount = distinctFirstTrips.size
            val prevLastTripCount = distinctLastTrips.size
            var minOriginDepartureInBatch = Int.MAX_VALUE
            for (cand in batch) {
                if (cand.departureTimeSec < minOriginDepartureInBatch) {
                    minOriginDepartureInBatch = cand.departureTimeSec
                }
                acceptUpcomingRaw(cand)
            }
            paretoAcc[0] += (System.nanoTime() - tAccept0)

            val addedNewFinalWave = distinctLastTrips.size > prevLastTripCount
            val addedAnyNew = addedNewFinalWave || distinctFirstTrips.size > prevFirstTripCount
            if (addedAnyNew) {
                stagnantIterations = 0
            } else {
                stagnantIterations++
                if (stagnantIterations >= 3 && collectedByRouteKey.isNotEmpty()) {
                    break
                }
            }
            val rawNextCursor = when {
                addedNewFinalWave -> maxOf(cursorTime + 60, minOriginDepartureInBatch + 60)
                stagnantIterations >= 2 -> maxOf(cursorTime + 15 * 60, minOriginDepartureInBatch + 60)
                else -> maxOf(cursorTime + 5 * 60, minOriginDepartureInBatch + 60)
            }
            cursorTime = if (rawNextCursor - cursorTime > MAX_UPCOMING_JUMP_SEC) {
                val tNext0 = System.nanoTime()
                val nextDep = findNextOriginDepartureSec(
                    data = data,
                    query = resolved,
                    afterSec = cursorTime + 60,
                    maxEndSec = minOf(rawNextCursor, maxWindowEnd),
                    tripDelayByIdx = tripDelayByIdx,
                    tripSettings = tripSettings
                )
                coreAcc[0] += (System.nanoTime() - tNext0)
                if (nextDep != Int.MAX_VALUE && nextDep < rawNextCursor) {
                    minOf(nextDep, cursorTime + MAX_UPCOMING_JUMP_SEC)
                } else {
                    minOf(rawNextCursor, cursorTime + MAX_UPCOMING_JUMP_SEC)
                }
            } else {
                rawNextCursor
            }
        }

        val tPareto0 = System.nanoTime()
        val tripDeduped = deduplicateByTripChainRaw(collectedByRouteKey.values.toList())
        val maxTransferWaitSec = if (isEvening) {
            GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
        } else {
            GeneralizedCostRanker.DAY_MAX_TRANSFER_WAIT_SEC
        }
        val waitBounded = filterExcessiveTransferWaitRaw(tripDeduped, maxTransferWaitSec)
        recordRawDrops(tripDeduped, waitBounded, DropReason.TRANSFER_BUFFER, droppedTrace)
        val nonDeparted = filterDepartedRawInNowMode(
            data = data,
            candidates = waitBounded,
            nowSec = departureTimeSec,
            maxPastSec = GeneralizedCostRanker.DEFAULT_DEPARTED_CUTOFF_SEC,
            tripDelays = tripDelays
        )
        recordRawDrops(waitBounded, nonDeparted, DropReason.DEPARTED, droppedTrace)
        val rankedRaw = finalizeRawCandidates(
            data = data,
            candidates = nonDeparted,
            tripSettings = tripSettings,
            isEvening = isEvening,
            applyWaveOrdering = true,
            limit = maxOf(limit + 6, 18),
            droppedRawOut = droppedTrace
        )
        val paretoNs = paretoAcc[0] + (System.nanoTime() - tPareto0)

        return materializeAndFinalizeJourneys(
            data = data,
            query = resolved,
            rawCandidates = rankedRaw,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = limit,
            excludeIds = excludeIds,
            geoSearchNs = geoNs,
            raptorCoreNs = coreAcc[0],
            paretoBaseNs = paretoNs,
            isEvening = isEvening,
            sortChronologically = true,
            rawCountBeforeFinalize = tripDeduped.size,
            droppedTrace = droppedTrace
        )
    }

    /**
     * Поиск уже отъехавших маршрутов (до [beforeDepartureSec]) для подгрузки при прокрутке вверх.
     * Возвращает до [limit] маршрутов, отсортированных хронологически (от более ранних к более поздним).
     */
    fun searchEarlierJourneys(
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        targetStopId: String?,
        beforeDepartureSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = 5,
        excludeIds: Set<String> = emptySet(),
        originName: String = "GPS",
        targetLat: Double? = null,
        targetLon: Double? = null,
        targetName: String? = null,
        existingJourneys: List<TransitJourney> = emptyList()
    ): List<TransitJourney> {
        val isEvening = isEveningOrNight(beforeDepartureSec)
        val resolved = resolveGeneralQuery(
            data = data,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            originName = originName,
            targetStopId = targetStopId,
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = targetName,
            tripSettings = tripSettings,
            isEveningOrNight = isEvening,
            referenceTimeSec = beforeDepartureSec
        ) ?: return emptyList()

        val effectiveMaxTransfers = tripSettings.effectiveMaxTransfers
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)
        val existingIds = existingJourneys.mapTo(HashSet(existingJourneys.size * 2)) { it.id }
        val maxTransferWaitSec = if (isEvening) {
            GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
        } else {
            GeneralizedCostRanker.DAY_MAX_TRANSFER_WAIT_SEC
        }

        val collected = LinkedHashMap<String, TransitJourney>()
        val seenTripSignatures = HashSet<String>()
        val minSearchTime = (beforeDepartureSec - EARLIER_SEARCH_HORIZON_SEC).coerceAtLeast(0)

        var step = 1
        while (collected.size < limit && step <= MAX_EARLIER_STEPS) {
            val probeTime = (beforeDepartureSec - step * EARLIER_STEP_SEC).coerceAtLeast(minSearchTime)
            val rawBatch = searchDiverseRawAtTime(
                data = data,
                query = resolved,
                departureTimeSec = probeTime,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = step <= 3,
                scratch = scratch,
                virtualFootpaths = virtualFootpaths
            )
            val batch = materializeAndFinalizeJourneys(
                data = data,
                query = resolved,
                rawCandidates = rawBatch.take(maxOf(limit + 4, 15)),
                departureTimeSec = probeTime,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                limit = rawBatch.size.coerceAtLeast(1),
                excludeIds = excludeIds,
                geoSearchNs = 0L,
                raptorCoreNs = 0L,
                paretoBaseNs = 0L,
                isEvening = isEvening
            )
            var added = false
            for (journey in batch) {
                val sameOrEarlierDay = beforeDepartureSec > 86_400 || journey.transitDepartureTimeSec < 86_400
                if (sameOrEarlierDay &&
                    journey.departureTimeSec < beforeDepartureSec &&
                    journey.transitDepartureTimeSec < beforeDepartureSec &&
                    journey.id !in excludeIds
                ) {
                    val tripSig = journey.tripSignature()
                    if (tripSig !in seenTripSignatures) {
                        seenTripSignatures.add(tripSig)
                        collected[journey.id] = journey
                        added = true
                    }
                }
            }
            if (added) {
                val waitOk = GeneralizedCostRanker.filterExcessiveTransferWait(
                    journeys = collected.values.toList(),
                    maxTransferWaitSec = maxTransferWaitSec
                )
                val nonDominated = GeneralizedCostRanker.pruneStrictTemporalDominance(waitOk + existingJourneys)
                    .filter { it.id !in existingIds }
                collected.clear()
                for (j in nonDominated) {
                    collected[j.id] = j
                }
            }
            if (probeTime <= minSearchTime) break
            step++
        }

        // Досканирование до 00:00 через ночное окно, если за 3 часа не нашлось ни одного рейса (исключает перескок 05:11 -> 23:39)
        if (collected.isEmpty() && minSearchTime > 0) {
            var deepProbe = (minSearchTime - 1800).coerceAtLeast(0)
            while (collected.size < limit && deepProbe >= 0) {
                val deepEvening = isEveningOrNight(deepProbe)
                val rawBatch = searchDiverseRawAtTime(
                    data = data,
                    query = resolved,
                    departureTimeSec = deepProbe,
                    tripDelays = tripDelays,
                    tripDelayByIdx = tripDelayByIdx,
                    maxTransfers = effectiveMaxTransfers,
                    tripSettings = tripSettings,
                    runModalAlternatives = false,
                    scratch = scratch,
                    virtualFootpaths = virtualFootpaths
                )
                val batch = materializeAndFinalizeJourneys(
                    data = data,
                    query = resolved,
                    rawCandidates = rawBatch.take(maxOf(limit + 4, 15)),
                    departureTimeSec = deepProbe,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings,
                    limit = rawBatch.size.coerceAtLeast(1),
                    excludeIds = excludeIds,
                    geoSearchNs = 0L,
                    raptorCoreNs = 0L,
                    paretoBaseNs = 0L,
                    isEvening = deepEvening
                )
                for (journey in batch) {
                    val sameOrEarlierDay = beforeDepartureSec > 86_400 || journey.transitDepartureTimeSec < 86_400
                    if (sameOrEarlierDay &&
                        journey.departureTimeSec < beforeDepartureSec &&
                        journey.transitDepartureTimeSec < beforeDepartureSec &&
                        journey.id !in excludeIds
                    ) {
                        val tripSig = journey.tripSignature()
                        if (tripSig !in seenTripSignatures) {
                            seenTripSignatures.add(tripSig)
                            collected[journey.id] = journey
                        }
                    }
                }
                if (deepProbe == 0) break
                deepProbe = (deepProbe - 1800).coerceAtLeast(0)
            }
        }

        val finalClean = GeneralizedCostRanker.pruneStrictTemporalDominance(collected.values.toList() + existingJourneys)
            .filter { it.id !in existingIds }
        return finalClean
            .sortedWith(compareByDescending<TransitJourney> { it.departureTimeSec }.then(GeneralizedCostRanker.deterministicTieBreaker))
            .take(limit)
            .sortedWith(compareBy<TransitJourney> { it.departureTimeSec }.then(GeneralizedCostRanker.deterministicTieBreaker))
    }

    /**
     * Поиск маршрутов с прибытием НЕ ПОЗЖЕ [arriveByTimeSec] (режим «Прибытие к …»).
     * Возвращает до [limit] наиболее удобных рейсов (с самым поздним выездом, чтобы не выходить слишком рано),
     * отсортированных хронологически.
     */
    fun searchArrivingByJourneys(
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        targetStopId: String?,
        arriveByTimeSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = 5,
        originName: String = "GPS",
        targetLat: Double? = null,
        targetLon: Double? = null,
        targetName: String? = null
    ): List<TransitJourney> {
        val isEvening = isEveningOrNight(arriveByTimeSec)
        val resolved = resolveGeneralQuery(
            data = data,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            originName = originName,
            targetStopId = targetStopId,
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = targetName,
            tripSettings = tripSettings,
            isEveningOrNight = isEvening,
            referenceTimeSec = arriveByTimeSec
        ) ?: return emptyList()

        val effectiveMaxTransfers = tripSettings.effectiveMaxTransfers
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)
        val collected = LinkedHashMap<String, RawCandidate>()
        val seenTripSignatures = HashSet<String>()
        val minSearchTime = (arriveByTimeSec - EARLIER_SEARCH_HORIZON_SEC).coerceAtLeast(0)

        var step = 1
        while (step <= MAX_EARLIER_STEPS) {
            val probeTime = (arriveByTimeSec - step * EARLIER_STEP_SEC).coerceAtLeast(minSearchTime)
            val rawBatch = searchDiverseRawAtTime(
                data = data,
                query = resolved,
                departureTimeSec = probeTime,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = step <= 3,
                scratch = scratch,
                virtualFootpaths = virtualFootpaths
            )
            for (cand in rawBatch) {
                if (cand.arrivalTimeSec <= arriveByTimeSec && cand.tripSig !in seenTripSignatures) {
                    seenTripSignatures.add(cand.tripSig)
                    collected[cand.tripSig] = cand
                }
            }
            if (collected.size >= limit * 2 || probeTime <= minSearchTime) break
            step++
        }

        val materialized = materializeAndFinalizeJourneys(
            data = data,
            query = resolved,
            rawCandidates = collected.values.toList(),
            departureTimeSec = minSearchTime,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = maxOf(limit * 2, 15),
            geoSearchNs = 0L,
            raptorCoreNs = 0L,
            paretoBaseNs = 0L,
            isEvening = isEvening,
            maxArrivalSec = arriveByTimeSec
        )
        val bestArrivingBy = GeneralizedCostRanker.pruneStrictTemporalDominance(materialized)
            .sortedWith(compareByDescending<TransitJourney> { it.departureTimeSec }.then(GeneralizedCostRanker.deterministicTieBreaker))
            .take(limit)
        return GeneralizedCostRanker.sortChronologically(bestArrivingBy, tripSettings)
    }

    private fun hasPatternRouteTypeAtStops(
        data: RaptorSchedule,
        stopIndices: IntArray,
        isTramCheck: Boolean
    ): Boolean {
        for (s in stopIndices) {
            if (s !in 0 until data.stopCount) continue
            val pStart = data.stopPatternStart(s)
            val pEnd = data.stopPatternEnd(s)
            for (k in pStart until pEnd) {
                val rType = data.patternRouteType[data.stopPatternAt(k)]
                if (isTramCheck) {
                    if (rType == 0 || rType == 900) return true
                } else {
                    if (rType == 3 || rType == 700) return true
                }
            }
        }
        return false
    }

    private fun hasPatternRouteTypeAtOriginAccesses(
        data: RaptorSchedule,
        accesses: List<OriginAccess>,
        isTramCheck: Boolean
    ): Boolean {
        for (acc in accesses) {
            val s = acc.stopIdx
            if (s !in 0 until data.stopCount) continue
            val pStart = data.stopPatternStart(s)
            val pEnd = data.stopPatternEnd(s)
            for (k in pStart until pEnd) {
                val rType = data.patternRouteType[data.stopPatternAt(k)]
                if (isTramCheck) {
                    if (rType == 0 || rType == 900) return true
                } else {
                    if (rType == 3 || rType == 700) return true
                }
            }
        }
        return false
    }

    /**
     * Выполняет основной проход RAPTOR + опциональные модальные проходы (`TRAM_ONLY` / `BUS_ONLY`)
     * на легковесных примитивных кандидатах [RawCandidate] без материализации строк и полилиний.
     */
    private fun searchDiverseRawAtTime(
        data: RaptorSchedule,
        query: ResolvedQuery,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripDelayByIdx: IntArray? = null,
        maxTransfers: Int,
        tripSettings: TripSettings,
        runModalAlternatives: Boolean = true,
        skipTramAlt: Boolean = false,
        skipBusAlt: Boolean = false,
        scratch: RaptorScratch? = null,
        virtualFootpaths: Map<Int, List<VirtualCustomFootpath>> = emptyMap(),
        useRangeBestPruning: Boolean = false,
        recordRangeBest: Boolean = false,
        effMaxDelayOverride: Int = -1,
        effMaxEarlyOverride: Int = -1,
        coreNsOut: LongArray? = null,
        paretoNsOut: LongArray? = null,
        deferFinalRanking: Boolean = false,
        relaxBestTransferWait: Boolean = false,
        droppedRawOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<RawCandidate> {
        val candidates = ArrayList<RawCandidate>(8)
        val isEvening = isEveningOrNight(departureTimeSec)
        val eveningFootpathOverride = if (isEvening) EVENING_MAX_TRANSFER_WALK_METERS else null
        val activeScratch = scratch ?: RaptorScratch(data.stopCount, data.patternCount, maxTransfers + 1, PARETO_BAG_CAPACITY)

        val bestMaxWaitOverride = if (!relaxBestTransferWait && tripSettings.routePreference == RoutePreference.BEST && !isEvening) {
            BEST_MAX_TRANSFER_WAIT_SEC
        } else {
            null
        }
        val tCore1 = System.nanoTime()
        var primary = executeRaptorCore(
            data = data,
            query = query,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = maxTransfers,
            tripSettings = tripSettings,
            alternativeTag = JourneyAlternativeTag.STANDARD,
            maxFootpathMetersOverride = eveningFootpathOverride,
            maxTransferWaitSecOverride = bestMaxWaitOverride,
            scratch = activeScratch,
            virtualFootpaths = virtualFootpaths,
            useRangeBestPruning = useRangeBestPruning,
            recordRangeBest = recordRangeBest,
            effMaxDelayOverride = effMaxDelayOverride,
            effMaxEarlyOverride = effMaxEarlyOverride
        )
        val canRelaxBestOrConvenient = tripSettings.routePreference == RoutePreference.CONVENIENT || bestMaxWaitOverride != null
        if (primary.isEmpty() && !useRangeBestPruning && eveningFootpathOverride == null && canRelaxBestOrConvenient) {
            primary = executeRaptorCore(
                data = data,
                query = query,
                departureTimeSec = departureTimeSec,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = maxTransfers,
                tripSettings = tripSettings,
                alternativeTag = JourneyAlternativeTag.STANDARD,
                maxFootpathMetersOverride = MAX_TRANSFER_WALK_FASTEST_METERS,
                maxTransferWaitSecOverride = null,
                scratch = activeScratch,
                virtualFootpaths = virtualFootpaths,
                useRangeBestPruning = false,
                recordRangeBest = false,
                effMaxDelayOverride = effMaxDelayOverride,
                effMaxEarlyOverride = effMaxEarlyOverride
            )
        }
        if (coreNsOut != null) coreNsOut[0] += (System.nanoTime() - tCore1)
        candidates.addAll(primary)

        val primaryMinDep = primary.minOfOrNull { it.transitDepartureTimeSec }
        val maxAltDepSec = primaryMinDep?.let { it + MAX_MODAL_ALT_DELAY_SEC }
        val tramsEnabled = TransportMode.TRAM in tripSettings.enabledTransportModes
        val busesEnabled = TransportMode.BUS in tripSettings.enabledTransportModes && !tripSettings.excludeBuses

        if (runModalAlternatives && tramsEnabled && busesEnabled) {
            val hasTramOnly = skipTramAlt || candidates.any { it.allTram }
            val hasBusOnly = skipBusAlt || candidates.any { it.allNonRailBus }

            if (!hasTramOnly &&
                hasPatternRouteTypeAtOriginAccesses(data, query.originAccesses, isTramCheck = true) &&
                hasPatternRouteTypeAtStops(data, query.targetStopIndices, isTramCheck = true)
            ) {
                val tramSettings = tripSettings.copy(
                    enabledTransportModes = setOf(TransportMode.TRAM, TransportMode.NIGHT)
                        .intersect(tripSettings.enabledTransportModes),
                    excludeBuses = true
                )
                val tTram0 = System.nanoTime()
                val tramAlt = executeRaptorCore(
                    data = data,
                    query = query,
                    departureTimeSec = departureTimeSec,
                    tripDelays = tripDelays,
                    tripDelayByIdx = tripDelayByIdx,
                    maxTransfers = minOf(maxTransfers, 2),
                    tripSettings = tramSettings,
                    alternativeTag = JourneyAlternativeTag.TRAM_ONLY,
                    maxFootpathMetersOverride = eveningFootpathOverride,
                    maxTransferWaitSecOverride = bestMaxWaitOverride,
                    scratch = activeScratch,
                    virtualFootpaths = virtualFootpaths,
                    useRangeBestPruning = false,
                    recordRangeBest = false,
                    effMaxDelayOverride = effMaxDelayOverride,
                    effMaxEarlyOverride = effMaxEarlyOverride
                ).filter { maxAltDepSec == null || it.transitDepartureTimeSec <= maxAltDepSec }
                if (coreNsOut != null) coreNsOut[0] += (System.nanoTime() - tTram0)
                candidates.addAll(tramAlt)
            }

            if (!hasBusOnly &&
                hasPatternRouteTypeAtOriginAccesses(data, query.originAccesses, isTramCheck = false) &&
                hasPatternRouteTypeAtStops(data, query.targetStopIndices, isTramCheck = false)
            ) {
                val busSettings = tripSettings.copy(
                    enabledTransportModes = setOf(TransportMode.BUS, TransportMode.NIGHT)
                        .intersect(tripSettings.enabledTransportModes)
                )
                val tBus0 = System.nanoTime()
                val busAlt = executeRaptorCore(
                    data = data,
                    query = query,
                    departureTimeSec = departureTimeSec,
                    tripDelays = tripDelays,
                    tripDelayByIdx = tripDelayByIdx,
                    maxTransfers = minOf(maxTransfers, 1),
                    tripSettings = busSettings,
                    alternativeTag = JourneyAlternativeTag.BUS_ONLY,
                    maxFootpathMetersOverride = eveningFootpathOverride,
                    maxTransferWaitSecOverride = bestMaxWaitOverride,
                    scratch = activeScratch,
                    virtualFootpaths = virtualFootpaths,
                    useRangeBestPruning = false,
                    recordRangeBest = false,
                    effMaxDelayOverride = effMaxDelayOverride,
                    effMaxEarlyOverride = effMaxEarlyOverride
                ).filter { maxAltDepSec == null || it.transitDepartureTimeSec <= maxAltDepSec }
                if (coreNsOut != null) coreNsOut[0] += (System.nanoTime() - tBus0)
                candidates.addAll(busAlt)
            }
        }

        if (candidates.isEmpty()) return emptyList()

        val tPareto0 = System.nanoTime()
        val directDistMeters = GeoUtils.fastFlatDistanceMeters(
            query.originLat, query.originLon,
            query.targetLat, query.targetLon
        )

        val validCandidates = candidates.filter { c ->
            !hasRedundantSameLineTransferRaw(data, c) && !isAbsurdRawCandidate(data, c, query, directDistMeters, tripSettings)
        }
        val uniqueList = deduplicateByTripChainRaw(validCandidates)
        if (uniqueList.isEmpty()) {
            if (paretoNsOut != null) paretoNsOut[0] += (System.nanoTime() - tPareto0)
            return emptyList()
        }

        val maxTransferWaitSec = if (isEvening) {
            GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
        } else {
            GeneralizedCostRanker.DAY_MAX_TRANSFER_WAIT_SEC
        }
        val waitBounded = filterExcessiveTransferWaitRaw(uniqueList, maxTransferWaitSec)
        recordRawDrops(uniqueList, waitBounded, DropReason.TRANSFER_BUFFER, droppedRawOut)
        if (waitBounded.isEmpty()) {
            if (paretoNsOut != null) paretoNsOut[0] += (System.nanoTime() - tPareto0)
            return emptyList()
        }

        val noDetours = filterOutDetoursRaw(
            data = data,
            candidates = waitBounded,
            query = query,
            directDistMeters = directDistMeters,
            isEveningOrNight = isEvening
        )
        recordRawDrops(waitBounded, noDetours, DropReason.DETOUR_FILTER, droppedRawOut)
        if (noDetours.isEmpty()) {
            if (paretoNsOut != null) paretoNsOut[0] += (System.nanoTime() - tPareto0)
            return emptyList()
        }

        val out = if (deferFinalRanking) {
            noDetours
        } else {
            finalizeRawCandidates(
                data = data,
                candidates = noDetours,
                tripSettings = tripSettings,
                isEvening = isEvening,
                applyWaveOrdering = false,
                limit = noDetours.size,
                droppedRawOut = droppedRawOut
            )
        }
        if (paretoNsOut != null) paretoNsOut[0] += (System.nanoTime() - tPareto0)
        return out
    }

    private fun finalizeRawCandidates(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        tripSettings: TripSettings,
        isEvening: Boolean,
        applyWaveOrdering: Boolean,
        limit: Int,
        droppedRawOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<RawCandidate> {
        if (candidates.isEmpty()) return emptyList()

        val fastestArrival = candidates.minOf { it.arrivalTimeSec }
        val hasAdequateMax2 = candidates.any {
            it.transferCount <= 2 && it.arrivalTimeSec <= fastestArrival + THREE_TRANSFER_SUPPRESS_WINDOW_SEC
        }
        val withoutExcessive3Transfers = if (hasAdequateMax2) {
            candidates.filter { it.transferCount <= 2 }.ifEmpty { candidates }
        } else {
            candidates
        }

        val withoutMicroHops = withoutExcessive3Transfers.filter { cand ->
            if (cand.transferCount < 2 || cand.microHopCount == 0) {
                true
            } else {
                val hasCleanerAlternative = withoutExcessive3Transfers.any { other ->
                    other.transferCount < cand.transferCount &&
                        other.microHopCount == 0 &&
                        other.arrivalTimeSec <= cand.arrivalTimeSec + MICRO_HOP_MAX_EXTRA_ARRIVAL_SEC
                }
                !hasCleanerAlternative
            }
        }.ifEmpty { withoutExcessive3Transfers }

        val simpleOptions = withoutMicroHops.filter { it.transferCount <= 1 }
        val transferFiltered = if (simpleOptions.isNotEmpty() && !isEvening) {
            when (tripSettings.routePreference) {
                RoutePreference.FASTEST -> {
                    val bestSimpleArrival = simpleOptions.minOf { it.arrivalTimeSec }
                    withoutMicroHops.filter { j ->
                        j.transferCount <= 1 ||
                            (j.hasRail && j.arrivalTimeSec <= bestSimpleArrival) ||
                            j.arrivalTimeSec <= bestSimpleArrival - FASTEST_TWO_TRANSFER_MIN_SAVING_SEC ||
                            (j.transferCount == 2 && shouldPreserveTwoTransferRaw(j, simpleOptions))
                    }
                }
                RoutePreference.BEST -> {
                    if (!tripSettings.avoidTransfers) {
                        withoutMicroHops.filter { j ->
                            j.transferCount <= 1 ||
                                j.hasRail ||
                                j.isBusIntoCityTramToTram ||
                                (j.transferCount == 2 && shouldPreserveTwoTransferRaw(j, simpleOptions))
                        }
                    } else {
                        simpleOptions
                    }
                }
                RoutePreference.CONVENIENT -> {
                    if (!tripSettings.avoidTransfers) {
                        withoutMicroHops.filter { j ->
                            j.transferCount <= 1 ||
                                (j.transferCount == 2 && shouldPreserveTwoTransferRaw(
                                    candidate = j,
                                    simpleRoutes = simpleOptions,
                                    arrivalToleranceSec = CONVENIENT_TWO_TRANSFER_ARRIVAL_TOLERANCE_SEC
                                ))
                        }
                    } else {
                        simpleOptions
                    }
                }
            }
        } else {
            withoutMicroHops
        }

        recordRawDrops(candidates, transferFiltered, DropReason.TWO_TRANSFER_FILTER, droppedRawOut)

        val bestPerHubGroup = transferFiltered
            .groupBy { it.hubGroupKey }
            .values
            .map { group -> group.minWith(compareBy<RawCandidate> { scoreRawCandidate(data, it, tripSettings) }.then(rawTieBreaker(data))) }

        // Сначала убираем дальние посадки на тот же первый рейс, чтобы они не могли доминировать ближнюю в Парето
        val closerStopPreClean = pruneWalkAheadSameTripRaw(bestPerHubGroup)
        recordRawDrops(bestPerHubGroup, closerStopPreClean, DropReason.WALK_AHEAD_SAME_TRIP, droppedRawOut)
        val paretoDiverse = pruneStrictlyDominatedRaw(data, closerStopPreClean, tripSettings)
        recordRawDrops(closerStopPreClean, paretoDiverse, DropReason.STRICT_DOMINANCE, droppedRawOut)
        val chainDeduped = deduplicateLineChainsRaw(data, paretoDiverse, tripSettings)
        recordRawDrops(paretoDiverse, chainDeduped, DropReason.LINE_CHAIN_DEDUP, droppedRawOut)
        val tagged = chainDeduped.map { c ->
            if (c.alternativeTag == JourneyAlternativeTag.STANDARD && c.transferCount == 0 && chainDeduped.size > 1) {
                RawCandidate(
                    legs = c.legs,
                    departureTimeSec = c.departureTimeSec,
                    arrivalTimeSec = c.arrivalTimeSec,
                    transitDepartureTimeSec = c.transitDepartureTimeSec,
                    transferCount = c.transferCount,
                    totalWalkSec = c.totalWalkSec,
                    totalWalkMeters = c.totalWalkMeters,
                    initialWalkSec = c.initialWalkSec,
                    initialWalkMeters = c.initialWalkMeters,
                    finalWalkSec = c.finalWalkSec,
                    overshootPenaltySec = c.overshootPenaltySec,
                    firstTripIdx = c.firstTripIdx,
                    firstPatternIdx = c.firstPatternIdx,
                    lastTripIdx = c.lastTripIdx,
                    hasRail = c.hasRail,
                    allTram = c.allTram,
                    allNonRailBus = c.allNonRailBus,
                    isBusIntoCityTramToTram = c.isBusIntoCityTramToTram,
                    microHopCount = c.microHopCount,
                    inVehicleSec = c.inVehicleSec,
                    alternativeTag = JourneyAlternativeTag.DIRECT,
                    tripSig = c.tripSig,
                    hubGroupKey = c.hubGroupKey,
                    lineChainSig = c.lineChainSig,
                    singlePassMs = c.singlePassMs
                )
            } else {
                c
            }
        }

        val directPreferred = applyDirectRoutePreferenceRaw(data, tagged, tripSettings)
        recordRawDrops(tagged, directPreferred, DropReason.DIRECT_PREFERENCE, droppedRawOut)
        val closerStopClean = pruneWalkAheadSameTripRaw(directPreferred)
        recordRawDrops(directPreferred, closerStopClean, DropReason.WALK_AHEAD_SAME_TRIP, droppedRawOut)
        val temporalClean = pruneStrictTemporalDominanceRaw(data, closerStopClean)
        recordRawDrops(closerStopClean, temporalClean, DropReason.STRICT_DOMINANCE, droppedRawOut)
        val perTripLimited = limitVariantsPerFirstTripRaw(data, temporalClean, tripSettings)
        recordRawDrops(temporalClean, perTripLimited, DropReason.FIRST_TRIP_LIMIT, droppedRawOut)
        val ordered = if (applyWaveOrdering) {
            orderRawChronologically(data, perTripLimited, tripSettings)
        } else {
            perTripLimited
        }
        return ordered.take(limit)
    }

    private fun rawTieBreaker(data: RaptorSchedule): Comparator<RawCandidate> = compareBy<RawCandidate>(
        { it.transitDepartureTimeSec },
        { it.arrivalTimeSec },
        { it.transferCount },
        { it.totalWalkSec },
        { it.firstTripIdx },
        { if (it.firstPatternIdx >= 0) data.patternRouteShortName[it.firstPatternIdx] else "" }
    )

    private fun scoreRawCandidate(
        data: RaptorSchedule,
        cand: RawCandidate,
        settings: TripSettings
    ): Double {
        val coeff = GeneralizedCostRanker.coefficientsFor(settings.routePreference)
        val totalDurationMinutes = (cand.arrivalTimeSec - cand.departureTimeSec).coerceAtLeast(0) / 60.0
        val hasTransit = cand.firstTripIdx >= 0
        val nonFinalWalkMinutes = (cand.totalWalkSec - cand.finalWalkSec).coerceAtLeast(0) / 60.0
        val finalWalkMinutes = cand.finalWalkSec / 60.0
        val walkMinutes = cand.totalWalkSec / 60.0
        val inVehicleMinutes = cand.inVehicleSec / 60.0
        val waitMinutes = (totalDurationMinutes - walkMinutes - inVehicleMinutes).coerceAtLeast(0.0)
        val finalWalkMultiplier = when {
            !hasTransit -> coeff.walkMultiplier
            settings.routePreference == RoutePreference.BEST -> RoutingConfig.FINAL_WALK_WEIGHT
            settings.routePreference == RoutePreference.CONVENIENT -> maxOf(coeff.walkMultiplier, RoutingConfig.FINAL_WALK_WEIGHT)
            else -> coeff.walkMultiplier
        }
        var base = inVehicleMinutes * RoutingConfig.IN_VEHICLE_WEIGHT +
            waitMinutes * RoutingConfig.WAITING_AT_STOP_WEIGHT +
            nonFinalWalkMinutes * coeff.walkMultiplier +
            finalWalkMinutes * finalWalkMultiplier +
            coeff.transferPenaltyMinutes * cand.transferCount +
            cand.overshootPenaltySec / 60.0

        if (settings.avoidTransfers) base += cand.transferCount * 10.0
        if (settings.preferredLines.isNotEmpty()) {
            var prefMatches = 0
            for (l in cand.legs) {
                if (l.isTransit && settings.isLinePreferred(data.patternRouteShortName[l.patternIdx])) {
                    prefMatches++
                }
            }
            base -= prefMatches * 1.5
        }
        if (cand.hasRail && RoutingConfig.RAIL_MODE_BONUS_SEC > 0) {
            base -= RoutingConfig.RAIL_MODE_BONUS_SEC / 60.0
        } else if (hasTransit && cand.allTram && RoutingConfig.TRAM_MODE_BONUS_SEC > 0) {
            base -= RoutingConfig.TRAM_MODE_BONUS_SEC / 60.0
        }
        if (settings.customTransfers.isNotEmpty() && GeneralizedCostRanker.CUSTOM_TRANSFER_BONUS_SEC > 0) {
            val matches = countMatchingCustomTransfersRaw(data, cand, settings.customTransfers)
            if (matches > 0) {
                base -= matches * (GeneralizedCostRanker.CUSTOM_TRANSFER_BONUS_SEC / 60.0)
            }
        }
        val microHopPenalty = cand.microHopCount * if (cand.transferCount >= 2) 6.0 else 3.0
        return base + microHopPenalty
    }

    private fun countMatchingCustomTransfersRaw(
        data: RaptorSchedule,
        cand: RawCandidate,
        customTransfers: List<CustomTransfer>
    ): Int {
        if (customTransfers.isEmpty() || cand.transferCount < 1) return 0
        var prevTransit: RawLeg? = null
        var matches = 0
        for (l in cand.legs) {
            if (!l.isTransit) continue
            val prev = prevTransit
            if (prev != null && isCustomTransferPairRaw(data, prev, l, customTransfers)) {
                matches++
            }
            prevTransit = l
        }
        return matches
    }

    private fun isBetterSameTripChainRaw(candidate: RawCandidate, existing: RawCandidate): Boolean {
        if (candidate.initialWalkSec != existing.initialWalkSec) {
            return candidate.initialWalkSec < existing.initialWalkSec
        }
        if (candidate.initialWalkMeters != existing.initialWalkMeters) {
            return candidate.initialWalkMeters < existing.initialWalkMeters
        }
        if (candidate.departureTimeSec != existing.departureTimeSec) {
            return candidate.departureTimeSec > existing.departureTimeSec
        }
        val extraWeight = (RoutingConfig.FINAL_WALK_WEIGHT - 1.0).coerceAtLeast(0.0)
        val candEffArr = candidate.arrivalTimeSec +
            (candidate.finalWalkSec * extraWeight).toInt() +
            candidate.overshootPenaltySec
        val existEffArr = existing.arrivalTimeSec +
            (existing.finalWalkSec * extraWeight).toInt() +
            existing.overshootPenaltySec
        if (candEffArr != existEffArr) return candEffArr < existEffArr
        if (candidate.arrivalTimeSec != existing.arrivalTimeSec) {
            return candidate.arrivalTimeSec < existing.arrivalTimeSec
        }
        if (candidate.totalWalkSec != existing.totalWalkSec) {
            return candidate.totalWalkSec < existing.totalWalkSec
        }
        if (candidate.totalWalkMeters != existing.totalWalkMeters) {
            return candidate.totalWalkMeters < existing.totalWalkMeters
        }
        return candidate.firstTripIdx < existing.firstTripIdx
    }

    private fun deduplicateByTripChainRaw(candidates: List<RawCandidate>): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        val bestByTripChain = LinkedHashMap<String, RawCandidate>(candidates.size)
        for (cand in candidates) {
            val existing = bestByTripChain[cand.tripSig]
            if (existing == null || isBetterSameTripChainRaw(cand, existing)) {
                bestByTripChain[cand.tripSig] = cand
            }
        }
        return bestByTripChain.values.toList()
    }

    private fun filterExcessiveTransferWaitRaw(
        candidates: List<RawCandidate>,
        maxTransferWaitSec: Int
    ): List<RawCandidate> {
        return candidates.filter { cand ->
            if (cand.transferCount < 1) return@filter true
            var prevEnd = -1
            var ok = true
            for (l in cand.legs) {
                if (!l.isTransit) continue
                if (prevEnd >= 0 && (l.startTimeSec - prevEnd) > maxTransferWaitSec) {
                    ok = false
                    break
                }
                prevEnd = l.endTimeSec
            }
            ok
        }
    }

    private fun filterDepartedRawInNowMode(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        nowSec: Int,
        maxPastSec: Int,
        tripDelays: Map<String, Int>
    ): List<RawCandidate> {
        val cutoffSec = nowSec - maxPastSec
        return candidates.filter { cand ->
            val firstTransit = cand.legs.firstOrNull { it.isTransit }
                ?: return@filter cand.transitDepartureTimeSec >= cutoffSec
            val firstStopIdx = data.patternStopAt(firstTransit.patternIdx, firstTransit.boardPos)
            val schedDep = data.tripDepartureAt(firstTransit.tripIdx, firstTransit.boardPos) + firstTransit.overnightShift
            val delay = if (tripDelays.isEmpty()) 0 else {
                val tid = data.tripId(firstTransit.tripIdx)
                tripDelays[tid] ?: tripDelays[TransitGraphBuilder.stripOvernightPrefix(tid)] ?: firstTransit.delaySec
            }
            val predictedDep = schedDep + delay
            if (predictedDep - nowSec >= -DepartureStatusResolver.STATIC_DEPARTURE_GRACE_SEC) {
                true
            } else {
                predictedDep >= cutoffSec || (firstStopIdx >= 0 && predictedDep >= nowSec - DepartureStatusResolver.SPATIAL_LOCK_GRACE_SEC)
            }
        }
    }

    private fun hasRedundantSameLineTransferRaw(data: RaptorSchedule, cand: RawCandidate): Boolean {
        if (cand.transferCount < 1) return false
        var prevName: String? = null
        for (l in cand.legs) {
            if (!l.isTransit) continue
            val name = data.patternRouteShortName[l.patternIdx]
            if (prevName != null && prevName.equals(name, ignoreCase = true)) return true
            prevName = name
        }
        return false
    }

    private fun isAbsurdRawCandidate(
        data: RaptorSchedule,
        cand: RawCandidate,
        query: ResolvedQuery,
        directDistMeters: Double,
        tripSettings: TripSettings
    ): Boolean {
        var firstBoardIdx = -1
        var lastAlightIdx = -1
        for (l in cand.legs) {
            if (!l.isTransit) continue
            val bIdx = data.patternStopAt(l.patternIdx, l.boardPos)
            val aIdx = data.patternStopAt(l.patternIdx, l.alightPos)
            if (data.stopGroupIds[bIdx] == data.stopGroupIds[aIdx] || bIdx == aIdx) {
                return true
            }
            val legDist = GeoUtils.fastFlatDistanceMeters(
                data.stopLats[bIdx], data.stopLons[bIdx],
                data.stopLats[aIdx], data.stopLons[aIdx]
            )
            if (legDist < MIN_TRANSIT_LEG_DISPLACEMENT_METERS) return true
            if (firstBoardIdx < 0) firstBoardIdx = bIdx
            lastAlightIdx = aIdx
        }
        if (firstBoardIdx < 0 || lastAlightIdx < 0) return true

        val netTransitDist = GeoUtils.fastFlatDistanceMeters(
            data.stopLats[firstBoardIdx], data.stopLons[firstBoardIdx],
            data.stopLats[lastAlightIdx], data.stopLons[lastAlightIdx]
        )
        if (netTransitDist < MIN_NET_TRANSIT_DISPLACEMENT_METERS) return true

        val distBoardToTarget = GeoUtils.fastFlatDistanceMeters(
            data.stopLats[firstBoardIdx], data.stopLons[firstBoardIdx],
            query.targetLat, query.targetLon
        )
        val distAlightToTarget = GeoUtils.fastFlatDistanceMeters(
            data.stopLats[lastAlightIdx], data.stopLons[lastAlightIdx],
            query.targetLat, query.targetLon
        )
        if (distAlightToTarget >= distBoardToTarget - MIN_PROGRESS_TOWARD_TARGET_METERS) return true

        val totalWalkMeters = cand.totalWalkMeters.toDouble()
        val usesCustomTransfer = tripSettings.customTransfers.isNotEmpty() &&
            countMatchingCustomTransfersRaw(data, cand, tripSettings.customTransfers) > 0
        if (totalWalkMeters > 0.0 && !usesCustomTransfer) {
            if (totalWalkMeters >= directDistMeters) return true
            if (directDistMeters - totalWalkMeters < MIN_WALK_SAVING_METERS) return true
            if (directDistMeters < SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS &&
                totalWalkMeters > directDistMeters * MAX_SHORT_TRIP_WALK_RATIO
            ) {
                return true
            }
            if (distAlightToTarget >= directDistMeters - MIN_PROGRESS_TOWARD_TARGET_METERS) return true
        }
        return false
    }

    private fun computeTravelledDistanceMetersRaw(
        data: RaptorSchedule,
        cand: RawCandidate,
        query: ResolvedQuery
    ): Double {
        var total = 0.0
        for (l in cand.legs) {
            if (!l.isTransit) {
                total += l.walkDistMeters
            } else {
                var prevIdx = data.patternStopAt(l.patternIdx, l.boardPos)
                for (pos in (l.boardPos + 1)..l.alightPos) {
                    val curIdx = data.patternStopAt(l.patternIdx, pos)
                    total += GeoUtils.fastFlatDistanceMeters(
                        data.stopLats[prevIdx], data.stopLons[prevIdx],
                        data.stopLats[curIdx], data.stopLons[curIdx]
                    )
                    prevIdx = curIdx
                }
            }
        }
        return total
    }

    private fun filterOutDetoursRaw(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        query: ResolvedQuery,
        directDistMeters: Double,
        isEveningOrNight: Boolean
    ): List<RawCandidate> {
        if (candidates.isEmpty()) return candidates
        if (candidates.size == 1) {
            val single = candidates[0]
            val travelled = computeTravelledDistanceMetersRaw(data, single, query)
            val extremeRatio = if (isEveningOrNight) 5.0 else 4.0
            if (directDistMeters >= 500.0 &&
                travelled > directDistMeters * extremeRatio &&
                travelled > directDistMeters + 1500.0
            ) {
                return emptyList()
            }
            return candidates
        }

        val bestDurationSec = candidates.minOf { (it.arrivalTimeSec - it.departureTimeSec).coerceAtLeast(60) }
        val bestArrivalSec = candidates.minOf { it.arrivalTimeSec }
        val hasDirectOption = candidates.any { it.transferCount == 0 }
        val durationRatio = if (isEveningOrNight) EVENING_MAX_DETOUR_DURATION_RATIO else MAX_DETOUR_DURATION_RATIO
        val extraSec = if (isEveningOrNight) EVENING_MAX_DETOUR_EXTRA_SEC else MAX_DETOUR_EXTRA_SEC
        val distanceRatio = if (isEveningOrNight) EVENING_MAX_DETOUR_DISTANCE_RATIO else MAX_DETOUR_DISTANCE_RATIO

        val kept = candidates.filter { j ->
            val durationSec = (j.arrivalTimeSec - j.departureTimeSec).coerceAtLeast(60)
            val travelledDist = computeTravelledDistanceMetersRaw(data, j, query)
            val isFastestArrival = j.arrivalTimeSec == bestArrivalSec
            if (isFastestArrival && (directDistMeters < 1000.0 || travelledDist <= directDistMeters * 3.5)) {
                return@filter true
            }
            val maxAllowedDuration = (bestDurationSec * durationRatio).toInt() + extraSec
            if (durationSec > maxAllowedDuration) return@filter false
            if (directDistMeters >= MIN_DIST_FOR_DETOUR_CHECK_METERS) {
                val maxRatio = when {
                    j.alternativeTag == JourneyAlternativeTag.TRAM_ONLY && j.transferCount > 0 && hasDirectOption ->
                        MAX_MODAL_DETOUR_RATIO
                    j.alternativeTag == JourneyAlternativeTag.BUS_ONLY && j.transferCount > 0 && hasDirectOption ->
                        MAX_MODAL_DETOUR_RATIO
                    else -> distanceRatio
                }
                if (travelledDist > directDistMeters * maxRatio) return@filter false
            }
            true
        }
        return kept.ifEmpty { listOf(candidates.minBy { it.arrivalTimeSec }) }
    }

    /**
     * Локальная проверка доминирования 2-пересадочного маршрута [candidate] относительно каждого
     * 0–1-пересадочного маршрута `s` из [simpleRoutes]:
     * 2-пересадочный маршрут сохраняется, если НЕ существует такого `s`, который доминирует его
     * по времени с допуском: `s.departureTimeSec >= candidate.departureTimeSec - departureToleranceSec`
     * (выход не раньше чем на 5 мин) И `s.arrivalTimeSec <= candidate.arrivalTimeSec + arrivalToleranceSec`
     * (прибытие не позже чем на 8 мин в `BEST`/`FASTEST`, либо на 15 мин в `CONVENIENT`).
     */
    private fun shouldPreserveTwoTransferRaw(
        candidate: RawCandidate,
        simpleRoutes: List<RawCandidate>,
        departureToleranceSec: Int = TWO_TRANSFER_DEPARTURE_TOLERANCE_SEC,
        arrivalToleranceSec: Int = FASTEST_TWO_TRANSFER_MIN_SAVING_SEC
    ): Boolean {
        if (simpleRoutes.isEmpty()) return true
        val locallyDominated = simpleRoutes.any { simple ->
            simple.departureTimeSec >= candidate.departureTimeSec - departureToleranceSec &&
                simple.arrivalTimeSec <= candidate.arrivalTimeSec + arrivalToleranceSec
        }
        return !locallyDominated
    }

    private fun pruneStrictlyDominatedRaw(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        settings: TripSettings
    ): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        val scores = DoubleArray(candidates.size) { scoreRawCandidate(data, candidates[it], settings) }
        val kept = ArrayList<RawCandidate>(candidates.size)
        for (i in candidates.indices) {
            val candidate = candidates[i]
            val candidateScore = scores[i]
            val candFirstRoute = if (candidate.firstPatternIdx >= 0) data.patternRouteShortName[candidate.firstPatternIdx] else ""
            var dominated = false
            for (j in candidates.indices) {
                if (i == j) continue
                val other = candidates[j]
                val otherScore = scores[j]
                val otherFirstRoute = if (other.firstPatternIdx >= 0) data.patternRouteShortName[other.firstPatternIdx] else ""
                val comparableWalk = GeneralizedCostRanker.walkBucket(other.totalWalkSec) <=
                    GeneralizedCostRanker.walkBucket(candidate.totalWalkSec)
                val preserveSameArrivalAlt = GeneralizedCostRanker.shouldPreserveSameArrivalAlternative(
                    dominatorDepartureSec = other.departureTimeSec,
                    dominatorArrivalSec = other.arrivalTimeSec,
                    dominatorTransferCount = other.transferCount,
                    dominatorFirstRoute = otherFirstRoute,
                    dominatorLineChain = other.lineChainSig,
                    victimDepartureSec = candidate.departureTimeSec,
                    victimArrivalSec = candidate.arrivalTimeSec,
                    victimTransferCount = candidate.transferCount,
                    victimFirstRoute = candFirstRoute,
                    victimLineChain = candidate.lineChainSig
                )
                if (!preserveSameArrivalAlt &&
                    other.departureTimeSec > candidate.departureTimeSec &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    GeneralizedCostRanker.isWalkAcceptableForTemporalDominance(
                        dominatorDepartureSec = other.departureTimeSec,
                        dominatorWalkSec = other.totalWalkSec,
                        victimDepartureSec = candidate.departureTimeSec,
                        victimWalkSec = candidate.totalWalkSec
                    ) &&
                    (comparableWalk || otherScore <= candidateScore)
                ) {
                    dominated = true; break
                }
                if (other.departureTimeSec >= candidate.departureTimeSec &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    other.transferCount < candidate.transferCount
                ) {
                    dominated = true; break
                }
                if (candidate.lastTripIdx >= 0 &&
                    candidate.lastTripIdx == other.lastTripIdx &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    other.transferCount < candidate.transferCount &&
                    (other.departureTimeSec >= candidate.departureTimeSec - 60 ||
                        (candidate.firstTripIdx >= 0 && candidate.firstTripIdx == other.firstTripIdx))
                ) {
                    dominated = true; break
                }
                val leavesStrictlyLater = other.transitDepartureTimeSec > candidate.transitDepartureTimeSec &&
                    other.departureTimeSec >= candidate.departureTimeSec
                val arrivesEarlierOrSame = other.arrivalTimeSec <= candidate.arrivalTimeSec
                if (!preserveSameArrivalAlt && leavesStrictlyLater && arrivesEarlierOrSame && comparableWalk) {
                    val directExceptions = candidate.transferCount == 0 &&
                        other.transferCount > 0 &&
                        (other.transitDepartureTimeSec - candidate.transitDepartureTimeSec) <= RoutingConfig.DIRECT_ADVANTAGE_THRESHOLD_SEC &&
                        candidateScore < otherScore &&
                        other.departureTimeSec <= candidate.departureTimeSec
                    if (!directExceptions) {
                        dominated = true; break
                    }
                }
                val leavesLaterOrSame = other.departureTimeSec >= candidate.departureTimeSec &&
                    other.transitDepartureTimeSec >= candidate.transitDepartureTimeSec
                val strictlyBetterTime = other.departureTimeSec > candidate.departureTimeSec ||
                    other.transitDepartureTimeSec > candidate.transitDepartureTimeSec ||
                    other.arrivalTimeSec < candidate.arrivalTimeSec
                val notMoreTransfers = other.transferCount <= candidate.transferCount
                if (!preserveSameArrivalAlt && leavesLaterOrSame && arrivesEarlierOrSame && strictlyBetterTime &&
                    notMoreTransfers && comparableWalk && otherScore <= candidateScore
                ) {
                    dominated = true; break
                }
            }
            if (!dominated) kept.add(candidate)
        }
        return kept.ifEmpty { candidates }
    }

    private fun deduplicateLineChainsRaw(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        settings: TripSettings
    ): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        val sorted = candidates.sortedWith(
            compareBy<RawCandidate>(
                { scoreRawCandidate(data, it, settings) },
                { it.arrivalTimeSec },
                { it.totalWalkSec }
            ).then(rawTieBreaker(data))
        )
        val kept = ArrayList<RawCandidate>(sorted.size)
        for (cand in sorted) {
            val isDup = kept.any { ex ->
                ex.lineChainSig == cand.lineChainSig &&
                    kotlin.math.abs(ex.transitDepartureTimeSec - cand.transitDepartureTimeSec) <= RoutingConfig.CHAIN_DEDUP_DEPARTURE_DIFF_SEC &&
                    kotlin.math.abs(ex.arrivalTimeSec - cand.arrivalTimeSec) < RoutingConfig.CHAIN_DEDUP_ARRIVAL_DIFF_SEC
            }
            if (!isDup) kept.add(cand)
        }
        return kept
    }

    private fun applyDirectRoutePreferenceRaw(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        settings: TripSettings
    ): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        val directRoutes = candidates.filter { it.transferCount == 0 }
        if (directRoutes.isEmpty()) {
            return candidates.sortedWith(
                compareBy<RawCandidate> { scoreRawCandidate(data, it, settings) }.then(rawTieBreaker(data))
            )
        }
        val filtered = ArrayList<RawCandidate>(candidates.size)
        val demoted = ArrayList<RawCandidate>()
        for (cand in candidates) {
            if (cand.transferCount == 0) {
                filtered.add(cand)
                continue
            }
            val candScore = scoreRawCandidate(data, cand, settings)
            val eclipsedByDirect = directRoutes.any { direct ->
                // Прямой рейс, ушедший РАНЬШЕ кандидата, не может вытеснять более поздний маршрут с пересадкой
                // (иначе частый прямой автобус раз в 15 мин вырезает все пересадки в промежутке между рейсами).
                if (direct.transitDepartureTimeSec < cand.transitDepartureTimeSec) return@any false
                val directScore = scoreRawCandidate(data, direct, settings)
                val arrivalGainSec = direct.arrivalTimeSec - cand.arrivalTimeSec
                val requiredGainSec = if (cand.transferCount == 1 && cand.allTram && direct.allNonRailBus) {
                    60
                } else {
                    RoutingConfig.DIRECT_ADVANTAGE_THRESHOLD_SEC
                }
                val sameDepWindow = (direct.transitDepartureTimeSec - cand.transitDepartureTimeSec) <= 10 * 60 ||
                    cand.arrivalTimeSec >= direct.arrivalTimeSec - requiredGainSec
                sameDepWindow &&
                    arrivalGainSec < requiredGainSec &&
                    candScore > directScore
            }
            if (eclipsedByDirect) {
                if (cand.alternativeTag == JourneyAlternativeTag.TRAM_ONLY ||
                    cand.alternativeTag == JourneyAlternativeTag.BUS_ONLY
                ) {
                    demoted.add(cand)
                }
            } else {
                filtered.add(cand)
            }
        }
        val tie = rawTieBreaker(data)
        val orderedMain = filtered.sortedWith(compareBy<RawCandidate> { scoreRawCandidate(data, it, settings) }.then(tie))
        return if (orderedMain.isNotEmpty()) {
            orderedMain + demoted.sortedWith(compareBy<RawCandidate> { scoreRawCandidate(data, it, settings) }.then(tie))
        } else {
            candidates.sortedWith(compareBy<RawCandidate> { scoreRawCandidate(data, it, settings) }.then(tie))
        }
    }

    /**
     * Строгая хронологическая сортировка кандидатов по минуте фактического отправления
     * с вторичным ключом `GeneralizedCost` при совпадении времени отправления до минуты.
     */
    private fun orderRawChronologically(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        settings: TripSettings
    ): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        return candidates.sortedWith(
            compareBy<RawCandidate>(
                { Math.floorDiv(it.transitDepartureTimeSec, 60) },
                { scoreRawCandidate(data, it, settings) },
                { it.transitDepartureTimeSec }
            ).then(rawTieBreaker(data))
        )
    }

    /**
     * Жёсткое правило выбора ближней остановки для одного и того же рейса (`firstTripIdx`):
     * если существует достижимый кандидат на том же `firstTripIdx` с меньшим пешим подходом,
     * более дальняя посадка безусловно удаляется.
     */
    private fun pruneWalkAheadSameTripRaw(candidates: List<RawCandidate>): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        return candidates.filter { cand ->
            if (cand.firstTripIdx < 0) return@filter true
            val eclipsed = candidates.any { other ->
                if (other === cand) return@any false
                if (other.firstTripIdx != cand.firstTripIdx) return@any false
                other.initialWalkSec < cand.initialWalkSec ||
                    (other.initialWalkSec == cand.initialWalkSec && other.initialWalkMeters < cand.initialWalkMeters)
            }
            !eclipsed
        }.ifEmpty { candidates }
    }

    private fun pruneStrictTemporalDominanceRaw(
        data: RaptorSchedule,
        candidates: List<RawCandidate>
    ): List<RawCandidate> {
        if (candidates.size <= 1) return candidates
        return candidates.filter { a ->
            val aFirstRoute = if (a.firstPatternIdx >= 0) data.patternRouteShortName[a.firstPatternIdx] else ""
            val dominated = candidates.any { b ->
                if (b === a) return@any false
                val bFirstRoute = if (b.firstPatternIdx >= 0) data.patternRouteShortName[b.firstPatternIdx] else ""
                val preserveSameArrivalAlt = GeneralizedCostRanker.shouldPreserveSameArrivalAlternative(
                    dominatorDepartureSec = b.departureTimeSec,
                    dominatorArrivalSec = b.arrivalTimeSec,
                    dominatorTransferCount = b.transferCount,
                    dominatorFirstRoute = bFirstRoute,
                    dominatorLineChain = b.lineChainSig,
                    victimDepartureSec = a.departureTimeSec,
                    victimArrivalSec = a.arrivalTimeSec,
                    victimTransferCount = a.transferCount,
                    victimFirstRoute = aFirstRoute,
                    victimLineChain = a.lineChainSig
                )
                if (!preserveSameArrivalAlt &&
                    b.departureTimeSec > a.departureTimeSec &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    GeneralizedCostRanker.isWalkAcceptableForTemporalDominance(
                        dominatorDepartureSec = b.departureTimeSec,
                        dominatorWalkSec = b.totalWalkSec,
                        victimDepartureSec = a.departureTimeSec,
                        victimWalkSec = a.totalWalkSec
                    )
                ) return@any true
                if (b.departureTimeSec >= a.departureTimeSec &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    b.transferCount < a.transferCount
                ) return@any true
                if (a.lastTripIdx >= 0 &&
                    a.lastTripIdx == b.lastTripIdx &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    b.transferCount < a.transferCount &&
                    (b.departureTimeSec >= a.departureTimeSec - 60 ||
                        (a.firstTripIdx >= 0 && a.firstTripIdx == b.firstTripIdx))
                ) return@any true
                false
            }
            !dominated
        }
    }

    private fun limitVariantsPerFirstTripRaw(
        data: RaptorSchedule,
        candidates: List<RawCandidate>,
        settings: TripSettings,
        maxPerFirstTrip: Int = 2
    ): List<RawCandidate> {
        if (candidates.size <= 1 || maxPerFirstTrip <= 0) return candidates
        val grouped = LinkedHashMap<Int, MutableList<Int>>(candidates.size)
        for (idx in candidates.indices) {
            grouped.getOrPut(candidates[idx].firstTripIdx) { ArrayList(2) }.add(idx)
        }
        val keptIdx = HashSet<Int>(candidates.size)
        for (indices in grouped.values) {
            if (indices.size <= maxPerFirstTrip) {
                keptIdx.addAll(indices)
                continue
            }
            val railIndices = ArrayList<Int>()
            val urbanIndices = ArrayList<Int>()
            for (idx in indices) {
                if (candidates[idx].hasRail) railIndices.add(idx) else urbanIndices.add(idx)
            }
            val byScore = compareBy<Int>(
                { scoreRawCandidate(data, candidates[it], settings) },
                { candidates[it].arrivalTimeSec },
                { candidates[it].transferCount },
                { candidates[it].totalWalkSec },
                { candidates[it].transitDepartureTimeSec },
                { candidates[it].firstTripIdx }
            )
            if (urbanIndices.isNotEmpty() && railIndices.isNotEmpty() && maxPerFirstTrip >= 2) {
                val bestUrban = urbanIndices.minWith(byScore)
                val bestRail = railIndices.minWith(
                    compareBy<Int>(
                        { candidates[it].arrivalTimeSec },
                        { scoreRawCandidate(data, candidates[it], settings) },
                        { candidates[it].transferCount },
                        { candidates[it].totalWalkSec },
                        { candidates[it].transitDepartureTimeSec },
                        { candidates[it].firstTripIdx }
                    )
                )
                keptIdx.add(bestUrban)
                keptIdx.add(bestRail)
            } else {
                indices.sortedWith(byScore).take(maxPerFirstTrip).forEach { keptIdx.add(it) }
            }
        }
        return candidates.filterIndexed { idx, _ -> idx in keptIdx }
    }

    private fun maxTransferWalkMeters(preference: RoutePreference): Int = when (preference) {
        RoutePreference.FASTEST -> MAX_TRANSFER_WALK_FASTEST_METERS
        RoutePreference.BEST -> MAX_TRANSFER_WALK_BEST_METERS
        RoutePreference.CONVENIENT -> MAX_TRANSFER_WALK_CONVENIENT_METERS
    }

    private fun findNearbyAccesses(
        data: RaptorSchedule,
        lat: Double,
        lon: Double,
        maxMeters: Double,
        tripSettings: TripSettings,
        maxStopGroups: Int = MAX_ACCESS_STOP_GROUPS,
        railOnly: Boolean = false,
        allowOutOfRadiusFallback: Boolean = true,
        maxRoadWalkMeters: Double? = null,
        maxWalkSeconds: Int? = null,
        excludedDiagnosticsOut: MutableList<OriginStopCandidateDiagnostic>? = null,
        usedOutOfRadiusFallbackOut: BooleanArray? = null
    ): List<OriginAccess> {
        val walkSpeed = tripSettings.walkingPace.speedMps
        val router = pedestrianRouter

        val allInRadius = ArrayList<Pair<Int, Double>>(48)
        val inRadiusStopSet = HashSet<Int>(64)
        data.forEachStopWithinRadius(lat, lon, maxMeters) { i, straightDist ->
            if (!tripSettings.isZoneAllowed(data.stopZones[i])) {
                if (excludedDiagnosticsOut != null) {
                    excludedDiagnosticsOut.add(
                        OriginStopCandidateDiagnostic(
                            stopId = data.stopIds[i],
                            stopName = data.stopNames[i],
                            straightDistanceMeters = straightDist.roundToInt(),
                            walkDistanceMeters = straightDist.roundToInt(),
                            walkTimeSeconds = GeoUtils.walkingTimeSeconds(straightDist, walkSpeed),
                            distanceSource = WalkDistanceSource.FALLBACK,
                            includedInSeeds = false,
                            availableDeparturesCount = 0,
                            earliestFeasibleDepartureSec = null,
                            waitTimeSeconds = null,
                            arrivalTimeSec = null,
                            transferCount = null,
                            generalizedCost = null,
                            exclusionReason = "EXCLUDED_ZONE(${data.stopZones[i]})"
                        )
                    )
                }
                return@forEachStopWithinRadius
            }
            if (railOnly && !data.stopIsRail[i]) return@forEachStopWithinRadius
            allInRadius.add(i to straightDist)
            inRadiusStopSet.add(i)
        }

        var usedOutOfRadiusFallback = false
        if (allowOutOfRadiusFallback && !railOnly && allInRadius.isEmpty() && data.stopCount > 0) {
            usedOutOfRadiusFallback = true
            val stopCount = data.stopCount
            var anyZoneAllowed = false
            for (i in 0 until stopCount) {
                if (tripSettings.isZoneAllowed(data.stopZones[i])) {
                    anyZoneAllowed = true
                    break
                }
            }
            // В пригородах подбираем до 6 ближайших уникальных остановочных групп (все платформы каждой),
            // чтобы захватить оба направления и ближайшую идеальную остановку вместо 3 случайных платформ.
            val minDistByGroup = HashMap<Int, Double>(128)
            val stopsByGroup = HashMap<Int, ArrayList<Pair<Int, Double>>>(128)
            for (i in 0 until stopCount) {
                if (anyZoneAllowed && !tripSettings.isZoneAllowed(data.stopZones[i])) continue
                val dSq = GeoUtils.fastFlatDistanceSqMeters(lat, lon, data.stopLats[i], data.stopLons[i])
                val gid = data.stopGroupIds[i]
                val prev = minDistByGroup[gid]
                if (prev == null || dSq < prev) minDistByGroup[gid] = dSq
                stopsByGroup.getOrPut(gid) { ArrayList(3) }.add(i to kotlin.math.sqrt(dSq))
            }
            val topGroupIds = minDistByGroup.entries
                .sortedBy { it.value }
                .take(6)
            for (entry in topGroupIds) {
                stopsByGroup[entry.key]?.forEach { pair ->
                    allInRadius.add(pair)
                    inRadiusStopSet.add(pair.first)
                }
            }
        }
        if (usedOutOfRadiusFallbackOut != null && usedOutOfRadiusFallbackOut.isNotEmpty()) {
            usedOutOfRadiusFallbackOut[0] = usedOutOfRadiusFallback
        }
        if (allInRadius.isEmpty()) return emptyList()

        // Ограничиваем предварительную выборку ближайшими релевантными остановками,
        // но гарантируем покрытие всех уникальных маршрутов (route_id / shortName) в пешем радиусе:
        // сначала берём ближайшую платформу (и её группу платформ) для каждой уникальной линии в радиусе ходьбы,
        // а затем добиваем оставшийся лимит ближайшими остановками.
        val boundedInRadius = if (!railOnly && allInRadius.size > RoutingConfig.MAX_ACCESS_PREFILTER_STOPS) {
            allInRadius.sortBy { it.second }
            val top = ArrayList<Pair<Int, Double>>(RoutingConfig.MAX_ACCESS_PREFILTER_STOPS + 16)
            val seen = HashSet<Int>(RoutingConfig.MAX_ACCESS_PREFILTER_STOPS * 2)
            val coveredRoutes = HashSet<String>(64)
            val selectedGroups = HashSet<Int>(32)

            // Проход 1: ближайшая платформа для каждой уникальной разрешённой линии в радиусе ходьбы
            for (pair in allInRadius) {
                val stopIdx = pair.first
                var bringsNewRoute = false
                val pStart = data.stopPatternStart(stopIdx)
                val pEnd = data.stopPatternEnd(stopIdx)
                for (k in pStart until pEnd) {
                    val p = data.stopPatternAt(k)
                    val shortName = data.patternRouteShortName[p]
                    if (!tripSettings.isLineAllowed(data.patternRouteType[p], shortName, data.patternAgency[p])) continue
                    if (shortName !in coveredRoutes) {
                        bringsNewRoute = true
                        break
                    }
                }
                if (bringsNewRoute) {
                    for (k in pStart until pEnd) {
                        val p = data.stopPatternAt(k)
                        val shortName = data.patternRouteShortName[p]
                        if (tripSettings.isLineAllowed(data.patternRouteType[p], shortName, data.patternAgency[p])) {
                            coveredRoutes.add(shortName)
                        }
                    }
                    if (seen.add(stopIdx)) {
                        top.add(pair)
                    }
                    selectedGroups.add(data.stopGroupIds[stopIdx])
                }
            }
            // Подтягиваем встречные платформы выбранных групп (чтобы не потерять нужное направление)
            for (pair in allInRadius) {
                val stopIdx = pair.first
                if (data.stopGroupIds[stopIdx] in selectedGroups && seen.add(stopIdx)) {
                    top.add(pair)
                }
            }
            // Проход 2: добиваем оставшийся лимит ближайшими остановками
            for (pair in allInRadius) {
                if (top.size >= RoutingConfig.MAX_ACCESS_PREFILTER_STOPS) break
                if (seen.add(pair.first)) {
                    top.add(pair)
                }
            }
            // Проход 3: сохраняем все ж/д станции в радиусе
            for (pair in allInRadius) {
                if (data.stopIsRail[pair.first] && seen.add(pair.first)) {
                    top.add(pair)
                }
            }
            top
        } else {
            allInRadius
        }

        val penaltyFactor = RoutingConfig.STOP_ACCESS_GRAPH_PENALTY_FACTOR
        val learnedWalks = walkShortcutRepository?.getCachedLearnedWalkTimes(lat, lon).orEmpty()

        fun computeAccessesForPairs(pairs: List<Pair<Int, Double>>): ArrayList<OriginAccess> {
            val computed = ArrayList<OriginAccess>(pairs.size)
            if (router != null) {
                var maxPairStraight = maxMeters
                val targets = ArrayList<Pair<Double, Double>>(pairs.size)
                for ((idx, straightDist) in pairs) {
                    if (straightDist > maxPairStraight) maxPairStraight = straightDist
                    targets.add(data.stopLats[idx] to data.stopLons[idx])
                }
                val estimates = router.computeMultiSourceWalkEstimates(
                    fromLat = lat,
                    fromLon = lon,
                    targets = targets,
                    walkingSpeedMps = walkSpeed,
                    maxStraightMeters = maxPairStraight
                )
                for (i in pairs.indices) {
                    val (idx, _) = pairs[i]
                    val est = estimates[i]
                    val graphWalkSec = if (penaltyFactor == 1.0) {
                        est.durationSeconds
                    } else {
                        (est.durationSeconds * penaltyFactor).roundToInt().coerceAtLeast(1)
                    }
                    val learnedSec = learnedWalks[data.stopIds[idx]]
                    val usedLearned = learnedSec != null && learnedSec in 10 until graphWalkSec
                    val walkSec = if (usedLearned) learnedSec!! else graphWalkSec
                    val source = if (usedLearned) WalkDistanceSource.LEARNED_SHORTCUT else est.source
                    computed.add(
                        OriginAccess(
                            stopIdx = idx,
                            walkSeconds = walkSec,
                            distanceMeters = est.distanceMeters,
                            straightDistanceMeters = est.straightMeters,
                            distanceSource = source
                        )
                    )
                }
            } else {
                for ((idx, straightDist) in pairs) {
                    val rawWalkSec = GeoUtils.walkingTimeSeconds(straightDist, walkSpeed)
                    val graphWalkSec = if (penaltyFactor == 1.0) {
                        rawWalkSec
                    } else {
                        (rawWalkSec * penaltyFactor).roundToInt().coerceAtLeast(1)
                    }
                    val learnedSec = learnedWalks[data.stopIds[idx]]
                    val usedLearned = learnedSec != null && learnedSec in 10 until graphWalkSec
                    val walkSec = if (usedLearned) learnedSec!! else graphWalkSec
                    val source = if (usedLearned) WalkDistanceSource.LEARNED_SHORTCUT else WalkDistanceSource.FALLBACK
                    val distInt = straightDist.roundToInt().coerceAtLeast(1)
                    computed.add(
                        OriginAccess(
                            stopIdx = idx,
                            walkSeconds = walkSec,
                            distanceMeters = distInt,
                            straightDistanceMeters = distInt,
                            distanceSource = source
                        )
                    )
                }
            }
            return computed
        }

        val allAccesses = computeAccessesForPairs(boundedInRadius)

        // Защита от пограничной потери ближайшей по дороге остановки:
        // если все остановки внутри прямой окружности `maxMeters` фактически требуют пешего пути > `maxMeters`
        // (например, остановка C в 1150 м по прямой, но 1600 м по дорогам, а остановка B в 1220 м по прямой и 1220 м по дороге),
        // расширяем прямой поиск до фактического минимального пешего расстояния, чтобы не потерять B.
        if (allowOutOfRadiusFallback && !railOnly && !usedOutOfRadiusFallback && router != null) {
            val minFoundRoadMeters = allAccesses.minOfOrNull { it.distanceMeters }
            if (minFoundRoadMeters != null && minFoundRoadMeters > maxMeters) {
                val expandedCap = maxRoadWalkMeters ?: RoutingConfig.NIGHT_MAX_WALK_METERS
                val expandedRadius = minOf(minFoundRoadMeters.toDouble(), expandedCap)
                if (expandedRadius > maxMeters + 1.0) {
                    val extraPairs = ArrayList<Pair<Int, Double>>(16)
                    data.forEachStopWithinRadius(lat, lon, expandedRadius) { i, straightDist ->
                        if (i in inRadiusStopSet) return@forEachStopWithinRadius
                        if (!tripSettings.isZoneAllowed(data.stopZones[i])) return@forEachStopWithinRadius
                        extraPairs.add(i to straightDist)
                    }
                    if (extraPairs.isNotEmpty()) {
                        val extraAccesses = computeAccessesForPairs(extraPairs)
                        for (acc in extraAccesses) {
                            if (acc.distanceMeters <= minFoundRoadMeters) {
                                allAccesses.add(acc)
                            } else if (excludedDiagnosticsOut != null) {
                                excludedDiagnosticsOut.add(
                                    OriginStopCandidateDiagnostic(
                                        stopId = data.stopIds[acc.stopIdx],
                                        stopName = data.stopNames[acc.stopIdx],
                                        straightDistanceMeters = acc.straightDistanceMeters,
                                        walkDistanceMeters = acc.distanceMeters,
                                        walkTimeSeconds = acc.walkSeconds,
                                        distanceSource = acc.distanceSource,
                                        includedInSeeds = false,
                                        availableDeparturesCount = 0,
                                        earliestFeasibleDepartureSec = null,
                                        waitTimeSeconds = null,
                                        arrivalTimeSec = null,
                                        transferCount = null,
                                        generalizedCost = null,
                                        exclusionReason = "OUT_OF_SEARCH_RADIUS(${acc.distanceMeters}m > ${minFoundRoadMeters}m)"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val filteredAccesses = if ((maxRoadWalkMeters != null || maxWalkSeconds != null) && !usedOutOfRadiusFallback) {
            val kept = ArrayList<OriginAccess>(allAccesses.size)
            val keptGroupIds = HashSet<Int>(32)
            val rejected = ArrayList<OriginAccess>(16)
            for (acc in allAccesses) {
                val roadOk = maxRoadWalkMeters == null || acc.distanceMeters <= maxRoadWalkMeters
                val timeOk = maxWalkSeconds == null || acc.walkSeconds <= maxWalkSeconds
                if (roadOk && timeOk) {
                    kept.add(acc)
                    keptGroupIds.add(data.stopGroupIds[acc.stopIdx])
                } else {
                    rejected.add(acc)
                }
            }
            // Если одна платформа остановочной группы прошла пеший лимит (например, в сторону центра),
            // сохраняем также встречные платформы той же самой группы (через дорогу, до +120 с / +120 м),
            // чтобы не терять высадку/посадку нужного направления на пограничных адресах.
            if (kept.isNotEmpty() && rejected.isNotEmpty()) {
                val siblingTimeCap = maxWalkSeconds?.let { it + SIBLING_PLATFORM_WALK_GRACE_SEC }
                val siblingRoadCap = maxRoadWalkMeters?.let { it + SIBLING_PLATFORM_ROAD_GRACE_METERS }
                for (acc in rejected) {
                    val gid = data.stopGroupIds[acc.stopIdx]
                    val siblingAllowed = gid in keptGroupIds &&
                        (siblingTimeCap == null || acc.walkSeconds <= siblingTimeCap) &&
                        (siblingRoadCap == null || acc.distanceMeters <= siblingRoadCap)
                    if (siblingAllowed) {
                        kept.add(acc)
                    } else if (excludedDiagnosticsOut != null) {
                        val timeOk = maxWalkSeconds == null || acc.walkSeconds <= maxWalkSeconds
                        val reason = if (!timeOk) {
                            "EXCEEDED_WALK_TIME_LIMIT(${acc.walkSeconds}s > ${maxWalkSeconds}s)"
                        } else {
                            "EXCEEDED_ROAD_WALK_CAP(${acc.distanceMeters}m > ${maxRoadWalkMeters?.toInt()}m)"
                        }
                        excludedDiagnosticsOut.add(
                            OriginStopCandidateDiagnostic(
                                stopId = data.stopIds[acc.stopIdx],
                                stopName = data.stopNames[acc.stopIdx],
                                straightDistanceMeters = acc.straightDistanceMeters,
                                walkDistanceMeters = acc.distanceMeters,
                                walkTimeSeconds = acc.walkSeconds,
                                distanceSource = acc.distanceSource,
                                includedInSeeds = false,
                                availableDeparturesCount = 0,
                                earliestFeasibleDepartureSec = null,
                                waitTimeSeconds = null,
                                arrivalTimeSec = null,
                                transferCount = null,
                                generalizedCost = null,
                                exclusionReason = reason
                            )
                        )
                    }
                }
            } else if (excludedDiagnosticsOut != null) {
                for (acc in rejected) {
                    val timeOk = maxWalkSeconds == null || acc.walkSeconds <= maxWalkSeconds
                    val reason = if (!timeOk) {
                        "EXCEEDED_WALK_TIME_LIMIT(${acc.walkSeconds}s > ${maxWalkSeconds}s)"
                    } else {
                        "EXCEEDED_ROAD_WALK_CAP(${acc.distanceMeters}m > ${maxRoadWalkMeters?.toInt()}m)"
                    }
                    excludedDiagnosticsOut.add(
                        OriginStopCandidateDiagnostic(
                            stopId = data.stopIds[acc.stopIdx],
                            stopName = data.stopNames[acc.stopIdx],
                            straightDistanceMeters = acc.straightDistanceMeters,
                            walkDistanceMeters = acc.distanceMeters,
                            walkTimeSeconds = acc.walkSeconds,
                            distanceSource = acc.distanceSource,
                            includedInSeeds = false,
                            availableDeparturesCount = 0,
                            earliestFeasibleDepartureSec = null,
                            waitTimeSeconds = null,
                            arrivalTimeSec = null,
                            transferCount = null,
                            generalizedCost = null,
                            exclusionReason = reason
                        )
                    )
                }
            }
            // Также подтягиваем встречные платформы тех же групп, оказавшиеся чуть за границей прямого радиуса maxMeters
            if (kept.isNotEmpty() && !railOnly) {
                val presentStops = HashSet<Int>(allAccesses.size * 2)
                for (acc in allAccesses) presentStops.add(acc.stopIdx)
                val extraSiblingPairs = ArrayList<Pair<Int, Double>>(8)
                val checkedGroups = HashSet<Int>(keptGroupIds.size * 2)
                val maxSiblingStraight = maxMeters + SIBLING_PLATFORM_ROAD_GRACE_METERS
                for (acc in kept) {
                    val gid = data.stopGroupIds[acc.stopIdx]
                    if (!checkedGroups.add(gid)) continue
                    val siblings = data.findSiblingStopIndices(data.stopIds[acc.stopIdx])
                    for (sibIdx in siblings) {
                        if (sibIdx in presentStops) continue
                        if (!tripSettings.isZoneAllowed(data.stopZones[sibIdx])) continue
                        val straight = GeoUtils.haversineMeters(lat, lon, data.stopLats[sibIdx], data.stopLons[sibIdx])
                        if (straight <= maxSiblingStraight) {
                            presentStops.add(sibIdx)
                            extraSiblingPairs.add(sibIdx to straight)
                        }
                    }
                }
                if (extraSiblingPairs.isNotEmpty()) {
                    val siblingTimeCap = maxWalkSeconds?.let { it + SIBLING_PLATFORM_WALK_GRACE_SEC }
                    val siblingRoadCap = maxRoadWalkMeters?.let { it + SIBLING_PLATFORM_ROAD_GRACE_METERS }
                    for (sibAcc in computeAccessesForPairs(extraSiblingPairs)) {
                        val siblingAllowed =
                            (siblingTimeCap == null || sibAcc.walkSeconds <= siblingTimeCap) &&
                                (siblingRoadCap == null || sibAcc.distanceMeters <= siblingRoadCap)
                        if (siblingAllowed) {
                            kept.add(sibAcc)
                        }
                    }
                }
            }
            if (kept.isNotEmpty()) {
                kept
            } else if (allowOutOfRadiusFallback) {
                // Если все остановки в радиусе по прямой превысили пеший лимит, сохраняем ближайшие вместо пустого результата
                allAccesses.sortedWith(compareBy<OriginAccess>({ it.walkSeconds }, { it.distanceMeters })).take(6)
            } else {
                emptyList()
            }
        } else {
            allAccesses
        }
        if (filteredAccesses.isEmpty()) return emptyList()

        val byGroup = HashMap<Int, ArrayList<OriginAccess>>(32)
        for (acc in filteredAccesses) {
            byGroup.getOrPut(data.stopGroupIds[acc.stopIdx]) { ArrayList(3) }.add(acc)
        }
        val sortedGroups = byGroup.values
            .map { members ->
                members.sortWith(compareBy<OriginAccess>({ it.walkSeconds }, { it.distanceMeters }, { it.stopIdx }))
                members
            }
            .sortedWith(compareBy<List<OriginAccess>>({ it.first().walkSeconds }, { it.first().distanceMeters }, { it.first().stopIdx }))

        val topGroups = if (!railOnly && sortedGroups.size > maxStopGroups) {
            val selected = ArrayList<List<OriginAccess>>(maxStopGroups + 8)
            val selectedSet = HashSet<List<OriginAccess>>(maxStopGroups * 2)
            val coveredGroupRoutes = HashSet<String>(64)

            // Проход 1: ближайшая остановочная группа для каждой уникальной разрешённой линии в радиусе ходьбы
            for (members in sortedGroups) {
                var bringsNewRoute = false
                for (acc in members) {
                    val pStart = data.stopPatternStart(acc.stopIdx)
                    val pEnd = data.stopPatternEnd(acc.stopIdx)
                    for (k in pStart until pEnd) {
                        val p = data.stopPatternAt(k)
                        val shortName = data.patternRouteShortName[p]
                        if (!tripSettings.isLineAllowed(data.patternRouteType[p], shortName, data.patternAgency[p])) continue
                        if (shortName !in coveredGroupRoutes) {
                            bringsNewRoute = true
                            break
                        }
                    }
                    if (bringsNewRoute) break
                }
                if (bringsNewRoute) {
                    for (acc in members) {
                        val pStart = data.stopPatternStart(acc.stopIdx)
                        val pEnd = data.stopPatternEnd(acc.stopIdx)
                        for (k in pStart until pEnd) {
                            val p = data.stopPatternAt(k)
                            val shortName = data.patternRouteShortName[p]
                            if (tripSettings.isLineAllowed(data.patternRouteType[p], shortName, data.patternAgency[p])) {
                                coveredGroupRoutes.add(shortName)
                            }
                        }
                    }
                    if (selectedSet.add(members)) {
                        selected.add(members)
                    }
                }
            }
            // Проход 2: добиваем оставшийся лимит ближайшими группами
            for (members in sortedGroups) {
                if (selected.size >= maxStopGroups) break
                if (selectedSet.add(members)) {
                    selected.add(members)
                }
            }
            // Проход 3: сохраняем ж/д станции
            for (members in sortedGroups) {
                if (members !in selectedSet && members.any { data.stopIsRail[it.stopIdx] }) {
                    selectedSet.add(members)
                    selected.add(members)
                }
            }
            selected
        } else {
            sortedGroups.take(maxStopGroups)
        }

        if (excludedDiagnosticsOut != null && sortedGroups.size > topGroups.size) {
            val selectedGroupSet = topGroups.toHashSet()
            for (members in sortedGroups) {
                if (members !in selectedGroupSet) {
                    for (acc in members) {
                        excludedDiagnosticsOut.add(
                            OriginStopCandidateDiagnostic(
                                stopId = data.stopIds[acc.stopIdx],
                                stopName = data.stopNames[acc.stopIdx],
                                straightDistanceMeters = acc.straightDistanceMeters,
                                walkDistanceMeters = acc.distanceMeters,
                                walkTimeSeconds = acc.walkSeconds,
                                distanceSource = acc.distanceSource,
                                includedInSeeds = false,
                                availableDeparturesCount = 0,
                                earliestFeasibleDepartureSec = null,
                                waitTimeSeconds = null,
                                arrivalTimeSec = null,
                                transferCount = null,
                                generalizedCost = null,
                                exclusionReason = "EXCEEDED_MAX_STOP_GROUPS($maxStopGroups)"
                            )
                        )
                    }
                }
            }
        }

        val result = ArrayList<OriginAccess>(topGroups.sumOf { it.size })
        for (members in topGroups) {
            result.addAll(members)
        }
        result.sortWith(compareBy<OriginAccess>({ it.walkSeconds }, { it.distanceMeters }, { it.stopIdx }))
        return result
    }

    /**
     * Собирает Stop Cluster вокруг выбранной остановки/станции:
     * - соседние остановки в радиусе 350 м (если разрешено режимом);
     * - железнодорожные станции (PKM / KW / REG) в расширенном радиусе 700 м с расчётом пешего подхода.
     */
    private fun findStopClusterWithRailAccesses(
        data: RaptorSchedule,
        lat: Double,
        lon: Double,
        ownStopSet: Set<Int>,
        excludeStopSet: Set<Int>,
        tripSettings: TripSettings,
        allowRegularNearby: Boolean,
        regularMaxMeters: Double = PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS,
        maxStopGroups: Int = MAX_ACCESS_STOP_GROUPS,
        maxRoadWalkMeters: Double? = null,
        maxWalkSeconds: Int? = null
    ): List<OriginAccess> {
        val regular = if (allowRegularNearby) {
            findNearbyAccesses(
                data = data,
                lat = lat,
                lon = lon,
                maxMeters = regularMaxMeters,
                tripSettings = tripSettings,
                maxStopGroups = maxStopGroups,
                allowOutOfRadiusFallback = false,
                maxRoadWalkMeters = maxRoadWalkMeters,
                maxWalkSeconds = maxWalkSeconds
            ).filter { it.stopIdx !in ownStopSet && it.stopIdx !in excludeStopSet }
        } else {
            emptyList()
        }
        val seen = HashSet<Int>(regular.size * 2)
        regular.forEach { seen.add(it.stopIdx) }
        val rail = findNearbyAccesses(
            data = data,
            lat = lat,
            lon = lon,
            maxMeters = PoznanHubTransferMatrix.RAIL_ENDPOINT_CLUSTER_RADIUS_METERS,
            tripSettings = tripSettings,
            railOnly = true,
            allowOutOfRadiusFallback = false
        ).filter { it.stopIdx !in ownStopSet && it.stopIdx !in excludeStopSet && it.stopIdx !in seen }
        return regular + rail
    }

    /**
     * Разрешает стартовую или конечную остановку внутри конкретного слота [data] (`current` или `prev`):
     * 1. Точный поиск по `stop_id` и всем его соседним платформам с тем же названием.
     * 2. Fallback по нормализованному названию остановки (`stopIndicesByNormalizedName`) — спасает,
     *    если `stop_id` пришёл из `ui_meta.db` будущего слота, истории поездок или избранного, а поиск идёт по `prev`.
     * 3. Fallback по координатам (ближайшая остановка в радиусе [CROSS_SLOT_STOP_SNAP_METERS]) с расширением на все её платформы.
     */
    private fun resolveStopIndicesInSchedule(
        data: RaptorSchedule,
        stopId: String?,
        stopName: String?,
        lat: Double?,
        lon: Double?
    ): IntArray {
        if (!stopId.isNullOrBlank()) {
            val byId = data.findSiblingStopIndices(stopId)
            if (byId.isNotEmpty()) return byId
        }
        if (!stopName.isNullOrBlank() && !stopName.equals("GPS", ignoreCase = true)) {
            val norm = RaptorData.normalizeStopName(stopName)
            if (norm.isNotEmpty()) {
                val byName = data.stopIndicesByNormalizedName[norm]
                if (byName != null && byName.isNotEmpty()) return byName
            }
        }
        if (lat != null && lon != null && (lat != 0.0 || lon != 0.0)) {
            val nearby = data.findStopsWithinRadiusCached(lat, lon, CROSS_SLOT_STOP_SNAP_METERS)
            val nearest = nearby.minByOrNull { it.second }
            if (nearest != null) {
                val nearestId = data.stopIds[nearest.first]
                val siblings = data.findSiblingStopIndices(nearestId)
                if (siblings.isNotEmpty()) return siblings
                return intArrayOf(nearest.first)
            }
        }
        return IntArray(0)
    }

    /**
     * Проверяет, находится ли точка (старт или финиш) в редкой пригородной зоне:
     * возвращает `true`, если на найденных остановках доступно `<= SPARSE_ORIGIN_MAX_UNIQUE_LINES` (2)
     * уникальных разрешённых линий или `<= SPARSE_ORIGIN_MAX_HOUR_DEPARTURES` (3) рейсов за ближайший час.
     * В плотном центре города завершается досрочно за < 0.1 мс.
     */
    private fun isSparseStopAccess(
        data: RaptorSchedule,
        accesses: List<OriginAccess>,
        referenceTimeSec: Int,
        tripSettings: TripSettings,
        isEgress: Boolean = false
    ): Boolean {
        if (accesses.isEmpty()) return true
        val windowEndSec = referenceTimeSec + 3600
        val uniqueLines = HashSet<String>(8)
        var tripsInHour = 0
        val seenTrips = HashSet<Int>(8)
        for (access in accesses) {
            val stopIdx = access.stopIdx
            if (stopIdx !in 0 until data.stopCount) continue
            val minStopTime = if (isEgress) referenceTimeSec else referenceTimeSec + access.walkSeconds
            val maxStopTime = if (isEgress) windowEndSec else windowEndSec + access.walkSeconds
            val pStart = data.stopPatternStart(stopIdx)
            val pEnd = data.stopPatternEnd(stopIdx)
            for (idx in pStart until pEnd) {
                val p = data.stopPatternAt(idx)
                val shortName = data.patternRouteShortName[p]
                if (!tripSettings.isLineAllowed(data.patternRouteType[p], shortName, data.patternAgency[p])) continue
                val pos = data.stopPatternPosAt(idx)
                if (isEgress) {
                    if (pos <= 0) continue
                } else {
                    if (pos >= data.patternStopCount(p) - 1) continue
                }
                uniqueLines.add(shortName.trim().uppercase())

                if (tripsInHour <= RoutingConfig.SPARSE_ORIGIN_MAX_HOUR_DEPARTURES) {
                    val tStart = data.patternTripStart(p)
                    val tEnd = data.patternTripEnd(p)
                    var lo = tStart
                    var hi = tEnd
                    while (lo < hi) {
                        val mid = (lo + hi) ushr 1
                        val tSec = if (isEgress) data.tripArrivalAt(mid, pos) else data.tripDepartureAt(mid, pos)
                        if (tSec < minStopTime) lo = mid + 1 else hi = mid
                    }
                    for (t in lo until tEnd) {
                        if (!data.isTripActiveOnTargetDay(t)) continue
                        val sched = if (isEgress) data.tripArrivalAt(t, pos) else data.tripDepartureAt(t, pos)
                        if (sched > maxStopTime) break
                        val canUse = if (isEgress) data.tripCanAlightAt(t, pos) else data.tripCanBoardAt(t, pos)
                        if (!canUse) continue
                        if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                        if (seenTrips.add(t)) {
                            tripsInHour++
                            if (tripsInHour > RoutingConfig.SPARSE_ORIGIN_MAX_HOUR_DEPARTURES) break
                        }
                    }
                    if (tripsInHour <= RoutingConfig.SPARSE_ORIGIN_MAX_HOUR_DEPARTURES &&
                        minStopTime < 6 * 3600 &&
                        data.hasOvernightTrips
                    ) {
                        for (t in tEnd - 1 downTo tStart) {
                            if (data.tripFirstDepartureSec(t) < OVERNIGHT_SCAN_FLOOR_SEC) break
                            if (!data.isTripActiveOnPrevDay(t)) continue
                            val rawSched = if (isEgress) data.tripArrivalAt(t, pos) else data.tripDepartureAt(t, pos)
                            if (rawSched < 86_400) continue
                            val canUse = if (isEgress) data.tripCanAlightAt(t, pos) else data.tripCanBoardAt(t, pos)
                            if (!canUse) continue
                            if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                            val effTime = rawSched - 86_400
                            if (effTime in minStopTime..maxStopTime && seenTrips.add(t)) {
                                tripsInHour++
                                if (tripsInHour > RoutingConfig.SPARSE_ORIGIN_MAX_HOUR_DEPARTURES) break
                            }
                        }
                    }
                }
                if (uniqueLines.size > RoutingConfig.SPARSE_ORIGIN_MAX_UNIQUE_LINES &&
                    tripsInHour > RoutingConfig.SPARSE_ORIGIN_MAX_HOUR_DEPARTURES
                ) {
                    return false
                }
            }
        }
        return uniqueLines.size <= RoutingConfig.SPARSE_ORIGIN_MAX_UNIQUE_LINES ||
            tripsInHour <= RoutingConfig.SPARSE_ORIGIN_MAX_HOUR_DEPARTURES
    }

    private fun resolveGeneralQuery(
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        originName: String,
        targetStopId: String?,
        targetLat: Double?,
        targetLon: Double?,
        targetName: String?,
        tripSettings: TripSettings,
        isEveningOrNight: Boolean = false,
        referenceTimeSec: Int = 12 * 3600,
        allowExtendedAccessWalkFallback: Boolean = false,
        maxStopGroups: Int = MAX_ACCESS_STOP_GROUPS
    ): ResolvedQuery? {
        val originAccesses: List<OriginAccess>
        val resolvedOriginLat: Double
        val resolvedOriginLon: Double
        val ownOriginSet: Set<Int>
        val isNightWalkWindow = allowExtendedAccessWalkFallback || RoutingConfig.isNightWalkWindowSec(referenceTimeSec)
        val effectiveAccessWalkSec = tripSettings.effectiveAccessWalkDurationLimitSec(isNightWalkWindow)
        val effectiveOriginRadiusMeters = tripSettings.effectiveAccessPrefilterRadiusMeters(isNightWalkWindow)
        val effectiveFinalRadiusMeters = tripSettings.effectiveAccessPrefilterRadiusMeters(isNightWalkWindow)

        val nightRoadCapMeters = if (isNightWalkWindow) RoutingConfig.NIGHT_MAX_WALK_METERS else null
        val diagExcluded = if (collectOriginDiagnostics) ArrayList<OriginStopCandidateDiagnostic>() else null
        val fallbackFlag = if (collectOriginDiagnostics) BooleanArray(1) else null
        var sparseOriginExpanded = false
        var appliedOriginRadiusMeters = effectiveOriginRadiusMeters.roundToInt()
        var appliedOriginWalkLimitSec = effectiveAccessWalkSec
        var sparseEgressExpanded = false
        var appliedEgressRadiusMeters = effectiveFinalRadiusMeters.roundToInt()
        var appliedEgressWalkLimitSec = effectiveAccessWalkSec
        if (!originStopId.isNullOrBlank()) {
            val originIndices = resolveStopIndicesInSchedule(
                data = data,
                stopId = originStopId,
                stopName = originName,
                lat = originLat,
                lon = originLon
            )
            if (originIndices.isEmpty()) return null
            resolvedOriginLat = data.stopLats[originIndices[0]]
            resolvedOriginLon = data.stopLons[originIndices[0]]
            ownOriginSet = originIndices.toHashSet()
            val ownAccesses = originIndices.map {
                OriginAccess(
                    stopIdx = it,
                    walkSeconds = 0,
                    distanceMeters = 0,
                    straightDistanceMeters = 0,
                    distanceSource = WalkDistanceSource.EXACT_STOP
                )
            }
            // Stop Cluster вокруг выбранной остановки: в режимах BEST/FASTEST (и вечером)
            // охватываем радиус пользовательского пешего подхода (до ~10 мин / 900 м),
            // чтобы находить пригородные линии на соседних остановках (например, 716 в 9 мин от Komorniki/Centrum).
            val allowRegular = tripSettings.routePreference != RoutePreference.CONVENIENT || isEveningOrNight
            val stopOriginMaxMeters = maxOf(
                PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS,
                minOf(effectiveOriginRadiusMeters, RoutingConfig.STOP_ORIGIN_MAX_WALK_RADIUS_METERS)
            )
            val stopOriginMaxWalkSec = minOf(
                effectiveAccessWalkSec,
                TripSettings(walkingPace = tripSettings.walkingPace).effectiveAccessWalkDurationLimitSec(isNightWalkWindow)
            )
            val nearbyAccesses = findStopClusterWithRailAccesses(
                data = data,
                lat = resolvedOriginLat,
                lon = resolvedOriginLon,
                ownStopSet = ownOriginSet,
                excludeStopSet = emptySet(),
                tripSettings = tripSettings,
                allowRegularNearby = allowRegular,
                regularMaxMeters = stopOriginMaxMeters,
                maxStopGroups = maxStopGroups,
                maxRoadWalkMeters = nightRoadCapMeters,
                maxWalkSeconds = stopOriginMaxWalkSec
            )
            originAccesses = ownAccesses + nearbyAccesses
        } else {
            val initialAccesses = findNearbyAccesses(
                data = data,
                lat = originLat,
                lon = originLon,
                maxMeters = effectiveOriginRadiusMeters,
                tripSettings = tripSettings,
                maxStopGroups = maxStopGroups,
                maxRoadWalkMeters = nightRoadCapMeters,
                maxWalkSeconds = effectiveAccessWalkSec,
                excludedDiagnosticsOut = diagExcluded,
                usedOutOfRadiusFallbackOut = fallbackFlag
            )
            val canExpandSparse = tripSettings.maxAccessWalkMinutes >= RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES &&
                (effectiveOriginRadiusMeters < RoutingConfig.SPARSE_ORIGIN_MAX_WALK_METERS ||
                    effectiveAccessWalkSec < RoutingConfig.SPARSE_ORIGIN_MAX_WALK_SECONDS)
            originAccesses = if (canExpandSparse && isSparseStopAccess(data, initialAccesses, referenceTimeSec, tripSettings, isEgress = false)) {
                val sparseRadius = maxOf(effectiveOriginRadiusMeters, RoutingConfig.SPARSE_ORIGIN_MAX_WALK_METERS)
                val sparseWalkSec = maxOf(effectiveAccessWalkSec, RoutingConfig.SPARSE_ORIGIN_MAX_WALK_SECONDS)
                sparseOriginExpanded = true
                appliedOriginRadiusMeters = sparseRadius.roundToInt()
                appliedOriginWalkLimitSec = sparseWalkSec
                diagExcluded?.clear()
                findNearbyAccesses(
                    data = data,
                    lat = originLat,
                    lon = originLon,
                    maxMeters = sparseRadius,
                    tripSettings = tripSettings,
                    maxStopGroups = maxStopGroups,
                    maxRoadWalkMeters = nightRoadCapMeters?.let { maxOf(it, sparseRadius) },
                    maxWalkSeconds = sparseWalkSec,
                    excludedDiagnosticsOut = diagExcluded,
                    usedOutOfRadiusFallbackOut = fallbackFlag
                ).ifEmpty { initialAccesses }
            } else {
                initialAccesses
            }
            if (originAccesses.isEmpty()) return null
            resolvedOriginLat = originLat
            resolvedOriginLon = originLon
            ownOriginSet = emptySet()
        }

        val targetStopIndices: IntArray
        val resolvedTargetLat: Double
        val resolvedTargetLon: Double
        val targetEgressMap: Map<Int, OriginAccess>
        val ownTargetSet: Set<Int>
        var resolvedTargetStopName: String? = null

        if (!targetStopId.isNullOrBlank()) {
            val ownTargets = resolveStopIndicesInSchedule(
                data = data,
                stopId = targetStopId,
                stopName = targetName,
                lat = targetLat,
                lon = targetLon
            )
            if (ownTargets.isEmpty()) return null
            ownTargetSet = ownTargets.toHashSet()
            resolvedTargetLat = data.stopLats[ownTargets[0]]
            resolvedTargetLon = data.stopLons[ownTargets[0]]
            resolvedTargetStopName = data.stopNames[ownTargets[0]]
            // Финишный Stop Cluster: в режимах BEST/FASTEST (и вечером) расширяем радиус до пользовательского
            // лимита (до 900 м / ~10 мин пешком) аналогично стартовой остановке, чтобы RAPTOR мог высадить
            // на ближайшем трамвае/магистральной линии (например, у Termy Maltańskie) без лишней пересадки;
            // в режиме CONVENIENT днём сохраняем компактный кластер 350 м (+ 700 м для ж/д станций).
            val expandTargetCluster = tripSettings.routePreference != RoutePreference.CONVENIENT || isEveningOrNight
            val stopTargetMaxMeters = if (expandTargetCluster) {
                maxOf(
                    PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS,
                    minOf(effectiveFinalRadiusMeters, RoutingConfig.STOP_ORIGIN_MAX_WALK_RADIUS_METERS)
                )
            } else {
                PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS
            }
            val stopTargetMaxWalkSec = if (expandTargetCluster) {
                minOf(
                    effectiveAccessWalkSec,
                    TripSettings(walkingPace = tripSettings.walkingPace).effectiveAccessWalkDurationLimitSec(isNightWalkWindow)
                )
            } else {
                null
            }
            val nearbyEgress = findStopClusterWithRailAccesses(
                data = data,
                lat = resolvedTargetLat,
                lon = resolvedTargetLon,
                ownStopSet = ownTargetSet,
                excludeStopSet = emptySet(),
                tripSettings = tripSettings,
                allowRegularNearby = true,
                regularMaxMeters = stopTargetMaxMeters,
                maxStopGroups = maxStopGroups,
                maxRoadWalkMeters = nightRoadCapMeters,
                maxWalkSeconds = stopTargetMaxWalkSec
            )
            targetStopIndices = (ownTargets.toList() + nearbyEgress.map { it.stopIdx }).toIntArray()
            targetEgressMap = nearbyEgress.associateBy { it.stopIdx }
        } else if (targetLat != null && targetLon != null) {
            val initialEgressAccesses = findNearbyAccesses(
                data = data,
                lat = targetLat,
                lon = targetLon,
                maxMeters = effectiveFinalRadiusMeters,
                tripSettings = tripSettings,
                maxStopGroups = maxStopGroups,
                maxRoadWalkMeters = nightRoadCapMeters,
                maxWalkSeconds = effectiveAccessWalkSec
            )
            val canExpandSparseEgress = tripSettings.maxAccessWalkMinutes >= RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES &&
                (effectiveFinalRadiusMeters < RoutingConfig.SPARSE_ORIGIN_MAX_WALK_METERS ||
                    effectiveAccessWalkSec < RoutingConfig.SPARSE_ORIGIN_MAX_WALK_SECONDS)
            val egressAccesses = if (
                canExpandSparseEgress &&
                isSparseStopAccess(data, initialEgressAccesses, referenceTimeSec, tripSettings, isEgress = true)
            ) {
                val sparseRadius = maxOf(effectiveFinalRadiusMeters, RoutingConfig.SPARSE_ORIGIN_MAX_WALK_METERS)
                val sparseWalkSec = maxOf(effectiveAccessWalkSec, RoutingConfig.SPARSE_ORIGIN_MAX_WALK_SECONDS)
                sparseEgressExpanded = true
                appliedEgressRadiusMeters = sparseRadius.roundToInt()
                appliedEgressWalkLimitSec = sparseWalkSec
                findNearbyAccesses(
                    data = data,
                    lat = targetLat,
                    lon = targetLon,
                    maxMeters = sparseRadius,
                    tripSettings = tripSettings,
                    maxStopGroups = maxStopGroups,
                    maxRoadWalkMeters = nightRoadCapMeters?.let { maxOf(it, sparseRadius) },
                    maxWalkSeconds = sparseWalkSec
                ).ifEmpty { initialEgressAccesses }
            } else {
                initialEgressAccesses
            }
            if (egressAccesses.isEmpty()) return null
            targetStopIndices = egressAccesses.map { it.stopIdx }.toIntArray()
            ownTargetSet = targetStopIndices.toHashSet()
            resolvedTargetLat = targetLat
            resolvedTargetLon = targetLon
            targetEgressMap = egressAccesses.associateBy { it.stopIdx }
        } else {
            return null
        }

        // Проверяем совпадение только среди собственных платформ старта и финиша (чтобы короткие поездки < 500 м не отменялись!)
        if (ownOriginSet.isNotEmpty() && !targetStopId.isNullOrBlank() && ownOriginSet.any { it in ownTargetSet }) {
            return null
        }

        // Исключаем собственные целевые остановки из пешего стартового доступа, чтобы всегда строился транзитный маршрут
        val cleanedOriginAccesses = ArrayList<OriginAccess>(originAccesses.size)
        for (acc in originAccesses) {
            if (acc.stopIdx in ownTargetSet) {
                diagExcluded?.add(
                    OriginStopCandidateDiagnostic(
                        stopId = data.stopIds[acc.stopIdx],
                        stopName = data.stopNames[acc.stopIdx],
                        straightDistanceMeters = acc.straightDistanceMeters,
                        walkDistanceMeters = acc.distanceMeters,
                        walkTimeSeconds = acc.walkSeconds,
                        distanceSource = acc.distanceSource,
                        includedInSeeds = false,
                        availableDeparturesCount = 0,
                        earliestFeasibleDepartureSec = null,
                        waitTimeSeconds = null,
                        arrivalTimeSec = null,
                        transferCount = null,
                        generalizedCost = null,
                        exclusionReason = "TARGET_STOP_OVERLAP"
                    )
                )
            } else {
                cleanedOriginAccesses.add(acc)
            }
        }
        if (cleanedOriginAccesses.isEmpty()) return null

        val resolvedTargetDisplayName = resolvedTargetStopName?.takeIf { it.isNotBlank() }
            ?: targetName
            ?: targetStopId?.let { id ->
                data.stopIdToIndex[id]?.let { data.stopNames[it] }
            }

        val allowOriginFootpathExpansion = originStopId.isNullOrBlank() ||
            tripSettings.routePreference != RoutePreference.CONVENIENT ||
            isEveningOrNight

        return ResolvedQuery(
            originAccesses = cleanedOriginAccesses,
            originLat = resolvedOriginLat,
            originLon = resolvedOriginLon,
            originName = originName,
            targetStopIndices = targetStopIndices,
            targetLat = resolvedTargetLat,
            targetLon = resolvedTargetLon,
            targetName = resolvedTargetDisplayName,
            targetEgressMap = targetEgressMap,
            allowOriginFootpathExpansion = allowOriginFootpathExpansion,
            diagnosticExcludedOrigins = diagExcluded.orEmpty(),
            effectiveSearchRadiusMeters = appliedOriginRadiusMeters.toDouble(),
            usedOutOfRadiusFallback = fallbackFlag?.get(0) ?: false,
            sparseOriginExpanded = sparseOriginExpanded,
            originRadiusMeters = appliedOriginRadiusMeters,
            originWalkLimitSec = appliedOriginWalkLimitSec,
            sparseEgressExpanded = sparseEgressExpanded,
            egressRadiusMeters = appliedEgressRadiusMeters,
            egressWalkLimitSec = appliedEgressWalkLimitSec
        )
    }

    private fun resolveCoordinateQuery(
        data: RaptorSchedule,
        originLat: Double,
        originLon: Double,
        targetStopId: String,
        maxOriginWalkMeters: Double,
        tripSettings: TripSettings,
        referenceTimeSec: Int = 12 * 3600
    ): ResolvedQuery? {
        val targetIndices = data.findSiblingStopIndices(targetStopId)
        if (targetIndices.isEmpty()) return null
        val ownTargetSet = targetIndices.toHashSet()
        val firstTarget = targetIndices[0]
        val isNightWalkWindow = RoutingConfig.isNightWalkWindowSec(referenceTimeSec)
        val effectiveAccessWalkSec = tripSettings.effectiveAccessWalkDurationLimitSec(isNightWalkWindow)
        val effectivePrefilterRadius = tripSettings.effectiveAccessPrefilterRadiusMeters(isNightWalkWindow)
        val expandTargetCluster = tripSettings.routePreference != RoutePreference.CONVENIENT || isNightWalkWindow
        val stopTargetMaxMeters = if (expandTargetCluster) {
            maxOf(
                PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS,
                minOf(effectivePrefilterRadius, RoutingConfig.STOP_ORIGIN_MAX_WALK_RADIUS_METERS)
            )
        } else {
            PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS
        }
        val stopTargetMaxWalkSec = if (expandTargetCluster) {
            minOf(
                effectiveAccessWalkSec,
                TripSettings(walkingPace = tripSettings.walkingPace).effectiveAccessWalkDurationLimitSec(isNightWalkWindow)
            )
        } else {
            null
        }
        val nearbyEgress = findStopClusterWithRailAccesses(
            data = data,
            lat = data.stopLats[firstTarget],
            lon = data.stopLons[firstTarget],
            ownStopSet = ownTargetSet,
            excludeStopSet = emptySet(),
            tripSettings = tripSettings,
            allowRegularNearby = true,
            regularMaxMeters = stopTargetMaxMeters,
            maxWalkSeconds = stopTargetMaxWalkSec
        )
        val effectiveWalkRadius = maxOf(
            maxOriginWalkMeters,
            effectivePrefilterRadius
        )
        val diagExcluded = if (collectOriginDiagnostics) ArrayList<OriginStopCandidateDiagnostic>() else null
        val fallbackFlag = if (collectOriginDiagnostics) BooleanArray(1) else null
        val initialRawAccesses = findNearbyAccesses(
            data = data,
            lat = originLat,
            lon = originLon,
            maxMeters = effectiveWalkRadius,
            tripSettings = tripSettings,
            maxRoadWalkMeters = if (isNightWalkWindow) RoutingConfig.NIGHT_MAX_WALK_METERS else null,
            maxWalkSeconds = effectiveAccessWalkSec,
            excludedDiagnosticsOut = diagExcluded,
            usedOutOfRadiusFallbackOut = fallbackFlag
        )
        val canExpandSparse = tripSettings.maxAccessWalkMinutes >= RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES &&
            (effectiveWalkRadius < RoutingConfig.SPARSE_ORIGIN_MAX_WALK_METERS ||
                effectiveAccessWalkSec < RoutingConfig.SPARSE_ORIGIN_MAX_WALK_SECONDS)
        val rawAccesses = if (canExpandSparse && isSparseStopAccess(data, initialRawAccesses, referenceTimeSec, tripSettings, isEgress = false)) {
            val sparseRadius = maxOf(effectiveWalkRadius, RoutingConfig.SPARSE_ORIGIN_MAX_WALK_METERS)
            val sparseWalkSec = maxOf(effectiveAccessWalkSec, RoutingConfig.SPARSE_ORIGIN_MAX_WALK_SECONDS)
            diagExcluded?.clear()
            findNearbyAccesses(
                data = data,
                lat = originLat,
                lon = originLon,
                maxMeters = sparseRadius,
                tripSettings = tripSettings,
                maxRoadWalkMeters = if (isNightWalkWindow) maxOf(RoutingConfig.NIGHT_MAX_WALK_METERS, sparseRadius) else null,
                maxWalkSeconds = sparseWalkSec,
                excludedDiagnosticsOut = diagExcluded,
                usedOutOfRadiusFallbackOut = fallbackFlag
            ).ifEmpty { initialRawAccesses }
        } else {
            initialRawAccesses
        }
        val accesses = rawAccesses.filter { it.stopIdx !in ownTargetSet }
        if (accesses.isEmpty()) return null
        return ResolvedQuery(
            originAccesses = accesses,
            originLat = originLat,
            originLon = originLon,
            originName = "GPS",
            targetStopIndices = (targetIndices.toList() + nearbyEgress.map { it.stopIdx }).toIntArray(),
            targetLat = data.stopLats[firstTarget],
            targetLon = data.stopLons[firstTarget],
            targetName = data.stopNames[firstTarget],
            targetEgressMap = nearbyEgress.associateBy { it.stopIdx },
            diagnosticExcludedOrigins = diagExcluded.orEmpty(),
            effectiveSearchRadiusMeters = effectiveWalkRadius,
            usedOutOfRadiusFallback = fallbackFlag?.get(0) ?: false
        )
    }

    private fun resolveStopQuery(
        data: RaptorSchedule,
        originStopId: String,
        targetStopId: String,
        tripSettings: TripSettings = TripSettings(),
        isEveningOrNight: Boolean = false,
        originName: String? = null,
        originLat: Double? = null,
        originLon: Double? = null,
        targetName: String? = null,
        targetLat: Double? = null,
        targetLon: Double? = null
    ): ResolvedQuery? {
        val originIndices = resolveStopIndicesInSchedule(data, originStopId, originName, originLat, originLon)
        val targetIndices = resolveStopIndicesInSchedule(data, targetStopId, targetName, targetLat, targetLon)
        if (originIndices.isEmpty() || targetIndices.isEmpty()) return null

        val ownOriginSet = originIndices.toHashSet()
        val ownTargetSet = targetIndices.toHashSet()
        if (originIndices.any { it in ownTargetSet }) return null

        val firstOrigin = originIndices[0]
        val firstTarget = targetIndices[0]
        val originLat = data.stopLats[firstOrigin]
        val originLon = data.stopLons[firstOrigin]
        val targetLat = data.stopLats[firstTarget]
        val targetLon = data.stopLons[firstTarget]

        val ownAccesses = originIndices.map { idx ->
            OriginAccess(stopIdx = idx, walkSeconds = 0, distanceMeters = 0)
        }
        val allowRegularOrigin = tripSettings.routePreference != RoutePreference.CONVENIENT || isEveningOrNight
        val nearbyOriginAccesses = findStopClusterWithRailAccesses(
            data = data,
            lat = originLat,
            lon = originLon,
            ownStopSet = ownOriginSet,
            excludeStopSet = ownTargetSet,
            tripSettings = tripSettings,
            allowRegularNearby = allowRegularOrigin
        )

        val effectiveStopPrefilterRadius = tripSettings.effectiveAccessPrefilterRadiusMeters(isEveningOrNight)
        val effectiveStopWalkSec = minOf(
            tripSettings.effectiveAccessWalkDurationLimitSec(isEveningOrNight),
            TripSettings(walkingPace = tripSettings.walkingPace).effectiveAccessWalkDurationLimitSec(isEveningOrNight)
        )
        val stopClusterMaxMeters = if (allowRegularOrigin) {
            maxOf(
                PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS,
                minOf(effectiveStopPrefilterRadius, RoutingConfig.STOP_ORIGIN_MAX_WALK_RADIUS_METERS)
            )
        } else {
            PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS
        }
        val nearbyTargetEgress = findStopClusterWithRailAccesses(
            data = data,
            lat = targetLat,
            lon = targetLon,
            ownStopSet = ownTargetSet,
            excludeStopSet = ownOriginSet,
            tripSettings = tripSettings,
            allowRegularNearby = true,
            regularMaxMeters = stopClusterMaxMeters,
            maxWalkSeconds = if (allowRegularOrigin) effectiveStopWalkSec else null
        )

        return ResolvedQuery(
            originAccesses = ownAccesses + nearbyOriginAccesses,
            originLat = originLat,
            originLon = originLon,
            originName = data.stopNames[firstOrigin],
            targetStopIndices = (targetIndices.toList() + nearbyTargetEgress.map { it.stopIdx }).toIntArray(),
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = data.stopNames[firstTarget],
            targetEgressMap = nearbyTargetEgress.associateBy { it.stopIdx },
            allowOriginFootpathExpansion = tripSettings.routePreference != RoutePreference.CONVENIENT || isEveningOrNight
        )
    }

    /**
     * Ближайшие остановки и их онлайн-табло с учетом задержек GTFS-RT.
     * Все платформы с одинаковым названием (например, 6 перронов Rondo Kaponiera)
     * объединяются в одну карточку с общим списком ближайших отправлений.
     */
    fun findNearbyStopBoards(
        data: RaptorSchedule,
        userLat: Double,
        userLon: Double,
        currentTimeSec: Int,
        tripDelays: Map<String, Int> = emptyMap(),
        maxStops: Int = 3,
        departuresPerStop: Int = 5
    ): List<NearbyStopBoard> {
        if (data.stopCount == 0) return emptyList()

        data class GroupCandidate(
            val normalizedName: String,
            val indices: IntArray,
            val nearestIdx: Int,
            val minDistanceMeters: Double
        )

        val candidates = ArrayList<GroupCandidate>(data.stopIndicesByNormalizedName.size)
        for ((normName, indices) in data.stopIndicesByNormalizedName) {
            var bestIdx = indices[0]
            var bestDistSq = Double.MAX_VALUE
            for (i in indices) {
                val distSq = GeoUtils.fastFlatDistanceSqMeters(userLat, userLon, data.stopLats[i], data.stopLons[i])
                if (distSq < bestDistSq) {
                    bestDistSq = distSq
                    bestIdx = i
                }
            }
            candidates.add(GroupCandidate(normName, indices, bestIdx, kotlin.math.sqrt(bestDistSq)))
        }
        candidates.sortBy { it.minDistanceMeters }

        val result = ArrayList<NearbyStopBoard>(maxStops)
        for (group in candidates.take(maxStops)) {
            val mergedDepartures = ArrayList<UpcomingDeparture>(departuresPerStop * group.indices.size)
            for (stopIdx in group.indices) {
                mergedDepartures.addAll(
                    getUpcomingDepartures(
                        data = data,
                        stopIdx = stopIdx,
                        currentTimeSec = currentTimeSec,
                        tripDelays = tripDelays,
                        limit = departuresPerStop
                    )
                )
            }
            mergedDepartures.sortBy { it.effectiveTimeSec }
            val uniqueDepartures = mergedDepartures
                .distinctBy { it.tripId }
                .take(departuresPerStop)

            val rep = group.nearestIdx
            result.add(
                NearbyStopBoard(
                    stopId = data.stopIds[rep],
                    stopName = data.stopNames[rep],
                    zoneId = data.stopZones[rep],
                    platformCode = data.stopPlatforms[rep],
                    distanceMeters = group.minDistanceMeters.roundToInt(),
                    walkTimeSeconds = GeoUtils.walkingTimeSeconds(group.minDistanceMeters),
                    departures = uniqueDepartures,
                    platformCount = group.indices.size
                )
            )
        }
        return result
    }

    /**
     * Ближайшие отправления с остановки [stopIdx] за следующие 90 минут с учетом задержек GTFS-RT.
     */
    fun getUpcomingDepartures(
        data: RaptorSchedule,
        stopIdx: Int,
        currentTimeSec: Int,
        tripDelays: Map<String, Int>,
        limit: Int = 5
    ): List<UpcomingDeparture> {
        val windowEnd = currentTimeSec + 90 * 60
        val list = ArrayList<UpcomingDeparture>(16)

        val pStart = data.stopPatternStart(stopIdx)
        val pEnd = data.stopPatternEnd(stopIdx)
        for (idx in pStart until pEnd) {
            val patternIdx = data.stopPatternAt(idx)
            val pos = data.stopPatternPosAt(idx)
            val pStopCount = data.patternStopCount(patternIdx)
            if (pos >= pStopCount - 1) continue

            val tStart = data.patternTripStart(patternIdx)
            val tEnd = data.patternTripEnd(patternIdx)
            for (tripIdx in tStart until tEnd) {
                val activeToday = data.isTripActiveOnTargetDay(tripIdx)
                if (!data.tripCanBoardAt(tripIdx, pos)) continue
                val activePrevOvernight =
                    currentTimeSec < 6 * 3600 &&
                    data.hasOvernightTrips &&
                    data.isTripActiveOnPrevDay(tripIdx) &&
                    data.tripDepartureAt(tripIdx, pos) >= 86_400
                if (!activeToday && !activePrevOvernight) continue
                val scheduledDep = data.tripDepartureAt(tripIdx, pos) - if (activePrevOvernight) 86_400 else 0
                val delaySec = resolveTripDelay(tripDelays, data.tripId(tripIdx))
                val effectiveDep = scheduledDep + delaySec
                if (effectiveDep in currentTimeSec..windowEnd) {
                    val mins = DepartureStatusResolver.clockAlignedMinutesUntil(effectiveDep, currentTimeSec)
                    list.add(
                        UpcomingDeparture(
                            tripId = data.tripId(tripIdx),
                            routeShortName = data.patternRouteShortName[patternIdx],
                            routeType = data.patternRouteType[patternIdx],
                            routeColorHex = data.patternRouteColor[patternIdx],
                            headsign = data.patternHeadsign[patternIdx],
                            scheduledTimeSec = scheduledDep,
                            delaySeconds = delaySec,
                            effectiveTimeSec = effectiveDep,
                            minutesUntilDeparture = mins
                        )
                    )
                }
            }
        }

        list.sortBy { it.effectiveTimeSec }
        return list.take(limit)
    }

    /**
     * Группирующий ключ маршрута для Range-RAPTOR:
     * сохраняет разные пересадочные узлы (например, пересадка на Górczyn PKM vs Rondo Kaponiera)
     * при одном и том же стартовом рейсе, отсекая лишь дубли внутри одного узла.
     */
    private fun journeyHubGroupKey(journey: TransitJourney): String {
        val transit = journey.transitLegs
        if (transit.isEmpty()) return journey.id
        if (transit.size == 1) return transit[0].tripId
        return buildString {
            append(transit[0].tripId)
            for (i in 0 until transit.lastIndex) {
                append('@').append(RaptorData.normalizeStopName(transit[i].alightingStop.stopName))
            }
        }
    }

    /**
     * Быстрый O(1) массив задержек по индексу рейса (`tripIdx -> delaySeconds`).
     */
    private fun buildTripDelayArray(data: RaptorSchedule, tripDelays: Map<String, Int>): IntArray? =
        data.resolveTripDelayArray(tripDelays)

    /**
     * Находит ближайшее фактическое время прибытия любого разрешённого рейса на целевые остановки
     * начиная с [afterSec] (включительно) в пределах [maxEndSec].
     * Позволяет в ночном окне мгновенно отсечь полностью пустые интервалы без прогона десятков проб RAPTOR.
     */
    private fun findEarliestTargetArrivalSec(
        data: RaptorSchedule,
        query: ResolvedQuery,
        afterSec: Int,
        maxEndSec: Int,
        tripDelayByIdx: IntArray?,
        tripSettings: TripSettings,
        scratch: RaptorScratch? = null
    ): Int {
        var earliestArr = Int.MAX_VALUE
        val precomputedAllowedPattern = if (scratch != null && scratch.cachedDataRef === data && scratch.cachedSettings == tripSettings) {
            scratch.allowedPattern
        } else {
            null
        }
        for (stopIdx in query.targetStopIndices) {
            if (stopIdx !in 0 until data.stopCount) continue
            val pStart = data.stopPatternStart(stopIdx)
            val pEnd = data.stopPatternEnd(stopIdx)
            for (idx in pStart until pEnd) {
                val p = data.stopPatternAt(idx)
                val lineAllowed = if (precomputedAllowedPattern != null) {
                    precomputedAllowedPattern[p]
                } else {
                    tripSettings.isLineAllowed(data.patternRouteType[p], data.patternRouteShortName[p], data.patternAgency[p])
                }
                if (!lineAllowed) continue
                val pos = data.stopPatternPosAt(idx)
                if (pos <= 0) continue
                val tStart = data.patternTripStart(p)
                val tEnd = data.patternTripEnd(p)
                val floor = afterSec - MAX_EXPECTED_DELAY_SEC
                var lo = tStart
                var hi = tEnd
                while (lo < hi) {
                    val mid = (lo + hi) ushr 1
                    if (data.tripArrivalAt(mid, pos) < floor) lo = mid + 1 else hi = mid
                }
                for (t in lo until tEnd) {
                    if (!data.isTripActiveOnTargetDay(t)) continue
                    val sched = data.tripArrivalAt(t, pos)
                    if (sched > maxEndSec + MAX_EXPECTED_EARLY_SEC) break
                    if (!data.tripCanAlightAt(t, pos)) continue
                    if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                    val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                    val effArr = sched + delay
                    if (effArr in afterSec..maxEndSec) {
                        if (effArr < earliestArr) earliestArr = effArr
                        break
                    }
                }
                if (afterSec < 6 * 3600 && data.hasOvernightTrips) {
                    for (t in tEnd - 1 downTo tStart) {
                        if (data.tripFirstDepartureSec(t) < OVERNIGHT_SCAN_FLOOR_SEC) break
                        if (!data.isTripActiveOnPrevDay(t)) continue
                        val rawSched = data.tripArrivalAt(t, pos)
                        if (rawSched < 86_400) continue
                        if (!data.tripCanAlightAt(t, pos)) continue
                        if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                        val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                        val effArr = (rawSched - 86_400) + delay
                        if (effArr in afterSec..maxEndSec && effArr < earliestArr) {
                            earliestArr = effArr
                        }
                    }
                }
            }
        }
        return earliestArr
    }

    /**
     * Находит ближайшее фактическое время отправления любого разрешённого рейса со стартовых остановок
     * начиная с [afterSec] (включительно), чтобы в ночном окне не прокручивать пустые интервалы.
     */
    private fun findNextOriginDepartureSec(
        data: RaptorSchedule,
        query: ResolvedQuery,
        afterSec: Int,
        maxEndSec: Int,
        tripDelayByIdx: IntArray?,
        tripSettings: TripSettings
    ): Int {
        var earliestOriginDep = Int.MAX_VALUE
        for (access in query.originAccesses) {
            val stopIdx = access.stopIdx
            if (stopIdx !in 0 until data.stopCount) continue
            val minStopDep = afterSec + access.walkSeconds
            val maxStopDep = maxEndSec + access.walkSeconds
            val pStart = data.stopPatternStart(stopIdx)
            val pEnd = data.stopPatternEnd(stopIdx)
            for (idx in pStart until pEnd) {
                val p = data.stopPatternAt(idx)
                if (!tripSettings.isLineAllowed(data.patternRouteType[p], data.patternRouteShortName[p], data.patternAgency[p])) continue
                val pos = data.stopPatternPosAt(idx)
                if (pos >= data.patternStopCount(p) - 1) continue
                val tStart = data.patternTripStart(p)
                val tEnd = data.patternTripEnd(p)
                val floor = minStopDep - MAX_EXPECTED_DELAY_SEC
                var lo = tStart
                var hi = tEnd
                while (lo < hi) {
                    val mid = (lo + hi) ushr 1
                    if (data.tripDepartureAt(mid, pos) < floor) lo = mid + 1 else hi = mid
                }
                for (t in lo until tEnd) {
                    if (!data.isTripActiveOnTargetDay(t)) continue
                    val sched = data.tripDepartureAt(t, pos)
                    if (sched > maxStopDep + MAX_EXPECTED_EARLY_SEC) break
                    if (!data.tripCanBoardAt(t, pos)) continue
                    if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                    val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                    val effDep = sched + delay
                    if (effDep in minStopDep..maxStopDep) {
                        val originDep = (effDep - access.walkSeconds).coerceAtLeast(afterSec)
                        if (originDep < earliestOriginDep) earliestOriginDep = originDep
                        break
                    }
                }
                if (minStopDep < 6 * 3600 && data.hasOvernightTrips) {
                    for (t in tEnd - 1 downTo tStart) {
                        if (data.tripFirstDepartureSec(t) < OVERNIGHT_SCAN_FLOOR_SEC) break
                        if (!data.isTripActiveOnPrevDay(t)) continue
                        val rawSched = data.tripDepartureAt(t, pos)
                        if (rawSched < 86_400) continue
                        if (!data.tripCanBoardAt(t, pos)) continue
                        if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                        val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                        val effDep = (rawSched - 86_400) + delay
                        if (effDep in minStopDep..maxStopDep) {
                            val originDep = (effDep - access.walkSeconds).coerceAtLeast(afterSec)
                            if (originDep < earliestOriginDep) earliestOriginDep = originDep
                        }
                    }
                }
            }
        }
        return earliestOriginDep
    }

    /**
     * Собирает все уникальные моменты отправления с начальных остановок в окне [windowStartSec, windowEndSec]
     * для Range-RAPTOR (базовое окно 3.5 часа / 210 мин).
     *
     * При большом числе отправлений использует двухзонную стратифицированную выборку:
     * плотное покрытие первых ~75 мин (чтобы не пропускать частые ближайшие рейсы)
     * + равномерное покрытие хвоста до `windowEndSec` (чтобы сразу захватить 8–10 волн пригородных маршрутов).
     */
    private fun collectRangeDepartureProbes(
        data: RaptorSchedule,
        query: ResolvedQuery,
        windowStartSec: Int,
        windowEndSec: Int,
        tripDelayByIdx: IntArray?,
        tripSettings: TripSettings,
        scratch: RaptorScratch? = null,
        maxProbes: Int = MAX_RANGE_PROBES,
        preferEarliest: Boolean = false
    ): IntArray {
        var buf = scratch?.probeScratch ?: IntArray(256)
        var count = 0
        fun addProbe(ts: Int) {
            if (count == buf.size) {
                buf = buf.copyOf(buf.size * 2)
            }
            buf[count++] = ts
        }
        addProbe(windowStartSec)
        val bucketSec = 60

        val precomputedAllowedPattern = if (scratch != null && scratch.cachedDataRef === data && scratch.cachedSettings == tripSettings) {
            scratch.allowedPattern
        } else {
            null
        }
        for (access in query.originAccesses) {
            val stopIdx = access.stopIdx
            if (stopIdx !in 0 until data.stopCount) continue
            val minStopDep = windowStartSec + access.walkSeconds
            val maxStopDep = windowEndSec + access.walkSeconds

            val pStart = data.stopPatternStart(stopIdx)
            val pEnd = data.stopPatternEnd(stopIdx)
            for (idx in pStart until pEnd) {
                val p = data.stopPatternAt(idx)
                val lineAllowed = if (precomputedAllowedPattern != null) {
                    precomputedAllowedPattern[p]
                } else {
                    tripSettings.isLineAllowed(data.patternRouteType[p], data.patternRouteShortName[p], data.patternAgency[p])
                }
                if (!lineAllowed) continue
                val pos = data.stopPatternPosAt(idx)
                if (pos >= data.patternStopCount(p) - 1) continue

                val tStart = data.patternTripStart(p)
                val tEnd = data.patternTripEnd(p)
                // Бинарный поиск первого возможного рейса с учётом возможного опоздания
                val floor = minStopDep - MAX_EXPECTED_DELAY_SEC
                var lo = tStart
                var hi = tEnd
                while (lo < hi) {
                    val mid = (lo + hi) ushr 1
                    if (data.tripDepartureAt(mid, pos) < floor) lo = mid + 1 else hi = mid
                }
                for (t in lo until tEnd) {
                    if (!data.isTripActiveOnTargetDay(t)) continue
                    val sched = data.tripDepartureAt(t, pos)
                    if (sched > maxStopDep + MAX_EXPECTED_EARLY_SEC) break
                    if (!data.tripCanBoardAt(t, pos)) continue
                    if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                    val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                    val effDep = sched + delay
                    if (effDep in minStopDep..maxStopDep) {
                        val originTime = (effDep - access.walkSeconds).coerceAtLeast(windowStartSec)
                        val bucketed = windowStartSec + ((originTime - windowStartSec) / bucketSec) * bucketSec
                        addProbe(bucketed)
                    }
                }
                if (minStopDep < 6 * 3600 && data.hasOvernightTrips) {
                    for (t in tEnd - 1 downTo tStart) {
                        if (data.tripFirstDepartureSec(t) < OVERNIGHT_SCAN_FLOOR_SEC) break
                        if (!data.isTripActiveOnPrevDay(t)) continue
                        val rawSched = data.tripDepartureAt(t, pos)
                        if (rawSched < 86_400) continue
                        if (!data.tripCanBoardAt(t, pos)) continue
                        if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                        val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                        val effDep = (rawSched - 86_400) + delay
                        if (effDep in minStopDep..maxStopDep) {
                            val originTime = (effDep - access.walkSeconds).coerceAtLeast(windowStartSec)
                            val bucketed = windowStartSec + ((originTime - windowStartSec) / bucketSec) * bucketSec
                            addProbe(bucketed)
                        }
                    }
                }
            }
        }

        if (count <= 1) return intArrayOf(windowStartSec)
        java.util.Arrays.sort(buf, 0, count)
        var uniqueCount = 1
        var lastVal = buf[0]
        for (i in 1 until count) {
            val v = buf[i]
            if (v != lastVal) {
                buf[uniqueCount++] = v
                lastVal = v
            }
        }
        val probeCap = maxProbes.coerceAtLeast(2)
        if (uniqueCount <= probeCap || preferEarliest) {
            return buf.copyOf(minOf(uniqueCount, probeCap))
        }

        // Трёхзонная стратифицированная выборка:
        // - ближайшая зона (первые 30 мин): плотное покрытие (~45% квоты, шаг ~2–3 мин),
        //   чтобы не пропускать трамвайные пересадки между рейсами частого прямого автобуса;
        // - средняя зона (30–90 мин): ~32% квоты;
        // - дальняя зона (90–210 мин): оставшаяся квота для редких пригородных волн.
        val immediateHorizonSec = windowStartSec + 30 * 60
        val midHorizonSec = windowStartSec + 90 * 60
        var immediateEndIdx = 0
        while (immediateEndIdx + 1 < uniqueCount && buf[immediateEndIdx + 1] <= immediateHorizonSec) {
            immediateEndIdx++
        }
        var midEndIdx = immediateEndIdx
        while (midEndIdx + 1 < uniqueCount && buf[midEndIdx + 1] <= midHorizonSec) {
            midEndIdx++
        }
        val sampled = IntArray(probeCap)
        var outCount = 0
        var lastPickedIdx = -1
        fun appendIdx(idx: Int) {
            if (idx > lastPickedIdx && outCount < probeCap) {
                sampled[outCount++] = buf[idx]
                lastPickedIdx = idx
            }
        }
        fun sampleRange(startIdx: Int, endIdx: Int, budget: Int) {
            if (budget <= 0 || startIdx > endIdx) return
            val countInRange = endIdx - startIdx + 1
            if (countInRange <= budget) {
                for (i in startIdx..endIdx) appendIdx(i)
            } else if (budget == 1) {
                appendIdx(endIdx)
            } else {
                val span = endIdx - startIdx
                for (i in 0 until budget) {
                    val pick = startIdx + ((i.toLong() * span) / (budget - 1)).toInt()
                    appendIdx(pick)
                }
            }
        }

        val desiredImmediate = ((probeCap * 45) / 100).coerceAtLeast(2)
        sampleRange(0, immediateEndIdx, desiredImmediate)

        val midStartIdx = (lastPickedIdx + 1).coerceAtMost(uniqueCount - 1)
        val remainingAfterImmediate = probeCap - outCount
        val hasFarZone = midEndIdx < uniqueCount - 1
        val desiredMid = if (hasFarZone) {
            ((remainingAfterImmediate * 56) / 100).coerceAtLeast(1)
        } else {
            remainingAfterImmediate
        }
        if (midStartIdx <= midEndIdx && midStartIdx > lastPickedIdx) {
            sampleRange(midStartIdx, midEndIdx, desiredMid)
        }

        val remainingBudget = probeCap - outCount
        val tailStartIdx = (lastPickedIdx + 1).coerceAtMost(uniqueCount - 1)
        if (remainingBudget > 0 && tailStartIdx > lastPickedIdx) {
            sampleRange(tailStartIdx, uniqueCount - 1, remainingBudget)
        }
        return if (outCount == sampled.size) sampled else sampled.copyOf(outCount)
    }

    /**
     * Плоский примитивный пул меток для трёхкритериального McRAPTOR
     * (время прибытия + число пересадок + суммарное время пешком) без аллокации объектов в раундах.
     */
    private class FlatLabelArena(initialCapacity: Int) {
        var size: Int = 0
            private set

        var arrSec: IntArray = IntArray(initialCapacity)
        var walkSec: IntArray = IntArray(initialCapacity)
        var startTimeSec: IntArray = IntArray(initialCapacity)
        var parentType: IntArray = IntArray(initialCapacity)
        var parentStop: IntArray = IntArray(initialCapacity)
        var parentLabelId: IntArray = IntArray(initialCapacity)
        var parentTrip: IntArray = IntArray(initialCapacity)
        var parentBoardPos: IntArray = IntArray(initialCapacity)
        var parentAlightPos: IntArray = IntArray(initialCapacity)
        var walkDistMeters: IntArray = IntArray(initialCapacity)
        var parentOvernightShift: IntArray = IntArray(initialCapacity)

        fun reset() {
            size = 0
        }

        fun add(
            arrivalSec: Int,
            cumWalkSec: Int,
            originStartTimeSec: Int,
            pType: Int,
            pStop: Int,
            pLabelId: Int,
            pTrip: Int,
            pBoardPos: Int,
            pAlightPos: Int,
            edgeWalkDist: Int,
            pOvernightShift: Int = 0
        ): Int {
            val id = size
            if (id >= arrSec.size) {
                val newCap = arrSec.size * 2
                arrSec = arrSec.copyOf(newCap)
                walkSec = walkSec.copyOf(newCap)
                startTimeSec = startTimeSec.copyOf(newCap)
                parentType = parentType.copyOf(newCap)
                parentStop = parentStop.copyOf(newCap)
                parentLabelId = parentLabelId.copyOf(newCap)
                parentTrip = parentTrip.copyOf(newCap)
                parentBoardPos = parentBoardPos.copyOf(newCap)
                parentAlightPos = parentAlightPos.copyOf(newCap)
                walkDistMeters = walkDistMeters.copyOf(newCap)
                parentOvernightShift = parentOvernightShift.copyOf(newCap)
            }
            arrSec[id] = arrivalSec
            walkSec[id] = cumWalkSec
            startTimeSec[id] = originStartTimeSec
            parentType[id] = pType
            parentStop[id] = pStop
            parentLabelId[id] = pLabelId
            parentTrip[id] = pTrip
            parentBoardPos[id] = pBoardPos
            parentAlightPos[id] = pAlightPos
            walkDistMeters[id] = edgeWalkDist
            parentOvernightShift[id] = pOvernightShift
            size = id + 1
            return id
        }
    }

    /**
     * Переиспользуемый буфер примитивных массивов для одного поискового запроса RAPTOR
     * (убирает десятки повторных аллокаций при прогоне Range-RAPTOR и модальных проходах).
     */
    private class RaptorScratch(
        val stopCount: Int,
        val patternCount: Int,
        val maxRounds: Int,
        val stride: Int
    ) {
        val isTargetStop = BooleanArray(stopCount)
        val allowedStop = BooleanArray(stopCount)
        val allowedPattern = BooleanArray(patternCount)
        var cachedDataRef: RaptorSchedule? = null
        var cachedSettings: TripSettings? = null
        var cachedTargetRef: IntArray? = null
        var cachedOriginSize: Int = -1

        val arena = FlatLabelArena(maxOf(stopCount * 2, 2048))
        val bagCount = Array(maxRounds + 1) { IntArray(stopCount) }
        val bagLabelIds = Array(maxRounds + 1) { IntArray(stopCount * stride) }
        val markedStops = BooleanArray(stopCount)
        val markedList = IntArray(stopCount)
        val nextMarked = BooleanArray(stopCount)
        val nextMarkedList = IntArray(stopCount)
        val patternEarliestPos = IntArray(patternCount) { INF }
        val activePatterns = IntArray(patternCount)

        val rideTrip = IntArray(stride)
        val rideDelay = IntArray(stride)
        val rideShift = IntArray(stride)
        val rideBoardStop = IntArray(stride)
        val rideBoardPos = IntArray(stride)
        val rideBoardLabelId = IntArray(stride)
        val rideWalkSec = IntArray(stride)
        val rideWalkDist = IntArray(stride)
        val rideStartTime = IntArray(stride)

        val targetRound = IntArray(64)
        val targetStopArr = IntArray(64)
        val targetLabelArr = IntArray(64)
        val targetTotalArr = IntArray(64)
        val targetEffArr = IntArray(64)
        val targetTotalWalk = IntArray(64)
        val targetWalkBucket = IntArray(64)
        val targetStartTime = IntArray(64)
        val targetOvershootArr = IntArray(64)

        val originAccessIdxByStop = IntArray(stopCount) { -1 }
        val touchedOriginStops = IntArray(stopCount)
        var touchedOriginCount: Int = 0

        val targetEgressWalkSec = IntArray(stopCount)
        val targetEgressDistMeters = IntArray(stopCount)
        val touchedTargetStops = IntArray(stopCount)
        var touchedTargetCount: Int = 0

        val touchedBagStops = Array(maxRounds + 1) { IntArray(stopCount) }
        val touchedBagCount = IntArray(maxRounds + 1)

        val probeScratch = IntArray(256)

        private val rangeBucketStride = stopCount * RANGE_WALK_BUCKETS
        val rangeBestTransitArr = IntArray((maxRounds + 1) * rangeBucketStride) { INF }
        val rangeBestFootpathArr = IntArray((maxRounds + 1) * rangeBucketStride) { INF }
        private val hasTouchedRangeTransitRS = BooleanArray((maxRounds + 1) * stopCount)
        private val touchedRangeTransitRS = IntArray((maxRounds + 1) * stopCount)
        private var touchedRangeTransitRSCount: Int = 0
        private val hasTouchedRangeFootpathRS = BooleanArray((maxRounds + 1) * stopCount)
        private val touchedRangeFootpathRS = IntArray((maxRounds + 1) * stopCount)
        private var touchedRangeFootpathRSCount: Int = 0

        private var cachedExcludedZones: Set<String>? = null
        private var cachedQueryRef: ResolvedQuery? = null

        fun prepareMasks(
            data: RaptorSchedule,
            query: ResolvedQuery,
            tripSettings: TripSettings
        ) {
            val dataChanged = cachedDataRef !== data
            val targetChanged = dataChanged || cachedTargetRef !== query.targetStopIndices
            if (targetChanged) {
                java.util.Arrays.fill(isTargetStop, false)
                for (tIdx in query.targetStopIndices) {
                    if (tIdx in 0 until stopCount) isTargetStop[tIdx] = true
                }
            }
            val sameSettings = !dataChanged && cachedSettings == tripSettings
            if (!sameSettings) {
                val excludedUpper = if (tripSettings.excludedLines.isEmpty()) {
                    null
                } else {
                    HashSet<String>(tripSettings.excludedLines.size * 2).apply {
                        for (l in tripSettings.excludedLines) add(l.trim().uppercase())
                    }
                }
                val excludedAgenciesLower = if (tripSettings.excludedAgencies.isEmpty()) {
                    null
                } else {
                    HashSet<String>(tripSettings.excludedAgencies.size * 2).apply {
                        for (a in tripSettings.excludedAgencies) add(a.trim().lowercase())
                    }
                }
                val excludeBuses = tripSettings.excludeBuses
                val enabledModes = tripSettings.enabledTransportModes
                for (p in 0 until patternCount) {
                    val shortName = data.patternRouteShortName[p]
                    val routeType = data.patternRouteType[p]
                    val excluded = excludedUpper != null && shortName.trim().uppercase() in excludedUpper
                    val agencyAllowed = excludedAgenciesLower == null ||
                        CarrierGroup.resolve(data.patternAgency[p], routeType, shortName).key !in excludedAgenciesLower
                    allowedPattern[p] = !excluded &&
                        agencyAllowed &&
                        !(excludeBuses && (routeType == 3 || routeType == 700)) &&
                        TransportMode.matches(routeType, shortName, enabledModes)
                }
            }
            val zonesChanged = dataChanged || cachedExcludedZones != tripSettings.excludedZones
            if (zonesChanged || targetChanged || cachedOriginSize != query.originAccesses.size) {
                val excludedZonesUpper = if (tripSettings.excludedZones.isEmpty()) {
                    null
                } else {
                    HashSet<String>(tripSettings.excludedZones.size * 2).apply {
                        for (z in tripSettings.excludedZones) add(z.trim().uppercase())
                    }
                }
                for (s in 0 until stopCount) {
                    val zoneOk = if (excludedZonesUpper == null) {
                        true
                    } else {
                        val z = data.stopZones[s].trim().uppercase().ifEmpty { "A" }
                        z !in excludedZonesUpper
                    }
                    allowedStop[s] = isTargetStop[s] || zoneOk
                }
                for (access in query.originAccesses) {
                    if (access.stopIdx in 0 until stopCount) {
                        allowedStop[access.stopIdx] = true
                    }
                }
                cachedExcludedZones = tripSettings.excludedZones
            }
            cachedDataRef = data
            cachedSettings = tripSettings
            cachedTargetRef = query.targetStopIndices
            cachedOriginSize = query.originAccesses.size
        }

        fun prepareQueryArrays(query: ResolvedQuery) {
            if (cachedQueryRef === query) return
            for (i in 0 until touchedOriginCount) {
                originAccessIdxByStop[touchedOriginStops[i]] = -1
            }
            touchedOriginCount = 0
            val accesses = query.originAccesses
            for (i in accesses.indices) {
                val s = accesses[i].stopIdx
                if (s in 0 until stopCount) {
                    if (originAccessIdxByStop[s] == -1) {
                        touchedOriginStops[touchedOriginCount++] = s
                    }
                    originAccessIdxByStop[s] = i
                }
            }

            for (i in 0 until touchedTargetCount) {
                val s = touchedTargetStops[i]
                targetEgressWalkSec[s] = 0
                targetEgressDistMeters[s] = 0
            }
            touchedTargetCount = 0
            for ((s, acc) in query.targetEgressMap) {
                if (s in 0 until stopCount && acc.walkSeconds > 0) {
                    targetEgressWalkSec[s] = acc.walkSeconds
                    targetEgressDistMeters[s] = acc.distanceMeters
                    touchedTargetStops[touchedTargetCount++] = s
                }
            }
            cachedQueryRef = query
        }

        fun recordTouchedBag(r: Int, stop: Int) {
            val idx = touchedBagCount[r]
            touchedBagStops[r][idx] = stop
            touchedBagCount[r] = idx + 1
        }

        fun resetForRun(rounds: Int) {
            arena.reset()
            for (r in 0..rounds) {
                val cnt = touchedBagCount[r]
                val stops = touchedBagStops[r]
                val counts = bagCount[r]
                for (i in 0 until cnt) {
                    counts[stops[i]] = 0
                }
                touchedBagCount[r] = 0
            }
        }

        fun resetRangeBest() {
            for (i in 0 until touchedRangeTransitRSCount) {
                val rs = touchedRangeTransitRS[i]
                hasTouchedRangeTransitRS[rs] = false
                val base = rs * RANGE_WALK_BUCKETS
                for (b in 0 until RANGE_WALK_BUCKETS) {
                    rangeBestTransitArr[base + b] = INF
                }
            }
            touchedRangeTransitRSCount = 0
            for (i in 0 until touchedRangeFootpathRSCount) {
                val rs = touchedRangeFootpathRS[i]
                hasTouchedRangeFootpathRS[rs] = false
                val base = rs * RANGE_WALK_BUCKETS
                for (b in 0 until RANGE_WALK_BUCKETS) {
                    rangeBestFootpathArr[base + b] = INF
                }
            }
            touchedRangeFootpathRSCount = 0
        }

        fun getRangeBestTransit(round: Int, stop: Int, walkBucket: Int): Int {
            val wb = walkBucket.coerceIn(0, RANGE_WALK_BUCKETS - 1)
            return rangeBestTransitArr[(round * stopCount + stop) * RANGE_WALK_BUCKETS + wb]
        }

        fun getRangeBestFootpath(round: Int, stop: Int, walkBucket: Int): Int {
            val wb = walkBucket.coerceIn(0, RANGE_WALK_BUCKETS - 1)
            return rangeBestFootpathArr[(round * stopCount + stop) * RANGE_WALK_BUCKETS + wb]
        }

        fun updateRangeBestTransit(fromRound: Int, maxRound: Int, stop: Int, walkBucket: Int, arr: Int) {
            val startWb = walkBucket.coerceIn(0, RANGE_WALK_BUCKETS - 1)
            for (r in fromRound..maxRound) {
                val rs = r * stopCount + stop
                val base = rs * RANGE_WALK_BUCKETS
                if (!hasTouchedRangeTransitRS[rs]) {
                    hasTouchedRangeTransitRS[rs] = true
                    touchedRangeTransitRS[touchedRangeTransitRSCount++] = rs
                }
                for (wb in startWb until RANGE_WALK_BUCKETS) {
                    if (arr < rangeBestTransitArr[base + wb]) {
                        rangeBestTransitArr[base + wb] = arr
                    } else {
                        break
                    }
                }
            }
        }

        fun updateRangeBestFootpath(fromRound: Int, maxRound: Int, stop: Int, walkBucket: Int, arr: Int) {
            val startWb = walkBucket.coerceIn(0, RANGE_WALK_BUCKETS - 1)
            for (r in fromRound..maxRound) {
                val rs = r * stopCount + stop
                val base = rs * RANGE_WALK_BUCKETS
                if (!hasTouchedRangeFootpathRS[rs]) {
                    hasTouchedRangeFootpathRS[rs] = true
                    touchedRangeFootpathRS[touchedRangeFootpathRSCount++] = rs
                }
                for (wb in startWb until RANGE_WALK_BUCKETS) {
                    if (arr < rangeBestFootpathArr[base + wb]) {
                        rangeBestFootpathArr[base + wb] = arr
                    } else {
                        break
                    }
                }
            }
        }
    }

    private fun executeRaptorCore(
        data: RaptorSchedule,
        query: ResolvedQuery,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripDelayByIdx: IntArray? = null,
        maxTransfers: Int,
        tripSettings: TripSettings,
        alternativeTag: JourneyAlternativeTag,
        maxFootpathMetersOverride: Int? = null,
        maxTransferWaitSecOverride: Int? = null,
        scratch: RaptorScratch? = null,
        virtualFootpaths: Map<Int, List<VirtualCustomFootpath>> = emptyMap(),
        useRangeBestPruning: Boolean = false,
        recordRangeBest: Boolean = false,
        effMaxDelayOverride: Int = -1,
        effMaxEarlyOverride: Int = -1
    ): List<RawCandidate> {
        val originAccesses = query.originAccesses
        val targetStopIndices = query.targetStopIndices
        if (originAccesses.isEmpty() || targetStopIndices.isEmpty() || data.stopCount == 0) return emptyList()
        val passStartNs = System.nanoTime()

        val rounds = maxTransfers + 1
        val stopCount = data.stopCount
        val patternCount = data.patternCount
        val resolvedDelayByIdx = tripDelayByIdx ?: data.resolveTripDelayArray(tripDelays)
        val effMaxDelaySec: Int
        val effMaxEarlySec: Int
        if (resolvedDelayByIdx == null) {
            effMaxDelaySec = 0
            effMaxEarlySec = 0
        } else if (effMaxDelayOverride >= 0 && effMaxEarlyOverride >= 0) {
            effMaxDelaySec = effMaxDelayOverride
            effMaxEarlySec = effMaxEarlyOverride
        } else if (tripDelays.isNotEmpty()) {
            val d = data.liveMaxDelaySec(tripDelays)
            val e = data.liveMaxEarlySec(tripDelays)
            if (d > 0 || e > 0) {
                effMaxDelaySec = d
                effMaxEarlySec = e
            } else {
                var maxD = 0
                var maxE = 0
                for (v in tripDelays.values) {
                    if (v > maxD) maxD = v
                    else if (-v > maxE) maxE = -v
                }
                effMaxDelaySec = maxD.coerceIn(0, MAX_EXPECTED_DELAY_SEC)
                effMaxEarlySec = maxE.coerceIn(0, MAX_EXPECTED_EARLY_SEC)
            }
        } else {
            effMaxDelaySec = MAX_EXPECTED_DELAY_SEC
            effMaxEarlySec = MAX_EXPECTED_EARLY_SEC
        }

        val minTransferSec = if (tripSettings.allowRiskyTransfers) {
            maxOf(MIN_SAME_STOP_TRANSFER_SEC, minOf(tripSettings.minTransferSeconds, 90))
        } else {
            maxOf(BEST_MIN_TRANSFER_SEC, tripSettings.minTransferSeconds)
        }
        val maxFootpathMeters = (maxFootpathMetersOverride ?: maxTransferWalkMeters(tripSettings.routePreference))
            .coerceAtMost(RoutingConfig.MAX_INTERNAL_TRANSFER_WALK_METERS)
        val isEvening = isEveningOrNight(departureTimeSec)
        val effectiveMaxTransferWaitSec = maxTransferWaitSecOverride ?: if (isEvening) {
            GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
        } else {
            GeneralizedCostRanker.DAY_MAX_TRANSFER_WAIT_SEC
        }

        val activeScratch = if (scratch != null && rounds <= scratch.maxRounds && scratch.stopCount == stopCount) {
            scratch
        } else {
            RaptorScratch(stopCount, patternCount, rounds, PARETO_BAG_CAPACITY)
        }
        activeScratch.prepareMasks(data, query, tripSettings)
        activeScratch.prepareQueryArrays(query)
        activeScratch.resetForRun(rounds)

        val isTargetStop = activeScratch.isTargetStop
        val allowedPattern = activeScratch.allowedPattern
        val allowedStop = activeScratch.allowedStop
        val stride = activeScratch.stride
        val arena = activeScratch.arena
        val bagCount = activeScratch.bagCount
        val bagLabelIds = activeScratch.bagLabelIds
        val markedStops = activeScratch.markedStops
        val markedList = activeScratch.markedList
        val nextMarked = activeScratch.nextMarked
        val nextMarkedList = activeScratch.nextMarkedList
        val patternEarliestPos = activeScratch.patternEarliestPos
        val activePatterns = activeScratch.activePatterns
        val targetEgressWalk = activeScratch.targetEgressWalkSec
        val stopIsRail = data.stopIsRail
        val stopCrossModalHubMin = data.stopSameHubCrossModalMinTransferSec

        // Целевые границы Парето для быстрого отсечения заведомо проигрышных ветвей
        var targetBestArr = INF
        var targetBestRound = Int.MAX_VALUE
        var targetBestZeroWalkArr = INF
        var targetBestMinWalk = INF

        fun updateTargetBounds(k: Int, stopIdx: Int, arrAtStop: Int, walkAtStop: Int, pType: Int) {
            if (!isTargetStop[stopIdx]) return
            val egressWalk = targetEgressWalk[stopIdx]
            // Запрет egress после footpath: целевая граница обновляется только для допустимых состояний
            if (egressWalk > 0 && pType == PARENT_FOOTPATH) return
            val totalArr = arrAtStop + egressWalk
            val totalWalk = walkAtStop + egressWalk
            if (totalArr < targetBestArr || (totalArr == targetBestArr && k < targetBestRound)) {
                targetBestArr = totalArr
                targetBestRound = k
            }
            if (totalWalk < targetBestMinWalk || (totalWalk == targetBestMinWalk && totalArr < targetBestZeroWalkArr)) {
                targetBestMinWalk = totalWalk
                targetBestZeroWalkArr = totalArr
            }
        }

        /**
         * Пытается вставить метку в трёхкритериальный Парето-набор `(arrival, transfers=k-1, walkBucket)`
         * с детерминированным tie-breaking по `(cumWalkSec, -originStartTimeSec)` при равном прибытии.
         */
        fun tryInsertLabel(
            k: Int,
            stop: Int,
            arr: Int,
            cumWalkSec: Int,
            originStartTimeSec: Int,
            pType: Int,
            pStop: Int,
            pLabelId: Int,
            pTrip: Int,
            pBoardPos: Int,
            pAlightPos: Int,
            edgeWalkDist: Int,
            pOvernightShift: Int = 0
        ): Boolean {
            val walkBucket = cumWalkSec / PARETO_WALK_BUCKET_SEC

            if (useRangeBestPruning && k > 0) {
                if (pType == PARENT_TRANSIT) {
                    if (arr >= activeScratch.getRangeBestTransit(k, stop, walkBucket)) return false
                } else if (pType == PARENT_FOOTPATH) {
                    if (arr >= activeScratch.getRangeBestFootpath(k, stop, walkBucket)) return false
                }
            }

            // 1. Быстрая целевая отсечка:
            if (k > 0 && targetBestArr < INF) {
                if (arr > targetBestArr + PARETO_TARGET_SLACK_SEC) return false
                if (k > targetBestRound && arr >= targetBestArr && cumWalkSec >= targetBestMinWalk) return false
                if (arr >= targetBestZeroWalkArr && cumWalkSec >= targetBestMinWalk &&
                    (arr > targetBestZeroWalkArr || cumWalkSec > targetBestMinWalk)
                ) return false
            }

            // 2. Проверка доминирования по раундам 0..k (сравнение пешего времени бакетами по 150 сек)
            val blockFootpathDomination = targetEgressWalk[stop] > 0
            val base = stop * stride
            val minCheckRound = if (isTargetStop[stop] && k > 0) 1 else 0
            for (r in minCheckRound..k) {
                val cnt = bagCount[r][stop]
                val ids = bagLabelIds[r]
                for (i in 0 until cnt) {
                    val existingId = ids[base + i]
                    // На остановке с egress метка PARENT_FOOTPATH не может выйти к цели —
                    // она не должна доминировать валидную посадку/высадку с транспорта.
                    if (blockFootpathDomination &&
                        pType != PARENT_FOOTPATH &&
                        arena.parentType[existingId] == PARENT_FOOTPATH
                    ) {
                        continue
                    }
                    val exArr = arena.arrSec[existingId]
                    val exWalk = arena.walkSec[existingId]
                    val exBucket = exWalk / PARETO_WALK_BUCKET_SEC
                    if (exArr <= arr && exBucket <= walkBucket) {
                        if (r == k && exArr == arr && exBucket == walkBucket) {
                            if (cumWalkSec < exWalk) continue
                            if (cumWalkSec == exWalk && originStartTimeSec > arena.startTimeSec[existingId]) continue
                        }
                        return false
                    }
                }
            }

            // 3. Удаляем из раунда k метки, доминируемые новым кандидатом
            val curIds = bagLabelIds[k]
            var curCnt = bagCount[k][stop]
            var writeIdx = 0
            for (i in 0 until curCnt) {
                val exId = curIds[base + i]
                if (blockFootpathDomination &&
                    pType == PARENT_FOOTPATH &&
                    arena.parentType[exId] != PARENT_FOOTPATH
                ) {
                    curIds[base + writeIdx] = exId
                    writeIdx++
                    continue
                }
                val exArr = arena.arrSec[exId]
                val exWalk = arena.walkSec[exId]
                val exBucket = exWalk / PARETO_WALK_BUCKET_SEC
                val dominatedByNew = (arr <= exArr && walkBucket <= exBucket) && (
                    arr < exArr ||
                        walkBucket < exBucket ||
                        cumWalkSec < exWalk ||
                        (cumWalkSec == exWalk && originStartTimeSec >= arena.startTimeSec[exId])
                    )
                if (!dominatedByNew) {
                    curIds[base + writeIdx] = exId
                    writeIdx++
                }
            }
            curCnt = writeIdx

            // 4. Если мешок полон, заменяем наихудшую по (arr + walkSec * 2), если кандидат лучше
            val wasEmpty = bagCount[k][stop] == 0
            if (curCnt < stride) {
                val newId = arena.add(
                    arrivalSec = arr,
                    cumWalkSec = cumWalkSec,
                    originStartTimeSec = originStartTimeSec,
                    pType = pType,
                    pStop = pStop,
                    pLabelId = pLabelId,
                    pTrip = pTrip,
                    pBoardPos = pBoardPos,
                    pAlightPos = pAlightPos,
                    edgeWalkDist = edgeWalkDist,
                    pOvernightShift = pOvernightShift
                )
                curIds[base + curCnt] = newId
                bagCount[k][stop] = curCnt + 1
                if (wasEmpty) {
                    activeScratch.recordTouchedBag(k, stop)
                }
            } else {
                var worstPos = -1
                var worstScore = arr + cumWalkSec * 2
                for (i in 0 until stride) {
                    val exId = curIds[base + i]
                    val sc = arena.arrSec[exId] + arena.walkSec[exId] * 2
                    if (sc > worstScore || (sc == worstScore && originStartTimeSec > arena.startTimeSec[exId])) {
                        worstScore = sc
                        worstPos = i
                    }
                }
                if (worstPos < 0) return false
                val newId = arena.add(
                    arrivalSec = arr,
                    cumWalkSec = cumWalkSec,
                    originStartTimeSec = originStartTimeSec,
                    pType = pType,
                    pStop = pStop,
                    pLabelId = pLabelId,
                    pTrip = pTrip,
                    pBoardPos = pBoardPos,
                    pAlightPos = pAlightPos,
                    edgeWalkDist = edgeWalkDist,
                    pOvernightShift = pOvernightShift
                )
                curIds[base + worstPos] = newId
            }

            if (k > 0) {
                updateTargetBounds(k, stop, arr, cumWalkSec, pType)
            }
            return true
        }

        var markedCount = 0

        for (access in originAccesses) {
            val arrival = departureTimeSec + access.walkSeconds
            if (tryInsertLabel(
                    k = 0,
                    stop = access.stopIdx,
                    arr = arrival,
                    cumWalkSec = access.walkSeconds,
                    originStartTimeSec = departureTimeSec,
                    pType = PARENT_ORIGIN,
                    pStop = -1,
                    pLabelId = -1,
                    pTrip = -1,
                    pBoardPos = -1,
                    pAlightPos = -1,
                    edgeWalkDist = access.distanceMeters
                )
            ) {
                if (!markedStops[access.stopIdx]) {
                    markedStops[access.stopIdx] = true
                    markedList[markedCount++] = access.stopIdx
                }
            }
        }

        if (query.allowOriginFootpathExpansion && originAccesses.all { it.walkSeconds == 0 }) {
            for (access in originAccesses) {
                val startStop = access.stopIdx
                val baseLabelId = if (bagCount[0][startStop] > 0) bagLabelIds[0][startStop * stride] else -1
                val fpStart = data.footpathStart(startStop)
                val fpEnd = data.footpathEnd(startStop)
                for (f in fpStart until fpEnd) {
                    val toStop = data.footpathToStopAt(f)
                    if (!allowedStop[toStop] || isTargetStop[toStop]) continue
                    if (data.footpathDistanceMetersAt(f) > maxFootpathMeters) continue
                    val wSec = data.footpathWalkSecAt(f, tripSettings.walkingPace.speedMps)
                    val arr = departureTimeSec + wSec
                    if (tryInsertLabel(
                            k = 0,
                            stop = toStop,
                            arr = arr,
                            cumWalkSec = wSec,
                            originStartTimeSec = departureTimeSec,
                            pType = PARENT_FOOTPATH,
                            pStop = startStop,
                            pLabelId = baseLabelId,
                            pTrip = -1,
                            pBoardPos = -1,
                            pAlightPos = -1,
                            edgeWalkDist = data.footpathDistanceMetersAt(f)
                        )
                    ) {
                        if (!markedStops[toStop]) {
                            markedStops[toStop] = true
                            markedList[markedCount++] = toStop
                        }
                    }
                }
            }
        }

        val rideTrip = activeScratch.rideTrip
        val rideDelay = activeScratch.rideDelay
        val rideShift = activeScratch.rideShift
        val rideBoardStop = activeScratch.rideBoardStop
        val rideBoardPos = activeScratch.rideBoardPos
        val rideBoardLabelId = activeScratch.rideBoardLabelId
        val rideWalkSec = activeScratch.rideWalkSec
        val rideWalkDist = activeScratch.rideWalkDist
        val rideStartTime = activeScratch.rideStartTime

        for (k in 1..rounds) {
            if (k >= 4 && targetBestRound == 1 && targetBestArr < INF) break
            var activePatternCount = 0
            for (m in 0 until markedCount) {
                val s = markedList[m]
                val pStart = data.stopPatternStart(s)
                val pEnd = data.stopPatternEnd(s)
                for (idx in pStart until pEnd) {
                    val p = data.stopPatternAt(idx)
                    if (!allowedPattern[p]) continue
                    val pos = data.stopPatternPosAt(idx)
                    if (patternEarliestPos[p] == INF) {
                        activePatterns[activePatternCount++] = p
                        patternEarliestPos[p] = pos
                    } else if (pos < patternEarliestPos[p]) {
                        patternEarliestPos[p] = pos
                    }
                }
            }

            if (activePatternCount == 0) break

            var nextMarkedCount = 0

            for (apIdx in 0 until activePatternCount) {
                val p = activePatterns[apIdx]
                val startPos = patternEarliestPos[p]
                patternEarliestPos[p] = INF

                val pStopCount = data.patternStopCount(p)
                val tripStart = data.patternTripStart(p)
                val tripEnd = data.patternTripEnd(p)
                if (tripStart >= tripEnd) continue

                var activeRides = 0
                val nextIsTram = data.patternRouteType[p] == 0

                for (pos in startPos until pStopCount) {
                    val stop = data.patternStopAt(p, pos)

                    // Если остановка в исключённой зоне — нельзя через неё ехать/выходить
                    if (!allowedStop[stop]) {
                        activeRides = 0
                        continue
                    }

                    // 1. Высадка всех активных Парето-рейсов на текущей остановке (учитываем drop_off_type != 1)
                    if (activeRides > 0) {
                        val stopGroup = data.stopGroupIds[stop]
                        for (r in 0 until activeRides) {
                            val bStop = rideBoardStop[r]
                            if (bStop >= 0 && stopGroup == data.stopGroupIds[bStop]) continue
                            val tIdx = rideTrip[r]
                            if (!data.tripCanAlightAt(tIdx, pos)) continue
                            val effectiveArr = data.tripArrivalAt(tIdx, pos) + rideDelay[r]
                            if (effectiveArr < arena.arrSec[rideBoardLabelId[r]]) continue
                            if (tryInsertLabel(
                                    k = k,
                                    stop = stop,
                                    arr = effectiveArr,
                                    cumWalkSec = rideWalkSec[r],
                                    originStartTimeSec = rideStartTime[r],
                                    pType = PARENT_TRANSIT,
                                    pStop = bStop,
                                    pLabelId = rideBoardLabelId[r],
                                    pTrip = tIdx,
                                    pBoardPos = rideBoardPos[r],
                                    pAlightPos = pos,
                                    edgeWalkDist = 0,
                                    pOvernightShift = rideShift[r]
                                )
                            ) {
                                if (!nextMarked[stop]) {
                                    nextMarked[stop] = true
                                    nextMarkedList[nextMarkedCount++] = stop
                                }
                            }
                        }
                    }

                    // 2. Посадка на паттерн со всех недоминируемых меток предыдущего раунда (k - 1)
                    if (pos < pStopCount - 1) {
                        val prevCnt = bagCount[k - 1][stop]
                        if (prevCnt > 0) {
                            val prevBase = stop * stride
                            val prevIds = bagLabelIds[k - 1]
                            for (i in 0 until prevCnt) {
                                val prevId = prevIds[prevBase + i]
                                val prevArrAtStop = arena.arrSec[prevId]
                                val prevWalk = arena.walkSec[prevId]
                                val prevType = arena.parentType[prevId]

                                val transferBuffer = if (k > 1 && prevType != PARENT_FOOTPATH) {
                                    if (data.transferForbidden(stop, stop)) continue
                                    val prevTripIdx = arena.parentTrip[prevId]
                                    val prevPatternIdx = if (prevTripIdx >= 0) data.tripPatternIndex(prevTripIdx) else -1
                                    val prevIsTram = prevType == PARENT_TRANSIT && prevPatternIdx >= 0 && data.patternRouteType[prevPatternIdx] == 0
                                    val baseBuf = if (prevIsTram && nextIsTram) {
                                        minOf(minTransferSec, 120)
                                    } else {
                                        minTransferSec
                                    }
                                    val hubMin = if (prevIsTram != nextIsTram) stopCrossModalHubMin[stop] else 0
                                    if (hubMin > 0) maxOf(baseBuf, hubMin) else baseBuf
                                } else {
                                    0
                                }

                                val minBoardTime = prevArrAtStop + transferBuffer
                                val candidateTrip = findEarliestTrip(
                                    data = data,
                                    tripStart = tripStart,
                                    tripEnd = tripEnd,
                                    pos = pos,
                                    minDepartureSec = minBoardTime,
                                    tripDelayByIdx = resolvedDelayByIdx,
                                    lowFloorOnly = tripSettings.lowFloorOnly,
                                    maxDelaySec = effMaxDelaySec,
                                    maxEarlySec = effMaxEarlySec
                                )
                                if (candidateTrip == -1) continue

                                val candDelay = if (resolvedDelayByIdx != null) resolvedDelayByIdx[candidateTrip] else 0
                                val rawCandDep = data.tripDepartureAt(candidateTrip, pos) + candDelay
                                // Сдвиг -86400 допустим ИСКЛЮЧИТЕЛЬНО для вчерашнего ночного рейса (prev_),
                                // который после сдвига всё ещё отправляется >= minBoardTime (иначе это рейс cur_ следующей ночи!)
                                val candShift = if (
                                    minBoardTime < 6 * 3600 &&
                                    data.hasOvernightTrips &&
                                    data.isTripActiveOnPrevDay(candidateTrip) &&
                                    data.tripDepartureAt(candidateTrip, pos) >= 86_400 &&
                                    (rawCandDep - 86_400) >= minBoardTime
                                ) -86_400 else 0
                                val candEffOffset = candDelay + candShift
                                val candDep = rawCandDep + candShift
                                if (candDep < minBoardTime) continue
                                if (k > 1 && (candDep - prevArrAtStop) > effectiveMaxTransferWaitSec) continue

                                val candStartTime = if (k == 1) {
                                    (candDep - prevWalk).coerceAtLeast(departureTimeSec)
                                } else {
                                    arena.startTimeSec[prevId]
                                }

                                // Проверяем Парето-доминирование среди активных поездок на этом паттерне (с бакетизацией ходьбы по 150 сек)
                                val prevBucket = prevWalk / PARETO_WALK_BUCKET_SEC
                                val prevWalkDist = if (k == 1) arena.walkDistMeters[prevId] else 0
                                var dominated = false
                                var replacedSameTrip = false
                                for (r in 0 until activeRides) {
                                    val rTrip = rideTrip[r]
                                    val rDep = data.tripDepartureAt(rTrip, pos) + rideDelay[r]
                                    val rWalk = rideWalkSec[r]
                                    val rBucket = rWalk / PARETO_WALK_BUCKET_SEC
                                    if (rTrip == candidateTrip && rideShift[r] == candShift) {
                                        val isLaterStop = pos > rideBoardPos[r]
                                        val rDist = rideWalkDist[r]
                                        val betterBoard = if (isLaterStop) {
                                            prevWalk < rWalk ||
                                                (prevWalk == rWalk && prevWalkDist <= rDist)
                                        } else {
                                            prevWalk < rWalk ||
                                                (prevWalk == rWalk && prevWalkDist < rDist) ||
                                                (prevWalk == rWalk && prevWalkDist == rDist && candStartTime > rideStartTime[r])
                                        }
                                        if (betterBoard) {
                                            rideBoardStop[r] = stop
                                            rideBoardPos[r] = pos
                                            rideBoardLabelId[r] = prevId
                                            rideWalkSec[r] = prevWalk
                                            rideWalkDist[r] = prevWalkDist
                                            rideStartTime[r] = candStartTime
                                        }
                                        replacedSameTrip = true
                                        break
                                    }
                                    if (rDep <= candDep && rBucket <= prevBucket) {
                                        if (rDep == candDep && rBucket == prevBucket) {
                                            if (prevWalk < rWalk) continue
                                            if (prevWalk == rWalk && candStartTime > rideStartTime[r]) continue
                                        }
                                        dominated = true
                                        break
                                    }
                                }
                                if (dominated || replacedSameTrip) continue

                                // Убираем активные поездки, которые строго доминируются новой посадкой
                                var writeR = 0
                                for (r in 0 until activeRides) {
                                    val rDep = data.tripDepartureAt(rideTrip[r], pos) + rideDelay[r]
                                    val rWalk = rideWalkSec[r]
                                    val rBucket = rWalk / PARETO_WALK_BUCKET_SEC
                                    val dominatedByNew = (candDep <= rDep && prevBucket <= rBucket) && (
                                        candDep < rDep ||
                                            prevBucket < rBucket ||
                                            prevWalk < rWalk ||
                                            (prevWalk == rWalk && candStartTime >= rideStartTime[r])
                                        )
                                    if (!dominatedByNew) {
                                        if (writeR != r) {
                                            rideTrip[writeR] = rideTrip[r]
                                            rideDelay[writeR] = rideDelay[r]
                                            rideShift[writeR] = rideShift[r]
                                            rideBoardStop[writeR] = rideBoardStop[r]
                                            rideBoardPos[writeR] = rideBoardPos[r]
                                            rideBoardLabelId[writeR] = rideBoardLabelId[r]
                                            rideWalkSec[writeR] = rideWalkSec[r]
                                            rideWalkDist[writeR] = rideWalkDist[r]
                                            rideStartTime[writeR] = rideStartTime[r]
                                        }
                                        writeR++
                                    }
                                }
                                activeRides = writeR

                                if (activeRides < stride) {
                                    rideTrip[activeRides] = candidateTrip
                                    rideDelay[activeRides] = candEffOffset
                                    rideShift[activeRides] = candShift
                                    rideBoardStop[activeRides] = stop
                                    rideBoardPos[activeRides] = pos
                                    rideBoardLabelId[activeRides] = prevId
                                    rideWalkSec[activeRides] = prevWalk
                                    rideWalkDist[activeRides] = prevWalkDist
                                    rideStartTime[activeRides] = candStartTime
                                    activeRides++
                                } else {
                                    // Заменяем наихудшую по (dep + walkSec * 2)
                                    var worstR = -1
                                    var worstSc = candDep + prevWalk * 2
                                    for (r in 0 until stride) {
                                        val rDep = data.tripDepartureAt(rideTrip[r], pos) + rideDelay[r]
                                        val sc = rDep + rideWalkSec[r] * 2
                                        if (sc > worstSc || (sc == worstSc && candStartTime > rideStartTime[r])) {
                                            worstSc = sc
                                            worstR = r
                                        }
                                    }
                                    if (worstR >= 0) {
                                        rideTrip[worstR] = candidateTrip
                                        rideDelay[worstR] = candEffOffset
                                        rideShift[worstR] = candShift
                                        rideBoardStop[worstR] = stop
                                        rideBoardPos[worstR] = pos
                                        rideBoardLabelId[worstR] = prevId
                                        rideWalkSec[worstR] = prevWalk
                                        rideWalkDist[worstR] = prevWalkDist
                                        rideStartTime[worstR] = candStartTime
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Пешие пересадки (Footpaths) только для остановок, обновлённых транспортом в текущем раунде k
            val transitMarkedCount = nextMarkedCount
            val isFinalRound = k == rounds
            for (m in 0 until transitMarkedCount) {
                val s = nextMarkedList[m]
                val cnt = bagCount[k][s]
                if (cnt == 0) continue

                val base = s * stride
                val fpStart = data.footpathStart(s)
                val fpEnd = data.footpathEnd(s)
                val customFps = virtualFootpaths[s]
                if (fpStart >= fpEnd && customFps.isNullOrEmpty()) continue
                val fromIsRail = stopIsRail[s]
                val fromGroup = data.stopGroupIds[s]

                for (i in 0 until cnt) {
                    val srcLabelId = bagLabelIds[k][base + i]
                    // Не соединяем два пеших перехода подряд
                    if (arena.parentType[srcLabelId] == PARENT_FOOTPATH) continue
                    val baseTime = arena.arrSec[srcLabelId]
                    val baseWalk = arena.walkSec[srcLabelId]
                    if (targetBestArr < INF && baseTime > targetBestArr + PARETO_TARGET_SLACK_SEC) continue

                    for (f in fpStart until fpEnd) {
                        val toStop = data.footpathToStopAt(f)
                        if (!allowedStop[toStop]) continue
                        val toTarget = isTargetStop[toStop]
                        if (isFinalRound && (!toTarget || targetEgressWalk[toStop] > 0)) continue
                        val edgeDistMeters = data.footpathDistanceMetersAt(f)
                        if (!toTarget) {
                            val effectiveMaxFp = (if (fromIsRail || stopIsRail[toStop]) {
                                maxOf(maxFootpathMeters, RAIL_TRANSFER_WALK_METERS)
                            } else {
                                maxFootpathMeters
                            }).coerceAtMost(RoutingConfig.MAX_INTERNAL_TRANSFER_WALK_METERS)
                            if (edgeDistMeters > effectiveMaxFp) continue
                        }
                        val edgeWalk = data.footpathWalkSecAt(f, tripSettings.walkingPace.speedMps)
                        val hubMin = data.footpathHubMinTransferSecAt(f)
                        val sameGroup = fromGroup == data.stopGroupIds[toStop]
                        val transferTime = when {
                            toTarget -> edgeWalk
                            hubMin > 0 && sameGroup && !fromIsRail && !stopIsRail[toStop] &&
                                tripSettings.minTransferSeconds <= BEST_MIN_TRANSFER_SEC &&
                                hubMin < minTransferSec ->
                                maxOf(edgeWalk, hubMin)
                            hubMin > 0 -> maxOf(edgeWalk, hubMin, minTransferSec)
                            hubMin == 0 && sameGroup && !fromIsRail && !stopIsRail[toStop] &&
                                tripSettings.minTransferSeconds <= BEST_MIN_TRANSFER_SEC &&
                                edgeWalk in 91..200 -> {
                                val rawDist = GeoUtils.fastFlatDistanceMeters(
                                    data.stopLats[s], data.stopLons[s],
                                    data.stopLats[toStop], data.stopLons[toStop]
                                ).toInt()
                                val matrixMin = PoznanHubTransferMatrix.minTransferSeconds(
                                    fromStopId = data.stopIds[s],
                                    fromStopName = data.stopNames[s],
                                    toStopId = data.stopIds[toStop],
                                    toStopName = data.stopNames[toStop],
                                    distanceMeters = rawDist
                                )
                                if (matrixMin != null && matrixMin <= 90) {
                                    val physWalk = kotlin.math.ceil(rawDist / RoutingConfig.WALK_SPEED_MPS).toInt().coerceAtLeast(15)
                                    maxOf(physWalk, matrixMin)
                                } else {
                                    maxOf(edgeWalk, minTransferSec)
                                }
                            }
                            !tripSettings.allowRiskyTransfers && !sameGroup && edgeDistMeters > 25 ->
                                maxOf(edgeWalk + TRANSFER_SAFETY_BUFFER_SEC, minTransferSec)
                            else -> maxOf(edgeWalk, minTransferSec)
                        }
                        val walkArr = baseTime + transferTime
                        if (targetBestArr < INF && walkArr > targetBestArr + PARETO_TARGET_SLACK_SEC) continue
                        if (tryInsertLabel(
                                k = k,
                                stop = toStop,
                                arr = walkArr,
                                cumWalkSec = baseWalk + edgeWalk,
                                originStartTimeSec = arena.startTimeSec[srcLabelId],
                                pType = PARENT_FOOTPATH,
                                pStop = s,
                                pLabelId = srcLabelId,
                                pTrip = -1,
                                pBoardPos = -1,
                                pAlightPos = -1,
                                edgeWalkDist = edgeDistMeters
                            )
                        ) {
                            if (!nextMarked[toStop]) {
                                nextMarked[toStop] = true
                                nextMarkedList[nextMarkedCount++] = toStop
                            }
                        }
                    }

                    // Односторонние виртуальные рёбра «любимых пересадок» пользователя (строго fromStopId -> toStopId,
                    // действуют даже если расстояние превышает стандартный радиус пересадок)
                    if (!customFps.isNullOrEmpty()) {
                        val srcTripIdx = arena.parentTrip[srcLabelId]
                        val srcPatternIdx = if (srcTripIdx >= 0) data.tripPatternIndex(srcTripIdx) else -1
                        val srcRoute = if (srcPatternIdx >= 0) data.patternRouteShortName[srcPatternIdx] else ""
                        val srcHeadsign = if (srcPatternIdx >= 0) data.patternHeadsign[srcPatternIdx] else ""
                        for (vfp in customFps) {
                            if (srcPatternIdx >= 0 && !vfp.transfer.matchesIncoming(srcRoute, srcHeadsign)) continue
                            val toStop = vfp.toStopIdx
                            if (!allowedStop[toStop]) continue
                            if (isFinalRound && (!isTargetStop[toStop] || targetEgressWalk[toStop] > 0)) continue
                            val walkArr = baseTime + vfp.walkSeconds
                            if (targetBestArr < INF && walkArr > targetBestArr + PARETO_TARGET_SLACK_SEC) continue
                            if (tryInsertLabel(
                                    k = k,
                                    stop = toStop,
                                    arr = walkArr,
                                    cumWalkSec = baseWalk + vfp.walkSeconds,
                                    originStartTimeSec = arena.startTimeSec[srcLabelId],
                                    pType = PARENT_FOOTPATH,
                                    pStop = s,
                                    pLabelId = srcLabelId,
                                    pTrip = -1,
                                    pBoardPos = -1,
                                    pAlightPos = -1,
                                    edgeWalkDist = vfp.distanceMeters
                                )
                            ) {
                                if (!nextMarked[toStop]) {
                                    nextMarked[toStop] = true
                                    nextMarkedList[nextMarkedCount++] = toStop
                                }
                            }
                        }
                    }
                }
            }

            for (m in 0 until markedCount) {
                markedStops[markedList[m]] = false
            }
            for (m in 0 until nextMarkedCount) {
                val s = nextMarkedList[m]
                nextMarked[s] = false
                markedStops[s] = true
                markedList[m] = s
            }
            markedCount = nextMarkedCount
            if (markedCount == 0) break
        }
        for (m in 0 until markedCount) {
            markedStops[markedList[m]] = false
        }

        if (recordRangeBest) {
            for (r in 1..rounds) {
                val tCnt = activeScratch.touchedBagCount[r]
                val tStops = activeScratch.touchedBagStops[r]
                val counts = bagCount[r]
                val ids = bagLabelIds[r]
                for (i in 0 until tCnt) {
                    val s = tStops[i]
                    val cnt = counts[s]
                    val base = s * stride
                    for (j in 0 until cnt) {
                        val lId = ids[base + j]
                        val wb = arena.walkSec[lId] / PARETO_WALK_BUCKET_SEC
                        val arr = arena.arrSec[lId]
                        when (arena.parentType[lId]) {
                            PARENT_TRANSIT -> activeScratch.updateRangeBestTransit(r, rounds, s, wb, arr)
                            PARENT_FOOTPATH -> activeScratch.updateRangeBestFootpath(r, rounds, s, wb, arr)
                        }
                    }
                }
            }
        }

        // Собираем все недоминируемые варианты на целевых остановках по (effArrival, transfers, walkBucket, -startTime)
        val targetRound = activeScratch.targetRound
        val targetStopArr = activeScratch.targetStopArr
        val targetLabelArr = activeScratch.targetLabelArr
        val targetTotalArr = activeScratch.targetTotalArr
        val targetEffArr = activeScratch.targetEffArr
        val targetTotalWalk = activeScratch.targetTotalWalk
        val targetWalkBucket = activeScratch.targetWalkBucket
        val targetStartTime = activeScratch.targetStartTime
        val targetOvershootArr = activeScratch.targetOvershootArr
        var targetCandCount = 0

        for (k in 1..rounds) {
            for (tIdx in targetStopIndices) {
                val cnt = bagCount[k][tIdx]
                if (cnt == 0) continue
                val egressWalk = targetEgressWalk[tIdx]
                val base = tIdx * stride
                for (i in 0 until cnt) {
                    val lId = bagLabelIds[k][base + i]
                    val pType = arena.parentType[lId]
                    // Запрет egress после footpath (фикс петли N+1 -> footpath -> N -> egress)
                    if (egressWalk > 0 && pType == PARENT_FOOTPATH) continue

                    val totArr = arena.arrSec[lId] + egressWalk
                    val totWalk = arena.walkSec[lId] + egressWalk
                    val walkBucket = totWalk / PARETO_WALK_BUCKET_SEC
                    val startTime = arena.startTimeSec[lId]
                    val overshootPen = if (egressWalk > 0 && pType == PARENT_TRANSIT) {
                        val tIdxLeg = arena.parentTrip[lId]
                        val aPos = arena.parentAlightPos[lId]
                        if (tIdxLeg >= 0 && aPos > 0) {
                            val pIdx = data.tripPatternIndex(tIdxLeg)
                            val prevStop = data.patternStopAt(pIdx, aPos - 1)
                            val stopNLat = data.stopLats[tIdx]
                            val stopNLon = data.stopLons[tIdx]
                            val vTx = (stopNLon - data.stopLons[prevStop]) * GeoUtils.POZNAN_COS_LAT
                            val vTy = stopNLat - data.stopLats[prevStop]
                            val vWx = (query.targetLon - stopNLon) * GeoUtils.POZNAN_COS_LAT
                            val vWy = query.targetLat - stopNLat
                            if (vTx * vWx + vTy * vWy < 0.0) RoutingConfig.OVERSHOOT_EGRESS_PENALTY_SEC else 0
                        } else {
                            0
                        }
                    } else {
                        0
                    }
                    val effArr = totArr + overshootPen

                    // Проверка доминирования среди уже собранных целевых вариантов (с бакетизацией ходьбы)
                    var dom = false
                    for (c in 0 until targetCandCount) {
                        if (targetRound[c] <= k && targetEffArr[c] <= effArr && targetWalkBucket[c] <= walkBucket) {
                            if (targetRound[c] == k && targetEffArr[c] == effArr && targetWalkBucket[c] == walkBucket) {
                                if (totWalk < targetTotalWalk[c]) continue
                                if (totWalk == targetTotalWalk[c] && startTime > targetStartTime[c]) continue
                            }
                            dom = true
                            break
                        }
                    }
                    if (dom) continue

                    // Убираем варианты из того же раунда, которые доминируются новым
                    var w = 0
                    for (c in 0 until targetCandCount) {
                        val dominatedByNew = targetRound[c] == k &&
                            effArr <= targetEffArr[c] &&
                            walkBucket <= targetWalkBucket[c] && (
                            effArr < targetEffArr[c] ||
                                walkBucket < targetWalkBucket[c] ||
                                totWalk < targetTotalWalk[c] ||
                                (totWalk == targetTotalWalk[c] && startTime >= targetStartTime[c])
                            )
                        if (!dominatedByNew) {
                            if (w != c) {
                                targetRound[w] = targetRound[c]
                                targetStopArr[w] = targetStopArr[c]
                                targetLabelArr[w] = targetLabelArr[c]
                                targetTotalArr[w] = targetTotalArr[c]
                                targetEffArr[w] = targetEffArr[c]
                                targetTotalWalk[w] = targetTotalWalk[c]
                                targetWalkBucket[w] = targetWalkBucket[c]
                                targetStartTime[w] = targetStartTime[c]
                                targetOvershootArr[w] = targetOvershootArr[c]
                            }
                            w++
                        }
                    }
                    targetCandCount = w
                    if (targetCandCount < targetRound.size) {
                        targetRound[targetCandCount] = k
                        targetStopArr[targetCandCount] = tIdx
                        targetLabelArr[targetCandCount] = lId
                        targetTotalArr[targetCandCount] = totArr
                        targetEffArr[targetCandCount] = effArr
                        targetTotalWalk[targetCandCount] = totWalk
                        targetWalkBucket[targetCandCount] = walkBucket
                        targetStartTime[targetCandCount] = startTime
                        targetOvershootArr[targetCandCount] = overshootPen
                        targetCandCount++
                    }
                }
            }
        }

        val passMs = ((System.nanoTime() - passStartNs) / 1_000_000L).coerceAtLeast(0L)
        val candidates = ArrayList<RawCandidate>(targetCandCount)
        for (c in 0 until targetCandCount) {
            val raw = reconstructRawCandidate(
                data = data,
                query = query,
                round = targetRound[c],
                targetStopIdx = targetStopArr[c],
                targetLabelId = targetLabelArr[c],
                departureTimeSec = departureTimeSec,
                resolvedDelayByIdx = resolvedDelayByIdx,
                arena = arena,
                scratch = activeScratch,
                alternativeTag = alternativeTag,
                tripSettings = tripSettings,
                minTransferSec = minTransferSec,
                singlePassMs = passMs
            )
            if (raw != null) {
                candidates.add(raw)
            }
        }
        return candidates
    }

    private fun findEarliestTrip(
        data: RaptorSchedule,
        tripStart: Int,
        tripEnd: Int,
        pos: Int,
        minDepartureSec: Int,
        tripDelayByIdx: IntArray?,
        lowFloorOnly: Boolean,
        maxDelaySec: Int = MAX_EXPECTED_DELAY_SEC,
        maxEarlySec: Int = MAX_EXPECTED_EARLY_SEC
    ): Int {
        // Сверхбыстрый путь без живых задержек (например, завтра или оффлайн): первый активный рейс >= minDepartureSec — оптимален!
        if (tripDelayByIdx == null || (maxDelaySec == 0 && maxEarlySec == 0)) {
            var lo = tripStart
            var hi = tripEnd
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (data.tripDepartureAt(mid, pos) < minDepartureSec) {
                    lo = mid + 1
                } else {
                    hi = mid
                }
            }
            var bestTrip = -1
            var bestEffectiveDep = INF
            for (t in lo until tripEnd) {
                if (!data.isTripActiveOnTargetDay(t)) continue
                if (!data.tripCanBoardAt(t, pos)) continue
                if (lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                val scheduled = data.tripDepartureAt(t, pos)
                if (scheduled >= minDepartureSec) {
                    bestTrip = t
                    bestEffectiveDep = scheduled
                    break
                }
            }
            if (minDepartureSec < 6 * 3600 && data.hasOvernightTrips) {
                for (t in tripEnd - 1 downTo tripStart) {
                    if (data.tripFirstDepartureSec(t) < OVERNIGHT_SCAN_FLOOR_SEC) break
                    if (!data.isTripActiveOnPrevDay(t)) continue
                    val rawDep = data.tripDepartureAt(t, pos)
                    if (rawDep < 86_400) continue
                    if (!data.tripCanBoardAt(t, pos)) continue
                    if (lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                    val scheduled = rawDep - 86_400
                    if (scheduled >= minDepartureSec && scheduled < bestEffectiveDep) {
                        bestEffectiveDep = scheduled
                        bestTrip = t
                    }
                }
            }
            return bestTrip
        }

        val searchFloor = minDepartureSec - maxDelaySec
        var lo = tripStart
        var hi = tripEnd
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (data.tripDepartureAt(mid, pos) < searchFloor) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }

        var bestTrip = -1
        var bestEffectiveDep = INF
        for (t in lo until tripEnd) {
            if (!data.isTripActiveOnTargetDay(t)) continue
            val scheduled = data.tripDepartureAt(t, pos)
            if (scheduled > bestEffectiveDep + maxEarlySec) {
                break
            }
            if (!data.tripCanBoardAt(t, pos)) {
                continue
            }
            if (lowFloorOnly && data.tripWheelchairAccessible(t) != 1) {
                continue
            }
            val delay = tripDelayByIdx[t]
            val effective = scheduled + delay
            if (effective >= minDepartureSec && effective < bestEffectiveDep) {
                bestEffectiveDep = effective
                bestTrip = t
            }
        }
        if (minDepartureSec < 6 * 3600 && data.hasOvernightTrips) {
            for (t in tripEnd - 1 downTo tripStart) {
                if (data.tripFirstDepartureSec(t) < OVERNIGHT_SCAN_FLOOR_SEC) break
                if (!data.isTripActiveOnPrevDay(t)) continue
                val rawDep = data.tripDepartureAt(t, pos)
                if (rawDep < 86_400) continue
                if (!data.tripCanBoardAt(t, pos)) continue
                if (lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                val scheduled = rawDep - 86_400
                val delay = tripDelayByIdx[t]
                val effective = scheduled + delay
                if (effective >= minDepartureSec && effective < bestEffectiveDep) {
                    bestEffectiveDep = effective
                    bestTrip = t
                }
            }
        }
        return bestTrip
    }

    private fun reconstructRawCandidate(
        data: RaptorSchedule,
        query: ResolvedQuery,
        round: Int,
        targetStopIdx: Int,
        targetLabelId: Int,
        departureTimeSec: Int,
        resolvedDelayByIdx: IntArray?,
        arena: FlatLabelArena,
        scratch: RaptorScratch,
        alternativeTag: JourneyAlternativeTag,
        tripSettings: TripSettings = TripSettings(),
        minTransferSec: Int = MIN_SAME_STOP_TRANSFER_SEC,
        singlePassMs: Long = 0L
    ): RawCandidate? {
        if (targetLabelId < 0) return null
        val egressWalkSec = scratch.targetEgressWalkSec[targetStopIdx]
        // Запрет выхода в финальный egress после пересадочного footpath (исключает петлю N+1 -> footpath -> N -> egress)
        if (egressWalkSec > 0 && arena.parentType[targetLabelId] == PARENT_FOOTPATH) {
            return null
        }

        val legsReversed = ArrayList<RawLeg>(round * 2 + 2)
        if (egressWalkSec > 0) {
            val alightTime = arena.arrSec[targetLabelId]
            legsReversed.add(
                RawLeg(
                    isTransit = false,
                    fromStopIdx = targetStopIdx,
                    toStopIdx = -1,
                    walkDistMeters = scratch.targetEgressDistMeters[targetStopIdx],
                    walkSec = egressWalkSec,
                    startTimeSec = alightTime,
                    endTimeSec = alightTime + egressWalkSec,
                    isEgressWalk = true
                )
            )
        }

        var curStop = targetStopIdx
        var curLabelId = targetLabelId
        var guard = 0
        val walkSpeed = tripSettings.walkingPace.speedMps

        while (curLabelId >= 0 && curStop >= 0 && guard++ < 16) {
            when (arena.parentType[curLabelId]) {
                PARENT_FOOTPATH -> {
                    val prevStop = arena.parentStop[curLabelId]
                    val prevLabelId = arena.parentLabelId[curLabelId]
                    if (prevStop < 0) break
                    val arrTime = arena.arrSec[curLabelId]
                    val dist = arena.walkDistMeters[curLabelId]
                    val sameGroup = data.stopGroupIds[prevStop] == data.stopGroupIds[curStop]
                    val baseWalkSec = GeoUtils.walkingTimeSeconds(dist.toDouble(), walkSpeed)
                    val rawWalkSec = if (sameGroup) minOf(baseWalkSec, 120) else baseWalkSec
                    val prevBaseTime = if (prevLabelId >= 0) arena.arrSec[prevLabelId] else INF
                    val walkSec = if (prevBaseTime < INF && arrTime > prevBaseTime) {
                        minOf(rawWalkSec, (arrTime - prevBaseTime).coerceAtLeast(1))
                    } else {
                        rawWalkSec
                    }
                    val walkStart = if (prevBaseTime < INF) {
                        prevBaseTime
                    } else {
                        (arrTime - walkSec).coerceAtLeast(departureTimeSec)
                    }
                    legsReversed.add(
                        RawLeg(
                            isTransit = false,
                            fromStopIdx = prevStop,
                            toStopIdx = curStop,
                            walkDistMeters = dist,
                            walkSec = walkSec,
                            startTimeSec = walkStart,
                            endTimeSec = walkStart + walkSec,
                            isSameGroupPlatformChange = sameGroup
                        )
                    )
                    curStop = prevStop
                    curLabelId = prevLabelId
                }

                PARENT_TRANSIT -> {
                    val tripIdx = arena.parentTrip[curLabelId]
                    val boardPos = arena.parentBoardPos[curLabelId]
                    val alightPos = arena.parentAlightPos[curLabelId]
                    val prevStop = arena.parentStop[curLabelId]
                    val prevLabelId = arena.parentLabelId[curLabelId]
                    if (tripIdx < 0 || boardPos < 0 || alightPos <= boardPos) break

                    val patternIdx = data.tripPatternIndex(tripIdx)
                    val delaySec = if (resolvedDelayByIdx != null) resolvedDelayByIdx[tripIdx] else 0
                    val overnightShift = arena.parentOvernightShift[curLabelId]
                    val depEff = data.tripDepartureAt(tripIdx, boardPos) + overnightShift + delaySec
                    val arrEff = data.tripArrivalAt(tripIdx, alightPos) + overnightShift + delaySec

                    legsReversed.add(
                        RawLeg(
                            isTransit = true,
                            tripIdx = tripIdx,
                            patternIdx = patternIdx,
                            boardPos = boardPos,
                            alightPos = alightPos,
                            overnightShift = overnightShift,
                            delaySec = delaySec,
                            fromStopIdx = prevStop,
                            toStopIdx = curStop,
                            startTimeSec = depEff,
                            endTimeSec = arrEff
                        )
                    )
                    curStop = prevStop
                    curLabelId = prevLabelId
                }

                PARENT_ORIGIN -> {
                    val accessIdx = scratch.originAccessIdxByStop[curStop]
                    if (accessIdx >= 0) {
                        val access = query.originAccesses[accessIdx]
                        if (access.walkSeconds > 0) {
                            legsReversed.add(
                                RawLeg(
                                    isTransit = false,
                                    fromStopIdx = -1,
                                    toStopIdx = curStop,
                                    walkDistMeters = access.distanceMeters,
                                    walkSec = access.walkSeconds,
                                    startTimeSec = departureTimeSec,
                                    endTimeSec = departureTimeSec + access.walkSeconds,
                                    isOriginWalk = true
                                )
                            )
                        }
                    }
                    break
                }

                else -> break
            }
        }

        if (legsReversed.isEmpty()) return null
        // Сначала схлопываем подряд идущие стартовые пешие участки (originWalk + footpath),
        // чтобы optimizeOriginBoardingRaw гарантированно пересадил маршрут на ближнюю остановку (Magazynowa vs Nowa).
        val preCollapsed = collapseConsecutiveWalksRaw(
            data = data,
            query = query,
            legs = legsReversed.reversed(),
            walkSpeedMps = walkSpeed
        )
        val originOpt = optimizeOriginBoardingRaw(
            data = data,
            query = query,
            legs = preCollapsed,
            departureTimeSec = departureTimeSec,
            scratch = scratch
        )
        val transferOpt = optimizeTransferAlightingRaw(
            data = data,
            legs = originOpt,
            minTransferSec = minTransferSec,
            tripSettings = tripSettings
        )
        val collapsed = collapseConsecutiveWalksRaw(
            data = data,
            query = query,
            legs = transferOpt,
            walkSpeedMps = walkSpeed
        )
        val firstTransit = collapsed.firstOrNull { it.isTransit } ?: return null
        val legs = if (collapsed.first().isOriginWalk && !collapsed.first().isTransit) {
            val fw = collapsed.first()
            val walkDur = fw.walkSec
            val idealStart = (firstTransit.startTimeSec - walkDur).coerceAtLeast(departureTimeSec)
            val aligned = ArrayList<RawLeg>(collapsed.size)
            aligned.add(fw.copy(startTimeSec = idealStart, endTimeSec = idealStart + walkDur))
            for (idx in 1 until collapsed.size) {
                aligned.add(collapsed[idx])
            }
            aligned
        } else {
            collapsed
        }

        val journeyStart = legs.first().startTimeSec
        val journeyEnd = legs.last().endTimeSec
        if (journeyEnd <= journeyStart) return null
        for (idx in legs.indices) {
            val leg = legs[idx]
            if (leg.endTimeSec < leg.startTimeSec) return null
            if (idx > 0 && leg.startTimeSec < legs[idx - 1].endTimeSec) return null
        }

        val overshootPenaltySec = if (
            legs.size >= 2 &&
            legs.last().isEgressWalk &&
            legs.last().walkDistMeters >= 30 &&
            legs[legs.lastIndex - 1].isTransit &&
            legs[legs.lastIndex - 1].stopsPassed >= 1
        ) {
            val prevTransit = legs[legs.lastIndex - 1]
            val stopN = data.patternStopAt(prevTransit.patternIdx, prevTransit.alightPos)
            val stopPrev = data.patternStopAt(prevTransit.patternIdx, prevTransit.alightPos - 1)
            val vTransitX = (data.stopLons[stopN] - data.stopLons[stopPrev]) * GeoUtils.POZNAN_COS_LAT
            val vTransitY = data.stopLats[stopN] - data.stopLats[stopPrev]
            val vWalkX = (query.targetLon - data.stopLons[stopN]) * GeoUtils.POZNAN_COS_LAT
            val vWalkY = query.targetLat - data.stopLats[stopN]
            if (vTransitX * vWalkX + vTransitY * vWalkY < 0.0) RoutingConfig.OVERSHOOT_EGRESS_PENALTY_SEC else 0
        } else {
            0
        }

        return buildRawCandidateSummary(
            data = data,
            legs = legs,
            journeyStart = journeyStart,
            journeyEnd = journeyEnd,
            overshootPenaltySec = overshootPenaltySec,
            alternativeTag = alternativeTag,
            singlePassMs = singlePassMs
        )
    }

    private fun buildRawCandidateSummary(
        data: RaptorSchedule,
        legs: List<RawLeg>,
        journeyStart: Int,
        journeyEnd: Int,
        overshootPenaltySec: Int,
        alternativeTag: JourneyAlternativeTag,
        singlePassMs: Long = 0L
    ): RawCandidate? {
        var totalWalkSec = 0
        var totalWalkMeters = 0
        var initialWalkSec = 0
        var initialWalkMeters = 0
        var finalWalkSec = 0
        var inVehicleSec = 0
        var microHopCount = 0
        var transitCount = 0
        var firstTransit: RawLeg? = null
        var lastTransit: RawLeg? = null
        var hasRail = false
        var allTram = true
        var allNonRailBus = true

        for (idx in legs.indices) {
            val l = legs[idx]
            if (!l.isTransit) {
                val dur = l.durationSec
                totalWalkSec += dur
                totalWalkMeters += l.walkDistMeters
                if (idx == 0) {
                    initialWalkSec = dur
                    initialWalkMeters = l.walkDistMeters
                }
                if (idx == legs.lastIndex) finalWalkSec = dur
            } else {
                transitCount++
                if (firstTransit == null) firstTransit = l
                lastTransit = l
                val dur = l.durationSec
                inVehicleSec += dur
                if (l.stopsPassed <= 1 && dur <= MICRO_HOP_MAX_DURATION_SEC) {
                    microHopCount++
                }
                val rt = data.patternRouteType[l.patternIdx]
                val isTram = rt == 0 || rt == 900
                val isRail = rt == 2 || rt in 100..117
                if (isRail) hasRail = true
                if (!isTram) allTram = false
                if (isTram || isRail) allNonRailBus = false
            }
        }
        val ft = firstTransit ?: return null
        val lt = lastTransit ?: return null

        var t0: RawLeg? = null
        var t1: RawLeg? = null
        var t2: RawLeg? = null
        var ti = 0
        val tripSigBuilder = StringBuilder(transitCount * 8)
        val lineChainBuilder = StringBuilder(transitCount * 6)
        val hubKeyBuilder = StringBuilder(32).append(ft.tripIdx)
        for (l in legs) {
            if (!l.isTransit) continue
            if (ti == 0) t0 = l else if (ti == 1) t1 = l else if (ti == 2) t2 = l
            if (ti > 0) {
                tripSigBuilder.append('|')
                lineChainBuilder.append('>')
                hubKeyBuilder.append('|')
            }
            tripSigBuilder.append(l.tripIdx)
            val routeShort = data.patternRouteShortName[l.patternIdx]
            lineChainBuilder.append(routeShort)
            hubKeyBuilder.append(routeShort)
            if (ti < transitCount - 1) {
                val alightStop = data.patternStopAt(l.patternIdx, l.alightPos)
                hubKeyBuilder.append('@').append(data.stopGroupIds[alightStop])
            }
            ti++
        }
        hubKeyBuilder.append(':').append(alternativeTag.ordinal)

        val isBusIntoCityTramToTram = if (transitCount == 3 && t0 != null && t1 != null && t2 != null) {
            val rt0 = data.patternRouteType[t0.patternIdx]
            val rt1 = data.patternRouteType[t1.patternIdx]
            val rt2 = data.patternRouteType[t2.patternIdx]
            val firstBusOrRail = !(rt0 == 0 || rt0 == 900)
            val secondTramOrRail = (rt1 == 0 || rt1 == 900) || (rt1 == 2 || rt1 in 100..117)
            val thirdTram = rt2 == 0 || rt2 == 900
            val alight1Zone = data.stopZones[data.patternStopAt(t1.patternIdx, t1.alightPos)]
            val board2Zone = data.stopZones[data.patternStopAt(t2.patternIdx, t2.boardPos)]
            val inZoneA = alight1Zone.equals("A", ignoreCase = true) || board2Zone.equals("A", ignoreCase = true)
            firstBusOrRail && secondTramOrRail && thirdTram && inZoneA
        } else {
            false
        }

        return RawCandidate(
            legs = legs,
            departureTimeSec = journeyStart,
            arrivalTimeSec = journeyEnd,
            transitDepartureTimeSec = ft.startTimeSec,
            transferCount = (transitCount - 1).coerceAtLeast(0),
            totalWalkSec = totalWalkSec,
            totalWalkMeters = totalWalkMeters,
            initialWalkSec = initialWalkSec,
            initialWalkMeters = initialWalkMeters,
            finalWalkSec = finalWalkSec,
            overshootPenaltySec = overshootPenaltySec,
            firstTripIdx = ft.tripIdx,
            firstPatternIdx = ft.patternIdx,
            lastTripIdx = lt.tripIdx,
            hasRail = hasRail,
            allTram = allTram,
            allNonRailBus = allNonRailBus,
            isBusIntoCityTramToTram = isBusIntoCityTramToTram,
            microHopCount = microHopCount,
            inVehicleSec = inVehicleSec,
            alternativeTag = alternativeTag,
            tripSig = tripSigBuilder.toString(),
            hubGroupKey = hubKeyBuilder.toString(),
            lineChainSig = lineChainBuilder.toString(),
            singlePassMs = singlePassMs
        )
    }

    private fun materializeAndFinalizeJourneys(
        data: RaptorSchedule,
        query: ResolvedQuery,
        rawCandidates: List<RawCandidate>,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        limit: Int,
        excludeIds: Set<String> = emptySet(),
        geoSearchNs: Long,
        raptorCoreNs: Long,
        paretoBaseNs: Long,
        isEvening: Boolean,
        sortChronologically: Boolean = false,
        maxArrivalSec: Int? = null,
        rawCountBeforeFinalize: Int? = null,
        droppedTrace: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        if (rawCandidates.isEmpty()) {
            lastSearchProfile = SearchTimingProfile(
                geoSearchNs = geoSearchNs,
                raptorCoreNs = raptorCoreNs,
                paretoAndPekaNs = paretoBaseNs,
                stringPoolAndUiNs = 0L
            )
            lastSearchTrace = buildEngineSearchTrace(
                data = data,
                query = query,
                rawCount = rawCountBeforeFinalize ?: 0,
                afterFinalizeCount = 0,
                droppedRoutes = droppedTrace.orEmpty()
            )
            if (collectOriginDiagnostics) {
                lastOriginDiagnostics = buildOriginSelectionDiagnostics(
                    data = data,
                    query = query,
                    departureTimeSec = departureTimeSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings,
                    materializedBeforeFinal = emptyList(),
                    finalJourneys = emptyList()
                )
            }
            return emptyList()
        }

        val tMat0 = System.nanoTime()
        val originAccessMap = HashMap<Int, OriginAccess>(query.originAccesses.size * 2)
        for (acc in query.originAccesses) {
            originAccessMap[acc.stopIdx] = acc
        }

        val cap = rawCandidates.size
        val materialized = ArrayList<TransitJourney>(cap)
        val pekaNsAcc = LongArray(1)
        var anyWalkChanged = false

        for (cand in rawCandidates) {
            val built = materializeCandidate(
                data = data,
                query = query,
                cand = cand,
                departureTimeSec = departureTimeSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                originAccessMap = originAccessMap,
                searchDurationMs = cand.singlePassMs,
                pekaNsOut = pekaNsAcc
            ) ?: continue
            if (built.second) anyWalkChanged = true
            materialized.add(built.first)
        }

        val pruned = if (anyWalkChanged && materialized.size > 1) {
            val tParetoRecheck0 = System.nanoTime()
            val afterPareto = GeneralizedCostRanker.pruneStrictlyDominated(materialized, tripSettings, droppedTrace)
            pekaNsAcc[0] += (System.nanoTime() - tParetoRecheck0)
            afterPareto
        } else {
            materialized
        }

        val afterWalkAhead = GeneralizedCostRanker.pruneWalkAheadSameTrip(pruned, droppedTrace)
        val finalClean = GeneralizedCostRanker.filterLongWalkWhenNearbyAvailable(
            journeys = afterWalkAhead,
            isNightWindow = RoutingConfig.isNightWalkWindowSec(departureTimeSec),
            settings = tripSettings,
            droppedOut = droppedTrace
        )
        val finalOrdered = if (sortChronologically) {
            GeneralizedCostRanker.sortChronologically(finalClean, tripSettings)
        } else {
            finalClean
        }

        val filteredBase = if (excludeIds.isEmpty()) {
            finalOrdered.take(limit)
        } else {
            finalOrdered.filter { it.id !in excludeIds }.take(limit)
        }

        // Постобработка сохранения прямых рейсов («Bezpośrednio») поверх Парето-набора без изменения базового правила Парето
        val withAlternatives = if (filteredBase.any { it.transferCount > 0 }) {
            val bestDirectRaw = findBestDirectRawCandidate(
                data = data,
                query = query,
                departureTimeSec = departureTimeSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                maxArrivalSec = maxArrivalSec
            )
            val bestDirectJourney = bestDirectRaw?.let { rawDirect ->
                materializeCandidate(
                    data = data,
                    query = query,
                    cand = rawDirect,
                    departureTimeSec = departureTimeSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings,
                    originAccessMap = originAccessMap,
                    searchDurationMs = rawDirect.singlePassMs,
                    pekaNsOut = pekaNsAcc
                )?.first
            }?.takeIf { candidate ->
                candidate.id !in excludeIds &&
                    (maxArrivalSec == null || candidate.arrivalTimeSec <= maxArrivalSec)
            }

            val withDirect = GeneralizedCostRanker.preserveDirectAlternativePostProcess(
                paretoResults = filteredBase,
                bestDirectCandidate = bestDirectJourney,
                limit = limit,
                maxExtraArrivalSec = RoutingConfig.DIRECT_ALTERNATIVE_MAX_EXTRA_ARRIVAL_SEC
            )
            if (sortChronologically && withDirect !== filteredBase) {
                GeneralizedCostRanker.sortChronologically(withDirect, tripSettings)
            } else {
                withDirect
            }
        } else {
            filteredBase
        }

        val filtered = GeneralizedCostRanker.pruneWastefulTransfers(withAlternatives, tripSettings)
        val totalMatNs = System.nanoTime() - tMat0
        val pekaNs = pekaNsAcc[0]
        val stringUiNs = (totalMatNs - pekaNs).coerceAtLeast(0L)
        val totalParetoAndPekaNs = paretoBaseNs + pekaNs

        lastSearchProfile = SearchTimingProfile(
            geoSearchNs = geoSearchNs,
            raptorCoreNs = raptorCoreNs,
            paretoAndPekaNs = totalParetoAndPekaNs,
            stringPoolAndUiNs = stringUiNs
        )
        lastSearchTrace = buildEngineSearchTrace(
            data = data,
            query = query,
            rawCount = rawCountBeforeFinalize ?: rawCandidates.size,
            afterFinalizeCount = filtered.size,
            droppedRoutes = droppedTrace.orEmpty()
        )
        if (collectOriginDiagnostics) {
            lastOriginDiagnostics = buildOriginSelectionDiagnostics(
                data = data,
                query = query,
                departureTimeSec = departureTimeSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                materializedBeforeFinal = materialized,
                finalJourneys = filtered
            )
        }

        return filtered
    }

    private fun recordRawDrops(
        before: List<RawCandidate>,
        after: List<RawCandidate>,
        reason: DropReason,
        droppedOut: MutableList<DroppedRouteDiagnostic>?
    ) {
        if (droppedOut == null || before.size <= after.size) return
        val keptSet = HashSet<String>(after.size * 2)
        for (c in after) keptSet.add(c.tripSig)
        for (c in before) {
            if (c.tripSig !in keptSet) {
                droppedOut.add(
                    DroppedRouteDiagnostic(
                        lines = c.lineChainSig.ifBlank { "WALK" },
                        departureSec = c.departureTimeSec,
                        arrivalSec = c.arrivalTimeSec,
                        transferCount = c.transferCount,
                        totalWalkSec = c.totalWalkSec,
                        reason = reason
                    )
                )
            }
        }
    }

    private fun walkSourceLabel(src: WalkDistanceSource): String = when (src) {
        WalkDistanceSource.OFFLINE_GRAPH -> "graph"
        WalkDistanceSource.LEARNED_SHORTCUT -> "shortcut"
        WalkDistanceSource.FALLBACK -> "haversine"
        WalkDistanceSource.DIRECT_SHORT -> "haversine"
        WalkDistanceSource.EXACT_STOP -> "exact"
    }

    private fun buildEngineSearchTrace(
        data: RaptorSchedule,
        query: ResolvedQuery,
        rawCount: Int,
        afterFinalizeCount: Int,
        droppedRoutes: List<DroppedRouteDiagnostic>
    ): EngineSearchTrace {
        val originStops = query.originAccesses
            .sortedBy { it.walkSeconds }
            .distinctBy { data.stopNames.getOrNull(it.stopIdx).orEmpty().trim().lowercase() }
            .take(RouteSearchDiagnostics.MAX_CLUSTER_STOPS)
            .map { acc ->
                ClusterStopDiagnostic(
                    stopName = data.stopNames.getOrNull(acc.stopIdx) ?: acc.stopIdx.toString(),
                    walkSec = acc.walkSeconds,
                    walkMeters = acc.distanceMeters,
                    source = walkSourceLabel(acc.distanceSource)
                )
            }
        val egressAccessList = ArrayList<OriginAccess>(query.targetStopIndices.size)
        for (sIdx in query.targetStopIndices) {
            val acc = query.targetEgressMap[sIdx] ?: OriginAccess(
                stopIdx = sIdx,
                walkSeconds = 0,
                distanceMeters = 0,
                distanceSource = WalkDistanceSource.EXACT_STOP
            )
            egressAccessList.add(acc)
        }
        val egressStops = egressAccessList
            .sortedBy { it.walkSeconds }
            .distinctBy { data.stopNames.getOrNull(it.stopIdx).orEmpty().trim().lowercase() }
            .take(RouteSearchDiagnostics.MAX_CLUSTER_STOPS)
            .map { acc ->
                ClusterStopDiagnostic(
                    stopName = data.stopNames.getOrNull(acc.stopIdx) ?: acc.stopIdx.toString(),
                    walkSec = acc.walkSeconds,
                    walkMeters = acc.distanceMeters,
                    source = walkSourceLabel(acc.distanceSource)
                )
            }
        return EngineSearchTrace(
            serviceDateYyyymmdd = data.serviceDateYyyymmdd,
            sparseOriginExpanded = query.sparseOriginExpanded,
            originRadiusMeters = query.originRadiusMeters,
            originWalkLimitSec = query.originWalkLimitSec,
            sparseEgressExpanded = query.sparseEgressExpanded,
            egressRadiusMeters = query.egressRadiusMeters,
            egressWalkLimitSec = query.egressWalkLimitSec,
            originStops = originStops,
            egressStops = egressStops,
            rawCount = rawCount,
            afterFinalizeCount = afterFinalizeCount,
            droppedRoutes = RouteSearchDiagnostics.selectTopDropped(droppedRoutes)
        )
    }

    /**
     * Постобработка поиска лучшего действительно беспересадочного варианта (ровно 1 транспортный сегмент,
     * без скрытой смены борта/рейса) в пределах уже отфильтрованных пеших подходов [query.originAccesses]
     * и финальных пеших выходов [query.targetStopIndices] / [query.targetEgressMap].
     * Не модифицирует базовое правило Парето-доминирования внутри основного цикла Range-RAPTOR.
     */
    private fun findBestDirectRawCandidate(
        data: RaptorSchedule,
        query: ResolvedQuery,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        maxArrivalSec: Int? = null
    ): RawCandidate? {
        if (query.originAccesses.isEmpty() || query.targetStopIndices.isEmpty()) return null

        val targetEgressSecByStop = HashMap<Int, Int>(query.targetStopIndices.size * 2)
        for (targetStopIdx in query.targetStopIndices) {
            if (targetStopIdx !in 0 until data.stopCount) continue
            if (!tripSettings.isZoneAllowed(data.stopZones[targetStopIdx])) continue
            targetEgressSecByStop[targetStopIdx] = query.targetEgressMap[targetStopIdx]?.walkSeconds ?: 0
        }
        if (targetEgressSecByStop.isEmpty()) return null

        val resolvedDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val effMaxDelaySec = if (resolvedDelayByIdx != null) data.liveMaxDelaySec(tripDelays) else 0
        val effMaxEarlySec = if (resolvedDelayByIdx != null) data.liveMaxEarlySec(tripDelays) else 0
        val maxDepartureHorizonSec = maxArrivalSec ?: (departureTimeSec + RANGE_RAPTOR_WINDOW_SEC + 30 * 60)

        var bestOriginAccess: OriginAccess? = null
        var bestPatternIdx = -1
        var bestTripIdx = -1
        var bestBoardPos = -1
        var bestAlightPos = -1
        var bestOvernightShift = 0
        var bestDelaySec = 0
        var bestDepEff = Int.MAX_VALUE
        var bestArrEff = Int.MAX_VALUE
        var bestDoorArrSec = Int.MAX_VALUE
        var bestTotalWalkSec = Int.MAX_VALUE
        var bestDoorStartSec = Int.MIN_VALUE

        for (access in query.originAccesses) {
            val originStopIdx = access.stopIdx
            if (originStopIdx !in 0 until data.stopCount) continue
            if (!tripSettings.isZoneAllowed(data.stopZones[originStopIdx])) continue
            val minBoardTime = departureTimeSec + access.walkSeconds

            val pStart = data.stopPatternStart(originStopIdx)
            val pEnd = data.stopPatternEnd(originStopIdx)
            for (k in pStart until pEnd) {
                val patternIdx = data.stopPatternAt(k)
                val boardPos = data.stopPatternPosAt(k)
                val pStopCount = data.patternStopCount(patternIdx)
                if (boardPos >= pStopCount - 1) continue
                if (!tripSettings.isLineAllowed(data.patternRouteType[patternIdx], data.patternRouteShortName[patternIdx], data.patternAgency[patternIdx])) {
                    continue
                }

                // Сначала быстро проверяем, достигает ли паттерн хотя бы одной целевой остановки после boardPos
                var hasReachableTarget = false
                for (alightPos in (boardPos + 1) until pStopCount) {
                    val alightStopIdx = data.patternStopAt(patternIdx, alightPos)
                    if (targetEgressSecByStop.containsKey(alightStopIdx)) {
                        hasReachableTarget = true
                        break
                    }
                }
                if (!hasReachableTarget) continue

                val tripStart = data.patternTripStart(patternIdx)
                val tripEnd = data.patternTripEnd(patternIdx)
                val tripIdx = findEarliestTrip(
                    data = data,
                    tripStart = tripStart,
                    tripEnd = tripEnd,
                    pos = boardPos,
                    minDepartureSec = minBoardTime,
                    tripDelayByIdx = resolvedDelayByIdx,
                    lowFloorOnly = tripSettings.lowFloorOnly,
                    maxDelaySec = effMaxDelaySec,
                    maxEarlySec = effMaxEarlySec
                )
                if (tripIdx < 0) continue

                val delaySec = if (resolvedDelayByIdx != null) resolvedDelayByIdx[tripIdx] else 0
                val rawDep = data.tripDepartureAt(tripIdx, boardPos) + delaySec
                val overnightShift = if (
                    minBoardTime < 6 * 3600 &&
                    data.hasOvernightTrips &&
                    data.isTripActiveOnPrevDay(tripIdx) &&
                    data.tripDepartureAt(tripIdx, boardPos) >= 86_400 &&
                    (rawDep - 86_400) >= minBoardTime
                ) -86_400 else 0
                val depEff = rawDep + overnightShift
                if (depEff < minBoardTime || depEff > maxDepartureHorizonSec) continue

                for (alightPos in (boardPos + 1) until pStopCount) {
                    val alightStopIdx = data.patternStopAt(patternIdx, alightPos)
                    val egressWalkSec = targetEgressSecByStop[alightStopIdx] ?: continue
                    if (!data.tripCanAlightAt(tripIdx, alightPos)) continue

                    val arrEff = data.tripArrivalAt(tripIdx, alightPos) + overnightShift + delaySec
                    if (arrEff < depEff) continue
                    val doorArrSec = arrEff + egressWalkSec
                    if (maxArrivalSec != null && doorArrSec > maxArrivalSec) continue

                    val totalWalkSec = access.walkSeconds + egressWalkSec
                    val doorStartSec = (depEff - access.walkSeconds).coerceAtLeast(departureTimeSec)
                    val isBetter = if (maxArrivalSec != null) {
                        doorStartSec > bestDoorStartSec ||
                            (doorStartSec == bestDoorStartSec && doorArrSec < bestDoorArrSec) ||
                            (doorStartSec == bestDoorStartSec && doorArrSec == bestDoorArrSec && totalWalkSec < bestTotalWalkSec)
                    } else {
                        doorArrSec < bestDoorArrSec ||
                            (doorArrSec == bestDoorArrSec && totalWalkSec < bestTotalWalkSec) ||
                            (doorArrSec == bestDoorArrSec && totalWalkSec == bestTotalWalkSec && doorStartSec > bestDoorStartSec)
                    }
                    if (isBetter) {
                        bestOriginAccess = access
                        bestPatternIdx = patternIdx
                        bestTripIdx = tripIdx
                        bestBoardPos = boardPos
                        bestAlightPos = alightPos
                        bestOvernightShift = overnightShift
                        bestDelaySec = delaySec
                        bestDepEff = depEff
                        bestArrEff = arrEff
                        bestDoorArrSec = doorArrSec
                        bestTotalWalkSec = totalWalkSec
                        bestDoorStartSec = doorStartSec
                    }
                }
            }
        }

        val chosenAccess = bestOriginAccess ?: return null
        val alightStopIdx = data.patternStopAt(bestPatternIdx, bestAlightPos)
        val egress = query.targetEgressMap[alightStopIdx]
        val egressWalkSec = egress?.walkSeconds ?: 0
        val egressDistMeters = egress?.distanceMeters ?: 0

        val legs = ArrayList<RawLeg>(3)
        if (chosenAccess.walkSeconds > 0) {
            val idealStart = (bestDepEff - chosenAccess.walkSeconds).coerceAtLeast(departureTimeSec)
            legs.add(
                RawLeg(
                    isTransit = false,
                    fromStopIdx = -1,
                    toStopIdx = chosenAccess.stopIdx,
                    walkDistMeters = chosenAccess.distanceMeters,
                    walkSec = chosenAccess.walkSeconds,
                    startTimeSec = idealStart,
                    endTimeSec = idealStart + chosenAccess.walkSeconds,
                    isOriginWalk = true
                )
            )
        }
        legs.add(
            RawLeg(
                isTransit = true,
                tripIdx = bestTripIdx,
                patternIdx = bestPatternIdx,
                boardPos = bestBoardPos,
                alightPos = bestAlightPos,
                overnightShift = bestOvernightShift,
                delaySec = bestDelaySec,
                fromStopIdx = chosenAccess.stopIdx,
                toStopIdx = alightStopIdx,
                startTimeSec = bestDepEff,
                endTimeSec = bestArrEff
            )
        )
        if (egressWalkSec > 0) {
            legs.add(
                RawLeg(
                    isTransit = false,
                    fromStopIdx = alightStopIdx,
                    toStopIdx = -2,
                    walkDistMeters = egressDistMeters,
                    walkSec = egressWalkSec,
                    startTimeSec = bestArrEff,
                    endTimeSec = bestArrEff + egressWalkSec,
                    isEgressWalk = true
                )
            )
        }

        val journeyStart = legs.first().startTimeSec
        val journeyEnd = legs.last().endTimeSec
        if (journeyEnd <= journeyStart) return null
        return buildRawCandidateSummary(
            data = data,
            legs = legs,
            journeyStart = journeyStart,
            journeyEnd = journeyEnd,
            overshootPenaltySec = 0,
            alternativeTag = JourneyAlternativeTag.DIRECT
        )
    }

    private fun buildOriginSelectionDiagnostics(
        data: RaptorSchedule,
        query: ResolvedQuery,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        materializedBeforeFinal: List<TransitJourney>,
        finalJourneys: List<TransitJourney>
    ): OriginSelectionDiagnostics {
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val windowEndSec = departureTimeSec + RANGE_RAPTOR_WINDOW_SEC

        val bestFinalByStopId = HashMap<String, TransitJourney>()
        for (j in finalJourneys) {
            val sid = j.transitLegs.firstOrNull()?.boardingStop?.stopId ?: continue
            val prev = bestFinalByStopId[sid]
            if (prev == null || GeneralizedCostRanker.score(j, tripSettings) < GeneralizedCostRanker.score(prev, tripSettings)) {
                bestFinalByStopId[sid] = j
            }
        }
        val bestMaterializedByStopId = HashMap<String, TransitJourney>()
        for (j in materializedBeforeFinal) {
            val sid = j.transitLegs.firstOrNull()?.boardingStop?.stopId ?: continue
            val prev = bestMaterializedByStopId[sid]
            if (prev == null || GeneralizedCostRanker.score(j, tripSettings) < GeneralizedCostRanker.score(prev, tripSettings)) {
                bestMaterializedByStopId[sid] = j
            }
        }

        val winnerJourney = finalJourneys.firstOrNull()
        val winnerStopId = winnerJourney?.transitLegs?.firstOrNull()?.boardingStop?.stopId
        val winnerScore = winnerJourney?.let { GeneralizedCostRanker.score(it, tripSettings) }
        val winnerReason = if (winnerJourney != null && winnerStopId != null) {
            val wWalkM = GeneralizedCostRanker.initialWalkMeters(winnerJourney)
            val wWalkS = GeneralizedCostRanker.initialWalkSec(winnerJourney)
            val wArr = winnerJourney.arrivalTimeSec
            val wTr = winnerJourney.transferCount
            "SELECTED_FIRST(cost=${"%.2f".format(winnerScore)}, walk=${wWalkM}m/${wWalkS}s, arr=${wArr}s, transfers=$wTr)"
        } else {
            "NO_ROUTE_FOUND"
        }

        val diagnostics = ArrayList<OriginStopCandidateDiagnostic>(
            query.originAccesses.size + query.diagnosticExcludedOrigins.size
        )

        for (access in query.originAccesses) {
            val stopIdx = access.stopIdx
            if (stopIdx !in 0 until data.stopCount) continue
            val stopId = data.stopIds[stopIdx]
            val stopName = data.stopNames[stopIdx]
            val arrivalAtStopSec = departureTimeSec + access.walkSeconds
            val maxStopDep = windowEndSec + access.walkSeconds

            var depCount = 0
            var earliestDep = Int.MAX_VALUE
            val pStart = data.stopPatternStart(stopIdx)
            val pEnd = data.stopPatternEnd(stopIdx)
            for (idx in pStart until pEnd) {
                val p = data.stopPatternAt(idx)
                if (!tripSettings.isLineAllowed(data.patternRouteType[p], data.patternRouteShortName[p], data.patternAgency[p])) continue
                val pos = data.stopPatternPosAt(idx)
                if (pos >= data.patternStopCount(p) - 1) continue
                val tStart = data.patternTripStart(p)
                val tEnd = data.patternTripEnd(p)
                for (t in tStart until tEnd) {
                    if (!data.isTripActiveOnTargetDay(t)) continue
                    if (!data.tripCanBoardAt(t, pos)) continue
                    if (tripSettings.lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                    val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                    val effDep = data.tripDepartureAt(t, pos) + delay
                    if (effDep in arrivalAtStopSec..maxStopDep) {
                        depCount++
                        if (effDep < earliestDep) earliestDep = effDep
                    }
                }
            }
            val earliestFeasible = if (earliestDep < Int.MAX_VALUE) earliestDep else null
            val matchedJourney = bestFinalByStopId[stopId] ?: bestMaterializedByStopId[stopId]
            val matchedFirstTransit = matchedJourney?.transitLegs?.firstOrNull()
            val waitSec = when {
                matchedFirstTransit != null -> (matchedFirstTransit.startTimeSec - arrivalAtStopSec).coerceAtLeast(0)
                earliestFeasible != null -> (earliestFeasible - arrivalAtStopSec).coerceAtLeast(0)
                else -> null
            }
            val arrSec = matchedJourney?.arrivalTimeSec
            val transfers = matchedJourney?.transferCount
            val cost = matchedJourney?.let { GeneralizedCostRanker.score(it, tripSettings) }
            val isWinner = stopId == winnerStopId
            val exclusionReason = when {
                isWinner -> null
                bestFinalByStopId.containsKey(stopId) -> "OUTRANKED_BY_WINNER($winnerStopId)"
                bestMaterializedByStopId.containsKey(stopId) -> "FILTERED_AFTER_MATERIALIZATION"
                depCount == 0 -> "NO_FEASIBLE_DEPARTURE_IN_WINDOW"
                else -> "DOMINATED_OR_NO_ROUTE_TO_TARGET"
            }

            diagnostics.add(
                OriginStopCandidateDiagnostic(
                    stopId = stopId,
                    stopName = stopName,
                    straightDistanceMeters = access.straightDistanceMeters,
                    walkDistanceMeters = access.distanceMeters,
                    walkTimeSeconds = access.walkSeconds,
                    distanceSource = access.distanceSource,
                    includedInSeeds = true,
                    availableDeparturesCount = depCount,
                    earliestFeasibleDepartureSec = earliestFeasible,
                    waitTimeSeconds = waitSec,
                    arrivalTimeSec = arrSec,
                    transferCount = transfers,
                    generalizedCost = cost,
                    exclusionReason = exclusionReason,
                    isWinner = isWinner,
                    selectionReason = if (isWinner) winnerReason else null
                )
            )
        }

        diagnostics.addAll(query.diagnosticExcludedOrigins)
        return OriginSelectionDiagnostics(
            queryOriginLat = query.originLat,
            queryOriginLon = query.originLon,
            departureTimeSec = departureTimeSec,
            effectiveSearchRadiusMeters = query.effectiveSearchRadiusMeters,
            usedOutOfRadiusFallback = query.usedOutOfRadiusFallback,
            candidates = diagnostics,
            winningStopId = winnerStopId,
            winningReason = winnerReason
        )
    }

    private fun materializeCandidate(
        data: RaptorSchedule,
        query: ResolvedQuery,
        cand: RawCandidate,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        originAccessMap: Map<Int, OriginAccess>,
        searchDurationMs: Long,
        pekaNsOut: LongArray
    ): Pair<TransitJourney, Boolean>? {
        val router = pedestrianRouter
        val walkSpeed = tripSettings.walkingPace.speedMps
        val rawLegs = ArrayList<JourneyLeg>(cand.legs.size)
        var anyWalkChanged = false

        for (rl in cand.legs) {
            if (!rl.isTransit) {
                when {
                    rl.isOriginWalk -> {
                        val stopIdx = rl.toStopIdx
                        val access = originAccessMap[stopIdx]
                        val routed = if ((access == null || access.polyline.isEmpty()) && router != null) {
                            router.routeFastSync(
                                fromLat = query.originLat,
                                fromLon = query.originLon,
                                toLat = data.stopLats[stopIdx],
                                toLon = data.stopLons[stopIdx],
                                walkingSpeedMps = walkSpeed
                            )
                        } else {
                            null
                        }
                        val graphRouted = routed?.takeIf { it.isFromRoadGraph }
                        if (graphRouted != null && graphRouted.durationSeconds != rl.walkSec) {
                            anyWalkChanged = true
                        }
                        val accDist = graphRouted?.distanceMeters ?: rl.walkDistMeters
                        val accSec = graphRouted?.durationSeconds ?: rl.walkSec
                        val accPoly = routed?.points?.takeIf { it.size >= 2 } ?: access?.polyline.orEmpty()
                        rawLegs.add(
                            JourneyLeg.WalkLeg(
                                fromName = query.originName,
                                toStopId = data.stopIds[stopIdx],
                                toName = data.stopNames[stopIdx],
                                fromLat = query.originLat,
                                fromLon = query.originLon,
                                toLat = data.stopLats[stopIdx],
                                toLon = data.stopLons[stopIdx],
                                distanceMeters = accDist,
                                startTimeSec = rl.startTimeSec,
                                endTimeSec = rl.startTimeSec + accSec,
                                polyline = accPoly
                            )
                        )
                    }

                    rl.isEgressWalk -> {
                        val stopIdx = rl.fromStopIdx
                        val egress = query.targetEgressMap[stopIdx]
                        val routed = if ((egress == null || egress.polyline.isEmpty()) && router != null) {
                            router.routeFastSync(
                                fromLat = data.stopLats[stopIdx],
                                fromLon = data.stopLons[stopIdx],
                                toLat = query.targetLat,
                                toLon = query.targetLon,
                                walkingSpeedMps = walkSpeed
                            )
                        } else {
                            null
                        }
                        val graphRouted = routed?.takeIf { it.isFromRoadGraph }
                        if (graphRouted != null && graphRouted.durationSeconds != rl.walkSec) {
                            anyWalkChanged = true
                        }
                        val egDist = graphRouted?.distanceMeters ?: rl.walkDistMeters
                        val egSec = graphRouted?.durationSeconds ?: rl.walkSec
                        val egPoly = routed?.points?.takeIf { it.size >= 2 } ?: egress?.polyline.orEmpty()
                        rawLegs.add(
                            JourneyLeg.WalkLeg(
                                fromName = data.stopNames[stopIdx],
                                toStopId = "address_target",
                                toName = query.targetName ?: "",
                                fromLat = data.stopLats[stopIdx],
                                fromLon = data.stopLons[stopIdx],
                                toLat = query.targetLat,
                                toLon = query.targetLon,
                                distanceMeters = egDist,
                                startTimeSec = rl.startTimeSec,
                                endTimeSec = rl.startTimeSec + egSec,
                                polyline = egPoly
                            )
                        )
                    }

                    else -> {
                        val prevStop = rl.fromStopIdx
                        val curStop = rl.toStopIdx
                        val routed = router?.routeFastSync(
                            fromLat = data.stopLats[prevStop],
                            fromLon = data.stopLons[prevStop],
                            toLat = data.stopLats[curStop],
                            toLon = data.stopLons[curStop],
                            walkingSpeedMps = walkSpeed,
                            isSameStopPlatformChange = rl.isSameGroupPlatformChange
                        )
                        val dist = routed?.distanceMeters ?: rl.walkDistMeters
                        val walkSec = routed?.durationSeconds ?: rl.walkSec
                        if (routed != null && walkSec != rl.walkSec) {
                            anyWalkChanged = true
                        }
                        rawLegs.add(
                            JourneyLeg.WalkLeg(
                                fromName = data.stopNames[prevStop],
                                toStopId = data.stopIds[curStop],
                                toName = data.stopNames[curStop],
                                fromLat = data.stopLats[prevStop],
                                fromLon = data.stopLons[prevStop],
                                toLat = data.stopLats[curStop],
                                toLon = data.stopLons[curStop],
                                distanceMeters = dist,
                                startTimeSec = rl.startTimeSec,
                                endTimeSec = rl.startTimeSec + walkSec,
                                polyline = routed?.points.orEmpty()
                            )
                        )
                    }
                }
            } else {
                val patternIdx = rl.patternIdx
                val tripIdx = rl.tripIdx
                val tripId = data.tripId(tripIdx)
                val delaySec = rl.delaySec
                val overnightShift = rl.overnightShift
                val stops = ArrayList<LegStop>(rl.alightPos - rl.boardPos + 1)
                for (pos in rl.boardPos..rl.alightPos) {
                    val sIdx = data.patternStopAt(patternIdx, pos)
                    val sched = (if (pos == rl.boardPos) {
                        data.tripDepartureAt(tripIdx, pos)
                    } else {
                        data.tripArrivalAt(tripIdx, pos)
                    }) + overnightShift
                    stops.add(
                        LegStop(
                            stopId = data.stopIds[sIdx],
                            stopName = data.stopNames[sIdx],
                            platformCode = data.stopPlatforms[sIdx],
                            zoneId = data.stopZones[sIdx],
                            latitude = data.stopLats[sIdx],
                            longitude = data.stopLons[sIdx],
                            scheduledTimeSec = sched,
                            effectiveTimeSec = sched + delaySec,
                            isOnDemand = data.tripIsOnDemandAt(tripIdx, pos)
                        )
                    )
                }
                rawLegs.add(
                    JourneyLeg.TransitLeg(
                        tripId = tripId,
                        routeShortName = data.patternRouteShortName[patternIdx],
                        routeType = data.patternRouteType[patternIdx],
                        routeColorHex = data.patternRouteColor[patternIdx],
                        headsign = data.patternHeadsign[patternIdx],
                        shapeId = data.tripShapeId(tripIdx),
                        delaySeconds = delaySec,
                        stops = stops,
                        startTimeSec = stops.first().effectiveTimeSec,
                        endTimeSec = stops.last().effectiveTimeSec,
                        wheelchairAccessible = data.tripWheelchairAccessible(tripIdx)
                    )
                )
            }
        }

        val (collapsedLegs, collapsedWalk) = collapseConsecutiveWalkLegs(rawLegs, walkSpeed, router)
        if (collapsedWalk) anyWalkChanged = true
        val transitLegs = collapsedLegs.filterIsInstance<JourneyLeg.TransitLeg>()
        if (transitLegs.isEmpty()) return null
        val firstTransit = transitLegs.first()

        val afterOriginAnchor = if (collapsedLegs.firstOrNull() is JourneyLeg.WalkLeg) {
            val firstWalk = collapsedLegs.first() as JourneyLeg.WalkLeg
            val walkDur = firstWalk.durationSec
            val idealStart = (firstTransit.startTimeSec - walkDur).coerceAtLeast(departureTimeSec)
            if (idealStart != firstWalk.startTimeSec) {
                val shiftedWalk = firstWalk.copy(
                    startTimeSec = idealStart,
                    endTimeSec = idealStart + walkDur
                )
                listOf(shiftedWalk) + collapsedLegs.drop(1)
            } else {
                collapsedLegs
            }
        } else {
            collapsedLegs
        }

        // Гарантируем точное соответствие финального пешего участка времени прибытия на последнюю остановку
        // без двойного суммирования (arrivalTimeSec == lastTransit.endTimeSec + finalWalk.durationSec)
        val lastTransit = transitLegs.last()
        val legs = if (afterOriginAnchor.size >= 2 && afterOriginAnchor.last() is JourneyLeg.WalkLeg) {
            val finalWalk = afterOriginAnchor.last() as JourneyLeg.WalkLeg
            val walkDur = finalWalk.durationSec
            if (finalWalk.startTimeSec != lastTransit.endTimeSec || finalWalk.endTimeSec != lastTransit.endTimeSec + walkDur) {
                afterOriginAnchor.dropLast(1) + finalWalk.copy(
                    startTimeSec = lastTransit.endTimeSec,
                    endTimeSec = lastTransit.endTimeSec + walkDur
                )
            } else {
                afterOriginAnchor
            }
        } else {
            afterOriginAnchor
        }

        val journeyStart = legs.first().startTimeSec
        val journeyEnd = legs.last().endTimeSec
        if (journeyEnd <= journeyStart) return null
        for (idx in legs.indices) {
            val leg = legs[idx]
            if (leg.endTimeSec < leg.startTimeSec) return null
            if (idx > 0 && leg.startTimeSec < legs[idx - 1].endTimeSec) return null
        }

        val tPeka0 = System.nanoTime()
        val ticket = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = tripSettings.isUlgowyTicket)
        pekaNsOut[0] += (System.nanoTime() - tPeka0)

        val firstWalk = legs.firstOrNull() as? JourneyLeg.WalkLeg
        val catchability = if (firstWalk != null) {
            val secondsUntilDep = (firstTransit.startTimeSec - departureTimeSec).coerceAtLeast(0)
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
            null
        }

        val id = buildString {
            append(journeyStart).append('_').append(journeyEnd)
            transitLegs.forEach { append('_').append(it.tripId) }
        }

        val journey = TransitJourney(
            id = id,
            legs = legs,
            departureTimeSec = journeyStart,
            arrivalTimeSec = journeyEnd,
            transferCount = (transitLegs.size - 1).coerceAtLeast(0),
            ticketRecommendation = ticket,
            catchability = catchability,
            searchDurationMs = searchDurationMs,
            alternativeTag = cand.alternativeTag
        )
        return journey to anyWalkChanged
    }

    private fun collapseConsecutiveWalkLegs(
        legs: List<JourneyLeg>,
        walkSpeedMps: Double,
        router: PedestrianRouter?
    ): Pair<List<JourneyLeg>, Boolean> {
        if (legs.size < 2) return legs to false
        var hasAdjacent = false
        for (i in 0 until legs.lastIndex) {
            if (legs[i] is JourneyLeg.WalkLeg && legs[i + 1] is JourneyLeg.WalkLeg) {
                hasAdjacent = true
                break
            }
        }
        if (!hasAdjacent) return legs to false

        val merged = ArrayList<JourneyLeg>(legs.size)
        var i = 0
        while (i < legs.size) {
            val cur = legs[i]
            val next = legs.getOrNull(i + 1)
            if (cur is JourneyLeg.WalkLeg && next is JourneyLeg.WalkLeg) {
                val routed = router?.routeFastSync(
                    fromLat = cur.fromLat,
                    fromLon = cur.fromLon,
                    toLat = next.toLat,
                    toLon = next.toLon,
                    walkingSpeedMps = walkSpeedMps
                )
                val straightFallbackMeters = (
                    GeoUtils.haversineMeters(cur.fromLat, cur.fromLon, next.toLat, next.toLon) *
                        PedestrianRouter.FALLBACK_STREET_DETOUR_FACTOR
                    ).roundToInt().coerceAtLeast(1)
                val dist = routed?.distanceMeters ?: straightFallbackMeters
                val dur = routed?.durationSeconds
                    ?: GeoUtils.walkingTimeSeconds(dist.toDouble(), walkSpeedMps)
                val poly = routed?.points?.takeIf { it.size >= 2 }.orEmpty()
                merged.add(
                    JourneyLeg.WalkLeg(
                        fromName = cur.fromName,
                        toStopId = next.toStopId,
                        toName = next.toName,
                        fromLat = cur.fromLat,
                        fromLon = cur.fromLon,
                        toLat = next.toLat,
                        toLon = next.toLon,
                        distanceMeters = dist,
                        startTimeSec = cur.startTimeSec,
                        endTimeSec = cur.startTimeSec + dur,
                        polyline = poly
                    )
                )
                i += 2
            } else {
                merged.add(cur)
                i++
            }
        }
        return merged to true
    }

    private fun TransitJourney.tripSignature(): String =
        transitLegs.joinToString("|") { it.tripId }

    private fun optimizeOriginBoardingRaw(
        data: RaptorSchedule,
        query: ResolvedQuery,
        legs: List<RawLeg>,
        departureTimeSec: Int,
        scratch: RaptorScratch
    ): List<RawLeg> {
        if (legs.isEmpty() || query.originAccesses.size <= 1) return legs
        val firstWalk = legs.firstOrNull()?.takeIf { !it.isTransit && it.isOriginWalk }
        val firstTransitIdx = if (firstWalk != null) 1 else 0
        val firstTransit = legs.getOrNull(firstTransitIdx)?.takeIf { it.isTransit } ?: return legs
        if (firstTransit.alightPos <= 0) return legs

        val curWalkSec = firstWalk?.walkSec ?: 0
        val curWalkDist = firstWalk?.walkDistMeters ?: 0
        val patternIdx = firstTransit.patternIdx
        val tripIdx = firstTransit.tripIdx
        var bestPos = firstTransit.boardPos
        var bestAccess: OriginAccess? = null
        var bestWalkSec = curWalkSec
        var bestDistMeters = curWalkDist

        for (pos in 0 until firstTransit.alightPos) {
            if (pos == firstTransit.boardPos) continue
            if (!data.tripCanBoardAt(tripIdx, pos)) continue
            val sIdx = data.patternStopAt(patternIdx, pos)
            if (sIdx == firstTransit.fromStopIdx) continue
            val accIdx = scratch.originAccessIdxByStop[sIdx]
            if (accIdx < 0) continue
            val access = query.originAccesses[accIdx]
            val depEff = data.tripDepartureAt(tripIdx, pos) + firstTransit.overnightShift + firstTransit.delaySec
            if (departureTimeSec + access.walkSeconds > depEff) continue
            val isStrictlyCloserWalk = access.walkSeconds < bestWalkSec ||
                (access.walkSeconds == bestWalkSec && access.distanceMeters < bestDistMeters) ||
                (pos > bestPos && access.walkSeconds == bestWalkSec && access.distanceMeters == bestDistMeters)
            if (isStrictlyCloserWalk) {
                bestWalkSec = access.walkSeconds
                bestDistMeters = access.distanceMeters
                bestAccess = access
                bestPos = pos
            }
        }

        if (bestPos == firstTransit.boardPos || bestAccess == null) return legs

        val newBoardStopIdx = data.patternStopAt(patternIdx, bestPos)
        val newBoardEff = data.tripDepartureAt(tripIdx, bestPos) + firstTransit.overnightShift + firstTransit.delaySec
        val trimmedTransit = firstTransit.copy(
            boardPos = bestPos,
            fromStopIdx = newBoardStopIdx,
            startTimeSec = newBoardEff
        )

        val result = ArrayList<RawLeg>(legs.size)
        if (bestAccess.walkSeconds > 0) {
            val idealStart = (newBoardEff - bestAccess.walkSeconds).coerceAtLeast(departureTimeSec)
            result.add(
                RawLeg(
                    isTransit = false,
                    fromStopIdx = -1,
                    toStopIdx = newBoardStopIdx,
                    walkDistMeters = bestAccess.distanceMeters,
                    walkSec = bestAccess.walkSeconds,
                    startTimeSec = idealStart,
                    endTimeSec = idealStart + bestAccess.walkSeconds,
                    isOriginWalk = true
                )
            )
        }
        result.add(trimmedTransit)
        for (idx in (firstTransitIdx + 1) until legs.size) {
            result.add(legs[idx])
        }
        return result
    }

    private fun isCustomTransferPairRaw(
        data: RaptorSchedule,
        fromLeg: RawLeg,
        toLeg: RawLeg,
        customTransfers: List<CustomTransfer>
    ): Boolean {
        if (customTransfers.isEmpty()) return false
        val fromStopId = data.stopIds[data.patternStopAt(fromLeg.patternIdx, fromLeg.alightPos)]
        val toStopId = data.stopIds[data.patternStopAt(toLeg.patternIdx, toLeg.boardPos)]
        val fromRoute = data.patternRouteShortName[fromLeg.patternIdx]
        val toRoute = data.patternRouteShortName[toLeg.patternIdx]
        val fromHeadsign = data.patternHeadsign[fromLeg.patternIdx]
        val toHeadsign = data.patternHeadsign[toLeg.patternIdx]
        return customTransfers.any {
            it.isEnabled &&
                it.fromStopId == fromStopId &&
                it.toStopId == toStopId &&
                (it.fromRouteShortName.isNullOrBlank() || it.fromRouteShortName.trim().equals(fromRoute, ignoreCase = true)) &&
                (it.toRouteShortName.isNullOrBlank() || it.toRouteShortName.trim().equals(toRoute, ignoreCase = true)) &&
                (it.fromHeadsign.isNullOrBlank() || fromHeadsign.trim().equals(it.fromHeadsign.trim(), ignoreCase = true)) &&
                (it.toHeadsign.isNullOrBlank() || toHeadsign.trim().equals(it.toHeadsign.trim(), ignoreCase = true))
        }
    }

    private fun optimizeTransferAlightingRaw(
        data: RaptorSchedule,
        legs: List<RawLeg>,
        minTransferSec: Int,
        tripSettings: TripSettings
    ): List<RawLeg> {
        if (legs.size < 3) return legs
        val result = ArrayList<RawLeg>(legs.size)
        val walkSpeed = tripSettings.walkingPace.speedMps
        var i = 0
        while (i < legs.size) {
            val current = legs[i]
            val walk = legs.getOrNull(i + 1)?.takeIf { !it.isTransit && !it.isOriginWalk && !it.isEgressWalk }
            val nextTransit = legs.getOrNull(i + 2)?.takeIf { it.isTransit }

            val isCustomTransferPair = current.isTransit &&
                nextTransit != null &&
                isCustomTransferPairRaw(data, current, nextTransit, tripSettings.customTransfers)

            if (!isCustomTransferPair && current.isTransit && walk != null && nextTransit != null && walk.walkDistMeters > 15) {
                val patternIdx = current.patternIdx
                val tripIdx = current.tripIdx
                val pStopCount = data.patternStopCount(patternIdx)
                val curAlightPos = current.alightPos
                val nextBoardStopIdx = nextTransit.fromStopIdx

                if (curAlightPos in 0 until pStopCount - 1 && nextBoardStopIdx in 0 until data.stopCount) {
                    val boardGroup = data.stopGroupIds[current.fromStopIdx]
                    val nextBoardLat = data.stopLats[nextBoardStopIdx]
                    val nextBoardLon = data.stopLons[nextBoardStopIdx]
                    var bestPos = -1
                    var bestDist = walk.walkDistMeters
                    var bestArrEff = 0
                    var bestWalkSec = 0

                    for (pos in (curAlightPos + 1) until pStopCount) {
                        val sIdx = data.patternStopAt(patternIdx, pos)
                        if (!tripSettings.isZoneAllowed(data.stopZones[sIdx])) break
                        if (!data.tripCanAlightAt(tripIdx, pos) || data.transferForbidden(sIdx, nextBoardStopIdx)) continue
                        if (data.stopGroupIds[sIdx] == boardGroup) continue
                        val dist = GeoUtils.fastFlatDistanceMeters(
                            data.stopLats[sIdx], data.stopLons[sIdx],
                            nextBoardLat, nextBoardLon
                        ).roundToInt()
                        if (dist + 25 >= bestDist) continue

                        val arrEff = data.tripArrivalAt(tripIdx, pos) + current.overnightShift + current.delaySec
                        val walkSec = if (dist <= 15) 0 else GeoUtils.walkingTimeSeconds(dist.toDouble(), walkSpeed)
                        val neededTransfer = maxOf(walkSec, minTransferSec)
                        if (arrEff + neededTransfer <= nextTransit.startTimeSec) {
                            bestPos = pos
                            bestDist = dist
                            bestArrEff = arrEff
                            bestWalkSec = walkSec
                        }
                    }

                    if (bestPos > curAlightPos) {
                        val newAlightStopIdx = data.patternStopAt(patternIdx, bestPos)
                        result.add(
                            current.copy(
                                alightPos = bestPos,
                                toStopIdx = newAlightStopIdx,
                                endTimeSec = bestArrEff
                            )
                        )
                        if (bestDist > 15) {
                            result.add(
                                walk.copy(
                                    fromStopIdx = newAlightStopIdx,
                                    walkDistMeters = bestDist,
                                    walkSec = bestWalkSec,
                                    startTimeSec = bestArrEff,
                                    endTimeSec = bestArrEff + bestWalkSec,
                                    isSameGroupPlatformChange = data.stopGroupIds[newAlightStopIdx] == data.stopGroupIds[nextBoardStopIdx]
                                )
                            )
                        }
                        i += 2
                        continue
                    }
                }
            }

            result.add(current)
            i++
        }
        return result
    }

    private fun collapseConsecutiveWalksRaw(
        data: RaptorSchedule,
        query: ResolvedQuery,
        legs: List<RawLeg>,
        walkSpeedMps: Double
    ): List<RawLeg> {
        if (legs.size < 2) return legs
        var hasAdjacent = false
        for (i in 0 until legs.lastIndex) {
            if (!legs[i].isTransit && !legs[i + 1].isTransit) {
                hasAdjacent = true
                break
            }
        }
        if (!hasAdjacent) return legs

        val merged = ArrayList<RawLeg>(legs.size)
        var i = 0
        while (i < legs.size) {
            val cur = legs[i]
            val next = legs.getOrNull(i + 1)
            if (!cur.isTransit && next != null && !next.isTransit) {
                val fromLat = if (cur.isOriginWalk) query.originLat else data.stopLats[cur.fromStopIdx]
                val fromLon = if (cur.isOriginWalk) query.originLon else data.stopLons[cur.fromStopIdx]
                val toLat = if (next.isEgressWalk) query.targetLat else data.stopLats[next.toStopIdx]
                val toLon = if (next.isEgressWalk) query.targetLon else data.stopLons[next.toStopIdx]
                val routed = pedestrianRouter?.routeFastSync(
                    fromLat = fromLat,
                    fromLon = fromLon,
                    toLat = toLat,
                    toLon = toLon,
                    walkingSpeedMps = walkSpeedMps
                )
                val straightFallbackMeters = (
                    GeoUtils.haversineMeters(fromLat, fromLon, toLat, toLon) *
                        PedestrianRouter.FALLBACK_STREET_DETOUR_FACTOR
                    ).roundToInt().coerceAtLeast(1)
                val dist = routed?.distanceMeters ?: straightFallbackMeters
                val dur = routed?.durationSeconds ?: GeoUtils.walkingTimeSeconds(dist.toDouble(), walkSpeedMps)
                merged.add(
                    RawLeg(
                        isTransit = false,
                        fromStopIdx = cur.fromStopIdx,
                        toStopIdx = next.toStopIdx,
                        walkDistMeters = dist,
                        walkSec = dur,
                        startTimeSec = cur.startTimeSec,
                        endTimeSec = cur.startTimeSec + dur,
                        isOriginWalk = cur.isOriginWalk,
                        isEgressWalk = next.isEgressWalk,
                        isSameGroupPlatformChange = !cur.isOriginWalk && !next.isEgressWalk &&
                            cur.fromStopIdx >= 0 && next.toStopIdx >= 0 &&
                            data.stopGroupIds[cur.fromStopIdx] == data.stopGroupIds[next.toStopIdx]
                    )
                )
                i += 2
            } else {
                merged.add(cur)
                i++
            }
        }
        return merged
    }

    private fun resolveTripDelay(tripDelays: Map<String, Int>, tripId: String): Int {
        if (tripDelays.isEmpty()) return 0
        return tripDelays[tripId] ?: tripDelays[TransitGraphBuilder.stripOvernightPrefix(tripId)] ?: 0
    }

    /**
     * Двухслотовый поиск ближайших маршрутов с бесшовной поддержкой:
     * 1. Ночного окна `00:00–04:00` на переходный день (подмешивает вчерашние ночные `prev_`-рейсы
     *    из [overnightComplementData], если основной файл начинается только с [searchDate]).
     * 2. Перехода через полночь (`Сегодня 23:45 → Завтра 01:00`):
     *    - сегодняшние рейсы берутся из [data] (например, `raptor_engine_prev.bin`),
     *    - завтрашние рейсы и сквозные пересадки через полночь берутся из [tomorrowData]
     *      (например, нового `raptor_engine.bin`), со сдвигом `+86400` сек и `departureDate = searchDate + 1`.
     */
    fun searchUpcomingDualSlot(
        data: RaptorSchedule,
        searchDate: LocalDate,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        targetStopId: String?,
        departureTimeSec: Int,
        tomorrowData: RaptorSchedule? = null,
        overnightComplementData: RaptorSchedule? = null,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = 8,
        excludeIds: Set<String> = emptySet(),
        originName: String = "GPS",
        targetLat: Double? = null,
        targetLon: Double? = null,
        targetName: String? = null
    ): List<TransitJourney> {
        val combined = ArrayList<TransitJourney>(limit * 2)

        fun tagDate(j: TransitJourney, baseDate: LocalDate): TransitJourney {
            val overnightDays = Math.floorDiv(j.transitDepartureTimeSec, 86_400).coerceAtLeast(0).toLong()
            return j.copy(departureDate = baseDate.plusDays(overnightDays))
        }

        val isCrossMidnight = tomorrowData != null && departureTimeSec >= CROSS_MIDNIGHT_START_SEC
        val primaryResults = searchUpcomingJourneys(
            data = data,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            targetStopId = targetStopId,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = limit,
            excludeIds = excludeIds,
            originName = originName,
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = targetName,
            maxRangeProbesOverride = if (isCrossMidnight) 6 else null,
            maxStage2IterationsOverride = if (isCrossMidnight) 2 else null
        ).map { tagDate(it, searchDate) }
        combined.addAll(primaryResults)

        // 1. Ночное окно 00:00–04:00: догружаем вчерашние ночные prev_-рейсы из резервного слота,
        //    если основной файл начинается с searchDate и не содержит вчерашних суток.
        if (overnightComplementData != null && RaptorBinaryStore.isNightWindowSec(departureTimeSec)) {
            val nightPrevResults = searchUpcomingJourneys(
                data = overnightComplementData,
                originStopId = originStopId,
                originLat = originLat,
                originLon = originLon,
                targetStopId = targetStopId,
                departureTimeSec = departureTimeSec,
                tripDelays = emptyMap(),
                tripSettings = tripSettings,
                limit = limit,
                excludeIds = excludeIds,
                originName = originName,
                targetLat = targetLat,
                targetLon = targetLon,
                targetName = targetName,
                maxRangeProbesOverride = 6,
                maxStage2IterationsOverride = 2
            ).map { tagDate(it, searchDate) }
            combined.addAll(nightPrevResults)
        }

        // 2. Переход через полночь (Сегодня 22:00–23:59 -> Завтра 00:00–04:00):
        //    бесшовно стыкуем сегодняшние рейсы (prev) с завтрашними (current).
        if (tomorrowData != null && departureTimeSec >= CROSS_MIDNIGHT_START_SEC) {
            val tomorrowDate = searchDate.plusDays(1)
            if (!tripSettings.avoidTransfers) {
                val bridged = findCrossMidnightBridgedJourneys(
                    todayData = data,
                    tomorrowData = tomorrowData,
                    todayDate = searchDate,
                    originStopId = originStopId,
                    originLat = originLat,
                    originLon = originLon,
                    targetStopId = targetStopId,
                    departureTimeSec = departureTimeSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings,
                    originName = originName,
                    targetLat = targetLat,
                    targetLon = targetLon,
                    targetName = targetName
                ).filter { it.id !in excludeIds }
                combined.addAll(bridged)
            }

            if (combined.size < limit) {
                val needed = (limit - combined.size).coerceAtLeast(2)
                val tomorrowRaw = searchUpcomingJourneys(
                    data = tomorrowData,
                    originStopId = originStopId,
                    originLat = originLat,
                    originLon = originLon,
                    targetStopId = targetStopId,
                    departureTimeSec = 0,
                    tripDelays = emptyMap(),
                    tripSettings = tripSettings,
                    limit = needed,
                    excludeIds = emptySet(),
                    originName = originName,
                    targetLat = targetLat,
                    targetLon = targetLon,
                    targetName = targetName
                )
                for (tj in tomorrowRaw) {
                    val shifted = shiftJourneyByOneDay(tj, tomorrowDate)
                    if (shifted.id !in excludeIds) {
                        combined.add(shifted)
                    }
                }
            }
        }

        if (combined.isEmpty()) return emptyList()

        // Дедупликация между слотами по физическому составу рейсов (линия + посадка/высадка + времена),
        // т.к. числовые индексы `idx:N` в `prev` и `current` принадлежат разным бинарным файлам.
        val dedupBySig = LinkedHashMap<String, TransitJourney>(combined.size)
        for (j in combined) {
            val legSig = j.transitLegs.joinToString(">") { leg ->
                "${leg.routeShortName}@${leg.boardingStop.stopId}:${leg.startTimeSec}->${leg.alightingStop.stopId}:${leg.endTimeSec}"
            }
            val sig = "${j.departureDate}|$legSig"
            val prev = dedupBySig[sig]
            if (prev == null || GeneralizedCostRanker.isBetterSameTripChainCandidate(j, prev)) {
                dedupBySig[sig] = j
            }
        }
        return GeneralizedCostRanker.sortChronologically(
            journeys = GeneralizedCostRanker.pruneWastefulTransfers(dedupBySig.values.toList(), tripSettings),
            settings = tripSettings,
            todayDate = searchDate
        ).take(limit)
    }

    /**
     * Ищет сквозные маршруты с пересадкой через полночь:
     * первый участок (Сегодня, например 23:45) из [todayData] (`prev`),
     * второй участок (Завтра, например 00:15 / 01:00) из [tomorrowData] (`current`).
     */
    private fun findCrossMidnightBridgedJourneys(
        todayData: RaptorSchedule,
        tomorrowData: RaptorSchedule,
        todayDate: LocalDate,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        targetStopId: String?,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        originName: String,
        targetLat: Double?,
        targetLon: Double?,
        targetName: String?
    ): List<TransitJourney> {
        val todayQuery = resolveGeneralQuery(
            data = todayData,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            originName = originName,
            targetStopId = targetStopId,
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = targetName,
            tripSettings = tripSettings,
            isEveningOrNight = true,
            referenceTimeSec = departureTimeSec
        ) ?: return emptyList()

        val targetStopIds = HashSet<String>(todayQuery.targetStopIndices.size)
        for (idx in todayQuery.targetStopIndices) {
            targetStopIds.add(todayData.stopIds[idx])
        }

        val minTransferSec = maxOf(tripSettings.minTransferMinutes * 60, MIN_SAME_STOP_TRANSFER_SEC)
        // Собираем кандидатов пересадочных остановок, достижимых 1-м плечом из todayData около полуночи,
        // которые существуют в tomorrowData и имеют ночные/раннеутренние отправления в [00:00..04:00].
        val earliestArrivalByMidStopId = HashMap<String, Int>()
        val tripDelayByIdx = todayData.resolveTripDelayArray(tripDelays)

        for (access in todayQuery.originAccesses) {
            val boardStopIdx = access.stopIdx
            val minBoardSec = departureTimeSec + access.walkSeconds
            val pStart = todayData.stopPatternStart(boardStopIdx)
            val pEnd = todayData.stopPatternEnd(boardStopIdx)
            for (k in pStart until pEnd) {
                val pIdx = todayData.stopPatternAt(k)
                val bPos = todayData.stopPatternPosAt(k)
                val pCount = todayData.patternStopCount(pIdx)
                if (bPos >= pCount - 1) continue
                val tStart = todayData.patternTripStart(pIdx)
                val tEnd = todayData.patternTripEnd(pIdx)
                for (t in tStart until tEnd) {
                    if (!todayData.isTripActiveOnTargetDay(t)) continue
                    val delay = if (tripDelayByIdx != null) tripDelayByIdx[t] else 0
                    val depSec = todayData.tripDepartureAt(t, bPos) + delay
                    if (depSec < minBoardSec || depSec > 86_400 + 2 * 3600) continue
                    for (pos in (bPos + 1) until pCount) {
                        val alightIdx = todayData.patternStopAt(pIdx, pos)
                        val alightStopId = todayData.stopIds[alightIdx]
                        if (alightStopId in targetStopIds) continue
                        val arrSec = todayData.tripArrivalAt(t, pos) + delay
                        if (arrSec < CROSS_MIDNIGHT_START_SEC || arrSec > 86_400 + 3 * 3600) continue
                        val tomorrowStopIdx = tomorrowData.stopIdToIndex[alightStopId]
                            ?: resolveStopIndicesInSchedule(
                                data = tomorrowData,
                                stopId = alightStopId,
                                stopName = todayData.stopNames[alightIdx],
                                lat = todayData.stopLats[alightIdx],
                                lon = todayData.stopLons[alightIdx]
                            ).firstOrNull()
                            ?: continue
                        if (!hasEarlyMorningDeparture(tomorrowData, tomorrowStopIdx, maxSec = 4 * 3600)) continue
                        val prevBest = earliestArrivalByMidStopId[alightStopId]
                        if (prevBest == null || arrSec < prevBest) {
                            earliestArrivalByMidStopId[alightStopId] = arrSec
                        }
                    }
                    break // Достаточно первого подходящего рейса этого паттерна
                }
            }
        }

        if (earliestArrivalByMidStopId.isEmpty()) return emptyList()

        val candidates = earliestArrivalByMidStopId.entries
            .sortedBy { it.value }
            .take(MAX_CROSS_MIDNIGHT_HUBS)

        val stitched = ArrayList<TransitJourney>(candidates.size * 2)
        val tomorrowDate = todayDate.plusDays(1)
        for ((midStopId, _) in candidates) {
            if (stitched.size >= 2) break
            val midIdxToday = todayData.stopIdToIndex[midStopId] ?: continue
            val stage1List = searchUpcomingJourneys(
                data = todayData,
                originStopId = originStopId,
                originLat = originLat,
                originLon = originLon,
                targetStopId = midStopId,
                departureTimeSec = departureTimeSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                limit = 2,
                originName = originName,
                targetLat = todayData.stopLats[midIdxToday],
                targetLon = todayData.stopLons[midIdxToday],
                targetName = todayData.stopNames[midIdxToday],
                fastFirstPass = true,
                maxRangeProbesOverride = 1
            )
            if (stage1List.isEmpty()) continue
            val bestStage1 = stage1List.minByOrNull { it.arrivalTimeSec } ?: continue
            val tomorrowDepFloor = (bestStage1.arrivalTimeSec + minTransferSec - 86_400).coerceAtLeast(0)
            val midIdxTomorrow = tomorrowData.stopIdToIndex[midStopId]
                ?: resolveStopIndicesInSchedule(
                    data = tomorrowData,
                    stopId = midStopId,
                    stopName = todayData.stopNames[midIdxToday],
                    lat = todayData.stopLats[midIdxToday],
                    lon = todayData.stopLons[midIdxToday]
                ).firstOrNull()
                ?: continue
            val midStopIdTomorrow = tomorrowData.stopIds[midIdxTomorrow]
            val stage2List = searchUpcomingJourneys(
                data = tomorrowData,
                originStopId = midStopIdTomorrow,
                originLat = tomorrowData.stopLats[midIdxTomorrow],
                originLon = tomorrowData.stopLons[midIdxTomorrow],
                targetStopId = targetStopId,
                departureTimeSec = tomorrowDepFloor,
                tripDelays = emptyMap(),
                tripSettings = tripSettings,
                limit = 2,
                originName = tomorrowData.stopNames[midIdxTomorrow],
                targetLat = targetLat,
                targetLon = targetLon,
                targetName = targetName,
                fastFirstPass = true,
                maxRangeProbesOverride = 1
            )
            for (rawS2 in stage2List) {
                val shiftedS2 = shiftJourneyByOneDay(rawS2, tomorrowDate)
                val last = bestStage1.transitLegs.lastOrNull() ?: continue
                val first = shiftedS2.transitLegs.firstOrNull() ?: continue
                val gap = first.startTimeSec - last.endTimeSec
                if (gap !in minTransferSec..GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC) continue
                if (last.routeShortName.isNotBlank() && last.routeShortName.equals(first.routeShortName, true)) continue
                if (last.boardingStop.stopId == first.alightingStop.stopId) continue
                if (listOf(todayData, tomorrowData).any { schedule ->
                        val from = schedule.stopIdToIndex[last.alightingStop.stopId]
                        val to = schedule.stopIdToIndex[first.boardingStop.stopId]
                        from != null && to != null && schedule.transferForbidden(from, to)
                    }) continue
                val combined = ViaRouteComposer.stitchJourneys(
                    stage1 = bestStage1,
                    stage2 = shiftedS2,
                    isUlgowy = tripSettings.isUlgowyTicket,
                    walkingSpeedMps = tripSettings.walkingPace.speedMps,
                    pedestrianRouter = pedestrianRouter
                ) ?: continue
                if (combined.transferCount <= tripSettings.effectiveMaxTransfers) {
                    val overnightDays = Math.floorDiv(combined.transitDepartureTimeSec, 86_400).coerceAtLeast(0).toLong()
                    stitched.add(
                        combined.copy(
                            id = "xmid_${combined.id}",
                            departureDate = todayDate.plusDays(overnightDays)
                        )
                    )
                }
            }
        }
        return stitched
    }

    private fun hasEarlyMorningDeparture(
        data: RaptorSchedule,
        stopIdx: Int,
        maxSec: Int
    ): Boolean {
        val pStart = data.stopPatternStart(stopIdx)
        val pEnd = data.stopPatternEnd(stopIdx)
        for (k in pStart until pEnd) {
            val pIdx = data.stopPatternAt(k)
            val pos = data.stopPatternPosAt(k)
            if (pos >= data.patternStopCount(pIdx) - 1) continue
            val tStart = data.patternTripStart(pIdx)
            val tEnd = data.patternTripEnd(pIdx)
            for (t in tStart until tEnd) {
                if (!data.isTripActiveOnTargetDay(t)) continue
                val dep = data.tripDepartureAt(t, pos)
                if (dep in 0..maxSec) return true
                if (dep > maxSec) break
            }
        }
        return false
    }

    private fun shiftJourneyByOneDay(
        journey: TransitJourney,
        nextDate: LocalDate
    ): TransitJourney {
        val shift = 86_400
        val localOvernightDays = Math.floorDiv(journey.transitDepartureTimeSec, 86_400).coerceAtLeast(0).toLong()
        return journey.copy(
            id = "d1_${journey.id}",
            departureTimeSec = journey.departureTimeSec + shift,
            arrivalTimeSec = journey.arrivalTimeSec + shift,
            departureDate = nextDate.plusDays(localOvernightDays),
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

    private fun isEveningOrNight(timeSec: Int): Boolean {
        val mod = ((timeSec % 86400) + 86400) % 86400
        return mod >= 21 * 3600 || mod < 6 * 3600
    }

    companion object {
        private const val INF = Int.MAX_VALUE / 4
        private const val OVERNIGHT_SCAN_FLOOR_SEC = 21 * 3600
        private const val CROSS_MIDNIGHT_START_SEC = 22 * 3600
        private const val MAX_CROSS_MIDNIGHT_HUBS = 3
        private const val PARENT_NONE = 0
        private const val PARENT_ORIGIN = 1
        private const val PARENT_TRANSIT = 2
        private const val PARENT_FOOTPATH = 3
        private const val MIN_SAME_STOP_TRANSFER_SEC = RoutingConfig.MIN_SAME_STOP_TRANSFER_SEC
        private const val BEST_MIN_TRANSFER_SEC = RoutingConfig.MIN_TRANSFER_BUFFER_SEC
        private const val TRANSFER_SAFETY_BUFFER_SEC = RoutingConfig.TRANSFER_SAFETY_BUFFER_SEC
        private const val BEST_MAX_TRANSFER_WAIT_SEC = RoutingConfig.BEST_MAX_TRANSFER_WAIT_SEC
        private const val THREE_TRANSFER_SUPPRESS_WINDOW_SEC = RoutingConfig.THREE_TRANSFER_SUPPRESS_WINDOW_SEC
        private const val MICRO_HOP_MAX_DURATION_SEC = RoutingConfig.MICRO_HOP_MAX_DURATION_SEC
        private const val MICRO_HOP_MAX_EXTRA_ARRIVAL_SEC = RoutingConfig.MICRO_HOP_MAX_EXTRA_ARRIVAL_SEC
        private const val MAX_EXPECTED_DELAY_SEC = RoutingConfig.MAX_EXPECTED_DELAY_SEC
        private const val MAX_EXPECTED_EARLY_SEC = RoutingConfig.EARLY_DEPARTURE_ALLOWANCE_SEC

        private const val UPCOMING_SEARCH_HORIZON_SEC = RoutingConfig.UPCOMING_SEARCH_HORIZON_SEC
        private const val EVENING_SEARCH_HORIZON_SEC = RoutingConfig.EVENING_SEARCH_HORIZON_SEC
        private const val RANGE_RAPTOR_WINDOW_SEC = RoutingConfig.RANGE_RAPTOR_WINDOW_SEC
        private const val MAX_RANGE_PROBES = RoutingConfig.MAX_RANGE_PROBES
        private const val NIGHT_MAX_RANGE_PROBES = 10
        private const val NIGHT_MAX_JOURNEY_LEAD_SEC = 150 * 60
        private const val MAX_UPCOMING_JUMP_SEC = RoutingConfig.MAX_UPCOMING_JUMP_SEC
        private const val MAX_ACCESS_STOP_GROUPS = RoutingConfig.MAX_ACCESS_STOP_GROUPS
        private const val MULTI_SOURCE_WALK_RADIUS_METERS = RoutingConfig.MAX_INITIAL_WALK_METERS
        private const val WAVE_GROUPING_WINDOW_SEC = RoutingConfig.WAVE_GROUPING_WINDOW_SEC
        private const val PARETO_BAG_CAPACITY = RoutingConfig.PARETO_BAG_CAPACITY
        private const val PARETO_WALK_BUCKET_SEC = RoutingConfig.PARETO_WALK_BUCKET_SEC
        private const val RANGE_WALK_BUCKETS = 24
        private const val PARETO_TARGET_SLACK_SEC = RoutingConfig.SUBOPTIMAL_ARRIVAL_WINDOW_SEC
        private const val EMPTY_STEP_SEC = 15 * 60
        private const val FAST_FIRST_PASS_PROBES = 4
        private const val FAST_FIRST_PASS_SLICE_STEP_SEC = 15 * 60
        private const val FAST_FIRST_PASS_FALLBACK_OFFSET_SEC = 45 * 60
        private const val MAX_TIMELINE_ITERATIONS = 10
        private const val EVENING_MAX_TIMELINE_ITERATIONS = 12

        private const val EARLIER_SEARCH_HORIZON_SEC = 3 * 3600
        private const val EARLIER_STEP_SEC = 10 * 60
        private const val MAX_EARLIER_STEPS = 18

        private const val MIN_DIST_FOR_DETOUR_CHECK_METERS = RoutingConfig.MIN_DIST_FOR_DETOUR_CHECK_METERS
        private const val MAX_DETOUR_DISTANCE_RATIO = RoutingConfig.MAX_DETOUR_DISTANCE_RATIO
        private const val EVENING_MAX_DETOUR_DISTANCE_RATIO = RoutingConfig.EVENING_MAX_DETOUR_DISTANCE_RATIO
        private const val MAX_MODAL_DETOUR_RATIO = RoutingConfig.MAX_MODAL_DETOUR_RATIO
        private const val MAX_DETOUR_DURATION_RATIO = RoutingConfig.MAX_DETOUR_DURATION_RATIO
        private const val EVENING_MAX_DETOUR_DURATION_RATIO = RoutingConfig.EVENING_MAX_DETOUR_DURATION_RATIO
        private const val MAX_DETOUR_EXTRA_SEC = RoutingConfig.MAX_DETOUR_EXTRA_SEC
        private const val EVENING_MAX_DETOUR_EXTRA_SEC = RoutingConfig.EVENING_MAX_DETOUR_EXTRA_SEC

        private const val MAX_TRANSFER_WALK_FASTEST_METERS = RoutingConfig.MAX_TRANSFER_WALK_FASTEST_METERS
        private const val MAX_TRANSFER_WALK_BEST_METERS = RoutingConfig.MAX_TRANSFER_WALK_METERS
        private const val MAX_TRANSFER_WALK_CONVENIENT_METERS = RoutingConfig.MAX_TRANSFER_WALK_CONVENIENT_METERS
        private const val EVENING_MAX_TRANSFER_WALK_METERS = RoutingConfig.EVENING_MAX_TRANSFER_WALK_METERS
        private const val RAIL_TRANSFER_WALK_METERS = RoutingConfig.RAIL_TRANSFER_WALK_METERS
        private const val RAIL_STOP_PREFIX = "rail_"
        private const val MIN_SIMPLE_ROUTES_TO_HIDE_TWO_TRANSFERS = RoutingConfig.MIN_SIMPLE_ROUTES_TO_HIDE_TWO_TRANSFERS
        private const val FASTEST_TWO_TRANSFER_MIN_SAVING_SEC = RoutingConfig.FASTEST_TWO_TRANSFER_MIN_SAVING_SEC
        private const val TWO_TRANSFER_DEPARTURE_TOLERANCE_SEC = 5 * 60
        private const val CONVENIENT_TWO_TRANSFER_ARRIVAL_TOLERANCE_SEC = 15 * 60
        private const val MAX_MODAL_ALT_DELAY_SEC = RoutingConfig.MAX_MODAL_ALT_DELAY_SEC

        private const val MIN_TRANSIT_LEG_DISPLACEMENT_METERS = RoutingConfig.MIN_TRANSIT_LEG_DISPLACEMENT_METERS
        private const val MIN_NET_TRANSIT_DISPLACEMENT_METERS = RoutingConfig.MIN_NET_TRANSIT_DISPLACEMENT_METERS
        private const val MIN_PROGRESS_TOWARD_TARGET_METERS = RoutingConfig.MIN_PROGRESS_TOWARD_TARGET_METERS
        private const val MIN_WALK_SAVING_METERS = RoutingConfig.MIN_WALK_SAVING_METERS
        private const val SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS = RoutingConfig.SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS
        private const val MAX_SHORT_TRIP_WALK_RATIO = RoutingConfig.MAX_SHORT_TRIP_WALK_RATIO
        private const val CROSS_SLOT_STOP_SNAP_METERS = 300.0
        private const val SIBLING_PLATFORM_WALK_GRACE_SEC = 120
        private const val SIBLING_PLATFORM_ROAD_GRACE_METERS = 120.0
    }
}
