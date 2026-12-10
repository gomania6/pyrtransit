package pl.poznan.pyrtransit.config

import androidx.compose.runtime.Immutable

/**
 * Конфигурация тарифов ZTM Poznań (временные билеты и PEKA tPortmonetka).
 * Вынесена отдельно для простого обновления при изменении цен ZTM.
 */
object ZtmTariffConfig {

    @Immutable
    data class TimeTicketOption(
        val id: String,
        val label: String,
        val maxMinutes: Int,
        val pricePln: Double,
        val pricePlnZonesAbcd: Double = pricePln
    ) {
        fun priceFor(isUlgowy: Boolean, requiresAbcdZones: Boolean = false): Double {
            val base = if (requiresAbcdZones) pricePlnZonesAbcd else pricePln
            return if (isUlgowy) kotlin.math.round(base * 50.0) / 100.0 else base
        }
    }

    @Immutable
    data class ShortTermTicketOption(
        val id: String,
        val label: String,
        val durationHours: Int,
        val priceZoneAPln: Double,
        val priceZonesAbcdPln: Double
    ) {
        fun priceFor(isUlgowy: Boolean, requiresAbcdZones: Boolean): Double {
            val base = if (requiresAbcdZones) priceZonesAbcdPln else priceZoneAPln
            return if (isUlgowy) kotlin.math.round(base * 50.0) / 100.0 else base
        }
    }

    /**
     * Временные билеты ZTM Poznań (Bilety jednorazowe czasowe — действуют во всех зонах A+B+C+D).
     * Суточный билет (24 часа) зависит от зон: Strefa A (18.00 zł) / Strefy A+B+C+D (24.00 zł).
     * Отсортированы по возрастанию длительности.
     */
    val TIME_TICKETS: List<TimeTicketOption> = listOf(
        TimeTicketOption(id = "t15", label = "15 мин", maxMinutes = 15, pricePln = 5.00),
        TimeTicketOption(id = "t45", label = "45 мин", maxMinutes = 45, pricePln = 7.00),
        TimeTicketOption(id = "t90", label = "90 мин", maxMinutes = 90, pricePln = 9.00),
        TimeTicketOption(
            id = "t24h",
            label = "24 часа",
            maxMinutes = 24 * 60,
            pricePln = 18.00,
            pricePlnZonesAbcd = 24.00
        )
    )

    /**
     * Краткосрочные билеты ZTM Poznań (Bilety krótkookresowe — зависят от зон A или A+B+C+D).
     */
    val SHORT_TERM_TICKETS: List<ShortTermTicketOption> = listOf(
        ShortTermTicketOption(
            id = "t24h",
            label = "24 часа",
            durationHours = 24,
            priceZoneAPln = 18.00,
            priceZonesAbcdPln = 24.00
        ),
        ShortTermTicketOption(
            id = "t7d",
            label = "7 суток",
            durationHours = 7 * 24,
            priceZoneAPln = 59.00,
            priceZonesAbcdPln = 94.00
        )
    )

    fun requiresAbcdZones(zones: Collection<String>): Boolean =
        zones.any { zone ->
            val normalized = zone.trim().uppercase()
            normalized.isNotEmpty() && normalized != "A"
        }

    /** Рекомендуемый буфер времени (в минутах) на случай пробок и задержек */
    const val SAFETY_BUFFER_MINUTES = 5

    /**
     * Дегрессивная шкала PEKA tPortmonetka (нормальный тариф ZTM Poznań, zł за остановку):
     * - 1-я остановка: 0.86 zł
     * - 2–3-я остановки: 0.72 zł / ост.
     * - 4–5-я остановки: 0.48 zł / ост.
     * - 6–7-я остановки: 0.22 zł / ост.
     * - 8–20-я остановки: 0.10 zł / ост.
     * - 21+ остановка: 0.06 zł / ост.
     *
     * Зоны A/B/C/D для tPortmonetka не учитываются.
     */
    data class PekaStopTier(
        val upToStopInclusive: Int,
        val pricePerStopPln: Double
    )

    val PEKA_STOP_TIERS: List<PekaStopTier> = listOf(
        PekaStopTier(upToStopInclusive = 1, pricePerStopPln = 0.86),
        PekaStopTier(upToStopInclusive = 3, pricePerStopPln = 0.72),
        PekaStopTier(upToStopInclusive = 5, pricePerStopPln = 0.48),
        PekaStopTier(upToStopInclusive = 7, pricePerStopPln = 0.22),
        PekaStopTier(upToStopInclusive = 20, pricePerStopPln = 0.10),
        PekaStopTier(upToStopInclusive = Int.MAX_VALUE, pricePerStopPln = 0.06)
    )

    /** Максимальный предел списания PEKA tPortmonetka: 18.00 zł (обычный) / 9.00 zł (ulgowy 50%) */
    const val PEKA_MAX_CAP_NORMAL_PLN = 18.00
    const val PEKA_MAX_CAP_ULGOWY_PLN = 9.00

    /** Максимальное время пересадки (20 минут), в пределах которого tPortmonetka продолжает считать остановки по текущему тарифу */
    const val PEKA_MAX_TRANSFER_WINDOW_SEC = 20 * 60

    /** Максимальное число пересадок в одной непрерывной поездке по tPortmonetka (правило ZTM Poznań: до 3 пересадок) */
    const val PEKA_MAX_CONTINUOUS_TRANSFERS = 3

    /**
     * Вычисляет стоимость поездки по PEKA tPortmonetka для заданного количества остановок
     * с учётом льготы ulgowy (50%) и потолка 18.00 zł (9.00 zł для ulgowy).
     */
    fun calculatePekaCostPln(totalStops: Int, isUlgowy: Boolean = false): Double {
        if (totalStops <= 0) return 0.0
        var cost = 0.0
        for (stopIndex in 1..totalStops) {
            val tier = PEKA_STOP_TIERS.first { stopIndex <= it.upToStopInclusive }
            cost += tier.pricePerStopPln
        }
        val adjusted = if (isUlgowy) cost * 0.5 else cost
        val cap = if (isUlgowy) PEKA_MAX_CAP_ULGOWY_PLN else PEKA_MAX_CAP_NORMAL_PLN
        val capped = adjusted.coerceAtMost(cap)
        return kotlin.math.round(capped * 100.0) / 100.0
    }

    /**
     * Вычисляет стоимость поездки по PEKA tPortmonetka с учётом правила 20-минутной пересадки:
     * каждая группа в [stopGroups] — это непрерывная цепочка сегментов с пересадками <= 20 мин.
     * Если пересадка превышает 20 минут, начинается новая группа (счётчик остановок сбрасывается на 1-ю остановку),
     * но общий суточный потолок 18.00 zł (9.00 zł ulgowy) всё равно соблюдается.
     */
    fun calculatePekaCostForGroupsPln(stopGroups: List<Int>, isUlgowy: Boolean = false): Double {
        if (stopGroups.isEmpty()) return 0.0
        val rawSum = stopGroups.sumOf { stops -> calculatePekaCostPln(stops, isUlgowy) }
        val cap = if (isUlgowy) PEKA_MAX_CAP_ULGOWY_PLN else PEKA_MAX_CAP_NORMAL_PLN
        return kotlin.math.round(rawSum.coerceAtMost(cap) * 100.0) / 100.0
    }
}
