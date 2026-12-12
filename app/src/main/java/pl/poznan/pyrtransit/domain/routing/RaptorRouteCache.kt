package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.ServiceCalendarResolver
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.model.WalkingPace
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Ключ кэша результатов Range-RAPTOR.
 * Включает origin, destination, via, дату и время запроса, выбранный пеший лимит (`5/10/15 мин`),
 * все активные пользовательские ограничения и версию/хэш офлайн-графа GTFS.
 */
data class RouteCacheKey(
    val originId: String,
    val destinationId: String,
    val viaId: String?,
    val viaPauseSec: Int,
    val serviceDateYyyymmdd: Int,
    val timeMode: TimeQueryMode,
    val queryTimeBucketSec: Int,
    val maxAccessWalkMinutes: Int,
    val maxOriginWalkMeters: Int,
    val walkingPace: WalkingPace,
    val activeConstraintsHash: Int,
    val gtfsGraphVersionHash: Long
) {
    companion object {
        private const val LIVE_TIME_BUCKET_SEC = 60

        fun from(
            request: RouteSearchRequest,
            originLat: Double,
            originLon: Double,
            targetDate: LocalDate,
            queryTimeSec: Int,
            tripSettings: TripSettings,
            gtfsGraphVersionHash: Long
        ): RouteCacheKey {
            val originKey = endpointKey(request.from, fallbackLat = originLat, fallbackLon = originLon)
            val destinationKey = endpointKey(request.to, fallbackLat = request.to.latitude, fallbackLon = request.to.longitude)
            val viaKey = request.via?.let { endpointKey(it, fallbackLat = it.latitude, fallbackLon = it.longitude) }
            val bucketSec = if (request.plannedTime.isNow) {
                (queryTimeSec / LIVE_TIME_BUCKET_SEC) * LIVE_TIME_BUCKET_SEC
            } else {
                queryTimeSec
            }
            return RouteCacheKey(
                originId = originKey,
                destinationId = destinationKey,
                viaId = viaKey,
                viaPauseSec = if (request.via != null) request.viaPauseSec else 0,
                serviceDateYyyymmdd = ServiceCalendarResolver.toYyyymmdd(targetDate),
                timeMode = request.plannedTime.mode,
                queryTimeBucketSec = bucketSec,
                maxAccessWalkMinutes = tripSettings.maxAccessWalkMinutes,
                maxOriginWalkMeters = tripSettings.maxOriginWalkMeters,
                walkingPace = tripSettings.walkingPace,
                activeConstraintsHash = computeConstraintsHash(tripSettings),
                gtfsGraphVersionHash = gtfsGraphVersionHash
            )
        }

        private fun endpointKey(
            endpoint: RouteEndpoint?,
            fallbackLat: Double,
            fallbackLon: Double
        ): String = when (endpoint) {
            null -> "gps:${quantizeCoord(fallbackLat)},${quantizeCoord(fallbackLon)}"
            is RouteEndpoint.Stop -> "stop:${endpoint.group.primaryStopId}"
            is RouteEndpoint.Address -> "addr:${quantizeCoord(endpoint.latitude)},${quantizeCoord(endpoint.longitude)}"
        }

        private fun quantizeCoord(deg: Double): Int = (deg * 2_000.0).roundToInt()

        private fun computeConstraintsHash(s: TripSettings): Int {
            var h = 17
            h = 31 * h + s.routePreference.hashCode()
            h = 31 * h + s.avoidTransfers.hashCode()
            h = 31 * h + s.enabledTransportModes.hashCode()
            h = 31 * h + s.excludeBuses.hashCode()
            h = 31 * h + s.excludedLines.hashCode()
            h = 31 * h + s.preferredLines.hashCode()
            h = 31 * h + s.excludedZones.hashCode()
            h = 31 * h + s.lowFloorOnly.hashCode()
            h = 31 * h + s.minTransferMinutes
            h = 31 * h + s.allowRiskyTransfers.hashCode()
            h = 31 * h + s.isUlgowyTicket.hashCode()
            h = 31 * h + s.considerRushHourTraffic.hashCode()
            h = 31 * h + s.customTransfers.hashCode()
            return h
        }
    }
}

/**
 * Потокобезопасный LRU-кэш маршрутов Range-RAPTOR с полной инвалидацией при обновлении GTFS
 * и коротким TTL + контролем метки времени GTFS-RT, чтобы динамические прогнозы никогда
 * не застревали в кэше как статичные расписания.
 */
class RaptorRouteCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val realtimeTtlMs: Long = DEFAULT_REALTIME_TTL_MS,
    private val staticTtlMs: Long = DEFAULT_STATIC_TTL_MS
) {
    private data class CacheEntry(
        val key: RouteCacheKey,
        val results: CachedRouteResults,
        val cachedAtEpochMs: Long,
        val realtimeFeedTimestampMs: Long,
        val containsRealtimeData: Boolean
    )

    private val entries = LinkedHashMap<RouteCacheKey, CacheEntry>(maxEntries + 2, 0.75f, true)
    private var activeGraphVersionHash: Long? = null

    val size: Int
        @Synchronized
        get() = entries.size

    @Synchronized
    fun get(
        key: RouteCacheKey,
        nowEpochMs: Long = System.currentTimeMillis(),
        currentRealtimeTimestampMs: Long = 0L,
        isLiveQuery: Boolean = false
    ): CachedRouteResults? {
        val prevHash = activeGraphVersionHash
        if (prevHash != null && prevHash != key.gtfsGraphVersionHash) {
            entries.clear()
            activeGraphVersionHash = key.gtfsGraphVersionHash
            return null
        }

        val entry = entries[key] ?: return null
        val ageMs = (nowEpochMs - entry.cachedAtEpochMs).coerceAtLeast(0L)
        if (isLiveQuery || entry.containsRealtimeData) {
            if (currentRealtimeTimestampMs != entry.realtimeFeedTimestampMs || ageMs > realtimeTtlMs) {
                entries.remove(key)
                return null
            }
        } else {
            if (ageMs > staticTtlMs) {
                entries.remove(key)
                return null
            }
        }
        return entry.results
    }

    @Synchronized
    fun put(
        key: RouteCacheKey,
        results: CachedRouteResults,
        nowEpochMs: Long = System.currentTimeMillis(),
        realtimeFeedTimestampMs: Long = 0L,
        containsRealtimeData: Boolean = false
    ) {
        val prevHash = activeGraphVersionHash
        if (prevHash != null && prevHash != key.gtfsGraphVersionHash) {
            entries.clear()
        }
        activeGraphVersionHash = key.gtfsGraphVersionHash
        entries[key] = CacheEntry(
            key = key,
            results = results,
            cachedAtEpochMs = nowEpochMs,
            realtimeFeedTimestampMs = realtimeFeedTimestampMs,
            containsRealtimeData = containsRealtimeData
        )
        while (entries.size > maxEntries) {
            val eldestKey = entries.entries.firstOrNull()?.key ?: break
            entries.remove(eldestKey)
        }
    }

    @Synchronized
    fun invalidateIfGraphVersionChanged(newGraphVersionHash: Long) {
        val prevHash = activeGraphVersionHash
        if (prevHash != null && prevHash != newGraphVersionHash) {
            entries.clear()
        }
        activeGraphVersionHash = newGraphVersionHash
    }

    @Synchronized
    fun invalidateAll() {
        entries.clear()
        activeGraphVersionHash = null
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES: Int = 16
        /** Динамические GTFS-RT прогнозы не кэшируются дольше 30 секунд. */
        const val DEFAULT_REALTIME_TTL_MS: Long = 30_000L
        /** Статические расписания (будущие дни без RT) кэшируются до 5 минут. */
        const val DEFAULT_STATIC_TTL_MS: Long = 5 * 60_000L
    }
}
