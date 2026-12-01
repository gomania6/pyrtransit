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
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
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

        // Точный trip_id, уже проехал остановку посадки и движется к следующей остановке маршрута ->
        // маркер ДОЛЖЕН оставаться видимым на карте деталей на всём протяжении поездки!
        val alreadyPassed = exactApproaching.copy(latitude = 52.3860, currentStopId = "S_NEXT")
        assertEquals("V_EXACT", DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(alreadyPassed))?.vehicleId)

        // Стоит на светофоре/конечной (speedMps == 0f) с произвольным bearing и directionId == null -> НЕ отбрасывается
        val stationaryNoDir = exactApproaching.copy(
            bearing = 180f,
            speedMps = 0f,
            directionId = null
        )
        assertEquals("V_EXACT", DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(stationaryNoDir))?.vehicleId)

        // Подъезжает издалека (> 2.5 км до остановки посадки) -> НЕ считается уже ушедшим
        val farApproaching = exactApproaching.copy(
            latitude = 52.3450,
            longitude = 16.8780,
            bearing = 0f,
            directionId = null
        )
        assertEquals("V_EXACT", DepartureStatusResolver.findVehicleForRouteMap(leg, listOf(farApproaching))?.vehicleId)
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

    @Test
    fun uniwersytetPrzyrodniczyToKomornikiNowa_preservesFastTwoTransferRoute() {
        fun sec(h: Int, m: Int) = h * 3600 + m * 60
        val stops = listOf(
            StopEntity("S_UP", "UP", "Uniwersytet Przyrodniczy", 52.4265, 16.9015, "A", "1"),
            StopEntity("S_MT_11", "MT1", "Most Teatralny", 52.4110, 16.9120, "A", "1"),
            StopEntity("S_MT_17", "MT2", "Most Teatralny", 52.4113, 16.9124, "A", "2"),
            StopEntity("S_GOR_17", "G1", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("S_GOR_703", "G2", "Górczyn PKM", 52.3823, 16.8785, "A", "2"),
            StopEntity("S_KOM", "KN", "Komorniki/Nowa", 52.3370, 16.8040, "B", "1")
        )
        val routes = listOf(
            RouteEntity("R_182", "ztm", "182", "182", 3, null, null),
            RouteEntity("R_11", "ztm", "11", "11", 0, null, null),
            RouteEntity("R_17", "ztm", "17", "17", 0, null, null),
            RouteEntity("R_703", "ztm", "703", "703", 3, null, null)
        )
        val transfers = listOf(
            TransferEntity("S_MT_11", "S_MT_17", 2, 45, 50),
            TransferEntity("S_GOR_17", "S_GOR_703", 2, 55, 60)
        )

        val trips = ArrayList<TripEntity>()
        val stopTimes = ArrayList<StopTimeEntity>()

        // Быстрая 2-пересадочная связка 11 -> 17 -> 703 (15:16 -> 16:04, 48 мин)
        trips.add(TripEntity("T_11_FAST", "R_11", "WK", "Piątkowska", 0, ""))
        stopTimes.add(StopTimeEntity("T_11_FAST", 1, "S_UP", sec(15, 16), sec(15, 16)))
        stopTimes.add(StopTimeEntity("T_11_FAST", 2, "S_MT_11", sec(15, 24), sec(15, 24)))

        trips.add(TripEntity("T_17_FAST", "R_17", "WK", "Górczyn PKM", 0, ""))
        stopTimes.add(StopTimeEntity("T_17_FAST", 1, "S_MT_17", sec(15, 26), sec(15, 26)))
        stopTimes.add(StopTimeEntity("T_17_FAST", 2, "S_GOR_17", sec(15, 43), sec(15, 43)))

        // 5 медленных 1-пересадочных вариантов 182 -> 703 (первый: 15:02 -> 16:04, 62 мин)
        for (i in 0 until 5) {
            val offsetMin = i * 30
            val t182 = "T_182_$i"
            val t703 = "T_703_$i"
            trips.add(TripEntity(t182, "R_182", "WK", "Górczyn PKM", 0, ""))
            stopTimes.add(StopTimeEntity(t182, 1, "S_UP", sec(15, 2) + offsetMin * 60, sec(15, 2) + offsetMin * 60))
            stopTimes.add(StopTimeEntity(t182, 2, "S_GOR_703", sec(15, 40) + offsetMin * 60, sec(15, 40) + offsetMin * 60))

            trips.add(TripEntity(t703, "R_703", "WK", "Komorniki", 0, ""))
            stopTimes.add(StopTimeEntity(t703, 1, "S_GOR_703", sec(15, 45) + offsetMin * 60, sec(15, 45) + offsetMin * 60))
            stopTimes.add(StopTimeEntity(t703, 2, "S_KOM", sec(16, 4) + offsetMin * 60, sec(16, 4) + offsetMin * 60))
        }

        val graph = TransitGraphBuilder.build(20261201, stops, routes, trips, stopTimes, transfers)
        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "S_UP",
            originLat = 52.4265,
            originLon = 16.9015,
            targetStopId = "S_KOM",
            departureTimeSec = sec(14, 49),
            limit = 8
        )

        val fastChain = results.firstOrNull { j ->
            j.transitLegs.map { it.routeShortName } == listOf("11", "17", "703")
        }
        assertNotNull("Быстрый 2-пересадочный маршрут 11 -> 17 -> 703 (48 мин) не должен скрываться", fastChain)
        assertEquals(sec(15, 16), fastChain!!.departureTimeSec)
        assertEquals(sec(16, 4), fastChain.arrivalTimeSec)
        assertEquals(48, (fastChain.arrivalTimeSec - fastChain.departureTimeSec) / 60)
    }

    @Test
    fun gorczynPkm_bus704To182_twoMinuteTransferIsAllowed_insteadOfSkippingToNextBus() {
        fun sec(h: Int, m: Int, s: Int = 0) = h * 3600 + m * 60 + s

        // Соседние автобусные платформы Górczyn PKM в ~40 м друг от друга
        val gorHubMin = pl.poznan.pyrtransit.domain.routing.PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = "GOR_B1",
            fromStopName = "Górczyn PKM",
            toStopId = "GOR_B2",
            toStopName = "Górczyn PKM",
            distanceMeters = 40,
            fromRouteType = 3,
            toRouteType = 3
        )
        assertNotNull(gorHubMin)
        assertTrue("Внутритерминальная пересадка на Górczyn PKM должна быть 60..90 сек, получено: $gorHubMin", gorHubMin!! in 60..90)

        val stops = listOf(
            StopEntity("S_FAB", "FAB", "Fabianowo", 52.3530, 16.8460, "A", "1"),
            StopEntity("GOR_B1", "G1", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("GOR_B2", "G2", "Górczyn PKM", 52.3823, 16.8783, "A", "2"),
            StopEntity("S_UP", "UP", "Uniwersytet Przyrodniczy", 52.4265, 16.9015, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_704", "ztm", "704", "704", 3, null, null),
            RouteEntity("R_182", "ztm", "182", "182", 3, null, null)
        )
        val trips = listOf(
            TripEntity("T_704", "R_704", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T_182_FAST", "R_182", "WK", "Ogrody", 0, ""),
            TripEntity("T_182_LATE", "R_182", "WK", "Ogrody", 0, "")
        )
        val stopTimes = listOf(
            // 704: 19:58 -> 20:16:20 на Górczyn PKM (стыковка до 20:18:00 = 100 сек)
            StopTimeEntity("T_704", 1, "S_FAB", sec(19, 58), sec(19, 58)),
            StopTimeEntity("T_704", 2, "GOR_B1", sec(20, 16, 20), sec(20, 16, 20)),
            // 182 (нужный рейс 20:18 -> 20:40)
            StopTimeEntity("T_182_FAST", 1, "GOR_B2", sec(20, 18), sec(20, 18)),
            StopTimeEntity("T_182_FAST", 2, "S_UP", sec(20, 40), sec(20, 40)),
            // 182 (следующий рейс 20:38 -> 20:59)
            StopTimeEntity("T_182_LATE", 1, "GOR_B2", sec(20, 38), sec(20, 38)),
            StopTimeEntity("T_182_LATE", 2, "S_UP", sec(20, 59), sec(20, 59))
        )

        val transfers = listOf(
            TransferEntity("GOR_B1", "GOR_B2", 2, 35, 40)
        )
        val graph = TransitGraphBuilder.build(20261201, stops, routes, trips, stopTimes, transfers)
        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "S_FAB",
            originLat = 52.3530,
            originLon = 16.8460,
            targetStopId = "S_UP",
            departureTimeSec = sec(19, 45),
            limit = 5
        )

        val fastJourney = results.firstOrNull { j ->
            j.transitLegs.map { it.routeShortName } == listOf("704", "182") &&
                j.arrivalTimeSec == sec(20, 40)
        }
        assertNotNull("Стыковка 704 -> 182 на Górczyn PKM (20:16:20 -> 20:18:00) должна разрешаться", fastJourney)
        val legs = fastJourney!!.transitLegs
        val waitMins = (legs[1].startTimeSec - legs[0].endTimeSec) / 60
        assertTrue("Ожидание <= 2 мин должно помечаться как короткая пересадка", waitMins <= 2)

        val rtCheck = pl.poznan.pyrtransit.domain.routing.RealTimeTransferValidator.validate(
            journey = fastJourney,
            delayLookup = { _, _ -> null }
        )
        assertTrue("RealTimeTransferValidator должен подтверждать короткую стыковку 704 -> 182", rtCheck.isValid)
    }

    @Test
    fun realtimeTrafficAndPrefixes_detectsDelayedLineWithCurNextPrefixes() {
        assertEquals("1_182_0815", RealtimeRepository.stripSchedulePrefixes("cur_1_182_0815"))
        assertEquals("1_182_0815", RealtimeRepository.stripSchedulePrefixes("prev_next_1_182_0815"))

        val tripUpdates = listOf(
            pl.poznan.pyrtransit.data.realtime.TripRealtimeUpdate(
                tripId = "1_182_1900",
                routeId = "cur_182",
                tripDelaySeconds = 360, // +6 мин
                stopUpdates = emptyList()
            ),
            pl.poznan.pyrtransit.data.realtime.TripRealtimeUpdate(
                tripId = "1_182_1920",
                routeId = "182",
                tripDelaySeconds = 300, // +5 мин
                stopUpdates = emptyList()
            )
        )
        val vehicles = listOf(
            LiveVehicle(
                vehicleId = "V1",
                label = "182",
                tripId = "1_182_1900",
                routeId = "182",
                latitude = 52.3820,
                longitude = 16.8780,
                bearing = 0f,
                timestampEpochSec = 1_700_000_000L,
                currentStopId = "GOR_B2"
            )
        )
        val snapshot = pl.poznan.pyrtransit.domain.traffic.CorridorTrafficAnalyzer.buildSnapshot(
            tripUpdates = tripUpdates,
            vehicles = vehicles
        )
        val routeWarn = pl.poznan.pyrtransit.domain.traffic.CorridorTrafficAnalyzer.analyzeRoute("182", snapshot)
        assertNotNull("Должен определять задержку/пробку на линии 182 по живым данным", routeWarn)
        assertTrue(routeWarn!!.minDelayMinutes >= 4)
    }

    @Test
    fun trafficPredictor_tomorrowTuesday0800GorczynTriggersBadgeAndDetails_sundayAndHolidayDoNot() {
        val tuesdayMorning = java.time.LocalDate.of(2026, 12, 8) // Вторник
        val sundayMorning = java.time.LocalDate.of(2026, 12, 6)  // Воскресенье
        val holidayMorning = java.time.LocalDate.of(2026, 11, 11) // Польский праздник (11 listopada)
        val mondayToday = java.time.LocalDate.of(2026, 12, 7)

        val depSec = 8 * 3600 // 08:00
        val arrSec = 8 * 3600 + 20 * 60
        val board = LegStop("GOR_B1", "Górczyn PKM", "1", "A", 52.3820, 16.8780, depSec, depSec)
        val mid = LegStop("GLOG_1", "Głogowska", "1", "A", 52.3920, 16.8900, depSec + 600, depSec + 600)
        val alight = LegStop("MDW_1", "Most Dworcowy", "1", "A", 52.4020, 16.9080, arrSec, arrSec)
        val busLeg = JourneyLeg.TransitLeg(
            tripId = "T_182_0800",
            routeShortName = "182",
            routeType = 3,
            routeColorHex = null,
            headsign = "Ogrody",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(board, mid, alight),
            startTimeSec = depSec,
            endTimeSec = arrSec
        )

        fun buildJourneyForDate(date: java.time.LocalDate): TransitJourney = TransitJourney(
            id = "j_$date",
            legs = listOf(busLeg),
            departureTimeSec = depSec,
            arrivalTimeSec = arrSec,
            transferCount = 0,
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(busLeg), isUlgowy = false),
            catchability = null,
            departureDate = date
        )

        val tuesdayWarn = pl.poznan.pyrtransit.domain.traffic.JourneyTrafficEvaluator.evaluateJourney(
            journey = buildJourneyForDate(tuesdayMorning),
            todayDate = mondayToday,
            corridorSnapshot = pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot(),
            rushHourEnabled = true
        )
        assertNotNull("Во вторник 08:00 на Górczyn PKM / ul. Głogowska должна включаться плашка Пробки", tuesdayWarn)
        assertEquals(pl.poznan.pyrtransit.domain.traffic.TrafficWarningSource.RUSH_HOUR_PROFILE, tuesdayWarn!!.source)
        assertTrue(tuesdayWarn.corridorName!!.contains("Górczyn PKM"))
        assertEquals(10, tuesdayWarn.maxDelayMinutes)

        val ruStrings = pl.poznan.pyrtransit.ui.localization.stringsFor(pl.poznan.pyrtransit.domain.model.AppLanguage.RU)
        val detailMsg = ruStrings.trafficRushHourDetailsMessage(
            tuesdayWarn.corridorName!!,
            tuesdayWarn.isEveningRush,
            tuesdayWarn.maxDelayMinutes
        )
        assertTrue("В описании должно быть окно 07:00 до 09:15", detailMsg.contains("07:00 до 09:15"))
        assertTrue("В описании должно быть до +10 мин", detailMsg.contains("+10 мин"))

        val sundayWarn = pl.poznan.pyrtransit.domain.traffic.JourneyTrafficEvaluator.evaluateJourney(
            journey = buildJourneyForDate(sundayMorning),
            todayDate = mondayToday,
            corridorSnapshot = pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot(),
            rushHourEnabled = true
        )
        assertNull("В воскресенье плашка Пробки не должна отображаться", sundayWarn)

        val holidayWarn = pl.poznan.pyrtransit.domain.traffic.JourneyTrafficEvaluator.evaluateJourney(
            journey = buildJourneyForDate(holidayMorning),
            todayDate = holidayMorning.minusDays(1),
            corridorSnapshot = pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot(),
            rushHourEnabled = true
        )
        assertNull("В польский праздник плашка Пробки не должна отображаться", holidayWarn)
    }
}
