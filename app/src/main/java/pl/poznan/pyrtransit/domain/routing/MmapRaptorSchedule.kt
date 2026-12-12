package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.gtfs.ServiceCalendarResolver
import pl.poznan.pyrtransit.data.local.RouteUiRow
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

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

    private val isSortedByLat: Boolean = run {
        var sorted = true
        for (i in 1 until stopLats.size) {
            if (stopLats[i] < stopLats[i - 1]) {
                sorted = false
                break
            }
        }
        sorted
    }

    private val latSortedIndices: IntArray? = if (isSortedByLat) {
        null
    } else {
        Array(stops.size) { it }
            .apply { sortWith(compareBy<Int>({ stopLats[it] }, { stopLons[it] }, { it })) }
            .toIntArray()
    }

    private val latSortedLats: DoubleArray = if (isSortedByLat) {
        stopLats
    } else {
        val idxs = latSortedIndices!!
        DoubleArray(idxs.size) { stopLats[idxs[it]] }
    }

    private val latSortedLons: DoubleArray = if (isSortedByLat) {
        stopLons
    } else {
        val idxs = latSortedIndices!!
        DoubleArray(idxs.size) { stopLons[idxs[it]] }
    }

    fun forEachStopWithinRadius(
        lat: Double,
        lon: Double,
        maxMeters: Double,
        action: (stopIdx: Int, distMeters: Double) -> Unit
    ) {
        val n = latSortedLats.size
        if (n == 0 || maxMeters < 0.0) return
        val latDelta = maxMeters / GeoUtils.METERS_PER_DEG_LAT
        val minLat = lat - latDelta
        val maxLat = lat + latDelta
        val maxDistSq = maxMeters * maxMeters

        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (latSortedLats[mid] < minLat) lo = mid + 1 else hi = mid
        }

        val sortedIdx = latSortedIndices
        var pos = lo
        while (pos < n) {
            val candLat = latSortedLats[pos]
            if (candLat > maxLat) break
            val candLon = latSortedLons[pos]
            val distSq = GeoUtils.fastFlatDistanceSqMeters(lat, lon, candLat, candLon)
            if (distSq <= maxDistSq) {
                val origStopIdx = sortedIdx?.get(pos) ?: pos
                action(origStopIdx, sqrt(distSq))
            }
            pos++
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
    override val serviceDateYyyymmdd: Int,
    val includeTargetDay: Boolean = true
) : RaptorSchedule {

    override val stopCount: Int = store.numStops
    override val patternCount: Int = store.numPatterns
    override val tripCount: Int = store.numTrips

    override val graphVersionHash: Long by lazy {
        var h = 1125899906842597L
        h = 31L * h + store.crc32
        h = 31L * h + store.baseEpochDay
        h = 31L * h + dayOffset
        h = 31L * h + serviceDateYyyymmdd
        h = 31L * h + store.numStops
        h = 31L * h + store.numPatterns
        h = 31L * h + store.numTrips
        h = 31L * h + store.numStopTimes
        h = 31L * h + store.file.length()
        h = 31L * h + store.file.lastModified()
        h
    }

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
        if (includeTargetDay && dayOffset in 0..63) {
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

    override fun forEachStopWithinRadius(
        lat: Double,
        lon: Double,
        maxMeters: Double,
        action: (stopIdx: Int, distMeters: Double) -> Unit
    ) {
        uiCache.forEachStopWithinRadius(lat, lon, maxMeters, action)
    }

    override fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double): List<Pair<Int, Double>> {
        val key = "${Math.round(lat * 100_000.0)}|${Math.round(lon * 100_000.0)}|${maxMeters.toInt()}"
        nearbyStopsCache[key]?.let { return it }

        val hits = ArrayList<Pair<Int, Double>>(24)
        uiCache.forEachStopWithinRadius(lat, lon, maxMeters) { idx, dist ->
            hits.add(idx to dist)
        }
        if (nearbyStopsCache.size > 256) nearbyStopsCache.clear()
        nearbyStopsCache[key] = hits
        return hits
    }

    override fun resolveTripDelayArray(tripDelays: Map<String, Int>): IntArray? {
        if (tripDelays.isEmpty()) return null
        if (store.isBoundToBackgroundMap(tripDelays)) {
            return store.rtDelaysSec
        }
        store.applyLiveDelays(tripDelays)
        return store.rtDelaysSec
    }

    override fun liveMaxDelaySec(tripDelays: Map<String, Int>): Int {
        if (tripDelays.isEmpty()) return 0
        if (!store.isBoundToBackgroundMap(tripDelays)) {
            store.applyLiveDelays(tripDelays)
        }
        return store.maxLiveDelaySec
    }

    override fun liveMaxEarlySec(tripDelays: Map<String, Int>): Int {
        if (tripDelays.isEmpty()) return 0
        if (!store.isBoundToBackgroundMap(tripDelays)) {
            store.applyLiveDelays(tripDelays)
        }
        return store.maxLiveEarlySec
    }

    /**
     * Быстрая проверка покрытия календарной даты [targetDate] базовым `mmap`-хранилищем.
     */
    fun hasServiceForDate(targetDate: LocalDate): Boolean =
        store.hasServiceForDate(targetDate)

    /**
     * Быстрая проверка покрытия даты [targetDate] с учётом ночного окна `00:00–04:00`
     * (при [timeOfDaySec] в `[0, 04:00)` дополнительно проверяет активные рейсы на [targetDate.minusDays(1)]).
     */
    fun hasServiceForDate(targetDate: LocalDate, timeOfDaySec: Int?): Boolean {
        val isNight = timeOfDaySec != null && RaptorBinaryStore.isNightWindowSec(timeOfDaySec)
        return store.coversDate(targetDate, requirePrevDayForNight = isNight)
    }

    /**
     * Проверяет, содержит ли хранилище активные рейсы за предыдущие сутки `targetDate - 1`
     * (для ночных `prev_`-рейсов после полуночи `24:00+`).
     */
    fun hasOvernightServiceFromPreviousDay(targetDate: LocalDate): Boolean =
        store.hasServiceForDate(targetDate.minusDays(1))

    companion object {
        const val TRIP_IDX_PREFIX = "idx:"

        /**
         * Быстрая проверка покрытия даты [targetDate] для произвольного [RaptorBinaryStore]
         * с опциональной проверкой вчерашних ночных рейсов в окне `00:00–04:00`.
         */
        fun hasServiceForDate(
            store: RaptorBinaryStore,
            targetDate: LocalDate,
            timeOfDaySec: Int? = null
        ): Boolean {
            val isNight = timeOfDaySec != null && RaptorBinaryStore.isNightWindowSec(timeOfDaySec)
            return store.coversDate(targetDate, requirePrevDayForNight = isNight)
        }
    }
}

enum class ScheduleSlotKind {
    CURRENT,
    PREVIOUS
}

data class ScheduleSlotBundle(
    val kind: ScheduleSlotKind,
    val store: RaptorBinaryStore,
    val uiCache: UiMetaCache
)

/**
 * Результат выбора активного слота расписания на конкретную дату [searchDate] и время суток:
 * - [primarySchedule] — основной [MmapRaptorSchedule] для [searchDate] (`current` или `previous`),
 * - [overnightComplementSchedule] — опциональный дополнительный [MmapRaptorSchedule] из `previous`
 *   для ночного окна `00:00–04:00` переходного дня (когда `current` начинается с `searchDate`,
 *   а вчерашние ночные `24:00+` рейсы остались только в `previous`).
 */
data class SelectedScheduleForDate(
    val slotKind: ScheduleSlotKind,
    val primarySchedule: MmapRaptorSchedule,
    val overnightComplementSchedule: MmapRaptorSchedule? = null
)

/**
 * Бесшовный селектор двухслотового расписания (`current` + `previous`) по дате и времени суток:
 * - Если основной `raptor_engine.bin` покрывает `searchDate` (и `searchDate - 1` в ночном окне `00:00–04:00`) — выбирает его.
 * - Если основной файл начинается с завтрашнего дня, а резервный `raptor_engine_prev.bin` покрывает `searchDate` — выбирает `previous`.
 * - Для поиска на завтра и далее автоматически переключается на новый `raptor_engine.bin`.
 */
object DualSlotScheduleSelector {

    fun selectSlot(
        current: ScheduleSlotBundle?,
        previous: ScheduleSlotBundle?,
        searchDate: LocalDate,
        timeOfDaySec: Int? = null
    ): ScheduleSlotBundle? {
        val isNight = timeOfDaySec != null && RaptorBinaryStore.isNightWindowSec(timeOfDaySec)

        // 1. Основной слот полностью покрывает дату (и вчерашний день в ночном окне 00:00–04:00)
        if (current != null && current.store.coversDate(searchDate, requirePrevDayForNight = isNight)) {
            return current
        }
        // 2. Резервный слот полностью покрывает дату (и вчерашний день в ночном окне)
        if (previous != null && previous.store.coversDate(searchDate, requirePrevDayForNight = isNight)) {
            return previous
        }
        // 3. Основной слот покрывает саму дату searchDate (например, 01:00 переходного дня)
        if (current != null && current.store.hasServiceForDate(searchDate)) {
            return current
        }
        // 4. Резервный слот покрывает саму дату searchDate
        if (previous != null && previous.store.hasServiceForDate(searchDate)) {
            return previous
        }
        // 5. Ночное окно 00:00–04:00: даже если ни один слот не покрывает searchDate напрямую,
        //    резервный слот может содержать вчерашние ночные prev_-рейсы (24:00+)
        if (isNight && previous != null && previous.store.hasServiceForDate(searchDate.minusDays(1))) {
            return previous
        }
        return null
    }

    fun selectSchedule(
        current: ScheduleSlotBundle?,
        previous: ScheduleSlotBundle?,
        searchDate: LocalDate,
        timeOfDaySec: Int? = null
    ): SelectedScheduleForDate? {
        val chosen = selectSlot(current, previous, searchDate, timeOfDaySec) ?: return null
        val dateInt = ServiceCalendarResolver.toYyyymmdd(searchDate)
        val primaryOffset = chosen.store.dayOffsetFor(searchDate)
        val primarySchedule = MmapRaptorSchedule(
            store = chosen.store,
            dayOffset = primaryOffset,
            uiCache = chosen.uiCache,
            serviceDateYyyymmdd = dateInt
        )

        val isNight = timeOfDaySec != null && RaptorBinaryStore.isNightWindowSec(timeOfDaySec)
        val overnightComplement = if (
            isNight &&
            chosen.kind == ScheduleSlotKind.CURRENT &&
            !chosen.store.hasServiceForDate(searchDate.minusDays(1)) &&
            previous != null &&
            previous.store.hasServiceForDate(searchDate.minusDays(1)) &&
            previous.store.hasOvernightServiceForDate(searchDate.minusDays(1))
        ) {
            val prevDayOffset = previous.store.dayOffsetFor(searchDate)
            if (prevDayOffset in 1..63) {
                MmapRaptorSchedule(
                    store = previous.store,
                    dayOffset = prevDayOffset,
                    uiCache = previous.uiCache,
                    serviceDateYyyymmdd = dateInt,
                    includeTargetDay = false
                )
            } else {
                null
            }
        } else {
            null
        }

        return SelectedScheduleForDate(
            slotKind = chosen.kind,
            primarySchedule = primarySchedule,
            overnightComplementSchedule = overnightComplement
        )
    }
}
