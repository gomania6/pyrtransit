package pl.poznan.pyrtransit.domain.tariff

import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round

/**
 * Умный калькулятор билетов ZTM Poznań:
 * 1. Временные билеты (15 / 45 / 90 мин / 24 ч) с учетом задержек GTFS-RT и буфера +5 мин.
 * 2. PEKA tPortmonetka (дегрессивный тариф за количество проезжаемых остановок).
 * 3. Автоматическое определение тарифных зон (A, B, C, D).
 */
object ZtmTicketCalculator {

    fun isRailLeg(leg: JourneyLeg.TransitLeg): Boolean {
        if (leg.isRail) return true
        val line = leg.routeShortName.trim().uppercase(Locale.ROOT)
        return line.startsWith("PKM") ||
            line == "REG" ||
            line.startsWith("REG ") ||
            line == "KW" ||
            line.startsWith("KW ") ||
            line.contains("POLREGIO") ||
            leg.tripId.startsWith("rail_", ignoreCase = true)
    }

    fun isPoznanRailStation(stopName: String): Boolean {
        val lower = stopName.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        return lower.contains("poznań") ||
            lower == "kiekrz" ||
            lower.startsWith("kiekrz ") ||
            (lower.contains("poznan") && !lower.contains("poznania"))
    }

    fun calculateForLegs(legs: List<JourneyLeg>, isUlgowy: Boolean = false): TicketRecommendation {
        val transitLegs = legs.filterIsInstance<JourneyLeg.TransitLeg>()
        if (transitLegs.isEmpty()) {
            return calculate(
                pureTransitMinutes = 0,
                delayMinutes = 0,
                totalStopsPassed = 0,
                zones = setOf("A"),
                isUlgowy = isUlgowy,
                hasZtmLegs = false
            )
        }

        val hasPksLeg = transitLegs.any { leg ->
            leg.routeShortName.contains("PKS", ignoreCase = true)
        }
        val railLegs = transitLegs.filter(::isRailLeg)
        val hasRailLeg = railLegs.isNotEmpty()
        val isRailWithinPoznan = hasRailLeg && railLegs.all { leg ->
            isPoznanRailStation(leg.boardingStop.stopName) &&
                isPoznanRailStation(leg.alightingStop.stopName)
        }

        // Ж/д плечи KW / POLREGIO полностью исключаются из расчёта разовых билетов ZTM и PEKA tPortmonetka
        val ztmLegs = transitLegs.filterNot(::isRailLeg)
        if (ztmLegs.isEmpty()) {
            return calculate(
                pureTransitMinutes = 0,
                delayMinutes = 0,
                totalStopsPassed = 0,
                zones = setOf("A"),
                isUlgowy = isUlgowy,
                pekaStopGroups = emptyList(),
                hasNonZtmPksLeg = hasPksLeg,
                hasRailLeg = hasRailLeg,
                hasZtmLegs = false,
                isRailWithinPoznan = isRailWithinPoznan
            )
        }

        // Чистое время поездки ZTM по расписанию (без ж/д плеч и без положительных опозданий):
        // суммируем длительность каждого участка ZTM и пересадки между смежными участками ZTM.
        var pureSec = 0
        for (i in ztmLegs.indices) {
            val leg = ztmLegs[i]
            val legDur = (leg.alightingStop.scheduledTimeSec - leg.boardingStop.scheduledTimeSec)
                .coerceAtLeast(60)
            pureSec += legDur
            if (i > 0) {
                val prevZtm = ztmLegs[i - 1]
                val prevIdx = transitLegs.indexOf(prevZtm)
                val curIdx = transitLegs.indexOf(leg)
                if (curIdx == prevIdx + 1) {
                    val gap = (leg.boardingStop.scheduledTimeSec - prevZtm.alightingStop.scheduledTimeSec)
                        .coerceAtLeast(0)
                    pureSec += gap
                }
            }
        }
        val pureMinutes = ceil(pureSec.coerceAtLeast(60) / 60.0).toInt()

        // Суммарное положительное опоздание только на участках ZTM
        val totalPositiveDelaySec = ztmLegs
            .sumOf { it.delaySeconds.coerceAtLeast(0) }
        val delayMinutes = ceil(totalPositiveDelaySec / 60.0).toInt()

        val totalStopsPassed = ztmLegs.sumOf { it.stopsPassed }

        // Группируем остановки ZTM по правилу PEKA tPortmonetka:
        // пересадка <= 20 мин (и до 3 пересадок) продолжает дегрессивный тариф;
        // если пересадка > 20 мин или > 3 пересадок — начинается новый отсчёт с 1-й остановки.
        val pekaStopGroups = ArrayList<Int>(ztmLegs.size)
        var currentGroupStops = ztmLegs.first().stopsPassed
        var transfersInGroup = 0
        for (i in 1 until ztmLegs.size) {
            val prevLeg = ztmLegs[i - 1]
            val curLeg = ztmLegs[i]
            val transferGapSec = (curLeg.startTimeSec - prevLeg.endTimeSec).coerceAtLeast(0)
            if (transferGapSec <= ZtmTariffConfig.PEKA_MAX_TRANSFER_WINDOW_SEC &&
                transfersInGroup < ZtmTariffConfig.PEKA_MAX_CONTINUOUS_TRANSFERS
            ) {
                currentGroupStops += curLeg.stopsPassed
                transfersInGroup++
            } else {
                pekaStopGroups.add(currentGroupStops)
                currentGroupStops = curLeg.stopsPassed
                transfersInGroup = 0
            }
        }
        pekaStopGroups.add(currentGroupStops)

        val zones = linkedSetOf<String>()
        for (leg in ztmLegs) {
            for (stop in leg.stops) {
                val z = stop.zoneId.trim().uppercase(Locale.ROOT)
                if (z.isNotEmpty()) zones.add(z)
            }
        }

        return calculate(
            pureTransitMinutes = pureMinutes,
            delayMinutes = delayMinutes,
            totalStopsPassed = totalStopsPassed,
            zones = zones.ifEmpty { setOf("A") },
            isUlgowy = isUlgowy,
            pekaStopGroups = pekaStopGroups,
            hasNonZtmPksLeg = hasPksLeg,
            hasRailLeg = hasRailLeg,
            hasZtmLegs = true,
            isRailWithinPoznan = isRailWithinPoznan
        )
    }

    fun calculate(
        pureTransitMinutes: Int,
        delayMinutes: Int,
        totalStopsPassed: Int,
        zones: Set<String>,
        isUlgowy: Boolean = false,
        pekaStopGroups: List<Int> = if (totalStopsPassed > 0) listOf(totalStopsPassed) else emptyList(),
        hasNonZtmPksLeg: Boolean = false,
        hasRailLeg: Boolean = false,
        hasZtmLegs: Boolean = totalStopsPassed > 0 || !hasRailLeg,
        isRailWithinPoznan: Boolean = false
    ): TicketRecommendation {
        val safePure = pureTransitMinutes.coerceAtLeast(0)
        val safeDelay = delayMinutes.coerceAtLeast(0)
        val buffer = if (hasZtmLegs) ZtmTariffConfig.SAFETY_BUFFER_MINUTES else 0
        val totalEstimated = safePure + safeDelay + buffer

        val sortedZones = zones
            .map { it.trim().uppercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
        val effectiveZones = sortedZones.ifEmpty { listOf("A") }
        val requiresAbcd = ZtmTariffConfig.requiresAbcdZones(effectiveZones)

        val tickets = ZtmTariffConfig.TIME_TICKETS
        val pureTicket = tickets.firstOrNull { safePure <= it.maxMinutes } ?: tickets.last()
        val recommendedTicket = tickets.firstOrNull { totalEstimated <= it.maxMinutes } ?: tickets.last()
        val recommendedPrice = if (hasZtmLegs) {
            recommendedTicket.priceFor(isUlgowy = isUlgowy, requiresAbcdZones = requiresAbcd)
        } else {
            0.0
        }

        val tightFitWarning = if (hasZtmLegs && recommendedTicket.maxMinutes > pureTicket.maxMinutes) {
            val delayPart = if (safeDelay > 0) "опоздания +$safeDelay мин и " else ""
            "Чистое время $safePure мин, но с учетом ${delayPart}буфера +$buffer мин ($totalEstimated мин) " +
                "билет на ${pureTicket.label} впритык — рекомендуем ${recommendedTicket.label} " +
                "(${formatPln(recommendedPrice)})"
        } else {
            null
        }

        val effectiveGroups = if (!hasZtmLegs) {
            emptyList()
        } else {
            pekaStopGroups.ifEmpty {
                if (totalStopsPassed > 0) listOf(totalStopsPassed) else emptyList()
            }
        }
        val pekaCost = if (hasZtmLegs) {
            ZtmTariffConfig.calculatePekaCostForGroupsPln(effectiveGroups, isUlgowy = isUlgowy)
        } else {
            0.0
        }
        val diff = round((recommendedPrice - pekaCost) * 100.0) / 100.0
        val cheapest = when {
            !hasZtmLegs || totalStopsPassed <= 0 -> CheapestTicketChoice.TIME_TICKET
            diff > 0.005 -> CheapestTicketChoice.PEKA_TPORTMONETKA
            diff < -0.005 -> CheapestTicketChoice.TIME_TICKET
            else -> CheapestTicketChoice.EQUAL
        }

        return TicketRecommendation(
            pureDurationMinutes = safePure,
            delayMinutes = safeDelay,
            bufferMinutes = buffer,
            totalEstimatedMinutes = totalEstimated,
            recommendedTimeTicket = recommendedTicket,
            tightFitWarning = tightFitWarning,
            totalStopsPassed = totalStopsPassed,
            pekaCostPln = pekaCost,
            cheapestChoice = cheapest,
            savingsPln = round(abs(diff) * 100.0) / 100.0,
            zones = effectiveZones,
            isUlgowy = isUlgowy,
            recommendedTimeTicketPricePln = recommendedPrice,
            pekaStopGroups = effectiveGroups,
            hasNonZtmPksLeg = hasNonZtmPksLeg,
            hasRailLeg = hasRailLeg,
            hasZtmLegs = hasZtmLegs,
            isRailWithinPoznan = isRailWithinPoznan
        )
    }

    fun formatPln(amount: Double): String = String.format(Locale.US, "%.2f zł", amount)
}
