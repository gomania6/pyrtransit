package pl.poznan.pyrtransit.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import pl.poznan.pyrtransit.config.AppConfig
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class UserLocation(
    val latitude: Double,
    val longitude: Double,
    val isFallbackCenter: Boolean = false
)

sealed interface GpsReadiness {
    data object Ready : GpsReadiness
    data object PermissionMissing : GpsReadiness
    data class SettingsResolvable(val exception: ResolvableApiException) : GpsReadiness
    data object Disabled : GpsReadiness
}

sealed interface StrictLocationResult {
    data class Success(val location: UserLocation) : StrictLocationResult
    data object PermissionMissing : StrictLocationResult
    data object LocationDisabled : StrictLocationResult
    data object Unavailable : StrictLocationResult
}

class LocationProvider(private val context: Context) {

    @Volatile
    var preferHighAccuracy: Boolean = true

    internal fun effectivePriority(isOnline: Boolean = isNetworkConnected()): Int =
        resolvePriority(preferHighAccuracy = preferHighAccuracy, isOnline = isOnline)

    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    private val settingsClient by lazy {
        LocationServices.getSettingsClient(context)
    }

    private val activeCallbacks: MutableSet<LocationCallback> =
        Collections.synchronizedSet(HashSet())

    private val activePlatformListeners: MutableSet<LocationListener> =
        Collections.synchronizedSet(HashSet())

    @Volatile
    private var lastKnownLocation: UserLocation? = null

    @Volatile
    private var lastKnownLocationEpochMs: Long = 0L

    private fun rememberLocation(loc: UserLocation) {
        if (!loc.isFallbackCenter) {
            lastKnownLocation = loc
            lastKnownLocationEpochMs = System.currentTimeMillis()
        }
    }

    private fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * Мгновенно (0 мс) возвращает последнюю известную GPS-позицию из оперативной памяти,
     * если она моложе [maxAgeMs] (по умолчанию 3 мин). Не запускает Play Services / GPS.
     */
    fun getLastKnownLocationSync(maxAgeMs: Long = LOCATION_CACHE_TTL_MS): UserLocation? {
        val cached = lastKnownLocation ?: return null
        val age = (System.currentTimeMillis() - lastKnownLocationEpochMs).coerceAtLeast(0L)
        return if (age <= maxAgeMs) cached else null
    }

    /**
     * Поток GPS-обновлений в активном режиме с щадящим интервалом 3–5 секунд
     * и гарантированной отпиской при отмене (включая `ON_STOP`).
     * В офлайне или при сбое FusedLocationProvider параллельно подключает аппаратный GPS_PROVIDER.
     */
    @SuppressLint("MissingPermission")
    fun observeLocationUpdates(
        intervalMs: Long = ACTIVE_GPS_INTERVAL_MS,
        minIntervalMs: Long = ACTIVE_GPS_MIN_INTERVAL_MS
    ): Flow<UserLocation> = callbackFlow {
        if (!hasLocationPermission() || !isLocationEnabled()) {
            close()
            return@callbackFlow
        }
        val isOnline = isNetworkConnected()
        val safeInterval = intervalMs.coerceIn(3_000L, 10_000L)
        val request = LocationRequest.Builder(effectivePriority(isOnline), safeInterval)
            .setMinUpdateIntervalMillis(minIntervalMs.coerceAtLeast(3_000L))
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { loc ->
                    val userLoc = UserLocation(loc.latitude, loc.longitude, isFallbackCenter = false)
                    rememberLocation(userLoc)
                    trySend(userLoc)
                }
            }
        }
        activeCallbacks.add(callback)
        var fusedStarted = false
        runCatching {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
            fusedStarted = true
        }.onFailure {
            activeCallbacks.remove(callback)
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        var platformListener: LocationListener? = null
        val needPlatformGps = (!isOnline || !fusedStarted) &&
            lm != null &&
            hasFineLocationPermission() &&
            runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)

        if (needPlatformGps) {
            val platformLm = lm!!
            val listener = object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    val userLoc = UserLocation(loc.latitude, loc.longitude, isFallbackCenter = false)
                    rememberLocation(userLoc)
                    trySend(userLoc)
                }
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }
            activePlatformListeners.add(listener)
            runCatching {
                platformLm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    safeInterval,
                    0f,
                    listener,
                    Looper.getMainLooper()
                )
                platformListener = listener
            }.onFailure {
                activePlatformListeners.remove(listener)
            }
        }

        if (!fusedStarted && platformListener == null) {
            close()
            return@callbackFlow
        }

        awaitClose {
            activeCallbacks.remove(callback)
            runCatching { fusedClient.removeLocationUpdates(callback) }
            platformListener?.let { listener ->
                activePlatformListeners.remove(listener)
                runCatching { lm?.removeUpdates(listener) }
            }
        }
    }

    /**
     * Немедленно отписывает все активные UI-слушатели FusedLocationProvider и LocationManager (вызывается в `ON_STOP`).
     */
    fun stopAllActiveUpdates() {
        val snapshot = synchronized(activeCallbacks) {
            val copy = activeCallbacks.toList()
            activeCallbacks.clear()
            copy
        }
        for (cb in snapshot) {
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        val platformSnapshot = synchronized(activePlatformListeners) {
            val copy = activePlatformListeners.toList()
            activePlatformListeners.clear()
            copy
        }
        if (platformSnapshot.isNotEmpty()) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            for (listener in platformSnapshot) {
                runCatching { lm?.removeUpdates(listener) }
            }
        }
    }

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(): Boolean {
        val fine = hasFineLocationPermission()
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        if (runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(false)) return true
        if (runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) return true
        if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
        ) {
            return true
        }
        return false
    }

    /**
     * Проверяет наличие разрешений и активность системного модуля геолокации.
     * Если системная геолокация уже включена ([isLocationEnabled]), сразу возвращает [GpsReadiness.Ready]
     * без вызова Play Services [SettingsClient] — иначе при отключённой «Точности геолокации Google»
     * или без интернета Play Services ошибочно просит «включить GPS», хотя GPS уже активен.
     */
    suspend fun checkGpsReadiness(): GpsReadiness {
        if (!hasLocationPermission()) {
            return GpsReadiness.PermissionMissing
        }
        if (isLocationEnabled()) {
            return GpsReadiness.Ready
        }
        val req = LocationRequest.Builder(effectivePriority(), ACTIVE_GPS_INTERVAL_MS)
            .setMinUpdateIntervalMillis(ACTIVE_GPS_MIN_INTERVAL_MS)
            .build()
        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(req)
            .setAlwaysShow(true)
            .build()
        return try {
            settingsClient.checkLocationSettings(settingsRequest).await()
            if (isLocationEnabled()) GpsReadiness.Ready else GpsReadiness.Disabled
        } catch (resolvable: ResolvableApiException) {
            if (isLocationEnabled()) GpsReadiness.Ready else GpsReadiness.SettingsResolvable(resolvable)
        } catch (_: Exception) {
            if (isLocationEnabled()) GpsReadiness.Ready else GpsReadiness.Disabled
        }
    }

    private fun isValidCoordinate(loc: Location): Boolean =
        loc.latitude != 0.0 || loc.longitude != 0.0

    @SuppressLint("MissingPermission")
    private fun getBestPlatformLastKnownLocation(): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (hasFineLocationPermission()) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        return providers.mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.filter(::isValidCoordinate)
            .maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private suspend fun getBestLastKnownLocation(): Location? {
        val fusedLast = runCatching {
            withTimeoutOrNull(400L) { fusedClient.lastLocation.await() }
        }.getOrNull()?.takeIf(::isValidCoordinate)
        val platformLast = getBestPlatformLastKnownLocation()
        return when {
            fusedLast != null && platformLast != null ->
                if (platformLast.time > fusedLast.time) platformLast else fusedLast
            else -> fusedLast ?: platformLast
        }
    }

    /**
     * Параллельно запрашивает актуальную позицию изо всех доступных источников:
     * 1) Play Services `getCurrentLocation` + активный одноразовый `requestLocationUpdates`
     *    (будит GNSS-приёмник на устройствах, где `getCurrentLocation` сразу отдаёт `null`);
     * 2) Нативный `LocationManager` (`GPS_PROVIDER`, `FUSED_PROVIDER` на Android 12+, `NETWORK_PROVIDER`).
     * Первый полученный валидный fix немедленно отменяет все остальные запросы.
     */
    @SuppressLint("MissingPermission")
    private suspend fun requestFreshLocation(
        timeoutMs: Long,
        priority: Int
    ): Location? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val completed = AtomicBoolean(false)
            val fusedCts = CancellationTokenSource()
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val platformListeners = Collections.synchronizedList(mutableListOf<LocationListener>())
            var activeFusedCallback: LocationCallback? = null

            fun cancelAll() {
                runCatching { fusedCts.cancel() }
                activeFusedCallback?.let { cb ->
                    activeFusedCallback = null
                    runCatching { fusedClient.removeLocationUpdates(cb) }
                }
                val listenersSnapshot = synchronized(platformListeners) {
                    val copy = platformListeners.toList()
                    platformListeners.clear()
                    copy
                }
                if (lm != null) {
                    for (listener in listenersSnapshot) {
                        runCatching { lm.removeUpdates(listener) }
                    }
                }
            }

            fun onSuccess(loc: Location) {
                if (!isValidCoordinate(loc)) return
                if (completed.compareAndSet(false, true)) {
                    cancelAll()
                    cont.resume(loc)
                }
            }

            cont.invokeOnCancellation {
                completed.set(true)
                cancelAll()
            }

            val enabledPlatformProviders = if (lm != null) {
                buildList {
                    if (hasFineLocationPermission() &&
                        runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
                    ) {
                        add(LocationManager.GPS_PROVIDER)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
                    ) {
                        add(LocationManager.FUSED_PROVIDER)
                    }
                    if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                        add(LocationManager.NETWORK_PROVIDER)
                    }
                }
            } else {
                emptyList()
            }

            // 1a) Play Services CurrentLocationRequest
            runCatching {
                val currentReq = CurrentLocationRequest.Builder()
                    .setPriority(priority)
                    .setGranularity(Granularity.GRANULARITY_PERMISSION_LEVEL)
                    .setDurationMillis(timeoutMs)
                    .setMaxUpdateAgeMillis(LOCATION_CACHE_TTL_MS)
                    .build()
                fusedClient.getCurrentLocation(currentReq, fusedCts.token)
                    .addOnSuccessListener { loc ->
                        if (loc != null) onSuccess(loc)
                    }
            }

            // 1b) Активный одноразовый запрос через FusedLocationProvider (будит GPS на холодном старте)
            runCatching {
                val singleReq = LocationRequest.Builder(priority, 1_000L)
                    .setMinUpdateIntervalMillis(500L)
                    .setMaxUpdates(1)
                    .setDurationMillis(timeoutMs)
                    .setWaitForAccurateLocation(false)
                    .build()
                val cb = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        result.lastLocation?.let(::onSuccess)
                    }
                }
                activeFusedCallback = cb
                fusedClient.requestLocationUpdates(singleReq, cb, Looper.getMainLooper())
            }

            // 2) Нативный LocationManager (GPS_PROVIDER + FUSED_PROVIDER + NETWORK_PROVIDER)
            if (lm != null) {
                for (provider in enabledPlatformProviders) {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(loc: Location) {
                            onSuccess(loc)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(p: String?, status: Int, extras: Bundle?) = Unit
                        override fun onProviderEnabled(p: String) = Unit
                        override fun onProviderDisabled(p: String) = Unit
                    }
                    platformListeners.add(listener)
                    runCatching {
                        lm.requestLocationUpdates(
                            provider,
                            500L,
                            0f,
                            listener,
                            Looper.getMainLooper()
                        )
                    }.onFailure {
                        platformListeners.remove(listener)
                    }
                }
            }
        }
    }

    /**
     * Жёсткий запрос актуальных GPS-координат БЕЗ тихого отката на Rondo Kaponiera.
     * Если нет разрешений или GPS отключён — возвращает соответствующий статус ошибки.
     * При выключенном интернете автоматически увеличивает таймаут для холодного/тёплого
     * захвата спутников и опрашивает аппаратный [LocationManager.GPS_PROVIDER].
     */
    @SuppressLint("MissingPermission")
    suspend fun getStrictCurrentLocation(): StrictLocationResult {
        if (!hasLocationPermission()) {
            return StrictLocationResult.PermissionMissing
        }
        if (!isLocationEnabled()) {
            return StrictLocationResult.LocationDisabled
        }
        val cached = lastKnownLocation
        if (cached != null && (System.currentTimeMillis() - lastKnownLocationEpochMs) < LOCATION_CACHE_TTL_MS) {
            return StrictLocationResult.Success(cached)
        }
        return try {
            val last = getBestLastKnownLocation()
            if (last != null && (System.currentTimeMillis() - last.time) < LOCATION_CACHE_TTL_MS) {
                val resolved = UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
                rememberLocation(resolved)
                return StrictLocationResult.Success(resolved)
            }
            val isOnline = isNetworkConnected()
            val timeoutMs = computeFreshFixTimeoutMs(
                isOnline = isOnline,
                hasFallbackLastLocation = last != null || cached != null
            )
            val fresh = requestFreshLocation(
                timeoutMs = timeoutMs,
                priority = effectivePriority(isOnline)
            )
            when {
                fresh != null -> {
                    val resolved = UserLocation(fresh.latitude, fresh.longitude, isFallbackCenter = false)
                    rememberLocation(resolved)
                    StrictLocationResult.Success(resolved)
                }
                last != null -> {
                    val resolved = UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
                    rememberLocation(resolved)
                    StrictLocationResult.Success(resolved)
                }
                cached != null -> StrictLocationResult.Success(cached)
                else -> StrictLocationResult.Unavailable
            }
        } catch (_: Exception) {
            cached?.let { StrictLocationResult.Success(it) } ?: StrictLocationResult.Unavailable
        }
    }

    /**
     * Активно запрашивает свежую GPS-позицию (с поддержкой офлайн-спутникового fix),
     * при таймауте использует lastLocation или центр Познани.
     */
    @SuppressLint("MissingPermission")
    suspend fun getFreshOrFallbackLocation(): UserLocation {
        if (!hasLocationPermission()) {
            return fallbackLocation()
        }
        val cached = lastKnownLocation
        if (cached != null && (System.currentTimeMillis() - lastKnownLocationEpochMs) < 30_000L) {
            return cached
        }
        return try {
            val isOnline = isNetworkConnected()
            val timeoutMs = if (isOnline) STRICT_GPS_TIMEOUT_MS else OFFLINE_GPS_TIMEOUT_MS
            val fresh = if (isLocationEnabled()) {
                requestFreshLocation(timeoutMs = timeoutMs, priority = effectivePriority(isOnline))
            } else {
                null
            }
            if (fresh != null) {
                UserLocation(fresh.latitude, fresh.longitude, isFallbackCenter = false).also(::rememberLocation)
            } else {
                val last = getBestLastKnownLocation()
                if (last != null) {
                    UserLocation(last.latitude, last.longitude, isFallbackCenter = false).also(::rememberLocation)
                } else {
                    cached ?: fallbackLocation()
                }
            }
        } catch (_: Exception) {
            cached ?: fallbackLocation()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentOrFallbackLocation(): UserLocation {
        if (!hasLocationPermission()) {
            return fallbackLocation()
        }
        val cached = lastKnownLocation
        if (cached != null && (System.currentTimeMillis() - lastKnownLocationEpochMs) < LOCATION_CACHE_TTL_MS) {
            return cached
        }
        return try {
            val last = getBestLastKnownLocation()
            if (last != null && (System.currentTimeMillis() - last.time) < LOCATION_CACHE_TTL_MS) {
                UserLocation(last.latitude, last.longitude, isFallbackCenter = false).also(::rememberLocation)
            } else {
                val isOnline = isNetworkConnected()
                val timeoutMs = computeFreshFixTimeoutMs(
                    isOnline = isOnline,
                    hasFallbackLastLocation = last != null || cached != null
                )
                val fresh = if (isLocationEnabled()) {
                    requestFreshLocation(timeoutMs = timeoutMs, priority = effectivePriority(isOnline))
                } else {
                    null
                }
                when {
                    fresh != null -> UserLocation(fresh.latitude, fresh.longitude, isFallbackCenter = false).also(::rememberLocation)
                    last != null -> UserLocation(last.latitude, last.longitude, isFallbackCenter = false).also(::rememberLocation)
                    cached != null -> cached
                    else -> fallbackLocation()
                }
            }
        } catch (_: Exception) {
            cached ?: fallbackLocation()
        }
    }

    private fun fallbackLocation() = UserLocation(
        latitude = AppConfig.POZNAN_CENTER_LAT,
        longitude = AppConfig.POZNAN_CENTER_LON,
        isFallbackCenter = true
    )

    companion object {
        const val ACTIVE_GPS_INTERVAL_MS = 4_000L
        const val ACTIVE_GPS_MIN_INTERVAL_MS = 3_000L
        const val STRICT_GPS_TIMEOUT_MS = 1_500L
        const val ONLINE_COLD_GPS_TIMEOUT_MS = 6_000L
        const val OFFLINE_GPS_TIMEOUT_MS = 12_000L
        const val LOCATION_CACHE_TTL_MS = 180_000L

        internal fun computeFreshFixTimeoutMs(
            isOnline: Boolean,
            hasFallbackLastLocation: Boolean
        ): Long = when {
            !isOnline -> OFFLINE_GPS_TIMEOUT_MS
            hasFallbackLastLocation -> STRICT_GPS_TIMEOUT_MS
            else -> ONLINE_COLD_GPS_TIMEOUT_MS
        }

        internal fun resolvePriority(
            preferHighAccuracy: Boolean,
            isOnline: Boolean
        ): Int = if (!isOnline || preferHighAccuracy) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
    }
}
