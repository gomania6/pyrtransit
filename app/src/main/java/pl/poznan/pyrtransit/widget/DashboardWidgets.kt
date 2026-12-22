package pl.poznan.pyrtransit.widget

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import androidx.core.app.NotificationCompat
import pl.poznan.pyrtransit.data.notifications.PyrTransitNotifications
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.work.*
import pl.poznan.pyrtransit.MainActivity
import pl.poznan.pyrtransit.PyrTransitApp
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import pl.poznan.pyrtransit.data.notifications.TripNotificationManager
import pl.poznan.pyrtransit.domain.navigation.NavigationState
import pl.poznan.pyrtransit.domain.navigation.TripPhase
import java.util.concurrent.TimeUnit

class CommuteWidget : DashboardWidget()
class NearbyWidget : DashboardWidget()
class LastWidget : DashboardWidget()
class JourneyWidget : DashboardWidget()
class LinesWidget : DashboardWidget()
class TicketWidget : DashboardWidget()
class SmartWidget : DashboardWidget()
class DestinationWidget : DashboardWidget()
class HomeWidget : DashboardWidget()
class WorkWidget : DashboardWidget()
class AroundWidget : DashboardWidget()

internal enum class Panel(val provider: Class<*>, val label: Int) {
    COMMUTE(CommuteWidget::class.java, R.string.widget_commute),
    NEARBY(NearbyWidget::class.java, R.string.widget_nearby),
    LAST(LastWidget::class.java, R.string.widget_last),
    JOURNEY(JourneyWidget::class.java, R.string.widget_journey),
    LINES(LinesWidget::class.java, R.string.widget_lines),
    TICKET(TicketWidget::class.java, R.string.widget_ticket),
    SMART(SmartWidget::class.java, R.string.widget_smart),
    DESTINATION(DestinationWidget::class.java, R.string.widget_destination),
    HOME(HomeWidget::class.java, R.string.widget_home),
    WORK(WorkWidget::class.java, R.string.widget_work),
    AROUND(AroundWidget::class.java, R.string.widget_around)
}

internal fun Context.panel(id: Int): Panel? {
    val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider ?: return null
    return Panel.entries.find { it.provider.name == provider.className }
}

internal data class Card(
    val rows: List<String>,
    val title: String? = null,
    val active: Boolean = false,
    val end: Long = 0L
)

internal fun Context.showPanel(id: Int, kind: Panel, card: Card) {
    val manager = AppWidgetManager.getInstance(this)
    val action = Intent(this, WidgetActionActivity::class.java).putExtra(ID, id)
    val tap = PendingIntent.getActivity(this, id, action, FLAGS)
    if (kind in listOf(Panel.HOME, Panel.WORK, Panel.AROUND)) {
        val button = when (kind) {
            Panel.HOME -> QuickWidget.shortcut(this, QuickDestinationSlot.HOME)
            Panel.WORK -> QuickWidget.shortcut(this, QuickDestinationSlot.WORK)
            else -> tap
        }
        val views = RemoteViews(packageName, R.layout.widget_mini)
        views.setTextViewText(R.id.mini_action, getString(kind.label).substringBefore(" ·"))
        views.setOnClickPendingIntent(R.id.mini_action, button)
        manager.updateAppWidget(id, views)
        return
    }
    val views = RemoteViews(packageName, R.layout.widget_dashboard)
    val now = System.currentTimeMillis()
    views.setTextViewText(R.id.dash_title, card.title ?: getString(kind.label))
    views.setTextViewText(R.id.dash_time, if (kind == Panel.TICKET) "" else widgetClock(now))
    val settings = kind in listOf(Panel.COMMUTE, Panel.LINES, Panel.TICKET)
    val app = Intent(this, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(TripNotificationManager.EXTRA_OPEN_LIVE_NAVIGATION, card.active)
    val open = PendingIntent.getActivity(this, if (card.active) 1 else 0, app, FLAGS)
    val body = when {
        card.active || kind == Panel.JOURNEY -> open
        kind == Panel.DESTINATION -> QuickWidget.shortcut(this, QuickDestinationSlot.HOME)
        kind == Panel.LAST && card.rows.size > 1 -> QuickWidget.shortcut(this, QuickDestinationSlot.HOME)
        else -> tap
    }
    val refresh = Intent(this, kind.provider).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id))
    val reload = PendingIntent.getBroadcast(this, id, refresh, FLAGS)
    views.setOnClickPendingIntent(R.id.dashboard, body)
    views.setOnClickPendingIntent(R.id.dash_title, if (settings) tap else body)
    views.setTextViewText(R.id.dash_action, when {
        card.active || kind == Panel.JOURNEY -> "↗"
        kind == Panel.TICKET -> "＋"
        else -> "↻"
    })
    views.setOnClickPendingIntent(R.id.dash_action, when {
        card.active || kind == Panel.JOURNEY -> open
        kind == Panel.LINES || kind == Panel.COMMUTE -> reload
        else -> tap
    })
    val fields = intArrayOf(R.id.info0, R.id.info1, R.id.info2, R.id.info3)
    fields.forEachIndexed { index, field ->
        views.setViewVisibility(field, if (index < card.rows.size) View.VISIBLE else View.GONE)
        views.setTextViewText(field, card.rows.getOrNull(index).orEmpty())
    }
    if (kind == Panel.TICKET) {
        views.setViewVisibility(R.id.dash_time, View.GONE)
    }
    val running = card.end > now
    views.setViewVisibility(R.id.timer, if (running) View.VISIBLE else View.GONE)
    views.setChronometerCountDown(R.id.timer, true)
    views.setChronometer(R.id.timer, SystemClock.elapsedRealtime() + (card.end - now).coerceAtLeast(0), null, running)
    manager.updateAppWidget(id, views)
}

internal fun Context.queueDashboard(id: Int, delayMs: Long = 0) {
    val request = OneTimeWorkRequestBuilder<DashboardWorker>()
        .setInputData(workDataOf(ID to id))
        .setInitialDelay(delayMs, TimeUnit.MILLISECONDS).build()
    WorkManager.getInstance(this).enqueueUniqueWork("panel-$id", ExistingWorkPolicy.REPLACE, request)
}

internal fun Context.ticket(id: Int) {
    val end = widgetPrefs(id).getLong("end", 0L)
    val left = end - System.currentTimeMillis()
    val text = when {
        end == 0L -> getString(R.string.widget_timer)
        left <= 0 -> getString(R.string.widget_expired)
        else -> getString(R.string.widget_until) + " " + widgetClock(end)
    }
    showPanel(id, Panel.TICKET, Card(listOf(text), end = end))
    if (left > 0) queueDashboard(id, left)
    else getSystemService(NotificationManager::class.java).cancel(ticketNotificationId(id))
}

private fun ticketNotificationId(id: Int) = -id - 1

internal fun Context.startTicket(id: Int, minutes: Int) {
    val end = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
    widgetPrefs(id).edit().putLong("end", end).apply()
    clearTicketReminder(id)
    ticket(id)
    if (minutes <= 0) return
    val reminder = OneTimeWorkRequestBuilder<TicketReminderWorker>()
        .setInputData(workDataOf(ID to id, "end" to end))
        .setInitialDelay((minutes - 2).toLong(), TimeUnit.MINUTES).build()
    WorkManager.getInstance(this).enqueueUniqueWork("ticket-$id", ExistingWorkPolicy.REPLACE, reminder)
}

private fun Context.clearTicketReminder(id: Int) {
    WorkManager.getInstance(this).cancelUniqueWork("ticket-$id")
    getSystemService(NotificationManager::class.java).cancel(ticketNotificationId(id))
}

class TicketReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val id = inputData.getInt(ID, -1)
        val end = inputData.getLong("end", 0L)
        val remaining = end - System.currentTimeMillis()
        if (remaining <= 0 || ctx.panel(id) != Panel.TICKET ||
            ctx.widgetPrefs(id).getLong("end", 0L) != end || !PyrTransitNotifications.canPostNotifications(ctx)
        ) return Result.success()
        val title = ctx.getString(R.string.widget_ticket)
        val channel = NotificationChannel("ticket_timer", title, NotificationManager.IMPORTANCE_DEFAULT)
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(ctx, channel.id)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(ctx.getString(R.string.widget_until) + " " + widgetClock(end))
            .setTimeoutAfter(remaining)
            .setAutoCancel(true)
            .build()
        PyrTransitNotifications.post(ctx, ticketNotificationId(id), notification)
        return Result.success()
    }
}

open class DashboardWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val kind = Panel.entries.first { it.provider == javaClass }
        ids.forEach { id ->
            when (kind) {
                Panel.TICKET -> context.ticket(id)
                Panel.COMMUTE, Panel.LINES, Panel.LAST, Panel.SMART -> context.queueDashboard(id)
                Panel.JOURNEY -> {
                    val nav = (context.applicationContext as PyrTransitApp).container.stateMachine.state.value
                    context.showPanel(id, kind, context.navigationCard(nav))
                }
                else -> context.showPanel(id, kind, Card(listOf(context.getString(R.string.widget_gps))))
            }
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { id ->
            WorkManager.getInstance(context).cancelUniqueWork("panel-$id")
            if (this is TicketWidget) context.clearTicketReminder(id)
            context.deleteSharedPreferences("widget_stop_$id")
        }
    }
}

internal fun Context.navigationCard(nav: NavigationState): Card {
    val trip = nav.journey
    if (!nav.isActive || trip == null) return Card(listOf(getString(R.string.widget_idle)))
    val leg = trip.transitLegs.getOrNull(nav.currentTransitLegIndex)
    val next = leg?.stops?.getOrNull(nav.currentStopIndex + 1)
    val rows = buildList {
        if (leg != null && nav.phase != TripPhase.FINAL_WALK && nav.phase != TripPhase.COMPLETED) {
            add("${leg.routeShortName}  ${leg.headsign}")
            if (nav.phase == TripPhase.ON_BOARD) {
                next?.let { add("→ ${it.stopName}") }
                add("${getString(R.string.widget_stops)}: ${nav.stopsRemaining}")
            } else add("→ ${leg.boardingStop.stopName}")
            add("◎ ${leg.alightingStop.stopName}")
        } else {
            val destination = (trip.legs.lastOrNull() as? JourneyLeg.WalkLeg)?.toName ?: leg?.alightingStop?.stopName
            add("→ ${destination ?: getString(R.string.widget_journey)}")
        }
    }
    return Card(rows, getString(R.string.widget_journey), active = true)
}

internal fun Context.updateTripWidgets(nav: NavigationState?) {
    val manager = AppWidgetManager.getInstance(this)
    for (kind in listOf(Panel.JOURNEY, Panel.SMART)) {
        val ids = manager.getAppWidgetIds(ComponentName(this, kind.provider))
        for (id in ids) {
            if (nav?.isActive == true) showPanel(id, kind, navigationCard(nav))
            else if (kind == Panel.SMART) queueDashboard(id)
            else showPanel(id, kind, Card(listOf(getString(R.string.widget_idle))))
        }
    }
}

class DashboardWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PyrTransitApp
        val id = inputData.getInt(ID, -1)
        val kind = app.panel(id) ?: return Result.success()
        if (kind == Panel.TICKET) {
            app.ticket(id)
            return Result.success()
        }
        val card = suspendRunCatching { app.calculatePanel(id, kind) }.getOrNull()
            ?: Card(listOf(app.getString(R.string.widget_missing)))
        val nav = app.container.stateMachine.state.value
        if (!isStopped) app.showPanel(id, kind, if (kind == Panel.SMART && nav.isActive) app.navigationCard(nav) else card)
        return Result.success()
    }
}
