package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.data.gtfs.GeoUtils

/**
 * Предстоящая остановка конкретного рейса `trip_id` с чётким разделением
 * планового времени по расписанию ([scheduledArrivalSec]) и прогнозного времени ([predictedArrivalSec]).
 */
@Immutable
data class VehicleUpcomingStop(
    val stopId: String,
    val stopName: String,
    /** 1-based порядковый номер остановки в данном `trip_id` */
    val stopSequence: Int,
    val latitude: Double,
    val longitude: Double,
    /** Плановое время прибытия/отправления по офлайн-расписанию (секунды с полуночи) */
    val scheduledArrivalSec: Int,
    /** Прогнозное время с учётом задержки/опережения GTFS-RT (секунды с полуночи) */
    val predictedArrivalSec: Int,
    /** Задержка (> 0) или опережение (< 0) в секундах из `trip_updates.pb` */
    val delaySeconds: Int,
    /** `true`, если прогноз подтверждён данными `trip_updates.pb`; `false` — чистое расписание */
    val isRealtimePrediction: Boolean,
    /** `true` для конечной остановки этого конкретного `trip_id` (включая укороченные рейсы) */
    val isTerminus: Boolean,
    /** `true` для ближайшей следующей остановки */
    val isNextStop: Boolean
)

/**
 * Строгий резолвер предстоящих остановок для карточки выбранного борта:
 * - Работает **исключительно** по точному совпадению `trip_id` в офлайн-графе [RaptorSchedule]
 *   (никогда не подставляет общий список остановок `route_id`, исключая путаницу направлений и *kurs skrócony*).
 * - Определяет текущую позицию по `currentStopSequence` / `currentStopId` из GTFS-RT или ближайшей точке трассы,
 *   отсекает уже пройденные остановки и применяет задержку/опережение из `trip_updates.pb` по каждой остановке.
 */
object VehicleUpcomingStopsResolver {

    private const val PASSED_STOP_GRACE_SEC = 60
    private const val PASSED_GPS_FORWARD_THRESHOLD_METERS = 35.0

    fun findExactTripIndex(schedule: RaptorSchedule, tripId: String?): Int {
        if (tripId.isNullOrBlank()) return -1
        val direct = schedule.findTripIndex(tripId)
        if (direct >= 0) return direct
        if (schedule is RaptorData) {
            val core = tripId.substringAfter('_', "")
            if (core.isNotEmpty()) {
                for (i in 0 until schedule.tripCount) {
                    if (schedule.tripIds[i].substringAfter('_', "") == core) return i
                }
            }
        }
        return -1
    }

    /**
     * Возвращает список предстоящих остановок строго для [tripId] вплоть до его конечной.
     * Если [tripId] не найден в офлайн-расписании — возвращает пустой список.
     */
    fun resolveForTrip(
        schedule: RaptorSchedule,
        tripId: String?,
        currentStopId: String?,
        currentStopSequence: Int?,
        vehicleLat: Double,
        vehicleLon: Double,
        nowTimeSec: Int,
        delayForStop: (stopId: String, stopSequence: Int) -> Int?,
        fallbackTripDelaySec: Int? = null
    ): List<VehicleUpcomingStop> {
        val tripIdx = findExactTripIndex(schedule, tripId)
        if (tripIdx < 0) return emptyList()

        val patternIdx = schedule.tripPatternIndex(tripIdx)
        if (patternIdx !in 0 until schedule.patternCount) return emptyList()
        val stopCount = schedule.patternStopCount(patternIdx)
        if (stopCount < 2) return emptyList()

        // 1. Определяем текущую позицию борта на данном trip_id
        var matchedByStopId = -1
        var matchedByStopIdDist = Double.MAX_VALUE
        var nearestPos = 0
        var nearestDist = Double.MAX_VALUE

        for (pos in 0 until stopCount) {
            val sIdx = schedule.patternStopAt(patternIdx, pos)
            val sId = schedule.stopIds[sIdx]
            val d = GeoUtils.haversineMeters(vehicleLat, vehicleLon, schedule.stopLats[sIdx], schedule.stopLons[sIdx])
            if (d < nearestDist) {
                nearestDist = d
                nearestPos = pos
            }
            if (!currentStopId.isNullOrBlank() && sId == currentStopId && d < matchedByStopIdDist) {
                matchedByStopId = pos
                matchedByStopIdDist = d
            }
        }

        val hasGtfsStopMarker = matchedByStopId >= 0 || (currentStopSequence != null && currentStopSequence in 1..stopCount)
        val anchorPos = when {
            matchedByStopId >= 0 -> matchedByStopId
            currentStopSequence != null && currentStopSequence in 1..stopCount -> currentStopSequence - 1
            else -> nearestPos
        }

        // 2. Вычисляем индекс первой предстоящей остановки (отсекаем уже пройденные)
        var startPos = anchorPos
        if (!hasGtfsStopMarker && anchorPos < stopCount - 1) {
            // Если GTFS-RT не дал stop_id / stop_sequence, проверяем по проекции, не прошёл ли борт уже ближайшую остановку
            val sCur = schedule.patternStopAt(patternIdx, anchorPos)
            val sNext = schedule.patternStopAt(patternIdx, anchorPos + 1)
            val vx = (schedule.stopLons[sNext] - schedule.stopLons[sCur]) * GeoUtils.METERS_PER_DEG_LON_POZNAN
            val vy = (schedule.stopLats[sNext] - schedule.stopLats[sCur]) * GeoUtils.METERS_PER_DEG_LAT
            val segLen = kotlin.math.hypot(vx, vy)
            if (segLen > 1.0) {
                val px = (vehicleLon - schedule.stopLons[sCur]) * GeoUtils.METERS_PER_DEG_LON_POZNAN
                val py = (vehicleLat - schedule.stopLats[sCur]) * GeoUtils.METERS_PER_DEG_LAT
                val forwardMeters = (px * vx + py * vy) / segLen
                if (forwardMeters >= PASSED_GPS_FORWARD_THRESHOLD_METERS) {
                    startPos = anchorPos + 1
                }
            }
        }

        fun resolveTimesAt(pos: Int): Triple<Int, Int, Boolean> {
            val sIdx = schedule.patternStopAt(patternIdx, pos)
            val sId = schedule.stopIds[sIdx]
            val stopSeq = pos + 1
            var schedSec = if (pos == 0) {
                schedule.tripDepartureAt(tripIdx, pos)
            } else {
                schedule.tripArrivalAt(tripIdx, pos)
            }
            if (nowTimeSec < 5 * 3600 && schedSec >= 86_400) {
                schedSec -= 86_400
            }
            val rawRtDelay = delayForStop(sId, stopSeq) ?: fallbackTripDelaySec
            val isRt = rawRtDelay != null
            val effectiveDelay = if (pos == 0 && (rawRtDelay ?: 0) < 0) 0 else (rawRtDelay ?: 0)
            return Triple(schedSec, effectiveDelay, isRt)
        }

        // Дополнительно отсекаем ведущие непройденные по маркеру остановки, чьё прогнозное время уже прошло > 60 с назад
        while (startPos < stopCount - 1) {
            val (schedSec, delaySec, _) = resolveTimesAt(startPos)
            val predSec = schedSec + delaySec
            if (predSec < nowTimeSec - PASSED_STOP_GRACE_SEC) {
                startPos++
            } else {
                break
            }
        }

        val upcoming = ArrayList<VehicleUpcomingStop>(stopCount - startPos)
        for (pos in startPos until stopCount) {
            val sIdx = schedule.patternStopAt(patternIdx, pos)
            val (schedSec, delaySec, isRt) = resolveTimesAt(pos)
            upcoming.add(
                VehicleUpcomingStop(
                    stopId = schedule.stopIds[sIdx],
                    stopName = schedule.stopNames[sIdx],
                    stopSequence = pos + 1,
                    latitude = schedule.stopLats[sIdx],
                    longitude = schedule.stopLons[sIdx],
                    scheduledArrivalSec = schedSec,
                    predictedArrivalSec = schedSec + delaySec,
                    delaySeconds = delaySec,
                    isRealtimePrediction = isRt,
                    isTerminus = pos == stopCount - 1,
                    isNextStop = pos == startPos
                )
            )
        }
        return upcoming
    }
}
