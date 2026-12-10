package pl.poznan.pyrtransit.domain.navigation

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.RaptorSchedule
import pl.poznan.pyrtransit.domain.routing.RealTimeTransferValidator
import java.util.Locale

data class DisruptionCheckResult(
    val reason: RerouteTriggerReason,
    val isCritical: Boolean,
    val affectedRouteShortName: String? = null,
    val delayMinutes: Int = 0,
    val connectingRouteShortName: String? = null,
    val transferStopName: String? = null
)

/**
 * Детектор срыва стыковок, раннего перехвата рейса и живого перестроения маршрута через Range-RAPTOR.
 */
class LiveRerouteEngine(
    private val raptorEngine: RaptorEngine
) {
    /**
     * Непрерывно проверяет валидность дальнейших пересадок во время `WAITING_AT_STOP` и `ON_BOARD`
     * по актуальным `trip_updates.pb` ([delayLookup]) и `vehicle_positions.pb` ([vehicles]).
     */
    fun detectDisruption(
        state: NavigationState,
        vehicles: List<LiveVehicle>,
        delayLookup: (tripId: String, stopId: String?) -> Int?,
        tripSettings: TripSettings,
        scoutAnalyzer: ScoutCorridorAnalyzer? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): DisruptionCheckResult? {
        val journey = state.journey ?: return null
        if (state.phase != TripPhase.WAITING_AT_STOP && state.phase != TripPhase.ON_BOARD) {
            return null
        }

        val transitLegs = journey.transitLegs
        if (transitLegs.isEmpty()) return null

        // Триггер 0: досрочный выход из салона (> 70 м от борта в течение > 10 с)
        if (state.phase == TripPhase.ON_BOARD && state.earlyExitDetected) {
            val leg = transitLegs.getOrNull(state.currentTransitLegIndex)
            return DisruptionCheckResult(
                reason = RerouteTriggerReason.EARLY_EXIT_DETECTED,
                isCritical = true,
                affectedRouteShortName = leg?.routeShortName,
                transferStopName = leg?.stops?.getOrNull(state.currentStopIndex)?.stopName
            )
        }

        // Проверяем предстоящие стыковки ТОЛЬКО если есть минимум 2 сегмента и текущий не последний
        if (transitLegs.size >= 2 && state.currentTransitLegIndex < transitLegs.lastIndex) {
            for (i in state.currentTransitLegIndex until transitLegs.lastIndex) {
                val prevLeg = transitLegs[i]
                val nextLeg = transitLegs[i + 1]
                val walkBetween = findWalkBetween(journey, i)

                // Триггер 1: ETA_1 + min_transfer_buffer > ETD_2
                val arrDelay1 = delayLookup(prevLeg.tripId, prevLeg.alightingStop.stopId) ?: prevLeg.delaySeconds
                val depDelay2 = delayLookup(nextLeg.tripId, nextLeg.boardingStop.stopId) ?: nextLeg.delaySeconds
                val eta1 = prevLeg.alightingStop.scheduledTimeSec + arrDelay1
                val etd2 = nextLeg.boardingStop.scheduledTimeSec + depDelay2
                val minTransferSec = RealTimeTransferValidator.computeRequiredTransferSec(
                    fromLeg = prevLeg,
                    walkLeg = walkBetween,
                    toLeg = nextLeg,
                    tripSettings = tripSettings
                )
                if (eta1 + minTransferSec > etd2) {
                    return DisruptionCheckResult(
                        reason = RerouteTriggerReason.TRANSFER_MISSED_BY_DELAY,
                        isCritical = true,
                        affectedRouteShortName = prevLeg.routeShortName,
                        delayMinutes = ((arrDelay1 + 30) / 60).coerceAtLeast(0),
                        connectingRouteShortName = nextLeg.routeShortName,
                        transferStopName = prevLeg.alightingStop.stopName
                    )
                }

                // Триггер 1b («Эффект разведчика»): замедление / рост задержек у попутных бортов впереди за 5–10 мин
                if (i == state.currentTransitLegIndex && state.phase == TripPhase.ON_BOARD && scoutAnalyzer != null) {
                    val scoutPred = scoutAnalyzer.predictExtraDelayForLeg(
                        leg = prevLeg,
                        currentStopIndex = state.currentStopIndex,
                        currentTripDelaySec = arrDelay1,
                        nowMillis = nowMillis
                    )
                    if (scoutPred != null && eta1 + scoutPred.extraDelaySec + minTransferSec > etd2) {
                        return DisruptionCheckResult(
                            reason = RerouteTriggerReason.SCOUT_CORRIDOR_CONGESTION,
                            isCritical = true,
                            affectedRouteShortName = prevLeg.routeShortName,
                            delayMinutes = ((arrDelay1 + scoutPred.extraDelaySec + 30) / 60).coerceAtLeast(1),
                            connectingRouteShortName = nextLeg.routeShortName,
                            transferStopName = scoutPred.congestedStopName ?: prevLeg.alightingStop.stopName
                        )
                    }
                }

                // Триггер 2: по vehicle_positions.pb стыковочный транспорт уже прошёл платформу пересадки,
                // пока пользователь ещё не прибыл на узел
                val connectingVehicle = DepartureStatusResolver.findVehicleForLeg(nextLeg, vehicles)
                if (connectingVehicle != null && hasVehiclePassedBoardingPlatform(nextLeg, connectingVehicle)) {
                    return DisruptionCheckResult(
                        reason = RerouteTriggerReason.CONNECTING_VEHICLE_PASSED,
                        isCritical = true,
                        affectedRouteShortName = prevLeg.routeShortName,
                        delayMinutes = ((arrDelay1 + 30) / 60).coerceAtLeast(0),
                        connectingRouteShortName = nextLeg.routeShortName,
                        transferStopName = prevLeg.alightingStop.stopName
                    )
                }
            }
        }

        // Триггер 3: текущий транспорт задерживается на остановке посадки (>= 3 мин)
        if (state.phase == TripPhase.WAITING_AT_STOP) {
            val currentLeg = transitLegs.getOrNull(state.currentTransitLegIndex)
            if (currentLeg != null) {
                val delay = delayLookup(currentLeg.tripId, currentLeg.boardingStop.stopId) ?: currentLeg.delaySeconds
                if (delay >= DELAY_ALTERNATIVE_TRIGGER_SEC) {
                    return DisruptionCheckResult(
                        reason = RerouteTriggerReason.FASTER_ALTERNATIVE_ON_DELAY,
                        isCritical = false,
                        affectedRouteShortName = currentLeg.routeShortName,
                        delayMinutes = ((delay + 30) / 60).coerceAtLeast(0),
                        connectingRouteShortName = null,
                        transferStopName = currentLeg.boardingStop.stopName
                    )
                }
            }
        }

        return null
    }

    /**
     * Запускает Range-RAPTOR для перестроения маршрута:
     * - если статус `ON_BOARD` — от *следующей остановки по ходу движения текущего борта*;
     * - если пешком/на остановке — от текущей геопозиции или текущей остановки посадки.
     *
     * Возвращает предложение с 1–2 лучшими вариантами (*Самый быстрый* и *Минимум пересадок*).
     */
    fun buildRerouteProposal(
        state: NavigationState,
        schedule: RaptorSchedule,
        nowMillis: Long,
        nowSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings,
        reason: RerouteTriggerReason,
        isCritical: Boolean,
        affectedRouteShortName: String? = null,
        delayMinutes: Int = 0,
        connectingRouteShortName: String? = null,
        transferStopName: String? = null
    ): RerouteProposal? {
        val currentJourney = state.journey ?: return null
        val transitLegs = currentJourney.transitLegs
        if (transitLegs.isEmpty()) return null

        val targetStopId = transitLegs.last().alightingStop.stopId
        val currentLiveArrivalSec = currentJourney.arrivalTimeSec + state.currentLegDelaySec.coerceAtLeast(0)

        val anchorStopName: String
        val candidates: List<TransitJourney>

        if (state.phase == TripPhase.ON_BOARD &&
            reason != RerouteTriggerReason.EARLY_EXIT_DETECTED &&
            !state.earlyExitDetected
        ) {
            val currentLeg = transitLegs.getOrNull(state.currentTransitLegIndex) ?: return null
            val nextStopIdx = (state.currentStopIndex + 1).coerceAtMost(currentLeg.stops.lastIndex)
            val anchorStop = currentLeg.stops[nextStopIdx]
            anchorStopName = anchorStop.stopName
            val anchorDepSec = (anchorStop.scheduledTimeSec + state.currentLegDelaySec + 60)
                .coerceAtLeast(nowSec + 30)

            candidates = raptorEngine.searchFromStop(
                data = schedule,
                originStopId = anchorStop.stopId,
                targetStopId = targetStopId,
                departureTimeSec = anchorDepSec,
                tripDelays = tripDelays,
                tripSettings = tripSettings
            )
        } else {
            val currentLeg = transitLegs.getOrNull(state.currentTransitLegIndex)
            val pos = state.estimatedPosition
            val isLateForBoarding = reason == RerouteTriggerReason.LATE_FOR_BOARDING
            if (pos != null) {
                anchorStopName = currentLeg?.boardingStop?.stopName ?: "Текущая позиция"
                candidates = raptorEngine.searchFromCoordinates(
                    data = schedule,
                    originLat = pos.latitude,
                    originLon = pos.longitude,
                    targetStopId = targetStopId,
                    departureTimeSec = nowSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings
                )
            } else if (currentLeg != null) {
                anchorStopName = currentLeg.boardingStop.stopName
                val depSec = if (isLateForBoarding) {
                    maxOf(nowSec + 60, currentLeg.boardingStop.scheduledTimeSec + state.currentLegDelaySec + 30)
                } else {
                    nowSec
                }
                candidates = raptorEngine.searchFromStop(
                    data = schedule,
                    originStopId = currentLeg.boardingStop.stopId,
                    targetStopId = targetStopId,
                    departureTimeSec = depSec,
                    tripDelays = tripDelays,
                    tripSettings = tripSettings
                )
            } else {
                return null
            }
        }

        val currentFirstTripId = transitLegs.getOrNull(state.currentTransitLegIndex)?.tripId
        val excludeCurrentTrip = reason == RerouteTriggerReason.FASTER_ALTERNATIVE_ON_DELAY ||
            reason == RerouteTriggerReason.LATE_FOR_BOARDING
        val filtered = candidates
            .filter { it.transitLegs.isNotEmpty() && it.id != currentJourney.id }
            .filterNot { excludeCurrentTrip && it.transitLegs.firstOrNull()?.tripId == currentFirstTripId }
            .sortedBy { it.arrivalTimeSec }

        if (filtered.isEmpty()) return null

        // Для некритичного триггера задержки предлагаем перестроение только если реально быстрее >= 2 мин
        if (reason == RerouteTriggerReason.FASTER_ALTERNATIVE_ON_DELAY) {
            val best = filtered.first()
            if (currentLiveArrivalSec - best.arrivalTimeSec < MIN_FASTER_SAVINGS_SEC) {
                return null
            }
        }

        val options = selectTopTwoOptions(filtered, currentLiveArrivalSec)
        if (options.isEmpty()) return null

        return RerouteProposal(
            reason = reason,
            isCritical = isCritical,
            anchorStopName = anchorStopName,
            options = options,
            createdAtMs = nowMillis,
            affectedRouteShortName = affectedRouteShortName,
            delayMinutes = delayMinutes,
            connectingRouteShortName = connectingRouteShortName,
            transferStopName = transferStopName
        )
    }

    /**
     * Проверяет возможность раннего перехвата рейса на пешем этапе `WALKING_TO_STOP`,
     * если благодаря срезу пути пользователь успевает на более ранний рейс.
     */
    fun detectEarlyIntercept(
        state: NavigationState,
        schedule: RaptorSchedule,
        nowMillis: Long,
        nowSec: Int,
        tripDelays: Map<String, Int>,
        tripSettings: TripSettings
    ): EarlyInterceptProposal? {
        if (state.phase != TripPhase.WALKING_TO_STOP) return null
        val journey = state.journey ?: return null
        val firstTransit = journey.transitLegs.firstOrNull() ?: return null
        val targetStopId = journey.transitLegs.last().alightingStop.stopId
        val offGraph = state.offGraphWalk
        if (offGraph.directDistanceMeters <= 0.0) return null

        val userArrivalAtStopSec = nowSec + offGraph.estimatedRemainingSec
        val currentDepSec = firstTransit.boardingStop.scheduledTimeSec + state.currentLegDelaySec
        // Если до планового отправления меньше 2.5 мин — перехватывать раньше нечего
        if (currentDepSec - userArrivalAtStopSec < 150) return null

        val searchDepSec = userArrivalAtStopSec + 20
        val candidates = raptorEngine.searchFromStop(
            data = schedule,
            originStopId = firstTransit.boardingStop.stopId,
            targetStopId = targetStopId,
            departureTimeSec = searchDepSec,
            tripDelays = tripDelays,
            tripSettings = tripSettings
        )

        val earlier = candidates
            .filter { cand ->
                val candFirst = cand.transitLegs.firstOrNull() ?: return@filter false
                candFirst.tripId != firstTransit.tripId &&
                    candFirst.startTimeSec in searchDepSec..(currentDepSec - 60) &&
                    cand.arrivalTimeSec <= journey.arrivalTimeSec - MIN_EARLY_INTERCEPT_SAVINGS_SEC
            }
            .minByOrNull { it.arrivalTimeSec }
            ?: return null

        val earlierFirst = earlier.transitLegs.first()
        val depEtaMs = NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, earlierFirst.startTimeSec)
        val depMins = NavigationTimeUtils.roundCountdownMinutes(depEtaMs, nowMillis)
        val savedMins = ((journey.arrivalTimeSec - earlier.arrivalTimeSec + 30) / 60).coerceAtLeast(1)

        return EarlyInterceptProposal(
            routeShortName = earlierFirst.routeShortName,
            tripId = earlierFirst.tripId,
            headsign = earlierFirst.headsign,
            boardingStopName = earlierFirst.boardingStop.stopName,
            departureInMinutes = depMins,
            minutesSaved = savedMins,
            updatedJourney = earlier
        )
    }

    private fun selectTopTwoOptions(
        sortedByArrival: List<TransitJourney>,
        currentLiveArrivalSec: Int
    ): List<RerouteOption> {
        val result = ArrayList<RerouteOption>(2)
        val fastest = sortedByArrival.first()
        result.add(
            RerouteOption(
                tag = RerouteOptionTag.FASTEST,
                journey = fastest,
                arrivalDeltaMinutes = computeDeltaMinutes(fastest.arrivalTimeSec, currentLiveArrivalSec),
                ticketPriceLabel = formatTicketPrice(fastest)
            )
        )

        val fewerTransfers = sortedByArrival
            .drop(1)
            .filter { it.transferCount < fastest.transferCount && it.arrivalTimeSec <= fastest.arrivalTimeSec + 20 * 60 }
            .minWithOrNull(compareBy<TransitJourney>({ it.transferCount }, { it.arrivalTimeSec }))
            ?: sortedByArrival
                .drop(1)
                .firstOrNull {
                    it.transitLegs.firstOrNull()?.routeShortName != fastest.transitLegs.firstOrNull()?.routeShortName &&
                        it.arrivalTimeSec <= fastest.arrivalTimeSec + 15 * 60
                }

        if (fewerTransfers != null) {
            result.add(
                RerouteOption(
                    tag = RerouteOptionTag.FEWEST_TRANSFERS,
                    journey = fewerTransfers,
                    arrivalDeltaMinutes = computeDeltaMinutes(fewerTransfers.arrivalTimeSec, currentLiveArrivalSec),
                    ticketPriceLabel = formatTicketPrice(fewerTransfers)
                )
            )
        }

        return result
    }

    private fun computeDeltaMinutes(newArrivalSec: Int, currentArrivalSec: Int): Int {
        val diffSec = newArrivalSec - currentArrivalSec
        return if (diffSec >= 0) {
            (diffSec + 30) / 60
        } else {
            -((-diffSec + 30) / 60)
        }
    }

    private fun formatTicketPrice(journey: TransitJourney): String {
        val rec = journey.ticketRecommendation
        if (rec.hasNonZtmPksLeg) return ""
        if (rec.hasRailLeg && !rec.hasZtmLegs) return "KW / PR"
        val bestPln = minOf(rec.recommendedTimeTicketPricePln, rec.pekaCostPln).coerceAtLeast(0.0)
        return String.format(Locale.US, "%.2f zł", bestPln)
    }

    private fun findWalkBetween(journey: TransitJourney, prevTransitIdx: Int): JourneyLeg.WalkLeg? {
        var seenTransit = 0
        for (i in journey.legs.indices) {
            if (journey.legs[i] is JourneyLeg.TransitLeg) {
                if (seenTransit == prevTransitIdx) {
                    return journey.legs.getOrNull(i + 1) as? JourneyLeg.WalkLeg
                }
                seenTransit++
            }
        }
        return null
    }

    companion object {
        private const val DELAY_ALTERNATIVE_TRIGGER_SEC: Int = 180
        private const val MIN_FASTER_SAVINGS_SEC: Int = 120
        private const val MIN_EARLY_INTERCEPT_SAVINGS_SEC: Int = 120

        /**
         * Проверяет по `vehicle_positions.pb`, прошёл ли стыковочный транспорт платформу пересадки [leg.boardingStop].
         */
        fun hasVehiclePassedBoardingPlatform(
            leg: JourneyLeg.TransitLeg,
            vehicle: LiveVehicle
        ): Boolean {
            if (leg.stops.size < 2) return false
            val boardStop = leg.boardingStop

            // 1. Точное совпадение currentStopId со следующей остановкой после посадки
            val curStopId = vehicle.currentStopId
            if (!curStopId.isNullOrBlank()) {
                val idx = leg.stops.indexOfFirst { it.stopId == curStopId }
                if (idx >= 1) return true
            }

            // 2. Пространственная проверка: борт уже далеко от платформы посадки (> 140 м)
            // и заметно ближе к одной из последующих остановок маршрута
            val distToBoard = GeoUtils.haversineMeters(
                vehicle.latitude, vehicle.longitude,
                boardStop.latitude, boardStop.longitude
            )
            if (distToBoard > 140.0) {
                for (k in 1 until leg.stops.size) {
                    val stop = leg.stops[k]
                    val distToLater = GeoUtils.haversineMeters(
                        vehicle.latitude, vehicle.longitude,
                        stop.latitude, stop.longitude
                    )
                    if (distToLater + 60.0 < distToBoard && distToLater < 250.0) {
                        return true
                    }
                }
            }
            return false
        }
    }
}
