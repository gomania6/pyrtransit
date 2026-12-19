package pl.poznan.pyrtransit.data.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationProviderPolicyTest {

    @Test
    fun providersRespectPermissionPowerAndAvailability() {
        val all = setOf("gps", "network", "fused", "passive")
        assertEquals(listOf("network"), LocationProvider.selectProviders(false, true, all, false))
        assertEquals(listOf("gps", "network"), LocationProvider.selectProviders(true, true, all, false))
        assertEquals(listOf("network", "gps"), LocationProvider.selectProviders(true, false, all, false))
        assertEquals(listOf("gps", "fused", "network"), LocationProvider.selectProviders(true, true, all, true))
        assertEquals(listOf("fused", "network"), LocationProvider.selectProviders(false, false, all, true))
        assertEquals(listOf("gps"), LocationProvider.selectProviders(true, false, setOf("gps"), true))
        assertTrue(LocationProvider.selectProviders(false, true, setOf("gps"), true).isEmpty())
    }

    @Test
    fun offlineModeAlwaysForcesHighAccuracyPriority() {
        assertEquals(
            true,
            LocationProvider.useHighAccuracy(preferHighAccuracy = false, isOnline = false)
        )
        assertEquals(
            true,
            LocationProvider.useHighAccuracy(preferHighAccuracy = true, isOnline = false)
        )
    }

    @Test
    fun onlineModeRespectsUserAccuracyPreference() {
        assertEquals(
            true,
            LocationProvider.useHighAccuracy(preferHighAccuracy = true, isOnline = true)
        )
        assertEquals(
            false,
            LocationProvider.useHighAccuracy(preferHighAccuracy = false, isOnline = true)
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
