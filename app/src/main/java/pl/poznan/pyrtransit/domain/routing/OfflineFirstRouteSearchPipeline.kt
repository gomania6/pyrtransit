package pl.poznan.pyrtransit.domain.routing

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import java.time.LocalDate

enum class RouteEmissionStage {
    /** Мгновенная выдача из сессионного In-Memory LRU-кэша (0 мс, Fresh TTL < 2 мин). */
    CACHE_FRESH,
    /** Мгновенная выдача устаревшего кэша (Stale-While-Revalidate): карточки видны сразу, пересчёт в фоне. */
    CACHE_STALE_REVALIDATING,
    /** Этап 0 Offline-First: мгновенный расчёт RAPTOR + локальный пеший подход (0 мс сети). */
    OFFLINE_STAGE0,
    /** Этап 1: плавное фоновое уточнение пеших участков по OSRM без спиннера. */
    OSRM_REFINED
}

data class RouteSearchEmission(
    val journeys: List<TransitJourney>,
    val stage: RouteEmissionStage,
    val isRevalidating: Boolean,
    val searchDurationMs: Long,
    val fromCache: Boolean,
    val noMoreEarlier: Boolean = false,
    val noMoreLater: Boolean = false
)

/**
 * Неблокирующий Offline-First пайплайн поиска маршрутов (Clean Architecture / Domain UseCase):
 *
 * 1. **Сессионный In-Memory LRU-кэш (`RaptorRouteCache.lookupSession`)**:
 *    - `< 2 мин` (Fresh) -> мгновенный emit (0 мс) без запуска RAPTOR и OSRM;
 *    - `>= 2 мин` (Stale-While-Revalidate) -> мгновенный emit кэшированных карточек без очистки UI
 *      и параллельный фоновый пересчёт актуальных рейсов.
 * 2. **Прямая передача известных координат**:
 *    - если `origin`/`destination` уже имеют локальные координаты (плитка, история, остановка),
 *      сетевой геокодер полностью пропускается;
 *    - для некэшированного текста действует жёсткий таймаут `1500 мс`.
 * 3. **Неблокирующий GTFS-RT**:
 *    - первый расчёт немедленно использует уже имеющиеся в памяти задержки / офлайн-график;
 *    - свежее обновление `trip_updates.pb` запускается асинхронно в фоне.
 * 4. **Двухэтапный расчёт пеших подходов**:
 *    - Этап 0 (0 мс сети): `PedestrianRouter.routeFastSync` (кэш -> офлайн OSM A* -> `haversine * 1.25`) + мгновенный emit;
 *    - Этап 1 (`async`, таймаут `2000 мс`): фоновое уточнение через OSRM и плавное обновление списка без спиннера.
 */
class OfflineFirstRouteSearchPipeline(
    private val routeCache: RaptorRouteCache,
    private val pedestrianRouter: PedestrianRouter,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val osrmTimeoutMs: Long = DEFAULT_OSRM_TIMEOUT_MS,
    private val geocoderTimeoutMs: Long = DEFAULT_GEOCODER_TIMEOUT_MS
) {
    fun execute(
        request: RouteSearchRequest,
        originLat: Double,
        originLon: Double,
        targetDate: LocalDate,
        queryTimeSec: Int,
        referenceNowSec: Int,
        tripSettings: TripSettings,
        gtfsGraphVersionHash: Long,
        realtimeFeedTimestampMs: Long = 0L,
        forceRefresh: Boolean = false,
        geocodeMissingCoords: (suspend (queryText: String) -> Pair<Double, Double>?)? = null,
        triggerRealtimeRefreshAsync: (suspend () -> Unit)? = null,
        computeStage0Journeys: suspend (resolvedOriginLat: Double, resolvedOriginLon: Double, resolvedTargetLat: Double, resolvedTargetLon: Double) -> List<TransitJourney>
    ): Flow<RouteSearchEmission> = channelFlow {
        val nowMs = clockEpochMs()
        val isNowMode = request.plannedTime.isNow
        val cacheKey = if (gtfsGraphVersionHash != 0L) {
            RouteCacheKey.from(
                request = request,
                originLat = originLat,
                originLon = originLon,
                targetDate = targetDate,
                queryTimeSec = queryTimeSec,
                tripSettings = tripSettings,
                gtfsGraphVersionHash = gtfsGraphVersionHash
            )
        } else {
            null
        }

        // 1. Проверка сессионного In-Memory LRU-кэша (0 мс)
        val lookup = cacheKey?.let { key ->
            routeCache.lookupSession(
                key = key,
                nowEpochMs = nowMs,
                isNowMode = isNowMode,
                forceRefresh = forceRefresh
            )
        } ?: SessionCacheLookup.Miss

        when (lookup) {
            is SessionCacheLookup.Fresh -> {
                if (lookup.results.journeys.isNotEmpty()) {
                    send(
                        RouteSearchEmission(
                            journeys = lookup.results.journeys,
                            stage = RouteEmissionStage.CACHE_FRESH,
                            isRevalidating = false,
                            searchDurationMs = lookup.results.searchDurationMs,
                            fromCache = true,
                            noMoreEarlier = lookup.results.noMoreEarlier,
                            noMoreLater = lookup.results.noMoreLater
                        )
                    )
                    return@channelFlow
                }
            }
            is SessionCacheLookup.Stale -> {
                if (lookup.results.journeys.isNotEmpty()) {
                    // Stale-While-Revalidate: мгновенно показываем кэшированные карточки без спиннера
                    send(
                        RouteSearchEmission(
                            journeys = lookup.results.journeys,
                            stage = RouteEmissionStage.CACHE_STALE_REVALIDATING,
                            isRevalidating = true,
                            searchDurationMs = lookup.results.searchDurationMs,
                            fromCache = true,
                            noMoreEarlier = lookup.results.noMoreEarlier,
                            noMoreLater = lookup.results.noMoreLater
                        )
                    )
                }
            }
            SessionCacheLookup.Miss -> Unit
        }

        // 2. Неблокирующий фоновый запуск GTFS-RT (никогда не задерживает первичный emit)
        if (triggerRealtimeRefreshAsync != null) {
            launch {
                runCatching { triggerRealtimeRefreshAsync() }
            }
        }

        // 3. Прямая передача известных координат (минуя сетевой геокодер);
        // для некэшированного текста — жёсткий таймаут <= 1500 мс.
        var effOriginLat = originLat
        var effOriginLon = originLon
        if (effOriginLat == 0.0 && effOriginLon == 0.0 && request.from != null && geocodeMissingCoords != null) {
            val resolved = withTimeoutOrNull(geocoderTimeoutMs) {
                runCatching { geocodeMissingCoords(request.from.displayName) }.getOrNull()
            }
            if (resolved != null) {
                effOriginLat = resolved.first
                effOriginLon = resolved.second
            }
        }

        var effTargetLat = request.to.latitude
        var effTargetLon = request.to.longitude
        if (effTargetLat == 0.0 && effTargetLon == 0.0 && geocodeMissingCoords != null) {
            val resolved = withTimeoutOrNull(geocoderTimeoutMs) {
                runCatching { geocodeMissingCoords(request.to.displayName) }.getOrNull()
            }
            if (resolved != null) {
                effTargetLat = resolved.first
                effTargetLon = resolved.second
            }
        }

        // 4. Этап 0 (0 мс сети): мгновенный RAPTOR + локальный расчёт пеших подходов
        val rawStage0 = computeStage0Journeys(effOriginLat, effOriginLon, effTargetLat, effTargetLon)
        val stage0 = reconcileWalkLegs(
            journeys = rawStage0,
            pedestrianRouter = pedestrianRouter,
            settings = tripSettings,
            referenceTimeSec = queryTimeSec,
            allowOnlineFallback = false,
            computeDispatcher = computeDispatcher
        )
        val durationMs = stage0.firstOrNull()?.searchDurationMs ?: 0L

        if (stage0.isNotEmpty() && cacheKey != null) {
            val cachedEntry = CachedRouteResults(
                request = request,
                tripSettings = tripSettings,
                journeys = stage0,
                searchDurationMs = durationMs,
                referenceNowSec = referenceNowSec,
                loadedDayOffset = 0,
                maxDayOffset = 2,
                noMoreEarlier = false,
                noMoreLater = false,
                originLat = effOriginLat,
                originLon = effOriginLon,
                gtfsGraphVersionHash = gtfsGraphVersionHash,
                cachedAtEpochMs = clockEpochMs(),
                realtimeFeedTimestampMs = realtimeFeedTimestampMs,
                containsRealtimeData = isNowMode || realtimeFeedTimestampMs > 0L
            )
            routeCache.put(
                key = cacheKey,
                results = cachedEntry,
                nowEpochMs = cachedEntry.cachedAtEpochMs,
                realtimeFeedTimestampMs = realtimeFeedTimestampMs,
                containsRealtimeData = cachedEntry.containsRealtimeData
            )
        }

        // Немедленный emit Stage 0 в UI (< 150 мс, 0 мс сетевого ожидания)
        send(
            RouteSearchEmission(
                journeys = stage0,
                stage = RouteEmissionStage.OFFLINE_STAGE0,
                isRevalidating = false,
                searchDurationMs = durationMs,
                fromCache = false
            )
        )

        if (stage0.isEmpty()) return@channelFlow

        // 5. Этап 1 (фоново, таймаут 2000 мс): неблокирующее уточнение пеших подходов через OSRM
        if (!needsOnlineWalkRefinement(stage0, pedestrianRouter, tripSettings)) {
            return@channelFlow
        }

        val refined = withTimeoutOrNull(osrmTimeoutMs) {
            runCatching {
                reconcileWalkLegs(
                    journeys = stage0,
                    pedestrianRouter = pedestrianRouter,
                    settings = tripSettings,
                    referenceTimeSec = queryTimeSec,
                    allowOnlineFallback = true,
                    computeDispatcher = computeDispatcher
                )
            }.getOrNull()
        } ?: return@channelFlow

        if (refined != stage0) {
            if (cacheKey != null) {
                val updatedEntry = CachedRouteResults(
                    request = request,
                    tripSettings = tripSettings,
                    journeys = refined,
                    searchDurationMs = durationMs,
                    referenceNowSec = referenceNowSec,
                    loadedDayOffset = 0,
                    maxDayOffset = 2,
                    noMoreEarlier = false,
                    noMoreLater = false,
                    originLat = effOriginLat,
                    originLon = effOriginLon,
                    gtfsGraphVersionHash = gtfsGraphVersionHash,
                    cachedAtEpochMs = clockEpochMs(),
                    realtimeFeedTimestampMs = realtimeFeedTimestampMs,
                    containsRealtimeData = isNowMode || realtimeFeedTimestampMs > 0L
                )
                routeCache.put(
                    key = cacheKey,
                    results = updatedEntry,
                    nowEpochMs = updatedEntry.cachedAtEpochMs,
                    realtimeFeedTimestampMs = realtimeFeedTimestampMs,
                    containsRealtimeData = updatedEntry.containsRealtimeData
                )
            }
            send(
                RouteSearchEmission(
                    journeys = refined,
                    stage = RouteEmissionStage.OSRM_REFINED,
                    isRevalidating = false,
                    searchDurationMs = durationMs,
                    fromCache = false
                )
            )
        }
    }

    companion object {
        const val DEFAULT_OSRM_TIMEOUT_MS: Long = 2_000L
        const val DEFAULT_GEOCODER_TIMEOUT_MS: Long = 1_500L

        fun hasKnownCoordinates(endpoint: RouteEndpoint?): Boolean =
            endpoint != null && (endpoint.latitude != 0.0 || endpoint.longitude != 0.0)

        fun needsOnlineWalkRefinement(
            journeys: List<TransitJourney>,
            pedestrianRouter: PedestrianRouter,
            settings: TripSettings
        ): Boolean {
            val walkSpeed = settings.walkingPace.speedMps
            return journeys.any { journey ->
                journey.legs.any { leg ->
                    if (leg is JourneyLeg.WalkLeg && leg.distanceMeters > 15) {
                        val sameStopPlatform =
                            RaptorData.normalizeStopName(leg.fromName) == RaptorData.normalizeStopName(leg.toName)
                        !pedestrianRouter.routeFastSync(
                            fromLat = leg.fromLat,
                            fromLon = leg.fromLon,
                            toLat = leg.toLat,
                            toLon = leg.toLon,
                            walkingSpeedMps = walkSpeed,
                            isSameStopPlatformChange = sameStopPlatform
                        ).isFromRoadGraph
                    } else {
                        false
                    }
                }
            }
        }

        suspend fun reconcileWalkLegs(
            journeys: List<TransitJourney>,
            pedestrianRouter: PedestrianRouter,
            settings: TripSettings,
            referenceTimeSec: Int,
            allowOnlineFallback: Boolean = false,
            computeDispatcher: CoroutineDispatcher = Dispatchers.Default
        ): List<TransitJourney> {
            if (journeys.isEmpty()) return journeys
            val walkSpeed = settings.walkingPace.speedMps

            val uniqueWalks = LinkedHashMap<String, JourneyLeg.WalkLeg>()
            for (j in journeys) {
                for (leg in j.legs) {
                    if (leg is JourneyLeg.WalkLeg && leg.distanceMeters > 0) {
                        val key = walkPairKey(leg)
                        if (key !in uniqueWalks) uniqueWalks[key] = leg
                    }
                }
            }
            if (uniqueWalks.isEmpty()) return journeys

            val resolvedByKey = if (!allowOnlineFallback) {
                withContext(computeDispatcher) {
                    uniqueWalks.mapValues { (_, leg) ->
                        val sameStopPlatform =
                            RaptorData.normalizeStopName(leg.fromName) == RaptorData.normalizeStopName(leg.toName)
                        pedestrianRouter.routeFastSync(
                            fromLat = leg.fromLat,
                            fromLon = leg.fromLon,
                            toLat = leg.toLat,
                            toLon = leg.toLon,
                            walkingSpeedMps = walkSpeed,
                            isSameStopPlatformChange = sameStopPlatform
                        )
                    }
                }
            } else {
                coroutineScope {
                    uniqueWalks.entries.map { (key, leg) ->
                        async {
                            val sameStopPlatform =
                                RaptorData.normalizeStopName(leg.fromName) == RaptorData.normalizeStopName(leg.toName)
                            val routed = pedestrianRouter.route(
                                fromLat = leg.fromLat,
                                fromLon = leg.fromLon,
                                toLat = leg.toLat,
                                toLon = leg.toLon,
                                walkingSpeedMps = walkSpeed,
                                allowOnlineFallback = true,
                                isSameStopPlatformChange = sameStopPlatform
                            )
                            key to routed
                        }
                    }.awaitAll().toMap()
                }
            }

            return journeys.map { journey ->
                val updatedLegs = journey.legs.mapIndexed { idx, leg ->
                    if (leg is JourneyLeg.WalkLeg && leg.distanceMeters > 0) {
                        val routed = resolvedByKey[walkPairKey(leg)] ?: return@mapIndexed leg
                        val nextTransit = journey.legs.getOrNull(idx + 1) as? JourneyLeg.TransitLeg
                        val prevTransit = journey.legs.getOrNull(idx - 1) as? JourneyLeg.TransitLeg
                        val dur = routed.durationSeconds
                        when {
                            idx == 0 && nextTransit != null -> leg.copy(
                                distanceMeters = routed.distanceMeters,
                                startTimeSec = nextTransit.startTimeSec - dur,
                                endTimeSec = nextTransit.startTimeSec,
                                polyline = routed.points
                            )
                            prevTransit != null && nextTransit != null -> {
                                val clampedEnd = minOf(prevTransit.endTimeSec + dur, nextTransit.startTimeSec)
                                    .coerceAtLeast(prevTransit.endTimeSec)
                                leg.copy(
                                    distanceMeters = routed.distanceMeters,
                                    startTimeSec = prevTransit.endTimeSec,
                                    endTimeSec = clampedEnd,
                                    polyline = routed.points
                                )
                            }
                            prevTransit != null -> leg.copy(
                                distanceMeters = routed.distanceMeters,
                                startTimeSec = prevTransit.endTimeSec,
                                endTimeSec = prevTransit.endTimeSec + dur,
                                polyline = routed.points
                            )
                            nextTransit != null -> {
                                val prevEnd = journey.legs.getOrNull(idx - 1)?.endTimeSec ?: leg.startTimeSec
                                val start = (nextTransit.startTimeSec - dur).coerceAtLeast(prevEnd)
                                leg.copy(
                                    distanceMeters = routed.distanceMeters,
                                    startTimeSec = start,
                                    endTimeSec = nextTransit.startTimeSec.coerceAtLeast(start),
                                    polyline = routed.points
                                )
                            }
                            else -> leg.copy(
                                distanceMeters = routed.distanceMeters,
                                endTimeSec = leg.startTimeSec + dur,
                                polyline = routed.points
                            )
                        }
                    } else {
                        leg
                    }
                }

                val firstWalk = updatedLegs.firstOrNull() as? JourneyLeg.WalkLeg
                val firstTransit = updatedLegs.filterIsInstance<JourneyLeg.TransitLeg>().firstOrNull()
                val updatedCatchability = if (firstWalk != null && firstTransit != null) {
                    val secondsUntilDep = (firstTransit.startTimeSec - referenceTimeSec).coerceAtLeast(0)
                    val margin = secondsUntilDep - firstWalk.durationSec
                    val status = when {
                        margin >= 120 -> CatchabilityStatus.COMFORTABLE
                        margin >= 0 -> CatchabilityStatus.HURRY
                        else -> CatchabilityStatus.TOO_TIGHT
                    }
                    CatchabilityInfo(
                        walkDistanceMeters = firstWalk.distanceMeters,
                        walkTimeSeconds = firstWalk.durationSec,
                        secondsUntilDeparture = secondsUntilDep,
                        marginSeconds = margin,
                        status = status
                    )
                } else {
                    journey.catchability
                }

                journey.copy(
                    legs = updatedLegs,
                    departureTimeSec = updatedLegs.firstOrNull()?.startTimeSec ?: journey.departureTimeSec,
                    arrivalTimeSec = updatedLegs.lastOrNull()?.endTimeSec ?: journey.arrivalTimeSec,
                    catchability = updatedCatchability
                )
            }
        }

        private fun walkPairKey(leg: JourneyLeg.WalkLeg): String =
            "${leg.fromLat},${leg.fromLon}->${leg.toLat},${leg.toLon}|${leg.fromName == leg.toName}"
    }
}
