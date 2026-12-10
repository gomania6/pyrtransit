package pl.poznan.pyrtransit.domain.navigation

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.routing.RaptorSchedule

@Immutable
data class CorridorLineInfo(
    val routeShortName: String,
    val routeType: Int,
    val headsign: String,
    val shapeId: String,
    val nextDepartureSec: Int,
    val reachesAlightingStop: Boolean,
    val sharedStopCount: Int,
    val sharedStopCoords: List<Pair<Double, Double>>
)

/**
 * Поиск попутных линий на остановке ожидания (`WAITING_AT_STOP`), которые идут
 * по общему участку маршрута в том же направлении.
 */
object CorridorLinesFinder {

    fun findCommonCorridorLines(
        schedule: RaptorSchedule,
        currentLeg: JourneyLeg.TransitLeg,
        nowSec: Int,
        windowSec: Int = 1_800,
        maxLines: Int = 6
    ): List<CorridorLineInfo> {
        if (currentLeg.stops.size < 2) return emptyList()

        val siblingIndices = schedule.findSiblingStopIndices(currentLeg.boardingStop.stopId)
        val boardingIndices = if (siblingIndices.isNotEmpty()) {
            siblingIndices
        } else {
            val idx = schedule.stopIdToIndex[currentLeg.boardingStop.stopId] ?: return emptyList()
            intArrayOf(idx)
        }

        val downstreamGroupOrder = HashMap<Int, Int>(currentLeg.stops.size * 2)
        for (i in 1 until currentLeg.stops.size) {
            val stopIdx = schedule.stopIdToIndex[currentLeg.stops[i].stopId] ?: continue
            val groupId = schedule.stopGroupIds.getOrNull(stopIdx) ?: continue
            if (groupId !in downstreamGroupOrder) {
                downstreamGroupOrder[groupId] = i
            }
        }
        if (downstreamGroupOrder.isEmpty()) return emptyList()

        val alightingStopIdx = schedule.stopIdToIndex[currentLeg.alightingStop.stopId]
        val alightingGroupId = alightingStopIdx?.let { schedule.stopGroupIds.getOrNull(it) }
        val minRequiredShared = minOf(2, downstreamGroupOrder.size.coerceAtLeast(1))

        val bestByRoute = HashMap<String, CorridorLineInfo>()
        val seenPatterns = HashSet<Int>()

        for (boardStopIdx in boardingIndices) {
            val pStart = schedule.stopPatternStart(boardStopIdx)
            val pEnd = schedule.stopPatternEnd(boardStopIdx)
            for (k in pStart until pEnd) {
                val pIdx = schedule.stopPatternAt(k)
                if (!seenPatterns.add(pIdx)) continue
                val routeName = schedule.patternRouteShortName[pIdx]
                if (routeName == currentLeg.routeShortName) continue

                val boardPos = schedule.stopPatternPosAt(k)
                val pStopCount = schedule.patternStopCount(pIdx)
                if (boardPos >= pStopCount - 1) continue

                var sharedCount = 0
                var reachesAlight = false
                var lastMatchedPos = boardPos
                for (pos in (boardPos + 1) until pStopCount) {
                    val sIdx = schedule.patternStopAt(pIdx, pos)
                    val gId = schedule.stopGroupIds.getOrNull(sIdx) ?: continue
                    if (gId in downstreamGroupOrder) {
                        sharedCount++
                        lastMatchedPos = pos
                        if (alightingGroupId != null && gId == alightingGroupId) {
                            reachesAlight = true
                            break
                        }
                    }
                }
                if (!reachesAlight && sharedCount < minRequiredShared) continue

                val nextDepSec = findNextDepartureInWindow(schedule, pIdx, boardPos, nowSec, windowSec)
                    ?: continue

                val coords = ArrayList<Pair<Double, Double>>(lastMatchedPos - boardPos + 1)
                for (pos in boardPos..lastMatchedPos) {
                    val sIdx = schedule.patternStopAt(pIdx, pos)
                    coords.add(schedule.stopLats[sIdx] to schedule.stopLons[sIdx])
                }

                val candidate = CorridorLineInfo(
                    routeShortName = routeName,
                    routeType = schedule.patternRouteType[pIdx],
                    headsign = schedule.patternHeadsign[pIdx],
                    shapeId = schedule.patternShapeId(pIdx),
                    nextDepartureSec = nextDepSec,
                    reachesAlightingStop = reachesAlight,
                    sharedStopCount = sharedCount,
                    sharedStopCoords = coords
                )

                val existing = bestByRoute[routeName]
                if (existing == null || isBetterCorridorCandidate(candidate, existing)) {
                    bestByRoute[routeName] = candidate
                }
            }
        }

        return bestByRoute.values
            .sortedWith(
                compareByDescending<CorridorLineInfo> { it.reachesAlightingStop }
                    .thenByDescending { it.sharedStopCount }
                    .thenBy { it.nextDepartureSec }
                    .thenBy { it.routeShortName }
            )
            .take(maxLines)
    }

    private fun findNextDepartureInWindow(
        schedule: RaptorSchedule,
        patternIdx: Int,
        boardPos: Int,
        nowSec: Int,
        windowSec: Int
    ): Int? {
        val tStart = schedule.patternTripStart(patternIdx)
        val tEnd = schedule.patternTripEnd(patternIdx)
        val minDep = nowSec - 60
        val maxDep = nowSec + windowSec
        var earliest: Int? = null
        for (tIdx in tStart until tEnd) {
            if (!schedule.isTripActiveOnTargetDay(tIdx)) continue
            if (!schedule.tripCanBoardAt(tIdx, boardPos)) continue
            val dep = schedule.tripDepartureAt(tIdx, boardPos)
            if (dep in minDep..maxDep) {
                if (earliest == null || dep < earliest) {
                    earliest = dep
                }
            }
        }
        return earliest
    }

    private fun isBetterCorridorCandidate(cand: CorridorLineInfo, cur: CorridorLineInfo): Boolean {
        if (cand.reachesAlightingStop != cur.reachesAlightingStop) return cand.reachesAlightingStop
        if (cand.sharedStopCount != cur.sharedStopCount) return cand.sharedStopCount > cur.sharedStopCount
        return cand.nextDepartureSec < cur.nextDepartureSec
    }
}
