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
    private val walkingRouteProvider: WalkingRouteProvider?

    @Volatile
    private var loadedGraph: PedestrianGraph? = null

    @Volatile
    private var loadedGraphLastModified: Long = -1L

    private val routeCache = ConcurrentHashMap<String, CachedRawWalk>()
    private val multiWalkCache = ConcurrentHashMap<String, IntArray>()

    private data class CachedRawWalk(
        val points: List<Pair<Double, Double>>,
        val distanceMeters: Int,
        val isFromRoadGraph: Boolean
    )

    constructor(
        context: Context,
        walkingRouteProvider: WalkingRouteProvider
    ) {
        this.graphFileProvider = { File(context.filesDir, AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME) }
        this.walkingRouteProvider = walkingRouteProvider
    }

    /** Конструктор для юнит-тестов без Android Context. */
    constructor(
        inMemoryGraph: PedestrianGraph? = null,
        walkingRouteProvider: WalkingRouteProvider? = null
    ) {
        this.graphFileProvider = { null }
        this.walkingRouteProvider = walkingRouteProvider
        this.loadedGraph = inMemoryGraph
        this.loadedGraphLastModified = if (inMemoryGraph != null) Long.MAX_VALUE else -1L
    }

    fun isOfflineGraphLoaded(): Boolean = getOrLoadGraph() != null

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
    ): List<Pair<Int, Int>> {
        if (targets.isEmpty()) return emptyList()
        val cacheKey = buildMultiWalkCacheKey(fromLat, fromLon, targets, maxStraightMeters)
        val rawDists = multiWalkCache[cacheKey]?.takeIf { it.size == targets.size } ?: run {
            val graph = getOrLoadGraph()
            val maxGraphDist = (maxStraightMeters * 1.8 + 150.0).coerceIn(450.0, 1_800.0)
            val graphDists = graph?.computeWalkDistancesToTargets(
                fromLat = fromLat,
                fromLon = fromLon,
                targets = targets,
                maxGraphDistMeters = maxGraphDist
            )
            IntArray(targets.size) { idx ->
                val (tLat, tLon) = targets[idx]
                val straight = GeoUtils.haversineMeters(fromLat, fromLon, tLat, tLon)
                val gd = graphDists?.getOrNull(idx) ?: -1
                if (gd > 0 && !isAnomalousShortDetour(straight, gd)) {
                    gd
                } else {
                    if (straight < SHORT_DIRECT_THRESHOLD_METERS) {
                        straight.roundToInt().coerceAtLeast(1)
                    } else {
                        (straight * FALLBACK_STREET_DETOUR_FACTOR).roundToInt().coerceAtLeast(1)
                    }
                }
            }.also { computed ->
                if (multiWalkCache.size > 256) multiWalkCache.clear()
                multiWalkCache[cacheKey] = computed
            }
        }
        return List(rawDists.size) { idx ->
            val distMeters = rawDists[idx]
            distMeters to walkingTimeSeconds(distMeters, walkingSpeedMps)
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
        private const val FALLBACK_STREET_DETOUR_FACTOR = 1.25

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
