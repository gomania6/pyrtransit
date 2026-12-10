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

    fun isRailLeg(leg: JourneyLeg.TransitLeg, agency: String? = null): Boolean {
        if (leg.isRail || leg.routeType == 2 || leg.routeType in 100..117) return true
        val normAgency = agency?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (normAgency.isNotEmpty() && (
                normAgency.contains("KW") ||
                    normAgency.contains("KOLEJE") ||
                    normAgency.contains("POLREGIO") ||
                    normAgency.contains("PKP")
                )
        ) {
            return true
        }
        val line = leg.routeShortName.trim().uppercase(Locale.ROOT)
        return line.startsWith("PKM") ||
            line.startsWith("KW") ||
            line.startsWith("PR") ||
            line.startsWith("REG") ||
            line.startsWith("IC") ||
            line.startsWith("TLK") ||
            line.contains("POLREGIO") ||
            line.contains("PKP") ||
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

        // Реальное сквозное календарное время для единого временного билета ZTM:
        // от первой посадки в транспорт ZTM до последней высадки из транспорта ZTM,
        // включая промежуточные пересадки и возможный ж/д сегмент между участками ZTM.
        val firstZtm = ztmLegs.first()
        val lastZtm = ztmLegs.last()
        val pureSec = (lastZtm.alightingStop.scheduledTimeSec - firstZtm.boardingStop.scheduledTimeSec)
            .coerceAtLeast(60)
        val pureMinutes = ceil(pureSec / 60.0).toInt()
        val effectiveSec = (lastZtm.alightingStop.effectiveTimeSec - firstZtm.boardingStop.effectiveTimeSec)
            .coerceAtLeast(60)
        // Задержка до посадки первого рейса сдвигает начало действия билета, а не удлиняет поездку:
        // учитываем только дополнительное опоздание, накопленное уже в пути / на пересадках.
        val inTripDelaySec = (effectiveSec - pureSec).coerceAtLeast(0)
        val delayMinutes = ceil(inTripDelaySec / 60.0).toInt()

        // Разбиваем маршрут на отдельные участки ZTM, разделённые ж/д сегментами (например, до поезда и после поезда),
        // чтобы сравнить стоимость одного сквозного билета с суммой отдельных билетов на каждый участок ZTM.
        val ztmSegments = mutableListOf<MutableList<JourneyLeg.TransitLeg>>()
        var currentZtmSegment: MutableList<JourneyLeg.TransitLeg>? = null
        for (leg in transitLegs) {
            if (isRailLeg(leg)) {
                currentZtmSegment = null
            } else {
                if (currentZtmSegment == null) {
                    currentZtmSegment = mutableListOf()
                    ztmSegments.add(currentZtmSegment)
                }
                currentZtmSegment.add(leg)
            }
        }
        val candidateSplitTickets = if (ztmSegments.size >= 2) {
            ztmSegments.map { segment ->
                val segPureSec = (
                    segment.last().alightingStop.scheduledTimeSec -
                        segment.first().boardingStop.scheduledTimeSec
                    ).coerceAtLeast(60)
                val segEffSec = (
                    segment.last().alightingStop.effectiveTimeSec -
                        segment.first().boardingStop.effectiveTimeSec
                    ).coerceAtLeast(60)
                val segPureMin = ceil(segPureSec / 60.0).toInt()
                val segDelayMin = ceil((segEffSec - segPureSec).coerceAtLeast(0) / 60.0).toInt()
                val segEstimatedMin = segPureMin + segDelayMin + ZtmTariffConfig.SAFETY_BUFFER_MINUTES
                ZtmTariffConfig.TIME_TICKETS.firstOrNull { segEstimatedMin <= it.maxMinutes }
                    ?: ZtmTariffConfig.TIME_TICKETS.last()
            }
        } else {
            emptyList()
        }

        val totalStopsPassed = ztmLegs.sumOf { it.stopsPassed }

        // Группируем остановки ZTM по правилу PEKA tPortmonetka:
        // пересадка <= 20 мин между выходом из одного транспорта ZTM и входом в следующий (включая время
        // в поезде KW/POLREGIO и пешие переходы) и до 3 пересадок продолжает дегрессивный тариф;
        // если разрыв > 20 мин или > 3 пересадок — начинается новая поездка с 1-й остановки (0.86 / 0.43 zł).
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
            isRailWithinPoznan = isRailWithinPoznan,
            splitTimeTicketOptions = candidateSplitTickets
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
        isRailWithinPoznan: Boolean = false,
        splitTimeTicketOptions: List<ZtmTariffConfig.TimeTicketOption> = emptyList()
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
        val singleTicketPrice = if (hasZtmLegs) {
            recommendedTicket.priceFor(isUlgowy = isUlgowy, requiresAbcdZones = requiresAbcd)
        } else {
            0.0
        }

        val splitTicketsPrice = if (hasZtmLegs && splitTimeTicketOptions.size >= 2) {
            round(
                splitTimeTicketOptions.sumOf { option ->
                    option.priceFor(isUlgowy = isUlgowy, requiresAbcdZones = requiresAbcd)
                } * 100.0
            ) / 100.0
        } else {
            Double.POSITIVE_INFINITY
        }

        val useSplitTickets = hasZtmLegs &&
            splitTimeTicketOptions.size >= 2 &&
            splitTicketsPrice < singleTicketPrice - 0.005

        val recommendedPrice = if (useSplitTickets) splitTicketsPrice else singleTicketPrice
        val effectiveSplitTickets = if (useSplitTickets) splitTimeTicketOptions else emptyList()

        val tightFitWarning = if (hasZtmLegs && !useSplitTickets && recommendedTicket.maxMinutes > pureTicket.maxMinutes) {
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
            isRailWithinPoznan = isRailWithinPoznan,
            splitTimeTickets = effectiveSplitTickets
        )
    }

    fun formatPln(amount: Double): String = String.format(Locale.US, "%.2f zł", amount)
}
