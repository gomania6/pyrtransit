package pl.poznan.pyrtransit.domain.navigation

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot

data class ConstrainedProjection(
    val sMeters: Double,
    val distMeters: Double,
    val lat: Double,
    val lon: Double,
    val segmentBearingDeg: Float?
)

data class TelemetryRenderSample(
    val lat: Double,
    val lon: Double,
    val bearingDeg: Float?,
    val speedMps: Float,
    val isStale: Boolean,
    val alpha: Float,
    val sMeters: Double
)

/**
 * Движок телеметрии транспорта (Map Matching + 60 FPS Dead Reckoning по `shape_id`):
 * - Проецирует сырые координаты борта/GPS на ближайший попутный сегмент `shape_id`
 *   с учётом азимута и монотонного прогресса вдоль трассы (без перескока на встречный путь).
 * - Между редкими пакетами GTFS-RT (10–15 с) плавно интерполирует движение со скоростью борта,
 *   естественно замедляя перед следующей остановкой при задержке пакета.
 * - При отсутствии обновлений > 45 с переводит маркер в полупрозрачный режим (`alpha = 0.55f`).
 */
class VehicleTelemetryEngine {

    private data class VehicleTrack(
        val polyline: List<Pair<Double, Double>>,
        val cumDist: DoubleArray,
        val isSnappedToShape: Boolean,
        val rawLat: Double,
        val rawLon: Double,
        var anchorS: Double,
        var anchorTimeMs: Long,
        var speedMps: Double,
        var bearingDeg: Float?,
        var lastPacketEpochMs: Long,
        var nextStopSMeters: Double?,
        var minSMeters: Double
    )

    private val tracks = HashMap<String, VehicleTrack>(8)

    fun reset() {
        tracks.clear()
    }

    fun retainKeys(activeKeys: Set<String>) {
        tracks.keys.retainAll(activeKeys)
    }

    fun updatePacket(
        vehicleKey: String,
        polyline: List<Pair<Double, Double>>,
        cumDist: DoubleArray,
        lat: Double,
        lon: Double,
        bearingDeg: Float?,
        speedMps: Float?,
        packetEpochMs: Long?,
        nowMillis: Long,
        nextStopSMeters: Double? = null
    ): TelemetryRenderSample {
        val totalLen = cumDist.lastOrNull() ?: 0.0
        val existing = tracks[vehicleKey]
        val minS = if (existing != null && existing.polyline.size == polyline.size) existing.minSMeters else 0.0

        val effectiveBearing = bearingDeg ?: existing?.bearingDeg
        val projected = if (polyline.size >= 2 && totalLen > 1.0) {
            projectOntoShapeConstrained(
                polyline = polyline,
                cumDist = cumDist,
                lat = lat,
                lon = lon,
                bearingDeg = effectiveBearing,
                minSMeters = minS
            )
        } else {
            null
        }
        val canSnapToShape = projected != null && projected.distMeters <= MAX_SNAP_DISTANCE_METERS
        val anchorS = if (canSnapToShape) projected!!.sMeters else 0.0

        val resolvedSpeed = when {
            speedMps != null && speedMps in 0f..35f -> speedMps.toDouble()
            canSnapToShape && existing != null && existing.isSnappedToShape && existing.polyline.size == polyline.size && (nowMillis - existing.anchorTimeMs) in 1_000L..60_000L -> {
                val movedS = (anchorS - existing.anchorS).coerceAtLeast(0.0)
                val dt = (nowMillis - existing.anchorTimeMs) / 1_000.0
                (movedS / dt).coerceIn(0.0, 22.0)
            }
            else -> DEFAULT_FALLBACK_SPEED_MPS
        }

        val effPacketMs = packetEpochMs?.takeIf { it > 0L } ?: nowMillis
        val track = VehicleTrack(
            polyline = polyline,
            cumDist = cumDist,
            isSnappedToShape = canSnapToShape,
            rawLat = lat,
            rawLon = lon,
            anchorS = anchorS,
            anchorTimeMs = nowMillis,
            speedMps = resolvedSpeed,
            bearingDeg = if (canSnapToShape) (projected?.segmentBearingDeg ?: effectiveBearing) else effectiveBearing,
            lastPacketEpochMs = effPacketMs,
            nextStopSMeters = if (canSnapToShape) nextStopSMeters else null,
            minSMeters = if (canSnapToShape) maxOf(minS, anchorS) else minS
        )
        tracks[vehicleKey] = track

        return interpolateTrack(track, nowMillis)
    }

    fun interpolateAt(vehicleKey: String, nowMillis: Long): TelemetryRenderSample? {
        val track = tracks[vehicleKey] ?: return null
        return interpolateTrack(track, nowMillis)
    }

    private fun interpolateTrack(track: VehicleTrack, nowMillis: Long): TelemetryRenderSample {
        val staleAgeMs = (nowMillis - track.lastPacketEpochMs).coerceAtLeast(0L)
        val isStale = staleAgeMs > STALE_TELEMETRY_MS
        val alpha = if (isStale) STALE_VEHICLE_ALPHA else 1.0f

        val totalLen = track.cumDist.lastOrNull() ?: 0.0
        if (!track.isSnappedToShape || track.polyline.size < 2 || totalLen <= 1.0) {
            return TelemetryRenderSample(
                lat = track.rawLat,
                lon = track.rawLon,
                bearingDeg = track.bearingDeg,
                speedMps = track.speedMps.toFloat(),
                isStale = isStale,
                alpha = alpha,
                sMeters = track.anchorS
            )
        }

        val dtSec = ((nowMillis - track.anchorTimeMs) / 1_000.0).coerceIn(0.0, MAX_EXTRAPOLATION_SEC)
        val rawAdvance = track.speedMps * dtSec
        val nextStopS = track.nextStopSMeters

        val advancedS = if (nextStopS != null && track.anchorS < nextStopS) {
            val stopCeiling = (nextStopS - STOP_APPROACH_BUFFER_METERS).coerceAtLeast(track.anchorS)
            val remaining = (stopCeiling - track.anchorS).coerceAtLeast(0.0)
            if (remaining <= 0.5) {
                stopCeiling
            } else if (remaining <= STOP_DECEL_ZONE_METERS || dtSec > PACKET_DELAY_DAMP_SEC) {
                // Плавное асимптотическое торможение перед остановкой при задержке пакета GTFS-RT
                track.anchorS + remaining * (1.0 - exp(-rawAdvance / remaining))
            } else if (rawAdvance <= remaining) {
                track.anchorS + rawAdvance
            } else {
                val tailAdvance = rawAdvance - remaining * 0.5
                track.anchorS + remaining * (1.0 - exp(-tailAdvance / remaining))
            }
        } else {
            // Без известной остановки впереди слегка притормаживаем экстраполяцию после 10 с ожидания
            val effAdvance = if (dtSec <= PACKET_DELAY_DAMP_SEC) {
                rawAdvance
            } else {
                val overSec = dtSec - PACKET_DELAY_DAMP_SEC
                track.speedMps * PACKET_DELAY_DAMP_SEC + track.speedMps * 0.45 * overSec
            }
            (track.anchorS + effAdvance).coerceIn(0.0, totalLen)
        }.coerceIn(0.0, totalLen)

        val (lat, lon, tangentBearing) = VirtualRiderTracker.interpolatePointAndBearing(
            track.polyline,
            track.cumDist,
            advancedS
        )
        return TelemetryRenderSample(
            lat = lat,
            lon = lon,
            bearingDeg = tangentBearing ?: track.bearingDeg,
            speedMps = track.speedMps.toFloat(),
            isStale = isStale,
            alpha = alpha,
            sMeters = advancedS
        )
    }

    companion object {
        const val STALE_TELEMETRY_MS: Long = 45_000L
        const val MAX_LIVE_VEHICLE_AGE_MS: Long = 5 * 60_000L
        const val MAX_SNAP_DISTANCE_METERS: Double = 120.0
        const val STALE_VEHICLE_ALPHA: Float = 0.55f
        const val DEFAULT_FALLBACK_SPEED_MPS: Double = 6.0

        private const val MAX_EXTRAPOLATION_SEC: Double = 20.0
        private const val PACKET_DELAY_DAMP_SEC: Double = 10.0
        private const val STOP_DECEL_ZONE_METERS: Double = 70.0
        private const val STOP_APPROACH_BUFFER_METERS: Double = 4.0

        /**
         * Проецирует координату `(lat, lon)` на полилинию `shape_id` с учётом азимута и индекса прогресса.
         * Защищает от привязки к встречному направлению или к уже пройденному витку маршрута.
         */
        fun projectOntoShapeConstrained(
            polyline: List<Pair<Double, Double>>,
            cumDist: DoubleArray,
            lat: Double,
            lon: Double,
            bearingDeg: Float?,
            minSMeters: Double = 0.0
        ): ConstrainedProjection {
            if (polyline.size < 2 || cumDist.size < polyline.size) {
                val pt = polyline.firstOrNull() ?: (lat to lon)
                return ConstrainedProjection(
                    sMeters = 0.0,
                    distMeters = GeoUtils.haversineMeters(pt.first, pt.second, lat, lon),
                    lat = pt.first,
                    lon = pt.second,
                    segmentBearingDeg = bearingDeg
                )
            }

            var bestScore = Double.MAX_VALUE
            var bestProj = ConstrainedProjection(0.0, Double.MAX_VALUE, polyline[0].first, polyline[0].second, bearingDeg)

            for (i in 0 until polyline.lastIndex) {
                val a = polyline[i]
                val b = polyline[i + 1]
                val refLatRad = Math.toRadians((a.first + b.first) * 0.5)
                val mLat = 111_132.92
                val mLon = 111_412.84 * cos(refLatRad)
                val bx = (b.second - a.second) * mLon
                val by = (b.first - a.first) * mLat
                val px = (lon - a.second) * mLon
                val py = (lat - a.first) * mLat
                val segLenSq = bx * bx + by * by
                val segLen = hypot(bx, by)
                val t = if (segLenSq <= 1e-9) 0.0 else ((px * bx + py * by) / segLenSq).coerceIn(0.0, 1.0)
                val projLat = a.first + (b.first - a.first) * t
                val projLon = a.second + (b.second - a.second) * t
                val distMeters = GeoUtils.haversineMeters(projLat, projLon, lat, lon)
                val candS = cumDist[i] + segLen * t

                val segBearing = VirtualRiderTracker.computeBearingDegrees(a.first, a.second, b.first, b.second)
                val headingPenalty = if (bearingDeg != null && segBearing != null) {
                    val diff = abs(((bearingDeg - segBearing) % 360f + 540f) % 360f - 180f).toDouble()
                    when {
                        diff > 110.0 -> 180.0
                        diff > 35.0 -> 1.5 * diff
                        else -> 0.0
                    }
                } else {
                    0.0
                }
                val backwardPenalty = if (minSMeters > 0.0 && candS < minSMeters - 35.0) 150.0 else 0.0
                val score = distMeters + headingPenalty + backwardPenalty

                if (score < bestScore) {
                    bestScore = score
                    bestProj = ConstrainedProjection(
                        sMeters = candS,
                        distMeters = distMeters,
                        lat = projLat,
                        lon = projLon,
                        segmentBearingDeg = segBearing
                    )
                }
            }
            return bestProj
        }
    }
}
