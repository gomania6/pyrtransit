package pl.poznan.pyrtransit.data.local

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.StopGroup

class FavoriteRouteTest {
    private val stop = RouteEndpoint.Stop(StopGroup("Rataje", "R1", listOf("R1"), listOf("A"), 1, 52.4, 16.9))
    private val pin = RouteEndpoint.Address(AddressResult("pin", "Punkt", "", 52.41, 16.91))
    private val route = RouteSearchRequest(from = stop, to = pin)
    private fun RouteSearchRequest.key() = toTripEntry(favorite = true).id

    @Test
    fun directionViaAndCoordinatesIdentifyFavorite() {
        assertNotEquals(route.key(), route.copy(from = pin, to = stop).key())
        val otherPin = RouteEndpoint.Address(pin.address.copy(latitude = 52.42))
        assertNotEquals(route.key(), route.copy(to = otherPin).key())
        assertNotEquals(route.key(), route.copy(via = otherPin).key())
        assertEquals(route.key(), route.copy(plannedTime = PlannedTime(timeSec = 3600)).key())
        assertEquals("R1->Punkt", route.toTripEntry().id)
    }

    @Test
    fun gpsAndViaSurviveStorage() {
        val saved = route.copy(from = null, via = stop, viaPauseSec = 300).toTripEntry(favorite = true)
        val restored = Json.decodeFromString<TripHistoryEntry>(Json.encodeToString(saved))
        assertEquals(saved, restored)
        assertNull(restored.fromLat)
        assertEquals("R1", restored.viaStopId)
        assertEquals(300, restored.viaPauseSec)
        assertEquals(pin.longitude, restored.toLon, 0.0)
    }
}
