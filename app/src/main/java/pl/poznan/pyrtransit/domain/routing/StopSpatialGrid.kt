package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Компактная 2D пространственная сетка (CSR bucket index, шаг ~500 м) для поиска остановок
 * в радиусе без `O(N)` сканирования всех остановок и без аллокаций (`Pair`/`HashMap`) на запросе.
 */
class StopSpatialGrid(
    private val stopLats: DoubleArray,
    private val stopLons: DoubleArray
) {
    private val stopCount: Int = stopLats.size
    private val useGrid: Boolean
    private val minLatCell: Int
    private val minLonCell: Int
    private val latCols: Int
    private val lonCols: Int
    private val cellOffsets: IntArray
    private val cellStops: IntArray

    init {
        if (stopCount < MIN_STOPS_FOR_GRID) {
            useGrid = false
            minLatCell = 0
            minLonCell = 0
            latCols = 0
            lonCols = 0
            cellOffsets = IntArray(0)
            cellStops = IntArray(0)
        } else {
            var minLatC = Int.MAX_VALUE
            var maxLatC = Int.MIN_VALUE
            var minLonC = Int.MAX_VALUE
            var maxLonC = Int.MIN_VALUE
            for (i in 0 until stopCount) {
                val lc = latCell(stopLats[i])
                val nc = lonCell(stopLons[i])
                if (lc < minLatC) minLatC = lc
                if (lc > maxLatC) maxLatC = lc
                if (nc < minLonC) minLonC = nc
                if (nc > maxLonC) maxLonC = nc
            }
            val rSpan = (maxLatC - minLatC + 1).toLong()
            val cSpan = (maxLonC - minLonC + 1).toLong()
            val totalCellsLong = rSpan * cSpan
            if (rSpan <= 0L || cSpan <= 0L || totalCellsLong > MAX_GRID_CELLS) {
                useGrid = false
                minLatCell = 0
                minLonCell = 0
                latCols = 0
                lonCols = 0
                cellOffsets = IntArray(0)
                cellStops = IntArray(0)
            } else {
                useGrid = true
                minLatCell = minLatC
                minLonCell = minLonC
                latCols = rSpan.toInt()
                lonCols = cSpan.toInt()
                val totalCells = totalCellsLong.toInt()
                val counts = IntArray(totalCells)
                for (i in 0 until stopCount) {
                    val cellIdx = (latCell(stopLats[i]) - minLatC) * lonCols + (lonCell(stopLons[i]) - minLonC)
                    counts[cellIdx]++
                }
                val offsets = IntArray(totalCells + 1)
                var sum = 0
                for (c in 0 until totalCells) {
                    offsets[c] = sum
                    sum += counts[c]
                }
                offsets[totalCells] = sum
                val stopsArr = IntArray(stopCount)
                val cursor = offsets.copyOf(totalCells)
                for (i in 0 until stopCount) {
                    val cellIdx = (latCell(stopLats[i]) - minLatC) * lonCols + (lonCell(stopLons[i]) - minLonC)
                    stopsArr[cursor[cellIdx]++] = i
                }
                cellOffsets = offsets
                cellStops = stopsArr
            }
        }
    }

    fun forEachStopWithinRadius(
        lat: Double,
        lon: Double,
        maxMeters: Double,
        action: (stopIdx: Int, distMeters: Double) -> Unit
    ) {
        if (stopCount == 0 || maxMeters < 0.0) return
        val maxDistSq = maxMeters * maxMeters
        if (!useGrid) {
            for (i in 0 until stopCount) {
                val distSq = GeoUtils.fastFlatDistanceSqMeters(lat, lon, stopLats[i], stopLons[i])
                if (distSq <= maxDistSq) {
                    action(i, sqrt(distSq))
                }
            }
            return
        }

        val latDelta = maxMeters / GeoUtils.METERS_PER_DEG_LAT
        val lonDelta = maxMeters / (GeoUtils.METERS_PER_DEG_LAT * GeoUtils.POZNAN_COS_LAT)
        val rMin = (latCell(lat - latDelta) - minLatCell).coerceIn(0, latCols - 1)
        val rMax = (latCell(lat + latDelta) - minLatCell).coerceIn(0, latCols - 1)
        val cMin = (lonCell(lon - lonDelta) - minLonCell).coerceIn(0, lonCols - 1)
        val cMax = (lonCell(lon + lonDelta) - minLonCell).coerceIn(0, lonCols - 1)

        // Если точка полностью вне сетки за пределами радиуса — ранний выход
        if (latCell(lat + latDelta) < minLatCell || latCell(lat - latDelta) >= minLatCell + latCols) return
        if (lonCell(lon + lonDelta) < minLonCell || lonCell(lon - lonDelta) >= minLonCell + lonCols) return

        for (r in rMin..rMax) {
            val rowBase = r * lonCols
            for (c in cMin..cMax) {
                val cellIdx = rowBase + c
                val start = cellOffsets[cellIdx]
                val end = cellOffsets[cellIdx + 1]
                for (p in start until end) {
                    val sIdx = cellStops[p]
                    val distSq = GeoUtils.fastFlatDistanceSqMeters(lat, lon, stopLats[sIdx], stopLons[sIdx])
                    if (distSq <= maxDistSq) {
                        action(sIdx, sqrt(distSq))
                    }
                }
            }
        }
    }

    @PublishedApi
    internal fun latCell(lat: Double): Int = floor(lat / CELL_LAT_DEG).toInt()

    @PublishedApi
    internal fun lonCell(lon: Double): Int = floor(lon / CELL_LON_DEG).toInt()

    companion object {
        // ~500 м по широте и долготе на широте Познани (52.4°N)
        private const val CELL_LAT_DEG = 0.0045
        private const val CELL_LON_DEG = 0.0075
        private const val MIN_STOPS_FOR_GRID = 64
        private const val MAX_GRID_CELLS = 250_000L
    }
}
