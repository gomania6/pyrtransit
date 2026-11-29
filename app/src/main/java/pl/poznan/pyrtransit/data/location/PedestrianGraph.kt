package pl.poznan.pyrtransit.data.location

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

data class PedestrianGraphRoute(
    val points: List<Pair<Double, Double>>,
    val distanceMeters: Int
)

/**
 * Компактный офлайн-граф пешеходных дорожек, тротуаров и переходов OSM (формат `PTWG` v1).
 *
 * Хранит геометрию и CSR-смежность в плоских примитивных массивах (`IntArray`/`ShortArray`)
 * и пространственный индекс ячеек (`0.002°`), обеспечивая A*-маршрутизацию за 1–5 мс без
 * обращения к сети и без аллокаций узлов.
 */
class PedestrianGraph internal constructor(
    val nodeCount: Int,
    val directedEdgeCount: Int,
    private val minLatE6: Int,
    private val minLonE6: Int,
    private val cellSizeE6: Int,
    private val gridRows: Int,
    private val gridCols: Int,
    private val latE6: IntArray,
    private val lonE6: IntArray,
    private val adjOffsets: IntArray,
    private val edgeTo: IntArray,
    private val edgeDistMeters: ShortArray,
    private val cellOffsets: IntArray,
    private val cellNodeIds: IntArray
) {

    fun nodeLat(nodeId: Int): Double = latE6[nodeId] / 1_000_000.0
    fun nodeLon(nodeId: Int): Double = lonE6[nodeId] / 1_000_000.0

    /**
     * Находит ближайший узел пешеходного графа в радиусе [maxRadiusMeters] за O(1) по сетке ячеек.
     */
    fun findNearestNode(
        lat: Double,
        lon: Double,
        maxRadiusMeters: Double = 320.0
    ): Pair<Int, Double>? {
        if (nodeCount == 0 || cellSizeE6 <= 0) return null
        val targetLatE6 = (lat * 1_000_000.0).roundToInt()
        val targetLonE6 = (lon * 1_000_000.0).roundToInt()
        val centerRow = ((targetLatE6 - minLatE6) / cellSizeE6).coerceIn(0, gridRows - 1)
        val centerCol = ((targetLonE6 - minLonE6) / cellSizeE6).coerceIn(0, gridCols - 1)

        val cellMetersLat = (cellSizeE6 / 1_000_000.0) * 111_132.0
        val cellMetersLon = (cellSizeE6 / 1_000_000.0) * 111_412.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.2)
        val maxRing = ceil(maxRadiusMeters / minOf(cellMetersLat, cellMetersLon)).toInt().coerceIn(1, 5)

        var bestNode = -1
        var bestDist = maxRadiusMeters + 1e-6

        for (ring in 0..maxRing) {
            val rMin = (centerRow - ring).coerceAtLeast(0)
            val rMax = (centerRow + ring).coerceAtMost(gridRows - 1)
            val cMin = (centerCol - ring).coerceAtLeast(0)
            val cMax = (centerCol + ring).coerceAtMost(gridCols - 1)

            for (r in rMin..rMax) {
                for (c in cMin..cMax) {
                    if (ring > 0 && r != rMin && r != rMax && c != cMin && c != cMax) continue
                    val cellIdx = r * gridCols + c
                    val start = cellOffsets[cellIdx]
                    val end = cellOffsets[cellIdx + 1]
                    for (i in start until end) {
                        val nid = cellNodeIds[i]
                        val d = GeoUtils.haversineMeters(lat, lon, nodeLat(nid), nodeLon(nid))
                        if (d < bestDist) {
                            bestDist = d
                            bestNode = nid
                        }
                    }
                }
            }
            if (bestNode != -1 && bestDist <= ring * minOf(cellMetersLat, cellMetersLon) * 0.85) {
                break
            }
        }

        return if (bestNode != -1) bestNode to bestDist else null
    }

    /**
     * Выполняет быстрый A*-поиск кратчайшего пешеходного пути по реальным дорожкам и тротуарам OSM.
     */
    fun routeAStar(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        maxSnapMeters: Double = 320.0,
        maxGraphDistMeters: Double = 4_000.0,
        maxExpandedNodes: Int = 24_000
    ): PedestrianGraphRoute? {
        val straight = GeoUtils.haversineMeters(fromLat, fromLon, toLat, toLon)
        if (straight < 15.0) {
            return PedestrianGraphRoute(
                points = listOf(fromLat to fromLon, toLat to toLon),
                distanceMeters = straight.roundToInt().coerceAtLeast(1)
            )
        }
        if (straight > maxGraphDistMeters) return null

        val startSnap = findNearestNode(fromLat, fromLon, maxSnapMeters) ?: return null
        val goalSnap = findNearestNode(toLat, toLon, maxSnapMeters) ?: return null
        val startNode = startSnap.first
        val goalNode = goalSnap.first

        if (startNode == goalNode) {
            val pts = ArrayList<Pair<Double, Double>>(3)
            pts.add(fromLat to fromLon)
            if (startSnap.second > 8.0 && goalSnap.second > 8.0) {
                pts.add(nodeLat(startNode) to nodeLon(startNode))
            }
            pts.add(toLat to toLon)
            val totalDist = (startSnap.second + goalSnap.second).roundToInt().coerceAtLeast(straight.roundToInt())
            return PedestrianGraphRoute(points = pts, distanceMeters = totalDist)
        }

        val goalLat = nodeLat(goalNode)
        val goalLon = nodeLon(goalNode)
        val metersPerDegLat = 111_132.92
        val metersPerDegLon = 111_412.84 * cos(Math.toRadians((fromLat + toLat) * 0.5))

        fun heuristic(nid: Int): Float {
            val dy = (goalLat - nodeLat(nid)) * metersPerDegLat
            val dx = (goalLon - nodeLon(nid)) * metersPerDegLon
            return hypot(dx, dy).toFloat()
        }

        val gScore = PrimitiveIntFloatMap(initialCapacity = 1024)
        val parent = PrimitiveIntIntMap(initialCapacity = 1024)
        val heap = PrimitiveMinHeap(initialCapacity = 1024)

        gScore.put(startNode, 0f)
        heap.push(startNode, heuristic(startNode))

        val distLimit = minOf(maxGraphDistMeters.toFloat(), (straight * 3.2 + 700.0).toFloat())
        var expanded = 0
        var found = false

        while (!heap.isEmpty() && expanded < maxExpandedNodes) {
            val curr = heap.popNode()
            val currF = heap.lastPoppedPriority
            val currG = gScore.getOrDefault(curr, Float.POSITIVE_INFINITY)
            if (currG == Float.POSITIVE_INFINITY) continue
            // Пропускаем устаревшие дубликаты в куче
            if (currF > currG + heuristic(curr) + 1.0f) continue

            if (curr == goalNode) {
                found = true
                break
            }
            expanded++

            val eStart = adjOffsets[curr]
            val eEnd = adjOffsets[curr + 1]
            for (e in eStart until eEnd) {
                val next = edgeTo[e]
                val w = (edgeDistMeters[e].toInt() and 0xFFFF).toFloat()
                val tentativeG = currG + w
                if (tentativeG > distLimit) continue
                val prevG = gScore.getOrDefault(next, Float.POSITIVE_INFINITY)
                if (tentativeG + 0.01f < prevG) {
                    gScore.put(next, tentativeG)
                    parent.put(next, curr)
                    heap.push(next, tentativeG + heuristic(next))
                }
            }
        }

        if (!found) return null

        val graphDist = gScore.getOrDefault(goalNode, Float.POSITIVE_INFINITY)
        if (!graphDist.isFinite()) return null

        // Восстанавливаем цепочку узлов от цели к старту
        val reversedPath = ArrayList<Int>(64)
        var cur = goalNode
        reversedPath.add(cur)
        var guard = 0
        while (cur != startNode && guard < 10_000) {
            cur = parent.getOrDefault(cur, -1)
            if (cur == -1) return null
            reversedPath.add(cur)
            guard++
        }
        if (cur != startNode) return null

        val points = ArrayList<Pair<Double, Double>>(reversedPath.size + 2)
        if (startSnap.second > 5.0) {
            points.add(fromLat to fromLon)
        }
        for (i in reversedPath.lastIndex downTo 0) {
            val nid = reversedPath[i]
            points.add(nodeLat(nid) to nodeLon(nid))
        }
        if (goalSnap.second > 5.0) {
            points.add(toLat to toLon)
        }
        if (points.size < 2) {
            points.clear()
            points.add(fromLat to fromLon)
            points.add(toLat to toLon)
        }

        val totalMeters = (startSnap.second + graphDist + goalSnap.second)
            .roundToInt()
            .coerceAtLeast(straight.roundToInt().coerceAtLeast(1))
        return PedestrianGraphRoute(points = points, distanceMeters = totalMeters)
    }

    /**
     * Одним проходом ограниченного Дейкстры от `(fromLat, fromLon)` вычисляет реальные
     * расстояния по тротуарам/переходам OSM до всех целевых остановок [targets].
     * Для недостижимых точек возвращает `-1`.
     */
    fun computeWalkDistancesToTargets(
        fromLat: Double,
        fromLon: Double,
        targets: List<Pair<Double, Double>>,
        maxGraphDistMeters: Double = 1_600.0,
        maxSnapMeters: Double = 320.0,
        maxExpandedNodes: Int = 32_000
    ): IntArray {
        val result = IntArray(targets.size) { -1 }
        if (targets.isEmpty() || nodeCount == 0) return result

        val straights = DoubleArray(targets.size) { idx ->
            GeoUtils.haversineMeters(fromLat, fromLon, targets[idx].first, targets[idx].second)
        }
        val startSnap = findNearestNode(fromLat, fromLon, maxSnapMeters)
        if (startSnap == null) {
            for (idx in targets.indices) {
                if (straights[idx] < 15.0) {
                    result[idx] = straights[idx].roundToInt().coerceAtLeast(1)
                }
            }
            return result
        }

        val startNode = startSnap.first
        val targetSnaps = arrayOfNulls<Pair<Int, Double>>(targets.size)
        val neededTargetNodes = HashSet<Int>(targets.size * 2)
        for (idx in targets.indices) {
            if (straights[idx] < 15.0) {
                result[idx] = straights[idx].roundToInt().coerceAtLeast(1)
                continue
            }
            if (straights[idx] > maxGraphDistMeters) continue
            val snap = findNearestNode(targets[idx].first, targets[idx].second, maxSnapMeters)
            if (snap != null) {
                targetSnaps[idx] = snap
                neededTargetNodes.add(snap.first)
            }
        }

        if (neededTargetNodes.isEmpty()) return result

        val gScore = PrimitiveIntFloatMap(initialCapacity = 1024)
        val heap = PrimitiveMinHeap(initialCapacity = 1024)
        gScore.put(startNode, 0f)
        heap.push(startNode, 0f)

        val settledTargets = HashSet<Int>(neededTargetNodes.size * 2)
        var expanded = 0
        val distLimit = maxGraphDistMeters.toFloat()

        while (!heap.isEmpty() && expanded < maxExpandedNodes) {
            val curr = heap.popNode()
            val currD = heap.lastPoppedPriority
            val currG = gScore.getOrDefault(curr, Float.POSITIVE_INFINITY)
            if (!currG.isFinite() || currD > currG + 0.5f) continue

            if (curr in neededTargetNodes && settledTargets.add(curr) && settledTargets.size >= neededTargetNodes.size) {
                break
            }
            expanded++

            val eStart = adjOffsets[curr]
            val eEnd = adjOffsets[curr + 1]
            for (e in eStart until eEnd) {
                val next = edgeTo[e]
                val w = (edgeDistMeters[e].toInt() and 0xFFFF).toFloat()
                val tentativeG = currG + w
                if (tentativeG > distLimit) continue
                val prevG = gScore.getOrDefault(next, Float.POSITIVE_INFINITY)
                if (tentativeG + 0.01f < prevG) {
                    gScore.put(next, tentativeG)
                    heap.push(next, tentativeG)
                }
            }
        }

        for (idx in targets.indices) {
            if (result[idx] > 0) continue
            val gSnap = targetSnaps[idx] ?: continue
            val gDist = gScore.getOrDefault(gSnap.first, Float.POSITIVE_INFINITY)
            if (!gDist.isFinite()) continue
            val totalDist = (startSnap.second + gDist + gSnap.second)
                .roundToInt()
                .coerceAtLeast(straights[idx].roundToInt().coerceAtLeast(1))
            if (totalDist <= (straights[idx] * 3.0 + 350.0)) {
                result[idx] = totalDist
            }
        }
        return result
    }

    companion object {
        private const val MAGIC_P = 'P'.code.toByte()
        private const val MAGIC_T = 'T'.code.toByte()
        private const val MAGIC_W = 'W'.code.toByte()
        private const val MAGIC_G = 'G'.code.toByte()
        private const val FORMAT_VERSION = 1

        /**
         * Загружает бинарный граф `pedestrian_graph.bin` (формат `PTWG` v1) через `MappedByteBuffer`.
         */
        fun loadFromFile(file: File): PedestrianGraph? {
            if (!file.exists() || file.length() < 40L) return null
            return runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val channel = raf.channel
                    val buf: ByteBuffer = channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
                        .order(ByteOrder.LITTLE_ENDIAN)

                    val m0 = buf.get()
                    val m1 = buf.get()
                    val m2 = buf.get()
                    val m3 = buf.get()
                    if (m0 != MAGIC_P || m1 != MAGIC_T || m2 != MAGIC_W || m3 != MAGIC_G) {
                        return@runCatching null
                    }

                    val version = buf.int
                    if (version != FORMAT_VERSION) return@runCatching null

                    val nodeCount = buf.int
                    val edgeCount = buf.int
                    @Suppress("UNUSED_VARIABLE")
                    val reservedFlags = buf.int
                    val minLatE6 = buf.int
                    val minLonE6 = buf.int
                    val cellSizeE6 = buf.int
                    val gridRows = buf.int
                    val gridCols = buf.int

                    if (nodeCount <= 0 || edgeCount < 0 || gridRows <= 0 || gridCols <= 0) {
                        return@runCatching null
                    }
                    val totalCells = gridRows * gridCols

                    val latE6 = IntArray(nodeCount) { buf.int }
                    val lonE6 = IntArray(nodeCount) { buf.int }
                    val adjOffsets = IntArray(nodeCount + 1) { buf.int }
                    val edgeTo = IntArray(edgeCount) { buf.int }
                    val edgeDistMeters = ShortArray(edgeCount) { buf.short }
                    val cellOffsets = IntArray(totalCells + 1) { buf.int }
                    val cellNodeIds = IntArray(nodeCount) { buf.int }

                    PedestrianGraph(
                        nodeCount = nodeCount,
                        directedEdgeCount = edgeCount,
                        minLatE6 = minLatE6,
                        minLonE6 = minLonE6,
                        cellSizeE6 = cellSizeE6,
                        gridRows = gridRows,
                        gridCols = gridCols,
                        latE6 = latE6,
                        lonE6 = lonE6,
                        adjOffsets = adjOffsets,
                        edgeTo = edgeTo,
                        edgeDistMeters = edgeDistMeters,
                        cellOffsets = cellOffsets,
                        cellNodeIds = cellNodeIds
                    )
                }
            }.getOrNull()
        }

        /**
         * Конструктор графа в памяти для юнит-тестов и синтетических сценариев.
         */
        fun buildInMemory(
            nodes: List<Pair<Double, Double>>,
            undirectedEdges: List<Pair<Int, Int>>,
            cellSizeE6: Int = 2000
        ): PedestrianGraph {
            val n = nodes.size
            val latArr = IntArray(n) { (nodes[it].first * 1_000_000.0).roundToInt() }
            val lonArr = IntArray(n) { (nodes[it].second * 1_000_000.0).roundToInt() }
            val adj = Array(n) { LinkedHashMap<Int, Int>() }
            for ((u, v) in undirectedEdges) {
                if (u == v || u !in 0 until n || v !in 0 until n) continue
                val d = GeoUtils.haversineMeters(
                    nodes[u].first, nodes[u].second,
                    nodes[v].first, nodes[v].second
                ).roundToInt().coerceIn(1, 65535)
                adj[u][v] = minOf(adj[u][v] ?: Int.MAX_VALUE, d)
                adj[v][u] = minOf(adj[v][u] ?: Int.MAX_VALUE, d)
            }
            val adjOffsets = IntArray(n + 1)
            var totalEdges = 0
            for (u in 0 until n) {
                totalEdges += adj[u].size
                adjOffsets[u + 1] = totalEdges
            }
            val edgeTo = IntArray(totalEdges)
            val edgeDist = ShortArray(totalEdges)
            var idx = 0
            for (u in 0 until n) {
                for ((v, d) in adj[u]) {
                    edgeTo[idx] = v
                    edgeDist[idx] = d.toShort()
                    idx++
                }
            }
            val minLat = latArr.minOrNull() ?: 0
            val maxLat = latArr.maxOrNull() ?: 0
            val minLon = lonArr.minOrNull() ?: 0
            val maxLon = lonArr.maxOrNull() ?: 0
            val rows = ((maxLat - minLat) / cellSizeE6 + 1).coerceAtLeast(1)
            val cols = ((maxLon - minLon) / cellSizeE6 + 1).coerceAtLeast(1)
            val buckets = Array(rows * cols) { ArrayList<Int>() }
            for (i in 0 until n) {
                val r = ((latArr[i] - minLat) / cellSizeE6).coerceIn(0, rows - 1)
                val c = ((lonArr[i] - minLon) / cellSizeE6).coerceIn(0, cols - 1)
                buckets[r * cols + c].add(i)
            }
            val cellOffsets = IntArray(rows * cols + 1)
            val cellNodes = IntArray(n)
            var cIdx = 0
            for (b in buckets.indices) {
                for (nid in buckets[b]) {
                    cellNodes[cIdx++] = nid
                }
                cellOffsets[b + 1] = cIdx
            }
            return PedestrianGraph(
                nodeCount = n,
                directedEdgeCount = totalEdges,
                minLatE6 = minLat,
                minLonE6 = minLon,
                cellSizeE6 = cellSizeE6,
                gridRows = rows,
                gridCols = cols,
                latE6 = latArr,
                lonE6 = lonArr,
                adjOffsets = adjOffsets,
                edgeTo = edgeTo,
                edgeDistMeters = edgeDist,
                cellOffsets = cellOffsets,
                cellNodeIds = cellNodes
            )
        }
    }
}

/** Примитивная двоичная min-heap для A* без boxing `Int`/`Float`. */
private class PrimitiveMinHeap(initialCapacity: Int) {
    private var nodes = IntArray(initialCapacity)
    private var priorities = FloatArray(initialCapacity)
    private var size = 0
    var lastPoppedPriority: Float = 0f
        private set

    fun isEmpty(): Boolean = size == 0

    fun push(node: Int, priority: Float) {
        if (size == nodes.size) {
            nodes = nodes.copyOf(nodes.size * 2)
            priorities = priorities.copyOf(priorities.size * 2)
        }
        var i = size++
        nodes[i] = node
        priorities[i] = priority
        while (i > 0) {
            val parent = (i - 1) ushr 1
            if (priorities[parent] <= priorities[i]) break
            swap(i, parent)
            i = parent
        }
    }

    fun popNode(): Int {
        val topNode = nodes[0]
        lastPoppedPriority = priorities[0]
        val lastIdx = --size
        if (lastIdx > 0) {
            nodes[0] = nodes[lastIdx]
            priorities[0] = priorities[lastIdx]
            var i = 0
            while (true) {
                val left = (i shl 1) + 1
                if (left >= size) break
                val right = left + 1
                val smallest = if (right < size && priorities[right] < priorities[left]) right else left
                if (priorities[i] <= priorities[smallest]) break
                swap(i, smallest)
                i = smallest
            }
        }
        return topNode
    }

    private fun swap(a: Int, b: Int) {
        val tn = nodes[a]; nodes[a] = nodes[b]; nodes[b] = tn
        val tp = priorities[a]; priorities[a] = priorities[b]; priorities[b] = tp
    }
}

/** Открытая примитивная хеш-таблица `Int -> Float` для gScore в A*. */
private class PrimitiveIntFloatMap(initialCapacity: Int) {
    private var mask = nextPowerOfTwo(initialCapacity) - 1
    private var keys = IntArray(mask + 1) { EMPTY }
    private var values = FloatArray(mask + 1)
    private var size = 0

    fun getOrDefault(key: Int, default: Float): Float {
        var slot = mix(key) and mask
        while (true) {
            val k = keys[slot]
            if (k == EMPTY) return default
            if (k == key) return values[slot]
            slot = (slot + 1) and mask
        }
    }

    fun put(key: Int, value: Float) {
        if ((size + 1) * 10 >= keys.size * 7) rehash()
        var slot = mix(key) and mask
        while (true) {
            val k = keys[slot]
            if (k == EMPTY) {
                keys[slot] = key
                values[slot] = value
                size++
                return
            }
            if (k == key) {
                values[slot] = value
                return
            }
            slot = (slot + 1) and mask
        }
    }

    private fun rehash() {
        val oldKeys = keys
        val oldVals = values
        val newCap = oldKeys.size * 2
        mask = newCap - 1
        keys = IntArray(newCap) { EMPTY }
        values = FloatArray(newCap)
        size = 0
        for (i in oldKeys.indices) {
            val k = oldKeys[i]
            if (k != EMPTY) put(k, oldVals[i])
        }
    }

    companion object {
        private const val EMPTY = Int.MIN_VALUE
        private fun mix(x: Int): Int {
            var h = x * -1640531527
            h = h xor (h ushr 16)
            return h
        }
        private fun nextPowerOfTwo(n: Int): Int {
            var v = n.coerceAtLeast(16) - 1
            v = v or (v ushr 1)
            v = v or (v ushr 2)
            v = v or (v ushr 4)
            v = v or (v ushr 8)
            v = v or (v ushr 16)
            return v + 1
        }
    }
}

/** Открытая примитивная хеш-таблица `Int -> Int` для восстановления пути в A*. */
private class PrimitiveIntIntMap(initialCapacity: Int) {
    private var mask = nextPowerOfTwo(initialCapacity) - 1
    private var keys = IntArray(mask + 1) { EMPTY }
    private var values = IntArray(mask + 1)
    private var size = 0

    fun getOrDefault(key: Int, default: Int): Int {
        var slot = mix(key) and mask
        while (true) {
            val k = keys[slot]
            if (k == EMPTY) return default
            if (k == key) return values[slot]
            slot = (slot + 1) and mask
        }
    }

    fun put(key: Int, value: Int) {
        if ((size + 1) * 10 >= keys.size * 7) rehash()
        var slot = mix(key) and mask
        while (true) {
            val k = keys[slot]
            if (k == EMPTY) {
                keys[slot] = key
                values[slot] = value
                size++
                return
            }
            if (k == key) {
                values[slot] = value
                return
            }
            slot = (slot + 1) and mask
        }
    }

    private fun rehash() {
        val oldKeys = keys
        val oldVals = values
        val newCap = oldKeys.size * 2
        mask = newCap - 1
        keys = IntArray(newCap) { EMPTY }
        values = IntArray(newCap)
        size = 0
        for (i in oldKeys.indices) {
            val k = oldKeys[i]
            if (k != EMPTY) put(k, oldVals[i])
        }
    }

    companion object {
        private const val EMPTY = Int.MIN_VALUE
        private fun mix(x: Int): Int {
            var h = x * -1640531527
            h = h xor (h ushr 16)
            return h
        }
        private fun nextPowerOfTwo(n: Int): Int {
            var v = n.coerceAtLeast(16) - 1
            v = v or (v ushr 1)
            v = v or (v ushr 2)
            v = v or (v ushr 4)
            v = v or (v ushr 8)
            v = v or (v ushr 16)
            return v + 1
        }
    }
}
