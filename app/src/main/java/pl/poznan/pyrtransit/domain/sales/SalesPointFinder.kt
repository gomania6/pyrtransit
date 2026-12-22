package pl.poznan.pyrtransit.domain.sales

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.SalesPointType
import pl.poznan.pyrtransit.domain.model.TransitJourney
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Статус режима работы пункта продаж / билетомата на конкретный момент времени.
 */
@Immutable
sealed interface SalesPointOpenStatus {
    val isOpen: Boolean
    val is24h: Boolean

    data object Open24h : SalesPointOpenStatus {
        override val isOpen: Boolean = true
        override val is24h: Boolean = true
    }

    data class OpenUntil(val closeTimeText: String) : SalesPointOpenStatus {
        override val isOpen: Boolean = true
        override val is24h: Boolean = false
    }

    data object Closed : SalesPointOpenStatus {
        override val isOpen: Boolean = false
        override val is24h: Boolean = false
    }
}

@Immutable
data class PaymentCapabilities(
    val hasCard: Boolean,
    val hasCash: Boolean
)

@Immutable
data class NearbySalesPoint(
    val point: SalesPoint,
    val distanceMeters: Int,
    val openStatus: SalesPointOpenStatus
)

/**
 * Контекстная подсказка о ближайшем билетомате/пункте продажи для деталей маршрута.
 */
@Immutable
data class JourneySalesPointHint(
    val point: SalesPoint,
    val distanceMeters: Int,
    val openStatus: SalesPointOpenStatus,
    val stopLat: Double,
    val stopLon: Double,
    val stopName: String,
    val isTransferStop: Boolean
)

/**
 * Парсер режима работы ZTM Poznań (`point_workdays`, `point_saturday`, `point_sunday`)
 * и быстрый поиск ближайшей активной точки продажи / билетомата.
 */
object SalesPointFinder {

    const val DEFAULT_SEARCH_RADIUS_METERS = 350.0
    const val BOARDING_STOP_RADIUS_METERS = 300.0
    const val TRANSFER_STOP_RADIUS_METERS = 200.0

    val WARSAW_ZONE: ZoneId = TransitTime.WARSAW_ZONE
    private val WEEKEND_DAYS = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    private data class TimeInterval(val startMinutes: Int, val endMinutes: Int)

    private val INTERVAL_REGEX = Regex("""(\d{1,2})[:.](\d{2})\s*[-–—]\s*(\d{1,2})[:.](\d{2})""")
    private val NON_TRADING_SUNDAY_REGEX = Regex("""nie\s*handlow\w*""", RegexOption.IGNORE_CASE)
    private val TRADING_SUNDAY_REGEX = Regex("""(?<!nie\s)(?<!nie)handlow\w*""", RegexOption.IGNORE_CASE)

    private val DAY_TOKEN_REGEX = Regex(
        """\b(poniedziałek|poniedzialek|pon\.?|wtorek|wt\.?|środa|sroda|śr\.?|sr\.?|czwartek|czw\.?|piątek|piatek|pt\.?)\s*(?:[-–—]\s*(poniedziałek|poniedzialek|pon\.?|wtorek|wt\.?|środa|sroda|śr\.?|sr\.?|czwartek|czw\.?|piątek|piatek|pt\.?))?""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Определяет статус работы точки [point] на момент [at] (`Открыто 24h` / `Открыто до HH:mm` / `Закрыто`).
     */
    fun evaluateOpenStatus(point: SalesPoint, at: LocalDateTime): SalesPointOpenStatus {
        if (!point.isActive || point.offInfo.isNotBlank()) return SalesPointOpenStatus.Closed
        val rawSchedule = rawScheduleForDay(point, at.dayOfWeek)
        return evaluateDaySchedule(rawSchedule, at.dayOfWeek, at.toLocalTime())
    }

    fun rawScheduleForDay(point: SalesPoint, dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.SATURDAY -> point.saturday
        DayOfWeek.SUNDAY -> point.sunday
        else -> point.workdays
    }

    /**
     * Парсит строку режима работы одного дня (`"07:00-17:00"`, `"06.00-23.00"`, `"24h"`, `"nieczynne"`,
     * а также составные графики по дням недели вроде `"pon.10:00-20:00; wt.-pt. 09:00-19:00"`).
     */
    fun evaluateDaySchedule(
        raw: String,
        dayOfWeek: DayOfWeek,
        time: LocalTime
    ): SalesPointOpenStatus {
        val normalized = raw.trim()
        if (normalized.isEmpty()) return SalesPointOpenStatus.Closed
        val lower = normalized.lowercase()
        if (lower == "nieczynne" || lower == "zamknięte" || lower == "zamkniete" || lower == "brak" || lower == "-") {
            return SalesPointOpenStatus.Closed
        }
        if (isWholeDay24h(lower) && !DAY_TOKEN_REGEX.containsMatchIn(lower)) {
            return SalesPointOpenStatus.Open24h
        }

        val currentMin = time.hour * 60 + time.minute

        // Особая обработка воскресений ("handlowe" / "nie handlowe")
        if (dayOfWeek == DayOfWeek.SUNDAY && (TRADING_SUNDAY_REGEX.containsMatchIn(lower) || NON_TRADING_SUNDAY_REGEX.containsMatchIn(lower))) {
            val nonTradingSegments = splitTopLevelSegments(normalized)
                .filter { NON_TRADING_SUNDAY_REGEX.containsMatchIn(it) }
            if (nonTradingSegments.isEmpty()) {
                // Только торговые воскресенья ("handlowe") — в обычное воскресенье точка закрыта
                return SalesPointOpenStatus.Closed
            }
            return matchIntervalsInText(nonTradingSegments.joinToString(" "), currentMin)
        }

        // Особая обработка будних дней с разбивкой по дням недели ("pon.10:00-20:00; wt.-pt. 09:00-19:00")
        if (dayOfWeek !in WEEKEND_DAYS && DAY_TOKEN_REGEX.containsMatchIn(normalized)) {
            val matchedText = extractWeekdayRuleText(normalized, dayOfWeek)
                ?: return SalesPointOpenStatus.Closed
            val matchedLower = matchedText.lowercase()
            if (isWholeDay24h(matchedLower)) return SalesPointOpenStatus.Open24h
            return matchIntervalsInText(matchedText, currentMin)
        }

        // Обычный случай: "07:00-17:00", "06.00-23.00", "05:10-20:30/ Święta 08:10-19:30"
        val mainPart = normalized.substringBefore("/").ifBlank { normalized }
        if (isWholeDay24h(mainPart.lowercase())) return SalesPointOpenStatus.Open24h
        return matchIntervalsInText(mainPart, currentMin)
    }

    /**
     * Извлекает способы оплаты (`карта`, `наличные`) из строки `point_payment`.
     */
    fun parsePaymentCapabilities(payment: String): PaymentCapabilities {
        val lower = payment.lowercase()
        val hasCard = lower.contains("kart") || lower.contains("card") || lower.contains("blik")
        val hasCash = lower.contains("gotów") || lower.contains("gotow") || lower.contains("cash")
        return PaymentCapabilities(hasCard = hasCard, hasCash = hasCash)
    }

    /**
     * Быстрый поиск ближайшей активной открытой точки к `(lat, lon)` в радиусе до [maxRadiusMeters] (по умолчанию 350 м).
     *
     * Приоритет выбора:
     * 1. Круглосуточные билетоматы (`Biletomat` 24h)
     * 2. Прочие открытые сейчас билетоматы (`Biletomat`)
     * 3. Открытые сейчас `POK` / `BOK`
     * 4. Открытые сейчас киоски / магазины (`PS`)
     * Внутри одного уровня приоритета выбирается ближайшая точка по расстоянию.
     */
    fun findNearest(
        points: List<SalesPoint>,
        lat: Double,
        lon: Double,
        at: LocalDateTime = LocalDateTime.now(WARSAW_ZONE),
        maxRadiusMeters: Double = DEFAULT_SEARCH_RADIUS_METERS
    ): NearbySalesPoint? {
        if (points.isEmpty() || maxRadiusMeters <= 0.0) return null

        // Быстрый плоский фильтр с небольшим запасом (+15%), затем точный Haversine
        val flatLimit = maxRadiusMeters * 1.15
        val flatLimitSq = flatLimit * flatLimit

        var bestPoint: SalesPoint? = null
        var bestStatus: SalesPointOpenStatus? = null
        var bestPriority = Int.MAX_VALUE
        var bestDistance = Double.MAX_VALUE

        for (p in points) {
            if (!p.isActive || p.offInfo.isNotBlank()) continue
            val flatSq = GeoUtils.fastFlatDistanceSqMeters(lat, lon, p.lat, p.lon)
            if (flatSq > flatLimitSq) continue

            val dist = GeoUtils.haversineMeters(lat, lon, p.lat, p.lon)
            if (dist > maxRadiusMeters) continue

            val status = evaluateOpenStatus(p, at)
            if (!status.isOpen) continue

            val priority = priorityRank(p.type, status)
            if (priority < bestPriority || (priority == bestPriority && dist < bestDistance)) {
                bestPoint = p
                bestStatus = status
                bestPriority = priority
                bestDistance = dist
            }
        }

        val chosen = bestPoint ?: return null
        val status = bestStatus ?: return null
        return NearbySalesPoint(
            point = chosen,
            distanceMeters = bestDistance.roundToInt().coerceAtLeast(1),
            openStatus = status
        )
    }

    /**
     * Ищет лучшую контекстную точку продажи для карточки тарифа маршрута:
     * - Сначала проверяет радиус **300 м** от остановки посадки (1-й транспортный сегмент);
     * - Если там нет открытых точек, проверяет радиус **200 м** от каждой остановки пересадки.
     */
    fun findBestForJourney(
        points: List<SalesPoint>,
        journey: TransitJourney,
        todayDate: LocalDate = LocalDate.now(WARSAW_ZONE),
        nowTime: LocalTime = LocalTime.now(WARSAW_ZONE)
    ): JourneySalesPointHint? {
        if (points.isEmpty()) return null
        val transitLegs = journey.transitLegs
        if (transitLegs.isEmpty()) return null

        val travelDate = journey.resolveDepartureDate(todayDate)

        // 1. Остановка посадки (радиус до 300 м)
        val firstLeg = transitLegs.first()
        val boardingAt = resolveMoment(travelDate, firstLeg.boardingStop.effectiveTimeSec, journey.isFutureDay, nowTime)
        val atBoarding = findNearest(
            points = points,
            lat = firstLeg.boardingStop.latitude,
            lon = firstLeg.boardingStop.longitude,
            at = boardingAt,
            maxRadiusMeters = BOARDING_STOP_RADIUS_METERS
        )
        if (atBoarding != null) {
            return JourneySalesPointHint(
                point = atBoarding.point,
                distanceMeters = atBoarding.distanceMeters,
                openStatus = atBoarding.openStatus,
                stopLat = firstLeg.boardingStop.latitude,
                stopLon = firstLeg.boardingStop.longitude,
                stopName = firstLeg.boardingStop.stopName,
                isTransferStop = false
            )
        }

        // 2. Остановки пересадок (радиус до 200 м)
        if (transitLegs.size < 2) return null
        var bestTransferHint: JourneySalesPointHint? = null
        var bestTransferPriority = Int.MAX_VALUE
        var bestTransferDist = Int.MAX_VALUE

        for (i in 0 until transitLegs.lastIndex) {
            val prevLeg = transitLegs[i]
            val nextLeg = transitLegs[i + 1]
            val transferStops = listOf(
                Triple(prevLeg.alightingStop.latitude, prevLeg.alightingStop.longitude, prevLeg.alightingStop.stopName) to prevLeg.alightingStop.effectiveTimeSec,
                Triple(nextLeg.boardingStop.latitude, nextLeg.boardingStop.longitude, nextLeg.boardingStop.stopName) to nextLeg.boardingStop.effectiveTimeSec
            )
            for ((stopTriple, secOfDay) in transferStops) {
                val (sLat, sLon, sName) = stopTriple
                val atMoment = resolveMoment(travelDate, secOfDay, journey.isFutureDay, nowTime)
                val nearby = findNearest(
                    points = points,
                    lat = sLat,
                    lon = sLon,
                    at = atMoment,
                    maxRadiusMeters = TRANSFER_STOP_RADIUS_METERS
                ) ?: continue
                val prio = priorityRank(nearby.point.type, nearby.openStatus)
                if (prio < bestTransferPriority || (prio == bestTransferPriority && nearby.distanceMeters < bestTransferDist)) {
                    bestTransferPriority = prio
                    bestTransferDist = nearby.distanceMeters
                    bestTransferHint = JourneySalesPointHint(
                        point = nearby.point,
                        distanceMeters = nearby.distanceMeters,
                        openStatus = nearby.openStatus,
                        stopLat = sLat,
                        stopLon = sLon,
                        stopName = sName,
                        isTransferStop = true
                    )
                }
            }
        }
        return bestTransferHint
    }

    /**
     * Находит ближайшую открытую точку продажи для каждой остановки вдоль маршрута
     * (посадочных, промежуточных и пересадочных) в радиусе [maxRadiusMeters] (по умолчанию 250 м),
     * чтобы в таймлайне можно было показать компактный значок билета напротив остановки.
     */
    fun findByStopsForJourney(
        points: List<SalesPoint>,
        journey: TransitJourney,
        todayDate: LocalDate = LocalDate.now(WARSAW_ZONE),
        nowTime: LocalTime = LocalTime.now(WARSAW_ZONE),
        maxRadiusMeters: Double = 250.0
    ): Map<String, JourneySalesPointHint> {
        if (points.isEmpty()) return emptyMap()
        val transitLegs = journey.transitLegs
        if (transitLegs.isEmpty()) return emptyMap()

        val travelDate = journey.resolveDepartureDate(todayDate)
        val result = HashMap<String, JourneySalesPointHint>()
        val seenStops = HashSet<String>()

        transitLegs.forEachIndexed { legIdx, leg ->
            val stopLastIdx = leg.stops.lastIndex
            leg.stops.forEachIndexed { sIdx, stop ->
                if (!seenStops.add(stop.stopId)) return@forEachIndexed
                val atMoment = resolveMoment(travelDate, stop.effectiveTimeSec, journey.isFutureDay, nowTime)
                val radius = if (legIdx == 0 && sIdx == 0) BOARDING_STOP_RADIUS_METERS else maxRadiusMeters
                val nearby = findNearest(
                    points = points,
                    lat = stop.latitude,
                    lon = stop.longitude,
                    at = atMoment,
                    maxRadiusMeters = radius
                ) ?: return@forEachIndexed
                val isTransfer = (legIdx > 0 && sIdx == 0) || (legIdx < transitLegs.lastIndex && sIdx == stopLastIdx)
                result[stop.stopId] = JourneySalesPointHint(
                    point = nearby.point,
                    distanceMeters = nearby.distanceMeters,
                    openStatus = nearby.openStatus,
                    stopLat = stop.latitude,
                    stopLon = stop.longitude,
                    stopName = stop.stopName,
                    isTransferStop = isTransfer
                )
            }
        }
        return result
    }

    private fun resolveMoment(
        travelDate: LocalDate,
        secOfDay: Int,
        isFutureDay: Boolean,
        nowTime: LocalTime
    ): LocalDateTime {
        if (secOfDay < 0) {
            return LocalDateTime.of(travelDate, nowTime)
        }
        val extraDays = secOfDay / 86_400
        val normalizedSec = ((secOfDay % 86_400) + 86_400) % 86_400
        val targetDate = travelDate.plusDays(extraDays.toLong())
        val targetTime = LocalTime.ofSecondOfDay(normalizedSec.toLong())
        return if (!isFutureDay && extraDays == 0 && targetTime.isBefore(nowTime.minusMinutes(15))) {
            LocalDateTime.of(travelDate, nowTime)
        } else {
            LocalDateTime.of(targetDate, targetTime)
        }
    }

    private fun priorityRank(type: SalesPointType, status: SalesPointOpenStatus): Int = when {
        type == SalesPointType.B && status.is24h -> 0
        type == SalesPointType.B -> 1
        type == SalesPointType.POK || type == SalesPointType.BOK -> 2
        else -> 3
    }

    private fun isWholeDay24h(lower: String): Boolean {
        val compact = lower.replace(" ", "")
        return compact == "24h" ||
            compact == "24/7" ||
            compact == "24godz." ||
            compact == "24godz" ||
            compact.contains("całodobow") ||
            compact.contains("calodobow") ||
            compact == "00:00-24:00" ||
            compact == "00.00-24.00"
    }

    private fun splitTopLevelSegments(raw: String): List<String> =
        raw.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun extractWeekdayRuleText(raw: String, dayOfWeek: DayOfWeek): String? {
        val targetIdx = weekdayIndex(dayOfWeek) ?: return null
        val matches = DAY_TOKEN_REGEX.findAll(raw).toList()
        if (matches.isEmpty()) return null

        // Вариант 1: дни идут ПЕРЕД часами, например "pon.10:00-20:00; wt.-pt. 09:00-19:00"
        val firstMatch = matches.first()
        val hasHoursBeforeFirstDay = INTERVAL_REGEX.containsMatchIn(raw.substring(0, firstMatch.range.first))
        if (hasHoursBeforeFirstDay) {
            // Вариант 2: часы идут ПЕРЕД днями, например "09:00-17:00 wt-pt" или "10:00-20:00 poniedziałek"
            val matchedDays = parseDayRange(firstMatch.groupValues[1], firstMatch.groupValues[2])
            return if (targetIdx in matchedDays) raw.substring(0, firstMatch.range.first) else null
        }

        for (i in matches.indices) {
            val m = matches[i]
            val days = parseDayRange(m.groupValues[1], m.groupValues[2])
            if (targetIdx in days) {
                val segStart = m.range.last + 1
                val segEnd = matches.getOrNull(i + 1)?.range?.first ?: raw.length
                return raw.substring(segStart, segEnd).trim().trimEnd(',', ';')
            }
        }
        return null
    }

    private fun parseDayRange(startTok: String, endTok: String): Set<Int> {
        val s = tokenToWeekdayIndex(startTok) ?: return emptySet()
        if (endTok.isBlank()) return setOf(s)
        val e = tokenToWeekdayIndex(endTok) ?: return setOf(s)
        return if (s <= e) (s..e).toSet() else setOf(s, e)
    }

    private fun weekdayIndex(day: DayOfWeek): Int? = when (day) {
        DayOfWeek.MONDAY -> 1
        DayOfWeek.TUESDAY -> 2
        DayOfWeek.WEDNESDAY -> 3
        DayOfWeek.THURSDAY -> 4
        DayOfWeek.FRIDAY -> 5
        else -> null
    }

    private fun tokenToWeekdayIndex(token: String): Int? = when (token.trim().trimEnd('.').lowercase()) {
        "pon", "poniedziałek", "poniedzialek" -> 1
        "wt", "wtorek" -> 2
        "śr", "sr", "środa", "sroda" -> 3
        "czw", "czwartek" -> 4
        "pt", "piątek", "piatek" -> 5
        else -> null
    }

    private fun matchIntervalsInText(text: String, currentMin: Int): SalesPointOpenStatus {
        val intervals = INTERVAL_REGEX.findAll(text).mapNotNull { m ->
            val sh = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val sm = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val eh = m.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            val em = m.groupValues[4].toIntOrNull() ?: return@mapNotNull null
            if (sh !in 0..24 || sm !in 0..59 || eh !in 0..24 || em !in 0..59) return@mapNotNull null
            val startMin = sh * 60 + sm
            val endMin = eh * 60 + em
            TimeInterval(startMin, endMin)
        }.toList()

        if (intervals.isEmpty()) return SalesPointOpenStatus.Closed

        for (iv in intervals) {
            if (iv.startMinutes == 0 && iv.endMinutes >= 24 * 60) {
                return SalesPointOpenStatus.Open24h
            }
            if (iv.endMinutes > iv.startMinutes) {
                if (currentMin in iv.startMinutes until iv.endMinutes) {
                    return SalesPointOpenStatus.OpenUntil(formatMinutes(iv.endMinutes))
                }
            } else if (iv.endMinutes < iv.startMinutes) {
                // Ночной интервал через полночь (например 18:00-02:00)
                if (currentMin >= iv.startMinutes || currentMin < iv.endMinutes) {
                    return SalesPointOpenStatus.OpenUntil(formatMinutes(iv.endMinutes))
                }
            }
        }
        return SalesPointOpenStatus.Closed
    }

    private fun formatMinutes(totalMin: Int): String {
        val clamped = totalMin.coerceIn(0, 24 * 60)
        val h = clamped / 60
        val m = clamped % 60
        return "%02d:%02d".format(h, m)
    }
}
