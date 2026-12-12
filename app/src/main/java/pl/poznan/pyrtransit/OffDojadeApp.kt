package pl.poznan.pyrtransit

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.maplibre.android.MapLibre
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.data.worker.GtfsSyncWorker
import pl.poznan.pyrtransit.di.appModule
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.time.LocalDate
import java.time.ZoneId

class OffDojadeApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        startKoin {
            androidContext(this@OffDojadeApp)
            modules(appModule)
        }
        // Очищаем остаточные .tmp/.zip/.txt после возможных крашей, проверяем целостность графа
        // и заранее прогреваем граф RAPTOR (на сегодня и на завтра)
        val databaseHolder: DatabaseHolder = get()
        val graphRepo: TransitGraphRepository = get()
        val preferencesRepository: PreferencesRepository = get()
        appScope.launch {
            val wifiOnly = runCatching { preferencesRepository.getAppSettings().autoUpdateWifiOnly }
                .getOrDefault(true)
            // Планируем фоновую автосинхронизацию оффлайн-расписания каждые 6 часов с учётом настройки Wi-Fi
            GtfsSyncWorker.scheduleBackgroundSync(this@OffDojadeApp, wifiOnly = wifiOnly)
            runCatching { get<WalkShortcutRepository>().preloadAllLearnedToCache() }
            runCatching { get<PedestrianRouter>().preloadGraphIfPresent() }
            runCatching { get<SalesPointsRepository>().loadFromDiskCache() }
            runCatching { get<VehicleDictionaryRepository>().loadFromDiskCache() }
            runCatching {
                databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = false, includeTmpFiles = true)
                val status = graphRepo.verifyLocalScheduleStatus()
                val loaded = if (status.isReady) graphRepo.ensureLoadedForToday() else null
                if (loaded != null && loaded.stopCount > 0) {
                    graphRepo.searchStopGroups("", limit = 1)
                    val tomorrow = LocalDate.now(ZoneId.of("Europe/Warsaw")).plusDays(1)
                    graphRepo.buildGraphForDate(tomorrow)
                } else {
                    preferencesRepository.clearScheduleSyncMetadata()
                }
            }
        }
    }
}
