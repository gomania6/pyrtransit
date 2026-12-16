package pl.poznan.pyrtransit.data.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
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
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripNotificationSettings
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.navigation.DeviceLocationSample
import pl.poznan.pyrtransit.domain.navigation.LiveRerouteEngine
import pl.poznan.pyrtransit.domain.navigation.NavigationState
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import pl.poznan.pyrtransit.domain.navigation.ScoutCorridorAnalyzer
import pl.poznan.pyrtransit.domain.navigation.TripNavigationStateMachine
import pl.poznan.pyrtransit.domain.navigation.TripPhase
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.ui.localization.AppStrings
import pl.poznan.pyrtransit.ui.localization.navCountdownText
import pl.poznan.pyrtransit.ui.localization.navExitAlertBody
import pl.poznan.pyrtransit.ui.localization.navExitAlertTitle
import pl.poznan.pyrtransit.ui.localization.navNotifBoardingIn
import pl.poznan.pyrtransit.ui.localization.navNotifExitNext
import pl.poznan.pyrtransit.ui.localization.navNotifModePrefix
import pl.poznan.pyrtransit.ui.localization.navNotifStopsLeft
import pl.poznan.pyrtransit.ui.localization.navNotifWalkToTarget
import pl.poznan.pyrtransit.ui.localization.navPhaseTitle
import pl.poznan.pyrtransit.ui.localization.navRerouteQuestion
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground-сервис активного сопровождения поездки «Еду» (Live Navigation & Virtual Rider):
 * - Управляет жизненным циклом поездки через [TripNavigationStateMachine] без автоматического сброса трассы.
 * - Динамически включает/отключает `FusedLocationProviderClient` по профилю [PowerTrackingMode]
 *   (Экономный / Сбалансированный / Точный) с пробуждением GPS за 60–90 с до выхода (ECO) или < 900 м (BALANCED).
 * - Предоставляет быстрый переключатель энергорежима прямо в шторке уведомления.
 * - Мониторит срывы стыковок и ранний перехват рейсов через [LiveRerouteEngine].
 * - Сохраняет ускоренные пешие подходы («народные тропы») в Room через [WalkShortcutRepository].
 */
class TripTrackingService : Service() {

    private val transitGraphRepository: TransitGraphRepository by inject()
    private val realtimeRepository: RealtimeRepository by inject()
    private val preferencesRepository: PreferencesRepository by inject()
    private val locationProvider: LocationProvider by inject()
    private val stateMachine: TripNavigationStateMachine by inject()
    private val liveRerouteEngine: LiveRerouteEngine by inject()
    private val walkShortcutRepository: WalkShortcutRepository by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var trackingJob: Job? = null
    private var settingsJob: Job? = null

    private val fusedLocationClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    @Volatile
    private var latestDeviceLocation: Location? = null

    @Volatile
    private var currentGpsMode: GpsPollingMode = GpsPollingMode.OFF

    @Volatile
    private var platformGpsActive: Boolean = false

    private val platformLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            latestDeviceLocation = location
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    @Volatile
    private var currentNotificationSettings: TripNotificationSettings = TripNotificationSettings()

    @Volatile
    private var currentTripSettings: TripSettings = TripSettings()

    @Volatile
    private var currentStrings: AppStrings = stringsFor(
        pl.poznan.pyrtransit.domain.model.AppLanguage.SYSTEM,
        java.util.Locale.getDefault(),
        pl.poznan.pyrtransit.domain.model.AppVisualStyle.ORIGINAL
    )

    @Volatile
    private var currentFinishLabel: String = currentStrings.finishTripAction

    private val shapeCache = ConcurrentHashMap<String, List<Pair<Double, Double>>>()
    private val scoutCorridorAnalyzer = ScoutCorridorAnalyzer()
    private var lastRerouteCheckMs: Long = 0L
    private var lastRerouteVibratedReason: String? = null
    private var lastNotificationUpdateMs: Long = 0L

    private enum class GpsPollingMode {
        OFF,
        BALANCED,
        HIGH_ACCURACY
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
        when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                return START_NOT_STICKY
            }
            ACTION_CYCLE_POWER_MODE -> {
                val nextMode = stateMachine.state.value.powerMode.next()
                stateMachine.setPowerMode(nextMode)
                serviceScope.launch {
                    preferencesRepository.setPowerTrackingMode(nextMode)
                }
                val nav = stateMachine.state.value
                syncGpsWithState(nav)
                if (nav.isActive) {
                    postActiveNotification(nav)
                }
                return START_STICKY
            }
        }

        TripNotificationManager.ensureChannels(this)

        val journey = transitGraphRepository.selectedJourney.value ?: stateMachine.state.value.journey
        if (journey == null) {
            startForegroundCompat(TripNotificationManager.buildFallbackNotification(this))
            stopTracking()
            return START_NOT_STICKY
        }

        val currentState = stateMachine.state.value
        if (!currentState.isActive || currentState.journey?.id != journey.id) {
            latestDeviceLocation = null
            shapeCache.clear()
            scoutCorridorAnalyzer.reset()
            lastRerouteVibratedReason = null
            stateMachine.startTrip(
                journey = journey,
                powerMode = currentState.powerMode,
                nowMillis = System.currentTimeMillis()
            )
        }
        _trackedJourneyId.value = journey.id

        settingsJob?.cancel()
        settingsJob = serviceScope.launch {
            preferencesRepository.appSettings.collect { appSettings ->
                currentNotificationSettings = appSettings.tripNotifications
                currentTripSettings = appSettings.tripSettings
                val modeChanged = appSettings.powerTrackingMode != stateMachine.state.value.powerMode
                if (modeChanged) {
                    stateMachine.setPowerMode(appSettings.powerTrackingMode)
                    val updatedNav = stateMachine.state.value
                    syncGpsWithState(updatedNav)
                    if (updatedNav.isActive) {
                        postActiveNotification(updatedNav)
                    }
                }
                val cfgLocales = resources.configuration.locales
                val sysLocale = if (!cfgLocales.isEmpty) cfgLocales[0] else java.util.Locale.getDefault()
                val resolvedStrings = stringsFor(
                    appSettings.language,
                    sysLocale,
                    appSettings.visualStyle
                )
                currentStrings = resolvedStrings
                currentFinishLabel = resolvedStrings.finishTripAction
            }
        }

        val initialNav = stateMachine.state.value
        startForegroundCompat(buildActiveNotification(initialNav))
        syncGpsWithState(initialNav)

        trackingJob?.cancel()
        trackingJob = serviceScope.launch {
            var lastBgRtPollMs = 0L
            while (isActive) {
                val navBefore = stateMachine.state.value
                val activeJourney = navBefore.journey
                if (!navBefore.isActive || activeJourney == null) {
                    stopTracking()
                    break
                }

                val nowMs = System.currentTimeMillis()
                val isNetAvailable = isNetworkConnected()

                // В фоне опрашиваем GTFS-RT каждые 25 сек для трекера борта и контроля пересадок
                if (!realtimeRepository.isAppInForeground &&
                    isNetAvailable &&
                    (nowMs - lastBgRtPollMs) >= BACKGROUND_RT_POLL_INTERVAL_MS
                ) {
                    runCatching { realtimeRepository.refreshOnce() }
                    lastBgRtPollMs = System.currentTimeMillis()
                }

                val currentLeg = activeJourney.transitLegs.getOrNull(navBefore.currentTransitLegIndex)
                val shapePts = if (currentLeg != null && currentLeg.shapeId.isNotBlank()) {
                    shapeCache[currentLeg.shapeId] ?: run {
                        val loaded = runCatching {
                            transitGraphRepository.getShapePoints(currentLeg.shapeId).map { it.lat to it.lon }
                        }.getOrDefault(emptyList())
                        if (loaded.isNotEmpty()) shapeCache[currentLeg.shapeId] = loaded
                        loaded
                    }
                } else {
                    emptyList()
                }

                val vehicles = if (activeJourney.isFutureDay) emptyList() else realtimeRepository.vehicles.value
                if (vehicles.isNotEmpty()) {
                    scoutCorridorAnalyzer.recordSnapshot(
                        vehicles = vehicles,
                        delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                        nowMillis = nowMs
                    )
                }
                val matchedVehicle = if (currentLeg != null) {
                    DepartureStatusResolver.findVehicleForLeg(currentLeg, vehicles)
                        ?: vehicles.firstOrNull { v ->
                            currentLeg.tripId.contains('_') &&
                                v.tripId?.substringAfter('_', "") == currentLeg.tripId.substringAfter('_', "")
                        }
                        ?: navBefore.trackedVehicleId?.let { id ->
                            vehicles.firstOrNull { it.vehicleId == id }
                        }
                } else {
                    null
                }

                val tripDelaySec = if (currentLeg != null && !activeJourney.isFutureDay) {
                    realtimeRepository.getDelayForStop(currentLeg.tripId, currentLeg.alightingStop.stopId)
                        ?: realtimeRepository.getDelayForStop(currentLeg.tripId, currentLeg.boardingStop.stopId)
                } else {
                    null
                }

                val devSample = latestDeviceLocation
                    ?.takeIf { (nowMs - it.time) in 0..MAX_DEVICE_LOC_AGE_MS }
                    ?.let { loc ->
                        DeviceLocationSample(
                            latitude = loc.latitude,
                            longitude = loc.longitude,
                            speedMps = if (loc.hasSpeed()) loc.speed else null,
                            bearingDeg = if (loc.hasBearing()) loc.bearing else null,
                            accuracyMeters = if (loc.hasAccuracy()) loc.accuracy else null,
                            timestampMs = loc.time
                        )
                    }

                val nowSec = alignedNowSec(activeJourney)
                val nav = stateMachine.onTick(
                    nowMillis = nowMs,
                    nowSec = nowSec,
                    deviceLocation = devSample,
                    matchedVehicle = matchedVehicle,
                    shapePoints = shapePts,
                    tripDelaySec = tripDelaySec,
                    isNetworkAvailable = isNetAvailable,
                    alertStopsBefore = currentNotificationSettings.alertStopsBefore
                )

                _trackedJourneyId.value = nav.journey?.id

                // Сохраняем ускоренный пеший подход («народную тропу») в Room
                stateMachine.consumeCompletedWalkApproach()?.let { completedApproach ->
                    launch {
                        runCatching { walkShortcutRepository.recordApproach(completedApproach, nowMs) }
                    }
                }

                // Синхронизируем FusedLocationProviderClient с профилем энергопотребления
                syncGpsWithState(nav)

                // Heads-Up оповещение перед выходом/пересадкой
                nav.exitAlertLegIndex?.let { alertIdx ->
                    val alertLeg = activeJourney.transitLegs.getOrNull(alertIdx)
                    val nextLeg = activeJourney.transitLegs.getOrNull(alertIdx + 1)
                    if (alertLeg != null) {
                        val s = currentStrings
                        val alertTitle = s.navExitAlertTitle(
                            stopName = alertLeg.alightingStop.stopName,
                            hasNextLeg = nextLeg != null
                        )
                        val alertBody = s.navExitAlertBody(
                            route = alertLeg.routeShortName,
                            stopsLeft = nav.stopsRemaining.coerceAtLeast(1),
                            stopName = alertLeg.alightingStop.stopName,
                            nextRoute = nextLeg?.routeShortName
                        )
                        TripNotificationManager.postExitAlert(
                            context = this@TripTrackingService,
                            title = alertTitle,
                            shortText = alertBody,
                            settings = currentNotificationSettings
                        )
                    }
                }

                // Периодическая проверка срыва стыковок и раннего перехвата (раз в 12 сек или мгновенно при досрочном выходе)
                val earlyExitJustTriggered = nav.earlyExitDetected && !navBefore.earlyExitDetected
                if (earlyExitJustTriggered ||
                    ((nowMs - lastRerouteCheckMs) >= REROUTE_CHECK_INTERVAL_MS && !activeJourney.isFutureDay)
                ) {
                    lastRerouteCheckMs = nowMs
                    runDisruptionAndInterceptChecks(nav, vehicles, nowMs, nowSec)
                }

                // Обновляем постоянное уведомление (не чаще раза в 4 сек, чтобы не перегружать SystemUI)
                if ((nowMs - lastNotificationUpdateMs) >= NOTIFICATION_MIN_UPDATE_MS ||
                    nav.phase != navBefore.phase
                ) {
                    lastNotificationUpdateMs = nowMs
                    postActiveNotification(nav)
                }

                val loopDelayMs = when {
                    realtimeRepository.isAppInForeground -> FOREGROUND_TICK_MS
                    nav.gpsRequired -> BACKGROUND_ACTIVE_GPS_TICK_MS
                    else -> BACKGROUND_VIRTUAL_RIDER_TICK_MS
                }
                delay(loopDelayMs)
            }
        }

        return START_STICKY
    }

    private suspend fun runDisruptionAndInterceptChecks(
        nav: NavigationState,
        vehicles: List<pl.poznan.pyrtransit.data.realtime.LiveVehicle>,
        nowMs: Long,
        nowSec: Int
    ) {
        val schedule = transitGraphRepository.graph.value ?: return
        val delaysSnapshot = HashMap(realtimeRepository.tripDelaysSec)

        if (nav.phase == TripPhase.WAITING_AT_STOP || nav.phase == TripPhase.ON_BOARD) {
            val disruption = liveRerouteEngine.detectDisruption(
                state = nav,
                vehicles = vehicles,
                delayLookup = { tripId, stopId -> realtimeRepository.getDelayForStop(tripId, stopId) },
                tripSettings = currentTripSettings,
                scoutAnalyzer = scoutCorridorAnalyzer,
                nowMillis = nowMs
            )
            if (disruption != null) {
                val proposal = liveRerouteEngine.buildRerouteProposal(
                    state = nav,
                    schedule = schedule,
                    nowMillis = nowMs,
                    nowSec = nowSec,
                    tripDelays = delaysSnapshot,
                    tripSettings = currentTripSettings,
                    reason = disruption.reason,
                    isCritical = disruption.isCritical,
                    affectedRouteShortName = disruption.affectedRouteShortName,
                    delayMinutes = disruption.delayMinutes,
                    connectingRouteShortName = disruption.connectingRouteShortName,
                    transferStopName = disruption.transferStopName
                )
                if (proposal != null) {
                    stateMachine.setRerouteProposal(proposal)
                    val reasonKey = "${proposal.reason}_${proposal.anchorStopName}_${proposal.affectedRouteShortName}"
                    if (proposal.isCritical && reasonKey != lastRerouteVibratedReason) {
                        lastRerouteVibratedReason = reasonKey
                        if (currentNotificationSettings.vibrationEnabled) {
                            TripNotificationManager.triggerRerouteVibration(this@TripTrackingService)
                        }
                    }
                }
            } else {
                stateMachine.dismissRerouteProposal()
            }
        } else if (nav.phase == TripPhase.WALKING_TO_STOP) {
            stateMachine.dismissRerouteProposal()
            val intercept = liveRerouteEngine.detectEarlyIntercept(
                state = nav,
                schedule = schedule,
                nowMillis = nowMs,
                nowSec = nowSec,
                tripDelays = delaysSnapshot,
                tripSettings = currentTripSettings
            )
            if (intercept != null) {
                stateMachine.setEarlyIntercept(intercept)
            }
        } else {
            stateMachine.dismissRerouteProposal()
        }
    }

    @SuppressLint("MissingPermission")
    private fun syncGpsWithState(nav: NavigationState) {
        if (!nav.isActive || !nav.gpsRequired ||
            !locationProvider.hasLocationPermission() ||
            !locationProvider.isLocationEnabled()
        ) {
            stopLocationUpdates()
            return
        }

        val isOnline = isNetworkConnected()
        val desiredMode = if (nav.gpsHighAccuracy || !isOnline) {
            GpsPollingMode.HIGH_ACCURACY
        } else {
            GpsPollingMode.BALANCED
        }
        val needPlatformGps = !isOnline
        if (desiredMode == currentGpsMode && platformGpsActive == needPlatformGps) return

        stopLocationUpdates()
        val request = when (desiredMode) {
            GpsPollingMode.HIGH_ACCURACY -> LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                HIGH_ACCURACY_GPS_INTERVAL_MS
            )
                .setMinUpdateIntervalMillis(500L)
                .setWaitForAccurateLocation(false)
                .build()

            GpsPollingMode.BALANCED -> LocationRequest.Builder(
                Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                BALANCED_GPS_INTERVAL_MS
            )
                .setMinUpdateIntervalMillis(1_500L)
                .setWaitForAccurateLocation(false)
                .build()

            GpsPollingMode.OFF -> return
        }

        var fusedOk = false
        runCatching {
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            )
            fusedOk = true
            currentGpsMode = desiredMode
        }

        if ((needPlatformGps || !fusedOk) && locationProvider.hasFineLocationPermission()) {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null && runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                runCatching {
                    val intervalMs = if (desiredMode == GpsPollingMode.HIGH_ACCURACY) {
                        HIGH_ACCURACY_GPS_INTERVAL_MS
                    } else {
                        BALANCED_GPS_INTERVAL_MS
                    }
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        intervalMs,
                        0f,
                        platformLocationListener,
                        Looper.getMainLooper()
                    )
                    platformGpsActive = true
                    if (currentGpsMode == GpsPollingMode.OFF) {
                        currentGpsMode = desiredMode
                    }
                }
            }
        }
    }

    private fun stopLocationUpdates() {
        if (currentGpsMode != GpsPollingMode.OFF) {
            runCatching { fusedLocationClient.removeLocationUpdates(locationCallback) }
            currentGpsMode = GpsPollingMode.OFF
        }
        if (platformGpsActive) {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            runCatching { lm?.removeUpdates(platformLocationListener) }
            platformGpsActive = false
        }
        latestDeviceLocation = null
    }

    private fun isNetworkConnected(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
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
        stateMachine.stopTrip()
        TripNotificationManager.cancelExitAlert(this)
        _trackedJourneyId.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopLocationUpdates()
        TripNotificationManager.cancelExitAlert(this)
        _trackedJourneyId.value = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun postActiveNotification(nav: NavigationState) {
        if (!OffDojadeNotifications.canPostNotifications(this)) return
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(TripNotificationManager.NOTIFICATION_ID_ACTIVE_TRIP, buildActiveNotification(nav))
        }
    }

    private fun buildActiveNotification(nav: NavigationState): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TripTrackingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cyclePowerIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, TripTrackingService::class.java).apply { action = ACTION_CYCLE_POWER_MODE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val s = currentStrings
        val modeLabel = s.navNotifModePrefix(nav.powerMode)
        val journey = nav.journey
        val currentLeg = journey?.transitLegs?.getOrNull(nav.currentTransitLegIndex)
        val nextLeg = journey?.transitLegs?.getOrNull(nav.currentTransitLegIndex + 1)
        val minsLabel = s.navCountdownText(nav.countdownMinutes)

        val title = when (nav.phase) {
            TripPhase.WALKING_TO_STOP -> "${s.navPhaseTitle(TripPhase.WALKING_TO_STOP)} • ${currentLeg?.boardingStop?.stopName.orEmpty()}"
            TripPhase.WAITING_AT_STOP -> "${currentLeg?.routeShortName ?: ""} → ${currentLeg?.headsign ?: ""}"
            TripPhase.ON_BOARD -> "${currentLeg?.routeShortName ?: ""} → ${currentLeg?.headsign ?: ""}"
            TripPhase.TRANSFER_WALK -> "${s.navPhaseTitle(TripPhase.TRANSFER_WALK)} • ${currentLeg?.routeShortName.orEmpty()}"
            TripPhase.FINAL_WALK -> s.navPhaseTitle(TripPhase.FINAL_WALK)
            TripPhase.COMPLETED -> s.navPhaseTitle(TripPhase.COMPLETED)
        }.trim().trimEnd('•').trim()

        val shortText = when (nav.phase) {
            TripPhase.WALKING_TO_STOP -> {
                val dist = nav.distanceToTargetMeters?.toInt() ?: 0
                s.navNotifWalkToTarget(dist, minsLabel)
            }
            TripPhase.WAITING_AT_STOP -> {
                s.navNotifBoardingIn(minsLabel, nav.waitingVehicleDistanceMeters?.toInt())
            }
            TripPhase.ON_BOARD -> {
                val alightName = currentLeg?.alightingStop?.stopName.orEmpty()
                if (nav.stopsRemaining <= 1) {
                    s.navNotifExitNext(alightName, nextLeg?.routeShortName)
                } else {
                    s.navNotifStopsLeft(nav.stopsRemaining, minsLabel, alightName)
                }
            }
            TripPhase.TRANSFER_WALK -> {
                val dist = nav.distanceToTargetMeters?.toInt() ?: 0
                s.navNotifWalkToTarget(dist, minsLabel)
            }
            TripPhase.FINAL_WALK -> {
                val dist = nav.distanceToTargetMeters?.toInt() ?: 0
                s.navNotifWalkToTarget(dist, minsLabel)
            }
            TripPhase.COMPLETED -> s.navPhaseTitle(TripPhase.COMPLETED)
        }

        val expanded = buildString {
            append(shortText)
            append("\n").append(modeLabel)
            if (nav.rerouteProposal != null) {
                append(" • ").append(s.navRerouteQuestion)
            }
        }

        return TripNotificationManager.buildActiveTripNotification(
            context = this,
            title = title.ifBlank { "PyrTransit" },
            shortText = shortText,
            expandedText = expanded,
            progressPct = nav.progressPct,
            finishActionLabel = currentFinishLabel,
            stopIntent = stopIntent,
            settings = currentNotificationSettings,
            powerModeActionLabel = modeLabel,
            cyclePowerModeIntent = cyclePowerIntent
        )
    }

    companion object {
        private const val ACTION_START = "pl.poznan.pyrtransit.action.START_TRACKING"
        private const val ACTION_STOP = "pl.poznan.pyrtransit.action.STOP_TRACKING"
        private const val ACTION_CYCLE_POWER_MODE = "pl.poznan.pyrtransit.action.CYCLE_POWER_MODE"

        private const val HIGH_ACCURACY_GPS_INTERVAL_MS = 1_000L
        private const val BALANCED_GPS_INTERVAL_MS = 3_000L
        private const val MAX_DEVICE_LOC_AGE_MS = 90_000L
        private const val FOREGROUND_TICK_MS = 1_000L
        private const val BACKGROUND_ACTIVE_GPS_TICK_MS = 5_000L
        private const val BACKGROUND_VIRTUAL_RIDER_TICK_MS = 8_000L
        private const val BACKGROUND_RT_POLL_INTERVAL_MS = 25_000L
        private const val REROUTE_CHECK_INTERVAL_MS = 12_000L
        private const val NOTIFICATION_MIN_UPDATE_MS = 4_000L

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
