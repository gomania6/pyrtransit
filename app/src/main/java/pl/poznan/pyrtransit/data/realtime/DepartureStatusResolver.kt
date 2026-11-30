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

    /**
     * Строгий поиск живого транспорта для сегмента маршрута по точному совпадению `gtfsTripId`
     * (или внутреннего `idx:<tripIdx>`, разрешённого через [RaptorBinaryStore.findTripIndexByGtfsId]).
     * Fallback-подстановка случайного ближайшего вагона с тем же `route_short_name` запрещена.
     */
    fun findVehicleForLeg(
        leg: JourneyLeg.TransitLeg,
        vehicles: List<LiveVehicle>,
        excludeVehicleIds: Set<String> = emptySet()
    ): LiveVehicle? {
        if (vehicles.isEmpty() || leg.tripId.isBlank()) return null
        val normalizedLegTripId = stripKnownTripPrefixes(leg.tripId)
        return vehicles.firstOrNull { v ->
            if (v.vehicleId in excludeVehicleIds) return@firstOrNull false
            isExactTripMatch(leg.tripId, normalizedLegTripId, v)
        }
    }

    /**
     * Поиск живого транспорта для отображения на карте деталей поездки:
     * 1. Строгое совпадение `trip_id` (без fallback по `route_short_name`).
     * 2. Проверка согласованности направления (`bearing`) и последовательности остановок (`stop_sequence` / `stop_id`),
     *    чтобы на карте не отображался вагон встречного направления или уже проехавший остановку посадки пользователя.
     */
    fun findVehicleForRouteMap(
        leg: JourneyLeg.TransitLeg,
        vehicles: List<LiveVehicle>,
        excludeVehicleIds: Set<String> = emptySet()
    ): LiveVehicle? {
        val matched = findVehicleForLeg(leg, vehicles, excludeVehicleIds) ?: return null
        if (!isVehicleConsistentWithLegForMap(leg, matched)) return null
        return matched
    }

    /**
     * Проверяет, что вагон едет в попутном направлении и ещё не проехал остановку посадки пользователя.
     */
    fun isVehicleConsistentWithLegForMap(
        leg: JourneyLeg.TransitLeg,
        vehicle: LiveVehicle
    ): Boolean {
        // 1. Не показываем транспорт, который уже проехал остановку посадки пользователя
        if (hasVehiclePassedBoardingStop(leg, vehicle)) {
            return false
        }
        // 2. Проверка направления движения по азимуту (если передан валидный bearing)
        val vBearing = vehicle.bearing
        if (vBearing != null && vBearing > 0f && leg.stops.size >= 2) {
            val nextStop = leg.stops[1]
            val legBearingDeg = computeBearingDegrees(
                leg.boardingStop.latitude, leg.boardingStop.longitude,
                nextStop.latitude, nextStop.longitude
            )
            if (angularDiffDegrees(vBearing.toDouble(), legBearingDeg) > 130.0) {
                return false
            }
        }
        return true
    }

    /**
     * Стабилизированный расчёт оставшихся минут до отправления с защитой от отката назад
     * («2 мин → 1 мин → 2 мин») при незначительном дрейфе задержки.
     */
    fun stabilizeCountdownMinutes(
        previousShownMinutes: Int?,
        rawRemainingSec: Int,
        previousDelaySec: Int?,
        currentDelaySec: Int
    ): Int {
        val computedMinutes = (rawRemainingSec / 60).coerceAtLeast(0)
        if (previousShownMinutes == null) return computedMinutes
        // Разрешаем рост счётчика минут только при реальном существенном росте задержки (>= 45 сек)
        val delayDelta = if (previousDelaySec != null) currentDelaySec - previousDelaySec else 0
        return if (computedMinutes > previousShownMinutes && delayDelta < 45) {
            previousShownMinutes
        } else {
            computedMinutes
        }
    }

    private fun isExactTripMatch(
        rawLegTripId: String,
        normalizedLegTripId: String,
        vehicle: LiveVehicle
    ): Boolean {
        if (vehicle.resolvedTripIdxKey != null && vehicle.resolvedTripIdxKey == rawLegTripId) {
            return true
        }
        val vTrip = vehicle.tripId?.takeIf { it.isNotBlank() } ?: return false
        if (vTrip == rawLegTripId || vTrip == normalizedLegTripId) {
            return true
        }
        val normalizedVehicleTripId = stripKnownTripPrefixes(vTrip)
        return normalizedVehicleTripId == normalizedLegTripId
    }

    private fun stripKnownTripPrefixes(tripId: String): String {
        var s = TransitGraphBuilder.stripOvernightPrefix(tripId)
        if (s.startsWith("cur_")) s = s.removePrefix("cur_")
        else if (s.startsWith("next_")) s = s.removePrefix("next_")
        return s
    }

    private fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dLambda) * cos(phi2)
        val x = cos(phi1) * kotlin.math.sin(phi2) - kotlin.math.sin(phi1) * cos(phi2) * cos(dLambda)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    private fun angularDiffDegrees(a: Double, b: Double): Double {
        val diff = kotlin.math.abs(a - b) % 360.0
        return if (diff > 180.0) 360.0 - diff else diff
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
