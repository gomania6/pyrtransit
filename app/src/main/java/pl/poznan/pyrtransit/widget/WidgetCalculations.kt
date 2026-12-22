package pl.poznan.pyrtransit.widget

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.PyrTransitApp
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.core.time.TransitTime.formatClockHm
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import pl.poznan.pyrtransit.data.local.SavedPlace
import pl.poznan.pyrtransit.data.location.UserLocation
import pl.poznan.pyrtransit.domain.routing.RaptorSchedule
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun commuteDay(today: LocalDate, now: Int, arrival: Int, weekdays: Boolean): LocalDate {
    var date = if (arrival <= now) today.plusDays(1) else today
    while (weekdays && date.dayOfWeek.value > 5) date = date.plusDays(1)
    return date
}

internal fun smartMode(hour: Int, weekday: Int, gps: Boolean): Panel = when {
    hour >= 21 -> Panel.LAST
    weekday <= 5 && hour in 5..10 -> Panel.COMMUTE
    gps && (weekday > 5 || hour < 15) -> Panel.NEARBY
    else -> Panel.DESTINATION
}

internal fun lineNumbers(value: String) = value.trim().uppercase()
    .split(Regex("[,;\\s]+")).filter(String::isNotBlank).distinct().take(4)

private suspend fun PyrTransitApp.lines(id: Int, graph: RaptorSchedule): Card {
    val lines = lineNumbers(widgetPrefs(id).getString("lines", "").orEmpty())
    if (lines.isEmpty()) return Card(listOf(getString(R.string.widget_input)))
    val rt = container.realtimeRepository
    if (!rt.isRealtimeFresh()) rt.refreshOnce()
    val delays = rt.activeTripDelaysSnapshot()
    val samples = mutableMapOf<String, MutableList<Int>>()
    for (pattern in 0 until graph.patternCount) {
        val line = graph.patternRouteShortName[pattern].uppercase()
        if (line !in lines) continue
        for (trip in graph.patternTripStart(pattern) until graph.patternTripEnd(pattern)) {
            val delay = delays[graph.tripId(trip)] ?: continue
            samples.getOrPut(line) { mutableListOf() }.add(delay)
        }
    }
    return Card(lines.map { line ->
        val worst = samples[line]?.maxOrNull()
        val info = if (worst == null) getString(R.string.widget_no_data)
            else "Δ max  +${(worst.coerceAtLeast(0) + 59) / 60} ${getString(R.string.widget_min)}"
        "$line   ·   $info"
    })
}

private fun SavedPlace.resolve(graph: RaptorSchedule): SavedPlace? {
    val index = stopId?.let { graph.stopIdToIndex[it] }
    if (index != null) return copy(latitude = graph.stopLats[index], longitude = graph.stopLons[index])
    return if (latitude != 0.0 || longitude != 0.0) copy(stopId = null) else null
}

internal suspend fun PyrTransitApp.calculatePanel(
    id: Int,
    kind: Panel,
    location: UserLocation? = null
): Card = withContext(Dispatchers.Default) {
    val now = TransitTime.nowWarsawDateTime()
    val seconds = now.toLocalTime().toSecondOfDay()
    val today = now.toLocalDate()
    val prefs = widgetPrefs(id)
    val mode = when (kind) {
        Panel.SMART -> smartMode(now.hour, now.dayOfWeek.value, location != null)
        Panel.AROUND -> Panel.NEARBY
        else -> kind
    }
    val repo = container.transitGraphRepository
    val engine = container.raptorEngine
    val arrival = prefs.getInt("arrival", 9 * 3600)
    val date = if (mode == Panel.COMMUTE) commuteDay(today, seconds, arrival, prefs.getBoolean("weekdays", true)) else today
    val graph = if (date == today) repo.ensureLoadedForToday() else repo.buildGraphForDate(date)
    if (graph == null) return@withContext Card(listOf(getString(R.string.widget_missing)))
    if (mode == Panel.LINES) return@withContext lines(id, graph)
    val delays = if (date == today) container.realtimeRepository.activeTripDelaysSnapshot() else emptyMap()
    if (mode == Panel.NEARBY && location != null) {
        val boards = engine.findNearbyStopBoards(graph, location.latitude, location.longitude, seconds, delays, 2, 2)
        val rows = boards.flatMap { board ->
            val departures = board.departures.joinToString("   ") { "${it.routeShortName} · ${formatClockHm(it.effectiveTimeSec)}" }
            listOf("${board.stopName} · ${board.distanceMeters} m", departures.ifEmpty { getString(R.string.widget_empty) })
        }
        return@withContext Card(rows.ifEmpty { listOf(getString(R.string.widget_none)) }, getString(mode.label))
    }
    val places = container.preferencesRepository.quickDestinations.first().associate { it.slot to it.savedPlace?.resolve(graph) }
    val home = places[QuickDestinationSlot.HOME]
    val work = places[QuickDestinationSlot.WORK]
    val toWork = mode == Panel.COMMUTE
    val from = if (toWork) home else location?.let { SavedPlace("GPS", latitude = it.latitude, longitude = it.longitude) } ?: work
    val to = if (toWork) work else home
    if (from == null || to == null) return@withContext Card(listOf(getString(R.string.widget_setup)))
    val settings = container.preferencesRepository.getAppSettings().tripSettings
    val candidates = when (mode) {
        Panel.COMMUTE -> engine.searchArrivingByJourneys(
            graph, from.stopId, from.latitude, from.longitude, to.stopId, arrival, delays, settings,
            originName = from.title, targetName = to.title, targetLat = to.latitude, targetLon = to.longitude
        )
        Panel.LAST -> engine.searchEarlierJourneys(
            graph, from.stopId, from.latitude, from.longitude, to.stopId, 86400, delays, settings,
            originName = from.title, targetName = to.title, targetLat = to.latitude, targetLon = to.longitude
        )
        else -> engine.searchUpcomingJourneys(
            graph, from.stopId, from.latitude, from.longitude, to.stopId, seconds, delays, settings,
            originName = from.title, targetName = to.title, targetLat = to.latitude, targetLon = to.longitude
        )
    }
    val cutoff = if (date == today) seconds else 0
    val valid = candidates.filter {
        it.departureTimeSec >= cutoff && it.transitLegs.isNotEmpty() &&
            (!toWork || it.doorArrivalTimeSec <= arrival) && (mode != Panel.LAST || it.transitDepartureTimeSec < 86400)
    }
    val trip = if (mode == Panel.DESTINATION) valid.minByOrNull { it.doorArrivalTimeSec }
        else valid.maxByOrNull { it.departureTimeSec }
    if (trip == null) return@withContext Card(listOf(getString(R.string.widget_no_trip)), getString(mode.label))
    val routes = trip.transitLegs.joinToString(" → ") { it.routeShortName }
    val buffer = if (toWork) prefs.getInt("buffer", 5) * 60 else 0
    val leave = trip.departureTimeSec - buffer
    val day = date.plusDays(Math.floorDiv(leave, 86400).toLong())
    val prefix = if (day == today) "" else day.format(DateTimeFormatter.ofPattern("dd.MM "))
    val direction = when {
        toWork -> getString(R.string.widget_homework)
        location != null -> "GPS → " + getString(R.string.widget_home)
        else -> getString(R.string.widget_workhome)
    }
    val detail = when (mode) {
        Panel.LAST -> getString(R.string.widget_midnight)
        Panel.COMMUTE -> getString(R.string.widget_arrival) + " " + formatClockHm(arrival)
        else -> "${trip.totalDurationMinutes} ${getString(R.string.widget_min)}"
    }
    Card(
        listOf(
            "${getString(R.string.widget_before)} $prefix${formatClockHm(leave)}",
            if (kind == Panel.DESTINATION) routes
            else "$routes   ·   ${formatClockHm(trip.transitDepartureTimeSec)} → ${formatClockHm(trip.doorArrivalTimeSec)}",
            if (kind == Panel.DESTINATION) "→ ${formatClockHm(trip.doorArrivalTimeSec)} · $detail"
            else "$direction · $detail"
        ),
        getString(mode.label)
    )
}
