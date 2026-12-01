package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator

/**
 * Валидатор стыковок по живому потоку **GTFS-RT (`TripUpdate`)**.
 *
 * Проверяет для каждой пересадки условие:
 * `predictedArrivalLeg1 + minTransferTime > predictedDepartureLeg2`.
 * Если стыковка сорвана из-за опоздания, пытается перестроить второй (и последующие) сегменты
 * на следующий реальный рейс в графе [RaptorData]; если альтернативы нет — исключает вариант из выдачи.
 */
object RealTimeTransferValidator {

    private const val MIN_SAME_STOP_TRANSFER_SEC = RoutingConfig.MIN_SAME_STOP_TRANSFER_SEC
    private const val BEST_MIN_TRANSFER_SEC = RoutingConfig.MIN_TRANSFER_BUFFER_SEC
    private const val TRANSFER_SAFETY_BUFFER_SEC = RoutingConfig.TRANSFER_SAFETY_BUFFER_SEC
    const val DEFAULT_MAX_TRANSFER_WAIT_SEC = RoutingConfig.NIGHT_MAX_TRANSFER_WAIT_SEC
    const val RT_DELAY_GRACE_SEC = RoutingConfig.RT_DELAY_GRACE_SEC

    data class TransferCheck(
        val isValid: Boolean,
        val brokenTransferIndex: Int = -1,
        val predictedArrivalSec: Int = 0,
        val minTransferSec: Int = 0,
        val predictedDepartureSec: Int = 0
    )

    fun computeRequiredTransferSec(
        fromLeg: JourneyLeg.TransitLeg,
        walkLeg: JourneyLeg.WalkLeg?,
        toLeg: JourneyLeg.TransitLeg,
        tripSettings: TripSettings
    ): Int {
        val baseMinTransfer = if (tripSettings.allowRiskyTransfers) {
            maxOf(MIN_SAME_STOP_TRANSFER_SEC, minOf(tripSettings.minTransferSeconds, 90))
        } else {
            maxOf(BEST_MIN_TRANSFER_SEC, tripSettings.minTransferSeconds)
        }

        val walkDist = walkLeg?.distanceMeters ?: 0
        val walkSec = walkLeg?.durationSec ?: 0
        val sameStopGroup = RaptorData.normalizeStopName(fromLeg.alightingStop.stopName) ==
            RaptorData.normalizeStopName(toLeg.boardingStop.stopName)

        val hubMin = PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = fromLeg.alightingStop.stopId,
            fromStopName = fromLeg.alightingStop.stopName,
            toStopId = toLeg.boardingStop.stopId,
            toStopName = toLeg.boardingStop.stopName,
            distanceMeters = walkDist,
            fromRouteType = fromLeg.routeType,
            toRouteType = toLeg.routeType
        )

        if (hubMin != null) {
            return if (sameStopGroup && !fromLeg.isRail && !toLeg.isRail &&
                hubMin < baseMinTransfer && tripSettings.minTransferSeconds <= BEST_MIN_TRANSFER_SEC
            ) {
                maxOf(walkSec, hubMin)
            } else {
                maxOf(walkSec, hubMin, baseMinTransfer)
            }
        }
        if (walkLeg != null && walkDist > 25) {
            return if (!tripSettings.allowRiskyTransfers && !sameStopGroup) {
                maxOf(walkSec + TRANSFER_SAFETY_BUFFER_SEC, baseMinTransfer)
            } else {
                maxOf(walkSec, baseMinTransfer)
            }
        }
        if (fromLeg.isTram && toLeg.isTram) {
            return minOf(baseMinTransfer, 120)
        }
        return baseMinTransfer
    }

    fun validate(
        journey: TransitJourney,
        delayLookup: (tripId: String, stopId: String?) -> Int?,
        tripSettings: TripSettings = TripSettings()
    ): TransferCheck {
        val legs = journey.legs
        var prevTransit: JourneyLeg.TransitLeg? = null
        var betweenWalk: JourneyLeg.WalkLeg? = null
        var transferIdx = 0

        for (leg in legs) {
            when (leg) {
                is JourneyLeg.WalkLeg -> {
                    if (prevTransit != null) betweenWalk = leg
                }
                is JourneyLeg.TransitLeg -> {
                    val prev = prevTransit
                    if (prev != null) {
                        val arrDelay = delayLookup(prev.tripId, prev.alightingStop.stopId) ?: prev.delaySeconds
                        val depDelay = delayLookup(leg.tripId, leg.boardingStop.stopId) ?: leg.delaySeconds
                        val predictedArr1 = prev.alightingStop.scheduledTimeSec + arrDelay
                        val predictedDep2 = leg.boardingStop.scheduledTimeSec + depDelay
                        val minTransfer = computeRequiredTransferSec(prev, betweenWalk, leg, tripSettings)
                        if (predictedArr1 + minTransfer > predictedDep2) {
                            return TransferCheck(
                                isValid = false,
                                brokenTransferIndex = transferIdx,
                                predictedArrivalSec = predictedArr1,
                                minTransferSec = minTransfer,
                                predictedDepartureSec = predictedDep2
                            )
                        }
                        transferIdx++
                    }
                    prevTransit = leg
                    betweenWalk = null
                }
            }
        }
        return TransferCheck(isValid = true)
    }

    /**
     * Обновляет задержки по данным GTFS-RT, проверяет все стыковки и при срыве перестраивает
     * второй сегмент на следующий подходящий рейс из [data], либо возвращает `null`.
     */
    fun validateOrRebook(
        journey: TransitJourney,
        data: RaptorSchedule?,
        delayLookup: (tripId: String, stopId: String?) -> Int?,
        tripSettings: TripSettings = TripSettings(),
        maxTransferWaitSec: Int = DEFAULT_MAX_TRANSFER_WAIT_SEC,
        referenceNowSec: Int? = null
    ): TransitJourney? {
        val originalLegs = journey.legs.map { leg ->
            when (leg) {
                is JourneyLeg.WalkLeg -> leg
                is JourneyLeg.TransitLeg -> applyRealtimeDelays(leg, delayLookup)
            }
        }.toMutableList()

        var prevTransitIdx = -1
        var walkBetweenIdx = -1
        var changed = originalLegs != journey.legs

        var idx = 0
        while (idx < originalLegs.size) {
            val leg = originalLegs[idx]
            when (leg) {
                is JourneyLeg.WalkLeg -> {
                    if (prevTransitIdx >= 0) walkBetweenIdx = idx
                }
                is JourneyLeg.TransitLeg -> {
                    if (prevTransitIdx >= 0) {
                        val prev = originalLegs[prevTransitIdx] as JourneyLeg.TransitLeg
                        val walkBetween = if (walkBetweenIdx >= 0) {
                            originalLegs[walkBetweenIdx] as? JourneyLeg.WalkLeg
                        } else {
                            null
                        }
                        val minTransfer = computeRequiredTransferSec(prev, walkBetween, leg, tripSettings)
                        val predictedArr1 = prev.alightingStop.effectiveTimeSec
                        val predictedDep2 = leg.boardingStop.effectiveTimeSec

                        if (predictedArr1 + minTransfer > predictedDep2) {
                            val rebooked = if (data != null) {
                                findNextFeasibleTripLeg(
                                    data = data,
                                    originalLeg = leg,
                                    minDepartureSec = predictedArr1 + minTransfer,
                                    maxDepartureSec = predictedArr1 + maxTransferWaitSec,
                                    delayLookup = delayLookup,
                                    lowFloorOnly = tripSettings.lowFloorOnly
                                )
                            } else {
                                null
                            }
                            if (rebooked == null) {
                                return null
                            }
                            originalLegs[idx] = rebooked
                            changed = true
                        }
                    }
                    prevTransitIdx = idx
                    walkBetweenIdx = -1
                }
            }
            idx++
        }

        if (!changed) {
            return journey
        }

        // Синхронизируем времена пеших сегментов с обновлёнными транзитными сегментами
        val syncedLegs = originalLegs.mapIndexed { i, leg ->
            if (leg is JourneyLeg.WalkLeg) {
                val walkDur = leg.durationSec.coerceAtLeast(
                    GeoUtils.walkingTimeSeconds(leg.distanceMeters.toDouble(), tripSettings.walkingPace.speedMps)
                )
                val nextTransit = originalLegs.getOrNull(i + 1) as? JourneyLeg.TransitLeg
                val prevTransit = originalLegs.getOrNull(i - 1) as? JourneyLeg.TransitLeg
                when {
                    i == 0 && nextTransit != null -> leg.copy(
                        startTimeSec = nextTransit.startTimeSec - walkDur,
                        endTimeSec = nextTransit.startTimeSec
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

        val transitLegs = syncedLegs.filterIsInstance<JourneyLeg.TransitLeg>()
        if (transitLegs.isEmpty()) return null

        val firstWalk = syncedLegs.firstOrNull() as? JourneyLeg.WalkLeg
        val firstTransit = transitLegs.first()
        val updatedCatchability = if (firstWalk != null) {
            val refSec = referenceNowSec ?: journey.departureTimeSec
            val secondsUntilDep = (firstTransit.startTimeSec - refSec).coerceAtLeast(0)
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

        val journeyStart = syncedLegs.first().startTimeSec
        val journeyEnd = syncedLegs.last().endTimeSec
        if (journeyEnd <= journeyStart) return null
        for (idx in syncedLegs.indices) {
            val leg = syncedLegs[idx]
            if (leg.endTimeSec < leg.startTimeSec) return null
            if (idx > 0 && leg.startTimeSec < syncedLegs[idx - 1].endTimeSec) return null
        }
        val dayPrefix = if (journey.isFutureDay) journey.id.substringBefore('_') + "_" else ""
        val newId = buildString {
            append(dayPrefix).append(journeyStart).append('_').append(journeyEnd)
            transitLegs.forEach { append('_').append(it.tripId) }
        }
        val updatedTicket = ZtmTicketCalculator.calculateForLegs(
            legs = syncedLegs,
            isUlgowy = journey.ticketRecommendation.isUlgowy
        )

        return journey.copy(
            id = newId,
            legs = syncedLegs,
            departureTimeSec = journeyStart,
            arrivalTimeSec = journeyEnd,
            ticketRecommendation = updatedTicket,
            catchability = updatedCatchability
        )
    }

    private fun applyRealtimeDelays(
        leg: JourneyLeg.TransitLeg,
        delayLookup: (tripId: String, stopId: String?) -> Int?
    ): JourneyLeg.TransitLeg {
        val boardDelay = delayLookup(leg.tripId, leg.boardingStop.stopId)
        val alightDelay = delayLookup(leg.tripId, leg.alightingStop.stopId)
        if (boardDelay == null && alightDelay == null) return leg
        val fallbackDelay = boardDelay ?: leg.delaySeconds
        var stopsChanged = boardDelay != null && boardDelay != leg.delaySeconds
        val updatedStops = leg.stops.map { stop ->
            val stopDelay = delayLookup(leg.tripId, stop.stopId) ?: fallbackDelay
            val newEff = stop.scheduledTimeSec + stopDelay
            if (newEff != stop.effectiveTimeSec) stopsChanged = true
            stop.copy(effectiveTimeSec = newEff)
        }
        if (!stopsChanged) return leg
        val first = updatedStops.firstOrNull() ?: leg.boardingStop
        val last = updatedStops.lastOrNull() ?: leg.alightingStop
        return leg.copy(
            delaySeconds = boardDelay ?: alightDelay ?: leg.delaySeconds,
            startTimeSec = first.effectiveTimeSec,
            endTimeSec = last.effectiveTimeSec,
            stops = updatedStops
        )
    }

    private fun findNextFeasibleTripLeg(
        data: RaptorSchedule,
        originalLeg: JourneyLeg.TransitLeg,
        minDepartureSec: Int,
        maxDepartureSec: Int,
        delayLookup: (tripId: String, stopId: String?) -> Int?,
        lowFloorOnly: Boolean
    ): JourneyLeg.TransitLeg? {
        val boardStopIdx = data.stopIdToIndex[originalLeg.boardingStop.stopId] ?: return null
        val alightStopIdx = data.stopIdToIndex[originalLeg.alightingStop.stopId] ?: return null
        val origTripIdx = data.findTripIndex(originalLeg.tripId).takeIf { it >= 0 }
        val origPatternIdx = origTripIdx?.let { data.tripPatternIndex(it) } ?: -1

        val candidatePatterns = ArrayList<Int>(4)
        if (origPatternIdx >= 0) {
            candidatePatterns.add(origPatternIdx)
        }
        val pStart = data.stopPatternStart(boardStopIdx)
        val pEnd = data.stopPatternEnd(boardStopIdx)
        for (idx in pStart until pEnd) {
            val p = data.stopPatternAt(idx)
            if (p == origPatternIdx) continue
            if (data.patternRouteShortName[p].equals(originalLeg.routeShortName, ignoreCase = true)) {
                candidatePatterns.add(p)
            }
        }

        var bestTrip = -1
        var bestPattern = -1
        var bestBoardPos = -1
        var bestAlightPos = -1
        var bestArrivalEff = Int.MAX_VALUE
        var bestOvernightShift = 0

        for (p in candidatePatterns) {
            val pStopCount = data.patternStopCount(p)
            var bPos = -1
            var aPos = -1
            for (pos in 0 until pStopCount) {
                val sIdx = data.patternStopAt(p, pos)
                if (bPos == -1 && sIdx == boardStopIdx) {
                    bPos = pos
                } else if (bPos != -1 && sIdx == alightStopIdx) {
                    aPos = pos
                    break
                }
            }
            if (bPos < 0 || aPos <= bPos) continue

            val tStart = data.patternTripStart(p)
            val tEnd = data.patternTripEnd(p)
            for (t in tStart until tEnd) {
                val activeToday = data.isTripActiveOnTargetDay(t)
                val activePrevOvernight = !activeToday &&
                    minDepartureSec < 6 * 3600 &&
                    data.hasOvernightTrips &&
                    data.isTripActiveOnPrevDay(t) &&
                    data.tripDepartureAt(t, bPos) >= 86_400
                if (!activeToday && !activePrevOvernight) continue
                val overnightShift = if (activePrevOvernight) -86_400 else 0
                if (lowFloorOnly && data.tripWheelchairAccessible(t) != 1) continue
                if (!data.tripCanBoardAt(t, bPos) || !data.tripCanAlightAt(t, aPos)) continue
                val tId = data.tripId(t)
                if (tId == originalLeg.tripId) continue
                val boardDelay = delayLookup(tId, originalLeg.boardingStop.stopId) ?: 0
                val depEff = data.tripDepartureAt(t, bPos) + overnightShift + boardDelay
                if (depEff < minDepartureSec || depEff > maxDepartureSec) continue

                val alightDelay = delayLookup(tId, originalLeg.alightingStop.stopId) ?: boardDelay
                val arrEff = data.tripArrivalAt(t, aPos) + overnightShift + alightDelay
                if (arrEff < bestArrivalEff) {
                    bestArrivalEff = arrEff
                    bestTrip = t
                    bestPattern = p
                    bestBoardPos = bPos
                    bestAlightPos = aPos
                    bestOvernightShift = overnightShift
                }
            }
        }

        if (bestTrip < 0) return null

        val newTripId = data.tripId(bestTrip)
        val boardDelay = delayLookup(newTripId, data.stopIds[boardStopIdx]) ?: 0
        val newStops = ArrayList<LegStop>(bestAlightPos - bestBoardPos + 1)
        for (pos in bestBoardPos..bestAlightPos) {
            val sIdx = data.patternStopAt(bestPattern, pos)
            val sId = data.stopIds[sIdx]
            val sched = (if (pos == bestBoardPos) {
                data.tripDepartureAt(bestTrip, pos)
            } else {
                data.tripArrivalAt(bestTrip, pos)
            }) + bestOvernightShift
            val stopDelay = delayLookup(newTripId, sId) ?: boardDelay
            newStops.add(
                LegStop(
                    stopId = sId,
                    stopName = data.stopNames[sIdx],
                    platformCode = data.stopPlatforms[sIdx],
                    zoneId = data.stopZones[sIdx],
                    latitude = data.stopLats[sIdx],
                    longitude = data.stopLons[sIdx],
                    scheduledTimeSec = sched,
                    effectiveTimeSec = sched + stopDelay,
                    isOnDemand = data.tripIsOnDemandAt(bestTrip, pos)
                )
            )
        }

        return JourneyLeg.TransitLeg(
            tripId = newTripId,
            routeShortName = data.patternRouteShortName[bestPattern],
            routeType = data.patternRouteType[bestPattern],
            routeColorHex = data.patternRouteColor[bestPattern],
            headsign = data.patternHeadsign[bestPattern],
            shapeId = data.tripShapeId(bestTrip),
            delaySeconds = boardDelay,
            stops = newStops,
            startTimeSec = newStops.first().effectiveTimeSec,
            endTimeSec = newStops.last().effectiveTimeSec,
            wheelchairAccessible = data.tripWheelchairAccessible(bestTrip)
        )
    }
}
