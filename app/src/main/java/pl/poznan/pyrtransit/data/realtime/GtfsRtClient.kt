package pl.poznan.pyrtransit.data.realtime

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.common.ConditionalHttpCache
import pl.poznan.pyrtransit.data.common.Sha256Utils
import pl.poznan.pyrtransit.data.common.awaitResponse
import pl.poznan.pyrtransit.gtfsrt.FeedMessage
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

sealed interface GtfsRtFetchResult {
    data class Updated(val feed: FeedMessage) : GtfsRtFetchResult
    data object NotModified : GtfsRtFetchResult
}

/**
 * Клиент загрузки и бинарного декодирования GTFS-RT (.pb) через Square Wire.
 * Использует выделенный быстрый [OkHttpClient] с короткими таймаутами, коротким keep-alive пулом
 * (защита от «подвисших» CGNAT/мобильных сокетов), поддержкой отмены корутин (`call.cancel()`),
 * условным кэшем (`ETag`/`Last-Modified`), проверкой SHA-256 и GZIP-сжатием.
 */
open class GtfsRtClient(
    baseOkHttpClient: OkHttpClient
) {
    private val rtHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(MAX_IDLE_CONNECTIONS, KEEP_ALIVE_DURATION_SEC, TimeUnit.SECONDS))
        .build()

    private val conditionalCache = ConditionalHttpCache()
    private val bodySha256ByUrl = ConcurrentHashMap<String, ByteArray>()

    /**
     * Сбрасывает простаивающие TCP-сокеты пула (вызывается при смене сети Wi-Fi ↔ LTE/5G),
     * чтобы не ждать таймаута на оборванном соединении старого интерфейса.
     */
    open fun evictIdleConnections() {
        rtHttpClient.connectionPool.evictAll()
    }

    open suspend fun fetchTripUpdatesConditional(
        url: String = AppConfig.ZTM_GTFS_RT_TRIP_UPDATES_URL
    ): GtfsRtFetchResult = fetchFeedConditional(url)

    open suspend fun fetchVehiclePositionsConditional(
        url: String = AppConfig.ZTM_GTFS_RT_VEHICLE_POSITIONS_URL
    ): GtfsRtFetchResult = fetchFeedConditional(url)

    open suspend fun fetchServiceAlertsConditional(
        url: String = AppConfig.ZTM_GTFS_RT_ALERTS_URL
    ): GtfsRtFetchResult = fetchFeedConditional(url)

    suspend fun fetchTripUpdates(
        url: String = AppConfig.ZTM_GTFS_RT_TRIP_UPDATES_URL
    ): FeedMessage = fetchFeedUnconditional(url)

    suspend fun fetchVehiclePositions(
        url: String = AppConfig.ZTM_GTFS_RT_VEHICLE_POSITIONS_URL
    ): FeedMessage = fetchFeedUnconditional(url)

    private suspend fun fetchFeedUnconditional(url: String): FeedMessage {
        conditionalCache.clear()
        bodySha256ByUrl.remove(url)
        return when (val fetchResult = fetchFeedConditional(url)) {
            is GtfsRtFetchResult.Updated -> fetchResult.feed
            GtfsRtFetchResult.NotModified -> throw IOException("Неожиданный ответ 304 без условных заголовков для $url")
        }
    }

    private suspend fun fetchFeedConditional(url: String): GtfsRtFetchResult {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", AppConfig.APP_USER_AGENT)
            .header("Accept", "application/x-protobuf, application/octet-stream")
            .header("Accept-Encoding", "gzip")
        conditionalCache.applyHeaders(url, reqBuilder)

        return rtHttpClient.newCall(reqBuilder.build()).awaitResponse().use { resp ->
            if (resp.code == 304) {
                return@use GtfsRtFetchResult.NotModified
            }
            if (!resp.isSuccessful) {
                throw IOException("GTFS-RT HTTP ${resp.code} для $url")
            }

            conditionalCache.recordHeaders(url, resp)
            val body = resp.body ?: throw IOException("Пустой ответ GTFS-RT от $url")
            val isGzip = resp.header("Content-Encoding").equals("gzip", ignoreCase = true)
            val bytes = if (isGzip) {
                GZIPInputStream(body.byteStream()).use { it.readBytes() }
            } else {
                body.bytes()
            }

            // Пропускаем декодирование Protobuf, если байты фида не изменились
            val digest = Sha256Utils.computeBytesSha256(bytes)
            val prevDigest = bodySha256ByUrl[url]
            if (prevDigest != null && prevDigest.contentEquals(digest)) {
                return@use GtfsRtFetchResult.NotModified
            }
            bodySha256ByUrl[url] = digest

            GtfsRtFetchResult.Updated(FeedMessage.ADAPTER.decode(bytes))
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_SEC = 5L
        const val READ_TIMEOUT_SEC = 8L
        const val WRITE_TIMEOUT_SEC = 5L
        const val CALL_TIMEOUT_SEC = 10L
        const val MAX_IDLE_CONNECTIONS = 4
        const val KEEP_ALIVE_DURATION_SEC = 30L
    }
}
