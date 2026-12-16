package pl.poznan.pyrtransit.data.location

import com.google.android.gms.location.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationProviderPolicyTest {

    @Test
    fun offlineModeAlwaysForcesHighAccuracyPriority() {
        assertEquals(
            Priority.PRIORITY_HIGH_ACCURACY,
            LocationProvider.resolvePriority(preferHighAccuracy = false, isOnline = false)
        )
        assertEquals(
            Priority.PRIORITY_HIGH_ACCURACY,
            LocationProvider.resolvePriority(preferHighAccuracy = true, isOnline = false)
        )
    }

    @Test
    fun onlineModeRespectsUserAccuracyPreference() {
        assertEquals(
            Priority.PRIORITY_HIGH_ACCURACY,
            LocationProvider.resolvePriority(preferHighAccuracy = true, isOnline = true)
        )
        assertEquals(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            LocationProvider.resolvePriority(preferHighAccuracy = false, isOnline = true)
        )
    }

    @Test
    fun offlineTimeoutGivesGnssSufficientTimeToAcquireSatellites() {
        val offlineWithFallback = LocationProvider.computeFreshFixTimeoutMs(
            isOnline = false,
            hasFallbackLastLocation = true
        )
        val offlineCold = LocationProvider.computeFreshFixTimeoutMs(
            isOnline = false,
            hasFallbackLastLocation = false
        )
        assertEquals(LocationProvider.OFFLINE_GPS_TIMEOUT_MS, offlineWithFallback)
        assertEquals(LocationProvider.OFFLINE_GPS_TIMEOUT_MS, offlineCold)
        assertTrue(
            "Offline GNSS timeout must be >= 10s for satellite lock",
            LocationProvider.OFFLINE_GPS_TIMEOUT_MS >= 10_000L
        )
    }

    @Test
    fun onlineTimeoutIsFastWithFallbackAndExtendedOnColdStart() {
        assertEquals(
            LocationProvider.STRICT_GPS_TIMEOUT_MS,
            LocationProvider.computeFreshFixTimeoutMs(
                isOnline = true,
                hasFallbackLastLocation = true
            )
        )
        assertEquals(
            LocationProvider.ONLINE_COLD_GPS_TIMEOUT_MS,
            LocationProvider.computeFreshFixTimeoutMs(
                isOnline = true,
                hasFallbackLastLocation = false
            )
        )
        assertTrue(
            LocationProvider.ONLINE_COLD_GPS_TIMEOUT_MS > LocationProvider.STRICT_GPS_TIMEOUT_MS
        )
    }
}
