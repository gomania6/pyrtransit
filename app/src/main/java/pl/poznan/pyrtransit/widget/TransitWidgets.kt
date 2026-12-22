package pl.poznan.pyrtransit.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import pl.poznan.pyrtransit.MainActivity
import pl.poznan.pyrtransit.PyrTransitApp
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
internal const val ID = AppWidgetManager.EXTRA_APPWIDGET_ID

class QuickWidget : AppWidgetProvider() {
    companion object {
        private val actions = mapOf(
            "pl.poznan.pyrtransit.widget.HOME" to QuickDestinationSlot.HOME,
            "pl.poznan.pyrtransit.widget.WORK" to QuickDestinationSlot.WORK
        )

        fun slotFor(action: String?) = actions[action]

        fun shortcut(context: Context, slot: QuickDestinationSlot): PendingIntent {
            val action = actions.entries.first { it.value == slot }.key
            val intent = Intent(context, MainActivity::class.java).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(context, 0, intent, FLAGS)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_quick)
        actions.values.forEach { slot ->
            val button = if (slot == QuickDestinationSlot.HOME) R.id.widget_home else R.id.widget_work
            views.setOnClickPendingIntent(button, shortcut(context, slot))
        }
        manager.updateAppWidget(ids, views)
    }
}

internal fun Context.widgetPrefs(id: Int) = getSharedPreferences("widget_stop_$id", Context.MODE_PRIVATE)

class SingleWidget : StopWidget()

open class StopWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            if (context.widgetPrefs(id).contains("stop")) refresh(context, id)
            else manager.updateAppWidget(id, layout(context, id))
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { id ->
            WorkManager.getInstance(context).cancelUniqueWork("stop-$id")
            context.deleteSharedPreferences("widget_stop_$id")
        }
    }

    companion object {
        fun refresh(context: Context, id: Int) {
            val request = OneTimeWorkRequestBuilder<StopWidgetWorker>()
                .setInputData(workDataOf(ID to id)).build()
            WorkManager.getInstance(context).enqueueUniqueWork("stop-$id", ExistingWorkPolicy.REPLACE, request)
        }

        fun layout(context: Context, id: Int): RemoteViews {
            val configure = Intent(context, StopWidgetSettings::class.java).putExtra(ID, id)
            val edit = PendingIntent.getActivity(context, id, configure, FLAGS)
            val provider = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider
            val single = provider?.className == SingleWidget::class.java.name
            val update = Intent(context, if (single) SingleWidget::class.java else StopWidget::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id))
            val reload = PendingIntent.getBroadcast(context, id, update, FLAGS)
            return RemoteViews(context.packageName, if (single) R.layout.widget_single else R.layout.widget_stop).apply {
                setOnClickPendingIntent(R.id.widget_title, edit)
                setOnClickPendingIntent(R.id.widget_reload, if (context.widgetPrefs(id).contains("stop")) reload else edit)
                setOnClickPendingIntent(R.id.route0, edit)
                if (!single) {
                    setOnClickPendingIntent(R.id.route1, edit)
                    setOnClickPendingIntent(R.id.route2, edit)
                }
            }
        }
    }
}

internal fun leaveAt(departureMs: Long, walkMinutes: Int): Long = departureMs - walkMinutes * 60_000L

internal fun widgetClock(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(TransitTime.WARSAW_ZONE).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))

class StopWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext as PyrTransitApp
        val id = inputData.getInt(ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val prefs = context.widgetPrefs(id)
        val stop = prefs.getString("stop", null) ?: return Result.success()
        val walk = prefs.getInt("walk", 0)
        val line = prefs.getString("line", "").orEmpty()
        val board = suspendRunCatching {
            context.container.transitGraphRepository.loadStopVirtualBoard(
                stopId = stop, routeShortNameFilter = line, maxDepartures = Int.MAX_VALUE
            )
        }.getOrNull()
        val now = System.currentTimeMillis()
        val size = if (AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider?.className ==
            SingleWidget::class.java.name) 1 else 3
        val departures = board?.departures.orEmpty().asSequence().filter {
            leaveAt(it.effectiveDepartureEpochMs, walk) >= now
        }.take(size).toList()
        val views = StopWidget.layout(context, id)
        val title = board?.stopName ?: prefs.getString("name", "").orEmpty()
        views.setTextViewText(R.id.widget_title, if (line.isBlank()) title else "$line · $title")
        views.setTextViewText(R.id.widget_updated, widgetClock(now))
        val routes = intArrayOf(R.id.route0, R.id.route1, R.id.route2)
        val times = intArrayOf(R.id.time0, R.id.time1, R.id.time2)
        val leaves = intArrayOf(R.id.leave0, R.id.leave1, R.id.leave2)
        // Лаунчер может повторно использовать прежнюю разметку при обновлении табло.
        for (index in 0 until size) {
            for (field in listOf(routes[index], times[index], leaves[index])) views.setTextViewText(field, "")
        }
        if (departures.isEmpty()) {
            val message = if (board == null) R.string.widget_missing else R.string.widget_empty
            views.setTextViewText(routes[0], context.getString(message))
        }
        departures.forEachIndexed { index, dep ->
            val departure = dep.effectiveDepartureEpochMs
            views.setTextViewText(routes[index], "${dep.routeShortName}  ${dep.headsign}")
            views.setTextViewText(times[index], widgetClock(departure))
            if (walk > 0) {
                val leave = widgetClock(leaveAt(departure, walk))
                views.setTextViewText(leaves[index], "${context.getString(R.string.widget_leave)} $leave")
            }
        }
        if (!isStopped) AppWidgetManager.getInstance(context).updateAppWidget(id, views)
        return Result.success()
    }
}
