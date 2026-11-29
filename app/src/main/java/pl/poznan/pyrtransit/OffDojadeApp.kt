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

        // Заранее прогреваем граф RAPTOR (на сегодня и на завтра) и кэш остановок сразу при старте процесса,
        // чтобы первый поиск (включая вечерний/завтрашний) срабатывал мгновенно
        val graphRepo: TransitGraphRepository = get()
        appScope.launch {
            runCatching {
                graphRepo.ensureLoadedForToday()
                graphRepo.searchStopGroups("", limit = 1)
                val tomorrow = LocalDate.now(ZoneId.of("Europe/Warsaw")).plusDays(1)
                graphRepo.buildGraphForDate(tomorrow)
            }
        }
    }
}
