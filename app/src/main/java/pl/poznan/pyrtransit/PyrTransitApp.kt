package pl.poznan.pyrtransit

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.logging.AppLog
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.data.worker.GtfsSyncWorker
import pl.poznan.pyrtransit.di.AppContainer

class PyrTransitApp : Application() {
    internal val container by lazy { AppContainer(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)

        val databaseHolder = container.databaseHolder
        val graphRepo = container.transitGraphRepository
        val preferencesRepository = container.preferencesRepository

        appScope.launch {
            val wifiOnly = suspendRunCatching {
                preferencesRepository.getAppSettings().autoUpdateWifiOnly
            }.getOrDefault(true)
            GtfsSyncWorker.scheduleBackgroundSync(this@PyrTransitApp, wifiOnly = wifiOnly)

            suspendRunCatching { container.walkShortcutRepository.preloadAllLearnedToCache() }
            suspendRunCatching { container.pedestrianRouter.preloadGraphIfPresent() }
            suspendRunCatching { container.salesPointsRepository.loadFromDiskCache() }
            suspendRunCatching { container.vehicleDictionaryRepository.loadFromDiskCache() }

            suspendRunCatching {
                databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = false, includeTmpFiles = true)
                val status = graphRepo.verifyLocalScheduleStatus()
                val loaded = if (status.isReady) graphRepo.ensureLoadedForToday() else null
                if (loaded != null && loaded.stopCount > 0) {
                    graphRepo.searchStopGroups("", limit = 1)
                    graphRepo.buildGraphForDate(TransitTime.nowWarsawDate().plusDays(1))
                } else {
                    preferencesRepository.clearScheduleSyncMetadata()
                }
            }.onFailure { error ->
                AppLog.w(TAG, "Ошибка прогрева расписания при старте", error)
            }
        }
    }

    private companion object {
        const val TAG = "PyrTransitApp"
    }
}
