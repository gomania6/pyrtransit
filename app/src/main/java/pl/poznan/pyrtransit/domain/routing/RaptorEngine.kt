package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.NearbyStopBoard
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TransitJourney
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
    private val walkShortcutRepository: WalkShortcutRepository? = null
) {

    private val threadLocalScratch = ThreadLocal<RaptorScratch>()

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
        val polyline: List<Pair<Double, Double>> = emptyList()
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
            if (fromIdx == toIdx) continue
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
        val allowOriginFootpathExpansion: Boolean = true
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
        val resolved = resolveCoordinateQuery(
            data = data,
            originLat = originLat,
            originLon = originLon,
            targetStopId = targetStopId,
            maxOriginWalkMeters = maxOriginWalkMeters,
            tripSettings = tripSettings
        ) ?: return emptyList()

        val effectiveMaxTransfers = minOf(maxTransfers, tripSettings.effectiveMaxTransfers)
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        return searchDiverseAtTime(
            data = data,
            query = resolved,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = effectiveMaxTransfers,
            tripSettings = tripSettings,
            scratch = scratch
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

        val effectiveMaxTransfers = minOf(maxTransfers, tripSettings.effectiveMaxTransfers)
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        return searchDiverseAtTime(
            data = data,
            query = resolved,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = effectiveMaxTransfers,
            tripSettings = tripSettings,
            scratch = scratch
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
        val effectiveMaxTransfers = minOf(maxTransfers, tripSettings.effectiveMaxTransfers)
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        return searchDiverseAtTime(
            data = data,
            query = query,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripDelayByIdx = tripDelayByIdx,
            maxTransfers = effectiveMaxTransfers,
            tripSettings = tripSettings,
            scratch = scratch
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
        targetName: String? = null
    ): List<TransitJourney> {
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
            isEveningOrNight = isEvening
        ) ?: return emptyList()

        val effectiveMaxTransfers = if (isEvening && !tripSettings.avoidTransfers) {
            maxOf(tripSettings.effectiveMaxTransfers, 3)
        } else {
            tripSettings.effectiveMaxTransfers
        }
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)

        val collectedByTripSig = LinkedHashMap<String, TransitJourney>()
        val collectedByRouteKey = LinkedHashMap<String, TransitJourney>()
        val rangeWindowEnd = departureTimeSec + RANGE_RAPTOR_WINDOW_SEC
        val maxWindowEnd = departureTimeSec + if (isEvening) EVENING_SEARCH_HORIZON_SEC else UPCOMING_SEARCH_HORIZON_SEC
        // Собираем с запасом, чтобы после Парето-фильтрации и фильтра 2+ пересадок
        // стабильно выдавалась полная сетка стыковок в 45-минутном окне и не меньше limit маршрутов.
        val collectTarget = (limit * 2).coerceAtLeast(limit + 6)

        fun acceptUpcomingCandidate(journey: TransitJourney) {
            if (journey.id in excludeIds) return
            val tripSig = journey.tripSignature()
            val prevTrip = collectedByTripSig[tripSig]
            if (prevTrip != null) {
                if (!GeneralizedCostRanker.isBetterSameTripChainCandidate(journey, prevTrip)) {
                    return
                }
            }
            collectedByTripSig[tripSig] = journey
            val groupKey = journeyHubGroupKey(journey)
            val existing = collectedByRouteKey[groupKey]
            val shouldReplaceGroup = existing == null ||
                (existing.tripSignature() == tripSig && GeneralizedCostRanker.isBetterSameTripChainCandidate(journey, existing)) ||
                scoreJourney(journey, tripSettings) < scoreJourney(existing, tripSettings)
            if (shouldReplaceGroup) {
                collectedByRouteKey[groupKey] = journey
            }
        }

        // Этап 1: Range-RAPTOR в окне отправлений [T, T + 45 мин] — прогоняем все уникальные
        // моменты отправления с начальных остановок (с шагом не чаще 1 мин), чтобы за один запрос
        // собрать полную сетку стыковок через пересадочные узлы (Górczyn PKM, Rondo Kaponiera и т.д.).
        val rangeProbeTimes = collectRangeDepartureProbes(
            data = data,
            query = resolved,
            windowStartSec = departureTimeSec,
            windowEndSec = rangeWindowEnd,
            tripDelayByIdx = tripDelayByIdx,
            tripSettings = tripSettings
        )
        for (probeIdx in rangeProbeTimes.indices) {
            val probeSec = rangeProbeTimes[probeIdx]
            val batch = searchDiverseAtTime(
                data = data,
                query = resolved,
                departureTimeSec = probeSec,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = probeIdx == 0,
                scratch = scratch
            )
            for (journey in batch) {
                acceptUpcomingCandidate(journey)
            }
        }

        // Этап 2: Если в 45-минутном окне набралось меньше collectTarget вариантов
        // (например, редкий пригородный/ночной транспорт) — прыгаем сразу к следующим реальным отправлениям до maxWindowEnd.
        val latestInWindow = collectedByRouteKey.values.maxOfOrNull { it.transitDepartureTimeSec }
        var cursorTime = maxOf(
            if (rangeProbeTimes.isNotEmpty()) rangeWindowEnd + 60 else departureTimeSec,
            (latestInWindow ?: (departureTimeSec - 60)) + 60
        )
        var iterations = 0
        val maxIterations = if (isEvening) EVENING_MAX_TIMELINE_ITERATIONS else MAX_TIMELINE_ITERATIONS

        while (collectedByRouteKey.size < collectTarget && cursorTime <= maxWindowEnd && iterations < maxIterations) {
            iterations++
            val batch = searchDiverseAtTime(
                data = data,
                query = resolved,
                departureTimeSec = cursorTime,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = iterations <= 2,
                scratch = scratch
            )
            if (batch.isEmpty()) {
                val nextDep = findNextOriginDepartureSec(
                    data = data,
                    query = resolved,
                    afterSec = cursorTime + 60,
                    maxEndSec = maxWindowEnd,
                    tripDelayByIdx = tripDelayByIdx,
                    tripSettings = tripSettings
                )
                cursorTime = if (nextDep != Int.MAX_VALUE) nextDep else break
                continue
            }

            var minDepartureInBatch = Int.MAX_VALUE
            for (journey in batch) {
                if (journey.transitDepartureTimeSec < minDepartureInBatch) {
                    minDepartureInBatch = journey.transitDepartureTimeSec
                }
                acceptUpcomingCandidate(journey)
            }

            val nextCursor = maxOf(cursorTime + 60, minDepartureInBatch + 60)
            cursorTime = nextCursor
        }

        val tripDedupedUpcoming = GeneralizedCostRanker.deduplicateByTripChain(collectedByRouteKey.values.toList())
        val rawUpcoming = GeneralizedCostRanker.filterExcessiveTransferWait(
            journeys = tripDedupedUpcoming,
            maxTransferWaitSec = if (isEvening) {
                GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
            } else {
                GeneralizedCostRanker.DAY_MAX_TRANSFER_WAIT_SEC
            }
        )
        val nonDeparted = GeneralizedCostRanker.filterDepartedInNowMode(
            journeys = rawUpcoming,
            nowSec = departureTimeSec,
            maxPastSec = GeneralizedCostRanker.DEFAULT_DEPARTED_CUTOFF_SEC
        )

        val pruned = GeneralizedCostRanker.pruneStrictlyDominated(nonDeparted, tripSettings)
        val deduped = GeneralizedCostRanker.deduplicateLineChains(pruned, tripSettings)
        val directPreferred = GeneralizedCostRanker.applyDirectRoutePreference(deduped, tripSettings)

        // По умолчанию скрываем 3-пересадочные (4 транспорта) цепочки, если есть адекватный вариант
        // с 0–2 пересадками, укладывающийся в +15 минут от самого быстрого прибытия.
        val bestOverallArrival = directPreferred.minOfOrNull { it.arrivalTimeSec }
        val hasAdequateTwoOrFewer = bestOverallArrival != null && directPreferred.any { j ->
            j.transferCount <= 2 && j.arrivalTimeSec <= bestOverallArrival + THREE_TRANSFER_SUPPRESS_WINDOW_SEC
        }
        val cappedTransfers = if (hasAdequateTwoOrFewer) {
            directPreferred.filter { it.transferCount <= 2 }.ifEmpty { directPreferred }
        } else {
            directPreferred
        }
        // В вечернее и ночное время (21:00–05:00) оставляем все возможные варианты, чтобы человек точно смог уехать.
        // В дневное время показываем маршруты с 2+ пересадками только когда простых вариантов (< 3) мало,
        // НО в режиме «Лучшее» всегда разрешаем 2 пересадки вида «автобус -> трамвай -> трамвай» (въезд в город)
        // а также связки с пригородным поездом (например, автобус -> трамвай -> KW).
        val allowCityBusTramTram = tripSettings.routePreference == RoutePreference.BEST && !tripSettings.avoidTransfers
        val zeroOrOneTransfers = cappedTransfers.filter { it.transferCount <= 1 }
        val simpleRoutes = cappedTransfers.filter { j ->
            j.transferCount <= 1 ||
                (!tripSettings.avoidTransfers && j.transitLegs.any { it.isRail }) ||
                (allowCityBusTramTram && isBusIntoCityTramToTram(j)) ||
                (!tripSettings.avoidTransfers &&
                    j.transferCount == 2 &&
                    GeneralizedCostRanker.shouldPreserveTwoTransferRoute(j, zeroOrOneTransfers))
        }
        val filtered = if (!isEvening && zeroOrOneTransfers.size >= MIN_SIMPLE_ROUTES_TO_HIDE_TWO_TRANSFERS) {
            simpleRoutes
        } else {
            cappedTransfers
        }
        val ordered = orderUpcomingByWaveAndScore(filtered, tripSettings)
        val temporalClean = GeneralizedCostRanker.pruneStrictTemporalDominance(ordered)
        return GeneralizedCostRanker.limitVariantsPerFirstTrip(temporalClean, tripSettings).take(limit)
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
            isEveningOrNight = isEvening
        ) ?: return emptyList()

        val effectiveMaxTransfers = tripSettings.effectiveMaxTransfers
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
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
            val batch = searchDiverseAtTime(
                data = data,
                query = resolved,
                departureTimeSec = probeTime,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = step <= 3,
                scratch = scratch
            )
            var added = false
            for (journey in batch) {
                if (journey.departureTimeSec < beforeDepartureSec && journey.id !in excludeIds) {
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

        // Берем ближайшие к beforeDepartureSec (самые свежие из уже ушедших), и сортируем по возрастанию времени
        val finalClean = GeneralizedCostRanker.pruneStrictTemporalDominance(collected.values.toList() + existingJourneys)
            .filter { it.id !in existingIds }
        return finalClean
            .sortedByDescending { it.departureTimeSec }
            .take(limit)
            .sortedBy { it.departureTimeSec }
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
            isEveningOrNight = isEvening
        ) ?: return emptyList()

        val effectiveMaxTransfers = tripSettings.effectiveMaxTransfers
        val scratch = acquireScratch(data.stopCount, data.patternCount, effectiveMaxTransfers + 1)
        val tripDelayByIdx = data.resolveTripDelayArray(tripDelays)
        val collected = LinkedHashMap<String, TransitJourney>()
        val seenTripSignatures = HashSet<String>()
        val minSearchTime = (arriveByTimeSec - EARLIER_SEARCH_HORIZON_SEC).coerceAtLeast(0)

        var step = 1
        while (step <= MAX_EARLIER_STEPS) {
            val probeTime = (arriveByTimeSec - step * EARLIER_STEP_SEC).coerceAtLeast(minSearchTime)
            val batch = searchDiverseAtTime(
                data = data,
                query = resolved,
                departureTimeSec = probeTime,
                tripDelays = tripDelays,
                tripDelayByIdx = tripDelayByIdx,
                maxTransfers = effectiveMaxTransfers,
                tripSettings = tripSettings,
                runModalAlternatives = step <= 3,
                scratch = scratch
            )
            for (journey in batch) {
                if (journey.arrivalTimeSec <= arriveByTimeSec) {
                    val tripSig = journey.tripSignature()
                    if (tripSig !in seenTripSignatures) {
                        seenTripSignatures.add(tripSig)
                        collected[journey.id] = journey
                    }
                }
            }
            if (collected.size >= limit * 2 || probeTime <= minSearchTime) break
            step++
        }

        // Оставляем самые поздние по выезду рейсы, успевающие к arriveByTimeSec, с жёсткой Парето-отсечкой
        return GeneralizedCostRanker.pruneStrictTemporalDominance(collected.values.toList())
            .sortedByDescending { it.departureTimeSec }
            .take(limit)
            .sortedBy { it.departureTimeSec }
    }

    /**
     * Выполняет основной проход RAPTOR + дополнительные модальные проходы (только трамваи / только автобусы)
     * для выдачи разнообразных коротких вариантов доезда (например, Гурчин → Дембец: прямой автобус и трамваи с пересадкой),
     * отсеивая неразумные объезды через весь город.
     */
    private fun searchDiverseAtTime(
        data: RaptorSchedule,
        query: ResolvedQuery,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        tripDelayByIdx: IntArray? = null,
        maxTransfers: Int,
        tripSettings: TripSettings,
        runModalAlternatives: Boolean = true,
        scratch: RaptorScratch? = null
    ): List<TransitJourney> {
        val candidates = ArrayList<TransitJourney>(8)
        val isEvening = isEveningOrNight(departureTimeSec)
        val eveningFootpathOverride = if (isEvening) EVENING_MAX_TRANSFER_WALK_METERS else null
        val activeScratch = scratch ?: RaptorScratch(data.stopCount, data.patternCount, maxTransfers + 1, PARETO_BAG_CAPACITY)

        // 1. Основной проход со всеми разрешёнными видами транспорта
        val bestMaxWaitOverride = if (tripSettings.routePreference == RoutePreference.BEST && !isEvening) {
            BEST_MAX_TRANSFER_WAIT_SEC
        } else {
            null
        }
        var primary = executeRaptor(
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
            scratch = activeScratch
        )
        // Если в «Удобном» / «Лучшем» режиме со строгим лимитом пешей пересадки или ожидания ничего не найдено —
        // мягко ослабляем ограничения, чтобы не оставить пользователя без маршрута
        val canRelaxBestOrConvenient = tripSettings.routePreference == RoutePreference.CONVENIENT || bestMaxWaitOverride != null
        if (primary.isEmpty() && eveningFootpathOverride == null && canRelaxBestOrConvenient) {
            primary = executeRaptor(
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
                scratch = activeScratch
            )
        }
        candidates.addAll(primary)

        // 2. Разнообразие видов транспорта: если разрешены и трамваи, и автобусы — пробуем отдельные проходы
        // Ограничиваем альтернативы окном +90 мин от основного рейса, чтобы в утренний поиск в 9:20
        // не подмешивался ночной автобус в 23:00!
        val primaryMinDep = primary.minOfOrNull { it.transitDepartureTimeSec }
        val maxAltDepSec = primaryMinDep?.let { it + MAX_MODAL_ALT_DELAY_SEC }
        val tramsEnabled = TransportMode.TRAM in tripSettings.enabledTransportModes
        val busesEnabled = TransportMode.BUS in tripSettings.enabledTransportModes && !tripSettings.excludeBuses

        if (runModalAlternatives && tramsEnabled && busesEnabled) {
            val hasTramOnly = candidates.any { j -> j.transitLegs.all { it.isTram } }
            val hasBusOnly = candidates.any { j -> j.transitLegs.all { !it.isTram && !it.isRail } }

            if (!hasTramOnly) {
                val tramSettings = tripSettings.copy(
                    enabledTransportModes = setOf(TransportMode.TRAM, TransportMode.NIGHT)
                        .intersect(tripSettings.enabledTransportModes),
                    excludeBuses = true
                )
                val tramAlt = executeRaptor(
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
                    scratch = activeScratch
                ).filter { maxAltDepSec == null || it.transitDepartureTimeSec <= maxAltDepSec }
                candidates.addAll(tramAlt)
            }

            if (!hasBusOnly) {
                val busSettings = tripSettings.copy(
                    enabledTransportModes = setOf(TransportMode.BUS, TransportMode.NIGHT)
                        .intersect(tripSettings.enabledTransportModes)
                )
                val busAlt = executeRaptor(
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
                    scratch = activeScratch
                ).filter { maxAltDepSec == null || it.transitDepartureTimeSec <= maxAltDepSec }
                candidates.addAll(busAlt)
            }
        }

        if (candidates.isEmpty()) return emptyList()

        val directDistMeters = GeoUtils.haversineMeters(
            query.originLat, query.originLon,
            query.targetLat, query.targetLon
        )

        // 3. Дедупликация по цепочке рейсов (оставляем вариант с минимальным начальным подходом и самым поздним выходом)
        //    + отсеивание бессмысленных пересадок на ту же линию и абсурдных поездок
        val validCandidates = candidates.filter { j ->
            !hasRedundantSameLineTransfer(j) && !isAbsurdJourney(j, query, directDistMeters, tripSettings)
        }
        val uniqueList = GeneralizedCostRanker.deduplicateByTripChain(validCandidates)
        if (uniqueList.isEmpty()) return emptyList()

        val maxTransferWaitSec = if (isEvening) {
            GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
        } else {
            GeneralizedCostRanker.DAY_MAX_TRANSFER_WAIT_SEC
        }
        val waitBounded = GeneralizedCostRanker.filterExcessiveTransferWait(uniqueList, maxTransferWaitSec)
        if (waitBounded.isEmpty()) return emptyList()

        // 4. Фильтр против кругов через весь город (Anti-Detour; вечером/ночью мягче, чтобы доехать на чём угодно)
        val noDetours = filterOutDetours(
            journeys = waitBounded,
            directDistMeters = directDistMeters,
            isEveningOrNight = isEvening
        )
        if (noDetours.isEmpty()) return emptyList()

        // 5. Оптимизация пересадок:
        //    a) Подавляем 3-пересадочные маршруты (4 транспорта), если есть маршрут с 0–2 пересадками в пределах +15 мин.
        //    б) Отсеиваем цепочки с «микро-подскоками» (1–2 ост. промежуточного сегмента), если есть более прямой вариант.
        //    в) Не показываем 2+ пересадки днём, если есть 0–1 пересадка (кроме автобус->трамвай->трамвай в BEST).
        val fastestArrival = noDetours.minOf { it.arrivalTimeSec }
        val hasAdequateMax2 = noDetours.any {
            it.transferCount <= 2 && it.arrivalTimeSec <= fastestArrival + THREE_TRANSFER_SUPPRESS_WINDOW_SEC
        }
        val withoutExcessive3Transfers = if (hasAdequateMax2) {
            noDetours.filter { it.transferCount <= 2 }.ifEmpty { noDetours }
        } else {
            noDetours
        }

        val withoutMicroHops = withoutExcessive3Transfers.filter { cand ->
            if (cand.transferCount < 2 || countMicroHopLegs(cand) == 0) {
                true
            } else {
                // Оставляем микро-подскок только если нет более простого варианта в пределах +12 мин
                val hasCleanerAlternative = withoutExcessive3Transfers.any { other ->
                    other.transferCount < cand.transferCount &&
                        countMicroHopLegs(other) == 0 &&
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
                            (j.transitLegs.any { it.isRail } && j.arrivalTimeSec <= bestSimpleArrival) ||
                            j.arrivalTimeSec <= bestSimpleArrival - FASTEST_TWO_TRANSFER_MIN_SAVING_SEC ||
                            (j.transferCount == 2 &&
                                GeneralizedCostRanker.shouldPreserveTwoTransferRoute(j, simpleOptions))
                    }
                }
                RoutePreference.BEST -> {
                    if (!tripSettings.avoidTransfers) {
                        withoutMicroHops.filter { j ->
                            j.transferCount <= 1 ||
                                j.transitLegs.any { it.isRail } ||
                                isBusIntoCityTramToTram(j) ||
                                (j.transferCount == 2 &&
                                    GeneralizedCostRanker.shouldPreserveTwoTransferRoute(j, simpleOptions))
                        }
                    } else {
                        simpleOptions
                    }
                }
                RoutePreference.CONVENIENT -> simpleOptions
            }
        } else {
            withoutMicroHops
        }

        // 6. Группируем по первому рейсу и пересадочному узлу, затем строгая Парето-отсечка,
        //    дедупликация одинаковых цепочек линий и приоритет прямых маршрутов через GeneralizedCostRanker.
        val bestPerHubGroup = transferFiltered
            .groupBy { journeyHubGroupKey(it) }
            .values
            .map { group -> group.minBy { scoreJourney(it, tripSettings) } }

        val paretoDiverse = GeneralizedCostRanker.pruneStrictlyDominated(bestPerHubGroup, tripSettings)
        val chainDeduped = GeneralizedCostRanker.deduplicateLineChains(paretoDiverse, tripSettings)

        // 7. Тегируем прямые маршруты и ранжируем с учётом Generalized Cost
        val tagged = chainDeduped.map { j ->
            if (j.alternativeTag == JourneyAlternativeTag.STANDARD && j.transferCount == 0 && chainDeduped.size > 1) {
                j.copy(alternativeTag = JourneyAlternativeTag.DIRECT)
            } else {
                j
            }
        }

        return GeneralizedCostRanker.applyDirectRoutePreference(tagged, tripSettings)
    }

    /**
     * Отсеивает абсурдные поездки:
     * 1. Посадка и высадка на одной и той же остановке/узле (например, Rondo Kaponiera -> Rondo Kaponiera).
     * 2. Микро-поездки с перемещением по транспорту < 120 м (или < 150 м суммарно по всему маршруту).
     * 3. Поездки, которые не приближают пассажира к цели хотя бы на 100 м относительно остановки посадки.
     * 4. Поездки с пешими участками, где суммарная ходьба >= прямой дистанции до цели,
     *    либо транспорт экономит меньше 200 м ходьбы, либо на короткой дистанции > 80% пути всё равно пешком,
     *    либо точка высадки оказывается не ближе к цели, чем точка старта (минимум на 100 м).
     */
    private fun isAbsurdJourney(
        journey: TransitJourney,
        query: ResolvedQuery,
        directDistMeters: Double,
        tripSettings: TripSettings = TripSettings()
    ): Boolean {
        val transit = journey.transitLegs
        if (transit.isEmpty()) return true

        for (leg in transit) {
            val boardNorm = RaptorData.normalizeStopName(leg.boardingStop.stopName)
            val alightNorm = RaptorData.normalizeStopName(leg.alightingStop.stopName)
            if (boardNorm == alightNorm || leg.boardingStop.stopId == leg.alightingStop.stopId) {
                return true
            }
            val legDist = GeoUtils.haversineMeters(
                leg.boardingStop.latitude, leg.boardingStop.longitude,
                leg.alightingStop.latitude, leg.alightingStop.longitude
            )
            if (legDist < MIN_TRANSIT_LEG_DISPLACEMENT_METERS) {
                return true
            }
        }

        val firstBoard = transit.first().boardingStop
        val lastAlight = transit.last().alightingStop
        val netTransitDist = GeoUtils.haversineMeters(
            firstBoard.latitude, firstBoard.longitude,
            lastAlight.latitude, lastAlight.longitude
        )
        if (netTransitDist < MIN_NET_TRANSIT_DISPLACEMENT_METERS) {
            return true
        }

        val distBoardToTarget = GeoUtils.haversineMeters(
            firstBoard.latitude, firstBoard.longitude,
            query.targetLat, query.targetLon
        )
        val distAlightToTarget = GeoUtils.haversineMeters(
            lastAlight.latitude, lastAlight.longitude,
            query.targetLat, query.targetLon
        )
        if (distAlightToTarget >= distBoardToTarget - MIN_PROGRESS_TOWARD_TARGET_METERS) {
            return true
        }

        val totalWalkMeters = journey.totalWalkMeters.toDouble()
        val usesCustomTransfer = tripSettings.customTransfers.isNotEmpty() &&
            GeneralizedCostRanker.hasMatchingCustomTransfer(journey, tripSettings.customTransfers)
        if (totalWalkMeters > 0.0 && !usesCustomTransfer) {
            if (totalWalkMeters >= directDistMeters) {
                return true
            }
            if (directDistMeters - totalWalkMeters < MIN_WALK_SAVING_METERS) {
                return true
            }
            if (directDistMeters < SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS &&
                totalWalkMeters > directDistMeters * MAX_SHORT_TRIP_WALK_RATIO
            ) {
                return true
            }
            if (distAlightToTarget >= directDistMeters - MIN_PROGRESS_TOWARD_TARGET_METERS) {
                return true
            }
        }

        return false
    }

    /**
     * Отсеивает маршруты-объезды через весь город:
     * сравнивает пройденную географическую дистанцию с прямой дистанцией (Хаверсин)
     * и длительность поездки с лучшим вариантом.
     */
    private fun filterOutDetours(
        journeys: List<TransitJourney>,
        directDistMeters: Double,
        isEveningOrNight: Boolean = false
    ): List<TransitJourney> {
        if (journeys.isEmpty()) return journeys
        if (journeys.size == 1) {
            val single = journeys.first()
            val travelled = computeTravelledDistanceMeters(single)
            val extremeRatio = if (isEveningOrNight) 5.0 else 4.0
            if (directDistMeters >= 500.0 &&
                travelled > directDistMeters * extremeRatio &&
                travelled > directDistMeters + 1500.0
            ) {
                return emptyList()
            }
            return journeys
        }

        val bestDurationSec = journeys.minOf { (it.arrivalTimeSec - it.departureTimeSec).coerceAtLeast(60) }
        val bestArrivalSec = journeys.minOf { it.arrivalTimeSec }
        val hasDirectOption = journeys.any { it.transferCount == 0 }
        val durationRatio = if (isEveningOrNight) EVENING_MAX_DETOUR_DURATION_RATIO else MAX_DETOUR_DURATION_RATIO
        val extraSec = if (isEveningOrNight) EVENING_MAX_DETOUR_EXTRA_SEC else MAX_DETOUR_EXTRA_SEC
        val distanceRatio = if (isEveningOrNight) EVENING_MAX_DETOUR_DISTANCE_RATIO else MAX_DETOUR_DISTANCE_RATIO

        val kept = journeys.filter { j ->
            val durationSec = (j.arrivalTimeSec - j.departureTimeSec).coerceAtLeast(60)
            val travelledDist = computeTravelledDistanceMeters(j)

            // Всегда оставляем абсолютно самый быстрый по прибытию вариант (если он сам не безумный)
            val isFastestArrival = j.arrivalTimeSec == bestArrivalSec
            if (isFastestArrival && (directDistMeters < 1000.0 || travelledDist <= directDistMeters * 3.5)) {
                return@filter true
            }

            // Проверка 1: длительность поездки не должна быть чрезмерно больше лучшего варианта
            val maxAllowedDuration = (bestDurationSec * durationRatio).toInt() + extraSec
            if (durationSec > maxAllowedDuration) {
                return@filter false
            }

            // Проверка 2: географический крюк (особенно для вариантов с пересадками при наличии прямого маршрута)
            if (directDistMeters >= MIN_DIST_FOR_DETOUR_CHECK_METERS) {
                val maxRatio = when {
                    j.alternativeTag == JourneyAlternativeTag.TRAM_ONLY && j.transferCount > 0 && hasDirectOption ->
                        MAX_MODAL_DETOUR_RATIO
                    j.alternativeTag == JourneyAlternativeTag.BUS_ONLY && j.transferCount > 0 && hasDirectOption ->
                        MAX_MODAL_DETOUR_RATIO
                    else -> distanceRatio
                }
                if (travelledDist > directDistMeters * maxRatio) {
                    return@filter false
                }
            }

            true
        }

        return kept.ifEmpty { listOf(journeys.minBy { it.arrivalTimeSec }) }
    }

    private fun computeTravelledDistanceMeters(journey: TransitJourney): Double {
        var total = 0.0
        for (leg in journey.legs) {
            when (leg) {
                is JourneyLeg.WalkLeg -> total += leg.distanceMeters
                is JourneyLeg.TransitLeg -> {
                    val stops = leg.stops
                    for (i in 0 until stops.lastIndex) {
                        total += GeoUtils.haversineMeters(
                            stops[i].latitude, stops[i].longitude,
                            stops[i + 1].latitude, stops[i + 1].longitude
                        )
                    }
                }
            }
        }
        return total
    }

    /**
     * Максимальная дистанция пешей пересадки между разными остановками в зависимости от режима:
     * - FASTEST (Быстрый): до 300 м
     * - BEST (Лучший): золотая середина — до 220 м
     * - CONVENIENT (Удобный): избегает смены остановок пешком — до 120 м
     */
    private fun maxTransferWalkMeters(preference: RoutePreference): Int = when (preference) {
        RoutePreference.FASTEST -> MAX_TRANSFER_WALK_FASTEST_METERS
        RoutePreference.BEST -> MAX_TRANSFER_WALK_BEST_METERS
        RoutePreference.CONVENIENT -> MAX_TRANSFER_WALK_CONVENIENT_METERS
    }

    /**
     * Многокритериальная оценка маршрута (как в Jakdojade / McRAPTOR):
     * - FASTEST: минимальное время прибытия, короткие пересадки до 300 м, без лишних пересадок
     * - CONVENIENT: минимум пересадок и минимум пеших переходов между разными остановками
     * - BEST: сбалансированный вариант между Быстрым и Удобным
     */
    private fun scoreJourney(journey: TransitJourney, settings: TripSettings): Double {
        val base = GeneralizedCostRanker.score(journey, settings)
        val microHopCount = countMicroHopLegs(journey)
        val microHopPenalty = microHopCount * if (journey.transferCount >= 2) 6.0 else 3.0
        return base + microHopPenalty
    }

    /**
     * Группирует отфильтрованные маршруты по волнам отправления (<= 5 мин) и сортирует
     * внутри каждой волны по обобщённой стоимости [GeneralizedCostRanker.score],
     * сохраняя хронологическую пагинацию «Показать ранее / позже».
     */
    private fun orderUpcomingByWaveAndScore(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        val chrono = journeys.sortedWith(
            compareBy<TransitJourney> { it.transitDepartureTimeSec }
                .thenBy { scoreJourney(it, settings) }
        )
        val waves = ArrayList<MutableList<TransitJourney>>()
        var currentWave = ArrayList<TransitJourney>()
        var waveAnchorDep = chrono.first().transitDepartureTimeSec

        for (j in chrono) {
            if (currentWave.isEmpty() || (j.transitDepartureTimeSec - waveAnchorDep) <= WAVE_GROUPING_WINDOW_SEC) {
                currentWave.add(j)
            } else {
                waves.add(currentWave)
                currentWave = ArrayList()
                currentWave.add(j)
                waveAnchorDep = j.transitDepartureTimeSec
            }
        }
        if (currentWave.isNotEmpty()) waves.add(currentWave)

        val ordered = ArrayList<TransitJourney>(chrono.size)
        for (wave in waves) {
            val rankedWave = GeneralizedCostRanker.applyDirectRoutePreference(wave, settings)
            ordered.addAll(rankedWave)
        }
        return ordered
    }

    /**
     * Подсчитывает бессмысленные промежуточные «микро-подскоки» (1–2 остановки и < 5 мин),
     * которые не ведут напрямую к конечной точке маршрута.
     */
    private fun countMicroHopLegs(journey: TransitJourney): Int {
        val transit = journey.transitLegs
        if (transit.size < 2) return 0
        var count = 0
        for (i in 0 until transit.lastIndex) {
            val leg = transit[i]
            if (leg.stopsPassed <= 2 && leg.durationSec < MICRO_HOP_MAX_DURATION_SEC) {
                count++
            }
        }
        return count
    }

    /**
     * Подсчитывает число пересадок, требующих пешего перехода на другую остановку (> 15 м).
     */
    private fun countCrossStopWalkTransfers(journey: TransitJourney): Int {
        val legs = journey.legs
        var count = 0
        for (i in 1 until legs.lastIndex) {
            val leg = legs[i]
            if (leg is JourneyLeg.WalkLeg && leg.distanceMeters > 15 &&
                legs[i - 1] is JourneyLeg.TransitLeg && legs[i + 1] is JourneyLeg.TransitLeg
            ) {
                count++
            }
        }
        return count
    }

    /**
     * Суммарное время ожидания на пересадках между сегментами транспорта.
     */
    private fun computeTransferWaitSeconds(journey: TransitJourney): Int {
        val transit = journey.transitLegs
        if (transit.size < 2) return 0
        var totalWait = 0
        for (i in 0 until transit.lastIndex) {
            val gap = (transit[i + 1].startTimeSec - transit[i].endTimeSec).coerceAtLeast(0)
            totalWait += gap
        }
        return totalWait
    }

    /**
     * Проверяет, нет ли в маршруте бессмысленной пересадки с линии X на ту же линию X.
     */
    private fun hasRedundantSameLineTransfer(journey: TransitJourney): Boolean {
        val transit = journey.transitLegs
        for (i in 0 until transit.lastIndex) {
            if (transit[i].routeShortName.equals(transit[i + 1].routeShortName, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    /**
     * Парето-фильтрация: убирает строго доминируемые маршруты, которые выезжают раньше (или так же),
     * но приезжают позже (или так же) при большем или равном числе пересадок и сопоставимой пешей части.
     */
    private fun pruneDominatedJourneys(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> = GeneralizedCostRanker.pruneStrictlyDominated(journeys, settings)

    private fun findNearbyAccesses(
        data: RaptorSchedule,
        lat: Double,
        lon: Double,
        maxMeters: Double,
        tripSettings: TripSettings,
        maxStopGroups: Int = MAX_ACCESS_STOP_GROUPS,
        railOnly: Boolean = false
    ): List<OriginAccess> {
        val walkSpeed = tripSettings.walkingPace.speedMps
        val router = pedestrianRouter

        // 1. Собираем ВСЕ остановки в заданном радиусе без предварительного отсечения по прямой дистанции
        val allInRadius = ArrayList<Pair<Int, Double>>(48)
        for ((i, straightDist) in data.findStopsWithinRadiusCached(lat, lon, maxMeters)) {
            if (!tripSettings.isZoneAllowed(data.stopZones[i])) continue
            if (railOnly && !data.stopIsRail[i]) continue
            allInRadius.add(i to straightDist)
        }

        if (!railOnly && allInRadius.isEmpty() && data.stopCount > 0) {
            val nearest = (0 until data.stopCount)
                .filter { tripSettings.isZoneAllowed(data.stopZones[it]) }
                .ifEmpty { (0 until data.stopCount).toList() }
                .map { i -> i to GeoUtils.haversineMeters(lat, lon, data.stopLats[i], data.stopLons[i]) }
                .sortedBy { it.second }
                .take(3)
            allInRadius.addAll(nearest)
        }
        if (allInRadius.isEmpty()) return emptyList()

        // 2. Рассчитываем РЕАЛЬНОЕ пешее время по графу pedestrian_graph.bin для ВСЕХ остановок в радиусе
        val penaltyFactor = RoutingConfig.STOP_ACCESS_GRAPH_PENALTY_FACTOR
        val learnedWalks = walkShortcutRepository?.getCachedLearnedWalkTimes(lat, lon).orEmpty()
        val allAccesses = ArrayList<OriginAccess>(allInRadius.size)
        if (router != null) {
            val targets = allInRadius.map { (idx, _) -> data.stopLats[idx] to data.stopLons[idx] }
            val multiWalks = router.computeMultiSourceWalks(
                fromLat = lat,
                fromLon = lon,
                targets = targets,
                walkingSpeedMps = walkSpeed,
                maxStraightMeters = maxMeters
            )
            for (i in allInRadius.indices) {
                val (idx, _) = allInRadius[i]
                val (distMeters, rawWalkSec) = multiWalks[i]
                val graphWalkSec = if (penaltyFactor == 1.0) rawWalkSec else (rawWalkSec * penaltyFactor).roundToInt().coerceAtLeast(1)
                val learnedSec = learnedWalks[data.stopIds[idx]]
                val walkSec = if (learnedSec != null && learnedSec in 10 until graphWalkSec) learnedSec else graphWalkSec
                allAccesses.add(
                    OriginAccess(
                        stopIdx = idx,
                        walkSeconds = walkSec,
                        distanceMeters = distMeters
                    )
                )
            }
        } else {
            for ((idx, straightDist) in allInRadius) {
                val rawWalkSec = GeoUtils.walkingTimeSeconds(straightDist, walkSpeed)
                val graphWalkSec = if (penaltyFactor == 1.0) rawWalkSec else (rawWalkSec * penaltyFactor).roundToInt().coerceAtLeast(1)
                val learnedSec = learnedWalks[data.stopIds[idx]]
                val walkSec = if (learnedSec != null && learnedSec in 10 until graphWalkSec) learnedSec else graphWalkSec
                allAccesses.add(
                    OriginAccess(
                        stopIdx = idx,
                        walkSeconds = walkSec,
                        distanceMeters = straightDist.roundToInt()
                    )
                )
            }
        }

        // 3. Сортировку и отбор по группам выполняем УЖЕ ПОСЛЕ расчёта реального пешего времени
        val byGroup = HashMap<Int, ArrayList<OriginAccess>>(32)
        for (acc in allAccesses) {
            byGroup.getOrPut(data.stopGroupIds[acc.stopIdx]) { ArrayList(3) }.add(acc)
        }
        val sortedGroups = byGroup.values
            .map { members ->
                members.sortWith(compareBy<OriginAccess>({ it.walkSeconds }, { it.distanceMeters }))
                members
            }
            .sortedWith(compareBy<List<OriginAccess>>({ it.first().walkSeconds }, { it.first().distanceMeters }))

        val topRegular = sortedGroups.take(maxStopGroups)
        val topGroups = if (!railOnly && sortedGroups.size > topRegular.size) {
            val topSet = topRegular.toHashSet()
            val extraRail = sortedGroups.filter { members ->
                members !in topSet && members.any { data.stopIsRail[it.stopIdx] }
            }
            topRegular + extraRail
        } else {
            topRegular
        }

        val result = ArrayList<OriginAccess>(topGroups.sumOf { it.size })
        for (members in topGroups) {
            result.addAll(members)
        }
        result.sortWith(compareBy<OriginAccess>({ it.walkSeconds }, { it.distanceMeters }))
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
        allowRegularNearby: Boolean
    ): List<OriginAccess> {
        val regular = if (allowRegularNearby) {
            findNearbyAccesses(
                data = data,
                lat = lat,
                lon = lon,
                maxMeters = PoznanHubTransferMatrix.STOP_CLUSTER_RADIUS_METERS,
                tripSettings = tripSettings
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
            railOnly = true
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
        isEveningOrNight: Boolean = false
    ): ResolvedQuery? {
        val originAccesses: List<OriginAccess>
        val resolvedOriginLat: Double
        val resolvedOriginLon: Double
        val ownOriginSet: Set<Int>
        val baseWalkMax = tripSettings.maxOriginWalkMeters.toDouble().coerceIn(300.0, 1000.0)
        val multiSourceRadiusMeters = maxOf(baseWalkMax, MULTI_SOURCE_WALK_RADIUS_METERS)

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
            val ownAccesses = originIndices.map { OriginAccess(it, 0, 0) }
            // Stop Cluster (350 м обычные остановки, 700 м ж/д станции PKM/KW/REG)
            val allowRegular = tripSettings.routePreference != RoutePreference.CONVENIENT || isEveningOrNight
            val nearbyAccesses = findStopClusterWithRailAccesses(
                data = data,
                lat = resolvedOriginLat,
                lon = resolvedOriginLon,
                ownStopSet = ownOriginSet,
                excludeStopSet = emptySet(),
                tripSettings = tripSettings,
                allowRegularNearby = allowRegular
            )
            originAccesses = ownAccesses + nearbyAccesses
        } else {
            originAccesses = findNearbyAccesses(
                data = data,
                lat = originLat,
                lon = originLon,
                maxMeters = multiSourceRadiusMeters,
                tripSettings = tripSettings
            )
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
            // Финишный Stop Cluster: 350 м для обычных остановок + 700 м для ж/д станций (PKM / KW / REG)
            val nearbyEgress = findStopClusterWithRailAccesses(
                data = data,
                lat = resolvedTargetLat,
                lon = resolvedTargetLon,
                ownStopSet = ownTargetSet,
                excludeStopSet = emptySet(),
                tripSettings = tripSettings,
                allowRegularNearby = true
            )
            targetStopIndices = (ownTargets.toList() + nearbyEgress.map { it.stopIdx }).toIntArray()
            targetEgressMap = nearbyEgress.associateBy { it.stopIdx }
        } else if (targetLat != null && targetLon != null) {
            val egressAccesses = findNearbyAccesses(
                data = data,
                lat = targetLat,
                lon = targetLon,
                maxMeters = multiSourceRadiusMeters,
                tripSettings = tripSettings
            )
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
        val cleanedOriginAccesses = originAccesses.filter { it.stopIdx !in ownTargetSet }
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
            allowOriginFootpathExpansion = allowOriginFootpathExpansion
        )
    }

    private fun resolveCoordinateQuery(
        data: RaptorSchedule,
        originLat: Double,
        originLon: Double,
        targetStopId: String,
        maxOriginWalkMeters: Double,
        tripSettings: TripSettings
    ): ResolvedQuery? {
        val targetIndices = data.findSiblingStopIndices(targetStopId)
        if (targetIndices.isEmpty()) return null
        val ownTargetSet = targetIndices.toHashSet()
        val firstTarget = targetIndices[0]
        val nearbyEgress = findStopClusterWithRailAccesses(
            data = data,
            lat = data.stopLats[firstTarget],
            lon = data.stopLons[firstTarget],
            ownStopSet = ownTargetSet,
            excludeStopSet = emptySet(),
            tripSettings = tripSettings,
            allowRegularNearby = true
        )
        val accesses = findNearbyAccesses(
            data = data,
            lat = originLat,
            lon = originLon,
            maxMeters = maxOf(maxOriginWalkMeters, MULTI_SOURCE_WALK_RADIUS_METERS),
            tripSettings = tripSettings
        ).filter { it.stopIdx !in ownTargetSet }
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
            targetEgressMap = nearbyEgress.associateBy { it.stopIdx }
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

        val nearbyTargetEgress = findStopClusterWithRailAccesses(
            data = data,
            lat = targetLat,
            lon = targetLon,
            ownStopSet = ownTargetSet,
            excludeStopSet = ownOriginSet,
            tripSettings = tripSettings,
            allowRegularNearby = true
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
            var bestDist = Double.MAX_VALUE
            for (i in indices) {
                val dist = GeoUtils.haversineMeters(userLat, userLon, data.stopLats[i], data.stopLons[i])
                if (dist < bestDist) {
                    bestDist = dist
                    bestIdx = i
                }
            }
            candidates.add(GroupCandidate(normName, indices, bestIdx, bestDist))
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
                val activePrevOvernight = !activeToday &&
                    currentTimeSec < 6 * 3600 &&
                    data.hasOvernightTrips &&
                    data.isTripActiveOnPrevDay(tripIdx) &&
                    data.tripDepartureAt(tripIdx, pos) >= 86_400
                if (!activeToday && !activePrevOvernight) continue
                val scheduledDep = data.tripDepartureAt(tripIdx, pos) - if (activePrevOvernight) 86_400 else 0
                val delaySec = resolveTripDelay(tripDelays, data.tripId(tripIdx))
                val effectiveDep = scheduledDep + delaySec
                if (effectiveDep in currentTimeSec..windowEnd) {
                    val mins = ((effectiveDep - currentTimeSec) / 60).coerceAtLeast(0)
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
                if (!tripSettings.isLineAllowed(data.patternRouteType[p], data.patternRouteShortName[p])) continue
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
     * для Range-RAPTOR (45-минутное окно отправлений за один запрос).
     */
    private fun collectRangeDepartureProbes(
        data: RaptorSchedule,
        query: ResolvedQuery,
        windowStartSec: Int,
        windowEndSec: Int,
        tripDelayByIdx: IntArray?,
        tripSettings: TripSettings
    ): IntArray {
        val rawProbes = HashSet<Int>(32)
        rawProbes.add(windowStartSec)
        val bucketSec = 60

        for (access in query.originAccesses) {
            val stopIdx = access.stopIdx
            if (stopIdx !in 0 until data.stopCount) continue
            val minStopDep = windowStartSec + access.walkSeconds
            val maxStopDep = windowEndSec + access.walkSeconds

            val pStart = data.stopPatternStart(stopIdx)
            val pEnd = data.stopPatternEnd(stopIdx)
            for (idx in pStart until pEnd) {
                val p = data.stopPatternAt(idx)
                if (!tripSettings.isLineAllowed(data.patternRouteType[p], data.patternRouteShortName[p])) continue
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
                        // Округляем вниз к минуте, чтобы совместить одновременные отправления
                        val bucketed = windowStartSec + ((originTime - windowStartSec) / bucketSec) * bucketSec
                        rawProbes.add(bucketed)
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
                            rawProbes.add(bucketed)
                        }
                    }
                }
            }
        }

        val sorted = rawProbes.toIntArray()
        sorted.sort()
        if (sorted.size <= MAX_RANGE_PROBES) return sorted
        // Равномерно прореживаем до MAX_RANGE_PROBES, всегда сохраняя первый и последний момент окна
        val sampled = IntArray(MAX_RANGE_PROBES)
        val lastIdx = sorted.lastIndex
        for (i in 0 until MAX_RANGE_PROBES) {
            val pick = ((i.toLong() * lastIdx) / (MAX_RANGE_PROBES - 1)).toInt()
            sampled[i] = sorted[pick]
        }
        return sampled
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
        val rideStartTime = IntArray(stride)

        val targetRound = IntArray(64)
        val targetStopArr = IntArray(64)
        val targetLabelArr = IntArray(64)
        val targetTotalArr = IntArray(64)
        val targetTotalWalk = IntArray(64)
        val targetStartTime = IntArray(64)

        private var cachedExcludedZones: Set<String>? = null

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
                for (p in 0 until patternCount) {
                    allowedPattern[p] = tripSettings.isLineAllowed(
                        routeType = data.patternRouteType[p],
                        shortName = data.patternRouteShortName[p]
                    )
                }
            }
            val zonesChanged = dataChanged || cachedExcludedZones != tripSettings.excludedZones
            if (zonesChanged || targetChanged || cachedOriginSize != query.originAccesses.size) {
                for (s in 0 until stopCount) {
                    allowedStop[s] = isTargetStop[s] || tripSettings.isZoneAllowed(data.stopZones[s])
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

        fun resetForRun(rounds: Int) {
            arena.reset()
            for (r in 0..rounds) {
                java.util.Arrays.fill(bagCount[r], 0)
            }
            java.util.Arrays.fill(markedStops, false)
        }
    }

    private fun executeRaptor(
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
        scratch: RaptorScratch? = null
    ): List<TransitJourney> {
        val originAccesses = query.originAccesses
        val targetStopIndices = query.targetStopIndices
        if (originAccesses.isEmpty() || targetStopIndices.isEmpty() || data.stopCount == 0) return emptyList()

        val startNano = System.nanoTime()
        val rounds = maxTransfers + 1
        val stopCount = data.stopCount
        val patternCount = data.patternCount
        val resolvedDelayByIdx = tripDelayByIdx ?: data.resolveTripDelayArray(tripDelays)
        // Определяем фактические границы опозданий/опережений для быстрого бинарного поиска в findEarliestTrip
        var effMaxDelaySec = 0
        var effMaxEarlySec = 0
        if (resolvedDelayByIdx != null && tripDelays.isNotEmpty()) {
            for (d in tripDelays.values) {
                if (d > effMaxDelaySec) effMaxDelaySec = d
                else if (-d > effMaxEarlySec) effMaxEarlySec = -d
            }
            effMaxDelaySec = effMaxDelaySec.coerceIn(0, MAX_EXPECTED_DELAY_SEC)
            effMaxEarlySec = effMaxEarlySec.coerceIn(0, MAX_EXPECTED_EARLY_SEC)
        } else if (resolvedDelayByIdx != null) {
            effMaxDelaySec = MAX_EXPECTED_DELAY_SEC
            effMaxEarlySec = MAX_EXPECTED_EARLY_SEC
        }
        val minTransferSec = if (tripSettings.allowRiskyTransfers) {
            maxOf(MIN_SAME_STOP_TRANSFER_SEC, minOf(tripSettings.minTransferSeconds, 90))
        } else {
            maxOf(BEST_MIN_TRANSFER_SEC, tripSettings.minTransferSeconds)
        }
        val maxFootpathMeters = maxFootpathMetersOverride ?: maxTransferWalkMeters(tripSettings.routePreference)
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
        val stopIsRail = data.stopIsRail
        val stopCrossModalHubMin = data.stopSameHubCrossModalMinTransferSec
        val virtualFootpaths = buildVirtualFootpaths(data, tripSettings.customTransfers)
        

        // Целевые границы Парето для быстрого отсечения заведомо проигрышных ветвей
        var targetBestArr = INF
        var targetBestRound = Int.MAX_VALUE
        var targetBestZeroWalkArr = INF
        var targetBestMinWalk = INF

        fun updateTargetBounds(k: Int, stopIdx: Int, arrAtStop: Int, walkAtStop: Int) {
            if (!isTargetStop[stopIdx]) return
            val egressWalk = query.targetEgressMap[stopIdx]?.walkSeconds ?: 0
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
         * Пытается вставить метку в трёхкритериальный Парето-набор `(arrival, transfers=k-1, walkSec)`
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
            // 1. Быстрая целевая отсечка:
            //    При равенстве (arr == targetBestZeroWalkArr && cumWalkSec == targetBestMinWalk)
            //    НЕ отбрасываем кандидата заранее, чтобы сработал tie-breaker по более позднему выходу из дома!
            if (k > 0 && targetBestArr < INF) {
                if (arr > targetBestArr + PARETO_TARGET_SLACK_SEC) return false
                if (k > targetBestRound && arr >= targetBestArr && cumWalkSec >= targetBestMinWalk) return false
                if (arr >= targetBestZeroWalkArr && cumWalkSec >= targetBestMinWalk &&
                    (arr > targetBestZeroWalkArr || cumWalkSec > targetBestMinWalk)
                ) return false
            }

            // 2. Проверка доминирования по раундам 0..k (меньше или столько же пересадок).
            //    При равном времени прибытия (exArr == arr) в том же раунде (r == k) старая метка
            //    НЕ блокирует новую, если новая даёт меньше ходьбы или более поздний выход из дома!
            val base = stop * stride
            val minCheckRound = if (isTargetStop[stop] && k > 0) 1 else 0
            for (r in minCheckRound..k) {
                val cnt = bagCount[r][stop]
                val ids = bagLabelIds[r]
                for (i in 0 until cnt) {
                    val existingId = ids[base + i]
                    val exArr = arena.arrSec[existingId]
                    val exWalk = arena.walkSec[existingId]
                    if (exArr <= arr && exWalk <= cumWalkSec) {
                        if (r == k && exArr == arr && exWalk == cumWalkSec && originStartTimeSec > arena.startTimeSec[existingId]) {
                            continue
                        }
                        return false
                    }
                }
            }

            // 3. Удаляем из раунда k метки, доминируемые новым кандидатом
            //    (включая tie-break при равном прибытии: меньше ходьбы или более поздний выход из дома)
            val curIds = bagLabelIds[k]
            var curCnt = bagCount[k][stop]
            var writeIdx = 0
            for (i in 0 until curCnt) {
                val exId = curIds[base + i]
                val exArr = arena.arrSec[exId]
                val exWalk = arena.walkSec[exId]
                val dominatedByNew = (arr <= exArr && cumWalkSec <= exWalk) && (
                    arr < exArr ||
                        cumWalkSec < exWalk ||
                        originStartTimeSec >= arena.startTimeSec[exId]
                    )
                if (!dominatedByNew) {
                    curIds[base + writeIdx] = exId
                    writeIdx++
                }
            }
            curCnt = writeIdx

            // 4. Если мешок полон (stride = 2), заменяем наихудшую по (arr + walkSec * 2), если кандидат лучше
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
                updateTargetBounds(k, stop, arr, cumWalkSec)
            }
            return true
        }

        var markedCount = 0
        val originAccessMap = HashMap<Int, OriginAccess>(originAccesses.size * 2)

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
                originAccessMap[access.stopIdx] = access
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
                    val wSec = data.footpathWalkSecAt(f)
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
        val rideStartTime = activeScratch.rideStartTime

        for (k in 1..rounds) {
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

            java.util.Arrays.fill(nextMarked, false)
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

                                // Проверяем Парето-доминирование среди активных поездок на этом паттерне
                                var dominated = false
                                var replacedSameTrip = false
                                for (r in 0 until activeRides) {
                                    val rTrip = rideTrip[r]
                                    val rDep = data.tripDepartureAt(rTrip, pos) + rideDelay[r]
                                    val rWalk = rideWalkSec[r]
                                    if (rTrip == candidateTrip && rideShift[r] == candShift) {
                                        // Запрет «отката назад» по маршруту: т.к. pos >= rideBoardPos[r],
                                        // если на более поздней остановке B пользователь успевает на тот же tripIdx
                                        // и идти до B меньше или столько же (prevWalk <= rWalk), всегда садимся на B.
                                        val isLaterStop = pos > rideBoardPos[r]
                                        val betterBoard = if (isLaterStop) {
                                            prevWalk <= rWalk || (candStartTime > rideStartTime[r] && prevWalk <= rWalk)
                                        } else {
                                            prevWalk < rWalk || (prevWalk == rWalk && candStartTime > rideStartTime[r])
                                        }
                                        if (betterBoard) {
                                            rideBoardStop[r] = stop
                                            rideBoardPos[r] = pos
                                            rideBoardLabelId[r] = prevId
                                            rideWalkSec[r] = prevWalk
                                            rideStartTime[r] = candStartTime
                                        }
                                        replacedSameTrip = true
                                        break
                                    }
                                    if (rDep <= candDep && rWalk <= prevWalk) {
                                        if (rDep == candDep && rWalk == prevWalk && candStartTime > rideStartTime[r]) {
                                            continue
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
                                    val dominatedByNew = (candDep <= rDep && prevWalk <= rideWalkSec[r]) && (
                                        candDep < rDep ||
                                            prevWalk < rideWalkSec[r] ||
                                            candStartTime >= rideStartTime[r]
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
                        val edgeDistMeters = data.footpathDistanceMetersAt(f)
                        if (!toTarget) {
                            val effectiveMaxFp = if (fromIsRail || stopIsRail[toStop]) {
                                maxOf(maxFootpathMeters, RAIL_TRANSFER_WALK_METERS)
                            } else {
                                maxFootpathMeters
                            }
                            if (edgeDistMeters > effectiveMaxFp) continue
                        }
                        val edgeWalk = data.footpathWalkSecAt(f)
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
                                val rawDist = GeoUtils.haversineMeters(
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
                markedStops[s] = true
                markedList[m] = s
            }
            markedCount = nextMarkedCount
            if (markedCount == 0) break
        }

        val elapsedMs = (System.nanoTime() - startNano) / 1_000_000L

        // Собираем все недоминируемые варианты на целевых остановках по (totalArrival, transfers, totalWalk, -startTime)
        val targetRound = activeScratch.targetRound
        val targetStopArr = activeScratch.targetStopArr
        val targetLabelArr = activeScratch.targetLabelArr
        val targetTotalArr = activeScratch.targetTotalArr
        val targetTotalWalk = activeScratch.targetTotalWalk
        val targetStartTime = activeScratch.targetStartTime
        var targetCandCount = 0

        for (k in 1..rounds) {
            for (tIdx in targetStopIndices) {
                val cnt = bagCount[k][tIdx]
                if (cnt == 0) continue
                val egressWalk = query.targetEgressMap[tIdx]?.walkSeconds ?: 0
                val base = tIdx * stride
                for (i in 0 until cnt) {
                    val lId = bagLabelIds[k][base + i]
                    val totArr = arena.arrSec[lId] + egressWalk
                    val totWalk = arena.walkSec[lId] + egressWalk
                    val startTime = arena.startTimeSec[lId]

                    // Проверка доминирования среди уже собранных целевых вариантов (у предыдущих <= пересадок)
                    var dom = false
                    for (c in 0 until targetCandCount) {
                        if (targetRound[c] <= k && targetTotalArr[c] <= totArr && targetTotalWalk[c] <= totWalk) {
                            if (targetRound[c] == k && targetTotalArr[c] == totArr && targetTotalWalk[c] == totWalk && startTime > targetStartTime[c]) {
                                continue
                            }
                            dom = true
                            break
                        }
                    }
                    if (dom) continue

                    // Убираем варианты из того же раунда, которые доминируются новым
                    var w = 0
                    for (c in 0 until targetCandCount) {
                        val dominatedByNew = targetRound[c] == k && totArr <= targetTotalArr[c] && totWalk <= targetTotalWalk[c] && (
                            totArr < targetTotalArr[c] ||
                                totWalk < targetTotalWalk[c] ||
                                startTime >= targetStartTime[c]
                            )
                        if (!dominatedByNew) {
                            if (w != c) {
                                targetRound[w] = targetRound[c]
                                targetStopArr[w] = targetStopArr[c]
                                targetLabelArr[w] = targetLabelArr[c]
                                targetTotalArr[w] = targetTotalArr[c]
                                targetTotalWalk[w] = targetTotalWalk[c]
                                targetStartTime[w] = targetStartTime[c]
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
                        targetTotalWalk[targetCandCount] = totWalk
                        targetStartTime[targetCandCount] = startTime
                        targetCandCount++
                    }
                }
            }
        }

        val journeys = ArrayList<TransitJourney>(targetCandCount)
        for (c in 0 until targetCandCount) {
            val journey = reconstructJourney(
                data = data,
                query = query,
                round = targetRound[c],
                targetStopIdx = targetStopArr[c],
                targetLabelId = targetLabelArr[c],
                departureTimeSec = departureTimeSec,
                tripDelays = tripDelays,
                arena = arena,
                originAccessMap = originAccessMap,
                searchDurationMs = elapsedMs,
                alternativeTag = alternativeTag,
                tripSettings = tripSettings,
                minTransferSec = minTransferSec
            )
            if (journey != null) {
                val validated = if (tripDelays.isNotEmpty()) {
                    RealTimeTransferValidator.validateOrRebook(
                        journey = journey,
                        data = data,
                        delayLookup = { tid, _ ->
                            tripDelays[tid] ?: tripDelays[TransitGraphBuilder.stripOvernightPrefix(tid)]
                        },
                        tripSettings = tripSettings,
                        maxTransferWaitSec = effectiveMaxTransferWaitSec,
                        referenceNowSec = departureTimeSec
                    )
                } else {
                    journey
                }
                if (validated != null) {
                    journeys.add(validated)
                }
            }
        }

        return journeys.sortedBy { it.arrivalTimeSec }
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

    private fun reconstructJourney(
        data: RaptorSchedule,
        query: ResolvedQuery,
        round: Int,
        targetStopIdx: Int,
        targetLabelId: Int,
        departureTimeSec: Int,
        tripDelays: Map<String, Int>,
        arena: FlatLabelArena,
        originAccessMap: Map<Int, OriginAccess>,
        searchDurationMs: Long,
        alternativeTag: JourneyAlternativeTag,
        tripSettings: TripSettings = TripSettings(),
        minTransferSec: Int = MIN_SAME_STOP_TRANSFER_SEC
    ): TransitJourney? {
        if (targetLabelId < 0) return null
        val legsReversed = ArrayList<JourneyLeg>(round * 2 + 2)
        val egress = query.targetEgressMap[targetStopIdx]
        if (egress != null && egress.walkSeconds > 0 && !query.targetName.isNullOrBlank()) {
            val alightTime = arena.arrSec[targetLabelId]
            val routedEgress = if (egress.polyline.isEmpty() && pedestrianRouter != null) {
                pedestrianRouter.routeFastSync(
                    fromLat = data.stopLats[targetStopIdx],
                    fromLon = data.stopLons[targetStopIdx],
                    toLat = query.targetLat,
                    toLon = query.targetLon,
                    walkingSpeedMps = tripSettings.walkingPace.speedMps
                )
            } else {
                null
            }
            val egressDist = routedEgress?.takeIf { it.isFromRoadGraph }?.distanceMeters ?: egress.distanceMeters
            val egressSec = routedEgress?.takeIf { it.isFromRoadGraph }?.durationSeconds ?: egress.walkSeconds
            val egressPoly = routedEgress?.points?.takeIf { it.size >= 2 } ?: egress.polyline
            legsReversed.add(
                JourneyLeg.WalkLeg(
                    fromName = data.stopNames[targetStopIdx],
                    toStopId = "address_target",
                    toName = query.targetName,
                    fromLat = data.stopLats[targetStopIdx],
                    fromLon = data.stopLons[targetStopIdx],
                    toLat = query.targetLat,
                    toLon = query.targetLon,
                    distanceMeters = egressDist,
                    startTimeSec = alightTime,
                    endTimeSec = alightTime + egressSec,
                    polyline = egressPoly
                )
            )
        }
        var curStop = targetStopIdx
        var curLabelId = targetLabelId
        var guard = 0

        while (curLabelId >= 0 && curStop >= 0 && guard++ < 16) {
            when (arena.parentType[curLabelId]) {
                PARENT_FOOTPATH -> {
                    val prevStop = arena.parentStop[curLabelId]
                    val prevLabelId = arena.parentLabelId[curLabelId]
                    if (prevStop < 0) break
                    val arrTime = arena.arrSec[curLabelId]
                    val sameGroup = data.stopGroupIds[prevStop] == data.stopGroupIds[curStop]
                    val router = pedestrianRouter
                    val routedWalk = router?.routeFastSync(
                        fromLat = data.stopLats[prevStop],
                        fromLon = data.stopLons[prevStop],
                        toLat = data.stopLats[curStop],
                        toLon = data.stopLons[curStop],
                        walkingSpeedMps = tripSettings.walkingPace.speedMps,
                        isSameStopPlatformChange = sameGroup
                    )
                    val dist = routedWalk?.distanceMeters ?: arena.walkDistMeters[curLabelId]
                    val rawWalkSec = routedWalk?.durationSeconds
                        ?: GeoUtils.walkingTimeSeconds(dist.toDouble(), tripSettings.walkingPace.speedMps)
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
                        JourneyLeg.WalkLeg(
                            fromName = data.stopNames[prevStop],
                            toStopId = data.stopIds[curStop],
                            toName = data.stopNames[curStop],
                            fromLat = data.stopLats[prevStop],
                            fromLon = data.stopLons[prevStop],
                            toLat = data.stopLats[curStop],
                            toLon = data.stopLons[curStop],
                            distanceMeters = dist,
                            startTimeSec = walkStart,
                            endTimeSec = walkStart + walkSec,
                            polyline = routedWalk?.points.orEmpty()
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
                    val tripId = data.tripId(tripIdx)
                    val delaySec = data.resolveTripDelayArray(tripDelays)?.getOrNull(tripIdx)
                        ?: resolveTripDelay(tripDelays, tripId)
                    val overnightShift = arena.parentOvernightShift[curLabelId]

                    val stops = ArrayList<LegStop>(alightPos - boardPos + 1)
                    for (pos in boardPos..alightPos) {
                        val sIdx = data.patternStopAt(patternIdx, pos)
                        val sched = (if (pos == boardPos) {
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

                    legsReversed.add(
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

                    curStop = prevStop
                    curLabelId = prevLabelId
                }

                PARENT_ORIGIN -> {
                    val access = originAccessMap[curStop]
                    if (access != null && access.walkSeconds > 0) {
                        val routedOrigin = if (access.polyline.isEmpty() && pedestrianRouter != null) {
                            pedestrianRouter.routeFastSync(
                                fromLat = query.originLat,
                                fromLon = query.originLon,
                                toLat = data.stopLats[curStop],
                                toLon = data.stopLons[curStop],
                                walkingSpeedMps = tripSettings.walkingPace.speedMps
                            )
                        } else {
                            null
                        }
                        val accDist = routedOrigin?.takeIf { it.isFromRoadGraph }?.distanceMeters ?: access.distanceMeters
                        val accSec = routedOrigin?.takeIf { it.isFromRoadGraph }?.durationSeconds ?: access.walkSeconds
                        val accPoly = routedOrigin?.points?.takeIf { it.size >= 2 } ?: access.polyline
                        legsReversed.add(
                            JourneyLeg.WalkLeg(
                                fromName = query.originName,
                                toStopId = data.stopIds[curStop],
                                toName = data.stopNames[curStop],
                                fromLat = query.originLat,
                                fromLon = query.originLon,
                                toLat = data.stopLats[curStop],
                                toLon = data.stopLons[curStop],
                                distanceMeters = accDist,
                                startTimeSec = departureTimeSec,
                                endTimeSec = departureTimeSec + accSec,
                                polyline = accPoly
                            )
                        )
                    }
                    break
                }

                else -> break
            }
        }

        if (legsReversed.isEmpty()) return null
        val originOptimizedLegs = optimizeOriginBoarding(
            data = data,
            query = query,
            legs = legsReversed.reversed(),
            originAccessMap = originAccessMap,
            departureTimeSec = departureTimeSec,
            tripSettings = tripSettings
        )
        val rawLegs = optimizeTransferAlighting(
            data = data,
            legs = originOptimizedLegs,
            tripDelays = tripDelays,
            minTransferSec = minTransferSec,
            tripSettings = tripSettings
        )
        val transitLegs = rawLegs.filterIsInstance<JourneyLeg.TransitLeg>()
        if (transitLegs.isEmpty()) return null

        // Сдвигаем стартовый пеший участок вплотную к первому рейсу,
        // чтобы не выходить на 30–60 мин раньше и не искажать время отправления и длительность поездки
        val firstTransit = transitLegs.first()
        val legs = if (rawLegs.firstOrNull() is JourneyLeg.WalkLeg) {
            val firstWalk = rawLegs.first() as JourneyLeg.WalkLeg
            val walkDur = firstWalk.durationSec
            val idealStart = (firstTransit.startTimeSec - walkDur).coerceAtLeast(departureTimeSec)
            val shiftedWalk = firstWalk.copy(
                startTimeSec = idealStart,
                endTimeSec = idealStart + walkDur
            )
            listOf(shiftedWalk) + rawLegs.drop(1)
        } else {
            rawLegs
        }

        val ticket = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = tripSettings.isUlgowyTicket)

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

        val journeyStart = legs.first().startTimeSec
        val journeyEnd = legs.last().endTimeSec
        // Строгая проверка монотонности сквозного времени внутри маршрута:
        // если время откатывается назад (например, ошибочная склейка с 24:00+), отбрасываем маршрут
        if (journeyEnd <= journeyStart) return null
        for (idx in legs.indices) {
            val leg = legs[idx]
            if (leg.endTimeSec < leg.startTimeSec) return null
            if (idx > 0 && leg.startTimeSec < legs[idx - 1].endTimeSec) return null
        }
        val id = buildString {
            append(journeyStart).append('_').append(journeyEnd)
            transitLegs.forEach { append('_').append(it.tripId) }
        }

        return TransitJourney(
            id = id,
            legs = legs,
            departureTimeSec = journeyStart,
            arrivalTimeSec = journeyEnd,
            transferCount = (transitLegs.size - 1).coerceAtLeast(0),
            ticketRecommendation = ticket,
            catchability = catchability,
            searchDurationMs = searchDurationMs,
            alternativeTag = alternativeTag
        )
    }

    private fun TransitJourney.tripSignature(): String =
        transitLegs.joinToString("|") { it.tripId }

    /**
     * Гарантированно устраняет посадку на более раннюю/дальнюю остановку маршрута (например,
     * `Komorniki Nowa` вместо ближней `Komorniki Magazynowa` на том же рейсе 703):
     * если вдоль первого `TransitLeg` на более поздней остановке `pos > 0` есть доступ из точки старта
     * (`originAccessMap`), на который пользователь успевает и идти до него меньше или столько же по времени,
     * переносим посадку вперёд на эту ближнюю остановку.
     */
    private fun optimizeOriginBoarding(
        data: RaptorSchedule,
        query: ResolvedQuery,
        legs: List<JourneyLeg>,
        originAccessMap: Map<Int, OriginAccess>,
        departureTimeSec: Int,
        tripSettings: TripSettings
    ): List<JourneyLeg> {
        if (legs.isEmpty() || originAccessMap.size <= 1) return legs
        val firstWalk = legs.firstOrNull() as? JourneyLeg.WalkLeg
        val firstTransitIdx = if (firstWalk != null) 1 else 0
        val firstTransit = legs.getOrNull(firstTransitIdx) as? JourneyLeg.TransitLeg ?: return legs
        if (firstTransit.stops.size < 3) return legs

        val curWalkSec = firstWalk?.durationSec ?: 0
        val curBoardStopIdx = data.stopIdToIndex[firstTransit.boardingStop.stopId] ?: -1
        var bestPosInLeg = -1
        var bestAccess: OriginAccess? = null
        var bestWalkSec = curWalkSec

        // Проверяем все промежуточные остановки этого же рейса (кроме конечной высадки)
        for (i in 1 until firstTransit.stops.lastIndex) {
            val legStop = firstTransit.stops[i]
            val sIdx = data.stopIdToIndex[legStop.stopId] ?: continue
            if (sIdx == curBoardStopIdx) continue
            val access = originAccessMap[sIdx] ?: continue
            // Пользователь должен успеть дойти до этой остановки к моменту отправления рейса
            if (departureTimeSec + access.walkSeconds > legStop.effectiveTimeSec) continue
            // Берём самую позднюю остановку по ходу движения, до которой идти <= лучшего текущего подхода
            if (access.walkSeconds <= bestWalkSec) {
                bestWalkSec = access.walkSeconds
                bestAccess = access
                bestPosInLeg = i
            }
        }

        if (bestPosInLeg <= 0 || bestAccess == null) return legs

        val newStops = firstTransit.stops.subList(bestPosInLeg, firstTransit.stops.size)
        val newBoardStop = newStops.first()
        val trimmedTransit = firstTransit.copy(
            stops = newStops,
            startTimeSec = newBoardStop.effectiveTimeSec
        )
        val routedWalk = if (bestAccess.walkSeconds > 0 && pedestrianRouter != null) {
            pedestrianRouter.routeFastSync(
                fromLat = query.originLat,
                fromLon = query.originLon,
                toLat = newBoardStop.latitude,
                toLon = newBoardStop.longitude,
                walkingSpeedMps = tripSettings.walkingPace.speedMps
            )
        } else {
            null
        }
        val accDist = routedWalk?.takeIf { it.isFromRoadGraph }?.distanceMeters ?: bestAccess.distanceMeters
        val accSec = routedWalk?.takeIf { it.isFromRoadGraph }?.durationSeconds ?: bestAccess.walkSeconds
        val accPoly = routedWalk?.points?.takeIf { it.size >= 2 } ?: bestAccess.polyline

        val result = ArrayList<JourneyLeg>(legs.size)
        if (accSec > 0) {
            val idealStart = (newBoardStop.effectiveTimeSec - accSec).coerceAtLeast(departureTimeSec)
            result.add(
                JourneyLeg.WalkLeg(
                    fromName = query.originName,
                    toStopId = newBoardStop.stopId,
                    toName = newBoardStop.stopName,
                    fromLat = query.originLat,
                    fromLon = query.originLon,
                    toLat = newBoardStop.latitude,
                    toLon = newBoardStop.longitude,
                    distanceMeters = accDist,
                    startTimeSec = idealStart,
                    endTimeSec = idealStart + accSec,
                    polyline = accPoly
                )
            )
        }
        result.add(trimmedTransit)
        for (idx in (firstTransitIdx + 1) until legs.size) {
            result.add(legs[idx])
        }
        return result
    }

    /**
     * Устраняет преждевременную высадку за 1–2 остановки до узла пересадки:
     * если тот же рейс едет дальше к остановке, которая ближе к следующей посадке,
     * и пассажир всё равно успевает на следующий рейс — продлеваем поездку до более близкой остановки.
     */
    private fun optimizeTransferAlighting(
        data: RaptorSchedule,
        legs: List<JourneyLeg>,
        tripDelays: Map<String, Int>,
        minTransferSec: Int,
        tripSettings: TripSettings
    ): List<JourneyLeg> {
        if (legs.size < 3) return legs
        val result = ArrayList<JourneyLeg>(legs.size)
        var i = 0
        while (i < legs.size) {
            val current = legs[i]
            val walk = legs.getOrNull(i + 1) as? JourneyLeg.WalkLeg
            val nextTransit = legs.getOrNull(i + 2) as? JourneyLeg.TransitLeg

            val isCustomTransferPair = current is JourneyLeg.TransitLeg &&
                nextTransit != null &&
                tripSettings.customTransfers.any { it.matchesTransfer(current, nextTransit) }

            if (!isCustomTransferPair && current is JourneyLeg.TransitLeg && walk != null && nextTransit != null && walk.distanceMeters > 15) {
                val tripIdx = data.findTripIndex(current.tripId)
                if (tripIdx >= 0) {
                    val patternIdx = data.tripPatternIndex(tripIdx)
                    val pStopCount = data.patternStopCount(patternIdx)
                    val curBoardStopId = current.boardingStop.stopId
                    val curAlightStopId = current.alightingStop.stopId
                    val legSpan = current.stops.size - 1
                    var curAlightPos = -1
                    for (pos in 0 until (pStopCount - legSpan)) {
                        val bIdx = data.patternStopAt(patternIdx, pos)
                        val aIdx = data.patternStopAt(patternIdx, pos + legSpan)
                        if (data.stopIds[bIdx] == curBoardStopId && data.stopIds[aIdx] == curAlightStopId) {
                            curAlightPos = pos + legSpan
                            break
                        }
                    }

                    if (curAlightPos in 0 until pStopCount - 1) {
                        val delaySec = if (tripDelays.isNotEmpty()) {
                            resolveTripDelay(tripDelays, current.tripId)
                        } else {
                            current.delaySeconds
                        }
                        val rawAlightSched = data.tripArrivalAt(tripIdx, curAlightPos)
                        val overnightShift = if (rawAlightSched - current.alightingStop.scheduledTimeSec >= 43_200) -86_400 else 0
                        val boardNorm = RaptorData.normalizeStopName(current.boardingStop.stopName)
                        var bestPos = -1
                        var bestDist = walk.distanceMeters
                        var bestArrEff = 0
                        var bestWalkSec = 0

                        for (pos in (curAlightPos + 1) until pStopCount) {
                            val sIdx = data.patternStopAt(patternIdx, pos)
                            if (!tripSettings.isZoneAllowed(data.stopZones[sIdx])) break
                            if (RaptorData.normalizeStopName(data.stopNames[sIdx]) == boardNorm) continue
                            val dist = GeoUtils.haversineMeters(
                                data.stopLats[sIdx], data.stopLons[sIdx],
                                nextTransit.boardingStop.latitude, nextTransit.boardingStop.longitude
                            ).roundToInt()
                            if (dist + 25 >= bestDist) continue

                            val arrEff = data.tripArrivalAt(tripIdx, pos) + overnightShift + delaySec
                            val walkSec = if (dist <= 15) 0 else GeoUtils.walkingTimeSeconds(dist.toDouble(), tripSettings.walkingPace.speedMps)
                            val neededTransfer = maxOf(walkSec, minTransferSec)
                            if (arrEff + neededTransfer <= nextTransit.startTimeSec) {
                                bestPos = pos
                                bestDist = dist
                                bestArrEff = arrEff
                                bestWalkSec = walkSec
                            }
                        }

                        if (bestPos > curAlightPos) {
                            val extraStops = ArrayList<LegStop>(bestPos - curAlightPos)
                            for (pos in (curAlightPos + 1)..bestPos) {
                                val sIdx = data.patternStopAt(patternIdx, pos)
                                val sched = data.tripArrivalAt(tripIdx, pos) + overnightShift
                                extraStops.add(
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
                            val extendedTransit = current.copy(
                                stops = current.stops + extraStops,
                                endTimeSec = bestArrEff
                            )
                            result.add(extendedTransit)
                            if (bestDist > 15) {
                                val newStop = extraStops.last()
                                result.add(
                                    walk.copy(
                                        fromName = newStop.stopName,
                                        fromLat = newStop.latitude,
                                        fromLon = newStop.longitude,
                                        distanceMeters = bestDist,
                                        startTimeSec = bestArrEff,
                                        endTimeSec = bestArrEff + bestWalkSec,
                                        polyline = emptyList()
                                    )
                                )
                            }
                            i += 2
                            continue
                        }
                    }
                }
            }

            result.add(current)
            i++
        }
        return result
    }

    /**
     * Проверяет классический сценарий въезда в город на автобусе с дальнейшей пересадкой
     * с трамвая на трамвай в зоне A (2 пересадки: автобус -> трамвай -> трамвай, например 703 -> 17 -> 11).
     */
    private fun isBusIntoCityTramToTram(journey: TransitJourney): Boolean {
        val legs = journey.transitLegs
        if (legs.size != 3) return false
        val firstIsBusOrRail = !legs[0].isTram
        val secondIsTramOrRail = legs[1].isTram || legs[1].isRail
        val thirdIsTram = legs[2].isTram
        val transferInCity = legs[1].alightingStop.zoneId.equals("A", ignoreCase = true) ||
            legs[2].boardingStop.zoneId.equals("A", ignoreCase = true)
        return firstIsBusOrRail && secondIsTramOrRail && thirdIsTram && transferInCity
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
            targetName = targetName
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
                targetName = targetName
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
        return dedupBySig.values
            .sortedWith(compareBy<TransitJourney> { it.departureTimeSec }.thenBy { it.arrivalTimeSec })
            .take(limit)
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
            isEveningOrNight = true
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
                targetName = todayData.stopNames[midIdxToday]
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
                targetName = targetName
            )
            for (rawS2 in stage2List) {
                val shiftedS2 = shiftJourneyByOneDay(rawS2, tomorrowDate)
                if (shiftedS2.departureTimeSec - bestStage1.arrivalTimeSec > MAX_CROSS_MIDNIGHT_WAIT_SEC) continue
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
        private const val MAX_CROSS_MIDNIGHT_HUBS = 10
        private const val MAX_CROSS_MIDNIGHT_WAIT_SEC = 2 * 3600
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
        private const val MAX_ACCESS_STOP_GROUPS = RoutingConfig.MAX_ACCESS_STOP_GROUPS
        private const val MULTI_SOURCE_WALK_RADIUS_METERS = RoutingConfig.MAX_INITIAL_WALK_METERS
        private const val WAVE_GROUPING_WINDOW_SEC = RoutingConfig.WAVE_GROUPING_WINDOW_SEC
        private const val PARETO_BAG_CAPACITY = RoutingConfig.PARETO_BAG_CAPACITY
        private const val PARETO_TARGET_SLACK_SEC = RoutingConfig.SUBOPTIMAL_ARRIVAL_WINDOW_SEC
        private const val EMPTY_STEP_SEC = 15 * 60
        private const val MAX_TIMELINE_ITERATIONS = 48
        private const val EVENING_MAX_TIMELINE_ITERATIONS = 56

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
        private const val MAX_MODAL_ALT_DELAY_SEC = RoutingConfig.MAX_MODAL_ALT_DELAY_SEC

        private const val MIN_TRANSIT_LEG_DISPLACEMENT_METERS = RoutingConfig.MIN_TRANSIT_LEG_DISPLACEMENT_METERS
        private const val MIN_NET_TRANSIT_DISPLACEMENT_METERS = RoutingConfig.MIN_NET_TRANSIT_DISPLACEMENT_METERS
        private const val MIN_PROGRESS_TOWARD_TARGET_METERS = RoutingConfig.MIN_PROGRESS_TOWARD_TARGET_METERS
        private const val MIN_WALK_SAVING_METERS = RoutingConfig.MIN_WALK_SAVING_METERS
        private const val SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS = RoutingConfig.SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS
        private const val MAX_SHORT_TRIP_WALK_RATIO = RoutingConfig.MAX_SHORT_TRIP_WALK_RATIO
        private const val CROSS_SLOT_STOP_SNAP_METERS = 300.0
    }
}
