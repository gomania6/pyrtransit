package pl.poznan.pyrtransit.data.location

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class WalkDistanceSource {
    OFFLINE_GRAPH,
    FALLBACK,
    DIRECT_SHORT,
    LEARNED_SHORTCUT,
    EXACT_STOP
}

data class WalkAccessEstimate(
    val distanceMeters: Int,
    val durationSeconds: Int,
    val source: WalkDistanceSource,
    val straightMeters: Int
)

data class PedestrianRoute(
    val points: List<Pair<Double, Double>>,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val isFromRoadGraph: Boolean
)

/**
 * Единый источник истины для всех расчётов пеших участков в PyrTransit:
 * - используется одновременно в RAPTOR / `RouteResultsViewModel` и в `RouteDetailsViewModel`,
 *   полностью устраняя расхождение между списком маршрутов и экраном деталей;
 * - приоритет 1: офлайн-граф пешеходных дорожек OSM (`pedestrian_graph.bin`, A* < 5 мс);
 * - приоритет 2 (если офлайн-граф ещё не скачан и есть сеть): OSRM Foot API с защитой от крюков;
 * - приоритет 3 (полный офлайн без графа): детерминированная оценка с дорожным коэффициентом 1.25×.
 *
 * Скорость пешехода по умолчанию: ~4.14 км/ч = 69 м/мин = 1.15 м/с (масштабируется `WalkingPace`).
 */
class PedestrianRouter {

    private val graphFileProvider: () -> File?
    private val walkingRouteProvider: OnlineWalkingRouteFetcher?

    @Volatile
    private var loadedGraph: PedestrianGraph? = null

    @Volatile
    private var loadedGraphLastModified: Long = -1L

    private val routeCache = ConcurrentHashMap<String, CachedRawWalk>()
    private val multiWalkCache = ConcurrentHashMap<String, CachedMultiWalk>()

    private data class CachedRawWalk(
        val points: List<Pair<Double, Double>>,
        val distanceMeters: Int,
        val isFromRoadGraph: Boolean
    )

    private class CachedMultiWalk(
        val distances: IntArray,
        val sources: Array<WalkDistanceSource>,
        val straights: IntArray
    )

    constructor(
        context: Context,
        walkingRouteProvider: OnlineWalkingRouteFetcher?
    ) {
        this.graphFileProvider = { File(context.filesDir, AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME) }
        this.walkingRouteProvider = walkingRouteProvider
    }

    /** Конструктор для юнит-тестов без Android Context. */
    constructor(
        inMemoryGraph: PedestrianGraph? = null,
        walkingRouteProvider: OnlineWalkingRouteFetcher? = null
    ) {
        this.graphFileProvider = { null }
        this.walkingRouteProvider = walkingRouteProvider
        this.loadedGraph = inMemoryGraph
        this.loadedGraphLastModified = if (inMemoryGraph != null) Long.MAX_VALUE else -1L
    }

    fun isOfflineGraphLoaded(): Boolean = getOrLoadGraph() != null

    /**
     * Фоновый прогрев офлайн-графа тротуаров и его пространственного индекса рёбер при старте приложения,
     * чтобы первый поиск маршрута отрабатывал за < 50 мс без холодной загрузки с диска.
     */
    fun preloadGraphIfPresent() {
        val g = getOrLoadGraph() ?: return
        g.warmUpEdgeIndex()
    }

    fun reloadGraphIfPresent() {
        loadedGraphLastModified = -1L
        routeCache.clear()
        multiWalkCache.clear()
        getOrLoadGraph()
    }

    private fun getOrLoadGraph(): PedestrianGraph? {
        val file = graphFileProvider() ?: return loadedGraph
        if (!file.exists() || file.length() < 40L) return loadedGraph
        val mod = file.lastModified()
        if (loadedGraph != null && loadedGraphLastModified == mod) {
            return loadedGraph
        }
        synchronized(this) {
            if (loadedGraph != null && loadedGraphLastModified == mod) {
                return loadedGraph
            }
            val parsed = PedestrianGraph.loadFromFile(file)
            if (parsed != null) {
                loadedGraph = parsed
                loadedGraphLastModified = mod
                routeCache.clear()
                multiWalkCache.clear()
            }
            return loadedGraph
        }
    }

    /**
     * Быстрый синхронный расчёт пешего участка (кэш -> офлайн OSM A* -> детерминированная оценка).
     * Подходит для прямого вызова внутри RAPTOR (< 3 мс).
     */
    fun routeFastSync(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        walkingSpeedMps: Double = DEFAULT_WALKING_SPEED_MPS,
        isSameStopPlatformChange: Boolean = false
    ): PedestrianRoute {
        val straight = GeoUtils.haversineMeters(fromLat, fromLon, toLat, toLon)
        if (straight < SHORT_DIRECT_THRESHOLD_METERS) {
            val meters = straight.roundToInt().coerceAtLeast(1)
            return PedestrianRoute(
                points = listOf(fromLat to fromLon, toLat to toLon),
                distanceMeters = meters,
                durationSeconds = walkingTimeSeconds(meters, walkingSpeedMps),
                isFromRoadGraph = true
            )
        }

        val key = cacheKey(fromLat, fromLon, toLat, toLon, isSameStopPlatformChange)
        routeCache[key]?.let { cached ->
            return PedestrianRoute(
                points = cached.points,
                distanceMeters = cached.distanceMeters,
                durationSeconds = walkingTimeSeconds(cached.distanceMeters, walkingSpeedMps),
                isFromRoadGraph = cached.isFromRoadGraph
            )
        }

        val graph = getOrLoadGraph()
        if (graph != null) {
            val graphRoute = graph.routeAStar(fromLat, fromLon, toLat, toLon)
            val saneGraphRoute = graphRoute != null &&
                graphRoute.distanceMeters <= (straight * 3.0 + 350.0) &&
                !isAnomalousShortDetour(straight, graphRoute.distanceMeters)
            if (saneGraphRoute) {
                val entry = CachedRawWalk(
                    points = graphRoute!!.points,
                    distanceMeters = graphRoute.distanceMeters,
                    isFromRoadGraph = true
                )
                putCache(key, entry)
                return PedestrianRoute(
                    points = entry.points,
                    distanceMeters = entry.distanceMeters,
                    durationSeconds = walkingTimeSeconds(entry.distanceMeters, walkingSpeedMps),
                    isFromRoadGraph = true
                )
            }
        }

        val factor = if (isSameStopPlatformChange) 1.0 else FALLBACK_STREET_DETOUR_FACTOR
        val estMeters = (straight * factor).roundToInt().coerceAtLeast(1)
        return PedestrianRoute(
            points = listOf(fromLat to fromLon, toLat to toLon),
            distanceMeters = estMeters,
            durationSeconds = walkingTimeSeconds(estMeters, walkingSpeedMps),
            isFromRoadGraph = false
        )
    }

    /**
     * Вычисляет реальные пары `(distanceMeters, walkSeconds)` сразу до всех остановок [targets]
     * одним проходом по офлайн-графу OSM `PedestrianGraph` (с детерминированным фолбэком для непокрытых узлов).
     */
    fun computeMultiSourceWalks(
        fromLat: Double,
        fromLon: Double,
        targets: List<Pair<Double, Double>>,
        walkingSpeedMps: Double = DEFAULT_WALKING_SPEED_MPS,
        maxStraightMeters: Double = 650.0
    ): List<Pair<Int, Int>> = computeMultiSourceWalkEstimates(
        fromLat = fromLat,
        fromLon = fromLon,
        targets = targets,
        walkingSpeedMps = walkingSpeedMps,
        maxStraightMeters = maxStraightMeters
    ).map { it.distanceMeters to it.durationSeconds }

    /**
     * Вычисляет пешие подходы до всех целевых остановок [targets] с явным указанием источника
     * расстояния ([WalkDistanceSource.OFFLINE_GRAPH], [WalkDistanceSource.DIRECT_SHORT] или
     * [WalkDistanceSource.FALLBACK]).
     *
     * Гарантии согласованности с [routeFastSync]:
     * 1. Лимит графа `maxGraphDist` не обрезается искусственно на 1800 м — согласован с `routeAStar` (до 4000 м)
     *    и учитывает реальную максимальную прямую дистанцию среди [targets].
     * 2. Если ограниченный Дейкстра не успел дойти до отдельных целей (например, из-за лимита узлов),
     *    выполняется точечный дорасчёт `routeAStar`, чтобы `multi-source` и `routeFastSync` давали
     *    одинаковую дистанцию.
     * 3. Если офлайн-граф загружен и часть остановок рассчитана по графу, а для другой остановки путь
     *    в графе отсутствует (разрыв/недоступность), fallback калибруется не ниже фактического
     *    дорожного коэффициента окрестности (минимум [GRAPH_MISSING_FALLBACK_DETOUR_FACTOR]),
     *    чтобы недоступная в графе дальняя остановка никогда не занижала дистанцию относительно
     *    проверенного пути по тротуарам.
     */
    fun computeMultiSourceWalkEstimates(
        fromLat: Double,
        fromLon: Double,
        targets: List<Pair<Double, Double>>,
        walkingSpeedMps: Double = DEFAULT_WALKING_SPEED_MPS,
        maxStraightMeters: Double = 650.0
    ): List<WalkAccessEstimate> {
        if (targets.isEmpty()) return emptyList()
        var actualMaxStraight = 0.0
        val straightsDouble = DoubleArray(targets.size) { idx ->
            val (tLat, tLon) = targets[idx]
            GeoUtils.haversineMeters(fromLat, fromLon, tLat, tLon).also { d ->
                if (d > actualMaxStraight) actualMaxStraight = d
            }
        }
        val effectiveStraightBound = maxOf(maxStraightMeters, actualMaxStraight)
        val cacheKey = buildMultiWalkCacheKey(fromLat, fromLon, targets, effectiveStraightBound)
        val cached = multiWalkCache[cacheKey]?.takeIf { it.distances.size == targets.size } ?: run {
            val graph = getOrLoadGraph()
            val maxGraphDist = (effectiveStraightBound * 2.2 + 250.0)
                .coerceIn(600.0, MAX_MULTI_SOURCE_GRAPH_DIST_METERS)
            val maxExpanded = if (maxGraphDist > 1_800.0) 64_000 else 32_000
            val graphDists = graph?.computeWalkDistancesToTargets(
                fromLat = fromLat,
                fromLon = fromLon,
                targets = targets,
                maxGraphDistMeters = maxGraphDist,
                maxExpandedNodes = maxExpanded
            )

            val resolvedDists = IntArray(targets.size)
            val resolvedSources = Array(targets.size) { WalkDistanceSource.FALLBACK }
            val straightsInt = IntArray(targets.size) { straightsDouble[it].roundToInt().coerceAtLeast(1) }

            val unresolvedIndices = ArrayList<Int>(4)
            for (idx in targets.indices) {
                val straight = straightsDouble[idx]
                if (straight < SHORT_DIRECT_THRESHOLD_METERS) {
                    resolvedDists[idx] = straightsInt[idx]
                    resolvedSources[idx] = WalkDistanceSource.DIRECT_SHORT
                    continue
                }
                val gd = graphDists?.getOrNull(idx) ?: -1
                if (gd > 0 && !isAnomalousShortDetour(straight, gd)) {
                    resolvedDists[idx] = gd
                    resolvedSources[idx] = WalkDistanceSource.OFFLINE_GRAPH
                } else {
                    resolvedDists[idx] = -1
                    if (graph != null && straight <= maxGraphDist) {
                        unresolvedIndices.add(idx)
                    }
                }
            }

            // Точечный дорасчёт через A* для целей, не разрешённых multi-source Дейкстрой
            if (graph != null && unresolvedIndices.isNotEmpty()) {
                val retryOrder = unresolvedIndices
                    .sortedBy { straightsDouble[it] }
                    .take(MAX_ASTAR_FALLBACK_RETRIES)
                for (idx in retryOrder) {
                    val straight = straightsDouble[idx]
                    val (tLat, tLon) = targets[idx]
                    val aStarRoute = graph.routeAStar(
                        fromLat = fromLat,
                        fromLon = fromLon,
                        toLat = tLat,
                        toLon = tLon,
                        maxGraphDistMeters = maxGraphDist,
                        maxExpandedNodes = MAX_ASTAR_FALLBACK_EXPANDED_NODES
                    )
                    val sane = aStarRoute != null &&
                        aStarRoute.distanceMeters <= (straight * 3.0 + 350.0) &&
                        !isAnomalousShortDetour(straight, aStarRoute.distanceMeters)
                    if (sane) {
                        resolvedDists[idx] = aStarRoute!!.distanceMeters
                        resolvedSources[idx] = WalkDistanceSource.OFFLINE_GRAPH
                    }
                }
            }

            // Калибруем коэффициент fallback для целей, не найденных в загруженном графе
            var observedRatioSum = 0.0
            var observedRatioCount = 0
            var maxObservedRatio = 0.0
            if (graph != null) {
                for (idx in targets.indices) {
                    if (resolvedSources[idx] == WalkDistanceSource.OFFLINE_GRAPH && straightsDouble[idx] >= 80.0) {
                        val ratio = resolvedDists[idx] / straightsDouble[idx]
                        if (ratio in 1.0..2.2) {
                            observedRatioSum += ratio
                            observedRatioCount++
                            if (ratio > maxObservedRatio) maxObservedRatio = ratio
                        }
                    }
                }
            }
            val fallbackFactor = if (graph != null && observedRatioCount > 0) {
                val meanObserved = observedRatioSum / observedRatioCount
                maxOf(GRAPH_MISSING_FALLBACK_DETOUR_FACTOR, meanObserved, maxObservedRatio * 0.95)
                    .coerceIn(GRAPH_MISSING_FALLBACK_DETOUR_FACTOR, MAX_CALIBRATED_FALLBACK_DETOUR_FACTOR)
            } else if (graph != null) {
                GRAPH_MISSING_FALLBACK_DETOUR_FACTOR
            } else {
                FALLBACK_STREET_DETOUR_FACTOR
            }

            for (idx in targets.indices) {
                if (resolvedDists[idx] <= 0) {
                    val straight = straightsDouble[idx]
                    resolvedDists[idx] = (straight * fallbackFactor).roundToInt().coerceAtLeast(straightsInt[idx])
                    resolvedSources[idx] = WalkDistanceSource.FALLBACK
                }
            }

            CachedMultiWalk(
                distances = resolvedDists,
                sources = resolvedSources,
                straights = straightsInt
            ).also { computed ->
                if (multiWalkCache.size > 256) multiWalkCache.clear()
                multiWalkCache[cacheKey] = computed
            }
        }

        return List(cached.distances.size) { idx ->
            val distMeters = cached.distances[idx]
            WalkAccessEstimate(
                distanceMeters = distMeters,
                durationSeconds = walkingTimeSeconds(distMeters, walkingSpeedMps),
                source = cached.sources[idx],
                straightMeters = cached.straights[idx]
            )
        }
    }

    private fun buildMultiWalkCacheKey(
        fromLat: Double,
        fromLon: Double,
        targets: List<Pair<Double, Double>>,
        maxStraightMeters: Double
    ): String {
        var targetsHash = 17
        for ((lat, lon) in targets) {
            targetsHash = 31 * targetsHash + Math.round(lat * 100_000.0).toInt()
            targetsHash = 31 * targetsHash + Math.round(lon * 100_000.0).toInt()
        }
        return "${Math.round(fromLat * 100_000.0)}|${Math.round(fromLon * 100_000.0)}|${maxStraightMeters.toInt()}|${targets.size}|$targetsHash"
    }

    /**
     * Полный асинхронный расчёт пешего маршрута с единым кэшированием между списком и деталями.
     * Если офлайн-граф `pedestrian_graph.bin` загружен — работает 100% офлайн за 1–5 мс.
     * Если граф ещё не скачан — аккуратно использует OSRM (с защитой от крюков) и сохраняет
     * результат в общий кэш, чтобы список маршрутов и детали всегда показывали одинаковые минуты.
     */
    suspend fun route(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        walkingSpeedMps: Double = DEFAULT_WALKING_SPEED_MPS,
        allowOnlineFallback: Boolean = true,
        isSameStopPlatformChange: Boolean = false
    ): PedestrianRoute {
        val fast = routeFastSync(
            fromLat = fromLat,
            fromLon = fromLon,
            toLat = toLat,
            toLon = toLon,
            walkingSpeedMps = walkingSpeedMps,
            isSameStopPlatformChange = isSameStopPlatformChange
        )
        if (fast.isFromRoadGraph || !allowOnlineFallback || walkingRouteProvider == null) {
            return fast
        }

        val straight = GeoUtils.haversineMeters(fromLat, fromLon, toLat, toLon)
        if (straight <= OSRM_SKIP_SHORT_METERS) {
            val key = cacheKey(fromLat, fromLon, toLat, toLon, isSameStopPlatformChange)
            putCache(key, CachedRawWalk(fast.points, fast.distanceMeters, isFromRoadGraph = false))
            return fast
        }

        return withContext(Dispatchers.IO) {
            val key = cacheKey(fromLat, fromLon, toLat, toLon, isSameStopPlatformChange)
            routeCache[key]?.let { cached ->
                return@withContext PedestrianRoute(
                    points = cached.points,
                    distanceMeters = cached.distanceMeters,
                    durationSeconds = walkingTimeSeconds(cached.distanceMeters, walkingSpeedMps),
                    isFromRoadGraph = cached.isFromRoadGraph
                )
            }

            val osrm = walkingRouteProvider.getWalkingRoute(fromLat, fromLon, toLat, toLon)
            val osrmDist = osrm.distanceMeters
            val validOsrm = osrmDist != null &&
                osrm.points.size >= 2 &&
                osrmDist <= (straight * 2.5 + 180.0)

            if (validOsrm) {
                val entry = CachedRawWalk(
                    points = osrm.points,
                    distanceMeters = osrmDist!!.coerceAtLeast(1),
                    isFromRoadGraph = true
                )
                putCache(key, entry)
                PedestrianRoute(
                    points = entry.points,
                    distanceMeters = entry.distanceMeters,
                    durationSeconds = walkingTimeSeconds(entry.distanceMeters, walkingSpeedMps),
                    isFromRoadGraph = true
                )
            } else {
                // Не кэшируем временный сбой OSRM навсегда, чтобы при появлении сети маршрут мог построиться
                PedestrianRoute(
                    points = fast.points,
                    distanceMeters = fast.distanceMeters,
                    durationSeconds = walkingTimeSeconds(fast.distanceMeters, walkingSpeedMps),
                    isFromRoadGraph = false
                )
            }
        }
    }

    /**
     * Прокладывает реальную пешеходную полилинию (по дорожкам и зебрам OSM) между двумя точками.
     * Откат на прямую линию выполняется только если дистанция < 15 м или путь в графе не найден.
     */
    suspend fun findPath(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        walkingSpeedMps: Double = DEFAULT_WALKING_SPEED_MPS,
        allowOnlineFallback: Boolean = true
    ): PedestrianRoute = route(
        fromLat = fromLat,
        fromLon = fromLon,
        toLat = toLat,
        toLon = toLon,
        walkingSpeedMps = walkingSpeedMps,
        allowOnlineFallback = allowOnlineFallback,
        isSameStopPlatformChange = false
    )

    private fun putCache(key: String, entry: CachedRawWalk) {
        if (routeCache.size > 1_000) routeCache.clear()
        routeCache[key] = entry
    }

    private fun cacheKey(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
        isSameStopPlatformChange: Boolean = false
    ): String = String.format(Locale.US, "%.5f,%.5f->%.5f,%.5f|%d", lat1, lon1, lat2, lon2, if (isSameStopPlatformChange) 1 else 0)

    companion object {
        /** ~4.14 км/ч = 69 м/мин = 1.15 м/с ([RoutingConfig.WALK_SPEED_MPS]) */
        const val DEFAULT_WALKING_SPEED_MPS = RoutingConfig.WALK_SPEED_MPS
        private const val SHORT_DIRECT_THRESHOLD_METERS = 15.0
        private const val OSRM_SKIP_SHORT_METERS = 15.0
        const val FALLBACK_STREET_DETOUR_FACTOR = 1.25
        private const val GRAPH_MISSING_FALLBACK_DETOUR_FACTOR = 1.40
        private const val MAX_CALIBRATED_FALLBACK_DETOUR_FACTOR = 2.0
        private const val MAX_MULTI_SOURCE_GRAPH_DIST_METERS = 4_000.0
        private const val MAX_ASTAR_FALLBACK_RETRIES = 4
        private const val MAX_ASTAR_FALLBACK_EXPANDED_NODES = 6_000

        /**
         * Защита от «кружных» аномалий пешеходного графа OSM (разорванный тротуар/переход)
         * на коротких дистанциях до 600 м: если граф ведёт дальше `haversine * 2.5 + 350 м`,
         * отбрасываем аномальный крюк и используем оценку `haversine * 1.25`.
         */
        const val SHORT_DETOUR_GUARD_MAX_METERS = 600.0
        const val SHORT_DETOUR_MAX_RATIO = 2.5
        const val SHORT_DETOUR_SLACK_METERS = 350.0

        fun isAnomalousShortDetour(straightMeters: Double, graphMeters: Int): Boolean {
            if (straightMeters <= 0.0 || straightMeters > SHORT_DETOUR_GUARD_MAX_METERS) return false
            val maxReasonable = straightMeters * SHORT_DETOUR_MAX_RATIO + SHORT_DETOUR_SLACK_METERS
            return graphMeters > maxReasonable
        }

        fun walkingTimeSeconds(
            distanceMeters: Int,
            walkingSpeedMps: Double = DEFAULT_WALKING_SPEED_MPS
        ): Int {
            if (distanceMeters <= 0) return 0
            val speed = walkingSpeedMps.coerceAtLeast(0.5)
            return ceil(distanceMeters / speed).toInt().coerceAtLeast(15)
        }
    }
}
