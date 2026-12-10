package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import kotlin.math.roundToInt

/**
 * Каскадный планировщик маршрутов через промежуточную точку (`Via` / «Через»):
 * 1. Выполняет Этап 1 (`Откуда → Через`) и отбирает топ-3 лучших варианта прибытия в `Via`.
 * 2. Для каждого варианта выполняет Этап 2 (`Через → Куда`) от `arrivalAtVia + viaPauseSec`.
 * 3. Склеивает этапы в единый [TransitJourney] с общими сегментами, сквозной геометрией
 *    и пересчитанным сквозным тарифом [ZtmTicketCalculator].
 * 4. Сортирует по времени прибытия и убирает дубликаты.
 */
object ViaRouteComposer {

    const val DEFAULT_VIA_MIN_BUFFER_SEC: Int = RouteSearchRequest.DEFAULT_VIA_PAUSE_SEC
    const val STAGE1_TOP_ARRIVALS_LIMIT: Int = 3
    private const val STAGE1_FETCH_LIMIT: Int = 8
    private const val STAGE2_PER_STAGE1_LIMIT: Int = 4

    fun searchUpcomingVia(
        raptorEngine: RaptorEngine,
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        originName: String,
        via: RouteEndpoint,
        targetStopId: String?,
        targetLat: Double?,
        targetLon: Double?,
        targetName: String?,
        departureTimeSec: Int,
        viaPauseSec: Int = DEFAULT_VIA_MIN_BUFFER_SEC,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = RoutingConfig.MAX_RESULTS_COUNT,
        excludeIds: Set<String> = emptySet(),
        pedestrianRouter: PedestrianRouter? = null
    ): List<TransitJourney> {
        val effectiveBufferSec = viaPauseSec.coerceAtLeast(DEFAULT_VIA_MIN_BUFFER_SEC)
        val viaStopId = (via as? RouteEndpoint.Stop)?.group?.primaryStopId
        val (viaLat, viaLon) = resolveEndpointCoords(data, viaStopId, via.displayName, via.latitude, via.longitude)

        // Этап 1: Откуда → Через
        val stage1Raw = raptorEngine.searchUpcomingJourneys(
            data = data,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            targetStopId = viaStopId,
            departureTimeSec = departureTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = STAGE1_FETCH_LIMIT,
            originName = originName,
            targetLat = viaLat.takeIf { it != 0.0 },
            targetLon = viaLon.takeIf { it != 0.0 },
            targetName = via.displayName
        )
        if (stage1Raw.isEmpty()) return emptyList()

        // Отбираем топ-3 лучших варианта прибытия в Via
        val topStage1 = selectTopStage1Arrivals(stage1Raw, tripSettings, STAGE1_TOP_ARRIVALS_LIMIT)

        // Этап 2: Через → Куда для каждого из топ-3 вариантов Этапа 1
        val stitched = ArrayList<TransitJourney>(topStage1.size * STAGE2_PER_STAGE1_LIMIT)
        for (s1 in topStage1) {
            val stage2StartSec = s1.arrivalTimeSec + effectiveBufferSec
            val stage2Candidates = raptorEngine.searchUpcomingJourneys(
                data = data,
                originStopId = viaStopId,
                originLat = viaLat,
                originLon = viaLon,
                targetStopId = targetStopId,
                departureTimeSec = stage2StartSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                limit = STAGE2_PER_STAGE1_LIMIT,
                originName = via.displayName,
                targetLat = targetLat,
                targetLon = targetLon,
                targetName = targetName
            )
            for (s2 in stage2Candidates) {
                val combined = stitchJourneys(
                    stage1 = s1,
                    stage2 = s2,
                    isUlgowy = tripSettings.isUlgowyTicket,
                    walkingSpeedMps = tripSettings.walkingPace.speedMps,
                    pedestrianRouter = pedestrianRouter
                ) ?: continue
                if (combined.id !in excludeIds) {
                    stitched.add(combined)
                }
            }
        }

        return rankAndDeduplicateStitched(stitched, tripSettings).take(limit)
    }

    fun searchArrivingByVia(
        raptorEngine: RaptorEngine,
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        originName: String,
        via: RouteEndpoint,
        targetStopId: String?,
        targetLat: Double?,
        targetLon: Double?,
        targetName: String?,
        arriveByTimeSec: Int,
        viaPauseSec: Int = DEFAULT_VIA_MIN_BUFFER_SEC,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = RoutingConfig.MAX_RESULTS_COUNT,
        pedestrianRouter: PedestrianRouter? = null
    ): List<TransitJourney> {
        val effectiveBufferSec = viaPauseSec.coerceAtLeast(DEFAULT_VIA_MIN_BUFFER_SEC)
        val viaStopId = (via as? RouteEndpoint.Stop)?.group?.primaryStopId
        val (viaLat, viaLon) = resolveEndpointCoords(data, viaStopId, via.displayName, via.latitude, via.longitude)

        val stage2Raw = raptorEngine.searchArrivingByJourneys(
            data = data,
            originStopId = viaStopId,
            originLat = viaLat,
            originLon = viaLon,
            targetStopId = targetStopId,
            arriveByTimeSec = arriveByTimeSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = STAGE1_FETCH_LIMIT,
            originName = via.displayName,
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = targetName
        )
        if (stage2Raw.isEmpty()) return emptyList()

        val topStage2 = stage2Raw
            .sortedByDescending { it.departureTimeSec }
            .take(STAGE1_TOP_ARRIVALS_LIMIT)

        val stitched = ArrayList<TransitJourney>(topStage2.size * STAGE2_PER_STAGE1_LIMIT)
        for (s2 in topStage2) {
            val stage1ArriveBy = (s2.departureTimeSec - effectiveBufferSec).coerceAtLeast(0)
            val stage1Candidates = raptorEngine.searchArrivingByJourneys(
                data = data,
                originStopId = originStopId,
                originLat = originLat,
                originLon = originLon,
                targetStopId = viaStopId,
                arriveByTimeSec = stage1ArriveBy,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                limit = STAGE2_PER_STAGE1_LIMIT,
                originName = originName,
                targetLat = viaLat.takeIf { it != 0.0 },
                targetLon = viaLon.takeIf { it != 0.0 },
                targetName = via.displayName
            )
            for (s1 in stage1Candidates) {
                if (s1.arrivalTimeSec + effectiveBufferSec > s2.departureTimeSec) continue
                val combined = stitchJourneys(
                    stage1 = s1,
                    stage2 = s2,
                    isUlgowy = tripSettings.isUlgowyTicket,
                    walkingSpeedMps = tripSettings.walkingPace.speedMps,
                    pedestrianRouter = pedestrianRouter
                ) ?: continue
                if (combined.arrivalTimeSec <= arriveByTimeSec) {
                    stitched.add(combined)
                }
            }
        }

        return rankAndDeduplicateStitched(stitched, tripSettings)
            .sortedByDescending { it.departureTimeSec }
            .take(limit)
            .sortedBy { it.arrivalTimeSec }
    }

    fun searchEarlierVia(
        raptorEngine: RaptorEngine,
        data: RaptorSchedule,
        originStopId: String?,
        originLat: Double,
        originLon: Double,
        originName: String,
        via: RouteEndpoint,
        targetStopId: String?,
        targetLat: Double?,
        targetLon: Double?,
        targetName: String?,
        beforeDepartureSec: Int,
        viaPauseSec: Int = DEFAULT_VIA_MIN_BUFFER_SEC,
        tripDelays: Map<String, Int> = emptyMap(),
        tripSettings: TripSettings = TripSettings(),
        limit: Int = 5,
        excludeIds: Set<String> = emptySet(),
        pedestrianRouter: PedestrianRouter? = null
    ): List<TransitJourney> {
        val effectiveBufferSec = viaPauseSec.coerceAtLeast(DEFAULT_VIA_MIN_BUFFER_SEC)
        val viaStopId = (via as? RouteEndpoint.Stop)?.group?.primaryStopId
        val (viaLat, viaLon) = resolveEndpointCoords(data, viaStopId, via.displayName, via.latitude, via.longitude)

        val stage1Earlier = raptorEngine.searchEarlierJourneys(
            data = data,
            originStopId = originStopId,
            originLat = originLat,
            originLon = originLon,
            targetStopId = viaStopId,
            beforeDepartureSec = beforeDepartureSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings,
            limit = STAGE1_TOP_ARRIVALS_LIMIT,
            originName = originName,
            targetLat = viaLat.takeIf { it != 0.0 },
            targetLon = viaLon.takeIf { it != 0.0 },
            targetName = via.displayName
        )
        if (stage1Earlier.isEmpty()) return emptyList()

        val stitched = ArrayList<TransitJourney>(stage1Earlier.size * 3)
        for (s1 in stage1Earlier) {
            val stage2StartSec = s1.arrivalTimeSec + effectiveBufferSec
            val stage2Candidates = raptorEngine.searchUpcomingJourneys(
                data = data,
                originStopId = viaStopId,
                originLat = viaLat,
                originLon = viaLon,
                targetStopId = targetStopId,
                departureTimeSec = stage2StartSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings,
                limit = 3,
                originName = via.displayName,
                targetLat = targetLat,
                targetLon = targetLon,
                targetName = targetName
            )
            for (s2 in stage2Candidates) {
                val combined = stitchJourneys(
                    stage1 = s1,
                    stage2 = s2,
                    isUlgowy = tripSettings.isUlgowyTicket,
                    walkingSpeedMps = tripSettings.walkingPace.speedMps,
                    pedestrianRouter = pedestrianRouter
                ) ?: continue
                if (combined.departureTimeSec < beforeDepartureSec && combined.id !in excludeIds) {
                    stitched.add(combined)
                }
            }
        }

        return rankAndDeduplicateStitched(stitched, tripSettings)
            .sortedByDescending { it.departureTimeSec }
            .take(limit)
            .sortedBy { it.departureTimeSec }
    }

    /**
     * Отбирает до [topK] (по умолчанию 3) лучших вариантов прибытия в точку `Via`:
     * сортирует по времени прибытия и обобщённой стоимости, исключая полные дубликаты.
     */
    fun selectTopStage1Arrivals(
        candidates: List<TransitJourney>,
        tripSettings: TripSettings = TripSettings(),
        topK: Int = STAGE1_TOP_ARRIVALS_LIMIT
    ): List<TransitJourney> {
        if (candidates.isEmpty() || topK <= 0) return emptyList()
        return GeneralizedCostRanker.deduplicateByTripChain(candidates)
            .sortedWith(
                compareBy<TransitJourney>(
                    { it.arrivalTimeSec },
                    { GeneralizedCostRanker.score(it, tripSettings) },
                    { it.transferCount },
                    { it.totalWalkMeters }
                )
            )
            .take(topK)
    }

    /**
     * Склеивает Этап 1 (`Откуда → Через`) и Этап 2 (`Через → Куда`) в единый объект [TransitJourney]:
     * - объединяет `legs` (при необходимости добавляя пеший переход между платформами `Via`),
     * - вычисляет суммарное время в пути и число пересадок,
     * - пересчитывает тариф [ZtmTicketCalculator] на весь сквозной маршрут с учётом паузы в `Via`.
     */
    fun stitchJourneys(
        stage1: TransitJourney,
        stage2: TransitJourney,
        isUlgowy: Boolean = false,
        walkingSpeedMps: Double = RoutingConfig.WALK_SPEED_MPS,
        pedestrianRouter: PedestrianRouter? = null
    ): TransitJourney? {
        if (stage1.legs.isEmpty() || stage2.legs.isEmpty()) return null
        if (stage2.departureTimeSec < stage1.arrivalTimeSec) return null

        val combinedLegs = ArrayList<JourneyLeg>(stage1.legs.size + stage2.legs.size + 1)
        combinedLegs.addAll(stage1.legs)

        val last1 = stage1.legs.last()
        val first2 = stage2.legs.first()

        // Если этап 1 закончился на платформе транспорта, а этап 2 начался на другой платформе > 15 м —
        // добавляем связующий WalkLeg для сквозной геометрии на карте и точной индикации перехода.
        if (last1 is JourneyLeg.TransitLeg && first2 is JourneyLeg.TransitLeg) {
            val alight = last1.alightingStop
            val board = first2.boardingStop
            if (alight.stopId != board.stopId) {
                val straightDist = GeoUtils.haversineMeters(
                    alight.latitude, alight.longitude,
                    board.latitude, board.longitude
                )
                if (straightDist > 15.0) {
                    val sameStopName = RaptorData.normalizeStopName(alight.stopName) ==
                        RaptorData.normalizeStopName(board.stopName)
                    val routed = pedestrianRouter?.routeFastSync(
                        fromLat = alight.latitude,
                        fromLon = alight.longitude,
                        toLat = board.latitude,
                        toLon = board.longitude,
                        walkingSpeedMps = walkingSpeedMps,
                        isSameStopPlatformChange = sameStopName
                    )
                    val distMeters = routed?.distanceMeters ?: straightDist.roundToInt().coerceAtLeast(1)
                    val rawWalkSec = routed?.durationSeconds
                        ?: GeoUtils.walkingTimeSeconds(straightDist, walkingSpeedMps)
                    val availableGap = (first2.startTimeSec - last1.endTimeSec).coerceAtLeast(0)
                    val effectiveWalkEnd = last1.endTimeSec + minOf(rawWalkSec, availableGap)
                    val polyline = routed?.points?.takeIf { it.size >= 2 }
                        ?: listOf(alight.latitude to alight.longitude, board.latitude to board.longitude)
                    combinedLegs.add(
                        JourneyLeg.WalkLeg(
                            fromName = alight.stopName,
                            toStopId = board.stopId,
                            toName = board.stopName,
                            fromLat = alight.latitude,
                            fromLon = alight.longitude,
                            toLat = board.latitude,
                            toLon = board.longitude,
                            distanceMeters = distMeters,
                            startTimeSec = last1.endTimeSec,
                            endTimeSec = effectiveWalkEnd,
                            polyline = polyline
                        )
                    )
                }
            }
        }

        combinedLegs.addAll(stage2.legs)

        // Склейка последовательных пеших сегментов (если stage1 завершился WALK, а stage2 начался с WALK)
        val mergedLegs = ArrayList<JourneyLeg>(combinedLegs.size)
        for (leg in combinedLegs) {
            val prev = mergedLegs.lastOrNull()
            if (prev is JourneyLeg.WalkLeg && leg is JourneyLeg.WalkLeg) {
                val straightDist = GeoUtils.haversineMeters(
                    prev.fromLat, prev.fromLon,
                    leg.toLat, leg.toLon
                )
                val routed = if (straightDist > 15.0) {
                    pedestrianRouter?.routeFastSync(
                        fromLat = prev.fromLat,
                        fromLon = prev.fromLon,
                        toLat = leg.toLat,
                        toLon = leg.toLon,
                        walkingSpeedMps = walkingSpeedMps
                    )
                } else {
                    null
                }
                val distMeters = routed?.distanceMeters ?: straightDist.roundToInt().coerceAtLeast(1)
                val walkSec = routed?.durationSeconds
                    ?: if (straightDist <= 15.0) 0 else GeoUtils.walkingTimeSeconds(straightDist, walkingSpeedMps)
                val poly = routed?.points?.takeIf { it.size >= 2 }
                    ?: listOf(prev.fromLat to prev.fromLon, leg.toLat to leg.toLon)
                mergedLegs[mergedLegs.lastIndex] = prev.copy(
                    toStopId = leg.toStopId,
                    toName = leg.toName,
                    toLat = leg.toLat,
                    toLon = leg.toLon,
                    distanceMeters = distMeters,
                    endTimeSec = prev.startTimeSec + walkSec,
                    polyline = poly
                )
            } else {
                mergedLegs.add(leg)
            }
        }

        // Проверка строгой монотонности сквозного времени
        val journeyStart = mergedLegs.first().startTimeSec
        val journeyEnd = mergedLegs.last().endTimeSec
        if (journeyEnd <= journeyStart) return null
        for (i in mergedLegs.indices) {
            val leg = mergedLegs[i]
            if (leg.endTimeSec < leg.startTimeSec) return null
            if (i > 0 && leg.startTimeSec < mergedLegs[i - 1].endTimeSec) return null
        }

        val combinedTransitLegs = mergedLegs.filterIsInstance<JourneyLeg.TransitLeg>()
        if (combinedTransitLegs.isEmpty()) return null

        val ticket = ZtmTicketCalculator.calculateForLegs(
            legs = mergedLegs,
            isUlgowy = isUlgowy
        )

        val id = buildString {
            append("via_")
            append(journeyStart).append('_').append(journeyEnd)
            combinedTransitLegs.forEach { append('_').append(it.tripId) }
        }

        return TransitJourney(
            id = id,
            legs = mergedLegs,
            departureTimeSec = journeyStart,
            arrivalTimeSec = journeyEnd,
            transferCount = (combinedTransitLegs.size - 1).coerceAtLeast(0),
            ticketRecommendation = ticket,
            catchability = stage1.catchability,
            searchDurationMs = stage1.searchDurationMs + stage2.searchDurationMs,
            alternativeTag = JourneyAlternativeTag.STANDARD,
            departureDate = stage1.departureDate
        )
    }

    /**
     * Удаляет дубликаты склеенных маршрутов (по цепочке `tripId` и по одинаковым
     * времени/линиям) и сортирует их по времени прибытия.
     */
    fun rankAndDeduplicateStitched(
        journeys: List<TransitJourney>,
        tripSettings: TripSettings = TripSettings()
    ): List<TransitJourney> {
        if (journeys.isEmpty()) return emptyList()
        val dedupedByTrip = GeneralizedCostRanker.deduplicateByTripChain(journeys)
        val byTimeAndLines = LinkedHashMap<String, TransitJourney>(dedupedByTrip.size)
        val sortedCandidates = dedupedByTrip.sortedWith(
            compareBy<TransitJourney>(
                { it.arrivalTimeSec },
                { -it.departureTimeSec },
                { GeneralizedCostRanker.score(it, tripSettings) },
                { it.transferCount },
                { it.totalWalkSeconds }
            ).then(GeneralizedCostRanker.deterministicTieBreaker)
        )
        for (j in sortedCandidates) {
            val sig = "${j.departureTimeSec}|${j.arrivalTimeSec}|${GeneralizedCostRanker.lineChainSignature(j)}"
            if (sig !in byTimeAndLines) {
                byTimeAndLines[sig] = j
            }
        }
        return byTimeAndLines.values.sortedWith(
            compareBy<TransitJourney>(
                { it.arrivalTimeSec },
                { -it.departureTimeSec },
                { it.transferCount },
                { it.totalWalkSeconds }
            ).then(GeneralizedCostRanker.deterministicTieBreaker)
        )
    }

    private fun resolveEndpointCoords(
        data: RaptorSchedule,
        stopId: String?,
        stopName: String?,
        fallbackLat: Double,
        fallbackLon: Double
    ): Pair<Double, Double> {
        if (!stopId.isNullOrBlank()) {
            val idx = data.stopIdToIndex[stopId]
            if (idx != null) {
                return data.stopLats[idx] to data.stopLons[idx]
            }
        }
        if (!stopName.isNullOrBlank()) {
            val norm = RaptorData.normalizeStopName(stopName)
            val idx = data.stopIndicesByNormalizedName[norm]?.firstOrNull()
            if (idx != null) {
                return data.stopLats[idx] to data.stopLons[idx]
            }
        }
        return fallbackLat to fallbackLon
    }
}
