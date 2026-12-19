package pl.poznan.pyrtransit.data.location

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

data class PedestrianGraphRoute(
    val points: List<Pair<Double, Double>>,
    val distanceMeters: Int
)

/**
 * Компактный zero-copy офлайн-граф пешеходных дорожек, тротуаров и переходов OSM (формат `PTWG` v1).
 *
 * Читает геометрию, CSR-смежность и пространственный индекс ячеек (`0.002°`) напрямую из
 * `MappedByteBuffer` (`IntBuffer`/`ShortBuffer`) без копирования графа в Java Heap и без
 * тяжёлой сборки вспомогательного индекса рёбер на старте.
 */
class PedestrianGraph internal constructor(
    val nodeCount: Int,
    val directedEdgeCount: Int,
    private val minLatE6: Int,
    private val minLonE6: Int,
    private val cellSizeE6: Int,
    private val gridRows: Int,
    private val gridCols: Int,
    private val latE6: IntBuffer,
    private val lonE6: IntBuffer,
    private val adjOffsets: IntBuffer,
    private val edgeTo: IntBuffer,
    private val edgeDistMeters: ShortBuffer,
    private val cellOffsets: IntBuffer,
    private val cellNodeIds: IntBuffer,
    /** Ссылка на корневой MappedByteBuffer (удерживает mmap живым до сборки мусора). */
    @Suppress("unused")
    private val backingBuffer: ByteBuffer? = null
) {

    fun nodeLat(nodeId: Int): Double = latE6.get(nodeId) / 1_000_000.0
    fun nodeLon(nodeId: Int): Double = lonE6.get(nodeId) / 1_000_000.0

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
                    val start = cellOffsets.get(cellIdx)
                    val end = cellOffsets.get(cellIdx + 1)
                    for (i in start until end) {
                        val nid = cellNodeIds.get(i)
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
     * Привязка точки (остановки или адреса) к ребру пешеходного графа:
     * перпендикулярная проекция на отрезок `u — v` с долей [t] от `u` и расстоянием [perpMeters].
     *
     * Если ребро вырождено (`u == v`) — это фолбэк-привязка к одиночному узлу.
     */
    data class EdgeSnap(
        val u: Int,
        val v: Int,
        val edgeMeters: Float,
        val t: Float,
        val perpMeters: Float,
        val projLat: Double,
        val projLon: Double
    ) {
        /** Стоимость пути от исходной точки до узла [u] через точку проекции */
        val offsetU: Float get() = perpMeters + t * edgeMeters

        /** Стоимость пути от исходной точки до узла [v] через точку проекции */
        val offsetV: Float get() = perpMeters + (1f - t) * edgeMeters

        fun sameEdge(other: EdgeSnap): Boolean =
            (u == other.u && v == other.v) || (u == other.v && v == other.u)

        /** Пеший путь вдоль общего ребра между двумя проекциями (для случая [sameEdge]) */
        fun alongMetersTo(other: EdgeSnap): Float {
            val otherT = if (u == other.u) other.t else 1f - other.t
            return abs(t - otherT) * edgeMeters
        }

        fun sharesNodeWith(other: EdgeSnap): Boolean =
            u == other.u || u == other.v || v == other.u || v == other.v
    }

    /**
     * Zero-copy граф не требует сборки отдельного индекса рёбер в Java Heap:
     * метод оставлен для обратной совместимости вызовов прогрева.
     */
    fun warmUpEdgeIndex() {
        // Zero-copy mmap: индекс рёбер в куче больше не строится
    }

    /**
     * Находит до [maxCandidates] ближайших **рёбер** пешеходного графа в радиусе [maxRadiusMeters]
     * (перпендикулярная проекция точки на отрезок), отсортированных по расстоянию.
     *
     * Работает zero-copy поверх пространственной сетки узлов `cellOffsets`/`cellNodeIds` в `mmap`
     * с запасом колец `+2` (охватывает длинные упрощённые рёбра без отдельного `EdgeCellIndex` в Java Heap).
     */
    private val edgeSnapCache = ConcurrentHashMap<Long, List<EdgeSnap>>()

    fun snapToNearestEdges(
        lat: Double,
        lon: Double,
        maxRadiusMeters: Double = PREFERRED_EDGE_SNAP_METERS,
        maxCandidates: Int = MAX_SNAP_CANDIDATES
    ): List<EdgeSnap> {
        if (nodeCount == 0 || cellSizeE6 <= 0 || directedEdgeCount == 0) return emptyList()
        val targetLatE6 = (lat * 1_000_000.0).roundToInt()
        val targetLonE6 = (lon * 1_000_000.0).roundToInt()
        val useCache = maxRadiusMeters == PREFERRED_EDGE_SNAP_METERS && maxCandidates == MAX_SNAP_CANDIDATES
        val cacheKey = (targetLatE6.toLong() shl 32) or (targetLonE6.toLong() and 0xFFFFFFFFL)
        if (useCache) {
            edgeSnapCache[cacheKey]?.let { return it }
        }
        val rawRow = Math.floorDiv(targetLatE6 - minLatE6, cellSizeE6)
        val rawCol = Math.floorDiv(targetLonE6 - minLonE6, cellSizeE6)

        val mLat = METERS_PER_DEG_LAT
        val mLon = METERS_PER_DEG_LON * cos(Math.toRadians(lat)).coerceAtLeast(0.2)
        val cellMetersLat = (cellSizeE6 / 1_000_000.0) * mLat
        val cellMetersLon = (cellSizeE6 / 1_000_000.0) * mLon
        val baseRings = ceil(maxRadiusMeters / minOf(cellMetersLat, cellMetersLon)).toInt().coerceIn(1, 5)
        val rings = (baseRings + EDGE_SNAP_EXTRA_NODE_RINGS).coerceAtMost(7)

        val rMin = (rawRow - rings).coerceAtLeast(0)
        val rMax = (rawRow + rings).coerceAtMost(gridRows - 1)
        val cMin = (rawCol - rings).coerceAtLeast(0)
        val cMax = (rawCol + rings).coerceAtMost(gridCols - 1)
        if (rMin > rMax || cMin > cMax) {
            if (useCache && edgeSnapCache.size < MAX_EDGE_SNAP_CACHE_SIZE) edgeSnapCache[cacheKey] = emptyList()
            return emptyList()
        }

        val found = ArrayList<EdgeSnap>(16)
        val visitedNodes = PrimitiveIntSet(initialCapacity = 64)
        for (r in rMin..rMax) {
            for (c in cMin..cMax) {
                val cell = r * gridCols + c
                val cStart = cellOffsets.get(cell)
                val cEnd = cellOffsets.get(cell + 1)
                for (i in cStart until cEnd) {
                    val u = cellNodeIds.get(i)
                    val ax = (lonE6.get(u) / 1_000_000.0 - lon) * mLon
                    val ay = (latE6.get(u) / 1_000_000.0 - lat) * mLat
                    val eStart = adjOffsets.get(u)
                    val eEnd = adjOffsets.get(u + 1)
                    for (e in eStart until eEnd) {
                        val v = edgeTo.get(e)
                        if (visitedNodes.contains(v)) continue
                        val bx = (lonE6.get(v) / 1_000_000.0 - lon) * mLon
                        val by = (latE6.get(v) / 1_000_000.0 - lat) * mLat
                        val dx = bx - ax
                        val dy = by - ay
                        val len2 = dx * dx + dy * dy
                        val t = if (len2 < 1e-9) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
                        val px = ax + t * dx
                        val py = ay + t * dy
                        val perp = hypot(px, py)
                        if (perp > maxRadiusMeters) continue
                        found.add(
                            EdgeSnap(
                                u = u,
                                v = v,
                                edgeMeters = (edgeDistMeters.get(e).toInt() and 0xFFFF).toFloat(),
                                t = t.toFloat(),
                                perpMeters = perp.toFloat(),
                                projLat = lat + py / mLat,
                                projLon = lon + px / mLon
                            )
                        )
                    }
                    visitedNodes.add(u)
                }
            }
        }
        if (found.isEmpty()) {
            if (useCache && edgeSnapCache.size < MAX_EDGE_SNAP_CACHE_SIZE) edgeSnapCache[cacheKey] = emptyList()
            return emptyList()
        }
        found.sortBy { it.perpMeters }
        val result = ArrayList<EdgeSnap>(maxCandidates)
        for (cand in found) {
            if (result.any { it.sharesNodeWith(cand) }) continue
            result.add(cand)
            if (result.size >= maxCandidates) break
        }
        if (useCache) {
            if (edgeSnapCache.size >= MAX_EDGE_SNAP_CACHE_SIZE) edgeSnapCache.clear()
            edgeSnapCache[cacheKey] = result
        }
        return result
    }

    /**
     * Кандидаты привязки точки к графу (по приоритету):
     * 1. ближайшие проходимые рёбра в радиусе [PREFERRED_EDGE_SNAP_METERS] (80 м);
     * 2. ближайшие рёбра в расширенном радиусе [maxSnapMeters];
     * 3. фолбэк — ближайший одиночный узел.
     */
    internal fun snapCandidates(lat: Double, lon: Double, maxSnapMeters: Double): List<EdgeSnap> {
        val preferred = snapToNearestEdges(lat, lon, minOf(PREFERRED_EDGE_SNAP_METERS, maxSnapMeters))
        if (preferred.isNotEmpty()) return preferred
        if (maxSnapMeters > PREFERRED_EDGE_SNAP_METERS) {
            val wide = snapToNearestEdges(lat, lon, maxSnapMeters)
            if (wide.isNotEmpty()) return wide
        }
        val node = findNearestNode(lat, lon, maxSnapMeters) ?: return emptyList()
        return listOf(
            EdgeSnap(
                u = node.first,
                v = node.first,
                edgeMeters = 0f,
                t = 0f,
                perpMeters = node.second.toFloat(),
                projLat = nodeLat(node.first),
                projLon = nodeLon(node.first)
            )
        )
    }

    /**
     * Выполняет быстрый A*-поиск кратчайшего пешеходного пути по реальным дорожкам и тротуарам OSM.
     * Старт и цель привязываются к ближайшим рёбрам (проекция), а не к ближайшим узлам;
     * если основная привязка попала в изолированный фрагмент графа — пробуются запасные рёбра.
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

        val starts = snapCandidates(fromLat, fromLon, maxSnapMeters)
        if (starts.isEmpty()) return null
        val goals = snapCandidates(toLat, toLon, maxSnapMeters)
        if (goals.isEmpty()) return null

        for ((si, gi) in SNAP_PAIR_ORDER) {
            if (si >= starts.size || gi >= goals.size) continue
            val route = aStarBetweenSnaps(
                fromLat, fromLon, toLat, toLon,
                starts[si], goals[gi], straight, maxGraphDistMeters, maxExpandedNodes
            )
            if (route != null) return route
        }
        return null
    }

    private fun aStarBetweenSnaps(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        s: EdgeSnap,
        g: EdgeSnap,
        straight: Double,
        maxGraphDistMeters: Double,
        maxExpandedNodes: Int
    ): PedestrianGraphRoute? {
        val straightMeters = straight.roundToInt().coerceAtLeast(1)

        // Старт и цель на одном и том же ребре — идём прямо вдоль него
        if (s.sameEdge(g) && s.u != s.v) {
            val total = s.perpMeters + s.alongMetersTo(g) + g.perpMeters
            val pts = ArrayList<Pair<Double, Double>>(4)
            pts.add(fromLat to fromLon)
            if (s.perpMeters > 5f) pts.add(s.projLat to s.projLon)
            if (g.perpMeters > 5f) pts.add(g.projLat to g.projLon)
            pts.add(toLat to toLon)
            return PedestrianGraphRoute(pts, total.roundToInt().coerceAtLeast(straightMeters))
        }

        val metersPerDegLon = METERS_PER_DEG_LON * cos(Math.toRadians((fromLat + toLat) * 0.5))
        fun heuristic(nid: Int): Float {
            val dy = (toLat - nodeLat(nid)) * METERS_PER_DEG_LAT
            val dx = (toLon - nodeLon(nid)) * metersPerDegLon
            return hypot(dx, dy).toFloat()
        }

        val gScore = PrimitiveIntFloatMap(initialCapacity = 1024)
        val parent = PrimitiveIntIntMap(initialCapacity = 1024)
        val heap = PrimitiveMinHeap(initialCapacity = 1024)

        fun seed(node: Int, cost: Float) {
            if (cost + 0.01f < gScore.getOrDefault(node, Float.POSITIVE_INFINITY)) {
                gScore.put(node, cost)
                heap.push(node, cost + heuristic(node))
            }
        }
        seed(s.u, s.offsetU)
        if (s.v != s.u) seed(s.v, s.offsetV)

        fun goalOffset(node: Int): Float {
            var off = Float.POSITIVE_INFINITY
            if (node == g.u) off = g.offsetU
            if (node == g.v) off = minOf(off, g.offsetV)
            return off
        }

        val distLimit = minOf(maxGraphDistMeters.toFloat(), (straight * 3.2 + 700.0).toFloat())
        var expanded = 0
        var bestTotal = Float.POSITIVE_INFINITY
        var bestGoalNode = -1

        while (!heap.isEmpty() && expanded < maxExpandedNodes) {
            val curr = heap.popNode()
            val currF = heap.lastPoppedPriority
            if (currF >= bestTotal) break
            val currG = gScore.getOrDefault(curr, Float.POSITIVE_INFINITY)
            if (currG == Float.POSITIVE_INFINITY) continue
            // Пропускаем устаревшие дубликаты в куче
            if (currF > currG + heuristic(curr) + 1.0f) continue

            val goalOff = goalOffset(curr)
            if (goalOff.isFinite() && currG + goalOff < bestTotal) {
                bestTotal = currG + goalOff
                bestGoalNode = curr
            }
            expanded++

            for (e in adjOffsets.get(curr) until adjOffsets.get(curr + 1)) {
                val next = edgeTo.get(e)
                val w = (edgeDistMeters.get(e).toInt() and 0xFFFF).toFloat()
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

        if (bestGoalNode == -1 || !bestTotal.isFinite()) return null

        // Восстанавливаем цепочку узлов от цели к стартовому узлу-затравке
        val reversedPath = ArrayList<Int>(64)
        var cur = bestGoalNode
        reversedPath.add(cur)
        var guard = 0
        while (guard < 20_000) {
            val p = parent.getOrDefault(cur, -1)
            if (p == -1) break
            cur = p
            reversedPath.add(cur)
            guard++
        }
        if (cur != s.u && cur != s.v) return null

        val points = ArrayList<Pair<Double, Double>>(reversedPath.size + 4)
        val firstNode = reversedPath.last()
        val lastNode = reversedPath.first()
        if (s.perpMeters > 5f) points.add(fromLat to fromLon)
        if (s.u != s.v && GeoUtils.haversineMeters(s.projLat, s.projLon, nodeLat(firstNode), nodeLon(firstNode)) > 3.0) {
            points.add(s.projLat to s.projLon)
        }
        for (i in reversedPath.lastIndex downTo 0) {
            val nid = reversedPath[i]
            points.add(nodeLat(nid) to nodeLon(nid))
        }
        if (g.u != g.v && GeoUtils.haversineMeters(g.projLat, g.projLon, nodeLat(lastNode), nodeLon(lastNode)) > 3.0) {
            points.add(g.projLat to g.projLon)
        }
        if (g.perpMeters > 5f) points.add(toLat to toLon)
        if (points.size < 2) {
            points.clear()
            points.add(fromLat to fromLon)
            points.add(toLat to toLon)
        }

        val totalMeters = bestTotal.roundToInt().coerceAtLeast(straightMeters)
        return PedestrianGraphRoute(points = points, distanceMeters = totalMeters)
    }

    /**
     * Одним проходом ограниченного Дейкстры от `(fromLat, fromLon)` вычисляет реальные
     * расстояния по тротуарам/переходам OSM до всех целевых остановок [targets].
     * Старт и остановки привязываются к ближайшим проходимым рёбрам (80 м), а не к узлам.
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
        for (idx in targets.indices) {
            if (straights[idx] < 15.0) {
                result[idx] = straights[idx].roundToInt().coerceAtLeast(1)
            }
        }

        val startCands = snapCandidates(fromLat, fromLon, maxSnapMeters)
        if (startCands.isEmpty()) return result

        val targetCands = arrayOfNulls<List<EdgeSnap>>(targets.size)
        val neededTargetNodes = HashSet<Int>(targets.size * 4)
        for (idx in targets.indices) {
            if (result[idx] > 0) continue
            if (straights[idx] > maxGraphDistMeters) continue
            val cands = snapCandidates(targets[idx].first, targets[idx].second, maxSnapMeters)
            if (cands.isNotEmpty()) {
                targetCands[idx] = cands
                for (c in cands) {
                    neededTargetNodes.add(c.u)
                    neededTargetNodes.add(c.v)
                }
            }
        }
        if (neededTargetNodes.isEmpty()) return result

        // Если основная привязка старта попала в изолированный фрагмент графа
        // (ни одна остановка не достижима) — повторяем от запасного ребра.
        for (startSnap in startCands) {
            val gScore = runBoundedDijkstra(
                seeds = if (startSnap.u == startSnap.v) {
                    listOf(startSnap.u to startSnap.offsetU)
                } else {
                    listOf(startSnap.u to startSnap.offsetU, startSnap.v to startSnap.offsetV)
                },
                distLimit = maxGraphDistMeters.toFloat(),
                maxExpandedNodes = maxExpandedNodes,
                neededNodes = neededTargetNodes
            )

            var unresolvedCount = 0
            for (idx in targets.indices) {
                if (result[idx] > 0) continue
                val cands = targetCands[idx] ?: continue
                var best = Float.POSITIVE_INFINITY
                // Берём первую (ближайшую) достижимую привязку остановки — запасные рёбра
                // используются, только если ближайшее ребро изолировано от сети.
                for (c in cands) {
                    var d = minOf(
                        gScore.getOrDefault(c.u, Float.POSITIVE_INFINITY) + c.offsetU,
                        gScore.getOrDefault(c.v, Float.POSITIVE_INFINITY) + c.offsetV
                    )
                    if (c.sameEdge(startSnap) && c.u != c.v) {
                        d = minOf(d, startSnap.perpMeters + startSnap.alongMetersTo(c) + c.perpMeters)
                    }
                    if (d.isFinite()) {
                        best = d
                        break
                    }
                }
                if (!best.isFinite()) {
                    unresolvedCount++
                    continue
                }
                val totalDist = best.roundToInt().coerceAtLeast(straights[idx].roundToInt().coerceAtLeast(1))
                if (totalDist <= (straights[idx] * 3.0 + 350.0)) {
                    result[idx] = totalDist
                } else {
                    unresolvedCount++
                }
            }
            if (unresolvedCount == 0) break
        }
        return result
    }

    private fun runBoundedDijkstra(
        seeds: List<Pair<Int, Float>>,
        distLimit: Float,
        maxExpandedNodes: Int,
        neededNodes: Set<Int>
    ): PrimitiveIntFloatMap {
        val gScore = PrimitiveIntFloatMap(initialCapacity = 1024)
        val heap = PrimitiveMinHeap(initialCapacity = 1024)
        for ((node, cost) in seeds) {
            if (cost + 0.01f < gScore.getOrDefault(node, Float.POSITIVE_INFINITY)) {
                gScore.put(node, cost)
                heap.push(node, cost)
            }
        }

        val neededSet = PrimitiveIntSet(initialCapacity = maxOf(neededNodes.size * 2, 16))
        for (n in neededNodes) neededSet.add(n)
        val settledTargets = PrimitiveIntSet(initialCapacity = maxOf(neededNodes.size * 2, 16))
        val targetCount = neededSet.size
        var expanded = 0
        while (!heap.isEmpty() && expanded < maxExpandedNodes) {
            val curr = heap.popNode()
            val currD = heap.lastPoppedPriority
            val currG = gScore.getOrDefault(curr, Float.POSITIVE_INFINITY)
            if (!currG.isFinite() || currD > currG + 0.5f) continue

            if (neededSet.contains(curr) && settledTargets.add(curr) && settledTargets.size >= targetCount) {
                break
            }
            expanded++

            for (e in adjOffsets.get(curr) until adjOffsets.get(curr + 1)) {
                val next = edgeTo.get(e)
                val w = (edgeDistMeters.get(e).toInt() and 0xFFFF).toFloat()
                val tentativeG = currG + w
                if (tentativeG > distLimit) continue
                val prevG = gScore.getOrDefault(next, Float.POSITIVE_INFINITY)
                if (tentativeG + 0.01f < prevG) {
                    gScore.put(next, tentativeG)
                    heap.push(next, tentativeG)
                }
            }
        }
        return gScore
    }

    companion object {
        private const val MAGIC_P = 'P'.code.toByte()
        private const val MAGIC_T = 'T'.code.toByte()
        private const val MAGIC_W = 'W'.code.toByte()
        private const val MAGIC_G = 'G'.code.toByte()
        private const val FORMAT_VERSION = 1
        private const val PREFERRED_EDGE_SNAP_METERS = 80.0
        private const val MAX_SNAP_CANDIDATES = 3
        private const val EDGE_SNAP_EXTRA_NODE_RINGS = 2
        private const val MAX_EDGE_SNAP_CACHE_SIZE = 1_024
        private const val METERS_PER_DEG_LAT = 111_132.0
        private const val METERS_PER_DEG_LON = 111_412.0
        private val SNAP_PAIR_ORDER = listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1, 0 to 2, 2 to 0)

        private fun sliceIntBuffer(root: ByteBuffer, byteOffset: Int, intCount: Int): IntBuffer {
            val dup = root.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            dup.position(byteOffset)
            dup.limit(byteOffset + intCount * 4)
            return dup.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        }

        private fun sliceShortBuffer(root: ByteBuffer, byteOffset: Int, shortCount: Int): ShortBuffer {
            val dup = root.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            dup.position(byteOffset)
            dup.limit(byteOffset + shortCount * 2)
            return dup.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        }

        /**
         * Загружает бинарный граф `pedestrian_graph.bin` (формат `PTWG` v1) напрямую через zero-copy `MappedByteBuffer`
         * без копирования массивов узлов и рёбер в Java Heap.
         */
        fun loadFromFile(file: File): PedestrianGraph? {
            if (!file.exists() || file.length() < 40L) return null
            return runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val channel = raf.channel
                    val fileSize = channel.size()
                    val buf: ByteBuffer = channel.map(FileChannel.MapMode.READ_ONLY, 0L, fileSize)
                        .order(ByteOrder.LITTLE_ENDIAN)

                    val m0 = buf.get(0)
                    val m1 = buf.get(1)
                    val m2 = buf.get(2)
                    val m3 = buf.get(3)
                    if (m0 != MAGIC_P || m1 != MAGIC_T || m2 != MAGIC_W || m3 != MAGIC_G) {
                        return@runCatching null
                    }

                    val version = buf.getInt(4)
                    if (version != FORMAT_VERSION) return@runCatching null

                    val nodeCount = buf.getInt(8)
                    val edgeCount = buf.getInt(12)
                    val minLatE6 = buf.getInt(20)
                    val minLonE6 = buf.getInt(24)
                    val cellSizeE6 = buf.getInt(28)
                    val gridRows = buf.getInt(32)
                    val gridCols = buf.getInt(36)

                    if (nodeCount <= 0 || edgeCount < 0 || gridRows <= 0 || gridCols <= 0) {
                        return@runCatching null
                    }
                    val totalCellsLong = gridRows.toLong() * gridCols.toLong()
                    if (totalCellsLong <= 0L || totalCellsLong > Int.MAX_VALUE / 4) {
                        return@runCatching null
                    }
                    val totalCells = totalCellsLong.toInt()

                    val offLat = 40L
                    val offLon = offLat + nodeCount.toLong() * 4L
                    val offAdj = offLon + nodeCount.toLong() * 4L
                    val offEdgeTo = offAdj + (nodeCount.toLong() + 1L) * 4L
                    val offEdgeDist = offEdgeTo + edgeCount.toLong() * 4L
                    val offCellOffsets = offEdgeDist + edgeCount.toLong() * 2L
                    val offCellNodes = offCellOffsets + (totalCells.toLong() + 1L) * 4L
                    val expectedEnd = offCellNodes + nodeCount.toLong() * 4L
                    if (expectedEnd > fileSize || expectedEnd > Int.MAX_VALUE) {
                        return@runCatching null
                    }

                    PedestrianGraph(
                        nodeCount = nodeCount,
                        directedEdgeCount = edgeCount,
                        minLatE6 = minLatE6,
                        minLonE6 = minLonE6,
                        cellSizeE6 = cellSizeE6,
                        gridRows = gridRows,
                        gridCols = gridCols,
                        latE6 = sliceIntBuffer(buf, offLat.toInt(), nodeCount),
                        lonE6 = sliceIntBuffer(buf, offLon.toInt(), nodeCount),
                        adjOffsets = sliceIntBuffer(buf, offAdj.toInt(), nodeCount + 1),
                        edgeTo = sliceIntBuffer(buf, offEdgeTo.toInt(), edgeCount),
                        edgeDistMeters = sliceShortBuffer(buf, offEdgeDist.toInt(), edgeCount),
                        cellOffsets = sliceIntBuffer(buf, offCellOffsets.toInt(), totalCells + 1),
                        cellNodeIds = sliceIntBuffer(buf, offCellNodes.toInt(), nodeCount),
                        backingBuffer = buf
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
                latE6 = IntBuffer.wrap(latArr),
                lonE6 = IntBuffer.wrap(lonArr),
                adjOffsets = IntBuffer.wrap(adjOffsets),
                edgeTo = IntBuffer.wrap(edgeTo),
                edgeDistMeters = ShortBuffer.wrap(edgeDist),
                cellOffsets = IntBuffer.wrap(cellOffsets),
                cellNodeIds = IntBuffer.wrap(cellNodes)
            )
        }
    }
}
