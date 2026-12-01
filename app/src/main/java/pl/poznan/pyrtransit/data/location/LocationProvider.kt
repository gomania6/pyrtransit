package pl.poznan.pyrtransit.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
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
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import pl.poznan.pyrtransit.config.AppConfig
import java.util.Collections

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

    private val preferredPriority: Int
        get() = if (preferHighAccuracy) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }

    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    private val settingsClient by lazy {
        LocationServices.getSettingsClient(context)
    }

    private val activeCallbacks: MutableSet<LocationCallback> =
        Collections.synchronizedSet(HashSet())

    /**
     * Поток GPS-обновлений в активном режиме с щадящим интервалом 3–5 секунд
     * и гарантированной отпиской при отмене (включая `ON_STOP`).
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
        val request = LocationRequest.Builder(preferredPriority, intervalMs.coerceIn(3_000L, 10_000L))
            .setMinUpdateIntervalMillis(minIntervalMs.coerceAtLeast(3_000L))
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { loc ->
                    trySend(UserLocation(loc.latitude, loc.longitude, isFallbackCenter = false))
                }
            }
        }
        activeCallbacks.add(callback)
        runCatching {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }.onFailure {
            activeCallbacks.remove(callback)
            close()
        }
        awaitClose {
            activeCallbacks.remove(callback)
            runCatching { fusedClient.removeLocationUpdates(callback) }
        }
    }

    /**
     * Немедленно отписывает все активные UI-слушатели FusedLocationProvider (вызывается в `ON_STOP`).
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
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    /**
     * Проверяет наличие разрешений и активность системного модуля геолокации
     * через Google Play Services [SettingsClient] (`LocationSettingsRequest`).
     */
    suspend fun checkGpsReadiness(): GpsReadiness {
        if (!hasLocationPermission()) {
            return GpsReadiness.PermissionMissing
        }
        val req = LocationRequest.Builder(preferredPriority, ACTIVE_GPS_INTERVAL_MS)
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
            GpsReadiness.SettingsResolvable(resolvable)
        } catch (_: Exception) {
            if (isLocationEnabled()) GpsReadiness.Ready else GpsReadiness.Disabled
        }
    }

    /**
     * Жёсткий запрос актуальных GPS-координат БЕЗ тихого отката на Rondo Kaponiera.
     * Если нет разрешений или GPS отключён — возвращает соответствующий статус ошибки.
     */
    @SuppressLint("MissingPermission")
    suspend fun getStrictCurrentLocation(): StrictLocationResult {
        if (!hasLocationPermission()) {
            return StrictLocationResult.PermissionMissing
        }
        if (!isLocationEnabled()) {
            return StrictLocationResult.LocationDisabled
        }
        return try {
            val last = runCatching { fusedClient.lastLocation.await() }.getOrNull()
            if (last != null && (System.currentTimeMillis() - last.time) < 120_000L) {
                return StrictLocationResult.Success(
                    UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
                )
            }
            val cts = CancellationTokenSource()
            val fresh = try {
                withTimeoutOrNull(4_500L) {
                    fusedClient.getCurrentLocation(
                        preferredPriority,
                        cts.token
                    ).await()
                }
            } finally {
                cts.cancel()
            }
            when {
                fresh != null -> StrictLocationResult.Success(
                    UserLocation(fresh.latitude, fresh.longitude, isFallbackCenter = false)
                )
                last != null -> StrictLocationResult.Success(
                    UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
                )
                else -> StrictLocationResult.Unavailable
            }
        } catch (_: Exception) {
            StrictLocationResult.Unavailable
        }
    }

    /**
     * Активно запрашивает свежую высокоточную GPS-позицию (до 3.5 сек),
     * при таймауте использует lastLocation или центр Познани.
     */
    @SuppressLint("MissingPermission")
    suspend fun getFreshOrFallbackLocation(): UserLocation {
        if (!hasLocationPermission()) {
            return fallbackLocation()
        }
        return try {
            val cts = CancellationTokenSource()
            val fresh = try {
                withTimeoutOrNull(3_500L) {
                    fusedClient.getCurrentLocation(
                        preferredPriority,
                        cts.token
                    ).await()
                }
            } finally {
                cts.cancel()
            }
            if (fresh != null) {
                UserLocation(fresh.latitude, fresh.longitude, isFallbackCenter = false)
            } else {
                val last = fusedClient.lastLocation.await()
                if (last != null) {
                    UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
                } else {
                    fallbackLocation()
                }
            }
        } catch (_: Exception) {
            fallbackLocation()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentOrFallbackLocation(): UserLocation {
        if (!hasLocationPermission()) {
            return fallbackLocation()
        }
        return try {
            val last = fusedClient.lastLocation.await()
            if (last != null && (System.currentTimeMillis() - last.time) < 180_000L) {
                UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
            } else {
                val cts = CancellationTokenSource()
                val fresh = try {
                    withTimeoutOrNull(1_200L) {
                        fusedClient.getCurrentLocation(
                            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                            cts.token
                        ).await()
                    }
                } finally {
                    cts.cancel()
                }
                when {
                    fresh != null -> UserLocation(fresh.latitude, fresh.longitude, isFallbackCenter = false)
                    last != null -> UserLocation(last.latitude, last.longitude, isFallbackCenter = false)
                    else -> fallbackLocation()
                }
            }
        } catch (_: Exception) {
            fallbackLocation()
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
    }
}
