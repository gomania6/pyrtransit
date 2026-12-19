package pl.poznan.pyrtransit.core.geo

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

data class SegmentProjection(
    val distanceAlongPolylineMeters: Double,
    val lateralDistanceMeters: Double,
    val lat: Double,
    val lon: Double,
    val fractionOnSegment: Double
)

object PolylineGeometry {

    fun buildCumulativeDistances(points: List<Pair<Double, Double>>): DoubleArray {
        val cumulative = DoubleArray(points.size)
        var accumulated = 0.0
        for (i in 1 until points.size) {
            accumulated += GeoMath.haversineMeters(
                points[i - 1].first,
                points[i - 1].second,
                points[i].first,
                points[i].second
            )
            cumulative[i] = accumulated
        }
        return cumulative
    }

    fun projectOntoSegment(
        start: Pair<Double, Double>,
        end: Pair<Double, Double>,
        segmentStartMeters: Double,
        targetLat: Double,
        targetLon: Double
    ): SegmentProjection {
        val refLatRad = Math.toRadians((start.first + end.first) * 0.5)
        val metersPerDegLat = GeoMath.PRECISE_METERS_PER_DEG_LAT
        val metersPerDegLon = GeoMath.PRECISE_METERS_PER_DEG_LON_BASE * cos(refLatRad)

        val bx = (end.second - start.second) * metersPerDegLon
        val by = (end.first - start.first) * metersPerDegLat
        val px = (targetLon - start.second) * metersPerDegLon
        val py = (targetLat - start.first) * metersPerDegLat

        val segLenSq = bx * bx + by * by
        val segLen = hypot(bx, by)
        val t = if (segLenSq <= 1e-9) {
            0.0
        } else {
            ((px * bx + py * by) / segLenSq).coerceIn(0.0, 1.0)
        }

        val projLat = start.first + (end.first - start.first) * t
        val projLon = start.second + (end.second - start.second) * t
        val lateralDist = GeoMath.haversineMeters(projLat, projLon, targetLat, targetLon)

        return SegmentProjection(
            distanceAlongPolylineMeters = segmentStartMeters + segLen * t,
            lateralDistanceMeters = lateralDist,
            lat = projLat,
            lon = projLon,
            fractionOnSegment = t
        )
    }

    fun interpolateAtDistance(
        points: List<Pair<Double, Double>>,
        cumulativeDistances: DoubleArray,
        targetMeters: Double,
        vertexSnapEpsilonMeters: Double = 0.0
    ): Pair<Double, Double> {
        val clamped = targetMeters.coerceIn(0.0, cumulativeDistances.last())
        if (vertexSnapEpsilonMeters > 0.0) {
            for (i in points.indices) {
                if (abs(cumulativeDistances[i] - clamped) <= vertexSnapEpsilonMeters) {
                    return points[i]
                }
            }
        }
        var lo = 0
        var hi = cumulativeDistances.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (cumulativeDistances[mid] <= clamped) lo = mid else hi = mid
        }
        val segLen = cumulativeDistances[hi] - cumulativeDistances[lo]
        if (segLen <= 1e-6) return points[lo]
        val t = ((clamped - cumulativeDistances[lo]) / segLen).coerceIn(0.0, 1.0)
        val lat = points[lo].first + (points[hi].first - points[lo].first) * t
        val lon = points[lo].second + (points[hi].second - points[lo].second) * t
        return lat to lon
    }
}
