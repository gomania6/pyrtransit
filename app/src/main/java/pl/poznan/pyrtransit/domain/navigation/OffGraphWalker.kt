package pl.poznan.pyrtransit.domain.navigation

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Детерминированный геохеш ~50×50 м для локального обучения «народных троп» в Room.
 * На широте Познани (~52.4°N): 0.00045° lat ≈ 50.0 м, 0.00072° lon ≈ 48.9 м.
 */
object GeoHash50m {
    private const val LAT_CELL_DEG = 0.00045
    private const val LON_CELL_DEG = 0.00072

    fun encode(lat: Double, lon: Double): String {
        val latCell = floor(lat / LAT_CELL_DEG).toInt()
        val lonCell = floor(lon / LON_CELL_DEG).toInt()
        return "${latCell}_${lonCell}"
    }
}

/**
 * Гибридный трекер пешеходных участков вне графа OSRM («Народные тропы»):
 * - При отклонении от линии OSRM > 28 м НЕ вызывает внешние запросы OSRM.
 * - Вычисляет вектор сближения (Closure Rate): если расстояние по прямой до целевой остановки
 *   стабильно сокращается, переключает отображение на прямой пунктирный луч к цели.
 * - Динамически пересчитывает оставшееся время пешком: `distanceMeters * 1.15 / clampedSpeedMps`
 *   (скорость ограничена диапазоном 1.0–1.8 м/с).
 */
class OffGraphWalker {

    private data class WalkHistorySample(
        val timestampMs: Long,
        val lat: Double,
        val lon: Double,
        val distToTargetMeters: Double
    )

    private val history = ArrayDeque<WalkHistorySample>(MAX_HISTORY_SAMPLES + 1)

    fun reset() {
        history.clear()
    }

    fun update(
        sample: DeviceLocationSample,
        plannedPolyline: List<Pair<Double, Double>>,
        targetLat: Double,
        targetLon: Double
    ): OffGraphWalkState {
        val directDist = GeoUtils.haversineMeters(sample.latitude, sample.longitude, targetLat, targetLon)

        val last = history.lastOrNull()
        if (last == null || sample.timestampMs > last.timestampMs) {
            history.addLast(
                WalkHistorySample(
                    timestampMs = sample.timestampMs,
                    lat = sample.latitude,
                    lon = sample.longitude,
                    distToTargetMeters = directDist
                )
            )
            while (history.size > MAX_HISTORY_SAMPLES) {
                history.removeFirst()
            }
            while (history.size > 2 && (sample.timestampMs - history.first().timestampMs) > HISTORY_WINDOW_MS) {
                history.removeFirst()
            }
        }

        val deviationMeters = if (plannedPolyline.size >= 2) {
            val cum = VirtualRiderTracker.buildCumulativeDistances(plannedPolyline)
            VirtualRiderTracker.projectOntoPolyline(plannedPolyline, cum, sample.latitude, sample.longitude).distMeters
        } else {
            0.0
        }

        val closureRateMps = computeClosureRateMps()
        val isSteadilyApproaching = closureRateMps >= MIN_CLOSURE_RATE_MPS && isMonotonicallyDecreasingEnough()
        val useDirectRay = deviationMeters > OFF_GRAPH_DEVIATION_THRESHOLD_METERS && isSteadilyApproaching

        val rawSpeed = estimateWalkingSpeedMps(sample)
        val clampedSpeed = rawSpeed.coerceIn(MIN_CLAMPED_WALK_SPEED_MPS, MAX_CLAMPED_WALK_SPEED_MPS)
        val estimatedRemainingSec = if (directDist <= 2.0) {
            0
        } else {
            ceil((directDist * WALK_DETOUR_FACTOR) / clampedSpeed).toInt().coerceAtLeast(0)
        }

        return OffGraphWalkState(
            isUsingDirectShortcutRay = useDirectRay,
            deviationMeters = deviationMeters,
            closureRateMps = closureRateMps,
            directDistanceMeters = directDist,
            clampedSpeedMps = clampedSpeed,
            estimatedRemainingSec = estimatedRemainingSec,
            rayFrom = if (useDirectRay) GeoPoint(sample.latitude, sample.longitude) else null,
            rayTo = if (useDirectRay) GeoPoint(targetLat, targetLon) else null
        )
    }

    private fun computeClosureRateMps(): Double {
        if (history.size < 2) return 0.0
        val oldest = history.first()
        val newest = history.last()
        val dtSec = (newest.timestampMs - oldest.timestampMs) / 1_000.0
        if (dtSec <= 0.5) return 0.0
        return (oldest.distToTargetMeters - newest.distToTargetMeters) / dtSec
    }

    private fun isMonotonicallyDecreasingEnough(): Boolean {
        if (history.size < 2) return false
        var decreasingSteps = 0
        var totalSteps = 0
        val list = history.toList()
        for (i in 1 until list.size) {
            totalSteps++
            if (list[i].distToTargetMeters < list[i - 1].distToTargetMeters - 0.5) {
                decreasingSteps++
            }
        }
        return totalSteps > 0 && decreasingSteps * 2 >= totalSteps
    }

    private fun estimateWalkingSpeedMps(sample: DeviceLocationSample): Double {
        val gpsSpeed = sample.speedMps?.toDouble()
        if (gpsSpeed != null && gpsSpeed > 0.3 && gpsSpeed < 3.5) {
            return gpsSpeed
        }
        if (history.size >= 2) {
            val oldest = history.first()
            val newest = history.last()
            val dtSec = (newest.timestampMs - oldest.timestampMs) / 1_000.0
            if (dtSec >= 1.0) {
                val moved = GeoUtils.haversineMeters(oldest.lat, oldest.lon, newest.lat, newest.lon)
                if (moved > 1.0) return moved / dtSec
            }
        }
        return DEFAULT_WALK_SPEED_MPS
    }

    companion object {
        /** Отклонение от линии OSRM, выше которого активируется гибридная логика «народной тропы» (25–30 м). */
        const val OFF_GRAPH_DEVIATION_THRESHOLD_METERS: Double = 28.0
        const val MIN_CLOSURE_RATE_MPS: Double = 0.25
        const val WALK_DETOUR_FACTOR: Double = 1.15
        const val MIN_CLAMPED_WALK_SPEED_MPS: Double = 1.0
        const val MAX_CLAMPED_WALK_SPEED_MPS: Double = 1.8
        const val DEFAULT_WALK_SPEED_MPS: Double = 1.25

        private const val MAX_HISTORY_SAMPLES: Int = 8
        private const val HISTORY_WINDOW_MS: Long = 30_000L
    }
}
