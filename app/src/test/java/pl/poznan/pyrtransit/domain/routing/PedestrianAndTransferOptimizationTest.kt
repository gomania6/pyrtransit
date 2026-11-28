package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.SavedPlace
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.location.OfflineAddressDatabase
import pl.poznan.pyrtransit.data.location.PedestrianGraph
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TripSettings

class PedestrianAndTransferOptimizationTest {

    @Test
    fun pedestrianGraph_aStarFollowsSidewalksAroundObstacle() {
        // Г-образная сетка дорожек (обход квартала / промзоны Коморники):
        // узел 0 (юг-запад) -> узел 1 (север-запад) -> узел 2 (север-восток)
        val nodes = listOf(
            52.3340 to 16.8100, // 0: дом (ул. Fabianowska)
            52.3395 to 16.8100, // 1: угол улицы (~611 м на север)
            52.3395 to 16.8195  // 2: остановка (~645 м на восток)
        )
        val graph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 1 to 2)
        )

        val route = graph.routeAStar(
            fromLat = 52.3340,
            fromLon = 16.8100,
            toLat = 52.3395,
            toLon = 16.8195
        )
        assertNotNull("A* должен построить маршрут по тротуарам", route)
        val r = route!!
        // Длина по дорожкам ~1256 м (существенно длиннее прямой ~888 м)
        assertTrue("Ожидалась длина ~1200..1320 м, получено ${r.distanceMeters}", r.distanceMeters in 1200..1320)
        // В полилинии обязательно присутствует промежуточный перекрёсток (узел 1)
        assertEquals(3, r.points.size)
        assertEquals(52.3395, r.points[1].first, 1e-4)
        assertEquals(16.8100, r.points[1].second, 1e-4)
    }

    @Test
    fun pedestrianRouter_andRaptor_shareExactUnifiedWalkDurationAndPolyline() {
        // Офлайн-граф с обходом ~520 м от точки старта до остановки Komorniki/Centrum
        val nodes = listOf(
            52.3350 to 16.8100, // 0: точка А
            52.3375 to 16.8100, // 1: угол (~278 м)
            52.3375 to 16.8135  // 2: остановка Komorniki/Centrum (~238 м)
        )
        val pedGraph = PedestrianGraph.buildInMemory(nodes, listOf(0 to 1, 1 to 2))
        val router = PedestrianRouter(inMemoryGraph = pedGraph)
        val engine = RaptorEngine(pedestrianRouter = router)

        val stops = listOf(
            StopEntity("S_KOM", "S_KOM", "Komorniki/Centrum", 52.3375, 16.8135, "B", "1"),
            StopEntity("S_GOR", "S_GOR", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R703", "ztm", "703", "703", 3, "15803D", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, "")
        )
        fun sec(h: Int, m: Int) = h * 3600 + m * 60
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "S_KOM", sec(8, 20), sec(8, 20)),
            StopTimeEntity("T703", 2, "S_GOR", sec(8, 36), sec(8, 36))
        )
        val transitGraph = TransitGraphBuilder.build(20261128, stops, routes, trips, stopTimes, emptyList())

        val results = engine.searchUpcomingJourneys(
            data = transitGraph,
            originStopId = null,
            originLat = 52.3350,
            originLon = 16.8100,
            targetStopId = "S_GOR",
            departureTimeSec = sec(8, 5),
            originName = "ul. Fabianowska 144, Komorniki",
            tripSettings = TripSettings()
        )

        assertTrue("Должен найти маршрут с пешим подходом", results.isNotEmpty())
        val firstWalk = results.first().legs.first() as JourneyLeg.WalkLeg
        val directPed = router.routeFastSync(52.3350, 16.8100, 52.3375, 16.8135)

        assertEquals(directPed.distanceMeters, firstWalk.distanceMeters)
        assertEquals(directPed.durationSeconds, firstWalk.durationSec)
        assertEquals(directPed.points, firstWalk.polyline)
        // Время выхода из дома сдвинуто ровно на длительность реального подхода по дорожкам
        assertEquals(sec(8, 20) - directPed.durationSeconds, firstWalk.startTimeSec)
    }

    @Test
    fun raptorEngine_suppressesMicroHopAndThreeTransfers_preferringCleanDirectToHub() {
        // Воспроизводим сценарий Komorniki/Magazynowa -> ... -> Destination:
        // Вариант 1 (грязный): 703 (2 ост., 3 мин) -> рискованная/короткая пересадка -> 702 -> 14 -> 146 (3 пересадки!)
        // Вариант 2 (чистый):  703 прямо до Górczyn PKM -> 14 до цели (1 пересадка, +4 мин прибытия)
        val stops = listOf(
            StopEntity("S_MAG", "S_MAG", "Komorniki/Magazynowa", 52.332, 16.805, "B", "1"),
            StopEntity("S_MID1", "S_MID1", "Komorniki/Kolumba", 52.336, 16.810, "B", "1"),
            StopEntity("S_CEN", "S_CEN", "Komorniki/Centrum", 52.340, 16.815, "B", "1"),
            StopEntity("S_GOR", "S_GOR", "Górczyn PKM", 52.382, 16.878, "A", "1"),
            StopEntity("S_KAP", "S_KAP", "Rondo Kaponiera", 52.408, 16.912, "A", "1"),
            StopEntity("S_DST", "S_DST", "Most Teatralny", 52.414, 16.915, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R703", "ztm", "703", "703", 3, "15803D", "FFFFFF"),
            RouteEntity("R702", "ztm", "702", "702", 3, "15803D", "FFFFFF"),
            RouteEntity("R14", "ztm", "14", "14", 0, "15803D", "FFFFFF"),
            RouteEntity("R146", "ztm", "146", "146", 3, "15803D", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T702", "R702", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T14_EARLY", "R14", "WK", "Os. Sobieskiego", 0, ""),
            TripEntity("T14_DIRECT", "R14", "WK", "Most Teatralny", 0, ""),
            TripEntity("T146", "R146", "WK", "Most Teatralny", 0, "")
        )
        fun sec(h: Int, m: Int) = h * 3600 + m * 60
        val stopTimes = listOf(
            // 703 едет от Magazynowa через Centrum прямо до Górczyn PKM (08:00 -> 08:03 -> 08:20)
            StopTimeEntity("T703", 1, "S_MAG", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T703", 2, "S_MID1", sec(8, 1), sec(8, 1)),
            StopTimeEntity("T703", 3, "S_CEN", sec(8, 3), sec(8, 3)),
            StopTimeEntity("T703", 4, "S_GOR", sec(8, 20), sec(8, 20)),

            // 702 отправляется через 3 мин из Centrum и приезжает на 3 мин раньше в Górczyn (08:06 -> 08:17)
            StopTimeEntity("T702", 1, "S_CEN", sec(8, 6), sec(8, 6)),
            StopTimeEntity("T702", 2, "S_GOR", sec(8, 17), sec(8, 17)),

            // 14 ранний (после 702): 08:20 -> 08:30 (только до Kaponiera), далее 146: 08:33 -> 08:36 (3 пересадки!)
            StopTimeEntity("T14_EARLY", 1, "S_GOR", sec(8, 20), sec(8, 20)),
            StopTimeEntity("T14_EARLY", 2, "S_KAP", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T146", 1, "S_KAP", sec(8, 33), sec(8, 33)),
            StopTimeEntity("T146", 2, "S_DST", sec(8, 36), sec(8, 36)),

            // 14 прямой после 703: 08:24 -> 08:38 -> 08:40 (всего 1 пересадка!)
            StopTimeEntity("T14_DIRECT", 1, "S_GOR", sec(8, 24), sec(8, 24)),
            StopTimeEntity("T14_DIRECT", 2, "S_KAP", sec(8, 38), sec(8, 38)),
            StopTimeEntity("T14_DIRECT", 3, "S_DST", sec(8, 40), sec(8, 40))
        )
        val graph = TransitGraphBuilder.build(20261128, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()

        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "S_MAG",
            originLat = 52.332,
            originLon = 16.805,
            targetStopId = "S_DST",
            departureTimeSec = sec(7, 55),
            tripSettings = TripSettings(routePreference = RoutePreference.BEST)
        )

        assertTrue("Должен найти маршрут", results.isNotEmpty())
        assertEquals(
            "Лучший маршрут должен быть 703 -> 14 без микро-подскока 703 -> 702 -> 14 -> 146",
            listOf("703", "14"),
            results.first().transitLegs.map { it.routeShortName }
        )
        assertFalse(
            "Маршрут с 3 пересадками (4 транспорта) должен быть подавлен при наличии 1-пересадочного варианта в +4 мин",
            results.any { it.transferCount >= 3 }
        )
    }

    @Test
    fun offlineAddressFormat_formatsSuburbanAndPoznanAddressesCorrectly() {
        assertEquals(
            "ul. Fabianowska 144, Komorniki",
            OfflineAddressDatabase.formatHouseLabel("Fabianowska", "144", "", "Komorniki")
        )
        assertEquals(
            "ul. Głogowska 120",
            OfflineAddressDatabase.formatHouseLabel("Głogowska", "120", "", "Poznań")
        )
        assertEquals(
            "ul. Poznańska 50, Komorniki",
            OfflineAddressDatabase.formatHouseLabel("ul. Poznańska", "50", "", "Komorniki")
        )
    }

    @Test
    fun savedPlace_distinguishesExactAddressFromStop() {
        val homeAddr = SavedPlace(
            title = "ul. Fabianowska 144, Komorniki",
            subtitle = "Komorniki",
            latitude = 52.3370,
            longitude = 16.8120,
            stopId = null
        )
        val centerStop = SavedPlace(
            title = "Rondo Kaponiera",
            subtitle = "A",
            latitude = 52.4082,
            longitude = 16.9125,
            stopId = "RKAP01"
        )
        assertTrue(homeAddr.isAddress)
        assertFalse(centerStop.isAddress)
    }

    @Test
    fun pedestrianRouter_routesTransferBetweenPlatformsAlongOsmPathAndFallsBackUnder15m() {
        // Пересадка ~90 м между платформами на одном узле (через пешеходный переход в углу)
        val nodes = listOf(
            52.3820 to 16.8780, // 0: платформа высадки
            52.3824 to 16.8780, // 1: пешеходный переход (~44 м)
            52.3824 to 16.8787  // 2: платформа посадки (~48 м)
        )
        val pedGraph = PedestrianGraph.buildInMemory(nodes, listOf(0 to 1, 1 to 2))
        val router = PedestrianRouter(inMemoryGraph = pedGraph)

        val transferRoute = router.routeFastSync(
            fromLat = 52.3820,
            fromLon = 16.8780,
            toLat = 52.3824,
            toLon = 16.8787,
            isSameStopPlatformChange = true
        )
        assertTrue("Пересадка >= 15 м должна строиться по графу OSM", transferRoute.isFromRoadGraph)
        assertEquals("Полилиния должна содержать промежуточную точку перехода", 3, transferRoute.points.size)

        // Короткий переход < 15 м — откат на прямую двухточечную линию
        val microTransfer = router.routeFastSync(
            fromLat = 52.38200,
            fromLon = 16.87800,
            toLat = 52.38205,
            toLon = 16.87805
        )
        assertEquals(2, microTransfer.points.size)
    }
}
