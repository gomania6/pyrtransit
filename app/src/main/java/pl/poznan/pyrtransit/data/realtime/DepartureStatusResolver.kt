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
    /** Жёсткий верхний предел удержания статуса `Approaching` через Spatial Lock (6 мин после эффективного отправления). */
    const val MAX_SPATIAL_LOCK_HOLD_SEC = 6 * 60
    const val SPATIAL_LOCK_GRACE_SEC = MAX_SPATIAL_LOCK_HOLD_SEC

    /**
     * Допустимый возраст серверного `LiveVehicle.timestampEpochSec` для Spatial Lock в онлайне (3 мин):
     * у ZTM Poznań бортовые метки времени на светофорах/конечных часто отстают на 30–120 с,
     * а свежесть самого фида уже гарантируется локальным `isRealtimeActive` (<= 90 с с момента HTTP-ответа).
     */
    const val MAX_VEHICLE_TELEMETRY_AGE_MS: Long = 3 * 60_000L

    /**
     * Мёртвая зона (deadband) для мелкого GPS-шума задержки (`-59..+59` с):
     * предотвращает перескакивание `formatClock` (`10:08 ↔ 10:07`) при колебании `-2 с`,
     * когда транспорт фактически идёт по расписанию (`isDelayed == false`).
     */
    const val DELAY_NOISE_DEADBAND_SEC: Int = 60

    /** Порог статичного расписания (59 с): в течение всей первой минуты отправления транспорт считается ещё на посадке (< 1 мин). */
    const val STATIC_DEPARTURE_GRACE_SEC = 59

    /** Погрешность GPS у посадочной остановки (55 м — покрывает погрешность GPS 30–50 м после остановки). */
    const val STOP_PROXIMITY_TOLERANCE_METERS = 55.0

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
     * 1. Строгое совпадение `trip_id` (с учётом префиксов `cur_`/`next_` и `idx:<tripIdx>`, без fallback по `route_short_name`).
     * 2. Проверка согласованности направления (`bearing`) относительно ближайшего участка маршрута,
     *    при этом транспорт продолжает отслеживаться на всём протяжении поездки — от подхода к посадке
     *    до конечной остановки высадки (не пропадает после проезда посадочной или промежуточной остановки).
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
     * Проверяет, что вагон с совпавшим `trip_id` едет в попутном направлении вдоль маршрута.
     * Проезд посадочной или промежуточной остановки НЕ сбрасывает привязку — маркер остаётся видимым
     * до завершения поездки.
     */
    fun isVehicleConsistentWithLegForMap(
        leg: JourneyLeg.TransitLeg,
        vehicle: LiveVehicle
    ): Boolean {
        // Проверка направления движения по азимуту ближайшего участка маршрута
        // (только если передан валидный bearing > 0 и транспорт движется; пустой directionId не отбрасывается)
        val vBearing = vehicle.bearing
        val isMoving = vehicle.speedMps == null || vehicle.speedMps >= 1.0f
        if (vBearing != null && vBearing > 0f && isMoving && leg.stops.size >= 2) {
            var nearestSegIdx = 0
            var bestDist = Double.MAX_VALUE
            for (i in 0 until leg.stops.lastIndex) {
                val midLat = (leg.stops[i].latitude + leg.stops[i + 1].latitude) * 0.5
                val midLon = (leg.stops[i].longitude + leg.stops[i + 1].longitude) * 0.5
                val d = GeoUtils.haversineMeters(vehicle.latitude, vehicle.longitude, midLat, midLon)
                if (d < bestDist) {
                    bestDist = d
                    nearestSegIdx = i
                }
            }
            val fromStop = leg.stops[nearestSegIdx]
            val toStop = leg.stops[nearestSegIdx + 1]
            val legBearingDeg = computeBearingDegrees(
                fromStop.latitude, fromStop.longitude,
                toStop.latitude, toStop.longitude
            )
            if (angularDiffDegrees(vBearing.toDouble(), legBearingDeg) > 135.0) {
                return false
            }
        }
        return true
    }

    /**
     * Округление таймеров в UI: `((etaMillis - nowMillis + 30_000) / 60_000).coerceAtLeast(0)`.
     */
    fun roundMinutesFromMillis(etaMillis: Long, nowMillis: Long): Int =
        (((etaMillis - nowMillis) + 30_000L) / 60_000L).toInt().coerceAtLeast(0)

    fun roundMinutesFromDeltaSec(deltaSec: Int): Int =
        roundMinutesFromMillis(deltaSec * 1_000L, 0L)

    /**
     * Вычисляет отображаемые минуты до отправления согласованно с часами устройства (`HH:MM`):
     * `floorDiv(departureSec, 60) - floorDiv(nowSec, 60)`, чтобы в `07:01` рейс на `07:07`
     * всегда показывал `6 min`, а при `< 30` сек до отправления — `0` (`< 1 min`).
     */
    fun clockAlignedMinutesUntil(departureSec: Int, nowSec: Int): Int {
        val deltaSec = departureSec - nowSec
        if (deltaSec < 30) return 0
        return (Math.floorDiv(departureSec, 60) - Math.floorDiv(nowSec, 60)).coerceAtLeast(1)
    }

    /**
     * Аналог [clockAlignedMinutesUntil] для epoch-миллисекунд.
     */
    fun clockAlignedMinutesUntilMillis(departureEpochMs: Long, nowEpochMs: Long): Int {
        val deltaMs = departureEpochMs - nowEpochMs
        if (deltaMs < 30_000L) return 0
        return (Math.floorDiv(departureEpochMs, 60_000L) - Math.floorDiv(nowEpochMs, 60_000L))
            .toInt()
            .coerceAtLeast(1)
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
        val computedMinutes = roundMinutesFromDeltaSec(rawRemainingSec)
        if (previousShownMinutes == null) return computedMinutes
        // Разрешаем рост счётчика минут только при реальном существенном росте задержки (>= 45 сек)
        val delayDelta = if (previousDelaySec != null) currentDelaySec - previousDelaySec else 0
        return if (computedMinutes > previousShownMinutes && delayDelta < 45) {
            previousShownMinutes
        } else {
            computedMinutes
        }
    }

    /**
     * Стабилизированный расчёт оставшихся минут, согласованный с часами устройства ([clockAlignedMinutesUntil]).
     */
    fun stabilizeCountdownMinutesForClock(
        previousShownMinutes: Int?,
        departureSec: Int,
        nowSec: Int,
        previousDelaySec: Int?,
        currentDelaySec: Int
    ): Int {
        val computedMinutes = clockAlignedMinutesUntil(departureSec, nowSec)
        if (previousShownMinutes == null) return computedMinutes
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

    /**
     * Расчёт статуса отправления по разнице времени `deltaSec = predictedDepartureSec - referenceNowSec`
     * без учёта GPS-позиции (статичное расписание или истечение Spatial Lock):
     * - `deltaSec > 0`: [DepartureStatus.Upcoming] (`deltaSec / 60` мин; `1..59` с -> `0` мин / `< 1 мин`);
     * - `-59 <= deltaSec <= 0`: [DepartureStatus.Approaching] (`< 1 мин`, транспорт на посадке в течение всей первой минуты);
     * - `deltaSec < -59`: [DepartureStatus.Departed] (`(-deltaSec / 60).coerceAtLeast(1)`, т.е. `-119..-60` -> `1` мин).
     */
    fun resolveStaticStatus(deltaSec: Int): DepartureStatus = when {
        deltaSec > 0 -> DepartureStatus.Upcoming(minutesUntilDeparture = roundMinutesFromDeltaSec(deltaSec))
        deltaSec >= -STATIC_DEPARTURE_GRACE_SEC -> DepartureStatus.Approaching
        else -> DepartureStatus.Departed(minutesAgo = ((-deltaSec) / 60).coerceAtLeast(1))
    }

    fun estimateVehicleDelaySec(
        leg: JourneyLeg.TransitLeg,
        vehicle: LiveVehicle
    ): Int? {
        vehicle.inferredDelaySeconds?.let { return it }
        val ts = vehicle.timestampEpochSec ?: return null
        if (ts <= 0L || leg.stops.isEmpty()) return null
        val matchedStop = when {
            !vehicle.currentStopId.isNullOrBlank() ->
                leg.stops.firstOrNull {
                    it.stopId == vehicle.currentStopId ||
                        RealtimeRepository.stripSchedulePrefixes(it.stopId) ==
                        RealtimeRepository.stripSchedulePrefixes(vehicle.currentStopId)
                }
            else -> null
        } ?: leg.stops.minByOrNull {
            GeoUtils.haversineMeters(vehicle.latitude, vehicle.longitude, it.latitude, it.longitude)
        } ?: return null
        val localTime = java.time.Instant.ofEpochSecond(ts)
            .atZone(java.time.ZoneId.of("Europe/Warsaw"))
            .toLocalTime()
        var vehicleSec = localTime.toSecondOfDay()
        if (matchedStop.scheduledTimeSec >= 86_400 && vehicleSec < 18_000) {
            vehicleSec += 86_400
        }
        val diff = vehicleSec - matchedStop.scheduledTimeSec
        val isAtOriginTerminus = vehicle.currentStopSequence != null && vehicle.currentStopSequence <= 1
        val minAllowed = if (isAtOriginTerminus) 0 else -RealtimeRepository.MAX_INFERRED_EARLY_SEC
        return if (diff in minAllowed..(45 * 60)) diff else null
    }

    fun resolve(
        firstLeg: JourneyLeg.TransitLeg,
        referenceNowSec: Int,
        liveDelaySec: Int?,
        matchedVehicle: LiveVehicle?,
        isFutureDay: Boolean = false,
        isRealtimeActive: Boolean = true,
        nowEpochMs: Long? = null
    ): ResolvedDepartureInfo {
        val scheduledDep = firstLeg.boardingStop.scheduledTimeSec
        // Жёсткий fallback в офлайне или при устаревшем GTFS-RT (> 90 с):
        // принудительно сбрасываем delay = 0, отключаем live-сигнал и считаем строго по статическому расписанию.
        if (!isFutureDay && !isRealtimeActive) {
            val staticDelta = scheduledDep - referenceNowSec
            val status = if (staticDelta > 0) {
                DepartureStatus.Upcoming(
                    minutesUntilDeparture = clockAlignedMinutesUntil(scheduledDep, referenceNowSec)
                )
            } else {
                resolveStaticStatus(staticDelta)
            }
            return ResolvedDepartureInfo(
                scheduledDepartureSec = scheduledDep,
                liveDelaySec = 0,
                predictedDepartureSec = scheduledDep,
                status = status,
                hasRealtimeSignal = false,
                isDelayed = false
            )
        }

        val freshVehicle = matchedVehicle?.takeIf { vehicle ->
            val vTsSec = vehicle.timestampEpochSec
            if (nowEpochMs == null || vTsSec == null || vTsSec <= 0L) {
                true
            } else {
                (nowEpochMs - vTsSec * 1_000L) <= MAX_VEHICLE_TELEMETRY_AGE_MS
            }
        }
        val inferredFromVehicle = if (!isFutureDay && liveDelaySec == null && freshVehicle != null) {
            estimateVehicleDelaySec(firstLeg, freshVehicle)
        } else {
            null
        }
        val rawDelay = if (isFutureDay) 0 else (liveDelaySec ?: inferredFromVehicle ?: firstLeg.delaySeconds)
        // Мёртвая зона для мелкого GPS-шума (-59..+59 с): исключает дребезг `10:08 ↔ 10:07` при `-2 с`
        val effectiveDelay = if (kotlin.math.abs(rawDelay) < DELAY_NOISE_DEADBAND_SEC) 0 else rawDelay
        val predictedDep = scheduledDep + effectiveDelay
        val hasRealtime = !isFutureDay && (liveDelaySec != null || freshVehicle != null || firstLeg.delaySeconds != 0)
        val isDelayed = !isFutureDay && kotlin.math.abs(effectiveDelay) >= DELAY_NOISE_DEADBAND_SEC

        val deltaSec = predictedDep - referenceNowSec
        if (deltaSec > 0) {
            return ResolvedDepartureInfo(
                scheduledDepartureSec = scheduledDep,
                liveDelaySec = effectiveDelay,
                predictedDepartureSec = predictedDep,
                status = DepartureStatus.Upcoming(
                    minutesUntilDeparture = clockAlignedMinutesUntil(predictedDep, referenceNowSec)
                ),
                hasRealtimeSignal = hasRealtime,
                isDelayed = isDelayed
            )
        }

        val overdueSec = -deltaSec
        if (!isFutureDay && freshVehicle != null) {
            val status = if (overdueSec <= MAX_SPATIAL_LOCK_HOLD_SEC &&
                !hasVehiclePassedBoardingStop(firstLeg, freshVehicle)
            ) {
                DepartureStatus.Approaching
            } else {
                DepartureStatus.Departed(minutesAgo = (overdueSec / 60).coerceAtLeast(1))
            }
            return ResolvedDepartureInfo(
                scheduledDepartureSec = scheduledDep,
                liveDelaySec = effectiveDelay,
                predictedDepartureSec = predictedDep,
                status = status,
                hasRealtimeSignal = true,
                isDelayed = isDelayed
            )
        }

        return ResolvedDepartureInfo(
            scheduledDepartureSec = scheduledDep,
            liveDelaySec = effectiveDelay,
            predictedDepartureSec = predictedDep,
            status = resolveStaticStatus(deltaSec),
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

        // 1. Sequence / Stop ID Lock (с нормализацией префиксов cur_/next_/ska_/rail_)
        val curStopId = vehicle.currentStopId?.takeIf { it.isNotBlank() }
        if (curStopId != null) {
            val normCurStop = RealtimeRepository.stripSchedulePrefixes(curStopId)
            val normBoardStop = RealtimeRepository.stripSchedulePrefixes(boarding.stopId)
            if (curStopId == boarding.stopId || normCurStop == normBoardStop) {
                return false
            }
            val idxInLeg = leg.stops.indexOfFirst {
                it.stopId == curStopId || RealtimeRepository.stripSchedulePrefixes(it.stopId) == normCurStop
            }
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
            // Транспорт ещё далеко на подходе к остановке посадки (и curStopId не среди следующих остановок сегмента)
            return false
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
