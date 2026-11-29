package pl.poznan.pyrtransit.domain.routing

/**
 * Компактная In-Memory структура расписания на один день на базе примитивных массивов (`IntArray`).
 * Обеспечивает работу алгоритма RAPTOR без единого SQL-запроса во время поиска (< 50 мс).
 */
class RaptorData(
    val serviceDateYyyymmdd: Int,

    // --- Остановки (индексы 0 until stopCount) ---
    val stopCount: Int,
    val stopIds: Array<String>,
    val stopNames: Array<String>,
    val stopLats: DoubleArray,
    val stopLons: DoubleArray,
    val stopZones: Array<String>,
    val stopPlatforms: Array<String>,
    val stopIdToIndex: Map<String, Int>,

    // --- Паттерны маршрутов (уникальная последовательность остановок для route_id) ---
    val patternCount: Int,
    /** Длина = patternCount + 1; остановки паттерна p лежат в patternStops[patternStopOffsets[p] until patternStopOffsets[p+1]] */
    val patternStopOffsets: IntArray,
    val patternStops: IntArray,
    /** Длина = patternCount + 1; рейсы паттерна p лежат в [patternTripOffsets[p] until patternTripOffsets[p+1]], отсортированы по времени отправления */
    val patternTripOffsets: IntArray,
    val patternRouteShortName: Array<String>,
    val patternRouteType: IntArray,
    val patternRouteColor: Array<String?>,
    val patternHeadsign: Array<String>,

    // --- Рейсы (индексы 0 until tripCount) ---
    val tripCount: Int,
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
    val footpathDistanceMeters: IntArray
) {
    fun patternStopCount(patternIdx: Int): Int =
        patternStopOffsets[patternIdx + 1] - patternStopOffsets[patternIdx]

    fun patternStopAt(patternIdx: Int, pos: Int): Int =
        patternStops[patternStopOffsets[patternIdx] + pos]

    fun tripArrivalAt(tripIdx: Int, pos: Int): Int =
        arrivalTimesSec[tripStopTimeOffsets[tripIdx] + pos]

    fun tripDepartureAt(tripIdx: Int, pos: Int): Int =
        departureTimesSec[tripStopTimeOffsets[tripIdx] + pos]

    fun tripIsOnDemandAt(tripIdx: Int, pos: Int): Boolean {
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
    fun tripCanBoardAt(tripIdx: Int, pos: Int): Boolean {
        val idx = tripStopTimeOffsets[tripIdx] + pos
        return idx !in stopTimeOnDemand.indices ||
            (stopTimeOnDemand[idx].toInt() and STOP_TIME_FLAG_NO_PICKUP) == 0
    }

    /** Проверяет GTFS `drop_off_type != 1` (разрешена ли высадка на данной остановке рейса). */
    fun tripCanAlightAt(tripIdx: Int, pos: Int): Boolean {
        val idx = tripStopTimeOffsets[tripIdx] + pos
        return idx !in stopTimeOnDemand.indices ||
            (stopTimeOnDemand[idx].toInt() and STOP_TIME_FLAG_NO_DROP_OFF) == 0
    }

    /** Есть ли в графе ночные рейсы вчерашних суток (`>= 24:00:00`, с префиксом `prev_`). */
    val hasOvernightTrips: Boolean by lazy {
        tripIds.any { it.startsWith(TransitGraphBuilder.OVERNIGHT_TRIP_PREFIX) }
    }

    /** Кэш принадлежности каждой остановки к ж/д станции (по имени/ID или наличию ж/д паттерна) для O(1) проверки в RAPTOR. */
    val stopIsRail: BooleanArray by lazy {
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
    val stopSameHubCrossModalMinTransferSec: IntArray by lazy {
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

    /** Кэш радиусного поиска соседних остановок (убирает повторное сканирование координат). */
    private val nearbyStopsCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Int, Double>>>()

    fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double): List<Pair<Int, Double>> {
        val key = "${Math.round(lat * 100_000.0)}|${Math.round(lon * 100_000.0)}|${maxMeters.toInt()}"
        nearbyStopsCache[key]?.let { return it }

        val latDelta = maxMeters / 111_000.0 + 0.0005
        val lonDelta = maxMeters / 68_000.0 + 0.0005
        val hits = ArrayList<Pair<Int, Double>>(24)
        for (i in 0 until stopCount) {
            val dLat = kotlin.math.abs(stopLats[i] - lat)
            if (dLat > latDelta) continue
            val dLon = kotlin.math.abs(stopLons[i] - lon)
            if (dLon > lonDelta) continue
            val straightDist = pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(
                lat, lon, stopLats[i], stopLons[i]
            )
            if (straightDist <= maxMeters) {
                hits.add(i to straightDist)
            }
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
    val stopIndicesByNormalizedName: Map<String, IntArray> by lazy {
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
    val stopGroupIds: IntArray by lazy {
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

    /**
     * Возвращает все индексы платформ, имеющих то же название, что и [stopId].
     */
    fun findSiblingStopIndices(stopId: String): IntArray {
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
