package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pl.poznan.pyrtransit.core.logging.AppLog
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong

/**
 * Этапы критического пути построения маршрута. Порядок значим только для отчёта.
 */
enum class RouteStage(val label: String) {
    REQUEST_STARTED("Request Started"),
    COORDINATES_RESOLVED("Coordinates Resolved"),
    GRAPH_READY("Graph Ready"),
    RAPTOR_STARTED("RAPTOR Started"),
    RAPTOR_FINISHED("RAPTOR Finished"),
    WALK_RECONCILED("Walk Legs Reconciled (local)"),
    FIRST_ROUTES_EMITTED("First Routes Emitted"),
    UI_FIRST_CONTENT_RENDERED("UI First Content Rendered"),
    FULL_RESULTS_EMITTED("Full Results Emitted"),
    OSRM_REFINEMENT_FINISHED("OSRM Refinement Finished"),
    GTFS_RT_REFRESH_FINISHED("GTFS-RT Refresh Finished")
}

enum class RouteCacheStatus(val label: String) {
    HIT("HIT"),
    MISS("MISS"),
    STALE_REFRESH("STALE-REFRESH")
}

@Immutable
data class RouteTimelineSnapshot(
    val requestId: Long,
    val querySummary: String,
    val totalMs: Long,
    val prepMs: Long,
    val pass1Ms: Long,
    val fullMs: Long,
    val postMs: Long,
    val osrmMs: Long?,
    val gtfsRtMs: Long?,
    val cacheStatus: RouteCacheStatus,
    val activeFiltersCount: Int,
    val routesCount: Int,
    val fullReport: String,
    val diagnostics: RouteSearchDiagnostics? = null
)

/**
 * Monotonic-профилировщик одного поискового запроса. Все метки — смещение от `Request Started`
 * по [clockNs] (по умолчанию `System.nanoTime()` — тот же монотонный источник, что и
 * `SystemClock.elapsedRealtimeNanos()`, но доступный в JVM unit-тестах).
 *
 * Ключевые метрики:
 *  - Time to First Routes = FIRST_ROUTES_EMITTED - REQUEST_STARTED (эмит в StateFlow);
 *  - Time to First Render = UI_FIRST_CONTENT_RENDERED - REQUEST_STARTED (кадр Compose с карточками).
 * Это РАЗНЫЕ метрики и не равны `searchDurationMs` движка (тот измеряет лишь один проход RAPTOR).
 */
class RouteTimeline(
    val requestId: Long,
    private val clockNs: () -> Long = System::nanoTime
) {
    private val marks = ConcurrentHashMap<RouteStage, Long>()

    @Volatile
    private var querySummary: String = ""

    @Volatile
    private var cacheStatus: RouteCacheStatus = RouteCacheStatus.MISS

    @Volatile
    private var activeFiltersCount: Int = 0

    @Volatile
    private var routesCount: Int = 0

    @Volatile
    private var prepDurationMs: Long? = null

    @Volatile
    private var pass1DurationMs: Long? = null

    @Volatile
    private var fullDurationMs: Long? = null

    @Volatile
    private var postDurationMs: Long? = null

    @Volatile
    private var osrmDurationMs: Long? = null

    @Volatile
    private var gtfsRtDurationMs: Long? = null

    @Volatile
    private var searchDiagnostics: RouteSearchDiagnostics? = null

    init {
        marks[RouteStage.REQUEST_STARTED] = clockNs()
    }

    fun setMetadata(
        querySummary: String,
        cacheStatus: RouteCacheStatus,
        activeFiltersCount: Int
    ) {
        this.querySummary = querySummary
        this.cacheStatus = cacheStatus
        this.activeFiltersCount = activeFiltersCount
    }

    fun recordPrepDurationMs(ms: Long) {
        prepDurationMs = ms.coerceAtLeast(0L)
    }

    fun recordPass1DurationMs(ms: Long) {
        pass1DurationMs = ms.coerceAtLeast(0L)
    }

    fun recordFullDurationMs(ms: Long) {
        fullDurationMs = ms.coerceAtLeast(0L)
    }

    fun recordPostDurationMs(ms: Long) {
        postDurationMs = ms.coerceAtLeast(0L)
    }

    fun recordOsrmDurationMs(ms: Long) {
        osrmDurationMs = ms.coerceAtLeast(0L)
    }

    fun recordGtfsRtDurationMs(ms: Long) {
        gtfsRtDurationMs = ms.coerceAtLeast(0L)
    }

    fun recordRoutesCount(count: Int) {
        routesCount = count.coerceAtLeast(0)
    }

    fun setSearchDiagnostics(diagnostics: RouteSearchDiagnostics?) {
        searchDiagnostics = diagnostics
    }

    /** Фиксирует этап один раз (повторные вызовы не перезаписывают первую метку). */
    fun mark(stage: RouteStage, detail: String = "") {
        val now = clockNs()
        if (marks.putIfAbsent(stage, now) == null) {
            val ms = (now - marks.getValue(RouteStage.REQUEST_STARTED)) / 1_000_000.0
            emit("#$requestId +%.1f ms  %s %s".format(Locale.US, ms, stage.label, detail).trimEnd())
        }
    }

    /** Смещение этапа от старта запроса в мс или `null`, если этап не наступал. */
    fun offsetMs(stage: RouteStage): Double? {
        val t = marks[stage] ?: return null
        return (t - marks.getValue(RouteStage.REQUEST_STARTED)) / 1_000_000.0
    }

    val timeToFirstRoutesMs: Double? get() = offsetMs(RouteStage.FIRST_ROUTES_EMITTED)
    val timeToFirstRenderMs: Double? get() = offsetMs(RouteStage.UI_FIRST_CONTENT_RENDERED)

    fun snapshot(): RouteTimelineSnapshot {
        val total = (timeToFirstRenderMs ?: timeToFirstRoutesMs ?: offsetMs(RouteStage.FULL_RESULTS_EMITTED) ?: 0.0)
            .roundToLong()
            .coerceAtLeast(0L)
        val prep = prepDurationMs
            ?: (offsetMs(RouteStage.RAPTOR_STARTED) ?: offsetMs(RouteStage.COORDINATES_RESOLVED) ?: offsetMs(RouteStage.GRAPH_READY) ?: 0.0)
                .roundToLong()
                .coerceAtLeast(0L)
        val pass1 = pass1DurationMs ?: run {
            val s = offsetMs(RouteStage.RAPTOR_STARTED)
            val e = offsetMs(RouteStage.RAPTOR_FINISHED)
            if (s != null && e != null) (e - s).roundToLong().coerceAtLeast(0L) else 0L
        }
        val full = fullDurationMs ?: 0L
        val post = postDurationMs ?: run {
            val s = offsetMs(RouteStage.RAPTOR_FINISHED)
            val e = offsetMs(RouteStage.WALK_RECONCILED)
            if (s != null && e != null) (e - s).roundToLong().coerceAtLeast(0L) else 0L
        }
        val osrm = osrmDurationMs ?: offsetMs(RouteStage.OSRM_REFINEMENT_FINISHED)?.roundToLong()
        val gtfsRt = gtfsRtDurationMs ?: offsetMs(RouteStage.GTFS_RT_REFRESH_FINISHED)?.roundToLong()

        val diag = searchDiagnostics
        val detailedReport = buildString {
            appendLine("PyrTransit RouteTimeline #$requestId")
            if (querySummary.isNotBlank()) appendLine("Query: $querySummary")
            appendLine("Cache: ${cacheStatus.label} | Filters: $activeFiltersCount | Routes: $routesCount")
            appendLine("Total (to first render/emit): $total ms")
            appendLine("Prep (Coords/Walk): $prep ms | RAPTOR Pass 1: $pass1 ms | Full: $full ms | Post: $post ms")
            appendLine("OSRM: ${osrm?.let { "$it ms" } ?: "—"} | GTFS-RT: ${gtfsRt?.let { "$it ms" } ?: "—"}")
            appendLine("--- Stages ---")
            appendLine(report())
            if (diag != null) {
                append(diag.formatFullSection())
            }
        }

        return RouteTimelineSnapshot(
            requestId = requestId,
            querySummary = querySummary,
            totalMs = total,
            prepMs = prep,
            pass1Ms = pass1,
            fullMs = full,
            postMs = post,
            osrmMs = osrm,
            gtfsRtMs = gtfsRt,
            cacheStatus = cacheStatus,
            activeFiltersCount = activeFiltersCount,
            routesCount = routesCount,
            fullReport = detailedReport,
            diagnostics = diag
        )
    }

    fun publishToHistory(): RouteTimelineSnapshot {
        val snap = snapshot()
        recordSnapshot(snap)
        return snap
    }

    fun report(): String = RouteStage.entries.mapNotNull { stage ->
        offsetMs(stage)?.let { "%-34s +%8.1f ms".format(Locale.US, stage.label, it) }
    }.joinToString("\n")

    companion object {
        const val TAG = "RouteTimeline"
        const val MAX_HISTORY_SIZE = 5

        /** Последний завершённый/текущий таймлайн (для диагностики и UI-метки рендера). */
        val latest = AtomicReference<RouteTimeline?>(null)

        private val _recentHistory = MutableStateFlow<List<RouteTimelineSnapshot>>(emptyList())
        val recentHistory: StateFlow<List<RouteTimelineSnapshot>> = _recentHistory.asStateFlow()

        /** Приёмник строк лога; в unit-тестах переопределяется. */
        @Volatile
        var sink: (String) -> Unit = { line -> AppLog.i(TAG, line) }

        private fun emit(line: String) = sink(line)

        fun recordSnapshot(snapshot: RouteTimelineSnapshot) {
            synchronized(this) {
                val current = _recentHistory.value
                val updated = ArrayList<RouteTimelineSnapshot>(MAX_HISTORY_SIZE)
                updated.add(snapshot)
                for (item in current) {
                    if (item.requestId != snapshot.requestId && updated.size < MAX_HISTORY_SIZE) {
                        updated.add(item)
                    }
                }
                _recentHistory.value = updated
            }
        }

        fun clearHistory() {
            synchronized(this) {
                _recentHistory.value = emptyList()
            }
        }
    }
}
