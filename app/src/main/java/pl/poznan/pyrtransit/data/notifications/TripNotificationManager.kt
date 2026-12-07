package pl.poznan.pyrtransit.data.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import pl.poznan.pyrtransit.MainActivity
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.domain.model.TripNotificationSettings

/**
 * Менеджер уведомлений сопровождения поездки:
 * 1. Канал «Активная поездка» (`IMPORTANCE_LOW`) — постоянное уведомление в шторке с номером линии,
 *    направлением, оставшимися остановками и кнопкой «Завершить».
 * 2. Канал «Сигнал перед выходом» (`IMPORTANCE_HIGH`) — всплывающее (Heads-Up) уведомление
 *    с настраиваемой двойной вибрацией и полной совместимостью со смарт-часами (Wear OS / Mi Band / Zepp / Garmin).
 */
object TripNotificationManager {

    const val CHANNEL_TRIP_ACTIVE = "pyrtransit_trip_active"
    const val CHANNEL_TRIP_EXIT_ALERT = "pyrtransit_trip_exit_alert"

    const val NOTIFICATION_ID_ACTIVE_TRIP = 4201
    const val NOTIFICATION_ID_EXIT_ALERT = 4202
    const val EXTRA_OPEN_LIVE_NAVIGATION = "pl.poznan.pyrtransit.extra.OPEN_LIVE_NAVIGATION"

    val DOUBLE_VIBRATION_PATTERN: LongArray = longArrayOf(0L, 300L, 150L, 300L)
    val REROUTE_VIBRATION_PATTERN: LongArray = longArrayOf(0L, 180L, 100L, 180L, 100L, 260L)

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val activeChannel = NotificationChannel(
            CHANNEL_TRIP_ACTIVE,
            "Активная поездка",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Постоянное уведомление с номером линии, направлением и оставшимися остановками"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val exitAlertChannel = NotificationChannel(
            CHANNEL_TRIP_EXIT_ALERT,
            "Сигнал перед выходом",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Всплывающее предупреждение и вибрация перед пересадкой или конечной остановкой"
            enableVibration(true)
            vibrationPattern = DOUBLE_VIBRATION_PATTERN
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(activeChannel)
        manager.createNotificationChannel(exitAlertChannel)
    }

    fun buildActiveTripNotification(
        context: Context,
        title: String,
        shortText: String,
        expandedText: String,
        progressPct: Int,
        finishActionLabel: String,
        stopIntent: PendingIntent,
        settings: TripNotificationSettings,
        powerModeActionLabel: String? = null,
        cyclePowerModeIntent: PendingIntent? = null
    ): Notification {
        ensureChannels(context)
        val openAppIntent = createOpenAppPendingIntent(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_TRIP_ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_pyrtransit)
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setProgress(100, progressPct.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setLocalOnly(!settings.mirrorToSmartwatch)
            .setContentIntent(openAppIntent)

        if (!powerModeActionLabel.isNullOrBlank() && cyclePowerModeIntent != null) {
            builder.addAction(
                android.R.drawable.ic_menu_mylocation,
                powerModeActionLabel,
                cyclePowerModeIntent
            )
        }

        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            finishActionLabel,
            stopIntent
        )
        return builder.build()
    }

    fun buildFallbackNotification(context: Context): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_TRIP_ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_pyrtransit)
            .setContentTitle("PyrTransit")
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    /**
     * Отправляет однократное Heads-Up предупреждение перед выходом / пересадкой.
     * Использует стандартный [NotificationCompat.Builder] без кастомных `RemoteViews`,
     * чтобы уведомление и вибрация корректно дублировались на Wear OS / Mi Band / Zepp / Garmin.
     */
    fun postExitAlert(
        context: Context,
        title: String,
        shortText: String,
        settings: TripNotificationSettings
    ) {
        if (!settings.exitAlertsEnabled) return
        if (!OffDojadeNotifications.canPostNotifications(context)) return
        ensureChannels(context)

        val openAppIntent = createOpenAppPendingIntent(context)
        val priority = if (settings.mirrorToSmartwatch) {
            NotificationCompat.PRIORITY_MAX
        } else {
            NotificationCompat.PRIORITY_HIGH
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_TRIP_EXIT_ALERT)
            .setSmallIcon(R.drawable.ic_stat_pyrtransit)
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shortText))
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(priority)
            .setAutoCancel(true)
            .setLocalOnly(!settings.mirrorToSmartwatch)
            .setContentIntent(openAppIntent)

        if (settings.vibrationEnabled) {
            builder.setVibrate(DOUBLE_VIBRATION_PATTERN)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                triggerDoubleVibration(context)
            }
        } else {
            builder.setSilent(true)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_EXIT_ALERT, builder.build())
        }
    }

    fun cancelExitAlert(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_EXIT_ALERT)
        }
    }

    fun triggerRerouteVibration(context: Context) {
        triggerPatternVibration(context, REROUTE_VIBRATION_PATTERN)
    }

    private fun triggerDoubleVibration(context: Context) {
        triggerPatternVibration(context, DOUBLE_VIBRATION_PATTERN)
    }

    private fun triggerPatternVibration(context: Context, pattern: LongArray) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }
    }

    private fun createOpenAppPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_LIVE_NAVIGATION, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
