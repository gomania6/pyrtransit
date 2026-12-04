package pl.poznan.pyrtransit.data.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripNotificationSettings
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.time.LocalTime
import java.time.ZoneId
import java.util.Collections

/**
 * Foreground-сервис сопровождения поездки:
 * - Постоянное уведомление в канале `IMPORTANCE_LOW` (номер линии, направление, оставшиеся остановки, кнопка «Завершить»).
 * - Однократный Heads-Up сигнал перед выходом/пересадкой в канале `IMPORTANCE_HIGH` с двойной вибрацией
 *   и совместимостью со смарт-часами (Wear OS / Mi Band / Zepp / Garmin), срабатывающий за N остановок
 *   (1 или 2 из настроек) либо на дистанции < 400 м до целевой остановки.
 * - Адаптивный GPS: > 1.5 км -> `PRIORITY_BALANCED_POWER_ACCURACY` (раз в 12–15 сек);
 *   <= 1.5 км / финальный километр -> `PRIORITY_HIGH_ACCURACY` (раз в 3–5 сек).
 */
class TripTrackingService : Service() {

    private val transitGraphRepository: TransitGraphRepository by inject()
    private val realtimeRepository: RealtimeRepository by inject()
    private val preferencesRepository: PreferencesRepository by inject()
    private val locationProvider: LocationProvider by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var trackingJob: Job? = null
    private var settingsJob: Job? = null

    private val fusedLocationClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    @Volatile
    private var latestDeviceLocation: Location? = null

    @Volatile
    private var currentGpsMode: GpsPollingMode = GpsPollingMode.NONE

    @Volatile
    private var currentNotificationSettings: TripNotificationSettings = TripNotificationSettings()

    @Volatile
    private var currentFinishLabel: String = "Завершить"

    private val alertedLegIndices: MutableSet<Int> = Collections.synchronizedSet(HashSet())

    private enum class GpsPollingMode {
        NONE,
        BALANCED_FAR,
        HIGH_ACCURACY_NEAR
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { loc ->
                latestDeviceLocation = loc
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }

        TripNotificationManager.ensureChannels(this)

        val journey = transitGraphRepository.selectedJourney.value
        if (journey == null) {
            startForegroundCompat(TripNotificationManager.buildFallbackNotification(this))
            stopTracking()
            return START_NOT_STICKY
        }

        latestDeviceLocation = null
        alertedLegIndices.clear()
        _trackedJourneyId.value = journey.id

        settingsJob?.cancel()
        settingsJob = serviceScope.launch {
            preferencesRepository.appSettings.collect { appSettings ->
                currentNotificationSettings = appSettings.tripNotifications
                val cfgLocales = resources.configuration.locales
                val sysLocale = if (!cfgLocales.isEmpty) cfgLocales[0] else java.util.Locale.getDefault()
                currentFinishLabel = stringsFor(
                    appSettings.language,
                    sysLocale,
                    appSettings.visualStyle
                ).finishTripAction
            }
        }

        val initialEval = evaluateLiveTrip(
            journey = journey,
            vehicles = realtimeRepository.vehicles.value
        )
        val initialNotification = buildActiveNotification(initialEval)
        startForegroundCompat(initialNotification)

        updateAdaptiveGpsMode(initialEval.distanceToTargetStopMeters)

        trackingJob?.cancel()
        trackingJob = serviceScope.launch {
            var lastBgRtPollMs = 0L
            while (isActive) {
                val nowMs = System.currentTimeMillis()
                // Когда приложение на переднем плане, MainActivity уже опрашивает GTFS-RT.
                // В фоне опрашиваем GTFS-RT редко (раз в 50 сек), чтобы не расходовать ЦП и батарею.
                if (!realtimeRepository.isAppInForeground &&
                    (nowMs - lastBgRtPollMs) >= BACKGROUND_RT_POLL_INTERVAL_MS
                ) {
                    runCatching { realtimeRepository.refreshOnce() }
                    lastBgRtPollMs = System.currentTimeMillis()
                }

                val eval = evaluateLiveTrip(
                    journey = journey,
                    vehicles = realtimeRepository.vehicles.value
                )

                // Адаптивно переключаем режим GPS в зависимости от расстояния до целевой остановки
                updateAdaptiveGpsMode(eval.distanceToTargetStopMeters)

                // Обновляем постоянное уведомление поездки
                val activeNotification = buildActiveNotification(eval)
                if (OffDojadeNotifications.canPostNotifications(this@TripTrackingService)) {
                    runCatching {
                        NotificationManagerCompat.from(this@TripTrackingService)
                            .notify(TripNotificationManager.NOTIFICATION_ID_ACTIVE_TRIP, activeNotification)
                    }
                }

                // Однократный Heads-Up сигнал + вибрация перед пересадкой или выходом
                val exitAlert = eval.exitAlertCandidate
                if (exitAlert != null && alertedLegIndices.add(exitAlert.legIndex)) {
                    TripNotificationManager.postExitAlert(
                        context = this@TripTrackingService,
                        title = exitAlert.title,
                        shortText = exitAlert.text,
                        settings = currentNotificationSettings
                    )
                }

                // Автоматически останавливаем отслеживание после времени прибытия
                val nowAligned = alignedNowSec(journey)
                if (nowAligned > journey.arrivalTimeSec + 180 && nowAligned - journey.arrivalTimeSec < 3600) {
                    stopTracking()
                    break
                }
                val nextDelayMs = if (realtimeRepository.isAppInForeground) {
                    FOREGROUND_EVAL_INTERVAL_MS
                } else {
                    BACKGROUND_EVAL_INTERVAL_MS
                }
                delay(nextDelayMs)
            }
        }

        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun updateAdaptiveGpsMode(distanceToTargetMeters: Double?) {
        if (!locationProvider.hasLocationPermission() || !locationProvider.isLocationEnabled()) {
            stopLocationUpdates()
            return
        }
        val desiredMode = if (distanceToTargetMeters != null && distanceToTargetMeters <= HIGH_ACCURACY_THRESHOLD_METERS) {
            GpsPollingMode.HIGH_ACCURACY_NEAR
        } else {
            GpsPollingMode.BALANCED_FAR
        }
        if (desiredMode == currentGpsMode) return

        stopLocationUpdates()
        val request = when (desiredMode) {
            GpsPollingMode.BALANCED_FAR -> LocationRequest.Builder(
                Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                FAR_GPS_INTERVAL_MS
            )
                .setMinUpdateIntervalMillis(12_000L)
                .setWaitForAccurateLocation(false)
                .build()

            GpsPollingMode.HIGH_ACCURACY_NEAR -> LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                NEAR_GPS_INTERVAL_MS
            )
                .setMinUpdateIntervalMillis(3_000L)
                .setWaitForAccurateLocation(false)
                .build()

            GpsPollingMode.NONE -> return
        }

        runCatching {
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            )
            currentGpsMode = desiredMode
        }
    }

    private fun stopLocationUpdates() {
        if (currentGpsMode != GpsPollingMode.NONE) {
            runCatching { fusedLocationClient.removeLocationUpdates(locationCallback) }
            currentGpsMode = GpsPollingMode.NONE
        }
        latestDeviceLocation = null
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgsType = if (locationProvider.hasLocationPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            startForeground(
                TripNotificationManager.NOTIFICATION_ID_ACTIVE_TRIP,
                notification,
                fgsType
            )
        } else {
            startForeground(
                TripNotificationManager.NOTIFICATION_ID_ACTIVE_TRIP,
                notification
            )
        }
    }

    private fun alignedNowSec(journey: TransitJourney): Int {
        val nowSec = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
        if (journey.isFutureDay) {
            // Если поездка на будущий день в локальных секундах (< 24:00), сдвигаем текущее время на -24ч,
            // чтобы не считать будущую поездку уже завершённой.
            return if (journey.departureTimeSec < 86_400) nowSec - 86_400 else nowSec
        }
        if (journey.arrivalTimeSec >= 86_400 && nowSec < 6 * 3600) {
            return nowSec + 86_400
        }
        return nowSec
    }

    private fun stopTracking() {
        trackingJob?.cancel()
        trackingJob = null
        settingsJob?.cancel()
        settingsJob = null
        stopLocationUpdates()
        TripNotificationManager.cancelExitAlert(this)
        _trackedJourneyId.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopLocationUpdates()
        _trackedJourneyId.value = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildActiveNotification(eval: TripEvaluation): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TripTrackingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return TripNotificationManager.buildActiveTripNotification(
            context = this,
            title = eval.title,
            shortText = eval.shortText,
            expandedText = eval.expandedText,
            progressPct = eval.progressPct,
            finishActionLabel = currentFinishLabel,
            stopIntent = stopIntent,
            settings = currentNotificationSettings
        )
    }

    private data class ExitAlertCandidate(
        val legIndex: Int,
        val title: String,
        val text: String
    )

    private data class TripEvaluation(
        val title: String,
        val shortText: String,
        val expandedText: String,
        val progressPct: Int,
        val distanceToTargetStopMeters: Double?,
        val exitAlertCandidate: ExitAlertCandidate?
    )

    private fun evaluateLiveTrip(
        journey: TransitJourney,
        vehicles: List<LiveVehicle>
    ): TripEvaluation {
        val nowSec = alignedNowSec(journey)
        val transitLegs = journey.transitLegs
        val totalStart = journey.departureTimeSec
        val totalEnd = journey.arrivalTimeSec
        val totalSpan = (totalEnd - totalStart).coerceAtLeast(60)
        val progressPct = (((nowSec - totalStart).toFloat() / totalSpan.toFloat()) * 100f)
            .toInt()
            .coerceIn(0, 100)

        if (transitLegs.isEmpty()) {
            return TripEvaluation(
                title = "PyrTransit • Маршрут",
                shortText = "Следование по маршруту",
                expandedText = "Следование по маршруту",
                progressPct = progressPct,
                distanceToTargetStopMeters = null,
                exitAlertCandidate = null
            )
        }

        val activeVehicles = if (journey.isFutureDay) emptyList() else vehicles
        val alertStopsThreshold = currentNotificationSettings.alertStopsBefore.coerceIn(1, 2)
        val devLoc = latestDeviceLocation?.takeIf { loc ->
            val ageMs = System.currentTimeMillis() - loc.time
            ageMs in 0..120_000L
        }

        for ((idx, leg) in transitLegs.withIndex()) {
            val boardDelay = if (journey.isFutureDay) {
                0
            } else {
                realtimeRepository.getDelayForStop(leg.tripId, leg.boardingStop.stopId) ?: leg.delaySeconds
            }
            val alightDelay = if (journey.isFutureDay) {
                0
            } else {
                realtimeRepository.getDelayForStop(leg.tripId, leg.alightingStop.stopId) ?: boardDelay
            }
            val depSec = leg.boardingStop.scheduledTimeSec + boardDelay
            val arrSec = leg.alightingStop.scheduledTimeSec + alightDelay
            val nextLeg = transitLegs.getOrNull(idx + 1)
            val delayTag = if (boardDelay >= 60) " (+${boardDelay / 60} мин)" else ""

            val matchedVehicle = DepartureStatusResolver.findVehicleForLeg(leg, activeVehicles)
                ?: activeVehicles.firstOrNull { v ->
                    leg.tripId.contains('_') && v.tripId?.substringAfter('_', "") == leg.tripId.substringAfter('_', "")
                }

            // Расстояние до целевой остановки высадки (сначала по GPS телефона, иначе по GPS транспорта)
            val distToTargetMeters: Double? = when {
                devLoc != null -> GeoUtils.haversineMeters(
                    devLoc.latitude, devLoc.longitude,
                    leg.alightingStop.latitude, leg.alightingStop.longitude
                )
                matchedVehicle != null -> GeoUtils.haversineMeters(
                    matchedVehicle.latitude, matchedVehicle.longitude,
                    leg.alightingStop.latitude, leg.alightingStop.longitude
                )
                else -> null
            }

            // 1. Ещё не сели в этот транспорт
            if (nowSec < depSec) {
                val minsToBoard = ((depSec - nowSec) + 30) / 60
                val waitText = if (minsToBoard <= 0) "<1 мин" else "$minsToBoard мин"
                val title = "${leg.routeShortName} → ${leg.headsign}"
                val short = if (idx == 0) {
                    "Посадка через $waitText • ${leg.boardingStop.stopName}$delayTag"
                } else {
                    "Пересадка на ${leg.routeShortName} через $waitText (${leg.boardingStop.stopName})$delayTag"
                }
                val expanded = buildString {
                    append(short)
                    append("\nВыход: ${leg.alightingStop.stopName} (${TimeFormatUtils.formatClock(arrSec)})")
                }
                return TripEvaluation(
                    title = title,
                    shortText = short,
                    expandedText = expanded,
                    progressPct = progressPct,
                    distanceToTargetStopMeters = distToTargetMeters,
                    exitAlertCandidate = null
                )
            }

            // 2. Сейчас едем в этом транспорте
            if (nowSec <= arrSec) {
                val currentStopIdx = resolveCurrentStopIndex(leg, matchedVehicle, devLoc, nowSec, alightDelay)
                val currentStopName = leg.stops.getOrNull(currentStopIdx)?.stopName ?: leg.boardingStop.stopName
                val stopsRemaining = (leg.stops.lastIndex - currentStopIdx).coerceAtLeast(0)
                val minsRemaining = ((arrSec - nowSec) + 30) / 60

                val title = "${leg.routeShortName} → ${leg.headsign}"
                val actionLine = when {
                    stopsRemaining <= 1 && nextLeg != null ->
                        "Выход на следующей: ${leg.alightingStop.stopName} → ${nextLeg.routeShortName}"
                    stopsRemaining <= 1 ->
                        "Выход на следующей: ${leg.alightingStop.stopName}"
                    nextLeg != null ->
                        "Осталось $stopsRemaining ост. ($minsRemaining мин) → пересадка на ${nextLeg.routeShortName}"
                    else ->
                        "Осталось $stopsRemaining ост. ($minsRemaining мин) • ${leg.alightingStop.stopName}"
                }
                val liveTag = if (devLoc != null || matchedVehicle != null) "GPS • " else ""
                val expanded = buildString {
                    append("${liveTag}Сейчас: $currentStopName$delayTag")
                    append("\n$actionLine")
                }

                // Срабатывание Heads-Up уведомления: за N остановок (1 или 2) ИЛИ < 400 м до остановки выхода
                val withinStopThreshold = stopsRemaining in 1..alertStopsThreshold
                val withinDistanceThreshold = distToTargetMeters != null && distToTargetMeters < EXIT_ALERT_DISTANCE_METERS
                val exitCandidate = if (withinStopThreshold || withinDistanceThreshold) {
                    val alertTitle = if (nextLeg != null) {
                        "Скоро пересадка • ${leg.alightingStop.stopName}"
                    } else {
                        "Приготовьтесь к выходу • ${leg.alightingStop.stopName}"
                    }
                    val alertBody = if (nextLeg != null) {
                        "Линия ${leg.routeShortName}: выходите через $stopsRemaining ост. и пересаживайтесь на ${nextLeg.routeShortName}"
                    } else {
                        "Линия ${leg.routeShortName}: до конечной остановки ${leg.alightingStop.stopName} осталось $stopsRemaining ост."
                    }
                    ExitAlertCandidate(legIndex = idx, title = alertTitle, text = alertBody)
                } else {
                    null
                }

                return TripEvaluation(
                    title = title,
                    shortText = actionLine,
                    expandedText = expanded,
                    progressPct = progressPct,
                    distanceToTargetStopMeters = distToTargetMeters,
                    exitAlertCandidate = exitCandidate
                )
            }
        }

        val lastStop = transitLegs.last().alightingStop.stopName
        return TripEvaluation(
            title = "Прибытие • $lastStop",
            shortText = "Поездка завершена",
            expandedText = "Вы прибыли на остановку $lastStop",
            progressPct = 100,
            distanceToTargetStopMeters = 0.0,
            exitAlertCandidate = null
        )
    }

    private fun resolveCurrentStopIndex(
        leg: JourneyLeg.TransitLeg,
        vehicle: LiveVehicle?,
        deviceLocation: Location?,
        nowSec: Int,
        delaySec: Int
    ): Int {
        if (leg.stops.isEmpty()) return 0

        if (vehicle?.currentStopId != null) {
            val byId = leg.stops.indexOfFirst { it.stopId == vehicle.currentStopId }
            if (byId >= 0) return byId
        }

        val refLat: Double?
        val refLon: Double?
        if (deviceLocation != null) {
            refLat = deviceLocation.latitude
            refLon = deviceLocation.longitude
        } else if (vehicle != null) {
            refLat = vehicle.latitude
            refLon = vehicle.longitude
        } else {
            refLat = null
            refLon = null
        }

        if (refLat != null && refLon != null) {
            var bestIdx = 0
            var bestDist = Double.MAX_VALUE
            leg.stops.forEachIndexed { i, stop ->
                val d = GeoUtils.haversineMeters(refLat, refLon, stop.latitude, stop.longitude)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }
            if (bestDist <= 1_500.0) return bestIdx
        }

        var idx = 0
        for (i in leg.stops.indices) {
            val eff = leg.stops[i].scheduledTimeSec + delaySec
            if (nowSec >= eff) idx = i else break
        }
        return idx
    }

    companion object {
        private const val ACTION_START = "pl.poznan.pyrtransit.action.START_TRACKING"
        private const val ACTION_STOP = "pl.poznan.pyrtransit.action.STOP_TRACKING"

        private const val HIGH_ACCURACY_THRESHOLD_METERS = 1_500.0
        private const val EXIT_ALERT_DISTANCE_METERS = 400.0
        private const val FAR_GPS_INTERVAL_MS = 13_000L
        private const val NEAR_GPS_INTERVAL_MS = 4_000L
        private const val FOREGROUND_EVAL_INTERVAL_MS = 15_000L
        private const val BACKGROUND_EVAL_INTERVAL_MS = 25_000L
        private const val BACKGROUND_RT_POLL_INTERVAL_MS = 50_000L

        private val _trackedJourneyId = MutableStateFlow<String?>(null)
        val trackedJourneyId: StateFlow<String?> = _trackedJourneyId.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            _trackedJourneyId.value = null
            runCatching {
                context.stopService(Intent(context, TripTrackingService::class.java))
            }
        }
    }
}
