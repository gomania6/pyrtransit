package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Трёхуровневый резолвер угла движения транспорта (`bearingDegrees: Float?`, 0° = север, по часовой стрелке):
 * 1. Если в GTFS-RT присутствует валидное поле `bearing` (`0f..360f`, включая `0f` = строго на север
 *    при подтверждённом поле в Protobuf `hasExplicitBearing` или ненулевой скорости) — используется напрямую.
 * 2. Если `bearing` в пакете отсутствует — вычисляется по проекции координат борта на ближайший сегмент
 *    геометрии `shape_id` (строго по ходу последовательности точек `shape_pt_sequence`), либо по вектору
 *    перемещения от предыдущей зафиксированной позиции того же `vehicleId` (если смещение `>= 15 м`).
 * 3. Если направление невозможно определить достоверно — возвращает `null` (стрелка не рисуется).
 */
object VehicleBearingResolver {

    const val MIN_DISPLACEMENT_METERS: Double = 15.0
    const val MAX_SHAPE_PROJECTION_DIST_METERS: Double = 120.0
    const val MIN_SPEED_FOR_ZERO_BEARING_MPS: Float = 0.3f
    const val POSITION_HISTORY_TTL_MS: Long = 5 * 60_000L

    fun normalizeDegrees(deg: Float): Float {
        val m = deg % 360f
        val norm = if (m < 0f) m + 360f else m
        return if (norm >= 360f) 0f else norm
    }

    /**
     * Географический азимут от точки 1 к точке 2 в градусах `[0, 360)` (0° = север, 90° = восток).
     */
    fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x)).toFloat()
        return normalizeDegrees(deg)
    }

    /**
     * Вычисляет азимут по проекции `(lat, lon)` на ближайший направленный сегмент `shape_id`
     * (по порядку точек `shape_pt_sequence`). Возвращает `null`, если полилиния пуста,
     * состоит из < 2 точек или борт находится дальше [maxDistMeters] от трассы.
     */
    fun computeBearingFromShape(
        shapePoints: List<Pair<Double, Double>>,
        lat: Double,
        lon: Double,
        maxDistMeters: Double = MAX_SHAPE_PROJECTION_DIST_METERS
    ): Float? {
        if (shapePoints.size < 2) return null
        var bestDistSq = Double.MAX_VALUE
        var bestSegIdx = -1

        for (i in 0 until shapePoints.lastIndex) {
            val (aLat, aLon) = shapePoints[i]
            val (bLat, bLon) = shapePoints[i + 1]
            val ax = (aLon - lon) * GeoUtils.METERS_PER_DEG_LON_POZNAN
            val ay = (aLat - lat) * GeoUtils.METERS_PER_DEG_LAT
            val bx = (bLon - lon) * GeoUtils.METERS_PER_DEG_LON_POZNAN
            val by = (bLat - lat) * GeoUtils.METERS_PER_DEG_LAT
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            if (lenSq < 1e-4) continue

            val t = (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val distSq = px * px + py * py
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestSegIdx = i
            }
        }

        if (bestSegIdx < 0) return null
        if (sqrt(bestDistSq) > maxDistMeters) return null

        val (aLat, aLon) = shapePoints[bestSegIdx]
        val (bLat, bLon) = shapePoints[bestSegIdx + 1]
        return computeBearingDegrees(aLat, aLon, bLat, bLon)
    }

    /**
     * Вычисляет азимут по вектору смещения между предыдущей и текущей точками того же борта,
     * только если расстояние `>= 15 м` (защита от GPS-дрейфа на остановке).
     */
    fun computeBearingFromDisplacement(
        prevLat: Double,
        prevLon: Double,
        currLat: Double,
        currLon: Double,
        minDisplacementMeters: Double = MIN_DISPLACEMENT_METERS
    ): Float? {
        val dist = GeoUtils.haversineMeters(prevLat, prevLon, currLat, currLon)
        if (!dist.isFinite() || dist < minDisplacementMeters) return null
        return computeBearingDegrees(prevLat, prevLon, currLat, currLon)
    }

    /**
     * Трёхуровневое определение угла движения `bearingDegrees: Float?`.
     *
     * @param gtfsBearing значение поля `position.bearing` из Protobuf (`null`, если поле не передано в Wire proto2).
     * @param hasExplicitBearing `true`, если Protobuf подтверждает наличие поля `bearing` (для Wire proto2: `pos.bearing != null`).
     * @param speedMps скорость из GTFS-RT (если присутствует).
     * @param currentLat текущая широта борта.
     * @param currentLon текущая долгота борта.
     * @param shapePoints опциональная геометрия `shape_id` в порядке `shape_pt_sequence`.
     * @param previousPosition опциональная предыдущая зафиксированная точка того же `vehicleId`.
     * @param previousDerivedBearing опциональный последний подтверждённый азимут при кратковременной остановке (< 15 м).
     */
    fun resolveBearingDegrees(
        gtfsBearing: Float?,
        hasExplicitBearing: Boolean = gtfsBearing != null,
        speedMps: Float? = null,
        currentLat: Double,
        currentLon: Double,
        shapePoints: List<Pair<Double, Double>> = emptyList(),
        previousPosition: Pair<Double, Double>? = null,
        previousDerivedBearing: Float? = null
    ): Float? {
        // Уровень 1: валидное поле bearing из GTFS-RT (включая 0f = строго на север!)
        if (gtfsBearing != null && gtfsBearing.isFinite() && gtfsBearing in 0f..360f) {
            val isZeroAccepted = hasExplicitBearing || (speedMps != null && speedMps >= MIN_SPEED_FOR_ZERO_BEARING_MPS)
            if (gtfsBearing > 0f || isZeroAccepted) {
                return normalizeDegrees(gtfsBearing)
            }
        }

        // Уровень 2а: проекция на направленный сегмент геометрии shape_id
        if (shapePoints.size >= 2) {
            computeBearingFromShape(shapePoints, currentLat, currentLon)?.let { return it }
        }

        // Уровень 2б: вектор перемещения от предыдущей позиции этого же vehicleId (>= 15 м)
        if (previousPosition != null) {
            computeBearingFromDisplacement(
                prevLat = previousPosition.first,
                prevLon = previousPosition.second,
                currLat = currentLat,
                currLon = currentLon
            )?.let { return it }
        }

        // Сохраняем ранее вычисленный азимут только при кратковременной стоянке (< 15 м)
        if (previousDerivedBearing != null && previousDerivedBearing.isFinite() && previousDerivedBearing in 0f..360f) {
            return normalizeDegrees(previousDerivedBearing)
        }

        // Уровень 3: достоверного направления нет — не рисуем фиктивную стрелку
        return null
    }
}

/**
 * Потокобезопасный трекер последних позиций по `vehicleId` для вычисления азимута по вектору
 * смещения (`>= 15 м`), когда GTFS-RT не передаёт поле `bearing`.
 */
class VehiclePositionHistoryTracker {
    private data class Anchor(
        val lat: Double,
        val lon: Double,
        val timestampMs: Long,
        val lastDerivedBearing: Float?
    )

    private val anchors = ConcurrentHashMap<String, Anchor>()

    fun resolveAndUpdate(
        vehicleId: String,
        gtfsBearing: Float?,
        speedMps: Float?,
        lat: Double,
        lon: Double,
        nowEpochMs: Long,
        shapePoints: List<Pair<Double, Double>> = emptyList()
    ): Float? {
        val prev = anchors[vehicleId]?.takeIf {
            (nowEpochMs - it.timestampMs) <= VehicleBearingResolver.POSITION_HISTORY_TTL_MS
        }

        val resolved = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = gtfsBearing,
            hasExplicitBearing = gtfsBearing != null,
            speedMps = speedMps,
            currentLat = lat,
            currentLon = lon,
            shapePoints = shapePoints,
            previousPosition = prev?.let { it.lat to it.lon },
            previousDerivedBearing = prev?.lastDerivedBearing
        )

        val shouldMoveAnchor = prev == null ||
            GeoUtils.haversineMeters(prev.lat, prev.lon, lat, lon) >= VehicleBearingResolver.MIN_DISPLACEMENT_METERS
        anchors[vehicleId] = if (shouldMoveAnchor) {
            Anchor(lat = lat, lon = lon, timestampMs = nowEpochMs, lastDerivedBearing = resolved)
        } else {
            prev.copy(timestampMs = nowEpochMs, lastDerivedBearing = resolved ?: prev.lastDerivedBearing)
        }

        if (anchors.size > 2048) {
            anchors.entries.removeIf { (_, a) ->
                (nowEpochMs - a.timestampMs) > VehicleBearingResolver.POSITION_HISTORY_TTL_MS
            }
        }
        return resolved
    }

    fun clear() {
        anchors.clear()
    }
}
