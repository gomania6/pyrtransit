package pl.poznan.pyrtransit.data.realtime

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.routing.TransitGraphBuilder
import kotlin.math.cos

sealed interface DepartureStatus {
    data class Upcoming(val minutesUntilDeparture: Int) : DepartureStatus
    data object Approaching : DepartureStatus
    data class Departed(val minutesAgo: Int) : DepartureStatus
}

data class ResolvedDepartureInfo(
    val scheduledDepartureSec: Int,
    val liveDelaySec: Int,
    val predictedDepartureSec: Int,
    val status: DepartureStatus,
    val hasRealtimeSignal: Boolean,
    val isDelayed: Boolean
)

/**
 * Единый расчёт статуса отправления с защитой от ложного «Отъехал» по GPS (Spatial / Sequence Lock).
 */
object DepartureStatusResolver {

    /** Окно после прогнозного времени (7 минут), в течение которого GPS-позиция до остановки блокирует статус «Отъехал». */
    const val SPATIAL_LOCK_GRACE_SEC = 7 * 60

    /** Погрешность GPS у посадочной остановки (35 м — в пределах 30–40 м). */
    const val STOP_PROXIMITY_TOLERANCE_METERS = 35.0

    /** Максимальное расстояние до посадочной остановки, в пределах которого считаем, что транспорт ещё подъезжает. */
    const val MAX_APPROACH_DISTANCE_METERS = 2_500.0

    fun findVehicleForLeg(
        leg: JourneyLeg.TransitLeg,
        vehicles: List<LiveVehicle>
    ): LiveVehicle? {
        if (vehicles.isEmpty()) return null
        val lookupId = TransitGraphBuilder.stripOvernightPrefix(leg.tripId)
        vehicles.firstOrNull { it.tripId == lookupId || it.tripId == leg.tripId }?.let { return it }
        val core = lookupId.substringAfter('_', "")
        if (core.isNotEmpty()) {
            vehicles.firstOrNull { it.tripId?.substringAfter('_', "") == core }?.let { return it }
        }
        return null
    }

    fun resolve(
        firstLeg: JourneyLeg.TransitLeg,
        referenceNowSec: Int,
        liveDelaySec: Int?,
        matchedVehicle: LiveVehicle?,
        isFutureDay: Boolean = false
    ): ResolvedDepartureInfo {
        val effectiveDelay = if (isFutureDay) 0 else (liveDelaySec ?: firstLeg.delaySeconds)
        val scheduledDep = firstLeg.boardingStop.scheduledTimeSec
        val predictedDep = scheduledDep + effectiveDelay
        val hasRealtime = !isFutureDay && (liveDelaySec != null || matchedVehicle != null || firstLeg.delaySeconds != 0)
        val isDelayed = !isFutureDay && kotlin.math.abs(effectiveDelay) >= 60

        val deltaSec = predictedDep - referenceNowSec
        if (deltaSec >= 0) {
            return ResolvedDepartureInfo(
                scheduledDepartureSec = scheduledDep,
                liveDelaySec = effectiveDelay,
                predictedDepartureSec = predictedDep,
                status = DepartureStatus.Upcoming(minutesUntilDeparture = deltaSec / 60),
                hasRealtimeSignal = hasRealtime,
                isDelayed = isDelayed
            )
        }

        val overdueSec = -deltaSec
        if (!isFutureDay && matchedVehicle != null && overdueSec <= SPATIAL_LOCK_GRACE_SEC) {
            if (!hasVehiclePassedBoardingStop(firstLeg, matchedVehicle)) {
                return ResolvedDepartureInfo(
                    scheduledDepartureSec = scheduledDep,
                    liveDelaySec = effectiveDelay,
                    predictedDepartureSec = predictedDep,
                    status = DepartureStatus.Approaching,
                    hasRealtimeSignal = true,
                    isDelayed = isDelayed
                )
            }
        }

        val minsAgo = ((overdueSec + 30) / 60).coerceAtLeast(1)
        return ResolvedDepartureInfo(
            scheduledDepartureSec = scheduledDep,
            liveDelaySec = effectiveDelay,
            predictedDepartureSec = predictedDep,
            status = DepartureStatus.Departed(minutesAgo = minsAgo),
            hasRealtimeSignal = hasRealtime,
            isDelayed = isDelayed
        )
    }

    /**
     * Проверяет, пересёк ли транспорт точку посадочной остановки по `stop_id` (Sequence Lock)
     * и по GPS-координатам с проекцией на вектор маршрута (Spatial Lock, погрешность 35 м).
     * Возвращает `false`, если транспорт ещё НЕ пересёк посадку (подъезжает или стоит на остановке).
     */
    fun hasVehiclePassedBoardingStop(
        leg: JourneyLeg.TransitLeg,
        vehicle: LiveVehicle
    ): Boolean {
        val boarding = leg.boardingStop

        // 1. Sequence / Stop ID Lock
        val curStopId = vehicle.currentStopId?.takeIf { it.isNotBlank() }
        if (curStopId != null) {
            if (curStopId == boarding.stopId) {
                return false
            }
            val idxInLeg = leg.stops.indexOfFirst { it.stopId == curStopId }
            if (idxInLeg > 0) {
                // Транспорт уже доехал до одной из последующих остановок нашего сегмента -> точно отъехал
                return true
            }
        }

        // 2. Spatial Lock по GPS-координатам относительно boardingStop -> nextStop
        val distToBoard = GeoUtils.haversineMeters(
            vehicle.latitude, vehicle.longitude,
            boarding.latitude, boarding.longitude
        )
        if (distToBoard <= STOP_PROXIMITY_TOLERANCE_METERS) {
            // В пределах 35 м от остановки посадки -> ещё стоит / подъезжает
            return false
        }
        if (distToBoard > MAX_APPROACH_DISTANCE_METERS) {
            return true
        }

        val nextStop = leg.stops.getOrNull(1) ?: return false
        val signedProgressMeters = projectAlongSegmentMeters(
            originLat = boarding.latitude,
            originLon = boarding.longitude,
            nextLat = nextStop.latitude,
            nextLon = nextStop.longitude,
            pointLat = vehicle.latitude,
            pointLon = vehicle.longitude
        )
        // Если проекция <= +35 м вдоль вектора к следующей остановке, автобус ещё НЕ прошёл посадку
        return signedProgressMeters > STOP_PROXIMITY_TOLERANCE_METERS
    }

    private fun projectAlongSegmentMeters(
        originLat: Double,
        originLon: Double,
        nextLat: Double,
        nextLon: Double,
        pointLat: Double,
        pointLon: Double
    ): Double {
        val cosLat = cos(Math.toRadians(originLat))
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cosLat

        val dxSeg = (nextLon - originLon) * mPerDegLon
        val dySeg = (nextLat - originLat) * mPerDegLat
        val segLen = kotlin.math.hypot(dxSeg, dySeg)
        if (segLen < 1.0) return 0.0

        val dxPt = (pointLon - originLon) * mPerDegLon
        val dyPt = (pointLat - originLat) * mPerDegLat

        return (dxPt * dxSeg + dyPt * dySeg) / segLen
    }
}
