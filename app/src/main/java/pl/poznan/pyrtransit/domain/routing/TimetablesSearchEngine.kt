package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import java.util.Locale

/**
 * Дедуплицированная карточка остановочного узла для офлайн-поиска в разделе «Расписания» (`Rozkłady`).
 * Объединяет все столбики/платформы с одинаковым `stop_name` в один результат,
 * сохраняя оригинальное польское название [displayName] (напр. *Głogowska/Hetmańska*, *Rondo Śródka*).
 */
@Immutable
data class ScheduleStopSearchItem(
    val primaryStopId: String,
    val displayName: String,
    val stopIds: List<String>,
    val zones: List<String>,
    val platformCount: Int,
    val lines: List<String>,
    val hasTram: Boolean,
    val hasBus: Boolean,
    val hasRail: Boolean,
    val latitude: Double,
    val longitude: Double
) {
    /** Предвычисленная нормализованная строка для мгновенного офлайн-поиска без повторных аллокаций. */
    val normalizedSearchName: String = TextSearchUtils.normalizePolishQuery(displayName)
    val normalizedTokens: List<String> = TextSearchUtils.tokenize(normalizedSearchName)
}

/**
 * Офлайн-поисковик для вкладки расписаний (`Rozkłady`):
 * - Ищет линии с приоритетом точного совпадения (`"1"` -> трамвай `1`), затем префиксные (`"10"`, `"11"`, `"12"`...).
 * - Ищет остановки по нормализованному запросу без диакритиков (частичное совпадение по словам),
 *   группируя платформы с идентичным `stop_name` в один узел и возвращая топ-15 наиболее релевантных результатов.
 */
object TimetablesSearchEngine {

    const val MAX_STOP_RESULTS: Int = 15

    /**
     * Группирует все платформы GTFS с идентичным названием (`stop_name`) в единые узлы [ScheduleStopSearchItem],
     * сохраняя оригинальное польское отображаемое название и перечень всех обслуживаемых линий.
     */
    fun deduplicateStops(platforms: List<StopPlatformInfo>): List<ScheduleStopSearchItem> {
        if (platforms.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<StopPlatformInfo>>(platforms.size / 2 + 1)
        for (p in platforms) {
            val trimmed = p.stopName.trim()
            if (trimmed.isEmpty()) continue
            val key = TextSearchUtils.normalizePolishQuery(trimmed)
            grouped.getOrPut(key) { ArrayList(3) }.add(p)
        }

        val out = ArrayList<ScheduleStopSearchItem>(grouped.size)
        for ((_, group) in grouped) {
            // Выбираем наиболее «чистое» оригинальное польское написание (предпочитая название с диакритиками)
            val representative = group.first()
            val displayName = group
                .map { it.stopName.trim() }
                .maxByOrNull { name -> name.count { it.code > 127 } * 10 + name.length }
                ?: representative.stopName.trim()

            val stopIds = group.map { it.stopId }.distinct()
            val zones = group.map { it.zoneId.trim().uppercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
                .ifEmpty { listOf("A") }
            val lines = group.flatMap { p -> p.boardingDirections.map { it.routeShortName.trim() } }
                .filter { it.isNotEmpty() }
                .distinct()
                .sortedWith(compareBy({ naturalLineKey(it) }, { it.length }, { it.uppercase(Locale.ROOT) }))

            var hasTram = false
            var hasBus = false
            var hasRail = false
            var latSum = 0.0
            var lonSum = 0.0
            for (p in group) {
                if (p.hasTram) hasTram = true
                if (p.hasBus) hasBus = true
                if (p.hasRail) hasRail = true
                latSum += p.latitude
                lonSum += p.longitude
            }

            out.add(
                ScheduleStopSearchItem(
                    primaryStopId = representative.stopId,
                    displayName = displayName,
                    stopIds = stopIds,
                    zones = zones,
                    platformCount = stopIds.size,
                    lines = lines,
                    hasTram = hasTram,
                    hasBus = hasBus,
                    hasRail = hasRail,
                    latitude = latSum / group.size,
                    longitude = lonSum / group.size
                )
            )
        }
        return out.sortedBy { it.normalizedSearchName }
    }

    /**
     * Поиск линий на вкладке расписаний:
     * 1. Точное совпадение номера (`"1"` -> `1`).
     * 2. Префиксное совпадение номера (`"10"`, `"11"`, `"12"`... в естественном числовом порядке).
     * 3. Совпадение по нормализованному названию маршрута (`longName`).
     */
    fun searchLines(
        routes: List<RouteEntity>,
        rawQuery: String
    ): List<RouteEntity> {
        val normQuery = TextSearchUtils.normalizePolishQuery(rawQuery)
        if (normQuery.isEmpty()) return routes

        val exact = ArrayList<RouteEntity>(2)
        val prefix = ArrayList<RouteEntity>(16)
        val byName = ArrayList<RouteEntity>(16)
        val allowLongNameSearch = normQuery.length >= 2 && normQuery.any { it.isLetter() }

        for (route in routes) {
            val normShort = TextSearchUtils.normalizePolishQuery(route.shortName)
            when {
                normShort == normQuery -> exact.add(route)
                normShort.startsWith(normQuery) -> prefix.add(route)
                allowLongNameSearch && TextSearchUtils.normalizePolishQuery(route.longName).contains(normQuery) -> byName.add(route)
            }
        }

        val comparator = compareBy<RouteEntity>(
            { naturalLineKey(it.shortName) },
            { it.shortName.length },
            { it.shortName.uppercase(Locale.ROOT) }
        )
        exact.sortWith(comparator)
        prefix.sortWith(comparator)
        byName.sortWith(comparator)

        val out = ArrayList<RouteEntity>(exact.size + prefix.size + byName.size)
        out.addAll(exact)
        out.addAll(prefix)
        out.addAll(byName)
        return out
    }

    /**
     * Офлайн-поиск дедуплицированных остановок по запросу без диакритиков.
     * Ранжирование: сначала `startsWith` с начала названия, затем вхождения по словам (`word-prefix` / `contains`).
     * Возвращает до [limit] (по умолчанию 15) наиболее релевантных узлов.
     */
    fun searchStops(
        stops: List<ScheduleStopSearchItem>,
        rawQuery: String,
        limit: Int = MAX_STOP_RESULTS
    ): List<ScheduleStopSearchItem> {
        val normQuery = TextSearchUtils.normalizePolishQuery(rawQuery)
        if (normQuery.isEmpty() || stops.isEmpty()) return emptyList()
        val queryTokens = TextSearchUtils.tokenize(normQuery)
        if (queryTokens.isEmpty()) return emptyList()

        val scored = ArrayList<Pair<ScheduleStopSearchItem, Int>>(32)
        for (stop in stops) {
            val score = scoreStop(normQuery, queryTokens, stop)
            if (score > 0) {
                scored.add(stop to score)
            }
        }
        scored.sortWith(
            compareByDescending<Pair<ScheduleStopSearchItem, Int>> { it.second }
                .thenBy { it.first.displayName.length }
                .thenBy { it.first.normalizedSearchName }
        )
        return scored.take(limit).map { it.first }
    }

    private fun scoreStop(
        normQuery: String,
        queryTokens: List<String>,
        stop: ScheduleStopSearchItem
    ): Int {
        val name = stop.normalizedSearchName
        val tokens = stop.normalizedTokens
        if (name.isEmpty()) return 0

        // 1. Точное совпадение
        if (name == normQuery) return 1000
        // 2. Совпадение с начала названия (startsWith)
        if (name.startsWith(normQuery)) {
            return 900 - (name.length - normQuery.length).coerceAtMost(150)
        }
        // 3. Каждое слово запроса совпадает с началом какого-либо слова названия (напр. "srodka" -> "Rondo Śródka")
        val allWordsStartMatch = queryTokens.all { qt -> tokens.any { it.startsWith(qt) } }
        if (allWordsStartMatch) {
            val firstMatchedIdx = tokens.indexOfFirst { it.startsWith(queryTokens.first()) }.coerceAtLeast(0)
            return 740 - firstMatchedIdx * 20 - (name.length - normQuery.length).coerceAtMost(100)
        }
        // 4. Подстрока целиком в названии
        if (name.contains(normQuery)) {
            return 560 - (name.length - normQuery.length).coerceAtMost(100)
        }
        // 5. Все слова запроса присутствуют как части слов названия
        val allWordsContained = queryTokens.all { qt -> tokens.any { it.contains(qt) } }
        if (allWordsContained) {
            return 420 - (name.length - normQuery.length).coerceAtMost(100)
        }
        return 0
    }

    private fun naturalLineKey(shortName: String): Int {
        val digits = shortName.trim().takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }
}
