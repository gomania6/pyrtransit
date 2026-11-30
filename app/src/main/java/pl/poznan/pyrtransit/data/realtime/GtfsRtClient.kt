package pl.poznan.pyrtransit.data.realtime

import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.gtfsrt.FeedMessage
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

sealed interface GtfsRtFetchResult {
    data class Updated(val feed: FeedMessage) : GtfsRtFetchResult
    data object NotModified : GtfsRtFetchResult
}

/**
 * Клиент загрузки и бинарного декодирования GTFS-RT (.pb) через Square Wire.
 * Поддерживает условный кэш (`ETag` / `If-None-Match`, `Last-Modified` / `If-Modified-Since`),
 * проверку SHA-256 хэша тела ответа (экономия ЦП: пропуск декодирования Protobuf при неизменных байтах)
 * и GZIP-сжатие.
 */
class GtfsRtClient(
    private val okHttpClient: OkHttpClient
) {
    private val etagByUrl = ConcurrentHashMap<String, String>()
    private val lastModifiedByUrl = ConcurrentHashMap<String, String>()
    private val bodySha256ByUrl = ConcurrentHashMap<String, ByteArray>()

    fun fetchTripUpdatesConditional(
        url: String = AppConfig.ZTM_GTFS_RT_TRIP_UPDATES_URL
    ): GtfsRtFetchResult = fetchFeedConditional(url)

    fun fetchVehiclePositionsConditional(
        url: String = AppConfig.ZTM_GTFS_RT_VEHICLE_POSITIONS_URL
    ): GtfsRtFetchResult = fetchFeedConditional(url)

    fun fetchServiceAlertsConditional(
        url: String = AppConfig.ZTM_GTFS_RT_ALERTS_URL
    ): GtfsRtFetchResult = fetchFeedConditional(url)

    fun fetchTripUpdates(
        url: String = AppConfig.ZTM_GTFS_RT_TRIP_UPDATES_URL
    ): FeedMessage = fetchFeedUnconditional(url)

    fun fetchVehiclePositions(
        url: String = AppConfig.ZTM_GTFS_RT_VEHICLE_POSITIONS_URL
    ): FeedMessage = fetchFeedUnconditional(url)

    private fun fetchFeedUnconditional(url: String): FeedMessage {
        etagByUrl.remove(url)
        lastModifiedByUrl.remove(url)
        bodySha256ByUrl.remove(url)
        return when (val res = fetchFeedConditional(url)) {
            is GtfsRtFetchResult.Updated -> res.feed
            GtfsRtFetchResult.NotModified -> throw IOException("Неожиданный ответ 304 без условных заголовков для $url")
        }
    }

    private fun fetchFeedConditional(url: String): GtfsRtFetchResult {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/x-protobuf, application/octet-stream")
            .header("Accept-Encoding", "gzip")

        etagByUrl[url]?.let { reqBuilder.header("If-None-Match", it) }
        lastModifiedByUrl[url]?.let { reqBuilder.header("If-Modified-Since", it) }

        okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                return GtfsRtFetchResult.NotModified
            }
            if (!response.isSuccessful) {
                throw IOException("GTFS-RT HTTP ${response.code} для $url")
            }

            response.header("ETag")?.takeIf { it.isNotBlank() }?.let { etagByUrl[url] = it }
            response.header("Last-Modified")?.takeIf { it.isNotBlank() }?.let { lastModifiedByUrl[url] = it }

            val body = response.body
                ?: throw IOException("Пустой ответ GTFS-RT от $url")
            val isGzip = response.header("Content-Encoding").equals("gzip", ignoreCase = true)
            val bytes = if (isGzip) {
                GZIPInputStream(body.byteStream()).use { it.readBytes() }
            } else {
                body.bytes()
            }

            // Экономия ЦП: если байты/SHA-256 ответа идентичны предыдущему запросу,
            // пропускаем декодирование Protobuf и пересчёт задержек
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val prevDigest = bodySha256ByUrl[url]
            if (prevDigest != null && prevDigest.contentEquals(digest)) {
                return GtfsRtFetchResult.NotModified
            }
            bodySha256ByUrl[url] = digest

            return GtfsRtFetchResult.Updated(FeedMessage.ADAPTER.decode(bytes))
        }
    }
}
