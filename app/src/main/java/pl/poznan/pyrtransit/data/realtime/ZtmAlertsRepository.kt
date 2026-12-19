package pl.poznan.pyrtransit.data.realtime

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.logging.AppLog
import pl.poznan.pyrtransit.data.common.AppJson
import pl.poznan.pyrtransit.data.common.AtomicFiles
import pl.poznan.pyrtransit.data.common.ConditionalHttpCache
import pl.poznan.pyrtransit.data.common.ConditionalTextResult
import pl.poznan.pyrtransit.data.common.HttpUtils
import pl.poznan.pyrtransit.gtfsrt.FeedMessage
import java.io.File

@Immutable
@Serializable
data class ZtmServiceAlert(
    val id: String,
    val title: String,
    val description: String,
    val affectedLines: List<String> = emptyList(),
    val publishedLabel: String = "",
    val url: String? = null
)

sealed interface AlertTextSegment {
    data class Plain(val text: String) : AlertTextSegment
    data class Link(val label: String, val url: String) : AlertTextSegment
}

/**
 * Репозиторий актуальных предупреждений и объявлений ZTM Poznań (*Komunikaty*):
 * 1. Сначала пробует `GTFS-RT ServiceAlerts` (`feeds.pb`) с ETag / 304 Not Modified.
 * 2. Если в `feeds.pb` нет объявлений — загружает лёгкую ленту *Komunikaty ZTM Poznań*
 *    (RSS -> HTML fallback) с жёстким лимитом трафика (256 КБ), ETag и интервалом кэша 15 мин.
 * 3. Сохраняет последние объявления в локальный JSON-кэш (`ztm_alerts_cache.json`) для офлайн-работы.
 */
class ZtmAlertsRepository(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val gtfsRtClient: GtfsRtClient
) {
    private val json = AppJson.default
    private val cacheFile: File get() = File(context.filesDir, CACHE_FILENAME)

    private val _alerts = MutableStateFlow<List<ZtmServiceAlert>>(emptyList())
    val alerts: StateFlow<List<ZtmServiceAlert>> = _alerts.asStateFlow()

    @Volatile
    private var lastFetchEpochMs: Long = 0L

    private val conditionalCache = ConditionalHttpCache()

    @Volatile
    private var lastGtfsFeedHadAlerts: Boolean = false

    init {
        loadFromDiskCache()
    }

    suspend fun refreshIfStale(force: Boolean = false) = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        if (!force && lastFetchEpochMs > 0L && (nowMs - lastFetchEpochMs) < MIN_REFRESH_INTERVAL_MS) {
            return@withContext
        }

        val gtfsAlerts = suspendRunCatching {
            when (val fetchResult = gtfsRtClient.fetchServiceAlertsConditional()) {
                is GtfsRtFetchResult.Updated -> {
                    val parsed = parseGtfsRtAlerts(fetchResult.feed, nowMs / 1000L)
                    lastGtfsFeedHadAlerts = parsed.isNotEmpty()
                    parsed
                }
                GtfsRtFetchResult.NotModified -> {
                    if (lastGtfsFeedHadAlerts) _alerts.value else emptyList()
                }
            }
        }.onFailure { AppLog.w(TAG, "Ошибка загрузки GTFS-RT ServiceAlerts", it) }
            .getOrNull()

        if (!gtfsAlerts.isNullOrEmpty()) {
            lastFetchEpochMs = nowMs
            publishAndCache(gtfsAlerts)
            return@withContext
        }

        val rssAlerts = suspendRunCatching { fetchAndParseWebAlerts(AppConfig.ZTM_KOMUNIKATY_RSS_URL, isRss = true) }
            .onFailure { AppLog.w(TAG, "Ошибка загрузки RSS Komunikaty ZTM", it) }
            .getOrNull()
        if (!rssAlerts.isNullOrEmpty()) {
            lastFetchEpochMs = nowMs
            publishAndCache(rssAlerts)
            return@withContext
        }

        val htmlAlerts = suspendRunCatching { fetchAndParseWebAlerts(AppConfig.ZTM_KOMUNIKATY_HTML_URL, isRss = false) }
            .onFailure { AppLog.w(TAG, "Ошибка загрузки HTML Komunikaty ZTM", it) }
            .getOrNull()
        if (!htmlAlerts.isNullOrEmpty()) {
            lastFetchEpochMs = nowMs
            publishAndCache(htmlAlerts)
        } else if (gtfsAlerts != null || rssAlerts != null || htmlAlerts != null) {
            lastFetchEpochMs = nowMs
        }
    }

    private fun publishAndCache(list: List<ZtmServiceAlert>) {
        val trimmed = list.take(MAX_ALERTS)
        _alerts.value = trimmed
        runCatching {
            AtomicFiles.writeTextAtomically(cacheFile, json.encodeToString(trimmed))
        }.onFailure { AppLog.w(TAG, "Не удалось сохранить кэш объявлений ZTM", it) }
    }

    private fun loadFromDiskCache() {
        runCatching {
            if (cacheFile.exists() && cacheFile.length() > 2L) {
                val decoded = json.decodeFromString<List<ZtmServiceAlert>>(cacheFile.readText())
                if (decoded.isNotEmpty()) {
                    _alerts.value = decoded.take(MAX_ALERTS)
                }
            }
        }
    }

    private fun fetchAndParseWebAlerts(url: String, isRss: Boolean): List<ZtmServiceAlert> {
        val accept = if (isRss) "application/rss+xml, application/xml, text/xml" else "text/html"
        return when (val result = HttpUtils.fetchLimitedUtf8(okHttpClient, url, accept, MAX_WEB_BYTES, conditionalCache)) {
            ConditionalTextResult.NotModified -> _alerts.value
            is ConditionalTextResult.Failure -> emptyList()
            is ConditionalTextResult.Content -> if (isRss) parseRssKomunikaty(result.text) else parseHtmlKomunikaty(result.text)
        }
    }

    companion object {
        private const val TAG = "ZtmAlertsRepository"
        private const val CACHE_FILENAME = "ztm_alerts_cache.json"
        private const val MIN_REFRESH_INTERVAL_MS = 15 * 60 * 1000L
        private const val MAX_WEB_BYTES = 256 * 1024
        private const val MAX_ALERTS = 8

        private val RSS_ITEM_REGEX = Regex("<item\\b[^>]*>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val HTML_ANCHOR_REGEX = Regex(
            "<a\\b[^>]*?href\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)'|([^\\s>]+))[^>]*>(.*?)</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val PLAIN_URL_REGEX = Regex(
            "(?:https?://|www\\.)[^\\s<>\"'\\u00A0]+",
            RegexOption.IGNORE_CASE
        )
        private val LINE_BREAK_TAG_REGEX = Regex("<(?:br\\s*/?|/p|/div|/li)>", RegexOption.IGNORE_CASE)
        private val LINE_CONTEXT_REGEX = Regex(
            "(?:lini(?:a|i|e|ach|ami|ę)|nr|tramwaj(?:u|ów|e)?|autobus(?:u|ów|y)?)\\s+((?:[TN]?\\d{1,3}[A-Z]?(?:\\s*(?:,|i|oraz|/|–|-)\\s*)?)+)",
            RegexOption.IGNORE_CASE
        )
        private val SINGLE_LINE_TOKEN_REGEX = Regex("\\b([TN]?\\d{1,3})\\b")
        private val HTML_ARTICLE_LINK_REGEX = Regex(
            "<a\\b[^>]*href=[\"']([^\"']*komunikaty[^\"']+)[\"'][^>]*>(.*?)</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        fun parseGtfsRtAlerts(feed: FeedMessage, nowEpochSec: Long): List<ZtmServiceAlert> {
            val out = ArrayList<ZtmServiceAlert>()
            for (entity in feed.entity) {
                val alert = entity.alert ?: continue
                // Отфильтровываем явно истёкшие объявления
                val periods = alert.active_period
                if (periods.isNotEmpty() && periods.none { p ->
                        val startOk = (p.start ?: 0L) <= nowEpochSec + 86_400L
                        val endOk = p.end == null || p.end == 0L || p.end >= nowEpochSec
                        startOk && endOk
                    }
                ) {
                    continue
                }
                val rawTitle = pickTranslation(alert.header_text?.translation.orEmpty()).trim()
                val rawDesc = pickTranslation(alert.description_text?.translation.orEmpty()).trim()
                val title = cleanText(rawTitle)
                val desc = cleanHtmlPreservingLinks(rawDesc)
                val alertUrl = pickTranslation(alert.url?.translation.orEmpty())
                    .trim()
                    .takeIf { it.isNotBlank() }
                    ?.let(::normalizeAlertUrl)
                if (title.isBlank() && desc.isBlank()) continue
                val entityLines = alert.informed_entity
                    .mapNotNull {
                        it.route_id?.trim()
                            ?.removePrefix("cur_")
                            ?.removePrefix("next_")
                            ?.takeIf { r -> r.isNotEmpty() }
                    }
                    .distinct()
                val extractedLines = if (entityLines.isNotEmpty()) {
                    entityLines.take(8)
                } else {
                    extractLineNumbers("$title ${cleanText(rawDesc)}")
                }
                out.add(
                    ZtmServiceAlert(
                        id = "gtfs_${entity.id}",
                        title = title.ifBlank { cleanText(rawDesc).take(100) },
                        description = desc.ifBlank { title },
                        affectedLines = extractedLines,
                        url = alertUrl
                    )
                )
            }
            return out.take(MAX_ALERTS)
        }

        fun parseRssKomunikaty(xml: String): List<ZtmServiceAlert> {
            val out = ArrayList<ZtmServiceAlert>()
            for (match in RSS_ITEM_REGEX.findAll(xml)) {
                val block = match.groupValues[1]
                val title = cleanText(extractXmlTag(block, "title"))
                if (title.length < 6) continue
                val rawDesc = extractXmlTag(block, "description")
                val desc = cleanHtmlPreservingLinks(rawDesc).ifBlank { title }
                val link = cleanText(extractXmlTag(block, "link"))
                    .takeIf { it.startsWith("http", ignoreCase = true) }
                val pubDate = cleanText(extractXmlTag(block, "pubDate")).take(16)
                val lines = extractLineNumbers("$title ${cleanText(rawDesc)}")
                out.add(
                    ZtmServiceAlert(
                        id = "rss_${(link ?: title).hashCode()}",
                        title = title,
                        description = desc,
                        affectedLines = lines,
                        publishedLabel = pubDate,
                        url = link
                    )
                )
                if (out.size >= MAX_ALERTS) break
            }
            return out
        }

        fun parseHtmlKomunikaty(html: String): List<ZtmServiceAlert> {
            val out = ArrayList<ZtmServiceAlert>()
            val seen = HashSet<String>()
            for (match in HTML_ARTICLE_LINK_REGEX.findAll(html)) {
                val href = match.groupValues[1].trim()
                val rawTitle = cleanText(match.groupValues[2])
                if (rawTitle.length < 12) continue
                if (rawTitle.equals("komunikaty", ignoreCase = true) ||
                    rawTitle.contains("archiwum", ignoreCase = true) ||
                    rawTitle.contains("wszystkie", ignoreCase = true)
                ) {
                    continue
                }
                val normKey = rawTitle.lowercase()
                if (!seen.add(normKey)) continue
                val fullUrl = if (href.startsWith("http")) href else "https://www.ztm.poznan.pl$href"
                out.add(
                    ZtmServiceAlert(
                        id = "html_${normKey.hashCode()}",
                        title = rawTitle,
                        description = rawTitle,
                        affectedLines = extractLineNumbers(rawTitle),
                        url = fullUrl
                    )
                )
                if (out.size >= MAX_ALERTS) break
            }
            return out
        }

        fun extractLineNumbers(text: String): List<String> {
            if (text.isBlank()) return emptyList()
            val found = LinkedHashSet<String>()
            for (ctxMatch in LINE_CONTEXT_REGEX.findAll(text)) {
                val chunk = ctxMatch.groupValues[1]
                for (tok in SINGLE_LINE_TOKEN_REGEX.findAll(chunk)) {
                    val token = tok.groupValues[1].uppercase()
                    val num = token.removePrefix("T").removePrefix("N").toIntOrNull() ?: continue
                    if (num in 1..999 && num !in 2020..2035) {
                        found.add(token)
                        if (found.size >= 8) return found.toList()
                    }
                }
            }
            return found.toList()
        }

        private fun pickTranslation(translations: List<pl.poznan.pyrtransit.gtfsrt.TranslatedString.Translation>): String {
            if (translations.isEmpty()) return ""
            return translations.firstOrNull { it.language.equals("pl", ignoreCase = true) }?.text
                ?: translations.first().text
        }

        private fun extractXmlTag(block: String, tag: String): String {
            val rx = Regex("<$tag\\b[^>]*>(.*?)</$tag>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val raw = rx.find(block)?.groupValues?.getOrNull(1) ?: return ""
            return raw.replace("<![CDATA[", "").replace("]]>", "")
        }

        /**
         * Очищает HTML-текст объявления ZTM, сохраняя теги `<a href="...">...</a>`
         * (включая экранированные `&lt;a ...&gt;` из RSS) для кликабельного рендера в UI.
         */
        fun cleanHtmlPreservingLinks(raw: String): String {
            if (raw.isBlank()) return ""
            val unescaped = raw
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
            val placeholders = ArrayList<String>()
            val withPlaceholders = HTML_ANCHOR_REGEX.replace(unescaped) { match ->
                val rawHref = (match.groupValues[1].ifEmpty {
                    match.groupValues[2].ifEmpty { match.groupValues[3] }
                }).trim()
                val innerLabel = decodeEntities(HTML_TAG_REGEX.replace(match.groupValues[4], " "))
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val safeUrl = normalizeAlertUrl(rawHref)
                if (safeUrl == null) {
                    innerLabel
                } else {
                    val idx = placeholders.size
                    val label = innerLabel.ifBlank { safeUrl }
                    placeholders.add("<a href=\"$safeUrl\">$label</a>")
                    "__ZTM_LINK_${idx}__"
                }
            }
            val withBreaks = LINE_BREAK_TAG_REGEX.replace(withPlaceholders, "\n")
            val noOtherTags = HTML_TAG_REGEX.replace(withBreaks, " ")
            val decoded = decodeEntities(noOtherTags)
                .replace(Regex("[ \\t\\r]+"), " ")
                .replace(Regex(" *\\n+ *"), "\n")
                .trim()
            var restored = decoded
            placeholders.forEachIndexed { idx, tag ->
                restored = restored.replace("__ZTM_LINK_${idx}__", tag)
            }
            return restored
        }

        /**
         * Разбивает текст объявления на обычные фрагменты и кликабельные ссылки,
         * распознавая как HTML-теги `<a href="...">...</a>`, так и явные `https://...` / `www...` URL.
         */
        fun parseAlertTextSegments(text: String): List<AlertTextSegment> {
            if (text.isEmpty()) return emptyList()
            val segments = ArrayList<AlertTextSegment>()
            var cursor = 0
            for (anchorMatch in HTML_ANCHOR_REGEX.findAll(text)) {
                if (anchorMatch.range.first > cursor) {
                    appendPlainWithUrls(text.substring(cursor, anchorMatch.range.first), segments)
                }
                val rawHref = (anchorMatch.groupValues[1].ifEmpty {
                    anchorMatch.groupValues[2].ifEmpty { anchorMatch.groupValues[3] }
                }).trim()
                val label = decodeEntities(HTML_TAG_REGEX.replace(anchorMatch.groupValues[4], " "))
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val safeUrl = normalizeAlertUrl(rawHref)
                if (safeUrl != null) {
                    segments.add(AlertTextSegment.Link(label = label.ifBlank { safeUrl }, url = safeUrl))
                } else if (label.isNotEmpty()) {
                    segments.add(AlertTextSegment.Plain(label))
                }
                cursor = anchorMatch.range.last + 1
            }
            if (cursor < text.length) {
                appendPlainWithUrls(text.substring(cursor), segments)
            }
            return segments
        }

        private fun appendPlainWithUrls(chunk: String, out: MutableList<AlertTextSegment>) {
            if (chunk.isEmpty()) return
            var cursor = 0
            for (match in PLAIN_URL_REGEX.findAll(chunk)) {
                val rawToken = match.value
                val (cleanToken, trailing) = trimTrailingUrlPunctuation(rawToken)
                val safeUrl = normalizeAlertUrl(cleanToken)
                if (safeUrl == null) continue
                if (match.range.first > cursor) {
                    out.add(AlertTextSegment.Plain(chunk.substring(cursor, match.range.first)))
                }
                out.add(AlertTextSegment.Link(label = cleanToken, url = safeUrl))
                if (trailing.isNotEmpty()) {
                    out.add(AlertTextSegment.Plain(trailing))
                }
                cursor = match.range.last + 1
            }
            if (cursor < chunk.length) {
                out.add(AlertTextSegment.Plain(chunk.substring(cursor)))
            }
        }

        private fun trimTrailingUrlPunctuation(token: String): Pair<String, String> {
            var end = token.length
            while (end > 0) {
                val c = token[end - 1]
                val isSimplePunct = c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
                val isUnmatchedParen = c == ')' && token.substring(0, end).count { it == '(' } < token.substring(0, end).count { it == ')' }
                val isUnmatchedBracket = c == ']' && token.substring(0, end).count { it == '[' } < token.substring(0, end).count { it == ']' }
                if (isSimplePunct || isUnmatchedParen || isUnmatchedBracket) {
                    end--
                } else {
                    break
                }
            }
            return token.substring(0, end) to token.substring(end)
        }

        fun normalizeAlertUrl(rawHref: String): String? {
            val trimmed = rawHref.trim()
            if (trimmed.isEmpty()) return null
            return when {
                trimmed.startsWith("https://", ignoreCase = true) ||
                    trimmed.startsWith("http://", ignoreCase = true) -> trimmed
                trimmed.startsWith("www.", ignoreCase = true) -> "https://$trimmed"
                trimmed.startsWith("/") -> "https://www.ztm.poznan.pl$trimmed"
                else -> null
            }
        }

        private fun cleanText(raw: String): String {
            if (raw.isBlank()) return ""
            val noTags = HTML_TAG_REGEX.replace(raw, " ")
            return decodeEntities(noTags)
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun decodeEntities(text: String): String = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace("&oacute;", "ó")
            .replace("&Oacute;", "Ó")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
