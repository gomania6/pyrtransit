package pl.poznan.pyrtransit.data.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.logging.AppLog
import pl.poznan.pyrtransit.data.common.NetworkUtils
import pl.poznan.pyrtransit.data.gtfs.GtfsImporter
import pl.poznan.pyrtransit.data.gtfs.PrebuiltDbDownloader
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.OfflineAddressDatabase
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.notifications.PyrTransitNotifications
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.di.appContainer
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.util.concurrent.TimeUnit

/**
 * Единый фоновый планировщик обновлений расписаний и офлайн-карты:
 * 1. Проверяет `version.json` и обновляет офлайн-базу расписаний GTFS + бандл RAPTOR.
 * 2. Проверяет `map_version.json` (SHA-256) и атомарно обновляет офлайн-карту `poznan.pmtiles`,
 *    пешеходный граф OSM (`pedestrian_graph.bin`) и адресную базу FTS5 (`poznan_addresses.db`).
 *
 * По умолчанию работает только на нелимитированном Wi-Fi (`NetworkType.UNMETERED`),
 * а при выключенной опции «Автообновление только по Wi-Fi» разрешает использование мобильных данных (`NetworkType.CONNECTED`).
 */
class GtfsSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val prebuiltDbDownloader: PrebuiltDbDownloader get() = applicationContext.appContainer.prebuiltDbDownloader
    private val gtfsImporter: GtfsImporter get() = applicationContext.appContainer.gtfsImporter
    private val mapDownloader: MapDownloader get() = applicationContext.appContainer.mapDownloader
    private val pedestrianRouter: PedestrianRouter get() = applicationContext.appContainer.pedestrianRouter
    private val offlineAddressDatabase: OfflineAddressDatabase get() = applicationContext.appContainer.offlineAddressDatabase
    private val addressSearchProvider: AddressSearchProvider get() = applicationContext.appContainer.addressSearchProvider
    private val preferencesRepository: PreferencesRepository get() = applicationContext.appContainer.preferencesRepository
    private val transitGraphRepository: TransitGraphRepository get() = applicationContext.appContainer.transitGraphRepository
    private val salesPointsRepository: SalesPointsRepository get() = applicationContext.appContainer.salesPointsRepository
    private val vehicleDictionaryRepository: VehicleDictionaryRepository get() = applicationContext.appContainer.vehicleDictionaryRepository

    override suspend fun doWork(): Result {
        val settings = suspendRunCatching { preferencesRepository.getAppSettings() }.getOrNull()
        if (settings != null && !settings.autoUpdateSchedule) {
            return Result.success()
        }
        if (settings != null && settings.autoUpdateWifiOnly && !isOnUnmeteredNetwork(applicationContext)) {
            return Result.retry()
        }

        PyrTransitNotifications.showBackgroundSyncNotification(applicationContext)
        return try {
            var scheduleOk = false

            if (AppConfig.isPrebuiltScheduleConfigured()) {
                scheduleOk = suspendRunCatching {
                    val syncResult = prebuiltDbDownloader.syncInBackground()
                    val graph = if (syncResult.primaryUpdated || syncResult.prevDownloadedOnColdStart) {
                        transitGraphRepository.reloadForToday(preferDiskCache = true)
                    } else {
                        transitGraphRepository.ensureLoadedForToday()
                    }
                    graph != null && graph.stopCount > 0
                }.onFailure { AppLog.w(TAG, "Ошибка фонового обновления гибридного расписания", it) }
                    .getOrDefault(false)
            }

            if (!scheduleOk && !transitGraphRepository.hasDatabaseData()) {
                // Резервный прямой GTFS ZIP только при отсутствии локальной базы
                val localMeta = preferencesRepository.getSyncMetadata()
                val remoteHeaders = gtfsImporter.fetchRemoteHeaders()
                val needsUpdate = when {
                    remoteHeaders == null -> true
                    remoteHeaders.etag != null && remoteHeaders.etag != localMeta.etag -> true
                    remoteHeaders.lastModified != null && remoteHeaders.lastModified != localMeta.lastModified -> true
                    remoteHeaders.archiveName != null && remoteHeaders.archiveName != localMeta.archiveName -> true
                    localMeta.lastSyncEpochMs == 0L -> true
                    else -> false
                }
                if (needsUpdate) {
                    gtfsImporter.downloadAndImport().collect()
                    transitGraphRepository.reloadForToday()
                }
                scheduleOk = true
            }

            suspendRunCatching {
                mapDownloader.syncMapAndOsmPacksIfUpdated(
                    forceDownload = false,
                    onGraphUpdated = { pedestrianRouter.reloadGraphIfPresent() },
                    onAddressesUpdated = {
                        offlineAddressDatabase.reloadIfPresent()
                        addressSearchProvider.clearCache()
                    }
                )
            }.onFailure { AppLog.w(TAG, "Ошибка фонового обновления карты и OSM-паков", it) }

            suspendRunCatching { salesPointsRepository.syncIfStale(force = false) }
                .onFailure { AppLog.w(TAG, "Ошибка фонового обновления сети продаж ZTM", it) }

            suspendRunCatching { vehicleDictionaryRepository.syncIfStale(force = false) }
                .onFailure { AppLog.w(TAG, "Ошибка фонового обновления словаря бортов ZTM", it) }

            if (scheduleOk) Result.success() else Result.retry()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            AppLog.w(TAG, "Фоновая синхронизация завершилась с ошибкой", error)
            Result.retry()
        } finally {
            PyrTransitNotifications.cancelBackgroundSyncNotification(applicationContext)
        }
    }

    companion object {
        private const val TAG = "GtfsSyncWorker"
        private const val UNIQUE_WORK_NAME = "ztm_poznan_background_gtfs_sync"
        const val SYNC_INTERVAL_HOURS = 6L

        fun scheduleBackgroundSync(context: Context, wifiOnly: Boolean = true) {
            val networkType = requiredNetworkType(wifiOnly)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<GtfsSyncWorker>(SYNC_INTERVAL_HOURS, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun requiredNetworkType(wifiOnly: Boolean): NetworkType =
            if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

        fun isOnUnmeteredNetwork(context: Context): Boolean =
            NetworkUtils.isOnUnmeteredNetwork(context)

        fun hasInternetConnection(context: Context): Boolean =
            NetworkUtils.hasInternetConnection(context)

        fun isAutoUpdateNetworkAllowed(
            wifiOnly: Boolean,
            isUnmetered: Boolean,
            hasInternet: Boolean
        ): Boolean = if (wifiOnly) isUnmetered else hasInternet
    }
}
