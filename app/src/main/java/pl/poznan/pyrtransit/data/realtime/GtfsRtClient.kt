package pl.poznan.pyrtransit.data.realtime

import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.gtfsrt.FeedMessage
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

sealed interface GtfsRtFetchResult {
    data class Updated(val feed: FeedMessage) : GtfsRtFetchResult
    data object NotModified : GtfsRtFetchResult
}

/**
 * Клиент загрузки и бинарного декодирования GTFS-RT (.pb) через Square Wire.
 * Поддерживает условный кэш (`ETag` / `If-None-Match`, `Last-Modified` / `If-Modified-Since`),
 * пропуск повторного декодирования Protobuf при `304 Not Modified` и GZIP-сжатие.
 */
class GtfsRtClient(
    private val okHttpClient: OkHttpClient
) {
    private val etagByUrl = ConcurrentHashMap<String, String>()
    private val lastModifiedByUrl = ConcurrentHashMap<String, String>()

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
            return GtfsRtFetchResult.Updated(FeedMessage.ADAPTER.decode(bytes))
        }
    }
}
