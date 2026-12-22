package pl.poznan.pyrtransit.core.time

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.ZoneId
import java.util.Locale

object TransitTime {
    val WARSAW_ZONE: ZoneId = ZoneId.of("Europe/Warsaw")
    const val SECONDS_PER_MINUTE: Int = 60
    const val SECONDS_PER_HOUR: Int = 3_600
    const val SECONDS_PER_DAY: Int = 86_400

    fun nowWarsawDate(): LocalDate = LocalDate.now(WARSAW_ZONE)

    fun nowWarsawTime(): LocalTime = LocalTime.now(WARSAW_ZONE)

    fun nowWarsawDateTime(): ZonedDateTime = ZonedDateTime.now(WARSAW_ZONE)

    fun nowWarsawSecondOfDay(): Int = LocalTime.now(WARSAW_ZONE).toSecondOfDay()

    fun normalizeDaySeconds(seconds: Int): Int =
        ((seconds % SECONDS_PER_DAY) + SECONDS_PER_DAY) % SECONDS_PER_DAY

    fun roundSecondsToMinutes(seconds: Int): Int = (seconds + 30) / SECONDS_PER_MINUTE

    fun formatClockHm(seconds: Int): String {
        val normalized = normalizeDaySeconds(seconds)
        val hours = normalized / SECONDS_PER_HOUR
        val minutes = (normalized % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        return String.format(Locale.US, "%02d:%02d", hours, minutes)
    }
}
