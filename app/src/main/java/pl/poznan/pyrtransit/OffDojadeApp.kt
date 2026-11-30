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
        // Планируем фоновую автосинхронизацию оффлайн-расписания каждые 6 часов по Wi-Fi
        GtfsSyncWorker.scheduleBackgroundSync(this)

        // Очищаем остаточные .tmp/.zip/.txt после возможных крашей, проверяем целостность графа
        // и заранее прогреваем граф RAPTOR (на сегодня и на завтра)
        val databaseHolder: DatabaseHolder = get()
        val graphRepo: TransitGraphRepository = get()
        appScope.launch {
            runCatching {
                databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = false)
                graphRepo.ensureLoadedForToday()
                graphRepo.searchStopGroups("", limit = 1)
                val tomorrow = LocalDate.now(ZoneId.of("Europe/Warsaw")).plusDays(1)
                graphRepo.buildGraphForDate(tomorrow)
            }
        }
    }
}
