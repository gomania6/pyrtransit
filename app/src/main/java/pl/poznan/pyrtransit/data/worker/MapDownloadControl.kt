package pl.poznan.pyrtransit.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import pl.poznan.pyrtransit.ui.localization.AppStrings
import pl.poznan.pyrtransit.ui.localization.mapChannel
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.logging.AppLog
import pl.poznan.pyrtransit.data.notifications.PyrTransitNotifications
import pl.poznan.pyrtransit.di.appContainer
import pl.poznan.pyrtransit.ui.localization.mapPaused
import pl.poznan.pyrtransit.ui.localization.resumeMap
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.util.UUID

class MapDownloadControl : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment ?: return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                suspendRunCatching {
                    val manager = WorkManager.getInstance(app)
                    val work = manager.getWorkInfosForUniqueWorkFlow(MapDownloadWorker.NAME).first()
                    // Старое уведомление не должно останавливать новую загрузку.
                    val item = work.firstOrNull { it.id.toString() == id } ?: return@suspendRunCatching
                    when (intent.action) {
                        PAUSE -> {
                            if (item.state.isFinished) return@suspendRunCatching
                            manager.cancelWorkById(item.id).result.get()
                            if (app.appContainer.mapDownloader.isMapDownloaded()) return@suspendRunCatching
                            val s = stringsFor(app.appContainer.preferencesRepository.getAppSettings().language)
                            ensureChannel(app, s)
                            val notification = NotificationCompat.Builder(app, MapDownloadWorker.CHANNEL)
                                .setSmallIcon(android.R.drawable.ic_media_pause)
                                .setContentTitle(s.offlineMapTitle)
                                .setContentText(s.mapPaused)
                                .setSilent(true)
                                .addAction(
                                    android.R.drawable.ic_media_play, s.resumeMap,
                                    action(app, item.id, pause = false)
                                )
                                .build()
                            PyrTransitNotifications.post(app, MapDownloadWorker.RESULT_ID, notification)
                        }
                        RESUME -> {
                            if (item.state != WorkInfo.State.CANCELLED || work.any { !it.state.isFinished }) {
                                return@suspendRunCatching
                            }
                            MapDownloadWorker.enqueue(manager, MapDownloadWorker.WIFI in item.tags).result.get()
                            app.getSystemService(NotificationManager::class.java).cancel(MapDownloadWorker.RESULT_ID)
                        }
                    }
                }.onFailure { AppLog.w("MapDownloadControl", "Ошибка управления загрузкой карты", it) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val PAUSE = "map.pause"
        private const val RESUME = "map.resume"

        fun ensureChannel(context: Context, strings: AppStrings) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(MapDownloadWorker.CHANNEL, strings.mapChannel, NotificationManager.IMPORTANCE_LOW)
            )
        }

        fun action(context: Context, id: UUID, pause: Boolean): PendingIntent {
            val intent = Intent(context, MapDownloadControl::class.java)
                .setAction(if (pause) PAUSE else RESUME)
                .setData(Uri.parse("pyrtransit://offline-map/$id"))
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
