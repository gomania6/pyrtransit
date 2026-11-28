package pl.poznan.pyrtransit.domain.traffic

import pl.poznan.pyrtransit.data.realtime.TripRealtimeUpdate
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.routing.RaptorData
import java.time.DayOfWeek
import java.time.LocalDate

enum class TrafficWarningSource {
    /** Живая пробка по медианной задержке попутных автобусов из GTFS-RT TripUpdate */
    LIVE_CORRIDOR,
    /** Офлайн-профиль утреннего/вечернего часа пик (Пн–Пт) для автобусных коридоров без выделенок */
    RUSH_HOUR_PROFILE
}

data class TrafficDelayWarning(
    val source: TrafficWarningSource,
    val minDelayMinutes: Int,
    val maxDelayMinutes: Int,
    val sampleBusCount: Int = 0,
    val corridorName: String? = null
) {
    /** Компактная метка для карточки маршрута, например `+8–12` */
    val compactRangeText: String
        get() = if (minDelayMinutes == maxDelayMinutes) {
            "+$minDelayMinutes"
        } else {
            "+$minDelayMinutes–$maxDelayMinutes"
        }
}

/**
 * Снимок живых задержек автобусов по остановкам (`stopId -> список задержек активных автобусов в секундах`).
 * Строится один раз при обновлении `GTFS-RT TripUpdate`, чтобы анализ сегментов работал за O(stops).
 */
data class CorridorTrafficSnapshot(
    val stopBusDelaysSec: Map<String, List<Pair<String, Int>>> = emptyMap()
) {
    val isEmpty: Boolean get() = stopBusDelaysSec.isEmpty()
}

/**
 * Анализатор живых дорожных заторов на базе уже загружаемого потока `GTFS-RT TripUpdate`.
 *
 * Для автобусного сегмента поездки находит все активные попутные автобусы любых линий,
 * которые прямо сейчас проходят через те же `stop_id` (в ZTM Poznań `stop_id` включает
 * направление/платформу, поэтому встречный поток автоматически отсекается).
 * Если медианная задержка попутных автобусов `>= 4 минут`, сегмент помечается как находящийся
 * в живой пробке с расчётным диапазоном задержки.
 */
object CorridorTrafficAnalyzer {

    const val LIVE_CONGESTION_THRESHOLD_SEC = 4 * 60 // 4 минуты

    /**
     * Строит легковесный индекс `stopId -> List<(tripId, delaySec)>` по всем активным автобусным рейсам.
     */
    fun buildSnapshot(
        tripUpdates: Collection<TripRealtimeUpdate>,
        isBusTrip: (tripId: String, routeId: String?) -> Boolean = ::isLikelyBusTrip
    ): CorridorTrafficSnapshot {
        if (tripUpdates.isEmpty()) return CorridorTrafficSnapshot()
        val byStop = HashMap<String, MutableList<Pair<String, Int>>>(tripUpdates.size * 3)
        for (update in tripUpdates) {
            if (!isBusTrip(update.tripId, update.routeId)) continue
            if (update.stopUpdates.isEmpty()) continue
            for (stu in update.stopUpdates) {
                val sid = stu.stopId ?: continue
                byStop.getOrPut(sid) { ArrayList(4) }.add(update.tripId to stu.delaySeconds.coerceAtLeast(0))
            }
        }
        return CorridorTrafficSnapshot(stopBusDelaysSec = byStop)
    }

    /**
     * Оценивает живую пробку на коридоре для одного транзитного сегмента.
     * Возвращает `null` для трамваев, поездов, поездок на будущие дни или при отсутствии затора.
     */
    fun analyzeLeg(
        leg: JourneyLeg.TransitLeg,
        snapshot: CorridorTrafficSnapshot,
        isFutureDay: Boolean = false
    ): TrafficDelayWarning? {
        if (isFutureDay || leg.isTram || leg.isRail || snapshot.isEmpty) return null

        // Собираем максимальную задержку каждого уникального попутного автобуса на остановках этого участка
        val delayByBusTrip = HashMap<String, Int>()
        for (stop in leg.stops) {
            val entries = snapshot.stopBusDelaysSec[stop.stopId] ?: continue
            for ((tripId, delaySec) in entries) {
                val prev = delayByBusTrip[tripId]
                if (prev == null || delaySec > prev) {
                    delayByBusTrip[tripId] = delaySec
                }
            }
        }

        if (delayByBusTrip.isEmpty()) return null

        val sortedDelays = delayByBusTrip.values.sorted()
        val medianSec = medianOfSorted(sortedDelays)
        if (medianSec < LIVE_CONGESTION_THRESHOLD_SEC) return null

        val medianMin = ((medianSec + 30) / 60).coerceAtLeast(4)
        val minMin: Int
        val maxMin: Int
        if (sortedDelays.size >= 3) {
            val q25Sec = sortedDelays[sortedDelays.size / 4]
            val q75Sec = sortedDelays[(sortedDelays.size * 3) / 4]
            val q25Min = ((q25Sec + 30) / 60).coerceAtLeast(4)
            val q75Min = ((q75Sec + 30) / 60).coerceAtLeast(q25Min)
            minMin = minOf(q25Min, (medianMin - 2).coerceAtLeast(4))
            maxMin = maxOf(q75Min, minMin + 2, medianMin + 2)
        } else {
            minMin = (medianMin - 1).coerceAtLeast(4)
            maxMin = (medianMin + 2).coerceAtLeast(minMin + 2)
        }

        return TrafficDelayWarning(
            source = TrafficWarningSource.LIVE_CORRIDOR,
            minDelayMinutes = minMin,
            maxDelayMinutes = maxMin,
            sampleBusCount = sortedDelays.size
        )
    }

    /**
     * Эвристика для определения автобусного рейса ZTM Poznań по `route_id` при отсутствии `RaptorData`:
     * трамваи — номера 1..20 и T*, поезда — буквенные префиксы KW/PR/IC/REG/S, автобусы — 100..999.
     */
    fun isLikelyBusTrip(tripId: String, routeId: String?): Boolean {
        val raw = routeId?.trim()?.uppercase().orEmpty()
        if (raw.isEmpty()) return true
        if (raw.startsWith("T") || raw.startsWith("KW") || raw.startsWith("PR") ||
            raw.startsWith("IC") || raw.startsWith("REG") || raw.startsWith("PKP")
        ) {
            return false
        }
        val numeric = raw.toIntOrNull()
        if (numeric != null) {
            return numeric >= 30 // 1..29 — трамвайные и туристические линии
        }
        return true
    }

    private fun medianOfSorted(sorted: List<Int>): Int {
        val n = sorted.size
        if (n == 0) return 0
        return if (n % 2 == 1) {
            sorted[n / 2]
        } else {
            (sorted[n / 2 - 1] + sorted[n / 2]) / 2
        }
    }
}

/**
 * Офлайн-профиль пробок в часы пик для автобусов (`route_type == 3`) Познани и агломерации.
 *
 * Применяется в будние дни (Пн–Пт) в утренний час пик (`06:45–09:15`) и вечерний (`15:00–17:45`)
 * для пригородных и магистральных автобусных коридоров без выделенных полос (Komorniki / Głogowska →
 * Górczyn PKM, ul. Niestachowska, Przybyszewskiego, Dąbrowskiego и др.).
 * Для трамваев (на выделенных линиях) и поездов не применяется.
 */
object RushHourTrafficProfile {

    private const val MORNING_START_SEC = 6 * 3600 + 45 * 60  // 06:45
    private const val MORNING_END_SEC = 9 * 3600 + 15 * 60    // 09:15
    private const val EVENING_START_SEC = 15 * 3600           // 15:00
    private const val EVENING_END_SEC = 17 * 3600 + 45 * 60   // 17:45

    private const val PROFILE_MIN_DELAY_MIN = 8
    private const val PROFILE_MAX_DELAY_MIN = 12

    private data class CongestedCorridor(
        val name: String,
        val keywords: List<String>
    )

    private val CONGESTED_CORRIDORS = listOf(
        CongestedCorridor(
            name = "Komorniki / ul. Głogowska – Górczyn PKM",
            keywords = listOf(
                "komorniki", "glogowska", "gorczyn", "plewiska", "fabianowo",
                "kotowo", "lubon", "wiry", "szreniawa", "rosnowo", "chomiecice"
            )
        ),
        CongestedCorridor(
            name = "ul. Niestachowska",
            keywords = listOf(
                "niestachow", "wojska polskiego", "obornick", "piatkow",
                "strzeszyn", "podolany", "suchy las"
            )
        ),
        CongestedCorridor(
            name = "ul. Przybyszewskiego",
            keywords = listOf(
                "przybyszewsk", "bukowsk", "nowaka-jezioransk", "grunwaldzk",
                "lawica", "przezmierowo", "wysogotowo", "tarnowo", "marcelin",
                "grochowska", "polna"
            )
        ),
        CongestedCorridor(
            name = "ul. Dąbrowskiego",
            keywords = listOf(
                "dabrowsk", "szpitalna", "smochowic", "krzyzownik", "kiekrz",
                "rokietnic", "ogrody", "polska"
            )
        ),
        CongestedCorridor(
            name = "Arteria wylotowa / strefa B–C",
            keywords = listOf(
                "warszawsk", "baltyck", "gdynsk", "krzywoustego", "katowick",
                "staroleck", "dolna wilda", "hetmansk", "swarzedz", "kozieglow",
                "czerwonak", "kornik", "mosina", "dopiewo", "bogucin", "kobylnic",
                "szczepankow", "krzesin", "rondo rataje", "rondo srodka"
            )
        )
    )

    fun isWeekday(date: LocalDate): Boolean =
        date.dayOfWeek in DayOfWeek.MONDAY..DayOfWeek.FRIDAY

    fun isInRushHourWindow(secondsOfDay: Int): Boolean {
        val norm = ((secondsOfDay % 86_400) + 86_400) % 86_400
        return norm in MORNING_START_SEC..MORNING_END_SEC ||
            norm in EVENING_START_SEC..EVENING_END_SEC
    }

    fun evaluateLeg(
        leg: JourneyLeg.TransitLeg,
        travelDate: LocalDate,
        enabled: Boolean
    ): TrafficDelayWarning? {
        if (!enabled) return null
        // Трамваи на выделенных линиях, поезда и ночные автобусы не подвержены дневным пробкам
        if (leg.isTram || leg.isRail) return null
        if (TransportMode.isNightLine(leg.routeShortName)) return null
        if (!isWeekday(travelDate)) return null

        val midTimeSec = (leg.boardingStop.scheduledTimeSec + leg.alightingStop.scheduledTimeSec) / 2
        val hitsRushHour = isInRushHourWindow(leg.boardingStop.scheduledTimeSec) ||
            isInRushHourWindow(midTimeSec) ||
            isInRushHourWindow(leg.alightingStop.scheduledTimeSec)
        if (!hitsRushHour) return null

        val matchedCorridor = detectCongestedCorridor(leg) ?: return null
        return TrafficDelayWarning(
            source = TrafficWarningSource.RUSH_HOUR_PROFILE,
            minDelayMinutes = PROFILE_MIN_DELAY_MIN,
            maxDelayMinutes = PROFILE_MAX_DELAY_MIN,
            corridorName = matchedCorridor
        )
    }

    private fun detectCongestedCorridor(leg: JourneyLeg.TransitLeg): String? {
        val normalizedNames = leg.stops.map { RaptorData.normalizeStopName(it.stopName) }
        for (corridor in CONGESTED_CORRIDORS) {
            if (normalizedNames.any { stopName -> corridor.keywords.any { kw -> stopName.contains(kw) } }) {
                return corridor.name
            }
        }
        // Любой пригородный автобус (зоны B/C/D или линия >= 300), въезжающий/выезжающий в час пик
        val hasSuburbanZone = leg.stops.any { it.zoneId.uppercase() in setOf("B", "C", "D") }
        val lineNum = leg.routeShortName.trim().toIntOrNull()
        val isSuburbanBusLine = lineNum != null && lineNum >= 300
        if (hasSuburbanZone || isSuburbanBusLine) {
            return "Linia podmiejska ${leg.routeShortName}"
        }
        return null
    }
}

/**
 * Единая точка оценки пробок для сегмента и всей поездки:
 * 1. Приоритет — живая пробка по попутным автобусам из `GTFS-RT TripUpdate` (`CorridorTrafficAnalyzer`).
 * 2. Запасной/заблаговременный слой — офлайн-профиль часов пик (`RushHourTrafficProfile`), если включён в настройках.
 */
object JourneyTrafficEvaluator {

    const val TIGHT_TRAFFIC_TRANSFER_THRESHOLD_MIN = 6

    fun evaluateLeg(
        leg: JourneyLeg.TransitLeg,
        travelDate: LocalDate,
        isFutureDay: Boolean,
        corridorSnapshot: CorridorTrafficSnapshot,
        rushHourEnabled: Boolean
    ): TrafficDelayWarning? {
        val live = CorridorTrafficAnalyzer.analyzeLeg(
            leg = leg,
            snapshot = corridorSnapshot,
            isFutureDay = isFutureDay
        )
        if (live != null) return live

        return RushHourTrafficProfile.evaluateLeg(
            leg = leg,
            travelDate = travelDate,
            enabled = rushHourEnabled
        )
    }

    /**
     * Возвращает самое сильное предупреждение о пробках по всем сегментам поездки (для бейджа в списке маршрутов).
     */
    fun evaluateJourney(
        journey: TransitJourney,
        todayDate: LocalDate,
        corridorSnapshot: CorridorTrafficSnapshot,
        rushHourEnabled: Boolean
    ): TrafficDelayWarning? {
        val dayOffset = (journey.transitDepartureTimeSec / 86_400).coerceAtLeast(0)
        val travelDate = todayDate.plusDays(dayOffset.toLong())
        return journey.transitLegs
            .mapNotNull { leg ->
                evaluateLeg(
                    leg = leg,
                    travelDate = travelDate,
                    isFutureDay = journey.isFutureDay || dayOffset > 0,
                    corridorSnapshot = corridorSnapshot,
                    rushHourEnabled = rushHourEnabled
                )
            }
            .maxWithOrNull(
                compareBy<TrafficDelayWarning> { it.source == TrafficWarningSource.LIVE_CORRIDOR }
                    .thenBy { it.maxDelayMinutes }
            )
    }

    /**
     * Проверяет, возникает ли высокий риск опоздания на пересадку:
     * предыдущий автобусный сегмент идёт через участок с пробкой, а чистый запас на пересадку < 6 минут.
     */
    fun isHighRiskTrafficTransfer(
        prevLegWarning: TrafficDelayWarning?,
        transferWaitMinutes: Int
    ): Boolean = prevLegWarning != null && transferWaitMinutes < TIGHT_TRAFFIC_TRANSFER_THRESHOLD_MIN
}
