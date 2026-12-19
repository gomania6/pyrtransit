package pl.poznan.pyrtransit.data.gtfs

import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.core.geo.GeoMath

/** Фасад геодезических расчётов; делегирует реализации в [GeoMath]. */
object GeoUtils {
    const val METERS_PER_DEG_LAT = GeoMath.METERS_PER_DEG_LAT
    const val POZNAN_COS_LAT = GeoMath.POZNAN_COS_LAT
    const val METERS_PER_DEG_LON_POZNAN = GeoMath.METERS_PER_DEG_LON_POZNAN

    fun fastFlatDistanceSqMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        GeoMath.fastFlatDistanceSqMeters(lat1, lon1, lat2, lon2)

    fun fastFlatDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        GeoMath.fastFlatDistanceMeters(lat1, lon1, lat2, lon2)

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        GeoMath.haversineMeters(lat1, lon1, lat2, lon2)

    fun walkingTimeSeconds(
        distanceMeters: Double,
        speedMps: Double = AppConfig.WALKING_SPEED_MPS
    ): Int = GeoMath.walkingTimeSeconds(distanceMeters, speedMps)
}
