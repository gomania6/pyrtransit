package pl.poznan.pyrtransit.domain.routing

/**
 * Единый интерфейс графа расписания для [RaptorEngine].
 * Реализуется как:
 * - [MmapRaptorSchedule] — zero-copy поверх `mmap` (`raptor_engine.bin` + `ui_meta.db`),
 * - [RaptorData] — in-memory массивы (используется в юнит-тестах и fallback-импорте).
 */
interface RaptorSchedule {
    val serviceDateYyyymmdd: Int
    val stopCount: Int
    val patternCount: Int
    val tripCount: Int

    /**
     * Стабильный хэш/версия офлайн-графа GTFS для инвалидации кэша маршрутов
     * при обновлении бинарных данных расписаний или смене расчётной даты.
     */
    val graphVersionHash: Long
        get() {
            var h = 1125899906842597L
            h = 31L * h + serviceDateYyyymmdd
            h = 31L * h + stopCount
            h = 31L * h + patternCount
            h = 31L * h + tripCount
            return h
        }

    val stopIds: Array<String>
    val stopNames: Array<String>
    val stopLats: DoubleArray
    val stopLons: DoubleArray
    val stopZones: Array<String>
    val stopPlatforms: Array<String>
    val stopIdToIndex: Map<String, Int>

    val stopIndicesByNormalizedName: Map<String, IntArray>
    val stopGroupIds: IntArray
    val stopIsRail: BooleanArray
    val stopSameHubCrossModalMinTransferSec: IntArray

    val patternRouteShortName: Array<String>
    val patternRouteType: IntArray
    val patternRouteColor: Array<String?>
    val patternHeadsign: Array<String>
    val patternAgency: Array<String>
        get() = Array(patternCount) { "ZTM" }

    fun patternShapeId(patternIdx: Int): String
    fun patternStopCount(patternIdx: Int): Int
    fun patternStopAt(patternIdx: Int, pos: Int): Int
    fun patternTripStart(patternIdx: Int): Int
    fun patternTripEnd(patternIdx: Int): Int

    fun tripId(tripIdx: Int): String
    fun tripShapeId(tripIdx: Int): String
    fun tripPatternIndex(tripIdx: Int): Int
    fun tripWheelchairAccessible(tripIdx: Int): Int
    fun tripFirstDepartureSec(tripIdx: Int): Int
    fun tripArrivalAt(tripIdx: Int, pos: Int): Int
    fun tripDepartureAt(tripIdx: Int, pos: Int): Int
    fun tripIsOnDemandAt(tripIdx: Int, pos: Int): Boolean
    fun tripCanBoardAt(tripIdx: Int, pos: Int): Boolean
    fun tripCanAlightAt(tripIdx: Int, pos: Int): Boolean

    fun isTripActiveOnTargetDay(tripIdx: Int): Boolean
    fun isTripActiveOnPrevDay(tripIdx: Int): Boolean

    fun stopPatternStart(stopIdx: Int): Int
    fun stopPatternEnd(stopIdx: Int): Int
    fun stopPatternAt(k: Int): Int
    fun stopPatternPosAt(k: Int): Int

    fun transferForbidden(from: Int, to: Int): Boolean = false
    fun footpathStart(stopIdx: Int): Int
    fun footpathEnd(stopIdx: Int): Int
    fun footpathToStopAt(k: Int): Int
    fun footpathWalkSecAt(k: Int): Int
    fun footpathWalkSecAt(k: Int, speedMps: Double): Int = footpathWalkSecAt(k)
    fun footpathDistanceMetersAt(k: Int): Int
    fun footpathHubMinTransferSecAt(k: Int): Int

    val hasOvernightTrips: Boolean

    fun findTripIndex(tripId: String): Int
    fun findSiblingStopIndices(stopId: String): IntArray
    fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double): List<Pair<Int, Double>>
    fun forEachStopWithinRadius(lat: Double, lon: Double, maxMeters: Double, action: (stopIdx: Int, distMeters: Double) -> Unit) {
        for ((idx, dist) in findStopsWithinRadiusCached(lat, lon, maxMeters)) {
            action(idx, dist)
        }
    }
    fun resolveTripDelayArray(tripDelays: Map<String, Int>): IntArray?
    fun liveMaxDelaySec(tripDelays: Map<String, Int>): Int = 0
    fun liveMaxEarlySec(tripDelays: Map<String, Int>): Int = 0
}
