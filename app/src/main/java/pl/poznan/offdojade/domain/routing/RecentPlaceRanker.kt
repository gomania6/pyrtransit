package pl.poznan.offdojade.domain.routing

import pl.poznan.offdojade.data.local.RecentPlace
import kotlin.math.ln

/**
 * Ранжирование недавних остановок и адресов по алгоритму **Frecency**:
 * комбинирует частоту использования (`useCount`), недавность (`lastUsedTimestamp`)
 * и контекст времени суток (утренние поездки 06:00–11:00 vs вечерние 15:00–22:00).
 */
object RecentPlaceRanker {

    private const val MILLIS_PER_HOUR = 3_600_000.0
    private const val RECENCY_HALF_LIFE_HOURS = 72.0

    fun score(
        place: RecentPlace,
        nowMs: Long,
        hourOfDay: Int
    ): Double {
        val count = place.useCount.coerceAtLeast(1)
        val frequencyScore = ln(1.0 + count.toDouble()) * 40.0 + minOf(count, 15) * 4.0

        val ageHours = if (place.lastUsedTimestamp > 0L) {
            ((nowMs - place.lastUsedTimestamp).coerceAtLeast(0L)) / MILLIS_PER_HOUR
        } else {
            RECENCY_HALF_LIFE_HOURS * 2.0
        }
        val recencyScore = 60.0 / (1.0 + ageHours / RECENCY_HALF_LIFE_HOURS)

        val timeOfDayBonus = when (hourOfDay) {
            in 6..10 -> {
                val ratio = place.morningCount.toDouble() / count.toDouble()
                35.0 * ratio + minOf(place.morningCount, 10) * 3.0
            }
            in 15..21 -> {
                val ratio = place.eveningCount.toDouble() / count.toDouble()
                35.0 * ratio + minOf(place.eveningCount, 10) * 3.0
            }
            else -> 0.0
        }

        return frequencyScore + recencyScore + timeOfDayBonus
    }

    /**
     * Возвращает до [limit] (3–5) наиболее релевантных частых мест пользователя,
     * отсортированных по убыванию Frecency-веса.
     */
    fun rankFrequentPlaces(
        places: List<RecentPlace>,
        nowMs: Long,
        hourOfDay: Int,
        limit: Int = 5
    ): List<RecentPlace> {
        if (places.isEmpty() || limit <= 0) return emptyList()
        return places
            .sortedWith(
                compareByDescending<RecentPlace> { score(it, nowMs, hourOfDay) }
                    .thenByDescending { it.useCount }
                    .thenByDescending { it.lastUsedTimestamp }
            )
            .take(limit)
    }
}
