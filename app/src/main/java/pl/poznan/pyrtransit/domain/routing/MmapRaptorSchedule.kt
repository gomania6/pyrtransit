package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.RouteUiRow
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Лёгкий in-memory кэш метаданных UI из `ui_meta.db` (~2500 остановок и ~300 маршрутов).
 * Загружается один раз при открытии `raptor_engine.bin` + `ui_meta.db`.
 */
class UiMetaCache(
    val stops: List<StopEntity>,
    val routesUi: List<RouteUiRow>
) {
    val stopIds: Array<String> = Array(stops.size) { stops[it].stopId }
    val stopNames: Array<String> = Array(stops.size) { stops[it].stopName }
    val stopLats: DoubleArray = DoubleArray(stops.size) { stops[it].stopLat }
    val stopLons: DoubleArray = DoubleArray(stops.size) { stops[it].stopLon }
    val stopZones: Array<String> = Array(stops.size) { stops[it].zoneId }
    val stopPlatforms: Array<String> = Array(stops.size) { stops[it].platformCode }

    val stopIdToIndex: Map<String, Int> = HashMap<String, Int>(stops.size * 2).apply {
        for (i in stops.indices) put(stops[i].stopId, i)
    }

    val stopIndicesByNormalizedName: Map<String, IntArray> = LinkedHashMap<String, MutableList<Int>>(stops.size / 2 + 1).apply {
        for (i in stops.indices) {
            val key = RaptorData.normalizeStopName(stops[i].stopName)
            getOrPut(key) { ArrayList(2) }.add(i)
        }
    }.mapValues { (_, list) -> list.toIntArray() }

    val routeUiByIdx: Array<RouteUiRow?> = arrayOfNulls<RouteUiRow>(
        (routesUi.maxOfOrNull { it.routeUiIdx } ?: -1) + 1
    ).apply {
        for (r in routesUi) {
            if (r.routeUiIdx in indices) this[r.routeUiIdx] = r
        }
    }
}

/**
 * Zero-copy реализация [RaptorSchedule] поверх `mmap`-буфера [RaptorBinaryStore] на конкретный `dayOffset`.
 */
class MmapRaptorSchedule(
    val store: RaptorBinaryStore,
    val dayOffset: Int,
    val uiCache: UiMetaCache,
    override val serviceDateYyyymmdd: Int
) : RaptorSchedule {

    override val stopCount: Int = store.numStops
    override val patternCount: Int = store.numPatterns
    override val tripCount: Int = store.numTrips

    override val stopIds: Array<String> get() = uiCache.stopIds
    override val stopNames: Array<String> get() = uiCache.stopNames
    override val stopLats: DoubleArray get() = uiCache.stopLats
    override val stopLons: DoubleArray get() = uiCache.stopLons
    override val stopZones: Array<String> get() = uiCache.stopZones
    override val stopPlatforms: Array<String> get() = uiCache.stopPlatforms
    override val stopIdToIndex: Map<String, Int> get() = uiCache.stopIdToIndex
    override val stopIndicesByNormalizedName: Map<String, IntArray> get() = uiCache.stopIndicesByNormalizedName

    override val stopGroupIds: IntArray by lazy {
        IntArray(stopCount) { store.stopGroupId(it) }
    }

    override val stopIsRail: BooleanArray by lazy {
        BooleanArray(stopCount) { store.stopIsRail(it) }
    }

    override val stopSameHubCrossModalMinTransferSec: IntArray by lazy {
        IntArray(stopCount) { i ->
            PoznanHubTransferMatrix.minTransferSeconds(
                fromStopId = stopIds[i],
                fromStopName = stopNames[i],
                toStopId = stopIds[i],
                toStopName = stopNames[i],
                distanceMeters = 0,
                fromRouteType = 0,
                toRouteType = 3
            ) ?: 0
        }
    }

    override val patternRouteShortName: Array<String> by lazy {
        Array(patternCount) { p ->
            val rIdx = store.patternRouteUiIdx(p)
            uiCache.routeUiByIdx.getOrNull(rIdx)?.shortName ?: ""
        }
    }

    override val patternRouteType: IntArray by lazy {
        IntArray(patternCount) { p ->
            val rIdx = store.patternRouteUiIdx(p)
            uiCache.routeUiByIdx.getOrNull(rIdx)?.routeType ?: 3
        }
    }

    override val patternRouteColor: Array<String?> by lazy {
        Array(patternCount) { p ->
            val rIdx = store.patternRouteUiIdx(p)
            uiCache.routeUiByIdx.getOrNull(rIdx)?.color
        }
    }

    override val patternHeadsign: Array<String> by lazy {
        Array(patternCount) { p ->
            val rIdx = store.patternRouteUiIdx(p)
            uiCache.routeUiByIdx.getOrNull(rIdx)?.headsign ?: ""
        }
    }

    override fun patternShapeId(patternIdx: Int): String {
        val rIdx = store.patternRouteUiIdx(patternIdx)
        return uiCache.routeUiByIdx.getOrNull(rIdx)?.shapeId ?: ""
    }

    override fun patternStopCount(patternIdx: Int): Int = store.patternStopCount(patternIdx)
    override fun patternStopAt(patternIdx: Int, pos: Int): Int = store.patternStopAt(patternIdx, pos)
    override fun patternTripStart(patternIdx: Int): Int = store.patternTripStart(patternIdx)
    override fun patternTripEnd(patternIdx: Int): Int = store.patternTripEnd(patternIdx)

    override fun tripId(tripIdx: Int): String = "$TRIP_IDX_PREFIX$tripIdx"
    override fun tripShapeId(tripIdx: Int): String = patternShapeId(store.tripPatternIdx(tripIdx))
    override fun tripPatternIndex(tripIdx: Int): Int = store.tripPatternIdx(tripIdx)
    override fun tripWheelchairAccessible(tripIdx: Int): Int = 1
    override fun tripFirstDepartureSec(tripIdx: Int): Int = store.tripFirstDepartureSec(tripIdx)
    override fun tripArrivalAt(tripIdx: Int, pos: Int): Int = store.tripArrivalSec(tripIdx, pos)
    override fun tripDepartureAt(tripIdx: Int, pos: Int): Int = store.tripDepartureSec(tripIdx, pos)
    override fun tripIsOnDemandAt(tripIdx: Int, pos: Int): Boolean =
        store.stopIsOnDemand(store.patternStopAt(store.tripPatternIdx(tripIdx), pos))
    override fun tripCanBoardAt(tripIdx: Int, pos: Int): Boolean = true
    override fun tripCanAlightAt(tripIdx: Int, pos: Int): Boolean = true

    private val activeOnTargetDayBits: LongArray by lazy {
        val bits = LongArray((tripCount + 63) ushr 6)
        if (dayOffset in 0..63) {
            val mask = 1L shl dayOffset
            for (t in 0 until tripCount) {
                if ((store.tripServiceMask(t) and mask) != 0L) {
                    bits[t ushr 6] = bits[t ushr 6] or (1L shl (t and 63))
                }
            }
        }
        bits
    }

    private val activeOnPrevDayBits: LongArray by lazy {
        val bits = LongArray((tripCount + 63) ushr 6)
        val prevOffset = if (dayOffset > 0) dayOffset - 1 else 0
        if (prevOffset in 0..63) {
            val mask = 1L shl prevOffset
            for (t in 0 until tripCount) {
                if ((store.tripServiceMask(t) and mask) != 0L) {
                    bits[t ushr 6] = bits[t ushr 6] or (1L shl (t and 63))
                }
            }
        }
        bits
    }

    override fun isTripActiveOnTargetDay(tripIdx: Int): Boolean =
        (activeOnTargetDayBits[tripIdx ushr 6] and (1L shl (tripIdx and 63))) != 0L

    override fun isTripActiveOnPrevDay(tripIdx: Int): Boolean =
        (activeOnPrevDayBits[tripIdx ushr 6] and (1L shl (tripIdx and 63))) != 0L

    override fun stopPatternStart(stopIdx: Int): Int = store.stopPatternStart(stopIdx)
    override fun stopPatternEnd(stopIdx: Int): Int = store.stopPatternEnd(stopIdx)
    override fun stopPatternAt(k: Int): Int = RaptorBinaryStore.unpackPatternIdx(store.stopPatternPacked(k))
    override fun stopPatternPosAt(k: Int): Int = RaptorBinaryStore.unpackStopSeq(store.stopPatternPacked(k))

    override fun footpathStart(stopIdx: Int): Int = store.transferStart(stopIdx)
    override fun footpathEnd(stopIdx: Int): Int = store.transferEnd(stopIdx)
    override fun footpathToStopAt(k: Int): Int = store.transferTargetStop(k)
    override fun footpathWalkSecAt(k: Int): Int = store.transferWalkSec(k)
    override fun footpathDistanceMetersAt(k: Int): Int = (store.transferWalkSec(k) * 1.25).toInt()
    override fun footpathHubMinTransferSecAt(k: Int): Int = 0 // Уже учтено при предрасчёте transfers в build_gtfs_db.py

    override val hasOvernightTrips: Boolean = true

    override fun findTripIndex(tripId: String): Int {
        if (tripId.startsWith(TRIP_IDX_PREFIX)) {
            return tripId.substring(TRIP_IDX_PREFIX.length).toIntOrNull() ?: -1
        }
        return store.findTripIndexByGtfsId(tripId)
    }

    override fun findSiblingStopIndices(stopId: String): IntArray {
        val idx = stopIdToIndex[stopId] ?: return IntArray(0)
        val key = RaptorData.normalizeStopName(stopNames[idx])
        return stopIndicesByNormalizedName[key] ?: intArrayOf(idx)
    }

    private val nearbyStopsCache = ConcurrentHashMap<String, List<Pair<Int, Double>>>()

    override fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double): List<Pair<Int, Double>> {
        val key = "${Math.round(lat * 100_000.0)}|${Math.round(lon * 100_000.0)}|${maxMeters.toInt()}"
        nearbyStopsCache[key]?.let { return it }

        val latDelta = maxMeters / 111_000.0 + 0.0005
        val lonDelta = maxMeters / 68_000.0 + 0.0005
        val hits = ArrayList<Pair<Int, Double>>(24)
        for (i in 0 until stopCount) {
            if (abs(stopLats[i] - lat) > latDelta) continue
            if (abs(stopLons[i] - lon) > lonDelta) continue
            val straightDist = GeoUtils.haversineMeters(lat, lon, stopLats[i], stopLons[i])
            if (straightDist <= maxMeters) {
                hits.add(i to straightDist)
            }
        }
        if (nearbyStopsCache.size > 256) nearbyStopsCache.clear()
        nearbyStopsCache[key] = hits
        return hits
    }

    override fun resolveTripDelayArray(tripDelays: Map<String, Int>): IntArray? {
        if (tripDelays.isEmpty()) return null
        store.applyLiveDelays(tripDelays)
        return store.liveDelaysSec
    }

    companion object {
        const val TRIP_IDX_PREFIX = "idx:"
    }
}
