package pl.poznan.pyrtransit.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.common.NetworkUtils
import java.util.concurrent.atomic.AtomicBoolean

data class UserLocation(
    val latitude: Double,
    val longitude: Double,
    val isFallbackCenter: Boolean = false
)

sealed interface GpsReadiness {
    data object Ready : GpsReadiness
    data object PermissionMissing : GpsReadiness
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

    private val activeUiSubscriptions = mutableSetOf<() -> Unit>()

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

    private fun isNetworkConnected(): Boolean = NetworkUtils.hasInternetConnection(context)

    /**
     * Мгновенно (0 мс) возвращает последнюю известную GPS-позицию из оперативной памяти,
     * если она моложе [maxAgeMs] (по умолчанию 3 мин). Не запускает GPS.
     */
    fun getLastKnownLocationSync(maxAgeMs: Long = LOCATION_CACHE_TTL_MS): UserLocation? {
        val cached = lastKnownLocation ?: return null
        val age = (System.currentTimeMillis() - lastKnownLocationEpochMs).coerceAtLeast(0L)
        return if (age <= maxAgeMs) cached else null
    }

    // Service subscriptions must survive Activity.onStop.
    @SuppressLint("MissingPermission")
    internal fun subscribe(
        intervalMs: Long,
        minIntervalMs: Long,
        highAccuracy: Boolean,
        onLocation: (Location) -> Unit
    ): (() -> Unit)? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (!hasLocationPermission()) return null
        val providers = selectProviders(
            fine = hasFineLocationPermission(),
            highAccuracy = highAccuracy,
            enabled = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER,
                LocationManager.FUSED_PROVIDER).filterTo(mutableSetOf()) {
                runCatching { manager.isProviderEnabled(it) }.getOrDefault(false)
            },
            supportsFused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        )
        val request = LocationRequestCompat.Builder(intervalMs)
            .setMinUpdateIntervalMillis(minIntervalMs.coerceAtMost(intervalMs))
            .setQuality(if (highAccuracy) LocationRequestCompat.QUALITY_HIGH_ACCURACY
                        else LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY)
            .build()
        val active = AtomicBoolean(true)
        var previous: Location? = null
        val listener = LocationListenerCompat { fix ->
            if (!active.get() || !isValidCoordinate(fix)) return@LocationListenerCompat
            val last = previous
            if (last != null) {
                val age = fix.elapsedRealtimeNanos - last.elapsedRealtimeNanos
                if (age <= 0 || (age < 10_000_000_000L && fix.accuracy > last.accuracy * 2)) {
                    return@LocationListenerCompat
                }
            }
            previous = fix
            onLocation(fix)
        }
        var started = false
        for (provider in providers) {
            val registered = runCatching {
                LocationManagerCompat.requestLocationUpdates(
                    manager, provider, request, listener, Looper.getMainLooper()
                )
            }.isSuccess
            if (!registered) continue
            started = true
            if (provider == LocationManager.FUSED_PROVIDER || !highAccuracy) break
        }
        if (!started) return null
        return {
            if (active.getAndSet(false)) {
                runCatching { LocationManagerCompat.removeUpdates(manager, listener) }
            }
        }
    }

    private fun fixes(interval: Long, minimum: Long, high: Boolean, ui: Boolean): Flow<Location> =
        callbackFlow {
            val stop = subscribe(interval, minimum, high) { trySend(it) }
            if (stop == null) {
                close()
                return@callbackFlow
            }
            val cancel: () -> Unit = { stop(); close() }
            if (ui) synchronized(activeUiSubscriptions) { activeUiSubscriptions.add(cancel) }
            awaitClose {
                if (ui) synchronized(activeUiSubscriptions) { activeUiSubscriptions.remove(cancel) }
                stop()
            }
        }

    fun observeLocationUpdates(
        intervalMs: Long = ACTIVE_GPS_INTERVAL_MS,
        minIntervalMs: Long = ACTIVE_GPS_MIN_INTERVAL_MS
    ): Flow<UserLocation> = fixes(
        intervalMs.coerceIn(3_000L, 10_000L), minIntervalMs.coerceAtLeast(3_000L),
        useHighAccuracy(preferHighAccuracy, isNetworkConnected()), ui = true
    ).map { UserLocation(it.latitude, it.longitude).also(::rememberLocation) }

    fun stopAllActiveUpdates() {
        val subscriptions = synchronized(activeUiSubscriptions) {
            activeUiSubscriptions.toList().also { activeUiSubscriptions.clear() }
        }
        subscriptions.forEach { it() }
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

    fun checkGpsReadiness(): GpsReadiness = when {
        !hasLocationPermission() -> GpsReadiness.PermissionMissing
        !isLocationEnabled() -> GpsReadiness.Disabled
        else -> GpsReadiness.Ready
    }

    private fun isValidCoordinate(loc: Location): Boolean =
        loc.latitude != 0.0 || loc.longitude != 0.0

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownLocation(): Location? {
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

    private suspend fun requestFreshLocation(timeoutMs: Long, isOnline: Boolean): Location? =
        withTimeoutOrNull(timeoutMs) {
            fixes(500L, 500L, useHighAccuracy(preferHighAccuracy, isOnline), ui = false).firstOrNull()
        }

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
                isOnline = isOnline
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
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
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
                requestFreshLocation(timeoutMs = timeoutMs, isOnline = isOnline)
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
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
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
                    requestFreshLocation(timeoutMs = timeoutMs, isOnline = isOnline)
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
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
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

        internal fun useHighAccuracy(preferHighAccuracy: Boolean, isOnline: Boolean) =
            !isOnline || preferHighAccuracy

        internal fun selectProviders(
            fine: Boolean,
            highAccuracy: Boolean,
            enabled: Set<String>,
            supportsFused: Boolean
        ): List<String> = buildList {
            // Keep a direct GNSS subscription even if the system fused provider is silent offline.
            if (fine && highAccuracy) add(LocationManager.GPS_PROVIDER)
            if (supportsFused) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (fine && !highAccuracy) add(LocationManager.GPS_PROVIDER)
        }.filter { it in enabled }
    }
}
