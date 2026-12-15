package pl.poznan.pyrtransit.domain.model

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.config.ZtmTariffConfig

enum class CatchabilityStatus {
    COMFORTABLE,
    HURRY,
    TOO_TIGHT
}

@Immutable
data class CatchabilityInfo(
    val walkDistanceMeters: Int,
    val walkTimeSeconds: Int,
    val secondsUntilDeparture: Int,
    val marginSeconds: Int,
    val status: CatchabilityStatus
)

enum class CheapestTicketChoice {
    PEKA_TPORTMONETKA,
    TIME_TICKET,
    EQUAL
}

@Immutable
data class TicketRecommendation(
    val pureDurationMinutes: Int,
    val delayMinutes: Int,
    val bufferMinutes: Int,
    val totalEstimatedMinutes: Int,
    val recommendedTimeTicket: ZtmTariffConfig.TimeTicketOption,
    val tightFitWarning: String?,
    val totalStopsPassed: Int,
    val pekaCostPln: Double,
    val cheapestChoice: CheapestTicketChoice,
    val savingsPln: Double,
    val zones: List<String>,
    val isUlgowy: Boolean = false,
    val recommendedTimeTicketPricePln: Double = recommendedTimeTicket.priceFor(isUlgowy),
    /** Группы остановок для PEKA tPortmonetka (разделяются, если пересадка > 20 мин) */
    val pekaStopGroups: List<Int> = if (totalStopsPassed > 0) listOf(totalStopsPassed) else emptyList(),
    /** true, если маршрут содержит линии PKS (тариф ZTM не применяется — цену скрываем) */
    val hasNonZtmPksLeg: Boolean = false,
    /** true, если маршрут содержит пригородную электричку (Koleje Wielkopolskie / Polregio) */
    val hasRailLeg: Boolean = false,
    /** true, если в маршруте есть участки ZTM (автобусы/трамваи), для которых считаются разовый билет и tPortmonetka */
    val hasZtmLegs: Boolean = totalStopsPassed > 0 || !hasRailLeg,
    /** true, если все ж/д участки маршрута проходят строго в границах Познани (станции Poznań* или Kiekrz) */
    val isRailWithinPoznan: Boolean = false,
    /**
     * Если маршрут разбит поездом на 2+ отдельных участка ZTM и покупка отдельных временных билетов
     * на каждый участок дешевле одного сквозного билета, здесь перечислены эти билеты; иначе пусто.
     */
    val splitTimeTickets: List<ZtmTariffConfig.TimeTicketOption> = emptyList()
) {
    /** true, если вместо одного сквозного временного билета выгоднее купить отдельные билеты на участки ZTM */
    val usesSplitTimeTickets: Boolean
        get() = splitTimeTickets.size >= 2

    /** true, если в карточке маршрута вместо цены ZTM нужно показать «Bilet KW / POLREGIO» */
    val showSeparateRailTicketOnlyInResults: Boolean
        get() = hasRailLeg

    val zonesBadgeText: String
        get() = if (zones.isEmpty()) "Зона: A" else "Зоны: ${zones.joinToString(" + ")}"
}

@Immutable
data class LegStop(
    val stopId: String,
    val stopName: String,
    val platformCode: String,
    val zoneId: String,
    val latitude: Double,
    val longitude: Double,
    val scheduledTimeSec: Int,
    val effectiveTimeSec: Int,
    /** Остановка по требованию (Przystanek na żądanie — GTFS pickup_type=3 / drop_off_type=3) */
    val isOnDemand: Boolean = false
)

@Immutable
sealed interface JourneyLeg {
    val startTimeSec: Int
    val endTimeSec: Int
    val durationSec: Int get() = (endTimeSec - startTimeSec).coerceAtLeast(0)

    @Immutable
    data class WalkLeg(
        val fromName: String,
        val toStopId: String,
        val toName: String,
        val fromLat: Double,
        val fromLon: Double,
        val toLat: Double,
        val toLon: Double,
        val distanceMeters: Int,
        override val startTimeSec: Int,
        override val endTimeSec: Int,
        val polyline: List<Pair<Double, Double>> = emptyList()
    ) : JourneyLeg

    @Immutable
    data class TransitLeg(
        val tripId: String,
        val routeShortName: String,
        /** GTFS route_type: 0 = Tram, 3 = Bus */
        val routeType: Int,
        val routeColorHex: String?,
        val headsign: String,
        val shapeId: String,
        val delaySeconds: Int,
        val stops: List<LegStop>,
        override val startTimeSec: Int,
        override val endTimeSec: Int,
        /** GTFS wheelchair_accessible: 1 = low-floor */
        val wheelchairAccessible: Int = 0
    ) : JourneyLeg {
        val isTram: Boolean get() = routeType == 0 || routeType == 900
        val isRail: Boolean get() = routeType == 2 || routeType in 100..117
        val isLowFloor: Boolean get() = wheelchairAccessible == 1
        /** Количество проезжаемых остановок (интервалов между посадкой и высадкой) */
        val stopsPassed: Int get() = (stops.size - 1).coerceAtLeast(0)
        val boardingStop: LegStop get() = stops.first()
        val alightingStop: LegStop get() = stops.last()
    }
}

enum class JourneyAlternativeTag {
    STANDARD,
    DIRECT,
    TRAM_ONLY,
    BUS_ONLY
}

@Immutable
data class ShortTransferWarning(
    val fromLegIndex: Int,
    val toLegIndex: Int,
    val fromStopId: String,
    val toStopId: String,
    val transferSeconds: Int
)

@Immutable
data class TransitJourney(
    val id: String,
    val legs: List<JourneyLeg>,
    val departureTimeSec: Int,
    val arrivalTimeSec: Int,
    val transferCount: Int,
    val ticketRecommendation: TicketRecommendation,
    val catchability: CatchabilityInfo?,
    val searchDurationMs: Long = 0L,
    val alternativeTag: JourneyAlternativeTag = JourneyAlternativeTag.STANDARD,
    /** Абсолютная календарная дата отправления первого транспортного сегмента (или маршрута). */
    val departureDate: LocalDate? = null
) {
    /** Финальный пеший участок (от последней остановки до адреса назначения), если он присутствует. */
    val finalWalkLeg: JourneyLeg.WalkLeg?
        get() = if (legs.size >= 2) legs.last() as? JourneyLeg.WalkLeg else null

    /** Длительность финального пешего участка в секундах (0 для маршрута строго до остановки). */
    val finalWalkSeconds: Int
        get() = finalWalkLeg?.durationSec ?: 0

    /**
     * Каноническое итоговое время прибытия «до двери»:
     * `время прибытия на последнюю остановку + время финального пешего участка` (без двойного суммирования).
     */
    val doorArrivalTimeSec: Int
        get() {
            val lastTransit = transitLegs.lastOrNull() ?: return arrivalTimeSec
            val lastLeg = legs.lastOrNull()
            return if (lastLeg is JourneyLeg.WalkLeg) {
                lastTransit.endTimeSec + lastLeg.durationSec
            } else {
                lastTransit.endTimeSec
            }
        }

    /** Полная длительность поездки в секундах до конечной временной отметки «до двери». */
    val totalDurationSeconds: Int
        get() = (doorArrivalTimeSec - departureTimeSec).coerceAtLeast(0)

    val totalDurationMinutes: Int
        get() = if (totalDurationSeconds <= 0) 0 else ((totalDurationSeconds + 30) / 60).coerceAtLeast(1)

    /** Отображаемая длительность начального пешего подхода (в минутах), `0` если подхода нет или `<= 15 м`. */
    val displayedInitialWalkMinutes: Int
        get() {
            val firstWalk = legs.firstOrNull() as? JourneyLeg.WalkLeg ?: return 0
            return if (firstWalk.distanceMeters > 15) {
                ((firstWalk.durationSec + 30) / 60).coerceAtLeast(1)
            } else {
                0
            }
        }

    /**
     * Отображаемая длительность от посадки на первый транспорт до прибытия «до двери» (в минутах):
     * `doorArrivalTimeSec - transitDepartureTimeSec`, округление half-up (`+30 / 60`).
     */
    val displayedTransitSpanMinutes: Int
        get() {
            val spanSec = (doorArrivalTimeSec - transitDepartureTimeSec).coerceAtLeast(0)
            return if (spanSec <= 0) 0 else ((spanSec + 30) / 60).coerceAtLeast(1)
        }

    /**
     * Единая отображаемая общая длительность маршрута для всех экранов (список, детали, навигация):
     * - для маршрутов с транспортом: `displayedInitialWalkMinutes + displayedTransitSpanMinutes`
     *   (гарантирует точное совпадение всех длительностей на одной карточке и в деталях без ±1 мин);
     * - для чисто пеших маршрутов: [totalDurationMinutes].
     */
    val displayedTotalDurationMinutes: Int
        get() = if (transitLegs.isEmpty()) {
            totalDurationMinutes
        } else {
            displayedInitialWalkMinutes + displayedTransitSpanMinutes
        }

    val transitLegs: List<JourneyLeg.TransitLeg>
        get() = legs.filterIsInstance<JourneyLeg.TransitLeg>()

    /** Время отправления первого автобуса/трамвая (без учёта пешего подхода до остановки) */
    val transitDepartureTimeSec: Int
        get() = transitLegs.firstOrNull()?.startTimeSec ?: departureTimeSec

    /**
     * Возвращает абсолютную дату отправления рейса: если [departureDate] задана явно — использует её,
     * иначе вычисляет по абсолютному сдвигу суток относительно [todayDate].
     */
    fun resolveDepartureDate(todayDate: LocalDate): LocalDate =
        departureDate ?: todayDate.plusDays(Math.floorDiv(transitDepartureTimeSec, 86_400).coerceAtLeast(0).toLong())

    val isAllLowFloor: Boolean
        get() = transitLegs.isNotEmpty() && transitLegs.all { it.isLowFloor }

    val totalWalkMeters: Int
        get() = legs.filterIsInstance<JourneyLeg.WalkLeg>().sumOf { it.distanceMeters }

    val totalWalkSeconds: Int
        get() = legs.filterIsInstance<JourneyLeg.WalkLeg>().sumOf { it.durationSec }

    val shortCrossPlatformTransfers: List<ShortTransferWarning>
        get() {
            val transit = transitLegs
            if (transit.size < 2) return emptyList()
            var warnings: MutableList<ShortTransferWarning>? = null
            for (i in 0 until transit.lastIndex) {
                val prev = transit[i]
                val next = transit[i + 1]
                if (prev.alightingStop.stopId != next.boardingStop.stopId) {
                    val gapSec = next.startTimeSec - prev.endTimeSec
                    if (gapSec in 0 until RoutingConfig.SHORT_TRANSFER_WARNING_MAX_SEC) {
                        if (warnings == null) warnings = ArrayList(2)
                        warnings.add(
                            ShortTransferWarning(
                                fromLegIndex = i,
                                toLegIndex = i + 1,
                                fromStopId = prev.alightingStop.stopId,
                                toStopId = next.boardingStop.stopId,
                                transferSeconds = gapSec
                            )
                        )
                    }
                }
            }
            return warnings ?: emptyList()
        }

    val hasShortCrossPlatformTransfer: Boolean
        get() = shortCrossPlatformTransfers.isNotEmpty()

    /** true, если маршрут запланирован на будущий день (сдвинут через `d1_`, `d2_` и т.д.) */
    val isFutureDay: Boolean
        get() = id.startsWith("d") && id.indexOf('_') > 1
}

@Immutable
data class UpcomingDeparture(
    val tripId: String,
    val routeShortName: String,
    val routeType: Int,
    val routeColorHex: String?,
    val headsign: String,
    val scheduledTimeSec: Int,
    val delaySeconds: Int,
    val effectiveTimeSec: Int,
    val minutesUntilDeparture: Int
)

@Immutable
data class StopGroup(
    val displayName: String,
    val primaryStopId: String,
    val stopIds: List<String>,
    val zones: List<String>,
    val platformCount: Int,
    val latitude: Double,
    val longitude: Double,
    val lines: List<String> = emptyList(),
    val hasTram: Boolean = false,
    val hasBus: Boolean = false,
    val hasRail: Boolean = false
) {
    val zonesLabel: String
        get() = if (zones.isEmpty()) "Зона A" else "Зона ${zones.joinToString("/")}"
}

@Immutable
data class NearbyStopBoard(
    val stopId: String,
    val stopName: String,
    val zoneId: String,
    val platformCode: String,
    val distanceMeters: Int,
    val walkTimeSeconds: Int,
    val departures: List<UpcomingDeparture>,
    val platformCount: Int = 1
)
