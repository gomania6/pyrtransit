package pl.poznan.pyrtransit.config

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.round

/** Конфигурация тарифов ZTM Poznań (временные билеты и PEKA tPortmonetka). */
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
            return if (isUlgowy) round(base * 50.0) / 100.0 else base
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
            return if (isUlgowy) round(base * 50.0) / 100.0 else base
        }
    }

    /** Временные билеты ZTM (15/45/90 мин действуют в Strefy A+B+C+D; 24 ч зависит от зон). */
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
            val normalized = zone.trim().uppercase(Locale.ROOT)
            normalized.isNotEmpty() && normalized != "A"
        }

    const val SAFETY_BUFFER_MINUTES = 5

    data class PekaStopTier(
        val upToStopInclusive: Int,
        val pricePerStopPln: Double
    )

    /** Дегрессивная шкала PEKA tPortmonetka (нормальный тариф ZTM Poznań, zł за остановку). */
    val PEKA_STOP_TIERS: List<PekaStopTier> = listOf(
        PekaStopTier(upToStopInclusive = 1, pricePerStopPln = 0.86),
        PekaStopTier(upToStopInclusive = 3, pricePerStopPln = 0.72),
        PekaStopTier(upToStopInclusive = 5, pricePerStopPln = 0.48),
        PekaStopTier(upToStopInclusive = 7, pricePerStopPln = 0.22),
        PekaStopTier(upToStopInclusive = 20, pricePerStopPln = 0.10),
        PekaStopTier(upToStopInclusive = Int.MAX_VALUE, pricePerStopPln = 0.06)
    )

    const val PEKA_MAX_CAP_NORMAL_PLN = 18.00
    const val PEKA_MAX_CAP_ULGOWY_PLN = 9.00

    /** Максимальная пересадка (20 мин), сохраняющая непрерывный счётчик остановок в tPortmonetka. */
    const val PEKA_MAX_TRANSFER_WINDOW_SEC = 20 * 60
    const val PEKA_MAX_CONTINUOUS_TRANSFERS = 3

    fun calculatePekaCostPln(totalStops: Int, isUlgowy: Boolean = false): Double {
        if (totalStops <= 0) return 0.0
        var cost = 0.0
        for (stopIndex in 1..totalStops) {
            val tier = PEKA_STOP_TIERS.first { stopIndex <= it.upToStopInclusive }
            cost += tier.pricePerStopPln
        }
        val adjusted = if (isUlgowy) cost * 0.5 else cost
        val cap = if (isUlgowy) PEKA_MAX_CAP_ULGOWY_PLN else PEKA_MAX_CAP_NORMAL_PLN
        return round(adjusted.coerceAtMost(cap) * 100.0) / 100.0
    }

    /**
     * Считает стоимость по PEKA tPortmonetka с учётом правила 20-минутной пересадки:
     * каждая группа в [stopGroups] — непрерывная цепочка сегментов с пересадками <= 20 мин.
     */
    fun calculatePekaCostForGroupsPln(stopGroups: List<Int>, isUlgowy: Boolean = false): Double {
        if (stopGroups.isEmpty()) return 0.0
        val rawSum = stopGroups.sumOf { stops -> calculatePekaCostPln(stops, isUlgowy) }
        val cap = if (isUlgowy) PEKA_MAX_CAP_ULGOWY_PLN else PEKA_MAX_CAP_NORMAL_PLN
        return round(rawSum.coerceAtMost(cap) * 100.0) / 100.0
    }
}
