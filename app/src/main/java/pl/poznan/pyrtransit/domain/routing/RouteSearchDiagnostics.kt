package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/**
 * Причина отсечения маршрута на одном из этапов воронки RAPTOR / GeneralizedCostRanker / ViewModel.
 */
enum class DropReason(val code: String) {
    STRICT_DOMINANCE("strict_dominance"),
    TWO_TRANSFER_FILTER("2_transfer_filter"),
    LONG_WALK_FILTER("long_walk_filter"),
    DETOUR_FILTER("detour_filter"),
    DEPARTED("departed"),
    TRANSFER_BUFFER("transfer_buffer"),
    DIRECT_PREFERENCE("direct_preference"),
    LINE_CHAIN_DEDUP("line_chain_dedup"),
    FIRST_TRIP_LIMIT("first_trip_limit"),
    WALK_AHEAD_SAME_TRIP("walk_ahead_same_trip"),
    RESULT_LIMIT("result_limit")
}

@Immutable
data class ClusterStopDiagnostic(
    val stopName: String,
    val walkSec: Int,
    val walkMeters: Int,
    val source: String
) {
    fun formatCompact(): String = "$stopName (${walkSec}s/${walkMeters}m, $source)"
}

@Immutable
data class DroppedRouteDiagnostic(
    val lines: String,
    val departureSec: Int,
    val arrivalSec: Int,
    val transferCount: Int,
    val totalWalkSec: Int,
    val reason: DropReason,
    val detail: String = ""
) {
    fun formatLine(): String {
        val dep = formatClockSec(departureSec)
        val arr = formatClockSec(arrivalSec)
        val walkMin = (totalWalkSec + 30) / 60
        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
        return "  - [$lines] $dep->$arr (tr=$transferCount, walk=${walkMin}m) -> ${reason.code}$suffix"
    }
}

@Immutable
data class ShownRouteDiagnostic(
    val rank: Int,
    val lines: String,
    val departureSec: Int,
    val arrivalSec: Int,
    val transferCount: Int,
    val initialWalkSec: Int,
    val finalWalkSec: Int,
    val generalizedCost: Double,
    val isLiveMatched: Boolean,
    val liveDelaySec: Int? = null
) {
    fun formatLine(): String {
        val dep = formatClockSec(departureSec)
        val arr = formatClockSec(arrivalSec)
        val durMin = ((arrivalSec - departureSec).coerceAtLeast(0) + 30) / 60
        val initM = (initialWalkSec + 30) / 60
        val finalM = (finalWalkSec + 30) / 60
        val rtTag = when {
            !isLiveMatched -> "static"
            liveDelaySec == null || liveDelaySec == 0 -> "RT:0s"
            liveDelaySec > 0 -> "RT:+${liveDelaySec}s"
            else -> "RT:${liveDelaySec}s"
        }
        return String.format(
            Locale.US,
            "  #%d [%-14s] %s->%s (%2dm) tr=%d walk=%d+%dm cost=%.1f %s",
            rank, lines, dep, arr, durMin, transferCount, initM, finalM, generalizedCost, rtTag
        )
    }
}

/**
 * Компактная трассировка одного запуска [RaptorEngine], собираемая без тяжёлых аллокаций.
 */
@Immutable
data class EngineSearchTrace(
    val serviceDateYyyymmdd: Int = 0,
    val sparseOriginExpanded: Boolean = false,
    val originRadiusMeters: Int = 0,
    val originWalkLimitSec: Int = 0,
    val sparseEgressExpanded: Boolean = false,
    val egressRadiusMeters: Int = 0,
    val egressWalkLimitSec: Int = 0,
    val originStops: List<ClusterStopDiagnostic> = emptyList(),
    val egressStops: List<ClusterStopDiagnostic> = emptyList(),
    val rawCount: Int = 0,
    val afterFinalizeCount: Int = 0,
    val droppedRoutes: List<DroppedRouteDiagnostic> = emptyList()
)

/**
 * Полная диагностика одного поискового запроса для DEV-панели, `Kopiuj log` и «Zgłoś problem z trasą».
 */
@Immutable
data class RouteSearchDiagnostics(
    val queryMode: String = "isNow",
    val queryTimeSec: Int = 0,
    val serviceDate: String = "",
    val dayProfile: String = "",
    val routePreference: String = "BEST",
    val maxAccessWalkMinutes: Int = 10,
    val sparseOriginExpanded: Boolean = false,
    val originRadiusMeters: Int = 0,
    val originWalkLimitSec: Int = 0,
    val sparseEgressExpanded: Boolean = false,
    val egressRadiusMeters: Int = 0,
    val egressWalkLimitSec: Int = 0,
    val originStops: List<ClusterStopDiagnostic> = emptyList(),
    val egressStops: List<ClusterStopDiagnostic> = emptyList(),
    val rawCount: Int = 0,
    val afterFinalizeCount: Int = 0,
    val afterRankerCount: Int = 0,
    val shownRoutes: List<ShownRouteDiagnostic> = emptyList(),
    val topDroppedRoutes: List<DroppedRouteDiagnostic> = emptyList(),
    val scheduleGraphHash: String = "",
    val scheduleServiceDate: String = "",
    val rtStatus: String = "Offline",
    val rtAgeSec: Long? = null,
    val liveMatchedRoutesCount: Int = 0
) {
    /** Компактная строка для раскрытой DEV-панели в UI. */
    fun formatCompactDevSummary(): String {
        val sparseOrigin = if (sparseOriginExpanded) "O:${originRadiusMeters}m" else "O:std"
        val sparseEgress = if (sparseEgressExpanded) "E:${egressRadiusMeters}m" else "E:std"
        val rtAge = rtAgeSec?.let { "${it}s" } ?: "—"
        return "Funnel: $rawCount→$afterFinalizeCount→$afterRankerCount | Sparse: $sparseOrigin/$sparseEgress | RT: $rtStatus ($rtAge, live $liveMatchedRoutesCount/$afterRankerCount)"
    }

    /** Полная структурированная секция отчёта для `Kopiuj log` и «Zgłoś problem z trasą». */
    fun formatFullSection(): String = buildString {
        appendLine("--- Parameters & Calendar ---")
        appendLine("Mode: $queryMode @ ${formatClockSec(queryTimeSec)} | ServiceDate: $serviceDate ($dayProfile)")
        appendLine("Pref: $routePreference | MaxWalkPreset: ${maxAccessWalkMinutes}m")
        appendLine(
            "SparseOrigin: ${if (sparseOriginExpanded) "EXPANDED" else "standard"} " +
                "(radius=${originRadiusMeters}m, walkLimit=${originWalkLimitSec / 60}m) | " +
                "SparseEgress: ${if (sparseEgressExpanded) "EXPANDED" else "standard"} " +
                "(radius=${egressRadiusMeters}m, walkLimit=${egressWalkLimitSec / 60}m)"
        )
        appendLine("--- GTFS & GTFS-RT ---")
        val rtAge = rtAgeSec?.let { "${it}s ago" } ?: "n/a"
        appendLine("Schedule: date=$scheduleServiceDate hash=$scheduleGraphHash")
        appendLine("GTFS-RT: status=$rtStatus | age=$rtAge | matchedLive=$liveMatchedRoutesCount/$afterRankerCount")
        appendLine("--- Stop Clusters ---")
        appendLine(
            "Origin (${originStops.size}): " +
                if (originStops.isEmpty()) "none" else originStops.joinToString("; ") { it.formatCompact() }
        )
        appendLine(
            "Egress (${egressStops.size}): " +
                if (egressStops.isEmpty()) "none" else egressStops.joinToString("; ") { it.formatCompact() }
        )
        appendLine("--- Funnel ---")
        appendLine("Raw: $rawCount -> AfterFinalize: $afterFinalizeCount -> Shown: $afterRankerCount")
        appendLine("--- Shown Routes (${shownRoutes.size}) ---")
        if (shownRoutes.isEmpty()) {
            appendLine("  (none)")
        } else {
            shownRoutes.forEach { appendLine(it.formatLine()) }
        }
        appendLine("--- Top Dropped Routes (${topDroppedRoutes.size}) ---")
        if (topDroppedRoutes.isEmpty()) {
            appendLine("  (none)")
        } else {
            topDroppedRoutes.forEach { appendLine(it.formatLine()) }
        }
    }

    companion object {
        const val MAX_TOP_DROPPED = 8
        const val MAX_CLUSTER_STOPS = 10

        fun dayProfileFor(date: LocalDate): String = when (date.dayOfWeek) {
            DayOfWeek.SATURDAY -> "Sat/weekend"
            DayOfWeek.SUNDAY -> "Sun/weekend"
            else -> "${date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }}/weekday"
        }

        fun selectTopDropped(
            rawDropped: List<DroppedRouteDiagnostic>,
            limit: Int = MAX_TOP_DROPPED
        ): List<DroppedRouteDiagnostic> {
            if (rawDropped.isEmpty()) return emptyList()
            val seen = HashSet<String>(rawDropped.size * 2)
            return rawDropped
                .sortedWith(
                    compareBy<DroppedRouteDiagnostic>(
                        { it.arrivalSec },
                        { it.departureSec },
                        { it.reason.ordinal },
                        { it.lines }
                    )
                )
                .filter { d ->
                    val key = "${d.lines}|${d.departureSec / 60}|${d.arrivalSec / 60}|${d.reason.code}"
                    seen.add(key)
                }
                .take(limit)
        }
    }
}

private fun formatClockSec(sec: Int): String {
    val norm = ((sec % 86_400) + 86_400) % 86_400
    val h = norm / 3600
    val m = (norm % 3600) / 60
    return String.format(Locale.US, "%02d:%02d", h, m)
}
