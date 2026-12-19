package pl.poznan.pyrtransit.data.sales

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.logging.AppLog
import pl.poznan.pyrtransit.data.common.AppJson
import pl.poznan.pyrtransit.data.common.AtomicFiles
import pl.poznan.pyrtransit.data.common.ConditionalTextResult
import pl.poznan.pyrtransit.data.common.HttpUtils
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.SalesPointType
import java.io.File

@Serializable
internal data class SalesPointsCacheEnvelope(
    val schemaVersion: Int = 1,
    val updatedAtEpochMs: Long = 0L,
    val points: List<SalesPoint> = emptyList()
)

/**
 * Офлайн-репозиторий сети продаж билетов и билетоматов ZTM Poznań.
 *
 * 1. Загружает локальную копию из `filesDir/ztm_sales_points.json` при старте (0 мс на UI).
 * 2. Синхронизирует данные раз в 7 дней в фоне (или сразу при отсутствии локальной копии)
 *    из официального REST API `GET .../wp-json/ztm-api/v1/getSalesNetwork`
 *    с автоматическим fallback на `pointsData` со страницы `sprzedaz-biletow` ZTM Poznań.
 * 3. Сохраняет ТОЛЬКО активные точки (`point_active == true` и пустой `point_off_info`)
 *    с валидными координатами через атомарную подмену `.tmp` -> `.json`.
 */
class SalesPointsRepository(
    private val filesDir: File,
    private val okHttpClient: OkHttpClient
) {
    constructor(context: Context, okHttpClient: OkHttpClient) : this(
        filesDir = context.filesDir,
        okHttpClient = okHttpClient
    )

    private val json = AppJson.withDefaults

    private val cacheFile: File get() = File(filesDir, AppConfig.LOCAL_SALES_POINTS_FILENAME)
    private val syncMutex = Mutex()

    private val _salesPoints = MutableStateFlow<List<SalesPoint>>(emptyList())
    val salesPoints: StateFlow<List<SalesPoint>> = _salesPoints.asStateFlow()

    @Volatile
    private var lastUpdatedEpochMs: Long = 0L

    @Volatile
    private var lastAttemptEpochMs: Long = 0L

    init {
        loadFromDiskCache()
    }

    fun getLastUpdatedEpochMs(): Long = lastUpdatedEpochMs

    fun isCacheStale(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (_salesPoints.value.isEmpty() || lastUpdatedEpochMs <= 0L) return true
        return (nowEpochMs - lastUpdatedEpochMs) >= SYNC_INTERVAL_MS
    }

    /**
     * Фоновая синхронизация сети продаж (раз в 7 дней или при отсутствии локального файла).
     * При отсутствии сети или ошибке сохраняет существующий локальный кэш без потерь.
     *
     * @return `true`, если данные успешно обновлены или уже актуальны.
     */
    suspend fun syncIfStale(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val nowMs = System.currentTimeMillis()
            if (!force && !isCacheStale(nowMs)) {
                return@withContext true
            }
            if (!force && lastAttemptEpochMs > 0L && (nowMs - lastAttemptEpochMs) < MIN_RETRY_COOLDOWN_MS) {
                return@withContext _salesPoints.value.isNotEmpty()
            }
            lastAttemptEpochMs = nowMs

            val primaryPoints = suspendRunCatching {
                fetchText(AppConfig.ZTM_SALES_NETWORK_API_URL, accept = "application/json")
                    ?.let { parseSalesNetworkJson(it) }
            }.onFailure { AppLog.w(TAG, "Не удалось загрузить REST API сети продаж ZTM", it) }
                .getOrNull()

            val freshPoints = if (!primaryPoints.isNullOrEmpty()) {
                primaryPoints
            } else {
                suspendRunCatching {
                    fetchText(AppConfig.ZTM_SALES_NETWORK_PAGE_FALLBACK_URL, accept = "text/html")
                        ?.let { extractAndParsePointsDataFromHtml(it) }
                }.onFailure { AppLog.w(TAG, "Не удалось загрузить резервную страницу сети продаж ZTM", it) }
                    .getOrNull()
            }

            if (!freshPoints.isNullOrEmpty()) {
                persistAtomically(freshPoints, nowMs)
                _salesPoints.value = freshPoints
                lastUpdatedEpochMs = nowMs
                true
            } else {
                _salesPoints.value.isNotEmpty()
            }
        }
    }

    internal fun persistAtomically(points: List<SalesPoint>, updatedAtEpochMs: Long) {
        val activeOnly = points.filter { it.isActive && it.offInfo.isBlank() }
        val envelope = SalesPointsCacheEnvelope(
            schemaVersion = 1,
            updatedAtEpochMs = updatedAtEpochMs,
            points = activeOnly
        )
        AtomicFiles.writeTextAtomically(cacheFile, json.encodeToString(envelope))
    }

    fun loadFromDiskCache(): List<SalesPoint> {
        return runCatching {
            if (!cacheFile.exists() || cacheFile.length() <= 2L) return emptyList()
            val raw = cacheFile.readText(Charsets.UTF_8)
            val envelope = json.decodeFromString<SalesPointsCacheEnvelope>(raw)
            val valid = envelope.points.filter {
                it.isActive && it.offInfo.isBlank() && isValidCoordinates(it.lat, it.lon)
            }
            if (valid.isNotEmpty()) {
                _salesPoints.value = valid
                lastUpdatedEpochMs = envelope.updatedAtEpochMs
            }
            valid
        }.getOrDefault(emptyList())
    }

    private fun fetchText(url: String, accept: String): String? =
        when (val result = HttpUtils.fetchLimitedUtf8(okHttpClient, url, accept, MAX_RESPONSE_BYTES)) {
            is ConditionalTextResult.Content -> result.text
            ConditionalTextResult.NotModified,
            is ConditionalTextResult.Failure -> null
        }

    companion object {
        private const val TAG = "SalesPointsRepository"
        const val SYNC_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L
        private const val MIN_RETRY_COOLDOWN_MS = 10L * 60L * 1000L
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

        private val parserJson = AppJson.lenient
        private val POINTS_DATA_REGEX = Regex(
            """var\s+pointsData\s*=\s*(\[.*?]);""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )

        /**
         * Парсит JSON-ответ официального REST API ZTM Poznań (`getSalesNetwork`),
         * а также плоский массив объектов (`pointsData`).
         * Фильтрует только активные точки (`point_active == true` и пустой `point_off_info`)
         * с корректными координатами.
         */
        fun parseSalesNetworkJson(rawJson: String): List<SalesPoint> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return emptyList()
            val root = runCatching { parserJson.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
            val itemsArray: JsonArray = when (root) {
                is JsonArray -> root
                is JsonObject -> (root["data"] as? JsonArray) ?: return emptyList()
                else -> return emptyList()
            }

            val result = ArrayList<SalesPoint>(itemsArray.size)
            val seenIds = HashSet<Int>(itemsArray.size)
            for (el in itemsArray) {
                val obj = el as? JsonObject ?: continue
                val point = parseSinglePointObject(obj) ?: continue
                if (!point.isActive || point.offInfo.isNotBlank()) continue
                if (seenIds.add(point.id)) {
                    result.add(point)
                }
            }
            return result
        }

        /**
         * Извлекает и парсит `var pointsData = [...];` из HTML-страницы сети продаж ZTM Poznań
         * (используется как резервный источник при недоступности WP REST endpoint).
         */
        fun extractAndParsePointsDataFromHtml(html: String): List<SalesPoint> {
            if (html.isBlank()) return emptyList()
            val match = POINTS_DATA_REGEX.find(html) ?: return emptyList()
            return parseSalesNetworkJson(match.groupValues[1])
        }

        /**
         * Безопасный парсер координат формата `"52.39050, 16.91904"` с защитой от пробелов,
         * точек с запятой, нечисловых значений и координат вне допустимого диапазона.
         */
        fun parseLatLon(raw: String?): Pair<Double, Double>? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim()
            val separator = when {
                ',' in cleaned -> ','
                ';' in cleaned -> ';'
                else -> return null
            }
            val parts = cleaned.split(separator)
            if (parts.size != 2) return null
            val lat = parts[0].trim().toDoubleOrNull() ?: return null
            val lon = parts[1].trim().toDoubleOrNull() ?: return null
            if (!isValidCoordinates(lat, lon)) return null
            return lat to lon
        }

        fun isValidCoordinates(lat: Double, lon: Double): Boolean {
            if (!lat.isFinite() || !lon.isFinite()) return false
            if (lat == 0.0 && lon == 0.0) return false
            return lat in -90.0..90.0 && lon in -180.0..180.0
        }

        private fun parseSinglePointObject(obj: JsonObject): SalesPoint? {
            val data = (obj["point_data"] as? JsonObject) ?: obj

            val id = extractInt(obj["id"]) ?: extractInt(data["id"]) ?: return null
            val title = extractJoinedText(obj["title"])
                .ifBlank { extractJoinedText(data["point_name"]) }
                .trim()
            if (title.isBlank()) return null

            val rawLatLon = extractJoinedText(data["point_latlon"])
                .ifBlank { extractJoinedText(data["latlang"]) }
                .ifBlank { extractJoinedText(data["latlon"]) }
            val (lat, lon) = parseLatLon(rawLatLon) ?: return null

            val activeEl = data["point_active"] ?: data["active"]
            val isActive = extractBoolean(activeEl) ?: false

            val offInfo = extractJoinedText(data["point_off_info"])
                .ifBlank { extractJoinedText(data["off_info"]) }
                .trim()

            // Фильтруем сразу неактивные точки или точки с сообщением об отключении
            if (!isActive || offInfo.isNotBlank()) return null

            val type = parsePointType(data["point_type"] ?: data["type"])

            val workdays = extractJoinedText(data["point_workdays"])
                .ifBlank { extractJoinedText(data["workdays"]) }
                .trim()
            val saturday = extractJoinedText(data["point_saturday"])
                .ifBlank { extractJoinedText(data["saturday"]) }
                .trim()
            val sunday = extractJoinedText(data["point_sunday"])
                .ifBlank { extractJoinedText(data["sunday"]) }
                .trim()

            val payment = extractJoinedText(data["point_payment"])
                .ifBlank { extractJoinedText(data["payment"]) }
                .normalizeCommaSeparated()

            val tickets = extractJoinedText(data["point_ticket"])
                .ifBlank { extractJoinedText(data["tickets"]) }
                .normalizeCommaSeparated()

            return SalesPoint(
                id = id,
                title = title,
                lat = lat,
                lon = lon,
                type = type,
                workdays = workdays,
                saturday = saturday,
                sunday = sunday,
                payment = payment,
                tickets = tickets,
                offInfo = offInfo,
                isActive = isActive
            )
        }

        private fun parsePointType(el: JsonElement?): SalesPointType = when (el) {
            is JsonObject -> SalesPointType.fromApiValueOrLabel(
                value = extractJoinedText(el["value"]),
                label = extractJoinedText(el["label"])
            )
            is JsonPrimitive -> SalesPointType.fromApiValueOrLabel(el.content)
            else -> SalesPointType.PS
        }

        private fun extractInt(el: JsonElement?): Int? {
            val prim = el as? JsonPrimitive ?: return null
            return prim.intOrNull ?: prim.content.trim().toIntOrNull()
        }

        private fun extractBoolean(el: JsonElement?): Boolean? {
            val prim = el as? JsonPrimitive ?: return null
            prim.booleanOrNull?.let { return it }
            return when (prim.content.trim().lowercase()) {
                "true", "1", "yes", "tak" -> true
                "false", "0", "no", "nie", "" -> false
                else -> null
            }
        }

        private fun extractJoinedText(el: JsonElement?): String = when (el) {
            null -> ""
            is JsonPrimitive -> if (el.isString || el.content != "null") el.content else ""
            is JsonArray -> el.mapNotNull { item ->
                (item as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            }.joinToString(", ")
            else -> ""
        }

        private fun String.normalizeCommaSeparated(): String {
            if (isBlank()) return ""
            return split(',', '/')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .joinToString(", ")
        }
    }
}
