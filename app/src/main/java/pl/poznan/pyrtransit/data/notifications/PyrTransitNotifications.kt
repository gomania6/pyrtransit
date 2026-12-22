package pl.poznan.pyrtransit.data.notifications

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Управление каналом фоновой синхронизации и отправкой уведомлений приложения. */
object PyrTransitNotifications {
    // Персистентный ID канала сохраняем без изменений для обратной совместимости настроек Android.
    const val CHANNEL_BG_SYNC = "offdojade_bg_sync"
    const val NOTIFICATION_ID_BG_SYNC = 4101

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val syncChannel = NotificationChannel(
            CHANNEL_BG_SYNC,
            "Фоновое обновление расписания",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Показывает статус автоматического обновления расписания ZTM Poznań в фоне"
            setShowBadge(false)
        }
        manager.createNotificationChannel(syncChannel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    internal fun post(context: Context, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Разрешение могло быть отозвано после проверки canPostNotifications().
        }
    }

    fun isAppInForeground(context: Context): Boolean {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        val appProcesses = activityManager.runningAppProcesses ?: return false
        val packageName = context.packageName
        return appProcesses.any {
            it.processName == packageName &&
                it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
    }

    fun showBackgroundSyncNotification(context: Context) {
        if (!canPostNotifications(context) || isAppInForeground(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_BG_SYNC)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("PyrTransit • ZTM Poznań")
            .setContentText("Идёт фоновое обновление расписания…")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching {
            post(context, NOTIFICATION_ID_BG_SYNC, notification)
        }
    }

    fun cancelBackgroundSyncNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_BG_SYNC)
        }
    }
}
