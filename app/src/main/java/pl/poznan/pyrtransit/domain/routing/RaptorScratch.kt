package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.domain.model.CarrierGroup
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.RaptorEngine.ResolvedQuery
import java.util.Locale

/**
 * Плоский примитивный пул меток для трёхкритериального McRAPTOR
 * (время прибытия + число пересадок + суммарное время пешком) без аллокации объектов в раундах.
 */
internal class FlatLabelArena(initialCapacity: Int) {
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

    /** Сжимает арену обратно к базовому размеру после пикового запроса, чтобы пул не держал лишнюю ОЗУ. */
    fun trimIfOversized(maxRetainedCapacity: Int) {
        size = 0
        if (arrSec.size <= maxRetainedCapacity) return
        arrSec = IntArray(maxRetainedCapacity)
        walkSec = IntArray(maxRetainedCapacity)
        startTimeSec = IntArray(maxRetainedCapacity)
        parentType = IntArray(maxRetainedCapacity)
        parentStop = IntArray(maxRetainedCapacity)
        parentLabelId = IntArray(maxRetainedCapacity)
        parentTrip = IntArray(maxRetainedCapacity)
        parentBoardPos = IntArray(maxRetainedCapacity)
        parentAlightPos = IntArray(maxRetainedCapacity)
        walkDistMeters = IntArray(maxRetainedCapacity)
        parentOvernightShift = IntArray(maxRetainedCapacity)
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
internal class RaptorScratch(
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
    val patternEarliestPos = IntArray(patternCount) { RaptorEngine.INF }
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

    private val rangeBucketStride = stopCount * RaptorEngine.RANGE_WALK_BUCKETS
    val rangeBestTransitArr = IntArray((maxRounds + 1) * rangeBucketStride) { RaptorEngine.INF }
    val rangeBestFootpathArr = IntArray((maxRounds + 1) * rangeBucketStride) { RaptorEngine.INF }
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
            val base = rs * RaptorEngine.RANGE_WALK_BUCKETS
            for (b in 0 until RaptorEngine.RANGE_WALK_BUCKETS) {
                rangeBestTransitArr[base + b] = RaptorEngine.INF
            }
        }
        touchedRangeTransitRSCount = 0
        for (i in 0 until touchedRangeFootpathRSCount) {
            val rs = touchedRangeFootpathRS[i]
            hasTouchedRangeFootpathRS[rs] = false
            val base = rs * RaptorEngine.RANGE_WALK_BUCKETS
            for (b in 0 until RaptorEngine.RANGE_WALK_BUCKETS) {
                rangeBestFootpathArr[base + b] = RaptorEngine.INF
            }
        }
        touchedRangeFootpathRSCount = 0
    }

    fun getRangeBestTransit(round: Int, stop: Int, walkBucket: Int): Int {
        val wb = walkBucket.coerceIn(0, RaptorEngine.RANGE_WALK_BUCKETS - 1)
        return rangeBestTransitArr[(round * stopCount + stop) * RaptorEngine.RANGE_WALK_BUCKETS + wb]
    }

    fun getRangeBestFootpath(round: Int, stop: Int, walkBucket: Int): Int {
        val wb = walkBucket.coerceIn(0, RaptorEngine.RANGE_WALK_BUCKETS - 1)
        return rangeBestFootpathArr[(round * stopCount + stop) * RaptorEngine.RANGE_WALK_BUCKETS + wb]
    }

    fun updateRangeBestTransit(fromRound: Int, maxRound: Int, stop: Int, walkBucket: Int, arr: Int) {
        val startWb = walkBucket.coerceIn(0, RaptorEngine.RANGE_WALK_BUCKETS - 1)
        for (r in fromRound..maxRound) {
            val rs = r * stopCount + stop
            val base = rs * RaptorEngine.RANGE_WALK_BUCKETS
            if (!hasTouchedRangeTransitRS[rs]) {
                hasTouchedRangeTransitRS[rs] = true
                touchedRangeTransitRS[touchedRangeTransitRSCount++] = rs
            }
            for (wb in startWb until RaptorEngine.RANGE_WALK_BUCKETS) {
                if (arr < rangeBestTransitArr[base + wb]) {
                    rangeBestTransitArr[base + wb] = arr
                } else {
                    break
                }
            }
        }
    }

    fun updateRangeBestFootpath(fromRound: Int, maxRound: Int, stop: Int, walkBucket: Int, arr: Int) {
        val startWb = walkBucket.coerceIn(0, RaptorEngine.RANGE_WALK_BUCKETS - 1)
        for (r in fromRound..maxRound) {
            val rs = r * stopCount + stop
            val base = rs * RaptorEngine.RANGE_WALK_BUCKETS
            if (!hasTouchedRangeFootpathRS[rs]) {
                hasTouchedRangeFootpathRS[rs] = true
                touchedRangeFootpathRS[touchedRangeFootpathRSCount++] = rs
            }
            for (wb in startWb until RaptorEngine.RANGE_WALK_BUCKETS) {
                if (arr < rangeBestFootpathArr[base + wb]) {
                    rangeBestFootpathArr[base + wb] = arr
                } else {
                    break
                }
            }
        }
    }
}
