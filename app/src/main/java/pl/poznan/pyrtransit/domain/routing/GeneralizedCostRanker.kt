package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import kotlin.math.abs

/**
 * Ранжировщик и фильтр выдачи маршрутов на базе модели **Generalized Cost**:
 *
 * `score = totalDurationMinutes + (walkMultiplier - 1.0) * walkMinutes + transferPenaltyMinutes * transferCount`
 *
 * Режимы оптимизации:
 * - **BEST (Оптимальный):** `walkMultiplier = 1.8`, `transferPenaltyMinutes = 5.0`
 * - **CONVENIENT (Удобный):** `walkMultiplier = 2.2`, `transferPenaltyMinutes = 10.0`
 * - **FASTEST (Быстрый):** `walkMultiplier = 1.2`, `transferPenaltyMinutes = 2.0`
 */
object GeneralizedCostRanker {

    const val DEFAULT_DEPARTED_CUTOFF_SEC = 5 * 60
    const val DAY_MAX_TRANSFER_WAIT_SEC = 45 * 60
    const val NIGHT_MAX_TRANSFER_WAIT_SEC = 60 * 60
    private const val DIRECT_ADVANTAGE_THRESHOLD_SEC = 3 * 60
    private const val CHAIN_DEDUP_ARRIVAL_DIFF_SEC = 3 * 60
    private const val CHAIN_DEDUP_DEPARTURE_DIFF_SEC = 60

    data class CostCoefficients(
        val walkMultiplier: Double,
        val transferPenaltyMinutes: Double
    )

    fun coefficientsFor(preference: RoutePreference): CostCoefficients = when (preference) {
        RoutePreference.BEST -> CostCoefficients(walkMultiplier = 1.8, transferPenaltyMinutes = 5.0)
        RoutePreference.CONVENIENT -> CostCoefficients(walkMultiplier = 2.2, transferPenaltyMinutes = 10.0)
        RoutePreference.FASTEST -> CostCoefficients(walkMultiplier = 1.2, transferPenaltyMinutes = 2.0)
    }

    /**
     * Базовая формула обобщённой стоимости (в минутах):
     * `totalDurationMinutes + (walkMultiplier - 1.0) * walkMinutes + transferPenaltyMinutes * transferCount`
     */
    fun computeGeneralizedCost(
        journey: TransitJourney,
        preference: RoutePreference
    ): Double {
        val coeff = coefficientsFor(preference)
        val totalDurationMinutes = (journey.arrivalTimeSec - journey.departureTimeSec).coerceAtLeast(0) / 60.0
        val walkMinutes = journey.legs.filterIsInstance<JourneyLeg.WalkLeg>().sumOf { it.durationSec } / 60.0
        return totalDurationMinutes +
            (coeff.walkMultiplier - 1.0) * walkMinutes +
            coeff.transferPenaltyMinutes * journey.transferCount
    }

    /**
     * Полная оценка с учётом дополнительных пользовательских фильтров
     * (`avoidTransfers`, `preferredLines`) и микро-подскоков.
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
        return base
    }

    /**
     * Скрывает уже ушедшие рейсы в режиме «Сейчас» (по умолчанию всё, что отправилось > 5 минут назад).
     */
    fun filterDepartedInNowMode(
        journeys: List<TransitJourney>,
        nowSec: Int,
        maxPastSec: Int = DEFAULT_DEPARTED_CUTOFF_SEC
    ): List<TransitJourney> {
        val cutoffSec = nowSec - maxPastSec
        return journeys.filter { it.transitDepartureTimeSec >= cutoffSec }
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
     * Строгая Парето-отсечка:
     * 1. Если два маршрута прибывают в одно и то же время (или второй раньше), а первый выезжает раньше
     *    (например, `01:38 → 04:48` и `04:07 → 04:48`), более ранний вариант удаляется
     *    (исключение: прямой рейс без пересадок в пределах 3 мин и с лучшим score).
     * 2. Убираются строго доминируемые маршруты по `(departure, arrival, transfers, walk, score)`.
     */
    fun pruneStrictlyDominated(
        journeys: List<TransitJourney>,
        settings: TripSettings
    ): List<TransitJourney> {
        if (journeys.size <= 1) return journeys
        return journeys.filter { candidate ->
            val candidateScore = score(candidate, settings)
            val isDominated = journeys.any { other ->
                if (other === candidate || other.id == candidate.id) return@any false
                val otherScore = score(other, settings)

                // Строгое временное доминирование: выезжает позже, а приезжает не позже
                // (пример: 01:38 -> 04:48 проигрывает 04:07 -> 04:48)
                val leavesStrictlyLater = other.transitDepartureTimeSec > candidate.transitDepartureTimeSec
                val arrivesEarlierOrSame = other.arrivalTimeSec <= candidate.arrivalTimeSec
                if (leavesStrictlyLater && arrivesEarlierOrSame) {
                    val directExceptions = candidate.transferCount == 0 &&
                        other.transferCount > 0 &&
                        (other.transitDepartureTimeSec - candidate.transitDepartureTimeSec) <= DIRECT_ADVANTAGE_THRESHOLD_SEC &&
                        candidateScore < otherScore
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

    fun lineChainSignature(journey: TransitJourney): String =
        journey.transitLegs.joinToString("->") { it.routeShortName.trim().uppercase() }
}
