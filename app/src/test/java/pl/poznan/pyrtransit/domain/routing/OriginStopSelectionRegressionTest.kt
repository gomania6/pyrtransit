package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.location.PedestrianGraph
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.WalkDistanceSource
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings

/**
 * Регрессионные тесты выбора начальной остановки (сценарий 1200 м vs 1600 м на одну остановку дальше по ходу движения):
 * проверяют как итоговый маршрут, так и промежуточные стартовые кандидаты (RAPTOR seeds,
 * источники пешеходного расстояния, Парето-доминирование, дедупликацию, время ожидания и fallback).
 */
class OriginStopSelectionRegressionTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun dummyTicket(pricePln: Double = 4.0): TicketRecommendation = TicketRecommendation(
        pureDurationMinutes = 20,
        delayMinutes = 0,
        bufferMinutes = 5,
        totalEstimatedMinutes = 25,
        recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first().copy(
            pricePln = pricePln,
            pricePlnZonesAbcd = pricePln
        ),
        tightFitWarning = null,
        totalStopsPassed = 5,
        pekaCostPln = pricePln,
        cheapestChoice = CheapestTicketChoice.PEKA_TPORTMONETKA,
        savingsPln = 0.0,
        zones = listOf("A")
    )

    private fun makeJourney(
        id: String,
        tripId: String,
        line: String,
        boardStopId: String,
        boardStopName: String,
        boardLat: Double,
        walkDistM: Int,
        walkSec: Int,
        leaveHomeSec: Int,
        busDepSec: Int,
        arrSec: Int,
        transferCount: Int = 0
    ): TransitJourney {
        val walkLeg = JourneyLeg.WalkLeg(
            fromName = "Home",
            toStopId = boardStopId,
            toName = boardStopName,
            fromLat = 52.3400,
            fromLon = 16.8100,
            toLat = boardLat,
            toLon = 16.8100,
            distanceMeters = walkDistM,
            startTimeSec = leaveHomeSec,
            endTimeSec = leaveHomeSec + walkSec
        )
        val transitLeg = JourneyLeg.TransitLeg(
            tripId = tripId,
            routeShortName = line,
            routeType = 3,
            routeColorHex = null,
            headsign = "Górczyn PKM",
            shapeId = "SH_$line",
            delaySeconds = 0,
            stops = listOf(
                LegStop(boardStopId, boardStopName, "1", "B", boardLat, 16.8100, busDepSec, busDepSec),
                LegStop("DEST", "Górczyn PKM", "1", "A", 52.3820, 16.8780, arrSec, arrSec)
            ),
            startTimeSec = busDepSec,
            endTimeSec = arrSec
        )
        return TransitJourney(
            id = id,
            legs = listOf(walkLeg, transitLeg),
            departureTimeSec = leaveHomeSec,
            arrivalTimeSec = arrSec,
            transferCount = transferCount,
            ticketRecommendation = dummyTicket(),
            catchability = null
        )
    }

    /**
     * Основной регрессионный сценарий из задачи:
     * - Пользователь в точке A (дом).
     * - Остановка B — ~1200 м пешего пути по графу (прямая ~900 м).
     * - Остановка C — ~1600 м пешего пути по графу (прямая ~940 м), на одну остановку дальше по ходу маршрута (B -> C -> Dest).
     * - Проверяются режимы BEST, CONVENIENT, FASTEST и случай, когда у пользователя сохранён старый радиус 800 м
     *   (где ранее `maxGraphDist` обрезался на 1590 м, C проваливался в 1.25x fallback = 1175 м и обгонял B!).
     */
    @Test
    fun boardsAt1200mStopInsteadOf1600mDownstreamStop_acrossAllModesAndOutOfRadiusFallback() {
        val homeLat = 52.3400
        val homeLon = 16.8100

        // Остановка B: прямая ~900 м, путь по дорожкам Г-образный ~1200 м (0 -> 1 -> 2)
        // Остановка C: прямая ~940 м, путь по дорожкам с обходом квартала ~1600 м (0 -> 3 -> 4 -> 5)
        val nodes = listOf(
            homeLat to homeLon,        // 0: Дом (A)
            52.3454 to 16.8100,        // 1: 600 м на север
            52.3454 to 16.8188,        // 2: +600 м на восток -> B (итого ~1200 м пешком, ~848 м по прямой)
            52.3360 to 16.8100,        // 3: 445 м на юг (обход)
            52.3360 to 16.8212,        // 4: +762 м на восток
            52.3396 to 16.8212         // 5: +400 м на север -> C (итого ~1607 м пешком, ~764 м по прямой!)
        )
        val pedGraph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 1 to 2, 0 to 3, 3 to 4, 4 to 5)
        )
        val router = PedestrianRouter(inMemoryGraph = pedGraph)

        // Сначала проверяем сами оценки PedestrianRouter (единый источник для RAPTOR и UI)
        val multiEst = router.computeMultiSourceWalkEstimates(
            fromLat = homeLat,
            fromLon = homeLon,
            targets = listOf(nodes[2], nodes[5]),
            maxStraightMeters = 800.0
        )
        assertEquals(WalkDistanceSource.OFFLINE_GRAPH, multiEst[0].source)
        assertEquals(WalkDistanceSource.OFFLINE_GRAPH, multiEst[1].source)
        assertTrue("Ожидалось ~1200 м до B, получено ${multiEst[0].distanceMeters}", multiEst[0].distanceMeters in 1150..1260)
        assertTrue("Ожидалось ~1600 м до C, получено ${multiEst[1].distanceMeters}", multiEst[1].distanceMeters in 1550..1670)
        assertTrue("Путь до B должен быть строго короче пути до C", multiEst[0].distanceMeters < multiEst[1].distanceMeters)

        val stops = listOf(
            StopEntity("STOP_B", "B1", "Komorniki B (1200m)", nodes[2].first, nodes[2].second, "B", "1"),
            StopEntity("STOP_C", "C1", "Komorniki C (1600m)", nodes[5].first, nodes[5].second, "B", "1"),
            StopEntity("STOP_DEST", "D1", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(RouteEntity("R703", "ztm", "703", "703", 3, "15803D", "FFFFFF"))
        val trips = listOf(
            TripEntity("T703_1", "R703", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T703_2", "R703", "WK", "Górczyn PKM", 0, "")
        )
        // Автобус идёт B -> C -> DEST (C на одну остановку дальше по ходу движения, +2 мин)
        val stopTimes = listOf(
            StopTimeEntity("T703_1", 1, "STOP_B", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T703_1", 2, "STOP_C", sec(8, 32), sec(8, 32)),
            StopTimeEntity("T703_1", 3, "STOP_DEST", sec(8, 50), sec(8, 50)),
            StopTimeEntity("T703_2", 1, "STOP_B", sec(8, 50), sec(8, 50)),
            StopTimeEntity("T703_2", 2, "STOP_C", sec(8, 52), sec(8, 52)),
            StopTimeEntity("T703_2", 3, "STOP_DEST", sec(9, 10), sec(9, 10))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine(pedestrianRouter = router, collectOriginDiagnostics = true)

        val settingsVariants = listOf(
            TripSettings(routePreference = RoutePreference.BEST, maxOriginWalkMeters = 1200),
            TripSettings(routePreference = RoutePreference.CONVENIENT, maxOriginWalkMeters = 1200),
            TripSettings(routePreference = RoutePreference.FASTEST, maxOriginWalkMeters = 1200),
            // Старый пользовательский лимит 800 м (out-of-radius fallback!)
            TripSettings(routePreference = RoutePreference.BEST, maxOriginWalkMeters = 800)
        )

        for (settings in settingsVariants) {
            val results = engine.searchUpcomingJourneys(
                data = schedule,
                originStopId = null,
                originLat = homeLat,
                originLon = homeLon,
                targetStopId = "STOP_DEST",
                departureTimeSec = sec(8, 0),
                tripSettings = settings,
                originName = "Home"
            )
            assertTrue("Должны быть найдены маршруты для $settings", results.isNotEmpty())
            val firstJourney = results.first()
            val boardStop = firstJourney.transitLegs.first().boardingStop.stopId
            assertEquals("Для $settings должна выбираться ближняя остановка STOP_B (1200 м), а не STOP_C (1600 м)", "STOP_B", boardStop)

            val walkLeg = firstJourney.legs.first() as JourneyLeg.WalkLeg
            assertTrue("Пеший участок должен соответствовать ~1200 м, получено ${walkLeg.distanceMeters}", walkLeg.distanceMeters in 1150..1260)

            // Проверяем промежуточных кандидатов через диагностику
            val diag = engine.lastOriginDiagnostics
            assertNotNull("Диагностика стартовых кандидатов должна быть заполнена", diag)
            val candB = diag!!.candidates.firstOrNull { it.stopId == "STOP_B" }
            val candC = diag.candidates.firstOrNull { it.stopId == "STOP_C" }
            assertNotNull("Кандидат STOP_B должен присутствовать в диагностике", candB)
            assertNotNull("Кандидат STOP_C должен присутствовать в диагностике", candC)
            assertTrue("STOP_B должен попасть в RAPTOR seeds", candB!!.includedInSeeds)
            assertTrue("STOP_C должен попасть в RAPTOR seeds", candC!!.includedInSeeds)
            assertEquals(WalkDistanceSource.OFFLINE_GRAPH, candB.distanceSource)
            assertEquals(WalkDistanceSource.OFFLINE_GRAPH, candC.distanceSource)
            assertTrue("Ожидалось >= 1 доступного отправления на STOP_B", candB.availableDeparturesCount >= 1)
            assertEquals(sec(8, 30), candB.earliestFeasibleDepartureSec)
            assertTrue("STOP_B должен быть помечен победителем", candB.isWinner)
            assertFalse("STOP_C не должен быть победителем", candC.isWinner)
            assertEquals("STOP_B", diag.winningStopId)
            assertNotNull(diag.winningReason)
            assertTrue(diag.formatSummary().contains("STOP_B"))
        }
    }

    /**
     * Тест на потерю ближайшей остановки на границе прямого радиуса (RAPTOR seeds):
     * - Остановка C находится в 1140 м по прямой (внутри 1200 м), но реальный пеший обход = ~1600 м.
     * - Остановка B находится в 1225 м по прямой (чуть за границей 1200 м!), но идёт по прямой дороге = ~1225 м!
     * Ранее `forEachStopWithinRadius(1200.0)` вообще не включал B в RAPTOR seeds, оставляя только C (1600 м).
     */
    @Test
    fun closerRoadStopJustOutsideStraightRadius_isExpandedIntoRaptorSeedsAndWins() {
        val homeLat = 52.3400
        val homeLon = 16.8100

        // B: строго на север 1225 м (прямая = 1225 м, дорога = 1225 м)
        val stopBLat = 52.3510 // ~1224 м на север
        val stopBLon = 16.8100

        // C: 1120 м по прямой на юг-восток, но дорога идёт в обход ~1600 м
        val nodes = listOf(
            homeLat to homeLon,        // 0: Дом
            stopBLat to stopBLon,      // 1: B (~1224 м по прямой и по дороге)
            52.3330 to 16.8100,        // 2: ~778 м на юг
            52.3330 to 16.8220         // 3: +816 м на восток -> C (~1594 м по дороге, ~1127 м по прямой!)
        )
        val pedGraph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 0 to 2, 2 to 3)
        )
        val router = PedestrianRouter(inMemoryGraph = pedGraph)

        val stops = listOf(
            StopEntity("STOP_B_1225", "B", "Direct 1225m", nodes[1].first, nodes[1].second, "B", "1"),
            StopEntity("STOP_C_1600", "C", "Detour 1600m", nodes[3].first, nodes[3].second, "B", "1"),
            StopEntity("STOP_DEST", "D", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(RouteEntity("R703", "ztm", "703", "703", 3, null, null))
        val trips = listOf(TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""))
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "STOP_B_1225", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T703", 2, "STOP_C_1600", sec(8, 32), sec(8, 32)),
            StopTimeEntity("T703", 3, "STOP_DEST", sec(8, 50), sec(8, 50))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine(pedestrianRouter = router, collectOriginDiagnostics = true)

        val results = engine.searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "STOP_DEST",
            departureTimeSec = sec(8, 0),
            tripSettings = TripSettings(maxOriginWalkMeters = 1200)
        )

        assertTrue(results.isNotEmpty())
        assertEquals(
            "Ближайшая по дороге остановка STOP_B_1225 (1224 м) должна попасть в RAPTOR seeds и победить STOP_C_1600 (1594 м)",
            "STOP_B_1225",
            results.first().transitLegs.first().boardingStop.stopId
        )
        val diag = engine.lastOriginDiagnostics!!
        val candB = diag.candidates.firstOrNull { it.stopId == "STOP_B_1225" }
        assertNotNull("STOP_B_1225 должен присутствовать в диагностике", candB)
        assertTrue("STOP_B_1225 должен быть включён в RAPTOR seeds", candB!!.includedInSeeds)
        assertTrue(candB.walkDistanceMeters < diag.candidates.first { it.stopId == "STOP_C_1600" }.walkDistanceMeters)
    }

    /**
     * Тест на разные источники пешеходного расстояния (OFFLINE_GRAPH vs FALLBACK):
     * - Остановка B имеет реальный путь в графе (прямая ~850 м, по дорожкам ~1200 м, коэффициент 1.41x).
     * - Остановка C (прямая ~920 м, на одну остановку дальше) оторвана от графа (путь отсутствует -> FALLBACK).
     * Ранее fallback 920 * 1.25 = 1150 м занижал C ниже реального графового пути B (1200 м) и побеждал!
     */
    @Test
    fun mixedDistanceSources_disconnectedStopFallbackDoesNotUndercutVerifiedGraphStop() {
        val homeLat = 52.3400
        val homeLon = 16.8100

        // Связная дорожка есть только до B (~1200 м); C находится на изолированном сегменте без связи с домом
        val nodes = listOf(
            homeLat to homeLon,        // 0: Дом
            52.3454 to 16.8100,        // 1: 600 м на север
            52.3454 to 16.8188,        // 2: +600 м на восток -> B (~1200 м по графу, ~848 м по прямой)
            52.3320 to 16.8135,        // 3: изолированный узел возле C (~920 м по прямой от дома)
            52.3322 to 16.8138         // 4: изолированное ребро возле C (нет связи с узлом 0!)
        )
        val pedGraph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 1 to 2, 3 to 4)
        )
        val router = PedestrianRouter(inMemoryGraph = pedGraph)

        val estimates = router.computeMultiSourceWalkEstimates(
            fromLat = homeLat,
            fromLon = homeLon,
            targets = listOf(nodes[2], nodes[3]),
            maxStraightMeters = 1200.0
        )
        assertEquals("Для B должен использоваться офлайн-граф", WalkDistanceSource.OFFLINE_GRAPH, estimates[0].source)
        assertEquals("Для изолированной C должен использоваться FALLBACK", WalkDistanceSource.FALLBACK, estimates[1].source)
        assertTrue(
            "Fallback для C (${estimates[1].distanceMeters} м) не должен занижать дистанцию относительно реального графа B (${estimates[0].distanceMeters} м)",
            estimates[1].distanceMeters > estimates[0].distanceMeters
        )

        val stops = listOf(
            StopEntity("STOP_B", "B", "Graph Stop B", nodes[2].first, nodes[2].second, "B", "1"),
            StopEntity("STOP_C", "C", "Disconnected Stop C", nodes[3].first, nodes[3].second, "B", "1"),
            StopEntity("STOP_DEST", "D", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(RouteEntity("R703", "ztm", "703", "703", 3, null, null))
        val trips = listOf(TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""))
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "STOP_B", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T703", 2, "STOP_C", sec(8, 32), sec(8, 32)),
            StopTimeEntity("T703", 3, "STOP_DEST", sec(8, 50), sec(8, 50))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine(pedestrianRouter = router, collectOriginDiagnostics = true)

        val results = engine.searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "STOP_DEST",
            departureTimeSec = sec(8, 0)
        )
        assertTrue(results.isNotEmpty())
        assertEquals("STOP_B", results.first().transitLegs.first().boardingStop.stopId)

        val diag = engine.lastOriginDiagnostics!!
        assertEquals(WalkDistanceSource.OFFLINE_GRAPH, diag.candidates.first { it.stopId == "STOP_B" }.distanceSource)
        assertEquals(WalkDistanceSource.FALLBACK, diag.candidates.first { it.stopId == "STOP_C" }.distanceSource)
    }

    /**
     * Тест на Парето-доминирование при разных пеших подходах:
     * 1. Посадка на дальней следующей остановке C (автобус позже на 2 мин, выход из дома раньше на 4 мин, +400 м пешком)
     *    НЕ должна удалять посадку на ближней остановке B в `pruneStrictlyDominated`.
     * 2. Даже если выход из дома для дальней остановки C чуть позже (+30 сек), +400 м ходьбы (+348 сек)
     *    НЕ дают права удалять ближний вариант B в `pruneStrictTemporalDominance` и `pruneStrictlyDominated`.
     * 3. В Range-RAPTOR обратные пробы не должны смешивать бакеты 1200 м (bucket 6) и 1600 м (bucket 9).
     */
    @Test
    fun paretoDominance_differentWalkApproachesNeverEliminateBetterCloserStop() {
        val settings = TripSettings(routePreference = RoutePreference.BEST)

        // Случай 1: C отправляется на транспорте позже (08:27 > 08:25) и приезжает на 1 сек раньше (08:44:59 <= 08:45:00),
        // но заставляет выйти из дома на 4 минуты раньше и идти 1600 м вместо 1200 м!
        val boardB = makeJourney(
            id = "board_B_1200m",
            tripId = "T_B",
            line = "703",
            boardStopId = "STOP_B",
            boardStopName = "Stop B",
            boardLat = 52.350,
            walkDistM = 1200,
            walkSec = 1044,
            leaveHomeSec = sec(8, 7, 36),
            busDepSec = sec(8, 25, 0),
            arrSec = sec(8, 45, 0)
        )
        val boardCDownstream = makeJourney(
            id = "board_C_1600m",
            tripId = "T_C",
            line = "703",
            boardStopId = "STOP_C",
            boardStopName = "Stop C",
            boardLat = 52.354,
            walkDistM = 1600,
            walkSec = 1392,
            leaveHomeSec = sec(8, 3, 48),
            busDepSec = sec(8, 27, 0),
            arrSec = sec(8, 44, 59)
        )

        val afterPareto = GeneralizedCostRanker.pruneStrictlyDominated(listOf(boardB, boardCDownstream), settings)
        assertTrue(
            "Вариант с ближней остановкой B (1200 м) не должен удаляться дальней остановкой C (1600 м)",
            afterPareto.any { it.id == "board_B_1200m" }
        )
        assertTrue(
            "GeneralizedCost для ближней остановки B должен быть строго лучше C",
            GeneralizedCostRanker.score(boardB, settings) < GeneralizedCostRanker.score(boardCDownstream, settings)
        )

        // Случай 2: C выходит из дома на 30 сек позже (08:08:06 vs 08:07:36), но пешком +348 сек (+400 м)
        val boardCSlightlyLaterHome = makeJourney(
            id = "board_C_later_home",
            tripId = "T_C2",
            line = "703",
            boardStopId = "STOP_C",
            boardStopName = "Stop C",
            boardLat = 52.354,
            walkDistM = 1600,
            walkSec = 1392,
            leaveHomeSec = sec(8, 8, 6),
            busDepSec = sec(8, 31, 18),
            arrSec = sec(8, 45, 0)
        )
        val afterTemporal = GeneralizedCostRanker.pruneStrictTemporalDominance(listOf(boardB, boardCSlightlyLaterHome))
        assertTrue(
            "pruneStrictTemporalDominance не должен удалять 1200 м вариант ради +30 сек дома ценой +400 м ходьбы",
            afterTemporal.any { it.id == "board_B_1200m" }
        )
        val afterPareto2 = GeneralizedCostRanker.pruneStrictlyDominated(listOf(boardB, boardCSlightlyLaterHome), settings)
        assertTrue(
            "pruneStrictlyDominated не должен удалять 1200 м вариант с лучшим GeneralizedCost",
            afterPareto2.any { it.id == "board_B_1200m" }
        )

        // Случай 3: Range-RAPTOR с двумя независимыми маршрутами (на C позже отправление -> обрабатывается в более поздней пробе!)
        // Проверяем, что RANGE_WALK_BUCKETS не схлопывает 1200 м (1044с -> bucket 6) и 1600 м (1392с -> bucket 9) в один бакет!
        val stops = listOf(
            StopEntity("STOP_B", "B", "Stop B", 52.3508, 16.8100, "B", "1"), // ~1200 м
            StopEntity("STOP_C", "C", "Stop C", 52.3544, 16.8100, "B", "1"), // ~1600 м
            StopEntity("DEST", "D", "Dest", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_B", "ztm", "703", "703", 3, null, null),
            RouteEntity("R_C", "ztm", "707", "707", 3, null, null)
        )
        val trips = listOf(
            TripEntity("T_B", "R_B", "WK", "Dest", 0, ""),
            TripEntity("T_C", "R_C", "WK", "Dest", 0, "")
        )
        val stopTimes = listOf(
            // От STOP_B: выходим в 08:05:36 (1200м = 17:24), автобус 08:23 -> прибытие 08:45
            StopTimeEntity("T_B", 1, "STOP_B", sec(8, 23), sec(8, 23)),
            StopTimeEntity("T_B", 2, "DEST", sec(8, 45), sec(8, 45)),
            // От STOP_C: выходим в 08:06:48 (1600м = 23:12 -> более поздняя проба Range-RAPTOR!), автобус 08:30 -> прибытие 08:45
            StopTimeEntity("T_C", 1, "STOP_C", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T_C", 2, "DEST", sec(8, 45), sec(8, 45))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val rangeResults = RaptorEngine().searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = 52.3400,
            originLon = 16.8100,
            targetStopId = "DEST",
            departureTimeSec = sec(8, 0),
            tripSettings = TripSettings(routePreference = RoutePreference.BEST)
        )
        assertTrue(
            "Range-RAPTOR не должен отбрасывать маршрут от STOP_B (1200 м) из-за более поздней пробы от STOP_C (1600 м)",
            rangeResults.any { it.transitLegs.first().boardingStop.stopId == "STOP_B" }
        )
    }

    /**
     * Тест на дедупликацию маршрутов с разными стартовыми остановками (один и тот же рейс и одна цепочка линий).
     */
    @Test
    fun deduplication_differentOriginStops_keepsCloserStopWithBetterCost() {
        val settings = TripSettings(routePreference = RoutePreference.BEST)
        val nearStop = makeJourney(
            id = "near_B",
            tripId = "T_703_1",
            line = "703",
            boardStopId = "STOP_B",
            boardStopName = "Stop B",
            boardLat = 52.350,
            walkDistM = 1200,
            walkSec = 1044,
            leaveHomeSec = sec(8, 7, 36),
            busDepSec = sec(8, 25, 0),
            arrSec = sec(8, 45, 0)
        )
        val farStopSameTrip = makeJourney(
            id = "far_C_same_trip",
            tripId = "T_703_1",
            line = "703",
            boardStopId = "STOP_C",
            boardStopName = "Stop C",
            boardLat = 52.354,
            walkDistM = 1600,
            walkSec = 1392,
            leaveHomeSec = sec(8, 3, 48),
            busDepSec = sec(8, 27, 0),
            arrSec = sec(8, 45, 0)
        )
        val farStopDiffTripSameLine = farStopSameTrip.copy(
            id = "far_C_diff_trip",
            legs = listOf(
                farStopSameTrip.legs[0],
                (farStopSameTrip.legs[1] as JourneyLeg.TransitLeg).copy(
                    tripId = "T_703_ALT",
                    startTimeSec = sec(8, 25, 40)
                )
            )
        )

        val tripDeduped = GeneralizedCostRanker.deduplicateByTripChain(listOf(farStopSameTrip, nearStop))
        assertEquals(listOf("near_B"), tripDeduped.map { it.id })

        val walkAheadPruned = GeneralizedCostRanker.pruneWalkAheadSameTrip(listOf(farStopSameTrip, nearStop))
        assertEquals(listOf("near_B"), walkAheadPruned.map { it.id })

        val lineChainDeduped = GeneralizedCostRanker.deduplicateLineChains(
            listOf(farStopDiffTripSameLine, nearStop),
            settings
        )
        assertEquals(listOf("near_B"), lineChainDeduped.map { it.id })
    }

    /**
     * Тест на разницу во времени ожидания транспорта и обоснованный выбор дальней остановки:
     * алгоритм НЕ должен искусственно всегда выбирать ближайшую остановку —
     * если на B нужно ждать 40 минут (прибытие 09:20), а на C (1600 м) автобус уходит сразу и привозит в 08:45,
     * более дальняя остановка C должна обоснованно победить!
     * Также проверяем корректный учёт задержки GTFS-RT.
     */
    @Test
    fun waitingTimeDifference_fartherStopWinsWhenScheduleAndArrivalJustifyExtraWalk() {
        val homeLat = 52.3400
        val homeLon = 16.8100
        val nodes = listOf(
            homeLat to homeLon,        // 0: Дом
            52.3454 to 16.8100,        // 1: 600 м
            52.3454 to 16.8188,        // 2: B (~1200 м пешком)
            52.3360 to 16.8100,        // 3: 445 м
            52.3360 to 16.8212,        // 4: +762 м
            52.3396 to 16.8212         // 5: C (~1607 м пешком)
        )
        val pedGraph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 1 to 2, 0 to 3, 3 to 4, 4 to 5)
        )
        val router = PedestrianRouter(inMemoryGraph = pedGraph)

        val stops = listOf(
            StopEntity("STOP_B", "B", "Near Slow Stop B", nodes[2].first, nodes[2].second, "B", "1"),
            StopEntity("STOP_C", "C", "Far Express Stop C", nodes[5].first, nodes[5].second, "B", "1"),
            StopEntity("DEST", "D", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R703", "ztm", "703", "703", 3, null, null),
            RouteEntity("R716", "ztm", "716", "716", 3, null, null)
        )
        val trips = listOf(
            TripEntity("T_B_LATE", "R703", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T_C_FAST", "R716", "WK", "Górczyn PKM", 0, "")
        )
        val stopTimes = listOf(
            // От B: только в 09:00 -> прибытие 09:20 (долгое ожидание)
            StopTimeEntity("T_B_LATE", 1, "STOP_B", sec(9, 0), sec(9, 0)),
            StopTimeEntity("T_B_LATE", 2, "DEST", sec(9, 20), sec(9, 20)),
            // От C: в 08:26 -> прибытие 08:42 (на 38 минут раньше!)
            StopTimeEntity("T_C_FAST", 1, "STOP_C", sec(8, 26), sec(8, 26)),
            StopTimeEntity("T_C_FAST", 2, "DEST", sec(8, 42), sec(8, 42))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine(pedestrianRouter = router, collectOriginDiagnostics = true)

        val results = engine.searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "DEST",
            departureTimeSec = sec(8, 0),
            tripSettings = TripSettings(routePreference = RoutePreference.BEST)
        )

        assertTrue(results.isNotEmpty())
        assertEquals(
            "При выигрыше 38 мин прибытия дальняя остановка STOP_C должна обоснованно быть первой",
            "STOP_C",
            results.first().transitLegs.first().boardingStop.stopId
        )

        val diag = engine.lastOriginDiagnostics!!
        val candC = diag.candidates.first { it.stopId == "STOP_C" }
        assertTrue(candC.isWinner)
        assertNotNull(candC.waitTimeSeconds)
        assertEquals(sec(8, 42), candC.arrivalTimeSec)

        // GTFS-RT задержка: если T_B_LATE на самом деле был раньше (08:20), но опоздал на +4 мин (08:24) —
        // пользователь успевает на B и снова должен выбрать B, а не C!
        val rtTrips = listOf(
            TripEntity("T_RT", "R703", "WK", "Górczyn PKM", 0, "")
        )
        val rtStopTimes = listOf(
            StopTimeEntity("T_RT", 1, "STOP_B", sec(8, 15), sec(8, 15)), // без задержки не успеваем (8:17:24 > 8:15)
            StopTimeEntity("T_RT", 2, "STOP_C", sec(8, 25), sec(8, 25)),
            StopTimeEntity("T_RT", 3, "DEST", sec(8, 45), sec(8, 45))
        )
        val rtSchedule = TransitGraphBuilder.build(20261210, stops, routes, rtTrips, rtStopTimes, emptyList())
        val rtResults = engine.searchUpcomingJourneys(
            data = rtSchedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "DEST",
            departureTimeSec = sec(8, 0),
            tripDelays = mapOf("T_RT" to 5 * 60), // +5 мин задержки -> отправление с B в 08:20, успеваем!
            tripSettings = TripSettings(routePreference = RoutePreference.BEST)
        )
        assertTrue(rtResults.isNotEmpty())
        assertEquals(
            "С задержкой GTFS-RT +5 мин пользователь успевает на ближнюю STOP_B и не должен идти до STOP_C",
            "STOP_B",
            rtResults.first().transitLegs.first().boardingStop.stopId
        )
    }

    /**
     * Тест на отсутствие пешеходного пути в графе и корректность fallback-маршрутизации:
     * 1. При полностью разорванном графе (нет пути от дома ни к B, ни к C) используется FALLBACK,
     *    причём ближняя остановка B всё равно побеждает дальнюю C.
     * 2. При отсутствии загруженного офлайн-графа (`inMemoryGraph = null`) fallback-маршрутизация
     *    работает детерминированно (1.25x) и выбирает B вместо C.
     */
    @Test
    fun missingPedestrianGraphPath_andNoGraphFallback_routeCorrectlyAndPickCloserStop() {
        val homeLat = 52.3400
        val homeLon = 16.8100
        val stopBLat = 52.3486 // ~957 м по прямой -> 1.25x ~1196 м
        val stopCLat = 52.3515 // ~1280 м по прямой -> 1.25x ~1600 м

        val stops = listOf(
            StopEntity("STOP_B", "B", "Stop B", stopBLat, homeLon, "B", "1"),
            StopEntity("STOP_C", "C", "Stop C", stopCLat, homeLon, "B", "1"),
            StopEntity("DEST", "D", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(RouteEntity("R703", "ztm", "703", "703", 3, null, null))
        val trips = listOf(TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""))
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "STOP_B", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T703", 2, "STOP_C", sec(8, 32), sec(8, 32)),
            StopTimeEntity("T703", 3, "DEST", sec(8, 50), sec(8, 50))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())

        // 1. Граф загружен, но у дома нет рёбер до остановок (полный разрыв)
        val disconnectedGraph = PedestrianGraph.buildInMemory(
            nodes = listOf(
                52.4500 to 16.9500, // далеко от дома и остановок
                52.4510 to 16.9510
            ),
            undirectedEdges = listOf(0 to 1)
        )
        val routerDisconnected = PedestrianRouter(inMemoryGraph = disconnectedGraph)
        val engineDisconnected = RaptorEngine(pedestrianRouter = routerDisconnected, collectOriginDiagnostics = true)

        val discResults = engineDisconnected.searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "DEST",
            departureTimeSec = sec(8, 0),
            tripSettings = TripSettings(maxOriginWalkMeters = 1200)
        )
        assertTrue(discResults.isNotEmpty())
        assertEquals("STOP_B", discResults.first().transitLegs.first().boardingStop.stopId)
        val discDiag = engineDisconnected.lastOriginDiagnostics!!
        assertEquals(WalkDistanceSource.FALLBACK, discDiag.candidates.first { it.stopId == "STOP_B" }.distanceSource)

        // 2. Офлайн-граф вообще отсутствует (null) -> детерминированный fallback 1.25x
        val routerNoGraph = PedestrianRouter(inMemoryGraph = null)
        val estNoGraph = routerNoGraph.computeMultiSourceWalkEstimates(
            fromLat = homeLat,
            fromLon = homeLon,
            targets = listOf(stopBLat to homeLon, stopCLat to homeLon),
            maxStraightMeters = 1200.0
        )
        assertEquals(WalkDistanceSource.FALLBACK, estNoGraph[0].source)
        assertEquals(WalkDistanceSource.FALLBACK, estNoGraph[1].source)
        assertTrue(estNoGraph[0].distanceMeters in 1150..1240)
        assertTrue(estNoGraph[1].distanceMeters in 1550..1650)

        val engineNoGraph = RaptorEngine(pedestrianRouter = routerNoGraph, collectOriginDiagnostics = true)
        val noGraphResults = engineNoGraph.searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "DEST",
            departureTimeSec = sec(8, 0),
            tripSettings = TripSettings(maxOriginWalkMeters = 1200)
        )
        assertTrue(noGraphResults.isNotEmpty())
        assertEquals("STOP_B", noGraphResults.first().transitLegs.first().boardingStop.stopId)
        assertNull(engineNoGraph.lastOriginDiagnostics!!.candidates.first { it.stopId == "STOP_B" }.exclusionReason)
    }

    /**
     * Тест ночного окна (23:10, радиус 2300 м):
     * и B (1200 м), и C (1600 м) попадают в ночной радиус, и при прочих равных выбирается ближняя B.
     */
    @Test
    fun nightWindow_1200mVs1600m_picksCloserStopOnNightLine() {
        val homeLat = 52.3400
        val homeLon = 16.8100
        val nodes = listOf(
            homeLat to homeLon,
            52.3454 to 16.8100,
            52.3454 to 16.8188, // B: ~1200 м
            52.3360 to 16.8100,
            52.3360 to 16.8212,
            52.3396 to 16.8212  // C: ~1607 м
        )
        val pedGraph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 1 to 2, 0 to 3, 3 to 4, 4 to 5)
        )
        val router = PedestrianRouter(inMemoryGraph = pedGraph)

        val stops = listOf(
            StopEntity("STOP_B", "B", "Night Stop B", nodes[2].first, nodes[2].second, "B", "1"),
            StopEntity("STOP_C", "C", "Night Stop C", nodes[5].first, nodes[5].second, "B", "1"),
            StopEntity("DEST", "D", "Rondo Kaponiera", 52.4080, 16.9120, "A", "1")
        )
        val routes = listOf(RouteEntity("R250", "ztm", "250", "250", 3, null, null))
        val trips = listOf(TripEntity("T250_1", "R250", "WK", "Rondo Kaponiera", 0, ""))
        val stopTimes = listOf(
            StopTimeEntity("T250_1", 1, "STOP_B", sec(23, 40), sec(23, 40)),
            StopTimeEntity("T250_1", 2, "STOP_C", sec(23, 42), sec(23, 42)),
            StopTimeEntity("T250_1", 3, "DEST", sec(24, 5), sec(24, 5))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine(pedestrianRouter = router, collectOriginDiagnostics = true)

        val results = engine.searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = homeLat,
            originLon = homeLon,
            targetStopId = "DEST",
            departureTimeSec = sec(23, 10)
        )
        assertTrue(results.isNotEmpty())
        assertEquals("STOP_B", results.first().transitLegs.first().boardingStop.stopId)
        val diag = engine.lastOriginDiagnostics!!
        assertEquals("STOP_B", diag.winningStopId)
        assertTrue(diag.candidates.any { it.stopId == "STOP_C" && it.includedInSeeds })
    }
}
