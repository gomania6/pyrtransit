package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

data class SlicedRouteShape(
    /** Основной участок маршрута: от остановки посадки до остановки высадки (100% непрозрачность) */
    val activeCoordinates: List<Pair<Double, Double>>,
    /** Полупрозрачная трасса вне нужного маршрута: максимум до 1 ближайшей остановки до посадки и 1 после высадки */
    val outsideSegments: List<List<Pair<Double, Double>>>
)

/**
 * Разделяет полную геометрию линии (`shapes.txt`) на:
 * - активный участок строго между остановкой посадки и остановкой высадки (100% непрозрачность);
 * - полупрозрачные «хвосты» трассы вне маршрута до посадки и после высадки (до 1 соседней остановки).
 *
 * Использует проекцию остановок на рёбра (сегменты) полилинии со вставкой точных точек разреза
 * и монотонное сопоставление всех остановок поездки в обоих направлениях (прямом и обратном),
 * что исключает инверсию активного/полупрозрачного участков на упрощённых, двусторонних и кольцевых маршрутах.
 */
object ShapeSlicer {

    private const val VERTEX_SNAP_EPSILON_METERS = 1.0
    private const val MAX_VALID_MEAN_STOP_ERROR_METERS = 300.0
    private const val MAX_ADJACENT_STOP_ERROR_METERS = 250.0
    private const val CANDIDATE_RADIUS_METERS = 220.0
    private const val MAX_CANDIDATES_PER_STOP = 6
    private const val MIN_CANDIDATE_SEPARATION_METERS = 40.0

    private data class ProjectedPos(
        val sMeters: Double,
        val distMeters: Double,
        val lat: Double,
        val lon: Double
    )

    private data class MatchResult(
        val orientedShape: List<Pair<Double, Double>>,
        val cumDist: DoubleArray,
        val sBoard: Double,
        val sAlight: Double,
        val totalCost: Double,
        val meanStopErrorMeters: Double
    )

    fun slice(
        shapePoints: List<Pair<Double, Double>>,
        legStops: List<Pair<Double, Double>>,
        prevStop: Pair<Double, Double>?,
        nextStop: Pair<Double, Double>?
    ): SlicedRouteShape {
        if (legStops.size < 2) {
            return SlicedRouteShape(activeCoordinates = legStops, outsideSegments = emptyList())
        }

        val boarding = legStops.first()
        val alighting = legStops.last()

        if (shapePoints.size < 2) {
            val outside = buildList {
                if (prevStop != null) add(listOf(prevStop, boarding))
                if (nextStop != null) add(listOf(alighting, nextStop))
            }
            return SlicedRouteShape(activeCoordinates = legStops, outsideSegments = outside)
        }

        // Проверяем прямое и обратное направления shape, выбирая монотонно согласованное со списком остановок поездки
        val forwardMatch = matchAlongShape(shapePoints, legStops)
        val reversedMatch = matchAlongShape(shapePoints.asReversed(), legStops)

        val bestMatch = when {
            forwardMatch != null && reversedMatch != null -> {
                if (forwardMatch.totalCost <= reversedMatch.totalCost) forwardMatch else reversedMatch
            }
            forwardMatch != null -> forwardMatch
            reversedMatch != null -> reversedMatch
            else -> null
        }

        if (bestMatch == null ||
            bestMatch.sAlight <= bestMatch.sBoard + 1.0 ||
            bestMatch.meanStopErrorMeters > MAX_VALID_MEAN_STOP_ERROR_METERS
        ) {
            val outside = buildList {
                if (prevStop != null) add(listOf(prevStop, boarding))
                if (nextStop != null) add(listOf(alighting, nextStop))
            }
            return SlicedRouteShape(activeCoordinates = legStops, outsideSegments = outside)
        }

        val pts = bestMatch.orientedShape
        val cumDist = bestMatch.cumDist
        val sBoard = bestMatch.sBoard
        val sAlight = bestMatch.sAlight
        val totalLen = cumDist.last()

        val active = extractSubPolyline(pts, cumDist, sBoard, sAlight)
        val outside = ArrayList<List<Pair<Double, Double>>>(2)

        // Хвост ДО посадки: строго на [sPrev .. sBoard], никогда не заходит на активный участок
        if (prevStop != null && sBoard > VERTEX_SNAP_EPSILON_METERS) {
            val directPrevDist = GeoUtils.haversineMeters(
                prevStop.first, prevStop.second,
                boarding.first, boarding.second
            )
            val maxLookback = (directPrevDist * 3.0 + 450.0).coerceAtLeast(1_500.0)
            val minAllowedS = (sBoard - maxLookback).coerceAtLeast(0.0)
            val prevProj = findBestProjectionInRange(
                pts = pts,
                cumDist = cumDist,
                target = prevStop,
                minS = minAllowedS,
                maxS = sBoard,
                preferredS = (sBoard - directPrevDist).coerceAtLeast(0.0)
            )
            if (prevProj != null &&
                prevProj.distMeters <= MAX_ADJACENT_STOP_ERROR_METERS &&
                prevProj.sMeters < sBoard - VERTEX_SNAP_EPSILON_METERS
            ) {
                val tail = extractSubPolyline(pts, cumDist, prevProj.sMeters, sBoard)
                if (tail.size >= 2) outside.add(tail)
            }
        }

        // Хвост ПОСЛЕ высадки: строго на [sAlight .. sNext], никогда не заходит на активный участок
        if (nextStop != null && sAlight < totalLen - VERTEX_SNAP_EPSILON_METERS) {
            val directNextDist = GeoUtils.haversineMeters(
                alighting.first, alighting.second,
                nextStop.first, nextStop.second
            )
            val maxLookahead = (directNextDist * 3.0 + 450.0).coerceAtLeast(1_500.0)
            val maxAllowedS = (sAlight + maxLookahead).coerceAtMost(totalLen)
            val nextProj = findBestProjectionInRange(
                pts = pts,
                cumDist = cumDist,
                target = nextStop,
                minS = sAlight,
                maxS = maxAllowedS,
                preferredS = (sAlight + directNextDist).coerceAtMost(totalLen)
            )
            if (nextProj != null &&
                nextProj.distMeters <= MAX_ADJACENT_STOP_ERROR_METERS &&
                nextProj.sMeters > sAlight + VERTEX_SNAP_EPSILON_METERS
            ) {
                val tail = extractSubPolyline(pts, cumDist, sAlight, nextProj.sMeters)
                if (tail.size >= 2) outside.add(tail)
            }
        }

        return SlicedRouteShape(
            activeCoordinates = if (active.size >= 2) active else legStops,
            outsideSegments = outside
        )
    }

    /**
     * Монотонно сопоставляет цепочку остановок [legStops] вдоль полилинии [pts] с помощью
     * динамического программирования по локальным проекциям на сегменты.
     */
    private fun matchAlongShape(
        pts: List<Pair<Double, Double>>,
        legStops: List<Pair<Double, Double>>
    ): MatchResult? {
        if (pts.size < 2 || legStops.size < 2) return null
        val cumDist = buildCumulativeDistances(pts)
        val totalLen = cumDist.last()
        if (totalLen < 1.0) return null

        val candidatesPerStop = legStops.map { stop ->
            findCandidateProjections(pts, cumDist, stop)
        }
        if (candidatesPerStop.any { it.isEmpty() }) return null

        val m = legStops.size
        val dpCost = Array(m) { idx -> DoubleArray(candidatesPerStop[idx].size) { Double.POSITIVE_INFINITY } }
        val dpParent = Array(m) { idx -> IntArray(candidatesPerStop[idx].size) { -1 } }

        for (c in candidatesPerStop[0].indices) {
            dpCost[0][c] = candidatesPerStop[0][c].distMeters
        }

        for (k in 1 until m) {
            val prevStop = legStops[k - 1]
            val currStop = legStops[k]
            val directStep = GeoUtils.haversineMeters(
                prevStop.first, prevStop.second,
                currStop.first, currStop.second
            )
            val maxReasonableStep = directStep * 2.8 + 600.0
            val prevCands = candidatesPerStop[k - 1]
            val currCands = candidatesPerStop[k]

            for (ci in currCands.indices) {
                val cur = currCands[ci]
                var bestVal = Double.POSITIVE_INFINITY
                var bestPi = -1
                for (pi in prevCands.indices) {
                    val base = dpCost[k - 1][pi]
                    if (!base.isFinite()) continue
                    val prev = prevCands[pi]
                    val ds = cur.sMeters - prev.sMeters
                    // Разрешаем только движение вперёд вдоль shape (с допуском 20 м на погрешность координат остановки)
                    if (ds < -20.0) continue
                    val backwardPenalty = if (ds < 0.0) (-ds) * 4.0 else 0.0
                    val detourPenalty = if (ds > maxReasonableStep) {
                        (ds - maxReasonableStep) * 0.6
                    } else {
                        0.0
                    }
                    val cost = base + cur.distMeters + backwardPenalty + detourPenalty
                    if (cost < bestVal) {
                        bestVal = cost
                        bestPi = pi
                    }
                }
                dpCost[k][ci] = bestVal
                dpParent[k][ci] = bestPi
            }
        }

        val lastIdx = m - 1
        var bestLastCi = -1
        var bestTotalCost = Double.POSITIVE_INFINITY
        for (ci in candidatesPerStop[lastIdx].indices) {
            val c = dpCost[lastIdx][ci]
            if (c < bestTotalCost) {
                bestTotalCost = c
                bestLastCi = ci
            }
        }
        if (bestLastCi == -1 || !bestTotalCost.isFinite()) return null

        // Восстанавливаем цепочку выбранных позиций
        val chosen = Array(m) { candidatesPerStop[0][0] }
        var curCi = bestLastCi
        for (k in lastIdx downTo 0) {
            chosen[k] = candidatesPerStop[k][curCi]
            curCi = dpParent[k][curCi]
            if (k > 0 && curCi == -1) return null
        }

        val sBoard = chosen.first().sMeters
        val sAlight = chosen.last().sMeters
        if (sAlight <= sBoard + 1.0) return null

        val meanErr = chosen.sumOf { it.distMeters } / m.toDouble()
        return MatchResult(
            orientedShape = pts,
            cumDist = cumDist,
            sBoard = sBoard,
            sAlight = sAlight,
            totalCost = bestTotalCost,
            meanStopErrorMeters = meanErr
        )
    }

    /**
     * Находит лучшие пространственно разделённые проекции остановки [target] на полилинию [pts]
     * (например, проезд туда и обратно по одной улице / петле).
     */
    private fun findCandidateProjections(
        pts: List<Pair<Double, Double>>,
        cumDist: DoubleArray,
        target: Pair<Double, Double>
    ): List<ProjectedPos> {
        val allSegProjs = ArrayList<ProjectedPos>(pts.size - 1)
        for (i in 0 until pts.lastIndex) {
            allSegProjs.add(projectOntoSegment(pts[i], pts[i + 1], cumDist[i], target))
        }
        allSegProjs.sortBy { it.distMeters }

        val selected = ArrayList<ProjectedPos>(MAX_CANDIDATES_PER_STOP)
        for (cand in allSegProjs) {
            if (selected.isNotEmpty() && cand.distMeters > CANDIDATE_RADIUS_METERS) break
            val tooClose = selected.any { abs(it.sMeters - cand.sMeters) < MIN_CANDIDATE_SEPARATION_METERS }
            if (!tooClose) {
                selected.add(cand)
                if (selected.size >= MAX_CANDIDATES_PER_STOP) break
            }
        }
        return selected
    }

    /**
     * Находит оптимальную проекцию соседней остановки [target] строго в диапазоне `[minS, maxS]`.
     */
    private fun findBestProjectionInRange(
        pts: List<Pair<Double, Double>>,
        cumDist: DoubleArray,
        target: Pair<Double, Double>,
        minS: Double,
        maxS: Double,
        preferredS: Double
    ): ProjectedPos? {
        if (maxS <= minS) return null
        var best: ProjectedPos? = null
        var bestScore = Double.POSITIVE_INFINITY

        for (i in 0 until pts.lastIndex) {
            val segStartS = cumDist[i]
            val segEndS = cumDist[i + 1]
            if (segEndS < minS || segStartS > maxS) continue

            val segLen = segEndS - segStartS
            val proj = if (segLen <= 1e-6) {
                projectOntoSegment(pts[i], pts[i + 1], segStartS, target)
            } else {
                val raw = projectOntoSegment(pts[i], pts[i + 1], segStartS, target)
                val clampedS = raw.sMeters.coerceIn(minS, maxS)
                if (abs(clampedS - raw.sMeters) <= 1e-6) {
                    raw
                } else {
                    val t = ((clampedS - segStartS) / segLen).coerceIn(0.0, 1.0)
                    val lat = pts[i].first + (pts[i + 1].first - pts[i].first) * t
                    val lon = pts[i].second + (pts[i + 1].second - pts[i].second) * t
                    val dist = GeoUtils.haversineMeters(lat, lon, target.first, target.second)
                    ProjectedPos(sMeters = clampedS, distMeters = dist, lat = lat, lon = lon)
                }
            }

            // Небольшой приоритет точкам на ожидаемом расстоянии от посадки/высадки (защита от петель)
            val score = proj.distMeters + abs(proj.sMeters - preferredS) * 0.04
            if (score < bestScore) {
                bestScore = score
                best = proj
            }
        }
        return best
    }

    private fun buildCumulativeDistances(pts: List<Pair<Double, Double>>): DoubleArray {
        val cum = DoubleArray(pts.size)
        var acc = 0.0
        for (i in 1 until pts.size) {
            acc += GeoUtils.haversineMeters(
                pts[i - 1].first, pts[i - 1].second,
                pts[i].first, pts[i].second
            )
            cum[i] = acc
        }
        return cum
    }

    /**
     * Проецирует точку [target] на отрезок [a] -> [b] в локальной метрической плоскости.
     */
    private fun projectOntoSegment(
        a: Pair<Double, Double>,
        b: Pair<Double, Double>,
        segStartS: Double,
        target: Pair<Double, Double>
    ): ProjectedPos {
        val refLatRad = Math.toRadians((a.first + b.first) * 0.5)
        val metersPerDegLat = 111_132.92
        val metersPerDegLon = 111_412.84 * cos(refLatRad)

        val ax = 0.0
        val ay = 0.0
        val bx = (b.second - a.second) * metersPerDegLon
        val by = (b.first - a.first) * metersPerDegLat
        val px = (target.second - a.second) * metersPerDegLon
        val py = (target.first - a.first) * metersPerDegLat

        val dx = bx - ax
        val dy = by - ay
        val segLenSq = dx * dx + dy * dy
        val segLen = hypot(dx, dy)

        val t = if (segLenSq <= 1e-9) {
            0.0
        } else {
            ((px * dx + py * dy) / segLenSq).coerceIn(0.0, 1.0)
        }

        val projLat = a.first + (b.first - a.first) * t
        val projLon = a.second + (b.second - a.second) * t
        val distMeters = GeoUtils.haversineMeters(projLat, projLon, target.first, target.second)

        return ProjectedPos(
            sMeters = segStartS + segLen * t,
            distMeters = distMeters,
            lat = projLat,
            lon = projLon
        )
    }

    /**
     * Извлекает точный под-отрезок полилинии на интервале дистанций `[sStart, sEnd]`,
     * вставляя интерполированные граничные точки и сохраняя исходные вершины, если разрез совпадает с вершиной.
     */
    private fun extractSubPolyline(
        pts: List<Pair<Double, Double>>,
        cumDist: DoubleArray,
        sStart: Double,
        sEnd: Double
    ): List<Pair<Double, Double>> {
        if (pts.size < 2 || sEnd <= sStart) return emptyList()
        val result = ArrayList<Pair<Double, Double>>()

        val startPoint = interpolateAtDistance(pts, cumDist, sStart)
        result.add(startPoint)

        for (i in pts.indices) {
            val s = cumDist[i]
            if (s > sStart + VERTEX_SNAP_EPSILON_METERS && s < sEnd - VERTEX_SNAP_EPSILON_METERS) {
                result.add(pts[i])
            }
        }

        val endPoint = interpolateAtDistance(pts, cumDist, sEnd)
        if (result.last() != endPoint) {
            result.add(endPoint)
        }
        return result
    }

    private fun interpolateAtDistance(
        pts: List<Pair<Double, Double>>,
        cumDist: DoubleArray,
        targetS: Double
    ): Pair<Double, Double> {
        val clampedS = targetS.coerceIn(0.0, cumDist.last())
        // Если позиция совпадает с существующей вершиной (в пределах 1 м), возвращаем саму вершину без дрейфа
        for (i in pts.indices) {
            if (abs(cumDist[i] - clampedS) <= VERTEX_SNAP_EPSILON_METERS) {
                return pts[i]
            }
        }
        var lo = 0
        var hi = cumDist.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (cumDist[mid] <= clampedS) lo = mid else hi = mid
        }
        val segLen = cumDist[hi] - cumDist[lo]
        if (segLen <= 1e-6) return pts[lo]
        val t = ((clampedS - cumDist[lo]) / segLen).coerceIn(0.0, 1.0)
        val lat = pts[lo].first + (pts[hi].first - pts[lo].first) * t
        val lon = pts[lo].second + (pts[hi].second - pts[lo].second) * t
        return lat to lon
    }
}
