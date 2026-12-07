package pl.poznan.pyrtransit.domain.navigation

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class VirtualRiderEstimate(
    val position: GeoPoint,
    val bearingDeg: Float?,
    val source: PositionSource,
    val isScheduleFallback: Boolean,
    val distanceAlongShapeMeters: Double,
    val distanceToAlightMeters: Double
)

/**
 * Трекер «Виртуального пассажира»:
 * - Привязывает позицию пользователя к `vehicle_id` из `vehicle_positions.pb` и плавно интерполирует
 *   движение вдоль полилинии `shape_id` между обновлениями фида (10–15 сек), чтобы маркер не прыгал рывками.
 * - Реализует Dead-man switch: при потере связи с трекером борта или отсутствии сети плавно ведёт
 *   по расписанию с учётом последней известной задержки `delay` из `trip_updates.pb`.
 * - Предоставляет проверку совпадения вектора движения с `shape_id` для авто-определения посадки (`> 15 км/ч`).
 */
class VirtualRiderTracker {

    private var cachedShapeKey: Int = 0
    private var cachedShapePoints: List<Pair<Double, Double>> = emptyList()
    private var cachedCumDist: DoubleArray = DoubleArray(0)

    private var lastVehicleId: String? = null
    private var lastVehicleLat: Double = Double.NaN
    private var lastVehicleLon: Double = Double.NaN
    private var lastVehicleFeedTimestampSec: Long? = null
    private var lastVehicleObservedAtMs: Long = 0L
    private var anchorShapeS: Double = 0.0
    private var smoothedSpeedMps: Double = DEFAULT_TRANSIT_SPEED_MPS
    private var lastKnownDelaySec: Int = 0

    fun reset() {
        cachedShapeKey = 0
        cachedShapePoints = emptyList()
        cachedCumDist = DoubleArray(0)
        lastVehicleId = null
        lastVehicleLat = Double.NaN
        lastVehicleLon = Double.NaN
        lastVehicleFeedTimestampSec = null
        lastVehicleObservedAtMs = 0L
        anchorShapeS = 0.0
        smoothedSpeedMps = DEFAULT_TRANSIT_SPEED_MPS
        lastKnownDelaySec = 0
    }

    /**
     * Вычисляет текущую сглаженную позицию борта/виртуального пассажира.
     */
    fun estimatePosition(
        leg: JourneyLeg.TransitLeg,
        shapePoints: List<Pair<Double, Double>>,
        vehicle: LiveVehicle?,
        nowMillis: Long,
        nowSec: Int,
        tripDelaySec: Int?,
        isNetworkAvailable: Boolean
    ): VirtualRiderEstimate {
        if (tripDelaySec != null) {
            lastKnownDelaySec = tripDelaySec
        } else if (lastKnownDelaySec == 0 && leg.delaySeconds != 0) {
            lastKnownDelaySec = leg.delaySeconds
        }

        val polyline = resolvePolyline(leg, shapePoints)
        val cumDist = ensureCumDist(polyline)
        val totalLen = cumDist.lastOrNull() ?: 0.0

        val isVehicleFresh = isNetworkAvailable && vehicle != null && isVehicleDataFresh(vehicle, nowMillis)

        if (isVehicleFresh) {
            val projected = projectOntoPolyline(polyline, cumDist, vehicle.latitude, vehicle.longitude)
            val isNewFeedPacket = vehicle.vehicleId != lastVehicleId ||
                vehicle.timestampEpochSec != lastVehicleFeedTimestampSec ||
                abs(vehicle.latitude - lastVehicleLat) > 1e-6 ||
                abs(vehicle.longitude - lastVehicleLon) > 1e-6

            if (isNewFeedPacket) {
                val prevObservedMs = lastVehicleObservedAtMs
                val prevS = anchorShapeS
                val dtSec = if (prevObservedMs > 0L && vehicle.vehicleId == lastVehicleId) {
                    ((nowMillis - prevObservedMs) / 1_000.0).coerceAtLeast(0.5)
                } else {
                    0.0
                }
                val measuredSpeed = when {
                    vehicle.speedMps != null && vehicle.speedMps >= 0f -> vehicle.speedMps.toDouble()
                    dtSec >= 1.0 && projected.sMeters >= prevS -> (projected.sMeters - prevS) / dtSec
                    else -> smoothedSpeedMps
                }.coerceIn(0.0, MAX_TRANSIT_SPEED_MPS)

                smoothedSpeedMps = if (prevObservedMs > 0L && vehicle.vehicleId == lastVehicleId) {
                    smoothedSpeedMps * 0.4 + measuredSpeed * 0.6
                } else {
                    measuredSpeed.coerceAtLeast(DEFAULT_TRANSIT_SPEED_MPS * 0.5)
                }

                lastVehicleId = vehicle.vehicleId
                lastVehicleLat = vehicle.latitude
                lastVehicleLon = vehicle.longitude
                lastVehicleFeedTimestampSec = vehicle.timestampEpochSec
                lastVehicleObservedAtMs = nowMillis
                anchorShapeS = projected.sMeters
            }

            // Плавная интерполяция вперёд вдоль полилинии между обновлениями фида (ограничена 20 сек)
            val elapsedSec = ((nowMillis - lastVehicleObservedAtMs) / 1_000.0).coerceIn(0.0, MAX_INTERPOLATION_WINDOW_SEC)
            val interpolatedS = (anchorShapeS + smoothedSpeedMps * elapsedSec).coerceIn(0.0, totalLen)
            val (lat, lon, tangentBearing) = interpolatePointAndBearing(polyline, cumDist, interpolatedS)
            val alightDist = GeoUtils.haversineMeters(
                lat, lon,
                leg.alightingStop.latitude, leg.alightingStop.longitude
            )

            return VirtualRiderEstimate(
                position = GeoPoint(lat, lon),
                bearingDeg = tangentBearing ?: vehicle.bearing,
                source = PositionSource.VEHICLE_TRACKER,
                isScheduleFallback = false,
                distanceAlongShapeMeters = interpolatedS,
                distanceToAlightMeters = alightDist
            )
        }

        // Dead-man switch: нет связи с трекером борта или нет сети -> интерполяция по расписанию + delay
        return estimateBySchedule(
            leg = leg,
            polyline = polyline,
            cumDist = cumDist,
            nowSec = nowSec,
            delaySec = lastKnownDelaySec
        )
    }

    private fun isVehicleDataFresh(vehicle: LiveVehicle, nowMillis: Long): Boolean {
        val tsSec = vehicle.timestampEpochSec
        if (tsSec != null && tsSec > 0L) {
            val ageMs = nowMillis - tsSec * 1_000L
            if (ageMs > STALE_VEHICLE_FEED_MS) return false
        }
        return true
    }

    private fun estimateBySchedule(
        leg: JourneyLeg.TransitLeg,
        polyline: List<Pair<Double, Double>>,
        cumDist: DoubleArray,
        nowSec: Int,
        delaySec: Int
    ): VirtualRiderEstimate {
        val stops = leg.stops
        if (stops.size < 2) {
            val s = stops.firstOrNull()
            val pos = GeoPoint(s?.latitude ?: 0.0, s?.longitude ?: 0.0)
            return VirtualRiderEstimate(
                position = pos,
                bearingDeg = null,
                source = PositionSource.SCHEDULE_FALLBACK,
                isScheduleFallback = true,
                distanceAlongShapeMeters = 0.0,
                distanceToAlightMeters = 0.0
            )
        }

        var segIdx = 0
        for (i in 0 until stops.lastIndex) {
            val tNext = stops[i + 1].scheduledTimeSec + delaySec
            if (nowSec < tNext) {
                segIdx = i
                break
            }
            segIdx = i
        }

        val fromStop = stops[segIdx]
        val toStop = stops[segIdx + 1]
        val t0 = fromStop.scheduledTimeSec + delaySec
        val t1 = toStop.scheduledTimeSec + delaySec
        val span = (t1 - t0).coerceAtLeast(1)
        val fraction = ((nowSec - t0).toDouble() / span.toDouble()).coerceIn(0.0, 1.0)

        val totalLen = cumDist.lastOrNull() ?: 0.0
        val targetPos: GeoPoint
        val bearing: Float?
        val sMeters: Double

        if (polyline.size >= 2 && totalLen > 1.0) {
            val pFrom = projectOntoPolyline(polyline, cumDist, fromStop.latitude, fromStop.longitude)
            val pTo = projectOntoPolyline(polyline, cumDist, toStop.latitude, toStop.longitude)
            sMeters = (pFrom.sMeters + (pTo.sMeters - pFrom.sMeters) * fraction).coerceIn(0.0, totalLen)
            val (lat, lon, b) = interpolatePointAndBearing(polyline, cumDist, sMeters)
            targetPos = GeoPoint(lat, lon)
            bearing = b
        } else {
            val lat = fromStop.latitude + (toStop.latitude - fromStop.latitude) * fraction
            val lon = fromStop.longitude + (toStop.longitude - fromStop.longitude) * fraction
            targetPos = GeoPoint(lat, lon)
            bearing = computeBearingDegrees(fromStop.latitude, fromStop.longitude, toStop.latitude, toStop.longitude)
            sMeters = 0.0
        }

        val alightDist = GeoUtils.haversineMeters(
            targetPos.latitude, targetPos.longitude,
            leg.alightingStop.latitude, leg.alightingStop.longitude
        )

        return VirtualRiderEstimate(
            position = targetPos,
            bearingDeg = bearing,
            source = PositionSource.SCHEDULE_FALLBACK,
            isScheduleFallback = true,
            distanceAlongShapeMeters = sMeters,
            distanceToAlightMeters = alightDist
        )
    }

    private fun resolvePolyline(
        leg: JourneyLeg.TransitLeg,
        shapePoints: List<Pair<Double, Double>>
    ): List<Pair<Double, Double>> {
        if (shapePoints.size >= 2) return shapePoints
        return leg.stops.map { it.latitude to it.longitude }
    }

    private fun ensureCumDist(polyline: List<Pair<Double, Double>>): DoubleArray {
        val key = polyline.size * 31 +
            (polyline.firstOrNull()?.hashCode() ?: 0) * 17 +
            (polyline.lastOrNull()?.hashCode() ?: 0)
        if (key == cachedShapeKey && cachedShapePoints.size == polyline.size && cachedCumDist.size == polyline.size) {
            return cachedCumDist
        }
        val cum = buildCumulativeDistances(polyline)
        cachedShapeKey = key
        cachedShapePoints = polyline
        cachedCumDist = cum
        return cum
    }

    companion object {
        /** Порог скорости для автоматического определения посадки в транспорт: > 15 км/ч (~4.167 м/с). */
        const val AUTO_BOARDING_SPEED_MPS: Double = 15.0 / 3.6
        const val AUTO_BOARDING_MAX_SHAPE_DIST_METERS: Double = 90.0
        const val AUTO_BOARDING_MAX_BEARING_DIFF_DEG: Double = 45.0

        private const val DEFAULT_TRANSIT_SPEED_MPS: Double = 7.0
        private const val MAX_TRANSIT_SPEED_MPS: Double = 25.0
        private const val MAX_INTERPOLATION_WINDOW_SEC: Double = 20.0
        const val STALE_VEHICLE_FEED_MS: Long = 50_000L

        /**
         * Проверяет, совпадает ли вектор движения устройства с полилинией `shape_id`
         * на скорости > 15 км/ч (для автоперехода `WAITING_AT_STOP -> ON_BOARD`).
         */
        fun isMovementAlignedWithShape(
            sample: DeviceLocationSample,
            shapePoints: List<Pair<Double, Double>>
        ): Boolean {
            val speed = sample.speedMps?.toDouble() ?: return false
            if (speed <= AUTO_BOARDING_SPEED_MPS) return false
            if (shapePoints.size < 2) return false

            val cum = buildCumulativeDistances(shapePoints)
            val proj = projectOntoPolyline(shapePoints, cum, sample.latitude, sample.longitude)
            if (proj.distMeters > AUTO_BOARDING_MAX_SHAPE_DIST_METERS) return false

            val deviceBearing = sample.bearingDeg ?: return true
            val (_, _, shapeBearing) = interpolatePointAndBearing(shapePoints, cum, proj.sMeters)
            if (shapeBearing == null) return true

            val diff = angularDiffDegrees(deviceBearing.toDouble(), shapeBearing.toDouble())
            return diff <= AUTO_BOARDING_MAX_BEARING_DIFF_DEG
        }

        fun angularDiffDegrees(a: Double, b: Double): Double {
            val raw = abs((a - b) % 360.0)
            return if (raw > 180.0) 360.0 - raw else raw
        }

        fun buildCumulativeDistances(pts: List<Pair<Double, Double>>): DoubleArray {
            if (pts.isEmpty()) return DoubleArray(0)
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

        data class PolylineProjection(
            val sMeters: Double,
            val distMeters: Double,
            val lat: Double,
            val lon: Double
        )

        fun projectOntoPolyline(
            pts: List<Pair<Double, Double>>,
            cumDist: DoubleArray,
            targetLat: Double,
            targetLon: Double
        ): PolylineProjection {
            if (pts.size < 2) {
                val p = pts.firstOrNull() ?: (targetLat to targetLon)
                return PolylineProjection(
                    sMeters = 0.0,
                    distMeters = GeoUtils.haversineMeters(p.first, p.second, targetLat, targetLon),
                    lat = p.first,
                    lon = p.second
                )
            }
            var best = PolylineProjection(0.0, Double.MAX_VALUE, pts[0].first, pts[0].second)
            for (i in 0 until pts.lastIndex) {
                val a = pts[i]
                val b = pts[i + 1]
                val refLatRad = Math.toRadians((a.first + b.first) * 0.5)
                val mLat = 111_132.92
                val mLon = 111_412.84 * cos(refLatRad)
                val bx = (b.second - a.second) * mLon
                val by = (b.first - a.first) * mLat
                val px = (targetLon - a.second) * mLon
                val py = (targetLat - a.first) * mLat
                val segLenSq = bx * bx + by * by
                val segLen = hypot(bx, by)
                val t = if (segLenSq <= 1e-9) 0.0 else ((px * bx + py * by) / segLenSq).coerceIn(0.0, 1.0)
                val projLat = a.first + (b.first - a.first) * t
                val projLon = a.second + (b.second - a.second) * t
                val dist = GeoUtils.haversineMeters(projLat, projLon, targetLat, targetLon)
                if (dist < best.distMeters) {
                    best = PolylineProjection(
                        sMeters = cumDist[i] + segLen * t,
                        distMeters = dist,
                        lat = projLat,
                        lon = projLon
                    )
                }
            }
            return best
        }

        fun interpolatePointAndBearing(
            pts: List<Pair<Double, Double>>,
            cumDist: DoubleArray,
            targetS: Double
        ): Triple<Double, Double, Float?> {
            if (pts.isEmpty()) return Triple(0.0, 0.0, null)
            if (pts.size == 1) return Triple(pts[0].first, pts[0].second, null)

            val clampedS = targetS.coerceIn(0.0, cumDist.last())
            var lo = 0
            var hi = cumDist.lastIndex
            while (lo + 1 < hi) {
                val mid = (lo + hi) ushr 1
                if (cumDist[mid] <= clampedS) lo = mid else hi = mid
            }
            val segLen = cumDist[hi] - cumDist[lo]
            val t = if (segLen <= 1e-6) 0.0 else ((clampedS - cumDist[lo]) / segLen).coerceIn(0.0, 1.0)
            val lat = pts[lo].first + (pts[hi].first - pts[lo].first) * t
            val lon = pts[lo].second + (pts[hi].second - pts[lo].second) * t
            val bearing = computeBearingDegrees(pts[lo].first, pts[lo].second, pts[hi].first, pts[hi].second)
            return Triple(lat, lon, bearing)
        }

        fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float? {
            if (abs(lat2 - lat1) < 1e-7 && abs(lon2 - lon1) < 1e-7) return null
            val phi1 = Math.toRadians(lat1)
            val phi2 = Math.toRadians(lat2)
            val dLambda = Math.toRadians(lon2 - lon1)
            val y = sin(dLambda) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
            val theta = Math.toDegrees(atan2(y, x))
            return ((theta + 360.0) % 360.0).toFloat()
        }
    }
}
