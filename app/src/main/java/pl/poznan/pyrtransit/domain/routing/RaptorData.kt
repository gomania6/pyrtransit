package pl.poznan.pyrtransit.domain.routing

/**
 * Компактная In-Memory структура расписания на один день на базе примитивных массивов (`IntArray`).
 * Обеспечивает работу алгоритма RAPTOR без единого SQL-запроса во время поиска (< 50 мс).
 */
class RaptorData(
    override val serviceDateYyyymmdd: Int,

    // --- Остановки (индексы 0 until stopCount) ---
    override val stopCount: Int,
    override val stopIds: Array<String>,
    override val stopNames: Array<String>,
    override val stopLats: DoubleArray,
    override val stopLons: DoubleArray,
    override val stopZones: Array<String>,
    override val stopPlatforms: Array<String>,
    override val stopIdToIndex: Map<String, Int>,

    // --- Паттерны маршрутов (уникальная последовательность остановок для route_id) ---
    override val patternCount: Int,
    /** Длина = patternCount + 1; остановки паттерна p лежат в patternStops[patternStopOffsets[p] until patternStopOffsets[p+1]] */
    val patternStopOffsets: IntArray,
    val patternStops: IntArray,
    /** Длина = patternCount + 1; рейсы паттерна p лежат в [patternTripOffsets[p] until patternTripOffsets[p+1]], отсортированы по времени отправления */
    val patternTripOffsets: IntArray,
    override val patternRouteShortName: Array<String>,
    override val patternRouteType: IntArray,
    override val patternRouteColor: Array<String?>,
    override val patternHeadsign: Array<String>,

    // --- Рейсы (индексы 0 until tripCount) ---
    override val tripCount: Int,
    val tripIds: Array<String>,
    val tripShapeIds: Array<String>,
    val tripPatternIndex: IntArray,
    /** GTFS wheelchair_accessible: 0 = unknown, 1 = low-floor, 2 = not accessible */
    val tripWheelchairAccessible: IntArray = IntArray(tripCount),
    /** Длина = tripCount + 1; stop_times рейса t лежат в arrivalTimesSec/departureTimesSec[tripStopTimeOffsets[t] + pos] */
    val tripStopTimeOffsets: IntArray,
    val arrivalTimesSec: IntArray,
    val departureTimesSec: IntArray,
    /** 1 = остановка по требованию (pickup_type=3 или drop_off_type=3) */
    val stopTimeOnDemand: ByteArray = ByteArray(arrivalTimesSec.size),

    // --- Обратный индекс: остановка -> список паттернов, проходящих через неё ---
    /** Длина = stopCount + 1 */
    val stopToPatternOffsets: IntArray,
    val stopToPatterns: IntArray,
    /** Позиция остановки внутри соответствующего паттерна */
    val stopToPatternPos: IntArray,

    // --- Пешие пересадки (Footpaths) ---
    /** Длина = stopCount + 1 */
    val footpathOffsets: IntArray,
    val footpathToStop: IntArray,
    val footpathWalkSec: IntArray,
    val footpathDistanceMeters: IntArray,
    /** Пользовательская версия/хэш графа (опционально для тестов и инвалидации кэша) */
    val customGraphVersionHash: Long? = null
) : RaptorSchedule {
    override val graphVersionHash: Long by lazy {
        customGraphVersionHash ?: run {
            var h = 1125899906842597L
            h = 31L * h + serviceDateYyyymmdd
            h = 31L * h + stopCount
            h = 31L * h + patternCount
            h = 31L * h + tripCount
            h = 31L * h + arrivalTimesSec.size
            h = 31L * h + footpathToStop.size
            if (stopCount > 0) {
                h = 31L * h + stopIds[0].hashCode()
                h = 31L * h + stopIds[stopCount - 1].hashCode()
            }
            if (tripCount > 0) {
                h = 31L * h + tripIds[0].hashCode()
                h = 31L * h + tripIds[tripCount - 1].hashCode()
                h = 31L * h + departureTimesSec[0]
                h = 31L * h + arrivalTimesSec[arrivalTimesSec.lastIndex]
            }
            h
        }
    }
    override fun patternShapeId(patternIdx: Int): String {
        val tStart = patternTripOffsets[patternIdx]
        val tEnd = patternTripOffsets[patternIdx + 1]
        return if (tStart < tEnd) tripShapeIds[tStart] else ""
    }

    override fun patternStopCount(patternIdx: Int): Int =
        patternStopOffsets[patternIdx + 1] - patternStopOffsets[patternIdx]

    override fun patternStopAt(patternIdx: Int, pos: Int): Int =
        patternStops[patternStopOffsets[patternIdx] + pos]

    override fun patternTripStart(patternIdx: Int): Int = patternTripOffsets[patternIdx]
    override fun patternTripEnd(patternIdx: Int): Int = patternTripOffsets[patternIdx + 1]

    override fun tripId(tripIdx: Int): String = tripIds[tripIdx]
    override fun tripShapeId(tripIdx: Int): String = tripShapeIds[tripIdx]
    override fun tripPatternIndex(tripIdx: Int): Int = tripPatternIndex[tripIdx]
    override fun tripWheelchairAccessible(tripIdx: Int): Int = tripWheelchairAccessible[tripIdx]
    override fun tripFirstDepartureSec(tripIdx: Int): Int =
        departureTimesSec[tripStopTimeOffsets[tripIdx]]

    override fun tripArrivalAt(tripIdx: Int, pos: Int): Int =
        arrivalTimesSec[tripStopTimeOffsets[tripIdx] + pos]

    override fun tripDepartureAt(tripIdx: Int, pos: Int): Int =
        departureTimesSec[tripStopTimeOffsets[tripIdx] + pos]

    override fun tripIsOnDemandAt(tripIdx: Int, pos: Int): Boolean {
        val idx = tripStopTimeOffsets[tripIdx] + pos
        if (idx in stopTimeOnDemand.indices && (stopTimeOnDemand[idx].toInt() and STOP_TIME_FLAG_ON_DEMAND) != 0) {
            return true
        }
        val pIdx = tripPatternIndex[tripIdx]
        val sIdx = patternStopAt(pIdx, pos)
        val name = stopNames[sIdx]
        return isOnDemandByName(name)
    }

    /** Проверяет GTFS `pickup_type != 1` (разрешена ли посадка на данной остановке рейса). */
    override fun tripCanBoardAt(tripIdx: Int, pos: Int): Boolean {
        val idx = tripStopTimeOffsets[tripIdx] + pos
        return idx !in stopTimeOnDemand.indices ||
            (stopTimeOnDemand[idx].toInt() and STOP_TIME_FLAG_NO_PICKUP) == 0
    }

    /** Проверяет GTFS `drop_off_type != 1` (разрешена ли высадка на данной остановке рейса). */
    override fun tripCanAlightAt(tripIdx: Int, pos: Int): Boolean {
        val idx = tripStopTimeOffsets[tripIdx] + pos
        return idx !in stopTimeOnDemand.indices ||
            (stopTimeOnDemand[idx].toInt() and STOP_TIME_FLAG_NO_DROP_OFF) == 0
    }

    override fun isTripActiveOnTargetDay(tripIdx: Int): Boolean = true
    override fun isTripActiveOnPrevDay(tripIdx: Int): Boolean = false

    override fun stopPatternStart(stopIdx: Int): Int = stopToPatternOffsets[stopIdx]
    override fun stopPatternEnd(stopIdx: Int): Int = stopToPatternOffsets[stopIdx + 1]
    override fun stopPatternAt(k: Int): Int = stopToPatterns[k]
    override fun stopPatternPosAt(k: Int): Int = stopToPatternPos[k]

    override fun footpathStart(stopIdx: Int): Int = footpathOffsets[stopIdx]
    override fun footpathEnd(stopIdx: Int): Int = footpathOffsets[stopIdx + 1]
    override fun footpathToStopAt(k: Int): Int = footpathToStop[k]
    override fun footpathWalkSecAt(k: Int): Int = footpathWalkSec[k]
    override fun footpathDistanceMetersAt(k: Int): Int = footpathDistanceMeters[k]
    override fun footpathHubMinTransferSecAt(k: Int): Int = footpathHubMinTransferSec[k]

    /** Есть ли в графе ночные рейсы вчерашних суток (`>= 24:00:00`, с префиксом `prev_`). */
    override val hasOvernightTrips: Boolean by lazy {
        tripIds.any { it.startsWith(TransitGraphBuilder.OVERNIGHT_TRIP_PREFIX) }
    }

    /** Кэш принадлежности каждой остановки к ж/д станции (по имени/ID или наличию ж/д паттерна) для O(1) проверки в RAPTOR. */
    override val stopIsRail: BooleanArray by lazy {
        BooleanArray(stopCount) { i ->
            if (PoznanHubTransferMatrix.isRailStationStop(stopIds[i], stopNames[i])) {
                true
            } else if (i + 1 < stopToPatternOffsets.size) {
                var hasRailPattern = false
                val pStart = stopToPatternOffsets[i]
                val pEnd = stopToPatternOffsets[i + 1]
                for (k in pStart until pEnd) {
                    val rType = patternRouteType[stopToPatterns[k]]
                    if (rType == 2 || rType == 100 || rType == 109) {
                        hasRailPattern = true
                        break
                    }
                }
                hasRailPattern
            } else {
                false
            }
        }
    }

    /** Кэш минимального времени межмодальной пересадки внутри одного узла (трамвай <-> автобус/ж/д). */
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

    /** Предвычисленная матрица Познаньских пересадочных узлов для всех рёбер `footpaths` за O(1). */
    val footpathHubMinTransferSec: IntArray by lazy {
        val arr = IntArray(footpathToStop.size)
        for (s in 0 until stopCount) {
            val fromId = stopIds[s]
            val fromName = stopNames[s]
            val fpStart = footpathOffsets[s]
            val fpEnd = footpathOffsets[s + 1]
            for (f in fpStart until fpEnd) {
                val toStop = footpathToStop[f]
                arr[f] = PoznanHubTransferMatrix.minTransferSeconds(
                    fromStopId = fromId,
                    fromStopName = fromName,
                    toStopId = stopIds[toStop],
                    toStopName = stopNames[toStop],
                    distanceMeters = footpathDistanceMeters[f]
                ) ?: 0
            }
        }
        arr
    }

    /**
     * Прогревает все предвычисленные индексы графа при загрузке, чтобы поисковый проход
     * не тратил время на ленивую инициализацию на первом запросе.
     */
    fun warmUpInMemoryIndexes() {
        stopIndicesByNormalizedName
        stopGroupIds
        tripIdToIndex
        stopIsRail
        stopSameHubCrossModalMinTransferSec
        footpathHubMinTransferSec
        hasOvernightTrips
    }

    private val latSortedIndices: IntArray by lazy {
        Array(stopCount) { it }
            .apply { sortWith(compareBy<Int>({ stopLats[it] }, { stopLons[it] }, { it })) }
            .toIntArray()
    }

    private val latSortedLats: DoubleArray by lazy {
        val idxs = latSortedIndices
        DoubleArray(stopCount) { stopLats[idxs[it]] }
    }

    private val latSortedLons: DoubleArray by lazy {
        val idxs = latSortedIndices
        DoubleArray(stopCount) { stopLons[idxs[it]] }
    }

    override fun forEachStopWithinRadius(
        lat: Double,
        lon: Double,
        maxMeters: Double,
        action: (stopIdx: Int, distMeters: Double) -> Unit
    ) {
        if (stopCount == 0 || maxMeters < 0.0) return
        val latDelta = maxMeters / pl.poznan.pyrtransit.data.gtfs.GeoUtils.METERS_PER_DEG_LAT
        val minLat = lat - latDelta
        val maxLat = lat + latDelta
        val maxDistSq = maxMeters * maxMeters

        var lo = 0
        var hi = stopCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (latSortedLats[mid] < minLat) lo = mid + 1 else hi = mid
        }

        var pos = lo
        while (pos < stopCount) {
            val candLat = latSortedLats[pos]
            if (candLat > maxLat) break
            val candLon = latSortedLons[pos]
            val distSq = pl.poznan.pyrtransit.data.gtfs.GeoUtils.fastFlatDistanceSqMeters(lat, lon, candLat, candLon)
            if (distSq <= maxDistSq) {
                action(latSortedIndices[pos], kotlin.math.sqrt(distSq))
            }
            pos++
        }
    }

    /** Кэш радиусного поиска соседних остановок (убирает повторное сканирование координат). */
    private val nearbyStopsCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Int, Double>>>()

    override fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double): List<Pair<Int, Double>> {
        val key = "${Math.round(lat * 100_000.0)}|${Math.round(lon * 100_000.0)}|${maxMeters.toInt()}"
        nearbyStopsCache[key]?.let { return it }

        val hits = ArrayList<Pair<Int, Double>>(24)
        forEachStopWithinRadius(lat, lon, maxMeters) { idx, dist ->
            hits.add(idx to dist)
        }
        if (nearbyStopsCache.size > 256) {
            nearbyStopsCache.clear()
        }
        nearbyStopsCache[key] = hits
        return hits
    }

    private fun isOnDemandByName(name: String): Boolean {
        val lower = name.lowercase(java.util.Locale.ROOT)
        return lower.contains("n/ż") ||
            lower.contains("n/z") ||
            lower.contains("(nż)") ||
            lower.contains(" nż") ||
            lower.contains("na żądanie")
    }

    /**
     * Группировка всех платформ с одинаковым названием (например, все перроны "Rondo Kaponiera")
     * в один массив индексов для бесшовного поиска Пункт А -> Пункт Б.
     */
    override val stopIndicesByNormalizedName: Map<String, IntArray> by lazy {
        val grouped = LinkedHashMap<String, MutableList<Int>>(stopCount / 2 + 1)
        for (i in 0 until stopCount) {
            val key = normalizeStopName(stopNames[i])
            grouped.getOrPut(key) { ArrayList(2) }.add(i)
        }
        grouped.mapValues { (_, list) -> list.toIntArray() }
    }

    /**
     * Идентификатор логической группы остановки (0..G-1) для каждого `stopIdx`:
     * все платформы одного узла (например, все перроны "Rondo Kaponiera") получают один и тот же ID.
     * Используется в RAPTOR за O(1), чтобы запретить абсурдную поездку между платформами одной остановки.
     */
    override val stopGroupIds: IntArray by lazy {
        val ids = IntArray(stopCount)
        var groupId = 0
        for (indices in stopIndicesByNormalizedName.values) {
            for (idx in indices) {
                ids[idx] = groupId
            }
            groupId++
        }
        ids
    }

    /** Быстрый O(1)-индекс `tripId -> tripIdx` (вместо линейного сканирования `tripIds.indexOf`). */
    val tripIdToIndex: Map<String, Int> by lazy {
        HashMap<String, Int>(tripCount * 2).apply {
            for (i in 0 until tripCount) {
                put(tripIds[i], i)
            }
        }
    }

    override fun findTripIndex(tripId: String): Int = tripIdToIndex[tripId] ?: -1

    override fun resolveTripDelayArray(tripDelays: Map<String, Int>): IntArray? {
        if (tripDelays.isEmpty()) return null
        val arr = IntArray(tripCount)
        for ((id, delay) in tripDelays) {
            val idx = tripIdToIndex[id]
            if (idx != null) {
                arr[idx] = delay
            }
            val prevIdx = tripIdToIndex["${TransitGraphBuilder.OVERNIGHT_TRIP_PREFIX}$id"]
            if (prevIdx != null) {
                arr[prevIdx] = delay
            }
        }
        return arr
    }

    override fun liveMaxDelaySec(tripDelays: Map<String, Int>): Int {
        if (tripDelays.isEmpty()) return 0
        var maxD = 0
        for (d in tripDelays.values) {
            if (d > maxD) maxD = d
        }
        return maxD.coerceIn(0, pl.poznan.pyrtransit.config.RoutingConfig.MAX_EXPECTED_DELAY_SEC)
    }

    override fun liveMaxEarlySec(tripDelays: Map<String, Int>): Int {
        if (tripDelays.isEmpty()) return 0
        var maxE = 0
        for (d in tripDelays.values) {
            if (-d > maxE) maxE = -d
        }
        return maxE.coerceIn(0, pl.poznan.pyrtransit.config.RoutingConfig.EARLY_DEPARTURE_ALLOWANCE_SEC)
    }

    /**
     * Возвращает все индексы платформ, имеющих то же название, что и [stopId].
     */
    override fun findSiblingStopIndices(stopId: String): IntArray {
        val idx = stopIdToIndex[stopId] ?: return IntArray(0)
        val key = normalizeStopName(stopNames[idx])
        return stopIndicesByNormalizedName[key] ?: intArrayOf(idx)
    }

    companion object {
        const val STOP_TIME_FLAG_ON_DEMAND = 0x01
        const val STOP_TIME_FLAG_NO_PICKUP = 0x02
        const val STOP_TIME_FLAG_NO_DROP_OFF = 0x04

        private val ON_DEMAND_SUFFIX_REGEX = Regex("\\s*(?:\\(n/?[zż]\\)|n/[zż]|na\\s+żądanie|na\\s+zadanie)\\s*$")

        fun normalizeStopName(name: String): String {
            val folded = TextSearchUtils.foldDiacritics(name)
            return ON_DEMAND_SUFFIX_REGEX.replace(folded, "")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }
}
