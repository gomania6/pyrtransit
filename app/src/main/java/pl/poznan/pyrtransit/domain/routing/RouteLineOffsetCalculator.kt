package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.GeoUtils

/**
 * Вычисляет боковое смещение (`lineOffset` в dp) для накладывающихся плеч маршрута на карте MapLibre.
 * Если две полилинии разного цвета проходят по одной улице, вторая линия сдвигается на 2–3 dp,
 * чтобы обе линии были отчётливо видны рядом друг с другом.
 */
object RouteLineOffsetCalculator {

    fun computeLineOffsetsDp(
        polylines: List<List<Pair<Double, Double>>>,
        overlapDistanceMeters: Double = 28.0,
        offsetDp: Float = 2.6f
    ): FloatArray {
        val count = polylines.size
        val offsets = FloatArray(count)
        if (count <= 1) return offsets

        val overlapDistSq = overlapDistanceMeters * overlapDistanceMeters
        for (j in 1 until count) {
            val polyJ = polylines[j]
            if (polyJ.size < 2) continue

            for (i in 0 until j) {
                val polyI = polylines[i]
                if (polyI.size < 2) continue

                if (polylinesOverlap(polyI, polyJ, overlapDistSq)) {
                    if (offsets[i] == 0f) {
                        offsets[i] = -offsetDp * 0.5f
                    }
                    offsets[j] = if (offsets[i] <= 0f) offsetDp else -offsetDp
                    break
                }
            }
        }
        return offsets
    }

    private fun polylinesOverlap(
        a: List<Pair<Double, Double>>,
        b: List<Pair<Double, Double>>,
        thresholdDistSq: Double
    ): Boolean {
        var matchingVertices = 0
        val stepB = if (b.size > 40) b.size / 40 else 1
        val stepA = if (a.size > 60) a.size / 60 else 1
        var bi = 0
        while (bi < b.size) {
            val (bLat, bLon) = b[bi]
            var ai = 0
            var close = false
            while (ai < a.size) {
                val (aLat, aLon) = a[ai]
                if (GeoUtils.fastFlatDistanceSqMeters(aLat, aLon, bLat, bLon) <= thresholdDistSq) {
                    close = true
                    break
                }
                ai += stepA
            }
            if (close) {
                matchingVertices++
                if (matchingVertices >= 2) return true
            }
            bi += stepB
        }
        return false
    }
}
