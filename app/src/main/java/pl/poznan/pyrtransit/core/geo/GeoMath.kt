package pl.poznan.pyrtransit.core.geo

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    const val EARTH_RADIUS_METERS: Double = 6_371_000.0
    const val METERS_PER_DEG_LAT: Double = 111_320.0
    const val POZNAN_COS_LAT: Double = 0.610
    const val METERS_PER_DEG_LON_POZNAN: Double = METERS_PER_DEG_LAT * POZNAN_COS_LAT
    const val PRECISE_METERS_PER_DEG_LAT: Double = 111_132.92
    const val PRECISE_METERS_PER_DEG_LON_BASE: Double = 111_412.84

    /** Квадрат расстояния на локальной плоскости Познани (без тригонометрии, для горячих циклов). */
    fun fastFlatDistanceSqMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat2 - lat1) * METERS_PER_DEG_LAT
        val dx = (lon2 - lon1) * METERS_PER_DEG_LON_POZNAN
        return dx * dx + dy * dy
    }

    fun fastFlatDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        sqrt(fastFlatDistanceSqMeters(lat1, lon1, lat2, lon2))

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)

        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val a = (sinDLat * sinDLat + cos(radLat1) * cos(radLat2) * sinDLon * sinDLon).coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_METERS * c
    }

    fun bearingRadians(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val deltaLambda = Math.toRadians(lon2 - lon1)
        val y = sin(deltaLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
        return atan2(y, x)
    }

    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val degrees = Math.toDegrees(bearingRadians(lat1, lon1, lat2, lon2))
        return ((degrees + 360.0) % 360.0).toFloat()
    }

    fun normalizeDegrees(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

    fun angularDiffDegrees(aDeg: Float, bDeg: Float): Float {
        val diff = abs(aDeg - bDeg) % 360f
        return if (diff > 180f) 360f - diff else diff
    }

    fun angularDiffDegrees(aDeg: Double, bDeg: Double): Double {
        val diff = abs(aDeg - bDeg) % 360.0
        return if (diff > 180.0) 360.0 - diff else diff
    }

    fun walkingTimeSeconds(distanceMeters: Double, speedMps: Double, minSeconds: Int = 15): Int {
        if (distanceMeters <= 0.0) return 0
        return ceil(distanceMeters / speedMps).toInt().coerceAtLeast(minSeconds)
    }
}
