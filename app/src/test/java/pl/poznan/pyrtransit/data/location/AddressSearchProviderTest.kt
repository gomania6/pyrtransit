package pl.poznan.pyrtransit.data.location

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.domain.model.AddressResult

class AddressSearchProviderTest {

    @Test
    fun offlineFts5Results_shortCircuitWithoutCallingOnlineProviders() = runTest {
        var photonCalls = 0
        var geocoderCalls = 0
        val offlineHits = (1..6).map { idx ->
            AddressResult(
                id = "off_$idx",
                displayName = "ul. Św. Marcin $idx",
                subtitle = "Poznań",
                latitude = 52.408 + idx * 0.0001,
                longitude = 16.925
            )
        }

        val provider = AddressSearchProvider(
            offlineSearch = { _, _ -> offlineHits },
            geocodedAddressDao = null,
            photonEnabled = true,
            photonFetcher = { _, _ ->
                photonCalls++
                emptyList()
            },
            androidGeocoderFetcher = { _, _ ->
                geocoderCalls++
                emptyList()
            }
        )

        val result = provider.searchAddresses("Św. Marcin", limit = 6)

        assertEquals(6, result.size)
        assertEquals(0, photonCalls)
        assertEquals(0, geocoderCalls)
    }

    @Test
    fun emptyPhotonResponse_fallsBackToAndroidGeocoder_andNeverInvokesNominatim() = runTest {
        var photonCalls = 0
        var geocoderCalls = 0
        val androidHit = AddressResult(
            id = "geo_0",
            displayName = "Stary Rynek 1",
            subtitle = "Poznań",
            latitude = 52.4082,
            longitude = 16.9336
        )

        val provider = AddressSearchProvider(
            offlineSearch = { _, _ -> emptyList() },
            geocodedAddressDao = null,
            photonEnabled = true,
            photonFetcher = { _, _ ->
                photonCalls++
                emptyList()
            },
            androidGeocoderFetcher = { _, _ ->
                geocoderCalls++
                listOf(androidHit)
            }
        )

        val result = provider.searchAddresses("Stary Rynek", limit = 6)

        assertEquals(1, photonCalls)
        assertEquals(1, geocoderCalls)
        assertEquals(listOf(androidHit), result)
        assertTrue(result.none { it.id.startsWith("nom_") })
    }

    @Test
    fun productionMode_skipsPublicDemoPhoton_andUsesOfflinePlusAndroidGeocoder() = runTest {
        var photonCalls = 0
        var geocoderCalls = 0
        val offlineHit = AddressResult(
            id = "off_1",
            displayName = "ul. Głogowska 10",
            subtitle = "Poznań",
            latitude = 52.401,
            longitude = 16.905
        )
        val androidHit = AddressResult(
            id = "geo_1",
            displayName = "ul. Głogowska 12",
            subtitle = "Poznań",
            latitude = 52.402,
            longitude = 16.905
        )

        val provider = AddressSearchProvider(
            offlineSearch = { _, _ -> listOf(offlineHit) },
            geocodedAddressDao = null,
            photonEnabled = false,
            photonFetcher = { _, _ ->
                photonCalls++
                emptyList()
            },
            androidGeocoderFetcher = { _, _ ->
                geocoderCalls++
                listOf(androidHit)
            }
        )

        val result = provider.searchAddresses("Głogowska", limit = 6)

        assertEquals(0, photonCalls)
        assertEquals(1, geocoderCalls)
        assertEquals(listOf(offlineHit, androidHit), result)
    }
}
