package pl.poznan.pyrtransit.domain.traffic

import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.routing.RaptorData
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Прогноз регулярных пробок Познани и агломерации на рабочие дни (Пн–Пт, без выходных и польских праздников)
 * в утренний (`07:00–09:15`) и вечерний (`15:00–17:45`) часы пик.
 *
 * Используется при планировании маршрута заранее (на завтра или позже чем через 60 минут)
 * без изменения планового времени отправления и прибытия.
 */
object TrafficPredictor {

    const val MORNING_START_SEC = 7 * 3600               // 07:00
    const val MORNING_END_SEC = 9 * 3600 + 15 * 60       // 09:15
    const val EVENING_START_SEC = 15 * 3600              // 15:00
    const val EVENING_END_SEC = 17 * 3600 + 45 * 60      // 17:45
    const val ADVANCE_THRESHOLD_SEC = 60 * 60            // > 60 минут
    const val PREDICTED_MAX_DELAY_MIN = 10

    data class CorridorDef(
        val name: String,
        val keywords: List<String>
    )

    private val REGULAR_CONGESTION_CORRIDORS = listOf(
        CorridorDef(
            name = "Górczyn PKM / ul. Głogowska – Komorniki",
            keywords = listOf(
                "fabianowska", "grunwaldzk", "glogowsk", "gorczyn",
                "most dworcowy", "komorniki", "plewiska"
            )
        ),
        CorridorDef(
            name = "Piątkowo / Winiary / ul. Obornicka",
            keywords = listOf(
                "obornick", "wojska polskiego", "niobrzansk",
                "pulaskiego", "rondo obornickie", "winiary", "uniwersytet przyrodniczy"
            )
        ),
        CorridorDef(
            name = "Centrum (Kaponiera / Rataje / Śródka)",
            keywords = listOf(
                "rondo kaponiera", "most teatralny", "rondo rataje",
                "rondo srodka", "krolowej jadwigi"
            )
        )
    )

    fun isWorkday(date: LocalDate): Boolean =
        date.dayOfWeek in DayOfWeek.MONDAY..DayOfWeek.FRIDAY && !isPolishPublicHoliday(date)

    fun isPolishPublicHoliday(date: LocalDate): Boolean {
        val m = date.monthValue
        val d = date.dayOfMonth
        if ((m == 1 && (d == 1 || d == 6)) ||
            (m == 5 && (d == 1 || d == 3)) ||
            (m == 8 && d == 15) ||
            (m == 11 && (d == 1 || d == 11)) ||
            (m == 12 && (d == 24 || d == 25 || d == 26))
        ) {
            return true
        }
        val easter = computeEasterSunday(date.year)
        val easterMonday = easter.plusDays(1)
        val corpusChristi = easter.plusDays(60)
        return date == easter || date == easterMonday || date == corpusChristi
    }

    fun isMorningRush(secondsOfDay: Int): Boolean {
        val norm = ((secondsOfDay % 86_400) + 86_400) % 86_400
        return norm in MORNING_START_SEC..MORNING_END_SEC
    }

    fun isEveningRush(secondsOfDay: Int): Boolean {
        val norm = ((secondsOfDay % 86_400) + 86_400) % 86_400
        return norm in EVENING_START_SEC..EVENING_END_SEC
    }

    fun isInRushHourWindow(secondsOfDay: Int): Boolean =
        isMorningRush(secondsOfDay) || isEveningRush(secondsOfDay)

    fun isAdvanceQuery(
        travelDate: LocalDate,
        todayDate: LocalDate,
        departureTimeSec: Int,
        nowSecOfDay: Int
    ): Boolean {
        if (travelDate.isAfter(todayDate)) return true
        if (travelDate == todayDate && (departureTimeSec - nowSecOfDay) > ADVANCE_THRESHOLD_SEC) return true
        return false
    }

    fun predictForLeg(
        leg: JourneyLeg.TransitLeg,
        travelDate: LocalDate,
        enabled: Boolean = true
    ): TrafficDelayWarning? {
        if (!enabled) return null
        if (leg.isTram || leg.isRail) return null
        if (TransportMode.isNightLine(leg.routeShortName)) return null
        if (!isWorkday(travelDate)) return null

        val startSec = leg.boardingStop.scheduledTimeSec
        val midSec = (leg.boardingStop.scheduledTimeSec + leg.alightingStop.scheduledTimeSec) / 2
        val endSec = leg.alightingStop.scheduledTimeSec
        val isMorning = isMorningRush(startSec) || isMorningRush(midSec) || isMorningRush(endSec)
        val isEvening = isEveningRush(startSec) || isEveningRush(midSec) || isEveningRush(endSec)
        if (!isMorning && !isEvening) return null

        val corridorName = matchCorridor(leg) ?: return null
        return TrafficDelayWarning(
            source = TrafficWarningSource.RUSH_HOUR_PROFILE,
            minDelayMinutes = PREDICTED_MAX_DELAY_MIN,
            maxDelayMinutes = PREDICTED_MAX_DELAY_MIN,
            corridorName = corridorName,
            isEveningRush = !isMorning && isEvening
        )
    }

    fun matchCorridor(leg: JourneyLeg.TransitLeg): String? {
        val normalizedStops = leg.stops.map { RaptorData.normalizeStopName(it.stopName) }
        for (corridor in REGULAR_CONGESTION_CORRIDORS) {
            if (normalizedStops.any { stop -> corridor.keywords.any { kw -> stop.contains(kw) } }) {
                return corridor.name
            }
        }
        return null
    }

    private fun computeEasterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return LocalDate.of(year, month, day)
    }
}
