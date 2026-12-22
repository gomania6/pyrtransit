package pl.poznan.pyrtransit.data.worker

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import pl.poznan.pyrtransit.data.map.MapDownloadMeter
import pl.poznan.pyrtransit.ui.localization.mapTransferDetails
import pl.poznan.pyrtransit.ui.localization.pauseMap
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.data.notifications.PyrTransitNotifications
import pl.poznan.pyrtransit.di.appContainer
import pl.poznan.pyrtransit.MainActivity
import pl.poznan.pyrtransit.ui.localization.mapExtras
import pl.poznan.pyrtransit.ui.localization.mapExtrasFailed
import pl.poznan.pyrtransit.ui.localization.mapPreparing
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.io.IOException

class MapDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        val downloader = container.mapDownloader
        val strings = stringsFor(container.preferencesRepository.getAppSettings().language)
        val title = strings.offlineMapTitle
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        MapDownloadControl.ensureChannel(applicationContext, strings)
        manager.cancel(RESULT_ID)
        var useForeground = true
        suspend fun progress(text: String, percent: Int? = null, pausable: Boolean = true) {
            val notification = builder(if (percent == null) title else "$title · $percent%", text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(true)
                .apply {
                    if (pausable) addAction(
                        android.R.drawable.ic_media_pause,
                        strings.pauseMap,
                        MapDownloadControl.action(applicationContext, id, pause = true)
                    )
                }
                .setProgress(100, percent ?: 0, percent == null)
                .build()
            if (useForeground) {
                // На отложенном старте система может запретить foreground service.
                useForeground = suspendRunCatching { setForeground(foregroundInfo(notification)) }.isSuccess
            }
            if (!useForeground) PyrTransitNotifications.post(applicationContext, PROGRESS_ID, notification)
        }
        fun finish(text: String) {
            val notification = builder(title, text)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setAutoCancel(true)
                .build()
            PyrTransitNotifications.post(applicationContext, RESULT_ID, notification)
        }
        try {
            progress(strings.mapPreparing)
            val meter = MapDownloadMeter()
            downloader.downloadMap().collect { download ->
                if (download.isCompleted) return@collect
                val stats = meter.sample(
                    download.downloadedBytes, download.totalBytes, SystemClock.elapsedRealtime()
                ) ?: return@collect
                setProgress(workDataOf(
                    PERCENT to download.percent,
                    BYTES to stats.bytes,
                    TOTAL to stats.total,
                    RATE to stats.bytesPerSecond
                ))
                progress(strings.mapTransferDetails(stats), download.percent.takeIf { stats.total > 0 })
            }
            setProgress(workDataOf(PERCENT to 100))
            progress(strings.mapExtras, pausable = false)
            suspendRunCatching {
                downloader.syncOfflineOsmPacksIfMissing(
                    onGraphUpdated = { container.pedestrianRouter.reloadGraphIfPresent() },
                    onAddressesUpdated = {
                        container.offlineAddressDatabase.reloadIfPresent()
                        container.addressSearchProvider.clearCache()
                    }
                )
            }
            if (downloader.installedPackCount() < 2) {
                if (runAttemptCount < 3) return Result.retry()
                finish(strings.mapExtrasFailed)
                return Result.failure()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IOException && runAttemptCount < 3) return Result.retry()
            finish(strings.mapDownloadFailed)
            return Result.failure()
        } finally {
            if (!useForeground) manager.cancel(PROGRESS_ID)
        }
        finish(strings.mapSaved)
        return Result.success()
    }

    private fun builder(title: String, text: String): NotificationCompat.Builder {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openApp = PendingIntent.getActivity(
            applicationContext, PROGRESS_ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setSilent(true)
    }

    private fun foregroundInfo(notification: Notification): ForegroundInfo {
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(PROGRESS_ID, notification)
    }

    companion object {
        internal const val CHANNEL = "offline_map_download"
        private const val PROGRESS_ID = 4102
        internal const val RESULT_ID = 4103
        const val NAME = "offline_map_install"
        const val BYTES = "downloadedBytes"
        const val TOTAL = "totalBytes"
        const val RATE = "bytesPerSecond"
        const val PERCENT = "percent"
        const val WIFI = "wifi_only"

        fun enqueue(manager: WorkManager, wifiOnly: Boolean, replace: Boolean = false): androidx.work.Operation {
            val request = OneTimeWorkRequestBuilder<MapDownloadWorker>()
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(GtfsSyncWorker.requiredNetworkType(wifiOnly))
                    .build())
                .apply { if (wifiOnly) addTag(WIFI) }
                .build()
            val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            return manager.enqueueUniqueWork(NAME, policy, request)
        }
    }
}
