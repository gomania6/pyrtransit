package pl.poznan.pyrtransit.data.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.collect
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.GtfsImporter
import pl.poznan.pyrtransit.data.gtfs.PrebuiltDbDownloader
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.OfflineAddressDatabase
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.notifications.OffDojadeNotifications
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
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
) : CoroutineWorker(appContext, params), KoinComponent {

    private val prebuiltDbDownloader: PrebuiltDbDownloader by inject()
    private val gtfsImporter: GtfsImporter by inject()
    private val mapDownloader: MapDownloader by inject()
    private val pedestrianRouter: PedestrianRouter by inject()
    private val offlineAddressDatabase: OfflineAddressDatabase by inject()
    private val addressSearchProvider: AddressSearchProvider by inject()
    private val preferencesRepository: PreferencesRepository by inject()
    private val transitGraphRepository: TransitGraphRepository by inject()
    private val salesPointsRepository: SalesPointsRepository by inject()
    private val vehicleDictionaryRepository: VehicleDictionaryRepository by inject()

    override suspend fun doWork(): Result {
        val settings = runCatching { preferencesRepository.getAppSettings() }.getOrNull()
        if (settings != null && !settings.autoUpdateSchedule) {
            return Result.success()
        }
        if (settings != null && settings.autoUpdateWifiOnly && !isOnUnmeteredNetwork(applicationContext)) {
            return Result.retry()
        }

        OffDojadeNotifications.showBackgroundSyncNotification(applicationContext)
        return try {
            var scheduleOk = false

            // 1. Обновление базы расписаний GTFS + предсобранного бандла RAPTOR
            if (AppConfig.isPrebuiltScheduleConfigured()) {
                scheduleOk = runCatching {
                    val result = prebuiltDbDownloader.syncInBackground()
                    val graph = if (result.primaryUpdated || result.prevDownloadedOnColdStart) {
                        transitGraphRepository.reloadForToday(preferDiskCache = true)
                    } else {
                        transitGraphRepository.ensureLoadedForToday()
                    }
                    graph != null && graph.stopCount > 0
                }.getOrDefault(false)
            }

            if (!scheduleOk && !transitGraphRepository.hasDatabaseData()) {
                // Fallback на прямой GTFS ZIP только если нет локальной базы ZTM+ж/д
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

            // 2. Автообновление офлайн-карты (PMTiles с SHA-256) + пешеходного графа + FTS5-адресов по Wi-Fi
            runCatching {
                mapDownloader.syncMapAndOsmPacksIfUpdated(
                    forceDownload = false,
                    onGraphUpdated = { pedestrianRouter.reloadGraphIfPresent() },
                    onAddressesUpdated = {
                        offlineAddressDatabase.reloadIfPresent()
                        addressSearchProvider.clearCache()
                    }
                )
            }

            // 3. Обновление офлайн-базы билетоматов и пунктов продаж ZTM Poznań (раз в 7 дней)
            runCatching {
                salesPointsRepository.syncIfStale(force = false)
            }

            // 4. Обновление офлайн-словаря транспортных средств ZTM Poznań (раз в 5 дней)
            runCatching {
                vehicleDictionaryRepository.syncIfStale(force = false)
            }

            if (scheduleOk) Result.success() else Result.retry()
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            Result.retry()
        } finally {
            OffDojadeNotifications.cancelBackgroundSyncNotification(applicationContext)
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "ztm_poznan_background_gtfs_sync"
        const val SYNC_INTERVAL_HOURS = 6L

        /**
         * Планирует периодическое фоновое обновление расписаний и офлайн-карты (каждые 6 часов)
         * с учётом настройки [wifiOnly]:
         * - `true` -> только нелимитированный Wi-Fi (`NetworkType.UNMETERED`),
         * - `false` -> любое подключение к интернету (`NetworkType.CONNECTED`, включая мобильные данные).
         */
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

        fun isOnUnmeteredNetwork(context: Context): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        fun hasInternetConnection(context: Context): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        fun isAutoUpdateNetworkAllowed(
            wifiOnly: Boolean,
            isUnmetered: Boolean,
            hasInternet: Boolean
        ): Boolean = if (wifiOnly) isUnmetered else hasInternet
    }
}
