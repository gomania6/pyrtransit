package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.realtime.DepartureStatus
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * Ранжировщик и фильтр выдачи маршрутов на базе модели **Generalized Cost**:
 *
 * `score = totalDurationMinutes + (walkMultiplier - 1.0) * walkMinutes + transferPenaltyMinutes * transferCount`
 *
 * Все коэффициенты и пороги централизованы в [RoutingConfig].
 */
object GeneralizedCostRanker {

    const val DEFAULT_DEPARTED_CUTOFF_SEC = RoutingConfig.DEFAULT_DEPARTED_CUTOFF_SEC
    const val DAY_MAX_TRANSFER_WAIT_SEC = RoutingConfig.DAY_MAX_TRANSFER_WAIT_SEC
    const val NIGHT_MAX_TRANSFER_WAIT_SEC = RoutingConfig.NIGHT_MAX_TRANSFER_WAIT_SEC
    const val CUSTOM_TRANSFER_BONUS_SEC = RoutingConfig.CUSTOM_TRANSFER_BONUS_SEC
    private const val DIRECT_ADVANTAGE_THRESHOLD_SEC = RoutingConfig.DIRECT_ADVANTAGE_THRESHOLD_SEC
    private const val CHAIN_DEDUP_ARRIVAL_DIFF_SEC = RoutingConfig.CHAIN_DEDUP_ARRIVAL_DIFF_SEC
    private const val CHAIN_DEDUP_DEPARTURE_DIFF_SEC = RoutingConfig.CHAIN_DEDUP_DEPARTURE_DIFF_SEC

    data class CostCoefficients(
        val walkMultiplier: Double,
        val transferPenaltyMinutes: Double
    )

    // Бонус один на весь маршрут, чтобы пересадки не увеличивали приоритет.
    internal const val MODE_PREFERENCE_MINUTES = 2.0

    fun coefficientsFor(preference: RoutePreference): CostCoefficients = when (preference) {
        RoutePreference.BEST -> CostCoefficients(
            walkMultiplier = RoutingConfig.INITIAL_WALK_WEIGHT,
            transferPenaltyMinutes = RoutingConfig.TRANSFER_BASE_PENALTY_SEC / 60.0
        )
        RoutePreference.CONVENIENT -> CostCoefficients(
            walkMultiplier = RoutingConfig.WALK_WEIGHT_CONVENIENT,
            transferPenaltyMinutes = RoutingConfig.TRANSFER_PENALTY_CONVENIENT_SEC / 60.0
        )
        RoutePreference.FEWER_TRANSFERS -> CostCoefficients(walkMultiplier = 1.0, transferPenaltyMinutes = 12.0)
        RoutePreference.FASTEST -> CostCoefficients(
            walkMultiplier = RoutingConfig.WALK_WEIGHT_FASTEST,
            transferPenaltyMinutes = RoutingConfig.TRANSFER_PENALTY_FASTEST_SEC / 60.0
        )
    }

    val deterministicTieBreaker: Comparator<TransitJourney> = compareBy<TransitJourney>(
        { it.transitDepartureTimeSec },
        { it.arrivalTimeSec },
        { it.transferCount },
        { it.totalWalkSeconds },
        { it.transitLegs.firstOrNull()?.tripId.orEmpty() },
        { it.transitLegs.firstOrNull()?.routeShortName.orEmpty() },
        { it.id }
    )

    /**
     * Вычисляет фактическое время отправления маршрута в секундах (с учётом живой задержки GTFS-RT),
     * соответствующее отображаемому на карточке «Через X мин» (`Za X min`) и времени отправления.
     */
    fun actualDepartureSec(
        journey: TransitJourney,
        delayLookup: ((tripId: String, stopId: String) -> Int?)? = null
    ): Int {
        val firstTransit = journey.transitLegs.firstOrNull()
            ?: return journey.departureTimeSec
        if (journey.isFutureDay || delayLookup == null) {
            return firstTransit.startTimeSec
        }
        val liveDelay = delayLookup(firstTransit.tripId, firstTransit.boardingStop.stopId)
        return if (liveDelay != null) {
            firstTransit.boardingStop.scheduledTimeSec + liveDelay
        } else {
            firstTransit.startTimeSec
        }
    }

    /**
     * Строгая хронологическая сортировка выдачи по фактическому времени отправления (`Za X min`):
     * 1. Абсолютная календарная дата отправления (`resolveDepartureDate`).
     * 2. Фактическая минута отправления (`Math.floorDiv(actualDepartureSec, 60)`).
     * 3. При совпадении времени отправления до минуты — `GeneralizedCost` (`score`, более быстрый/удобный вариант выше).
     * 4. Точная секунда отправления и детерминированный tie-breaker.
     */
    fun sortChronologically(
        journeys: List<TransitJourney>,
        settings: TripSettings,
        todayDate: LocalDate = LocalDate.now(ZoneId.of("Europe/Warsaw")),
        delayLookup: ((tripId: String, stopId: String) -> Int?)? = null
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        return journeys.sortedWith(
            compareBy<TransitJourney>(
                { it.resolveDepartureDate(todayDate) },
                { Math.floorDiv(actualDepartureSec(it, delayLookup), 60) },
                { score(it, settings) },
                { actualDepartureSec(it, delayLookup) }
            ).then(deterministicTieBreaker)
        )
    }

    fun walkBucket(walkSeconds: Int): Int =
        walkSeconds.coerceAtLeast(0) / RoutingConfig.PARETO_WALK_BUCKET_SEC

    /**
     * Штраф за переезд остановки на финальном пешем участке (egress backtracking):
     * проверяет скалярное произведение вектора последнего перегона `(stop[N] - stop[N-1])`
     * и вектора пешего отхода к цели `(target - stop[N])`.
     * Если угол тупой (`dot < 0`), возвращает [RoutingConfig.OVERSHOOT_EGRESS_PENALTY_SEC].
     */
    fun computeOvershootEgressPenaltySec(journey: TransitJourney): Int {
        if (journey.legs.size < 2) return 0
        val lastWalk = journey.legs.lastOrNull() as? JourneyLeg.WalkLeg ?: return 0
        if (lastWalk.distanceMeters < 30) return 0
        val prevTransit = journey.legs[journey.legs.lastIndex - 1] as? JourneyLeg.TransitLeg ?: return 0
        if (prevTransit.stops.size < 2) return 0
        val stopN = prevTransit.stops.last()
        val stopPrev = prevTransit.stops[prevTransit.stops.lastIndex - 1]
        val vTransitX = (stopN.longitude - stopPrev.longitude) * GeoUtils.POZNAN_COS_LAT
        val vTransitY = stopN.latitude - stopPrev.latitude
        val vWalkX = (lastWalk.toLon - stopN.longitude) * GeoUtils.POZNAN_COS_LAT
        val vWalkY = lastWalk.toLat - stopN.latitude
        return if (vTransitX * vWalkX + vTransitY * vWalkY < 0.0) {
            RoutingConfig.OVERSHOOT_EGRESS_PENALTY_SEC
        } else {
            0
        }
    }

    /**
     * Базовая формула обобщённой стоимости (в минутах):
     * `inVehicleMinutes * IN_VEHICLE_WEIGHT + waitMinutes * WAITING_AT_STOP_WEIGHT + walkPenalty + transferPenalty`
     * При стандартных весах (`IN_VEHICLE_WEIGHT = 1.0`, `WAITING_AT_STOP_WEIGHT = 1.0`) эквивалентна:
     * `totalDurationMinutes + (walkMultiplier - 1.0) * walkMinutes + transferPenaltyMinutes * transferCount`.
     */
    fun computeGeneralizedCost(
        journey: TransitJourney,
        preference: RoutePreference
    ): Double {
        val coeff = coefficientsFor(preference)
        val totalDurationMinutes = (journey.arrivalTimeSec - journey.departureTimeSec).coerceAtLeast(0) / 60.0
        val hasTransit = journey.transitLegs.isNotEmpty()
        val finalWalkSec = finalWalkSec(journey)
        val totalWalkSec = journey.legs.filterIsInstance<JourneyLeg.WalkLeg>().sumOf { it.durationSec }
        val nonFinalWalkMinutes = (totalWalkSec - finalWalkSec).coerceAtLeast(0) / 60.0
        val finalWalkMinutes = finalWalkSec / 60.0
        val walkMinutes = totalWalkSec / 60.0
        val inVehicleMinutes = journey.transitLegs.sumOf { (it.endTimeSec - it.startTimeSec).coerceAtLeast(0) } / 60.0
        val waitMinutes = (totalDurationMinutes - walkMinutes - inVehicleMinutes).coerceAtLeast(0.0)
        val finalWalkMultiplier = when {
            !hasTransit -> coeff.walkMultiplier
            preference == RoutePreference.BEST -> RoutingConfig.FINAL_WALK_WEIGHT
            preference == RoutePreference.CONVENIENT -> maxOf(coeff.walkMultiplier, RoutingConfig.FINAL_WALK_WEIGHT)
            else -> coeff.walkMultiplier
        }
        val weightedTime = inVehicleMinutes * RoutingConfig.IN_VEHICLE_WEIGHT +
            waitMinutes * RoutingConfig.WAITING_AT_STOP_WEIGHT +
            nonFinalWalkMinutes * coeff.walkMultiplier +
            finalWalkMinutes * finalWalkMultiplier
        val overshootPenaltyMin = computeOvershootEgressPenaltySec(journey) / 60.0
        val pricePenalty = computePricePenalty(journey)
        return weightedTime + coeff.transferPenaltyMinutes * journey.transferCount + overshootPenaltyMin + pricePenalty
    }

    /**
     * Эффективная цена билета (в PLN) для мягкого штрафа `PricePenalty` в Generalized Cost.
     * Для чисто пеших маршрутов или рейсов PKS возвращает `0.0`.
     */
    fun computeEffectivePricePln(journey: TransitJourney): Double {
        if (journey.transitLegs.isEmpty()) return 0.0
        val rec = journey.ticketRecommendation
        if (rec.hasNonZtmPksLeg) return 0.0
        if (rec.hasRailLeg && !rec.hasZtmLegs) return 0.0
        val hasPeka = rec.pekaCostPln > 0.0 && !rec.hasRailLeg
        val bestPln = if (hasPeka) {
            minOf(rec.recommendedTimeTicketPricePln, rec.pekaCostPln)
        } else {
            rec.recommendedTimeTicketPricePln
        }
        return bestPln.coerceAtLeast(0.0)
    }

    /**
     * Мягкий штраф цены (`~1.5 балла за 1.00 zł`), чтобы экономия 0.20–0.40 zł в tPortmonetka
     * никогда не перевешивала лишнюю ходьбу, но ощутимая разница (например, 4.00 zł vs 8.40 zł)
     * поднимала более выгодный вариант.
     */
    fun computePricePenalty(journey: TransitJourney): Double =
        computeEffectivePricePln(journey) * RoutingConfig.PRICE_PENALTY_PER_PLN

    /**
     * Полная оценка с учётом дополнительных пользовательских фильтров
     * (`avoidTransfers`, `preferredLines`) и приоритета видов транспорта (поезда / трамваи).
     */
    fun score(
        journey: TransitJourney,
        settings: TripSettings
    ): Double {
        var base = computeGeneralizedCost(journey, settings.routePreference)
        if (settings.avoidTransfers) {
            base += journey.transferCount * 10.0
        }
        if (settings.preferredLines.isNotEmpty()) {
            val preferredMatches = journey.transitLegs.count { settings.isLinePreferred(it.routeShortName) }
            base -= preferredMatches * 1.5
        }
        val transit = journey.transitLegs
        settings.preferredTransport?.let { mode ->
            if (transit.isNotEmpty() && transit.all { TransportMode.forRouteType(it.routeType) == mode }) {
                base -= MODE_PREFERENCE_MINUTES
            }
        }
        if (transit.any { it.isRail } && RoutingConfig.RAIL_MODE_BONUS_SEC > 0) {
            base -= RoutingConfig.RAIL_MODE_BONUS_SEC / 60.0
        } else if (transit.isNotEmpty() && transit.all { it.isTram } && RoutingConfig.TRAM_MODE_BONUS_SEC > 0) {
            base -= RoutingConfig.TRAM_MODE_BONUS_SEC / 60.0
        }
        if (settings.customTransfers.isNotEmpty() && CUSTOM_TRANSFER_BONUS_SEC > 0) {
            val customMatches = countMatchingCustomTransfers(journey, settings.customTransfers)
            if (customMatches > 0) {
                base -= customMatches * (CUSTOM_TRANSFER_BONUS_SEC / 60.0)
            }
        }
        return base
    }

    /**
     * Подсчитывает количество совпавших направленных пользовательских пересадок (`CustomTransfer`)
     * в маршруте [journey]. Срабатывает строго при переходе `fromStopId -> toStopId`
     * с учётом указанных линий и направлений (`headsign`).
     */
    fun countMatchingCustomTransfers(
        journey: TransitJourney,
        customTransfers: List<CustomTransfer>
    ): Int {
        if (customTransfers.isEmpty()) return 0
        val transit = journey.transitLegs
        if (transit.size < 2) return 0
        var matches = 0
        for (i in 0 until transit.lastIndex) {
            val fromLeg = transit[i]
            val toLeg = transit[i + 1]
            if (customTransfers.any { it.matchesTransfer(fromLeg, toLeg) }) {
                matches++
            }
        }
        return matches
    }

    internal fun hasCostlyTransfer(journey: TransitJourney): Boolean {
        if (journey.transferCount == 0) return false
        val legs = journey.transitLegs
        val gap = legs.zipWithNext().maxOfOrNull { (a, b) ->
            b.startTimeSec - a.endTimeSec
        } ?: return false
        return (gap >= 30 * 60 && gap > legs.sumOf { it.endTimeSec - it.startTimeSec }) ||
            (gap >= 5 * 60 && legs.any { it.stopsPassed == 1 && it.endTimeSec - it.startTimeSec <= 120 })
    }

    // Also runs after midnight stitching, where neither half sees the other half's legs.
    internal fun pruneWastefulTransfers(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> {
        val valid = journeys.filter { journey ->
            if (journey.transferCount == 0) return@filter true
            val legs = journey.transitLegs
            legs.zipWithNext().none { (a, b) ->
                a.routeShortName.isNotBlank() && a.routeShortName.equals(b.routeShortName, true) ||
                    a.boardingStop.stopId == b.alightingStop.stopId
            }
        }
        if (valid.size < 2) return valid
        return valid.filter { journey ->
            if (!hasCostlyTransfer(journey) ||
                hasMatchingCustomTransfer(journey, settings.customTransfers)) return@filter true
            val longWait = journey.transitLegs.zipWithNext().any { (a, b) ->
                b.startTimeSec - a.endTimeSec >= 30 * 60
            }
            val slack = when {
                settings.routePreference == RoutePreference.FASTEST -> 0
                longWait -> 10 * 60
                else -> 5 * 60
            }
            valid.none { other ->
                other !== journey &&
                    other.departureTimeSec >= journey.departureTimeSec - 5 * 60 &&
                    other.arrivalTimeSec <= journey.arrivalTimeSec + slack &&
                    other.totalWalkSeconds <= journey.totalWalkSeconds + 5 * 60 &&
                    (other.transferCount < journey.transferCount ||
                        longWait && other.transferCount == journey.transferCount &&
                        other.transitLegs.zipWithNext().all { (a, b) ->
                            b.startTimeSec - a.endTimeSec < 15 * 60
                        })
            }
        }
    }

    fun hasMatchingCustomTransfer(
        journey: TransitJourney,
        customTransfers: List<CustomTransfer>
    ): Boolean = countMatchingCustomTransfers(journey, customTransfers) > 0

    /**
     * Скрывает уже ушедшие рейсы в режиме «Сейчас» (по умолчанию всё, что отправилось > 5 минут назад).
     * Учитывает живые задержки GTFS-RT и GPS Spatial/Sequence Lock: если рейс задерживается или
     * транспорт ещё не прошёл остановку посадки, он не считается ушедшим и остаётся в выдаче.
     */
    fun filterDepartedInNowMode(
        journeys: List<TransitJourney>,
        nowSec: Int,
        maxPastSec: Int = DEFAULT_DEPARTED_CUTOFF_SEC,
        delayLookup: ((tripId: String, stopId: String) -> Int?)? = null,
        vehicles: List<LiveVehicle> = emptyList(),
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        val cutoffSec = nowSec - maxPastSec
        return journeys.filter { journey ->
            if (journey.isFutureDay) return@filter true
            val firstLeg = journey.transitLegs.firstOrNull()
                ?: return@filter (journey.transitDepartureTimeSec >= cutoffSec).also { kept ->
                    if (!kept) droppedOut?.add(toDroppedDiagnostic(journey, DropReason.DEPARTED))
                }
            val liveDelay = delayLookup?.invoke(firstLeg.tripId, firstLeg.boardingStop.stopId)
            val matchedVehicle = if (vehicles.isNotEmpty()) {
                DepartureStatusResolver.findVehicleForLeg(firstLeg, vehicles)
            } else {
                null
            }
            val resolved = DepartureStatusResolver.resolve(
                firstLeg = firstLeg,
                referenceNowSec = nowSec,
                liveDelaySec = liveDelay,
                matchedVehicle = matchedVehicle,
                isFutureDay = false
            )
            if (resolved.status !is DepartureStatus.Departed) {
                return@filter true
            }
            val kept = resolved.predictedDepartureSec >= cutoffSec
            if (!kept) {
                droppedOut?.add(toDroppedDiagnostic(journey, DropReason.DEPARTED))
            }
            kept
        }
    }

    /**
     * Ограничивает максимальное время ожидания на пересадке (45 мин днём, до 60 мин ночью),
     * чтобы движок не склеивал ночные рейсы с утренними.
     */
    fun filterExcessiveTransferWait(
        journeys: List<TransitJourney>,
        maxTransferWaitSec: Int
    ): List<TransitJourney> {
        return journeys.filter { journey ->
            val transit = journey.transitLegs
            if (transit.size < 2) return@filter true
            var ok = true
            for (i in 0 until transit.lastIndex) {
                val waitSec = transit[i + 1].startTimeSec - transit[i].endTimeSec
                if (waitSec > maxTransferWaitSec) {
                    ok = false
                    break
                }
            }
            ok
        }
    }

    /**
     * Проверяет, допустимо ли временное доминирование варианта `dominator` над `victim` с учётом пешего подхода:
     * - если `dominator` идёт не больше (в том же или меньшем Парето-бакете ходьбы) — доминирование валидно;
     * - если `dominator` требует заметно больше ходьбы (например, до дальней остановки +400 м),
     *   он может временно доминировать только если выигрыш в более позднем выходе из дома
     *   перекрывает взвешенный штраф за лишнюю ходьбу (`depGainSec >= extraWalkSec * INITIAL_WALK_WEIGHT`).
     */
    internal fun isWalkAcceptableForTemporalDominance(
        dominatorDepartureSec: Int,
        dominatorWalkSec: Int,
        victimDepartureSec: Int,
        victimWalkSec: Int
    ): Boolean {
        if (walkBucket(dominatorWalkSec) <= walkBucket(victimWalkSec)) return true
        val extraWalkSec = (dominatorWalkSec - victimWalkSec).coerceAtLeast(0)
        val depGainSec = (dominatorDepartureSec - victimDepartureSec).coerceAtLeast(0)
        return depGainSec >= (extraWalkSec * RoutingConfig.INITIAL_WALK_WEIGHT)
    }

    /**
     * Мягкое правило Парето для дублей прибытия:
     * если два маршрута прибывают в одну и ту же минуту (например, `17:50`), но используют
     * разные первые линии или цепочки пересадок (например, `182 → 703` в `16:32` против `11 → 17 → 703` в `16:46`),
     * при этом более ранний вариант не требует больше пересадок (`victimTransferCount <= dominatorTransferCount`)
     * и разница в общей длительности не превышает 15 минут ([RoutingConfig.SOFT_PARETO_SAME_ARRIVAL_MAX_DURATION_DIFF_SEC]),
     * оба варианта сохраняются в выдаче (меньше пересадок vs быстрее через трамваи).
     */
    internal fun shouldPreserveSameArrivalAlternative(
        dominatorDepartureSec: Int,
        dominatorArrivalSec: Int,
        dominatorTransferCount: Int,
        dominatorFirstRoute: String,
        dominatorLineChain: String,
        victimDepartureSec: Int,
        victimArrivalSec: Int,
        victimTransferCount: Int,
        victimFirstRoute: String,
        victimLineChain: String
    ): Boolean {
        if (Math.floorDiv(dominatorArrivalSec, 60) != Math.floorDiv(victimArrivalSec, 60)) return false
        if (victimTransferCount > dominatorTransferCount) return false
        val differentFirstRoute = victimFirstRoute.isNotEmpty() && dominatorFirstRoute.isNotEmpty() &&
            !victimFirstRoute.equals(dominatorFirstRoute, ignoreCase = true)
        val differentLineChain = victimLineChain.isNotEmpty() && dominatorLineChain.isNotEmpty() &&
            !victimLineChain.equals(dominatorLineChain, ignoreCase = true)
        if (!differentFirstRoute && !differentLineChain) return false
        val domDur = (dominatorArrivalSec - dominatorDepartureSec).coerceAtLeast(0)
        val vicDur = (victimArrivalSec - victimDepartureSec).coerceAtLeast(0)
        return abs(vicDur - domDur) <= RoutingConfig.SOFT_PARETO_SAME_ARRIVAL_MAX_DURATION_DIFF_SEC
    }

    /**
     * Строгая безусловная временная Парето-отсечка по готовому списку результатов:
     * 1. Если `B.departureTimeSec > A.departureTimeSec && B.arrivalTimeSec <= A.arrivalTimeSec`
     *    при сопоставимой ходьбе (или компенсирующем выигрыше времени выхода) —
     *    более ранний вариант `A` удаляется (`03:37 → 04:48` vs `04:07 → 04:48`),
     *    за исключением мягкого правила Парето для дублей прибытия с разными линиями/меньшим числом пересадок (≤ 15 мин).
     * 2. Если `B` выезжает не раньше, приезжает не позже и имеет меньше пересадок
     *    (`B.transferCount < A.transferCount`), вариант `A` с лишней промежуточной пересадкой
     *    (`703 → 14 → 178 → 907` vs `703 → 14 → 907`) безусловно удаляется.
     * 3. Если `A` и `B` приезжают на одном и том же финальном рейсе в то же время (`14:31`),
     *    но `B` делает меньше пересадок — всегда остаётся `B`.
     */
    fun pruneStrictTemporalDominance(
        journeys: List<TransitJourney>,
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        return journeys.filter { a ->
            val aFirstLeg = a.transitLegs.firstOrNull()
            val aFirstTrip = aFirstLeg?.tripId
            val aFirstRoute = aFirstLeg?.routeShortName.orEmpty()
            val aLineChain = lineChainSignature(a)
            val aLastTrip = a.transitLegs.lastOrNull()?.tripId
            var dominatorLine = ""
            val dominated = journeys.any { b ->
                if (b === a || b.id == a.id) return@any false
                // Защищаем сохранённый постобработкой прямой рейс («Bezpośrednio») от вытеснения пересадочным вариантом
                if (a.alternativeTag == JourneyAlternativeTag.DIRECT &&
                    a.transferCount == 0 &&
                    a.transitLegs.size == 1 &&
                    b.transferCount > 0
                ) {
                    return@any false
                }
                val bFirstLeg = b.transitLegs.firstOrNull()
                val bFirstRoute = bFirstLeg?.routeShortName.orEmpty()
                val bLineChain = lineChainSignature(b)
                val preserveSameArrivalAlt = shouldPreserveSameArrivalAlternative(
                    dominatorDepartureSec = b.departureTimeSec,
                    dominatorArrivalSec = b.arrivalTimeSec,
                    dominatorTransferCount = b.transferCount,
                    dominatorFirstRoute = bFirstRoute,
                    dominatorLineChain = bLineChain,
                    victimDepartureSec = a.departureTimeSec,
                    victimArrivalSec = a.arrivalTimeSec,
                    victimTransferCount = a.transferCount,
                    victimFirstRoute = aFirstRoute,
                    victimLineChain = aLineChain
                )
                if (!preserveSameArrivalAlt &&
                    b.departureTimeSec > a.departureTimeSec &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    isWalkAcceptableForTemporalDominance(
                        dominatorDepartureSec = b.departureTimeSec,
                        dominatorWalkSec = b.totalWalkSeconds,
                        victimDepartureSec = a.departureTimeSec,
                        victimWalkSec = a.totalWalkSeconds
                    )
                ) {
                    dominatorLine = bLineChain
                    return@any true
                }
                if (b.departureTimeSec >= a.departureTimeSec &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    b.transferCount < a.transferCount
                ) {
                    dominatorLine = bLineChain
                    return@any true
                }
                val bLastTrip = b.transitLegs.lastOrNull()?.tripId
                if (aLastTrip != null &&
                    aLastTrip == bLastTrip &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    b.transferCount < a.transferCount &&
                    (b.departureTimeSec >= a.departureTimeSec - 60 ||
                        (aFirstTrip != null && aFirstTrip == bFirstLeg?.tripId))
                ) {
                    dominatorLine = bLineChain
                    return@any true
                }
                false
            }
            if (dominated && droppedOut != null) {
                val detail = if (dominatorLine.isNotEmpty()) "by $dominatorLine" else ""
                droppedOut.add(toDroppedDiagnostic(a, DropReason.STRICT_DOMINANCE, detail))
            }
            !dominated
        }
    }

    /**
     * Строгая Парето-отсечка:
     * 1. Удаляет более ранние варианты с тем же или худшим прибытием (не теряя более короткий подход
     *    и сохраняя альтернативные линии/меньше пересадок при совпадении минуты прибытия в пределах 15 мин),
     *    а также цепочки с лишней промежуточной пересадкой при том же финальном рейсе / времени прибытия.
     * 2. Убирает строго доминируемые маршруты по `(departure, arrival, transfers, walk, score)`.
     */
    fun pruneStrictlyDominated(
        journeys: List<TransitJourney>,
        settings: TripSettings,
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        val kept = journeys.filter { candidate ->
            val candidateScore = score(candidate, settings)
            val candFirstLeg = candidate.transitLegs.firstOrNull()
            val candFirstTrip = candFirstLeg?.tripId
            val candFirstRoute = candFirstLeg?.routeShortName.orEmpty()
            val candLineChain = lineChainSignature(candidate)
            val candLastTrip = candidate.transitLegs.lastOrNull()?.tripId
            var dominatorLine = ""
            val isDominated = journeys.any { other ->
                if (other === candidate || other.id == candidate.id) return@any false
                val otherScore = score(other, settings)
                val otherFirstLeg = other.transitLegs.firstOrNull()
                val otherFirstRoute = otherFirstLeg?.routeShortName.orEmpty()
                val otherLineChain = lineChainSignature(other)
                val comparableWalk = walkBucket(other.totalWalkSeconds) <= walkBucket(candidate.totalWalkSeconds)
                val preserveSameArrivalAlt = shouldPreserveSameArrivalAlternative(
                    dominatorDepartureSec = other.departureTimeSec,
                    dominatorArrivalSec = other.arrivalTimeSec,
                    dominatorTransferCount = other.transferCount,
                    dominatorFirstRoute = otherFirstRoute,
                    dominatorLineChain = otherLineChain,
                    victimDepartureSec = candidate.departureTimeSec,
                    victimArrivalSec = candidate.arrivalTimeSec,
                    victimTransferCount = candidate.transferCount,
                    victimFirstRoute = candFirstRoute,
                    victimLineChain = candLineChain
                )

                // Строгое временное доминирование: выходит из дома позже, приезжает не позже и не заставляет идти неоправданно дальше
                if (!preserveSameArrivalAlt &&
                    other.departureTimeSec > candidate.departureTimeSec &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    isWalkAcceptableForTemporalDominance(
                        dominatorDepartureSec = other.departureTimeSec,
                        dominatorWalkSec = other.totalWalkSeconds,
                        victimDepartureSec = candidate.departureTimeSec,
                        victimWalkSec = candidate.totalWalkSeconds
                    ) &&
                    (comparableWalk || otherScore <= candidateScore)
                ) {
                    dominatorLine = otherLineChain
                    return@any true
                }

                // Меньше пересадок при таком же или более позднем выезде и таком же или более раннем прибытии
                if (other.departureTimeSec >= candidate.departureTimeSec &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    other.transferCount < candidate.transferCount
                ) {
                    dominatorLine = otherLineChain
                    return@any true
                }

                // Одинаковый финальный рейс и время прибытия, но меньше промежуточных пересадок (14 -> 907 vs 14 -> 178 -> 907)
                val otherLastTrip = other.transitLegs.lastOrNull()?.tripId
                if (candLastTrip != null &&
                    candLastTrip == otherLastTrip &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    other.transferCount < candidate.transferCount &&
                    (other.departureTimeSec >= candidate.departureTimeSec - 60 ||
                        (candFirstTrip != null && candFirstTrip == otherFirstLeg?.tripId))
                ) {
                    dominatorLine = otherLineChain
                    return@any true
                }

                // Более поздняя посадка на транспорт доминирует только если выход из дома также НЕ раньше
                // и пеший подход не хуже (иначе посадка на дальнюю следующую остановку ложно удалит ближнюю!).
                val leavesStrictlyLater = other.transitDepartureTimeSec > candidate.transitDepartureTimeSec &&
                    other.departureTimeSec >= candidate.departureTimeSec
                val arrivesEarlierOrSame = other.arrivalTimeSec <= candidate.arrivalTimeSec
                if (!preserveSameArrivalAlt && leavesStrictlyLater && arrivesEarlierOrSame && comparableWalk) {
                    val directExceptions = candidate.transferCount == 0 &&
                        other.transferCount > 0 &&
                        (other.transitDepartureTimeSec - candidate.transitDepartureTimeSec) <= DIRECT_ADVANTAGE_THRESHOLD_SEC &&
                        candidateScore < otherScore &&
                        other.departureTimeSec <= candidate.departureTimeSec
                    if (!directExceptions) {
                        dominatorLine = otherLineChain
                        return@any true
                    }
                }

                // Классическая многокритериальная Парето-отсечка
                val leavesLaterOrSame = other.departureTimeSec >= candidate.departureTimeSec &&
                    other.transitDepartureTimeSec >= candidate.transitDepartureTimeSec
                val strictlyBetterTime = other.departureTimeSec > candidate.departureTimeSec ||
                    other.transitDepartureTimeSec > candidate.transitDepartureTimeSec ||
                    other.arrivalTimeSec < candidate.arrivalTimeSec
                val notMoreTransfers = other.transferCount <= candidate.transferCount
                val paretoDominated = !preserveSameArrivalAlt && leavesLaterOrSame && arrivesEarlierOrSame && strictlyBetterTime &&
                    notMoreTransfers && comparableWalk && otherScore <= candidateScore
                if (paretoDominated) dominatorLine = otherLineChain
                paretoDominated
            }
            if (isDominated && droppedOut != null) {
                val detail = if (dominatorLine.isNotEmpty()) "by $dominatorLine" else ""
                droppedOut.add(toDroppedDiagnostic(candidate, DropReason.STRICT_DOMINANCE, detail))
            }
            !isDominated
        }
        return kept.ifEmpty { journeys }
    }

    /**
     * Дедупликация одинаковых цепочек линий (например, `10 → 5`):
     * если два варианта используют ту же последовательность линий, отправляются в одно и то же время
     * (±60 сек) и отличаются по времени прибытия менее чем на 3 минуты (< 180 сек) из-за выбора
     * соседней платформы, оставляет только один лучший вариант по `score`.
     */
    fun deduplicateLineChains(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys

        val sorted = journeys.sortedWith(
            compareBy<TransitJourney>(
                { score(it, settings) },
                { it.arrivalTimeSec },
                { it.totalWalkSeconds }
            ).then(deterministicTieBreaker)
        )
        val kept = ArrayList<TransitJourney>(sorted.size)
        for (candidate in sorted) {
            val chain = lineChainSignature(candidate)
            val isDuplicate = kept.any { existing ->
                lineChainSignature(existing) == chain &&
                    abs(existing.transitDepartureTimeSec - candidate.transitDepartureTimeSec) <= CHAIN_DEDUP_DEPARTURE_DIFF_SEC &&
                    abs(existing.arrivalTimeSec - candidate.arrivalTimeSec) < CHAIN_DEDUP_ARRIVAL_DIFF_SEC
            }
            if (!isDuplicate) {
                kept.add(candidate)
            }
        }
        return kept
    }

    /**
     * Ограничивает количество маршрутов с **одним и тем же конкретным рейсом первого транспорта**
     * (например, один и тот же автобус `701` в `04:05`): оставляет не более [maxPerFirstTrip] лучших
     * вариантов (при наличии обоих типов — 1 лучший чисто городской ZTM без поезда и 1 самый быстрый с поездом),
     * чтобы похожие хвосты (`PKM2 → 911` и `PKM2 → 6`) не забивали выдачу.
     */
    fun limitVariantsPerFirstTrip(
        journeys: List<TransitJourney>,
        settings: TripSettings,
        maxPerFirstTrip: Int = 2,
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        if (journeys.size <= 1 || maxPerFirstTrip <= 0) return journeys

        val groupedIndices = LinkedHashMap<String, MutableList<Int>>(journeys.size)
        for (idx in journeys.indices) {
            val j = journeys[idx]
            val firstLeg = j.transitLegs.firstOrNull()
            val key = if (firstLeg != null) {
                val dayPrefix = if (j.id.startsWith("d")) j.id.substringBefore('_') else "d0"
                "$dayPrefix|${firstLeg.tripId}"
            } else {
                "walk|${j.id}"
            }
            groupedIndices.getOrPut(key) { ArrayList(2) }.add(idx)
        }

        val keptIndexSet = HashSet<Int>(journeys.size)
        for (indices in groupedIndices.values) {
            if (indices.size <= maxPerFirstTrip) {
                keptIndexSet.addAll(indices)
                continue
            }
            val railIndices = ArrayList<Int>()
            val urbanIndices = ArrayList<Int>()
            for (idx in indices) {
                val hasRail = journeys[idx].transitLegs.any { ZtmTicketCalculator.isRailLeg(it) }
                if (hasRail) railIndices.add(idx) else urbanIndices.add(idx)
            }
            val byScore = compareBy<Int>(
                { score(journeys[it], settings) },
                { journeys[it].arrivalTimeSec },
                { journeys[it].transferCount },
                { journeys[it].totalWalkSeconds },
                { journeys[it].transitDepartureTimeSec },
                { journeys[it].transitLegs.firstOrNull()?.tripId.orEmpty() },
                { journeys[it].transitLegs.firstOrNull()?.routeShortName.orEmpty() },
                { journeys[it].id }
            )
            if (urbanIndices.isNotEmpty() && railIndices.isNotEmpty() && maxPerFirstTrip >= 2) {
                val bestUrban = urbanIndices.minWith(byScore)
                val bestRail = railIndices.minWith(
                    compareBy<Int>(
                        { journeys[it].arrivalTimeSec },
                        { score(journeys[it], settings) },
                        { journeys[it].transferCount },
                        { journeys[it].totalWalkSeconds },
                        { journeys[it].transitDepartureTimeSec },
                        { journeys[it].transitLegs.firstOrNull()?.tripId.orEmpty() },
                        { journeys[it].transitLegs.firstOrNull()?.routeShortName.orEmpty() },
                        { journeys[it].id }
                    )
                )
                keptIndexSet.add(bestUrban)
                keptIndexSet.add(bestRail)
                if (maxPerFirstTrip > 2) {
                    indices.asSequence()
                        .filter { it != bestUrban && it != bestRail }
                        .sortedWith(byScore)
                        .take(maxPerFirstTrip - 2)
                        .forEach { keptIndexSet.add(it) }
                }
            } else {
                indices.sortedWith(byScore)
                    .take(maxPerFirstTrip)
                    .forEach { keptIndexSet.add(it) }
            }
        }

        if (droppedOut != null) {
            for (idx in journeys.indices) {
                if (idx !in keptIndexSet) {
                    droppedOut.add(toDroppedDiagnostic(journeys[idx], DropReason.FIRST_TRIP_LIMIT))
                }
            }
        }
        return journeys.filterIndexed { idx, _ -> idx in keptIndexSet }
    }

    /**
     * Если вариант с пересадкой выигрывает у прямого маршрута менее 3 минут, но проигрывает по `score`,
     * отсеивает его или опускает ниже прямого рейса.
     */
    fun applyDirectRoutePreference(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        val directRoutes = journeys.filter { it.transferCount == 0 }
        if (directRoutes.isEmpty()) return journeys

        val filtered = ArrayList<TransitJourney>(journeys.size)
        val demoted = ArrayList<TransitJourney>()

        for (candidate in journeys) {
            if (candidate.transferCount == 0) {
                filtered.add(candidate)
                continue
            }
            val candScore = score(candidate, settings)
            val candAllTram = candidate.transitLegs.isNotEmpty() && candidate.transitLegs.all { it.isTram }
            val eclipsedByDirect = directRoutes.any { direct ->
                // Прямой рейс, ушедший РАНЬШЕ кандидата, не может вытеснять более поздний маршрут с пересадкой.
                if (direct.transitDepartureTimeSec < candidate.transitDepartureTimeSec) return@any false
                val directScore = score(direct, settings)
                val arrivalGainSec = direct.arrivalTimeSec - candidate.arrivalTimeSec
                val directIsBus = direct.transitLegs.isNotEmpty() && direct.transitLegs.all { !it.isTram && !it.isRail }
                val requiredGainSec = if (candidate.transferCount == 1 && candAllTram && directIsBus) {
                    60
                } else {
                    DIRECT_ADVANTAGE_THRESHOLD_SEC
                }
                val sameDepartureWindow = (direct.transitDepartureTimeSec - candidate.transitDepartureTimeSec) <= 10 * 60 ||
                    candidate.arrivalTimeSec >= direct.arrivalTimeSec - requiredGainSec
                sameDepartureWindow &&
                    arrivalGainSec < requiredGainSec &&
                    candScore > directScore
            }

            if (eclipsedByDirect) {
                val isDistinctModalAlt = candidate.alternativeTag == JourneyAlternativeTag.TRAM_ONLY ||
                    candidate.alternativeTag == JourneyAlternativeTag.BUS_ONLY
                if (isDistinctModalAlt) {
                    demoted.add(candidate)
                }
                // Иначе отсеиваем маргинальную пересадку, проигрывающую прямому рейсу
            } else {
                filtered.add(candidate)
            }
        }

        val orderedMain = filtered.sortedWith(
            compareBy<TransitJourney> { score(it, settings) }
                .then(deterministicTieBreaker)
        )
        return if (orderedMain.isNotEmpty()) {
            orderedMain + demoted.sortedWith(
                compareBy<TransitJourney> { score(it, settings) }
                    .then(deterministicTieBreaker)
            )
        } else {
            journeys.sortedWith(
                compareBy<TransitJourney> { score(it, settings) }
                    .then(deterministicTieBreaker)
            )
        }
    }

    /**
     * Дедупликация по уникальной цепочке рейсов (`tripId` каждого транзитного сегмента):
     * если несколько кандидатов используют один и тот же первый рейс и ту же цепочку пересадок
     * (например, посадка на дальнюю предыдущую остановку vs ближайшую к дому), оставляет строго
     * один вариант — с минимальным начальным пешим подходом (`initialWalkSec`), самым поздним
     * выходом из дома (`departureTimeSec`, с учётом живых задержек) и минимальной ходьбой.
     */
    fun deduplicateByTripChain(journeys: List<TransitJourney>): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        val bestByTripChain = LinkedHashMap<String, TransitJourney>(journeys.size)
        for (candidate in journeys) {
            val sig = tripChainSignature(candidate)
            val existing = bestByTripChain[sig]
            if (existing == null || isBetterSameTripChainCandidate(candidate, existing)) {
                bestByTripChain[sig] = candidate
            }
        }
        return bestByTripChain.values.toList()
    }

    /**
     * Постобработка сохранения беспересадочных маршрутов («Bezpośrednio») поверх результатов Парето
     * без изменения базового правила Парето-доминирования внутри цикла Range-RAPTOR:
     * 1. Находит лучший вариант с пересадками (`bestTransfer`).
     * 2. Проверяет лучший действительно беспересадочный кандидат (`bestDirect`: ровно 1 транспортный сегмент, 0 пересадок).
     * 3. Если `bestDirect` существует, не вошёл в основной Pareto-набор и проигрывает `bestTransfer`
     *    по времени прибытия не более [maxExtraArrivalSec] (20 мин) — добавляет его в выдачу
     *    с пометкой [JourneyAlternativeTag.DIRECT] без дублирования уже существующих карточек.
     */
    fun preserveDirectAlternativePostProcess(
        paretoResults: List<TransitJourney>,
        bestDirectCandidate: TransitJourney?,
        limit: Int,
        maxExtraArrivalSec: Int = RoutingConfig.DIRECT_ALTERNATIVE_MAX_EXTRA_ARRIVAL_SEC
    ): List<TransitJourney> {
        if (bestDirectCandidate == null) return paretoResults
        val isTrulyDirect = bestDirectCandidate.transferCount == 0 && bestDirectCandidate.transitLegs.size == 1
        if (!isTrulyDirect) return paretoResults

        val bestTransfer = paretoResults
            .filter { it.transferCount > 0 }
            .minByOrNull { it.arrivalTimeSec }

        val directTripId = bestDirectCandidate.transitLegs.first().tripId
        val directChainSig = tripChainSignature(bestDirectCandidate)
        val existingIdx = paretoResults.indexOfFirst { j ->
            j.id == bestDirectCandidate.id ||
                tripChainSignature(j) == directChainSig ||
                (j.transferCount == 0 && j.transitLegs.size == 1 && j.transitLegs.first().tripId == directTripId)
        }
        if (existingIdx >= 0) {
            val existing = paretoResults[existingIdx]
            if (existing.alternativeTag == JourneyAlternativeTag.DIRECT) {
                return paretoResults
            }
            val updated = paretoResults.toMutableList()
            updated[existingIdx] = existing.copy(alternativeTag = JourneyAlternativeTag.DIRECT)
            return updated
        }

        // Если уже есть другой прямой рейс, который не хуже кандидата — не навязываем лишний, если только нет пересадочного лидера
        if (bestTransfer == null) {
            return paretoResults
        }
        if (bestDirectCandidate.arrivalTimeSec > bestTransfer.arrivalTimeSec + maxExtraArrivalSec) {
            return paretoResults
        }

        val taggedDirect = bestDirectCandidate.copy(alternativeTag = JourneyAlternativeTag.DIRECT)
        val out = paretoResults.toMutableList()
        if (out.size >= limit && limit > 1) {
            val dropIdx = out.indexOfLast { it.id != bestTransfer.id && it.transferCount > 0 }
                .takeIf { it >= 0 } ?: (out.lastIndex)
            if (out[dropIdx].id != bestTransfer.id) {
                out.removeAt(dropIdx)
            }
        }
        out.add(taggedDirect)
        return out
    }

    /**
     * Сравнивает два маршрута с одинаковой цепочкой рейсов (`tripId`):
     * приоритет 1 — минимальный начальный пеший подход (`initialWalkSec`),
     * приоритет 2 — более поздний выход из дома (`departureTimeSec`),
     * приоритет 3 — лучшая взвешенная оценка прибытия с учётом штрафа за финальную ходьбу (`FINAL_WALK_WEIGHT`),
     * приоритет 4 — более раннее прибытие (`arrivalTimeSec`) и меньшая пешая дистанция (`totalWalkMeters`).
     */
    fun isBetterSameTripChainCandidate(
        candidate: TransitJourney,
        existing: TransitJourney
    ): Boolean {
        val candInitWalk = initialWalkSec(candidate)
        val existInitWalk = initialWalkSec(existing)
        if (candInitWalk != existInitWalk) return candInitWalk < existInitWalk
        val candInitDist = initialWalkMeters(candidate)
        val existInitDist = initialWalkMeters(existing)
        if (candInitDist != existInitDist) return candInitDist < existInitDist
        if (candidate.departureTimeSec != existing.departureTimeSec) {
            return candidate.departureTimeSec > existing.departureTimeSec
        }
        val extraWeight = (RoutingConfig.FINAL_WALK_WEIGHT - 1.0).coerceAtLeast(0.0)
        val candEffArr = candidate.arrivalTimeSec +
            (finalWalkSec(candidate) * extraWeight).toInt() +
            computeOvershootEgressPenaltySec(candidate)
        val existEffArr = existing.arrivalTimeSec +
            (finalWalkSec(existing) * extraWeight).toInt() +
            computeOvershootEgressPenaltySec(existing)
        if (candEffArr != existEffArr) {
            return candEffArr < existEffArr
        }
        if (candidate.arrivalTimeSec != existing.arrivalTimeSec) {
            return candidate.arrivalTimeSec < existing.arrivalTimeSec
        }
        if (candidate.totalWalkSeconds != existing.totalWalkSeconds) {
            return candidate.totalWalkSeconds < existing.totalWalkSeconds
        }
        if (candidate.totalWalkMeters != existing.totalWalkMeters) {
            return candidate.totalWalkMeters < existing.totalWalkMeters
        }
        val candFirstLeg = candidate.transitLegs.firstOrNull()
        val existFirstLeg = existing.transitLegs.firstOrNull()
        val candTrip = candFirstLeg?.tripId.orEmpty()
        val existTrip = existFirstLeg?.tripId.orEmpty()
        if (candTrip != existTrip) return candTrip < existTrip
        val candRoute = candFirstLeg?.routeShortName.orEmpty()
        val existRoute = existFirstLeg?.routeShortName.orEmpty()
        if (candRoute != existRoute) return candRoute < existRoute
        return candidate.id < existing.id
    }

    fun initialWalkSec(journey: TransitJourney): Int {
        val firstLeg = journey.legs.firstOrNull() as? JourneyLeg.WalkLeg ?: return 0
        return firstLeg.durationSec.coerceAtLeast(0)
    }

    fun initialWalkMeters(journey: TransitJourney): Int {
        val firstLeg = journey.legs.firstOrNull() as? JourneyLeg.WalkLeg ?: return 0
        return firstLeg.distanceMeters.coerceAtLeast(0)
    }

    fun finalWalkSec(journey: TransitJourney): Int {
        if (journey.legs.size < 2) return 0
        val lastLeg = journey.legs.lastOrNull() as? JourneyLeg.WalkLeg ?: return 0
        return lastLeg.durationSec.coerceAtLeast(0)
    }

    /**
     * Жёсткое правило выбора ближней остановки для одного и того же рейса (`firstLeg.tripId`):
     * если вариант А садится на ближнюю остановку (`walkTime` / `walkMeters` меньше) и пользователь
     * успевает на этот рейс (`walkArrivalTime <= departureTime`), а вариант Б заставляет идти пешком
     * дальше до более ранней или более поздней остановки того же `tripId` — вариант Б удаляется безусловно.
     * Исключение: вариант с более дальней остановкой сохраняется только если на ближнюю остановку
     * пользователь не успевает (`marginSeconds < 0` или ближний вариант отсутствует).
     */
    fun pruneWalkAheadSameTrip(
        journeys: List<TransitJourney>,
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        return journeys.filter { candidate ->
            val candFirst = candidate.transitLegs.firstOrNull() ?: return@filter true
            val candWalkSec = initialWalkSec(candidate)
            val candWalkMeters = initialWalkMeters(candidate)
            val eclipsedByCloserStop = journeys.any { other ->
                if (other === candidate || other.id == candidate.id) return@any false
                val otherFirst = other.transitLegs.firstOrNull() ?: return@any false
                if (otherFirst.tripId != candFirst.tripId) return@any false
                val otherCatchable = other.catchability?.let { it.marginSeconds >= 0 } ?: true
                if (!otherCatchable) return@any false
                initialWalkSec(other) < candWalkSec ||
                    (initialWalkSec(other) == candWalkSec && initialWalkMeters(other) < candWalkMeters)
            }
            if (eclipsedByCloserStop) {
                droppedOut?.add(toDroppedDiagnostic(candidate, DropReason.WALK_AHEAD_SAME_TRIP))
            }
            !eclipsedByCloserStop
        }.ifEmpty { journeys }
    }

    /**
     * В дневном окне (`05:00–22:00`), если в радиусе 500 м найдено >= 2 вариантов с 0–1 пересадкой,
     * отсекает варианты с подходом >= 15 минут ТОЛЬКО при сравнении с ближними маршрутами,
     * прибывающими в пункт назначения внутри одного 25-минутного окна (`LONG_WALK_COMPARISON_WINDOW_SEC`).
     * В свободных окнах между рейсами ближней остановки альтернативы с соседних остановок обязательно сохраняются.
     */
    fun filterLongWalkWhenNearbyAvailable(
        journeys: List<TransitJourney>,
        isNightWindow: Boolean,
        settings: TripSettings = TripSettings(),
        droppedOut: MutableList<DroppedRouteDiagnostic>? = null
    ): List<TransitJourney> {
        if (isNightWindow || journeys.size <= 2) return journeys
        val nearbyFast = journeys.filter { j ->
            initialWalkMeters(j) <= RoutingConfig.NEARBY_FAST_STOP_RADIUS_METERS && j.transferCount <= 1
        }
        if (nearbyFast.size < 2) return journeys
        return journeys.filter { j ->
            val initWalkSec = initialWalkSec(j)
            val keep = if (initWalkSec < RoutingConfig.LONG_WALK_SUPPRESS_THRESHOLD_SEC) {
                true
            } else {
                val nearbyInWindow = nearbyFast.filter { n ->
                    n.departureTimeSec >= j.departureTimeSec - 5 * 60 &&
                        abs(n.arrivalTimeSec - j.arrivalTimeSec) <= RoutingConfig.LONG_WALK_COMPARISON_WINDOW_SEC
                }
                if (nearbyInWindow.isEmpty()) {
                    true
                } else {
                    val bestWindowNearbyArrivalSec = nearbyInWindow.minOf { it.arrivalTimeSec }
                    val savesEnoughTime = j.arrivalTimeSec < bestWindowNearbyArrivalSec - RoutingConfig.LONG_WALK_MIN_ARRIVAL_GAIN_SEC
                    val beatsByGeneralizedCost = score(j, settings) < nearbyInWindow.minOf { score(it, settings) }
                    val avoidsTransfer = settings.routePreference == RoutePreference.FEWER_TRANSFERS &&
                        nearbyInWindow.all { it.transferCount > j.transferCount }
                    avoidsTransfer || savesEnoughTime || beatsByGeneralizedCost
                }
            }
            if (!keep) {
                droppedOut?.add(toDroppedDiagnostic(j, DropReason.LONG_WALK_FILTER))
            }
            keep
        }.ifEmpty { journeys }
    }

    /**
     * Определяет, должен ли 2-пересадочный маршрут сохраняться вопреки скрытию при наличии 0–1 пересадочных:
     * никогда не скрываем, если он прибывает раньше, прибывает не позже (+2 мин) при выезде >= 6 мин позже,
     * либо короче по чистому времени в пути минимум на 8 мин.
     */
    fun shouldPreserveTwoTransferRoute(
        candidate: TransitJourney,
        simpleRoutes: List<TransitJourney>
    ): Boolean {
        if (simpleRoutes.isEmpty()) return true
        val bestSimpleArrival = simpleRoutes.minOf { it.arrivalTimeSec }
        if (candidate.arrivalTimeSec <= bestSimpleArrival - RoutingConfig.FASTEST_TWO_TRANSFER_MIN_SAVING_SEC) {
            return true
        }

        val candidateDurationSec = (candidate.arrivalTimeSec - candidate.departureTimeSec).coerceAtLeast(0)
        val bestSimpleDurationSec = simpleRoutes.minOf { (it.arrivalTimeSec - it.departureTimeSec).coerceAtLeast(0) }
        if (candidateDurationSec <= bestSimpleDurationSec - RoutingConfig.FASTEST_TWO_TRANSFER_MIN_SAVING_SEC) {
            return true
        }

        return simpleRoutes.any { simple ->
            candidate.arrivalTimeSec <= simple.arrivalTimeSec + 120 &&
                candidate.departureTimeSec >= simple.departureTimeSec + 6 * 60
        }
    }

    fun toDroppedDiagnostic(
        journey: TransitJourney,
        reason: DropReason,
        detail: String = ""
    ): DroppedRouteDiagnostic {
        val lines = lineChainSignature(journey).ifBlank { "WALK" }
        return DroppedRouteDiagnostic(
            lines = lines,
            departureSec = journey.departureTimeSec,
            arrivalSec = journey.arrivalTimeSec,
            transferCount = journey.transferCount,
            totalWalkSec = journey.totalWalkSeconds,
            reason = reason,
            detail = detail
        )
    }

    fun tripChainSignature(journey: TransitJourney): String =
        journey.transitLegs.joinToString("|") { it.tripId }

    fun lineChainSignature(journey: TransitJourney): String =
        journey.transitLegs.joinToString("->") { it.routeShortName.trim().uppercase() }
}
