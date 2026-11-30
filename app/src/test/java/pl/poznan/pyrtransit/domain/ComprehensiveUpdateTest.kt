package pl.poznan.pyrtransit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.location.CoordinateParser
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.TransitGraphBuilder
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator

class ComprehensiveUpdateTest {

    @Test
    fun raptor_prefersCloserLaterStopOnSameTrip_noRollbackToEarlierStop() {
        // Автобус 703 едет A (ранняя остановка) -> B (ближайшая к дому остановка) -> C (цель)
        val stops = listOf(
            StopEntity("S_A", "A", "Komorniki A", 52.3380, 16.8050, "B", "1"),
            StopEntity("S_B", "B", "Komorniki B", 52.3410, 16.8100, "B", "1"),
            StopEntity("S_C", "C", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(RouteEntity("R_703", "ztm", "703", "703", 3, null, null))
        val trips = listOf(TripEntity("T_703_1", "R_703", "WK", "Górczyn PKM", 0, ""))
        fun sec(h: Int, m: Int) = h * 3600 + m * 60
        val stopTimes = listOf(
            StopTimeEntity("T_703_1", 1, "S_A", sec(7, 10), sec(7, 10)),
            StopTimeEntity("T_703_1", 2, "S_B", sec(7, 13), sec(7, 13)),
            StopTimeEntity("T_703_1", 3, "S_C", sec(7, 25), sec(7, 25))
        )
        val graph = TransitGraphBuilder.build(20261130, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()

        // До A идти 300 сек, до B идти 180 сек — на обеих успеваем на T_703_1
        val results = engine.searchFromMultiSource(
            data = graph,
            originStops = listOf("S_A" to 300, "S_B" to 180),
            targetStops = listOf("S_C" to 0),
            departureTimeSec = sec(7, 0),
            originLat = 52.3405,
            originLon = 16.8090,
            targetLat = 52.3820,
            targetLon = 16.8780
        )
        assertEquals(1, results.size)
        val firstTransit = results.first().transitLegs.first()
        assertEquals("Должна выбираться ближайшая остановка S_B, а не откат назад к S_A", "S_B", firstTransit.boardingStop.stopId)

        // Даже при РАВНОМ пешем времени (180 сек до A и 180 сек до B) запрещён откат назад к S_A!
        val equalWalkResults = engine.searchFromMultiSource(
            data = graph,
            originStops = listOf("S_A" to 180, "S_B" to 180),
            targetStops = listOf("S_C" to 0),
            departureTimeSec = sec(7, 0),
            originLat = 52.3395,
            originLon = 16.8075,
            targetLat = 52.3820,
            targetLon = 16.8780
        )
        assertEquals(1, equalWalkResults.size)
        assertEquals("S_B", equalWalkResults.first().transitLegs.first().boardingStop.stopId)
    }

    @Test
    fun deduplicateByTripChain_keepsMinimumInitialWalkAndLatestDeparture() {
        fun makeJourney(id: String, initWalkSec: Int, depSec: Int): TransitJourney {
            val walk = JourneyLeg.WalkLeg(
                fromName = "Home",
                toStopId = "S1",
                toName = "Stop",
                fromLat = 52.34,
                fromLon = 16.81,
                toLat = 52.341,
                toLon = 16.811,
                distanceMeters = (initWalkSec * 1.25).toInt(),
                startTimeSec = depSec,
                endTimeSec = depSec + initWalkSec
            )
            val board = LegStop("S1", "Stop", "1", "A", 52.341, 16.811, depSec + initWalkSec, depSec + initWalkSec)
            val alight = LegStop("S2", "Dest", "1", "A", 52.382, 16.878, 26700, 26700)
            val transit = JourneyLeg.TransitLeg(
                tripId = "T_703",
                routeShortName = "703",
                routeType = 3,
                routeColorHex = null,
                headsign = "Górczyn",
                shapeId = "",
                delaySeconds = 0,
                stops = listOf(board, alight),
                startTimeSec = board.effectiveTimeSec,
                endTimeSec = alight.effectiveTimeSec
            )
            val legs = listOf(walk, transit)
            return TransitJourney(
                id = id,
                legs = legs,
                departureTimeSec = depSec,
                arrivalTimeSec = 26700,
                transferCount = 0,
                ticketRecommendation = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = false),
                catchability = null
            )
        }

        val farEarly = makeJourney("j_far", initWalkSec = 360, depSec = 25200)
        val nearLate = makeJourney("j_near", initWalkSec = 120, depSec = 25620)
        val deduped = GeneralizedCostRanker.deduplicateByTripChain(listOf(farEarly, nearLate))
        assertEquals(1, deduped.size)
        assertEquals("j_near", deduped.first().id)
    }

    @Test
    fun routeMapVehicleMatching_strictExactTripIdOnlyAndNoOppositeOrPassedVehicle() {
        val board = LegStop("S_BOARD", "Górczyn", "1", "A", 52.3820, 16.8780, 25920, 25920)
        val next = LegStop("S_NEXT", "Kaponiera", "1", "A", 52.4080, 16.8780, 26520, 26520)
        val leg = JourneyLeg.TransitLeg(
            tripId = "1_TRAM11_0712",
            routeShortName = "11",
            routeType = 0,
            routeColorHex = null,
            headsign = "Piątkowska",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(board, next),
            startTimeSec = board.effectiveTimeSec,
            endTimeSec = next.effectiveTimeSec
        )

        // Другой вагон той же линии 11 прямо на остановке — НЕ должен привязываться!
        val otherTram11 = LiveVehicle(
            vehicleId = "V_OTHER",
            label = "11",
            tripId = "1_TRAM11_0700",
            routeId = "11",
            latitude = 52.3820,
            longitude = 16.8780,
            bearing = 0f,
            timestampEpochSec = 1_700_000_000L
        )
        assertNull(DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(otherTram11)))

        // Точный trip_id, едет на север (подъезжает до посадки) -> должен отображаться
        val exactApproaching = LiveVehicle(
            vehicleId = "V_EXACT",
            label = "11",
            tripId = "1_TRAM11_0712",
            routeId = "11",
            latitude = 52.3800,
            longitude = 16.8780,
            bearing = 5f,
            timestampEpochSec = 1_700_000_000L
        )
        assertEquals("V_EXACT", DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(otherTram11, exactApproaching))?.vehicleId)

        // Точный trip_id, но едет в противоположном направлении (180°) -> отбрасывается
        val oppositeDir = exactApproaching.copy(bearing = 180f)
        assertNull(DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(oppositeDir)))

        // Точный trip_id, но уже проехал остановку посадки -> не рисуется
        val alreadyPassed = exactApproaching.copy(latitude = 52.3860, currentStopId = "S_NEXT")
        assertNull(DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(alreadyPassed)))
    }

    @Test
    fun countdownStabilization_hysteresisAndMonotonicMinutes() {
        // Гистерезис: шум в ±5..17 сек не меняет зафиксированную задержку
        assertEquals(60, RealtimeRepository.applyDelayHysteresis(previousDelaySec = 60, incomingDelaySec = 68))
        assertEquals(60, RealtimeRepository.applyDelayHysteresis(previousDelaySec = 60, incomingDelaySec = 45))
        // Реальное изменение >= 18 сек обновляет задержку
        assertEquals(90, RealtimeRepository.applyDelayHysteresis(previousDelaySec = 60, incomingDelaySec = 90))

        // Стабилизация минут: 1 мин не откатывается назад на 2 мин при мелком дрейфе задержки
        assertEquals(
            1,
            DepartureStatusResolver.stabilizeCountdownMinutes(
                previousShownMinutes = 1,
                rawRemainingSec = 125,
                previousDelaySec = 60,
                currentDelaySec = 70
            )
        )
        // Но при реальном росте задержки >= 45 сек счётчик обновляется
        assertEquals(
            2,
            DepartureStatusResolver.stabilizeCountdownMinutes(
                previousShownMinutes = 1,
                rawRemainingSec = 125,
                previousDelaySec = 60,
                currentDelaySec = 120
            )
        )
    }

    @Test
    fun coordinateParser_recognizesAllSupportedFormatsAndRejectsInvalid() {
        val cases = listOf(
            "52.406374, 16.925168",
            "52.406374,16.925168",
            "52.406374; 16.925168",
            "52.406374 16.925168",
            "https://maps.google.com/?q=52.406374,16.925168",
            "https://www.google.com/maps/@52.406374,16.925168,17z",
            "https://www.google.com/maps/place/Poznan/@52.4000,16.9000,15z/data=!3d52.406374!4d16.925168"
        )
        for (input in cases) {
            val parsed = CoordinateParser.parse(input)
            assertNotNull("Failed to parse: $input", parsed)
            assertEquals(52.406374, parsed!!.latitude, 1e-6)
            assertEquals(16.925168, parsed.longitude, 1e-6)
        }

        assertNull(CoordinateParser.parse("95.0, 16.9"))
        assertNull(CoordinateParser.parse("52.4, 200.0"))
        assertNull(CoordinateParser.parse("Rondo Kaponiera"))
        assertTrue(RoutingConfig.MAX_INITIAL_WALK_METERS > 0.0)
        assertTrue(RoutingConfig.MAX_ROUNDS >= 3)
    }

    @Test
    fun komornikiNowaVsMagazynowa_searchUpcomingFromCoordinatesPicksMagazynowa() {
        // Реалистичная геометрия Коморников: 703 едет Komorniki Nowa -> Komorniki Magazynowa -> Górczyn PKM
        val stops = listOf(
            StopEntity("S_NOWA", "KN", "Komorniki Nowa", 52.3370, 16.8040, "B", "1"),
            StopEntity("S_MAG", "KM", "Komorniki Magazynowa", 52.3412, 16.8105, "B", "1"),
            StopEntity("S_GOR", "GP", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(RouteEntity("R_703", "ztm", "703", "703", 3, null, null))
        val trips = listOf(TripEntity("T_703_M", "R_703", "WK", "Górczyn PKM", 0, ""))
        fun sec(h: Int, m: Int) = h * 3600 + m * 60
        val stopTimes = listOf(
            StopTimeEntity("T_703_M", 1, "S_NOWA", sec(7, 10), sec(7, 10)),
            StopTimeEntity("T_703_M", 2, "S_MAG", sec(7, 13), sec(7, 13)),
            StopTimeEntity("T_703_M", 3, "S_GOR", sec(7, 26), sec(7, 26))
        )
        val graph = TransitGraphBuilder.build(20261130, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()

        // Старт рядом с Komorniki Magazynowa (~120 м), до Komorniki Nowa ~600 м
        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = 52.3404,
            originLon = 16.8095,
            targetStopId = "S_GOR",
            departureTimeSec = sec(7, 0),
            limit = 5
        )
        assertEquals(1, results.size)
        assertEquals("Komorniki Magazynowa", results.first().transitLegs.first().boardingStop.stopName)

        // Защита от аномального крюка пешеходного графа на коротких дистанциях <= 600 м
        assertTrue(PedestrianRouter.isAnomalousShortDetour(straightMeters = 150.0, graphMeters = 900))
        assertTrue(!PedestrianRouter.isAnomalousShortDetour(straightMeters = 150.0, graphMeters = 220))
    }
}
