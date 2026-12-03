package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.realtime.DepartureStatus
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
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

    fun coefficientsFor(preference: RoutePreference): CostCoefficients = when (preference) {
        RoutePreference.BEST -> CostCoefficients(
            walkMultiplier = RoutingConfig.INITIAL_WALK_WEIGHT,
            transferPenaltyMinutes = RoutingConfig.TRANSFER_BASE_PENALTY_SEC / 60.0
        )
        RoutePreference.CONVENIENT -> CostCoefficients(
            walkMultiplier = RoutingConfig.WALK_WEIGHT_CONVENIENT,
            transferPenaltyMinutes = RoutingConfig.TRANSFER_PENALTY_CONVENIENT_SEC / 60.0
        )
        RoutePreference.FASTEST -> CostCoefficients(
            walkMultiplier = RoutingConfig.WALK_WEIGHT_FASTEST,
            transferPenaltyMinutes = RoutingConfig.TRANSFER_PENALTY_FASTEST_SEC / 60.0
        )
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
        return weightedTime + coeff.transferPenaltyMinutes * journey.transferCount
    }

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
        vehicles: List<LiveVehicle> = emptyList()
    ): List<TransitJourney> {
        val cutoffSec = nowSec - maxPastSec
        return journeys.filter { journey ->
            if (journey.isFutureDay) return@filter true
            val firstLeg = journey.transitLegs.firstOrNull()
                ?: return@filter journey.transitDepartureTimeSec >= cutoffSec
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
            resolved.predictedDepartureSec >= cutoffSec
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
     * Строгая безусловная временная Парето-отсечка по готовому списку результатов:
     * 1. Если `B.departureTimeSec > A.departureTimeSec && B.arrivalTimeSec <= A.arrivalTimeSec` —
     *    более ранний вариант `A` безусловно удаляется (`03:37 → 04:48` vs `04:07 → 04:48`).
     * 2. Если `B` выезжает не раньше, приезжает не позже и имеет меньше пересадок
     *    (`B.transferCount < A.transferCount`), вариант `A` с лишней промежуточной пересадкой
     *    (`703 → 14 → 178 → 907` vs `703 → 14 → 907`) безусловно удаляется.
     * 3. Если `A` и `B` приезжают на одном и том же финальном рейсе в то же время (`14:31`),
     *    но `B` делает меньше пересадок — всегда остаётся `B`.
     */
    fun pruneStrictTemporalDominance(journeys: List<TransitJourney>): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        return journeys.filter { a ->
            val aFirstTrip = a.transitLegs.firstOrNull()?.tripId
            val aLastTrip = a.transitLegs.lastOrNull()?.tripId
            val dominated = journeys.any { b ->
                if (b === a || b.id == a.id) return@any false
                if (b.departureTimeSec > a.departureTimeSec && b.arrivalTimeSec <= a.arrivalTimeSec) {
                    return@any true
                }
                if (b.departureTimeSec >= a.departureTimeSec &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    b.transferCount < a.transferCount
                ) {
                    return@any true
                }
                val bLastTrip = b.transitLegs.lastOrNull()?.tripId
                if (aLastTrip != null &&
                    aLastTrip == bLastTrip &&
                    b.arrivalTimeSec <= a.arrivalTimeSec &&
                    b.transferCount < a.transferCount &&
                    (b.departureTimeSec >= a.departureTimeSec - 60 ||
                        (aFirstTrip != null && aFirstTrip == b.transitLegs.firstOrNull()?.tripId))
                ) {
                    return@any true
                }
                false
            }
            !dominated
        }
    }

    /**
     * Строгая Парето-отсечка:
     * 1. Безусловно удаляет более ранние варианты с тем же или худшим прибытием, а также цепочки
     *    с лишней промежуточной пересадкой при том же финальном рейсе / времени прибытия.
     * 2. Убирает строго доминируемые маршруты по `(departure, arrival, transfers, walk, score)`.
     */
    fun pruneStrictlyDominated(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        return journeys.filter { candidate ->
            val candidateScore = score(candidate, settings)
            val candFirstTrip = candidate.transitLegs.firstOrNull()?.tripId
            val candLastTrip = candidate.transitLegs.lastOrNull()?.tripId
            val isDominated = journeys.any { other ->
                if (other === candidate || other.id == candidate.id) return@any false
                val otherScore = score(other, settings)

                // Безусловное строгое временное доминирование: выезжает позже, а приезжает не позже
                if (other.departureTimeSec > candidate.departureTimeSec &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec
                ) {
                    return@any true
                }

                // Меньше пересадок при таком же или более позднем выезде и таком же или более раннем прибытии
                if (other.departureTimeSec >= candidate.departureTimeSec &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    other.transferCount < candidate.transferCount
                ) {
                    return@any true
                }

                // Одинаковый финальный рейс и время прибытия, но меньше промежуточных пересадок (14 -> 907 vs 14 -> 178 -> 907)
                val otherLastTrip = other.transitLegs.lastOrNull()?.tripId
                if (candLastTrip != null &&
                    candLastTrip == otherLastTrip &&
                    other.arrivalTimeSec <= candidate.arrivalTimeSec &&
                    other.transferCount < candidate.transferCount &&
                    (other.departureTimeSec >= candidate.departureTimeSec - 60 ||
                        (candFirstTrip != null && candFirstTrip == other.transitLegs.firstOrNull()?.tripId))
                ) {
                    return@any true
                }

                val leavesStrictlyLater = other.transitDepartureTimeSec > candidate.transitDepartureTimeSec
                val arrivesEarlierOrSame = other.arrivalTimeSec <= candidate.arrivalTimeSec
                if (leavesStrictlyLater && arrivesEarlierOrSame) {
                    val directExceptions = candidate.transferCount == 0 &&
                        other.transferCount > 0 &&
                        (other.transitDepartureTimeSec - candidate.transitDepartureTimeSec) <= DIRECT_ADVANTAGE_THRESHOLD_SEC &&
                        candidateScore < otherScore &&
                        other.departureTimeSec <= candidate.departureTimeSec
                    if (!directExceptions) return@any true
                }

                // Классическая многокритериальная Парето-отсечка
                val leavesLaterOrSame = other.transitDepartureTimeSec >= candidate.transitDepartureTimeSec
                val strictlyBetterTime = other.transitDepartureTimeSec > candidate.transitDepartureTimeSec ||
                    other.arrivalTimeSec < candidate.arrivalTimeSec
                val notMoreTransfers = other.transferCount <= candidate.transferCount
                val comparableWalk = other.totalWalkMeters <= candidate.totalWalkMeters + 150
                leavesLaterOrSame && arrivesEarlierOrSame && strictlyBetterTime &&
                    notMoreTransfers && comparableWalk && otherScore <= candidateScore
            }
            !isDominated
        }.ifEmpty { journeys }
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
                { it.totalWalkMeters }
            )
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
        maxPerFirstTrip: Int = 2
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
                { journeys[it].totalWalkMeters }
            )
            if (urbanIndices.isNotEmpty() && railIndices.isNotEmpty() && maxPerFirstTrip >= 2) {
                val bestUrban = urbanIndices.minWith(byScore)
                val bestRail = railIndices.minWith(
                    compareBy<Int>(
                        { journeys[it].arrivalTimeSec },
                        { score(journeys[it], settings) },
                        { journeys[it].transferCount },
                        { journeys[it].totalWalkMeters }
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
            val eclipsedByDirect = directRoutes.any { direct ->
                val directScore = score(direct, settings)
                val arrivalGainSec = direct.arrivalTimeSec - candidate.arrivalTimeSec
                val sameDepartureWindow = abs(candidate.transitDepartureTimeSec - direct.transitDepartureTimeSec) <= 10 * 60 ||
                    (candidate.transitDepartureTimeSec <= direct.transitDepartureTimeSec &&
                        candidate.arrivalTimeSec >= direct.arrivalTimeSec - DIRECT_ADVANTAGE_THRESHOLD_SEC)
                sameDepartureWindow &&
                    arrivalGainSec < DIRECT_ADVANTAGE_THRESHOLD_SEC &&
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
            compareBy<TransitJourney>(
                { score(it, settings) },
                { it.transitDepartureTimeSec },
                { it.arrivalTimeSec }
            )
        )
        return if (orderedMain.isNotEmpty()) {
            orderedMain + demoted.sortedBy { score(it, settings) }
        } else {
            journeys.sortedBy { score(it, settings) }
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
        if (candidate.departureTimeSec != existing.departureTimeSec) {
            return candidate.departureTimeSec > existing.departureTimeSec
        }
        val extraWeight = (RoutingConfig.FINAL_WALK_WEIGHT - 1.0).coerceAtLeast(0.0)
        val candEffArr = candidate.arrivalTimeSec + (finalWalkSec(candidate) * extraWeight).toInt()
        val existEffArr = existing.arrivalTimeSec + (finalWalkSec(existing) * extraWeight).toInt()
        if (candEffArr != existEffArr) {
            return candEffArr < existEffArr
        }
        if (candidate.arrivalTimeSec != existing.arrivalTimeSec) {
            return candidate.arrivalTimeSec < existing.arrivalTimeSec
        }
        return candidate.totalWalkMeters < existing.totalWalkMeters
    }

    fun initialWalkSec(journey: TransitJourney): Int {
        val firstLeg = journey.legs.firstOrNull() as? JourneyLeg.WalkLeg ?: return 0
        return firstLeg.durationSec.coerceAtLeast(0)
    }

    fun finalWalkSec(journey: TransitJourney): Int {
        if (journey.legs.size < 2) return 0
        val lastLeg = journey.legs.lastOrNull() as? JourneyLeg.WalkLeg ?: return 0
        return lastLeg.durationSec.coerceAtLeast(0)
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

    fun tripChainSignature(journey: TransitJourney): String =
        journey.transitLegs.joinToString("|") { it.tripId }

    fun lineChainSignature(journey: TransitJourney): String =
        journey.transitLegs.joinToString("->") { it.routeShortName.trim().uppercase() }
}
