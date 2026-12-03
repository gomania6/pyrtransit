package pl.poznan.pyrtransit.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import kotlin.math.ceil

/**
 * Направленная пользовательская («любимая») пересадка, строго привязанная к конкретным платформам
 * (`stop_id`) и опционально к линиям/направлениям (`routeShortName` / `headsign`),
 * чтобы при развороте маршрута в обратную сторону (`B → A`) связка не срабатывала вхолостую.
 */
@Immutable
@Serializable
data class CustomTransfer(
    val id: String,
    val fromStopId: String,
    val fromStopName: String,
    val fromStopCode: String? = null,
    val fromRouteShortName: String? = null,
    val fromHeadsign: String? = null,
    val toStopId: String,
    val toStopName: String,
    val toStopCode: String? = null,
    val toRouteShortName: String? = null,
    val toHeadsign: String? = null,
    val walkDurationSec: Int,
    val isEnabled: Boolean = true
) {
    /**
     * Проверяет, подходит ли прибывающий сегмент [routeShortName] / [headsign]
     * под условие высадки на [fromStopId].
     */
    fun matchesIncoming(routeShortName: String, headsign: String): Boolean {
        if (!isEnabled) return false
        if (!fromRouteShortName.isNullOrBlank() &&
            !routeShortName.trim().equals(fromRouteShortName.trim(), ignoreCase = true)
        ) {
            return false
        }
        if (!fromHeadsign.isNullOrBlank() &&
            !headsign.trim().equals(fromHeadsign.trim(), ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    /**
     * Проверяет строго направленное совпадение пересадки между двумя последовательными
     * транзитными сегментами маршрута:
     * 1) высадка на `fromStopId` и посадка на `toStopId`;
     * 2) совпадение линий и направлений (если пользователь их указал).
     */
    fun matchesTransfer(
        fromLeg: JourneyLeg.TransitLeg,
        toLeg: JourneyLeg.TransitLeg
    ): Boolean {
        if (!isEnabled) return false
        if (fromLeg.alightingStop.stopId != fromStopId) return false
        if (toLeg.boardingStop.stopId != toStopId) return false
        if (!matchesIncoming(fromLeg.routeShortName, fromLeg.headsign)) return false
        if (!toRouteShortName.isNullOrBlank() &&
            !toLeg.routeShortName.trim().equals(toRouteShortName.trim(), ignoreCase = true)
        ) {
            return false
        }
        if (!toHeadsign.isNullOrBlank() &&
            !toLeg.headsign.trim().equals(toHeadsign.trim(), ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    val walkMinutesRounded: Int
        get() = ((walkDurationSec + 30) / 60).coerceAtLeast(1)

    companion object {
        const val WALK_SPEED_MPS: Double = 1.25
        const val WALK_BUFFER_SEC: Int = 30
        const val MAX_TRANSFER_DISTANCE_METERS: Double = 1200.0

        fun computeWalkDurationSec(distanceMeters: Double): Int {
            val safeDist = distanceMeters.coerceAtLeast(0.0)
            return ceil(safeDist / WALK_SPEED_MPS).toInt() + WALK_BUFFER_SEC
        }

        fun computeWalkDurationSec(
            fromLat: Double,
            fromLon: Double,
            toLat: Double,
            toLon: Double
        ): Int {
            val dist = GeoUtils.haversineMeters(fromLat, fromLon, toLat, toLon)
            return computeWalkDurationSec(dist)
        }
    }
}

/**
 * Конкретная пара «линия → направление (`headsign`)», проходящая через данную платформу (`stop_id`).
 */
@Immutable
data class PlatformLineDirection(
    val routeShortName: String,
    val routeType: Int,
    val headsign: String,
    val routeColorHex: String? = null
)

/**
 * Индивидуальная остановочная платформа (`stop_id`) для выбора на офлайн-карте
 * с точными координатами, кодом платформы, азимутом движения и списком линий/направлений.
 */
@Immutable
data class StopPlatformInfo(
    val stopId: String,
    val stopName: String,
    val stopCode: String?,
    val platformCode: String,
    val latitude: Double,
    val longitude: Double,
    val zoneId: String,
    val hasTram: Boolean,
    val hasBus: Boolean,
    val hasRail: Boolean,
    val bearingDegrees: Float?,
    val alightingDirections: List<PlatformLineDirection>,
    val boardingDirections: List<PlatformLineDirection>
) {
    val displayCode: String?
        get() = stopCode?.takeIf { it.isNotBlank() }
            ?: platformCode.takeIf { it.isNotBlank() }
}
