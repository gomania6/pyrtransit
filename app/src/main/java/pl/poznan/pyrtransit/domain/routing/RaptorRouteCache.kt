package pl.poznan.pyrtransit.domain.routing

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
        private const val TIME_BUCKET_NOW = -1
        // ~15 м сетка на широте Познани (52.4°N):
        // 1° широты ≈ 111 132 м -> 111 132 / 7400 ≈ 15.0 м
        // 1° долготы ≈ 67 970 м -> 67 970 / 4500 ≈ 15.1 м
        private const val LAT_QUANT_PER_DEG = 7_400.0
        private const val LON_QUANT_PER_DEG = 4_500.0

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
            // В режиме «Сейчас» ключ не зависит от минутного тика часов — свежесть контролируется
            // по возрасту записи (TTL < 2 мин = Fresh, >= 2 мин = Stale-While-Revalidate).
            val bucketSec = if (request.plannedTime.isNow) TIME_BUCKET_NOW else queryTimeSec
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
            null -> "gps:${quantizeLat(fallbackLat)},${quantizeLon(fallbackLon)}"
            is RouteEndpoint.Stop -> "stop:${endpoint.group.primaryStopId}"
            is RouteEndpoint.Address -> "addr:${quantizeLat(endpoint.latitude)},${quantizeLon(endpoint.longitude)}"
        }

        internal fun quantizeLat(lat: Double): Int = (lat * LAT_QUANT_PER_DEG).roundToInt()
        internal fun quantizeLon(lon: Double): Int = (lon * LON_QUANT_PER_DEG).roundToInt()

        private fun computeConstraintsHash(s: TripSettings): Int {
            var h = 17
            h = 31 * h + s.routePreference.hashCode()
            h = 31 * h + s.avoidTransfers.hashCode()
            h = 31 * h + s.enabledTransportModes.hashCode()
            h = 31 * h + s.excludeBuses.hashCode()
            h = 31 * h + s.excludedLines.hashCode()
            h = 31 * h + s.preferredTransport.hashCode()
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
 * Результат обращения к сессионному In-Memory LRU-кэшу маршрутов (Stale-While-Revalidate):
 * - [Fresh] — результат свежий (< 2 мин), отдаётся мгновенно (0 мс) без пересчёта RAPTOR/OSRM;
 * - [Stale] — результат старше TTL или запрошено обновление: показываем карточки мгновенно
 *   без спиннера и параллельно пересчитываем в фоне;
 * - [Miss] — записи в кэше нет (или граф GTFS обновился).
 */
sealed interface SessionCacheLookup {
    data class Fresh(val results: CachedRouteResults, val ageMs: Long) : SessionCacheLookup
    data class Stale(val results: CachedRouteResults, val ageMs: Long) : SessionCacheLookup
    data object Miss : SessionCacheLookup
}

/**
 * Потокобезопасный сессионный LRU-кэш маршрутов Range-RAPTOR в оперативной памяти:
 * - хранит последние [maxEntries] уникальных запросов в рамках открытой сессии приложения;
 * - поддерживает Stale-While-Revalidate ([lookupSession]): < [sessionFreshTtlMs] (2 мин) -> 0 мс hit,
 *   >= [sessionFreshTtlMs] -> мгновенная выдача устаревших карточек с фоновой ревалидацией;
 * - полностью инвалидируется при обновлении бинарной базы GTFS ([gtfsGraphVersionHash]).
 */
class RaptorRouteCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val realtimeTtlMs: Long = DEFAULT_REALTIME_TTL_MS,
    private val staticTtlMs: Long = DEFAULT_STATIC_TTL_MS,
    private val sessionFreshTtlMs: Long = DEFAULT_SESSION_FRESH_TTL_MS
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

    /**
     * Сессионный поиск с поддержкой Stale-While-Revalidate (не удаляет запись при протухании TTL,
     * чтобы UI мог мгновенно отрисовать карточки без спиннера и пересчитать их в фоне).
     */
    @Synchronized
    fun lookupSession(
        key: RouteCacheKey,
        nowEpochMs: Long = System.currentTimeMillis(),
        isNowMode: Boolean = true,
        forceRefresh: Boolean = false
    ): SessionCacheLookup {
        val prevHash = activeGraphVersionHash
        if (prevHash != null && prevHash != key.gtfsGraphVersionHash) {
            entries.clear()
            activeGraphVersionHash = key.gtfsGraphVersionHash
            return SessionCacheLookup.Miss
        }

        val entry = entries[key] ?: return SessionCacheLookup.Miss
        val ageMs = (nowEpochMs - entry.cachedAtEpochMs).coerceAtLeast(0L)
        if (forceRefresh) {
            return SessionCacheLookup.Stale(entry.results, ageMs)
        }
        val ttl = if (isNowMode) sessionFreshTtlMs else staticTtlMs
        return if (ageMs < ttl) {
            SessionCacheLookup.Fresh(entry.results, ageMs)
        } else {
            SessionCacheLookup.Stale(entry.results, ageMs)
        }
    }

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

    private val inFlight = HashMap<RouteCacheKey, kotlinx.coroutines.CompletableDeferred<Any?>>()

    /** Число одновременно выполняющихся уникальных вычислений (для диагностики/тестов). */
    val inFlightCount: Int
        @Synchronized
        get() = inFlight.size

    /**
     * Single-flight: одинаковые одновременные запросы ([key]) выполняют [compute] ровно один раз;
     * остальные ждут результат владельца. Если владелец отменён (например, пользователь ушёл с экрана),
     * ожидающий не получает чужую отмену, а сам становится новым владельцем.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T> singleFlight(key: RouteCacheKey, compute: suspend () -> T): T {
        while (true) {
            var owner = false
            val deferred = synchronized(this) {
                inFlight[key] ?: kotlinx.coroutines.CompletableDeferred<Any?>().also {
                    inFlight[key] = it
                    owner = true
                }
            }
            if (owner) {
                try {
                    val result = compute()
                    deferred.complete(result)
                    return result
                } catch (e: Throwable) {
                    deferred.completeExceptionally(e)
                    throw e
                } finally {
                    synchronized(this) { if (inFlight[key] === deferred) inFlight.remove(key) }
                }
            } else {
                try {
                    return deferred.await() as T
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Отменён владелец, а не мы — повторяем попытку (станем владельцем).
                    currentCoroutineContext().ensureActive()
                }
            }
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
        const val DEFAULT_MAX_ENTRIES: Int = 10
        /** Сессионный Fresh-TTL (2 минуты): повторное открытие маршрута отдаётся за 0 мс без пересчёта. */
        const val DEFAULT_SESSION_FRESH_TTL_MS: Long = 2 * 60_000L
        /** Динамические GTFS-RT прогнозы для строгого `get()` не кэшируются дольше 30 секунд. */
        const val DEFAULT_REALTIME_TTL_MS: Long = 30_000L
        /** Статические расписания (будущие дни без RT) кэшируются до 5 минут. */
        const val DEFAULT_STATIC_TTL_MS: Long = 5 * 60_000L
    }
}
