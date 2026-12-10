package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.gtfs.FootpathGenerator
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.location.PedestrianGraph
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.worker.GtfsSyncWorker
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.config.ZtmTariffConfig

class RaptorComprehensiveUpgradeTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    @Test
    fun stopClusterAndRailLinking_findsDirectNightBuses213And223_andLinksGorczynRailToZtm() {
        val stops = listOf(
            // Разнесённые платформы Rondo Kaponiera + соседняя Roosevelta (~230 м)
            StopEntity("RKAP_TRAM", "RKAP01", "Rondo Kaponiera", 52.4080, 16.9118, "A", "1"),
            StopEntity("RKAP_BUS", "RKAP42", "Rondo Kaponiera", 52.4089, 16.9134, "A", "42"),
            StopEntity("ROOS", "ROOS01", "Roosevelta", 52.4099, 16.9102, "A", "1"),
            // Узел Górczyn PKM + станция Poznań Górczyn (~220 м)
            StopEntity("GOR_PKM1", "GOR01", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("GOR_PKM2", "GOR02", "Górczyn PKM", 52.3825, 16.8785, "A", "2"),
            StopEntity("rail_PGOR", "PGOR", "Poznań Górczyn", 52.3802, 16.8772, "A", "1"),
            StopEntity("rail_PGL", "PGL", "Poznań Główny", 52.4021, 16.9122, "A", "2")
        )
        val routes = listOf(
            RouteEntity("R213", "ztm", "213", "213", 3, "1E293B", "FFFFFF"),
            RouteEntity("R223", "ztm", "223", "223", 3, "1E293B", "FFFFFF"),
            RouteEntity("rail_KW1", "rail_KW", "KW", "Poznań Główny - Poznań Górczyn", 2, "EA1A35", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T213", "R213", "WK", "Dębiec PKM", 0, ""),
            TripEntity("T223", "R223", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T_KW", "rail_KW1", "rail_WK", "Poznań Górczyn", 0, "")
        )
        val stopTimes = listOf(
            // 213 едет с другой платформы Rondo Kaponiera до другой платформы Górczyn PKM
            StopTimeEntity("T213", 1, "RKAP_BUS", sec(1, 10), sec(1, 10)),
            StopTimeEntity("T213", 2, "GOR_PKM2", sec(1, 28), sec(1, 28)),
            // 223 стартует с соседней остановки Roosevelta (в 230 м Stop Cluster) до Górczyn PKM
            StopTimeEntity("T223", 1, "ROOS", sec(1, 25), sec(1, 25)),
            StopTimeEntity("T223", 2, "GOR_PKM1", sec(1, 44), sec(1, 44)),
            // Поезд заканчивается на ж/д станции Poznań Górczyn (~220 м до Górczyn PKM)
            StopTimeEntity("T_KW", 1, "rail_PGL", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T_KW", 2, "rail_PGOR", sec(8, 7), sec(8, 7))
        )
        val footpaths = FootpathGenerator.generateFootpaths(stops)
        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, footpaths)
        val engine = RaptorEngine()

        // 1. Ночной поиск Rondo Kaponiera -> Górczyn PKM (через разные платформы + Stop Cluster)
        val nightResults = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RKAP_TRAM",
            originLat = 52.4080,
            originLon = 16.9118,
            targetStopId = "GOR_PKM1",
            departureTimeSec = sec(1, 0),
            limit = 5
        )
        val linesFound = nightResults.flatMap { j -> j.transitLegs.map { it.routeShortName } }.toSet()
        assertTrue("Должен найти прямой ночной автобус 213: найдено $linesFound", "213" in linesFound)
        assertTrue("Должен найти прямой ночной автобус 223 через Stop Cluster 350м: найдено $linesFound", "223" in linesFound)

        // 2. Поиск Rondo Kaponiera -> Poznań Górczyn (ж/д станция) находит автобус 213 к Górczyn PKM + переход 350м
        val toRailStation = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RKAP_TRAM",
            originLat = 52.4080,
            originLon = 16.9118,
            targetStopId = "rail_PGOR",
            departureTimeSec = sec(1, 0),
            limit = 5
        )
        assertTrue("Должен связывать Górczyn PKM и ж/д станцию Poznań Górczyn в радиусе 350 м", toRailStation.isNotEmpty())
        assertEquals("213", toRailStation.first().transitLegs.first().routeShortName)
    }

    @Test
    fun poznanHubTransferMatrix_enforcesHubMinimumsAndSkipsUnrealisticShortTransfers() {
        // Проверка значений справочника для ключевых развязок Познани
        val kaponieraCross = PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = "RKAP_U", fromStopName = "Rondo Kaponiera",
            toStopId = "ROOS_1", toStopName = "Roosevelta",
            distanceMeters = 180
        )
        assertEquals(300, kaponieraCross)

        val kaponieraSameHub = PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = "RKAP_1", fromStopName = "Rondo Kaponiera",
            toStopId = "RKAP_2", toStopName = "Rondo Kaponiera",
            distanceMeters = 70
        )
        assertEquals(240, kaponieraSameHub)

        val glownyRail = PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = "rail_PGL", fromStopName = "Poznań Główny",
            toStopId = "ZTM_DWZ", toStopName = "Dworzec Zachodni",
            distanceMeters = 240
        )
        assertEquals(360, glownyRail)

        val ratajeHub = PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = "RRAT_B", fromStopName = "Rondo Rataje",
            toStopId = "RRAT_T", toStopName = "Rondo Rataje",
            distanceMeters = 90
        )
        assertEquals(240, ratajeHub)

        val srodkaHub = PoznanHubTransferMatrix.minTransferSeconds(
            fromStopId = "RSR_1", fromStopName = "Rondo Śródka",
            toStopId = "RSR_2", toStopName = "Rondo Śródka",
            distanceMeters = 80
        )
        assertEquals(180, srodkaHub)

        // В RAPTOR пересадка на Rondo Kaponiera с запасом 2 мин (120 с < 300 с) пропускается в пользу рейса через 6 мин (360 с)
        val stops = listOf(
            StopEntity("S_START", "ST", "Junikowo", 52.3820, 16.8260, "A", "1"),
            StopEntity("RKAP_T", "RK1", "Rondo Kaponiera", 52.4080, 16.9118, "A", "1"),
            StopEntity("ROOS", "RO1", "Roosevelta", 52.4095, 16.9102, "A", "1"),
            StopEntity("S_END", "EN", "Os. Sobieskiego", 52.4630, 16.9160, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R15", "ztm", "15", "15", 0, null, null),
            RouteEntity("R169", "ztm", "169", "169", 3, null, null)
        )
        val trips = listOf(
            TripEntity("T15", "R15", "WK", "Rondo Kaponiera", 0, ""),
            TripEntity("T169_TIGHT", "R169", "WK", "Os. Sobieskiego", 0, ""),
            TripEntity("T169_SAFE", "R169", "WK", "Os. Sobieskiego", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T15", 1, "S_START", sec(10, 0), sec(10, 0)),
            StopTimeEntity("T15", 2, "RKAP_T", sec(10, 15), sec(10, 15)),
            // 10:17 — всего 2 мин на переход подземка -> Roosevelta (< 300 с по матрице!)
            StopTimeEntity("T169_TIGHT", 1, "ROOS", sec(10, 17), sec(10, 17)),
            StopTimeEntity("T169_TIGHT", 2, "S_END", sec(10, 32), sec(10, 32)),
            // 10:21 — 6 мин на переход (>= 300 с)
            StopTimeEntity("T169_SAFE", 1, "ROOS", sec(10, 21), sec(10, 21)),
            StopTimeEntity("T169_SAFE", 2, "S_END", sec(10, 36), sec(10, 36))
        )
        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, FootpathGenerator.generateFootpaths(stops))
        val results = RaptorEngine().searchFromStop(
            data = graph,
            originStopId = "S_START",
            targetStopId = "S_END",
            departureTimeSec = sec(9, 55)
        )
        assertEquals(1, results.size)
        assertEquals("T169_SAFE", results.first().transitLegs[1].tripId)
    }

    @Test
    fun overnightAfterMidnightTrips_fromYesterdayService_areFoundAt0100And0500() {
        val stops = listOf(
            StopEntity("RKAP", "RK1", "Rondo Kaponiera", 52.4082, 16.9125, "A", "1"),
            StopEntity("GOR", "GO1", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R213", "ztm", "213", "213", 3, "1E293B", "FFFFFF"),
            RouteEntity("R5", "ztm", "5", "5", 0, "007A5E", "FFFFFF")
        )
        // Сегодняшние дневные рейсы (с 05:30)
        val todayTrips = listOf(TripEntity("T5_DAY", "R5", "SAT", "Górczyn PKM", 0, ""))
        val todayStopTimes = listOf(
            StopTimeEntity("T5_DAY", 1, "RKAP", sec(5, 30), sec(5, 30)),
            StopTimeEntity("T5_DAY", 2, "GOR", sec(5, 45), sec(5, 45))
        )
        // Вчерашние ночные рейсы GTFS >= 24:00:00 (25:15:00 -> 01:15 и 29:00:00 -> 05:00)
        val yesterdayTrips = listOf(
            TripEntity("T213_0115", "R213", "FRI", "Górczyn PKM", 0, ""),
            TripEntity("T213_0500", "R213", "FRI", "Górczyn PKM", 0, "")
        )
        val yesterdayStopTimes = listOf(
            StopTimeEntity("T213_0115", 1, "RKAP", sec(25, 15), sec(25, 15)),
            StopTimeEntity("T213_0115", 2, "GOR", sec(25, 33), sec(25, 33)),
            StopTimeEntity("T213_0500", 1, "RKAP", sec(29, 0), sec(29, 0)),
            StopTimeEntity("T213_0500", 2, "GOR", sec(29, 18), sec(29, 18))
        )

        val (mergedTrips, mergedStopTimes) = TransitGraphBuilder.mergeYesterdayOvernightTrips(
            todayTrips = todayTrips,
            todayStopTimes = todayStopTimes,
            yesterdayTrips = yesterdayTrips,
            yesterdayStopTimes = yesterdayStopTimes
        )
        val graph = TransitGraphBuilder.build(20261129, stops, routes, mergedTrips, mergedStopTimes, emptyList())
        val engine = RaptorEngine()

        // Поиск в 01:00 находит рейс 25:15:00 вчерашних суток как 01:15
        val res01 = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RKAP",
            originLat = 52.4082,
            originLon = 16.9125,
            targetStopId = "GOR",
            departureTimeSec = sec(1, 0),
            limit = 5
        )
        assertTrue(res01.any { it.transitLegs.first().routeShortName == "213" && it.departureTimeSec == sec(1, 15) })

        // Поиск в 04:50 находит рейс 29:00:00 вчерашних суток как 05:00
        val res05 = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RKAP",
            originLat = 52.4082,
            originLon = 16.9125,
            targetStopId = "GOR",
            departureTimeSec = sec(4, 50),
            limit = 5
        )
        assertTrue(res05.any { it.transitLegs.first().routeShortName == "213" && it.departureTimeSec == sec(5, 0) })

        assertTrue(TransportMode.isNightLine("299"))
    }

    @Test
    fun realtimeTransferValidator_rebooksBrokenTransferOrExcludesJourney() {
        val stops = listOf(
            StopEntity("S1", "S1", "Komorniki", 52.3400, 16.8100, "B", "1"),
            StopEntity("S2", "S2", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("S3", "S3", "Rondo Kaponiera", 52.4082, 16.9125, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R703", "ztm", "703", "703", 3, null, null),
            RouteEntity("R5", "ztm", "5", "5", 0, null, null)
        )
        val trips = listOf(
            TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T5_1", "R5", "WK", "Rondo Kaponiera", 0, ""),
            TripEntity("T5_2", "R5", "WK", "Rondo Kaponiera", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "S1", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T703", 2, "S2", sec(8, 10), sec(8, 10)),
            StopTimeEntity("T5_1", 1, "S2", sec(8, 14), sec(8, 14)),
            StopTimeEntity("T5_1", 2, "S3", sec(8, 24), sec(8, 24)),
            StopTimeEntity("T5_2", 1, "S2", sec(8, 22), sec(8, 22)),
            StopTimeEntity("T5_2", 2, "S3", sec(8, 32), sec(8, 32))
        )
        val graphWithNext = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, emptyList())
        val graphWithoutNext = TransitGraphBuilder.build(
            20261129,
            stops,
            routes,
            trips.take(2),
            stopTimes.take(4),
            emptyList()
        )

        // Строим исходный маршрут 703 (08:00->08:10) + T5_1 (08:14->08:24) без задержек
        val initial = RaptorEngine().searchFromStop(
            data = graphWithNext,
            originStopId = "S1",
            targetStopId = "S3",
            departureTimeSec = sec(7, 55)
        ).first()
        assertEquals("T5_1", initial.transitLegs[1].tripId)

        // Приходит живое опоздание GTFS-RT +5 мин (300 сек) на T703 -> прибытие 08:15 + 180с > 08:14!
        val delays = mapOf("T703" to 300)
        val check = RealTimeTransferValidator.validate(
            journey = initial,
            delayLookup = { tid, _ -> delays[tid] },
            tripSettings = TripSettings()
        )
        assertFalse("Стыковка должна быть признана сорванной", check.isValid)

        // При наличии следующего рейса T5_2 (08:22) перестраивает второй сегмент
        val rebooked = RealTimeTransferValidator.validateOrRebook(
            journey = initial,
            data = graphWithNext,
            delayLookup = { tid, _ -> delays[tid] },
            tripSettings = TripSettings()
        )
        assertNotNull(rebooked)
        assertEquals("T5_2", rebooked!!.transitLegs[1].tripId)
        assertEquals(sec(8, 32), rebooked.arrivalTimeSec)

        // Если следующего рейса нет — исключает вариант из выдачи
        val excluded = RealTimeTransferValidator.validateOrRebook(
            journey = initial,
            data = graphWithoutNext,
            delayLookup = { tid, _ -> delays[tid] },
            tripSettings = TripSettings()
        )
        assertNull("Сорванная стыковка без альтернативы должна исключаться", excluded)
    }

    @Test
    fun generalizedCostRanker_verifiesExactFormula_directPreference_cutoff_pareto_waitCap_andChainDedup() {
        val dummyTicket = TicketRecommendation(
            pureDurationMinutes = 20,
            delayMinutes = 0,
            bufferMinutes = 5,
            totalEstimatedMinutes = 25,
            recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first(),
            tightFitWarning = null,
            totalStopsPassed = 4,
            pekaCostPln = 3.0,
            cheapestChoice = pl.poznan.pyrtransit.domain.model.CheapestTicketChoice.PEKA_TPORTMONETKA,
            savingsPln = 1.0,
            zones = listOf("A")
        )

        fun stop(id: String, name: String, timeSec: Int) = LegStop(
            stopId = id, stopName = name, platformCode = "1", zoneId = "A",
            latitude = 52.40, longitude = 16.90,
            scheduledTimeSec = timeSec, effectiveTimeSec = timeSec
        )

        fun makeJourney(
            id: String,
            depSec: Int,
            arrSec: Int,
            walkSec: Int,
            lines: List<String>,
            altTag: JourneyAlternativeTag = JourneyAlternativeTag.STANDARD,
            interTransferWaitSec: Int = 180
        ): TransitJourney {
            val legs = mutableListOf<JourneyLeg>()
            if (walkSec > 0) {
                legs.add(
                    JourneyLeg.WalkLeg(
                        fromName = "Start", toStopId = "S0", toName = "Stop 0",
                        fromLat = 52.40, fromLon = 16.90, toLat = 52.40, toLon = 16.90,
                        distanceMeters = (walkSec * 1.25).toInt(),
                        startTimeSec = depSec, endTimeSec = depSec + walkSec
                    )
                )
            }
            var cur = depSec + walkSec
            val transitTotal = (arrSec - cur).coerceAtLeast(60 * lines.size)
            val perLeg = if (lines.size == 1) transitTotal else (transitTotal - interTransferWaitSec * (lines.size - 1)).coerceAtLeast(60) / lines.size
            lines.forEachIndexed { idx, line ->
                val end = if (idx == lines.lastIndex) arrSec else cur + perLeg
                legs.add(
                    JourneyLeg.TransitLeg(
                        tripId = "${id}_$idx",
                        routeShortName = line,
                        routeType = if ((line.toIntOrNull() ?: 999) <= 20) 0 else 3,
                        routeColorHex = null,
                        headsign = "Dest",
                        shapeId = "",
                        delaySeconds = 0,
                        stops = listOf(stop("S_$idx", "Stop $idx", cur), stop("S_${idx + 1}", "Stop ${idx + 1}", end)),
                        startTimeSec = cur,
                        endTimeSec = end
                    )
                )
                cur = end + interTransferWaitSec
            }
            return TransitJourney(
                id = id,
                legs = legs,
                departureTimeSec = depSec,
                arrivalTimeSec = arrSec,
                transferCount = lines.size - 1,
                ticketRecommendation = dummyTicket,
                catchability = null,
                alternativeTag = altTag
            )
        }

        // 1. Проверка точных формул GeneralizedCost:
        //    totalDuration = 20 мин (12 в салоне, 3 мин ожидание, 5 мин ходьба), transfers = 1, price = 3.0 zł (* 1.5 = 4.5)
        val sample = makeJourney("sample", sec(10, 0), sec(10, 20), walkSec = 5 * 60, lines = listOf("10", "5"))
        // BEST (W_walk=2.2, W_wait=1.2, W_transfer=6.0): 12.0 + 3.6 + 11.0 + 6.0 + 4.5 = 37.1
        assertEquals(37.1, GeneralizedCostRanker.computeGeneralizedCost(sample, RoutePreference.BEST), 0.001)
        // CONVENIENT (W_walk=3.0, W_wait=1.2, W_transfer=12.0): 12.0 + 3.6 + 15.0 + 12.0 + 4.5 = 47.1
        assertEquals(47.1, GeneralizedCostRanker.computeGeneralizedCost(sample, RoutePreference.CONVENIENT), 0.001)
        // FASTEST (W_walk=1.4, W_wait=1.2, W_transfer=3.0): 12.0 + 3.6 + 7.0 + 3.0 + 4.5 = 30.1
        assertEquals(30.1, GeneralizedCostRanker.computeGeneralizedCost(sample, RoutePreference.FASTEST), 0.001)

        // 2. Прямой рейс (20 мин, 0 пересадок, score=20) побеждает пересадку (18 мин, 1 пересадка, score=23, выигрыш 2 мин < 3 мин)
        val direct = makeJourney("direct", sec(10, 0), sec(10, 20), walkSec = 0, lines = listOf("213"))
        val marginalTransfer = makeJourney("transfer", sec(10, 0), sec(10, 18), walkSec = 0, lines = listOf("10", "5"))
        val directPreferred = GeneralizedCostRanker.applyDirectRoutePreference(listOf(marginalTransfer, direct), TripSettings())
        assertEquals("direct", directPreferred.first().id)

        // 3. Фильтр уже ушедших рейсов (> 5 мин назад: -21 мин и -51 мин скрыты, -3 мин остаётся)
        val now = sec(10, 0)
        val minus51 = makeJourney("m51", sec(9, 9), sec(9, 25), 0, listOf("12"))
        val minus21 = makeJourney("m21", sec(9, 39), sec(9, 55), 0, listOf("12"))
        val minus3 = makeJourney("m3", sec(9, 57), sec(10, 13), 0, listOf("12"))
        val plus5 = makeJourney("p5", sec(10, 5), sec(10, 21), 0, listOf("12"))
        val activeOnly = GeneralizedCostRanker.filterDepartedInNowMode(listOf(minus51, minus21, minus3, plus5), now)
        assertEquals(listOf("m3", "p5"), activeOnly.map { it.id })

        // 4. Строгая Парето-отсечка: 01:38 -> 04:48 удаляется, если есть 04:07 -> 04:48
        val earlyNight = makeJourney("night_early", sec(1, 38), sec(4, 48), 0, listOf("213", "5"))
        val laterMorning = makeJourney("morning_later", sec(4, 7), sec(4, 48), 0, listOf("5"))
        val pareto = GeneralizedCostRanker.pruneStrictlyDominated(listOf(earlyNight, laterMorning), TripSettings())
        assertEquals(listOf("morning_later"), pareto.map { it.id })

        // 5. Лимит ожидания на пересадке (45-60 мин): склейка 2.5 часа отбрасывается
        val gluedNightMorning = makeJourney(
            "glued", sec(1, 30), sec(4, 50), 0, listOf("213", "5"),
            interTransferWaitSec = 150 * 60
        )
        val waitFiltered = GeneralizedCostRanker.filterExcessiveTransferWait(
            listOf(gluedNightMorning, laterMorning),
            GeneralizedCostRanker.NIGHT_MAX_TRANSFER_WAIT_SEC
        )
        assertEquals(listOf("morning_later"), waitFiltered.map { it.id })

        // 6. Дедупликация одинаковых цепочек линий (10 -> 5 в одно время с разницей прибытия < 3 мин)
        val chainPlatA = makeJourney("c1", sec(10, 0), sec(10, 20), walkSec = 60, lines = listOf("10", "5"))
        val chainPlatB = makeJourney("c2", sec(10, 0), sec(10, 22), walkSec = 120, lines = listOf("10", "5"))
        val deduped = GeneralizedCostRanker.deduplicateLineChains(listOf(chainPlatB, chainPlatA), TripSettings())
        assertEquals(1, deduped.size)
        assertEquals("c1", deduped.first().id)
    }

    @Test
    fun multiSourceOsmWalk_computesAllStopsWithin650mThroughPedestrianGraph() {
        // Остановка S_NEAR по прямой ближе (150 м), но разделена преградой (обход 600 м по дорожкам OSM);
        // Остановка S_FAR по прямой в 300 м, но по прямой дорожке OSM (300 м)!
        val nodes = listOf(
            52.4000 to 16.9000, // 0: адрес старта
            52.4027 to 16.9000, // 1: остановка S_FAR напрямую 300 м на север
            52.4000 to 16.9045, // 2: проход на восток ~305 м
            52.4014 to 16.9045, // 3: поворот на север ~155 м
            52.4014 to 16.9005  // 4: S_NEAR (по прямой 160 м, но реальный путь 305 + 155 + 270 = ~730 м!)
        )
        val pedGraph = PedestrianGraph.buildInMemory(
            nodes = nodes,
            undirectedEdges = listOf(0 to 1, 0 to 2, 2 to 3, 3 to 4)
        )
        val dists = pedGraph.computeWalkDistancesToTargets(
            fromLat = 52.4000,
            fromLon = 16.9000,
            targets = listOf(52.4014 to 16.9005, 52.4027 to 16.9000)
        )
        assertTrue("Должна считаться реальная дистанция по OSM (> 650 м для S_NEAR)", dists[0] > 650)
        assertTrue("Должна считаться реальная дистанция по OSM (~300 м для S_FAR)", dists[1] in 280..320)

        val router = PedestrianRouter(inMemoryGraph = pedGraph)
        val engine = RaptorEngine(pedestrianRouter = router)

        val stops = listOf(
            StopEntity("S_NEAR", "SN", "Near Stop", 52.4014, 16.9005, "A", "1"),
            StopEntity("S_FAR", "SF", "Far Stop", 52.4027, 16.9000, "A", "1"),
            StopEntity("S_DEST", "SD", "Dest Stop", 52.4200, 16.9000, "A", "1")
        )
        val routes = listOf(RouteEntity("R12", "ztm", "12", "12", 0, null, null))
        val trips = listOf(
            TripEntity("T_NEAR", "R12", "WK", "Dest", 0, ""),
            TripEntity("T_FAR", "R12", "WK", "Dest", 0, "")
        )
        val stopTimes = listOf(
            // Отправляется в 10:05 (S_NEAR идти ~10 мин -> не успевает; S_FAR идти ~4 мин -> успевает!)
            StopTimeEntity("T_NEAR", 1, "S_NEAR", sec(10, 5), sec(10, 5)),
            StopTimeEntity("T_NEAR", 2, "S_DEST", sec(10, 15), sec(10, 15)),
            StopTimeEntity("T_FAR", 1, "S_FAR", sec(10, 5), sec(10, 5)),
            StopTimeEntity("T_FAR", 2, "S_DEST", sec(10, 13), sec(10, 13))
        )
        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, emptyList())

        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = 52.4000,
            originLon = 16.9000,
            targetStopId = "S_DEST",
            departureTimeSec = sec(10, 0),
            originName = "ul. Przykładowa 1"
        )
        assertEquals(1, results.size)
        assertEquals("S_FAR", results.first().transitLegs.first().boardingStop.stopId)

        // Прямой вызов searchFromMultiSource с парами (stop_id, walk_seconds)
        val directMulti = engine.searchFromMultiSource(
            data = graph,
            originStops = listOf("S_NEAR" to 600, "S_FAR" to 240),
            targetStops = listOf("S_DEST" to 0),
            departureTimeSec = sec(10, 0)
        )
        assertEquals(1, directMulti.size)
        assertEquals("S_FAR", directMulti.first().transitLegs.first().boardingStop.stopId)
    }

    @Test
    fun polishDiacriticsAndAbbreviations_matchQueryExamplesCleanly() {
        assertTrue(TextSearchUtils.matchScore("raclawicka", "Racławicka") >= 800)
        assertTrue(TextSearchUtils.matchScore("gorczyn", "Górczyn PKM") >= 700)
        assertTrue(TextSearchUtils.matchScore("swiety marcin", "Św. Marcin") > 300)
        assertTrue(TextSearchUtils.matchScore("swiety marcin", "Święty Marcin") >= 900)
        assertEquals("gorczyn pkm", RaptorData.normalizeStopName("Górczyn PKM (nż)"))
    }

    @Test
    fun localScheduleValidity_andWorkManagerInterval_matchRequirements() {
        val valid = TransitGraphRepository.evaluateScheduleValidity(
            fileExists = true,
            fileSizeBytes = 10_240_000L,
            stopsCount = 3500,
            tripsCount = 45000,
            maxCalendarEndDateYyyymmdd = 20261215,
            todayYyyymmdd = 20261129
        )
        assertTrue(valid.isReady)
        assertTrue(valid.isCalendarCurrent)

        val missing = TransitGraphRepository.evaluateScheduleValidity(
            fileExists = false,
            fileSizeBytes = 0L,
            stopsCount = 0,
            tripsCount = 0,
            maxCalendarEndDateYyyymmdd = null,
            todayYyyymmdd = 20261129
        )
        assertFalse(missing.isReady)

        val emptyFile = TransitGraphRepository.evaluateScheduleValidity(
            fileExists = true,
            fileSizeBytes = 0L,
            stopsCount = 0,
            tripsCount = 0,
            maxCalendarEndDateYyyymmdd = 20261215,
            todayYyyymmdd = 20261129
        )
        assertFalse(emptyFile.isReady)

        val expired = TransitGraphRepository.evaluateScheduleValidity(
            fileExists = true,
            fileSizeBytes = 10_240_000L,
            stopsCount = 3500,
            tripsCount = 45000,
            maxCalendarEndDateYyyymmdd = 20261120,
            todayYyyymmdd = 20261129
        )
        assertFalse(expired.isCalendarCurrent)
        assertFalse(expired.isReady)

        assertEquals(6L, GtfsSyncWorker.SYNC_INTERVAL_HOURS)
    }

    @Test
    fun overnight213And223_morning0430To0615_foundAndRespectsPickupDropOffFlags() {
        val stops = listOf(
            StopEntity("2974", "RKAP01", "Rondo Kaponiera", 52.40807, 16.91167, "A", ""),
            StopEntity("1769", "RKAP71", "Rondo Kaponiera", 52.40841, 16.91249, "A", ""),
            StopEntity("1770", "RKAP72", "Rondo Kaponiera", 52.40837, 16.91275, "A", ""),
            StopEntity("1081", "GORC21", "Górczyn PKM", 52.38158, 16.88091, "A", ""),
            StopEntity("1684", "GORC41", "Górczyn PKM", 52.38144, 16.88101, "A", "")
        )
        val routes = listOf(
            RouteEntity("213", "2", "213", "Mogileńska - Dębiec PKM", 3, "000000", "FFFFFF"),
            RouteEntity("223", "2", "223", "Mogileńska - Kacza", 3, "000000", "FFFFFF")
        )
        // Субботние ночные рейсы >= 24:00:00 (29:00, 29:30, 30:00) + конечная с pickup_type=1 / отправление с drop_off_type=1
        val yesterdayTrips = listOf(
            TripEntity("3_213_0500", "213", "3", "Dębiec PKM", 0, ""),
            TripEntity("3_223_0530", "223", "3", "Kacza", 0, ""),
            TripEntity("3_223_0600", "223", "3", "Kacza", 0, ""),
            // Рейс в противоположном направлении заканчивается на 1770 с pickup_type=1 (0x02): с него НЕЛЬЗЯ стартовать на 1770
            TripEntity("3_213_END", "213", "3", "Rondo Kaponiera", 1, ""),
            // Рейс стартует на 1769 с drop_off_type=1 (0x04), pickup_type=0: стартовать на 1769 МОЖНО, высаживаться — нельзя
            TripEntity("3_213_DROP_RESTRICTED_TARGET", "213", "3", "Górczyn PKM", 0, "")
        )
        val yesterdayStopTimes = listOf(
            // 213 29:00 -> 29:11
            StopTimeEntity("3_213_0500", 9, "1769", sec(28, 55), sec(29, 0), isOnDemand = 0),
            StopTimeEntity("3_213_0500", 17, "1081", sec(29, 11), sec(29, 11), isOnDemand = 0),
            // 223 29:30 -> 29:43
            StopTimeEntity("3_223_0530", 9, "1769", sec(29, 25), sec(29, 30), isOnDemand = 0),
            StopTimeEntity("3_223_0530", 17, "1081", sec(29, 43), sec(29, 43), isOnDemand = 0),
            // 223 30:00 -> 30:13
            StopTimeEntity("3_223_0600", 9, "1769", sec(29, 57), sec(30, 0), isOnDemand = 0),
            StopTimeEntity("3_223_0600", 17, "1081", sec(30, 13), sec(30, 13), isOnDemand = 0),
            // Обратный рейс (не должен попасть в выдачу Kaponiera -> Górczyn даже как посадка с pickup_type=1)
            StopTimeEntity("3_213_END", 1, "1081", sec(28, 44), sec(28, 44), isOnDemand = 0),
            StopTimeEntity("3_213_END", 2, "1770", sec(28, 55), sec(28, 55), isOnDemand = 0x02),
            // Рейс с запретом высадки (drop_off_type=1 -> 0x04) на финише 1081
            StopTimeEntity("3_213_DROP_RESTRICTED_TARGET", 1, "1769", sec(28, 50), sec(28, 50), isOnDemand = 0x04 or 0x01),
            StopTimeEntity("3_213_DROP_RESTRICTED_TARGET", 2, "1081", sec(29, 2), sec(29, 2), isOnDemand = 0x04)
        )

        val (mergedTrips, mergedStopTimes) = TransitGraphBuilder.mergeYesterdayOvernightTrips(
            todayTrips = emptyList(),
            todayStopTimes = emptyList(),
            yesterdayTrips = yesterdayTrips,
            yesterdayStopTimes = yesterdayStopTimes
        )
        val graph = TransitGraphBuilder.build(20261129, stops, routes, mergedTrips, mergedStopTimes, FootpathGenerator.generateFootpaths(stops))
        assertTrue("hasOvernightTrips должен быть true", graph.hasOvernightTrips)

        // Проверяем битовые флаги pickup_type=1 (0x02) и drop_off_type=1 (0x04) + Сохранение onDemand (0x01)
        val endTripIdx = graph.tripIdToIndex["prev_3_213_END"]!!
        assertTrue(graph.tripCanBoardAt(endTripIdx, 0))
        assertFalse("pickup_type=1 должен запрещать посадку на конечной", graph.tripCanBoardAt(endTripIdx, 1))
        assertTrue("pickup_type=1 на конечной НЕ должен запрещать высадку", graph.tripCanAlightAt(endTripIdx, 1))

        val dropRestrictedIdx = graph.tripIdToIndex["prev_3_213_DROP_RESTRICTED_TARGET"]!!
        assertTrue("drop_off_type=1 НЕ должен запрещать посадку на старте", graph.tripCanBoardAt(dropRestrictedIdx, 0))
        assertTrue("Флаг onDemand (0x01) сохраняется в маске", graph.tripIsOnDemandAt(dropRestrictedIdx, 0))
        assertFalse("drop_off_type=1 должен запрещать высадку на финише", graph.tripCanAlightAt(dropRestrictedIdx, 1))

        // Пользователь выбирает Rondo Kaponiera (RKAP01 = 2974) -> Górczyn PKM (GORC41 = 1684) в 04:45
        val results = RaptorEngine().searchUpcomingJourneys(
            data = graph,
            originStopId = "2974",
            originLat = 52.40807,
            originLon = 16.91167,
            targetStopId = "1684",
            departureTimeSec = sec(4, 45),
            limit = 8
        )
        val departures = results.map { it.transitLegs.first().routeShortName to it.departureTimeSec }
        assertTrue("Ожидался прямой рейс 213 в 05:00: $departures", ("213" to sec(5, 0)) in departures)
        assertTrue("Ожидался прямой рейс 223 в 05:30: $departures", ("223" to sec(5, 30)) in departures)
        assertTrue("Ожидался прямой рейс 223 в 06:00: $departures", ("223" to sec(6, 0)) in departures)
        assertFalse(
            "Рейс с drop_off_type=1 на цели не должен появляться",
            results.any { it.transitLegs.first().tripId == "prev_3_213_DROP_RESTRICTED_TARGET" }
        )
    }

    @Test
    fun strictFinalParetoCleanup_removesDominatedEarlierPairs_includingShowEarlier() {
        val stops = listOf(
            StopEntity("RKAP", "RK01", "Rondo Kaponiera", 52.4080, 16.9120, "A", "1"),
            StopEntity("PKM1", "PK1", "Poznań Południe", 52.3960, 16.8980, "A", "1"),
            StopEntity("GOR", "GR01", "Górczyn PKM", 52.3820, 16.8810, "A", "1")
        )
        val routes = listOf(
            RouteEntity("219", "2", "219", "219", 3, null, null),
            RouteEntity("701", "2", "701", "701", 3, null, null)
        )
        // Воспроизводим точные пары из выдачи «Показать ранее»:
        // A: 03:37 -> 04:48, B: 04:07 -> 04:48 (одна и та же электричка/701 к 04:48!)
        // C: 04:37 -> 05:25, D: 05:07 -> 05:25
        // E: 03:07 -> 04:15 (не доминируется, должен остаться!)
        val trips = listOf(
            TripEntity("T219_0307", "219", "WK", "Kiekrz", 0, ""),
            TripEntity("T701_0415", "701", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T219_0337", "219", "WK", "Kiekrz", 0, ""),
            TripEntity("T219_0407", "219", "WK", "Kiekrz", 0, ""),
            TripEntity("T701_0448", "701", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T219_0437", "219", "WK", "Kiekrz", 0, ""),
            TripEntity("T219_0507", "219", "WK", "Kiekrz", 0, ""),
            TripEntity("T701_0525", "701", "WK", "Górczyn PKM", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T219_0307", 1, "RKAP", sec(3, 7), sec(3, 7)),
            StopTimeEntity("T219_0307", 2, "PKM1", sec(3, 35), sec(3, 35)),
            StopTimeEntity("T701_0415", 1, "PKM1", sec(3, 45), sec(3, 45)),
            StopTimeEntity("T701_0415", 2, "GOR", sec(4, 15), sec(4, 15)),

            StopTimeEntity("T219_0337", 1, "RKAP", sec(3, 37), sec(3, 37)),
            StopTimeEntity("T219_0337", 2, "PKM1", sec(4, 5), sec(4, 5)),
            StopTimeEntity("T219_0407", 1, "RKAP", sec(4, 7), sec(4, 7)),
            StopTimeEntity("T219_0407", 2, "PKM1", sec(4, 30), sec(4, 30)),
            StopTimeEntity("T701_0448", 1, "PKM1", sec(4, 34), sec(4, 34)),
            StopTimeEntity("T701_0448", 2, "GOR", sec(4, 48), sec(4, 48)),

            StopTimeEntity("T219_0437", 1, "RKAP", sec(4, 37), sec(4, 37)),
            StopTimeEntity("T219_0437", 2, "PKM1", sec(5, 0), sec(5, 0)),
            StopTimeEntity("T219_0507", 1, "RKAP", sec(5, 7), sec(5, 7)),
            StopTimeEntity("T219_0507", 2, "PKM1", sec(5, 16), sec(5, 16)),
            StopTimeEntity("T701_0525", 1, "PKM1", sec(5, 20), sec(5, 20)),
            StopTimeEntity("T701_0525", 2, "GOR", sec(5, 25), sec(5, 25))
        )
        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()

        val upcoming = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RKAP",
            originLat = 52.4080,
            originLon = 16.9120,
            targetStopId = "GOR",
            departureTimeSec = sec(4, 5),
            limit = 8
        )
        val earlier = engine.searchEarlierJourneys(
            data = graph,
            originStopId = "RKAP",
            originLat = 52.4080,
            originLon = 16.9120,
            targetStopId = "GOR",
            beforeDepartureSec = upcoming.minOf { it.departureTimeSec },
            limit = 8,
            existingJourneys = upcoming
        )
        val merged = GeneralizedCostRanker.pruneStrictTemporalDominance((earlier + upcoming).distinctBy { it.id })
        val deps = merged.map { it.departureTimeSec }.toSet()
        assertFalse("03:37 -> 04:48 должен быть безусловно удалён при наличии 04:07 -> 04:48", sec(3, 37) in deps)
        assertFalse("04:37 -> 05:25 должен быть безусловно удалён при наличии 05:07 -> 05:25", sec(4, 37) in deps)
        assertTrue("04:07 -> 04:48 должен остаться", sec(4, 7) in deps)
        assertTrue("05:07 -> 05:25 должен остаться", sec(5, 7) in deps)
        assertTrue("Недоминируемый более ранний 03:07 -> 04:15 должен подгрузиться", sec(3, 7) in deps)

        // Дополнительная проверка именно для «Показать ранее» начиная от 05:07 -> 05:25:
        // кандидат 04:37 -> 05:25 также безусловно отбрасывается
        val only0507 = upcoming.filter { it.departureTimeSec == sec(5, 7) }
        val earlierBefore0507 = engine.searchEarlierJourneys(
            data = graph,
            originStopId = "RKAP",
            originLat = 52.4080,
            originLon = 16.9120,
            targetStopId = "GOR",
            beforeDepartureSec = sec(5, 7),
            limit = 8,
            existingJourneys = only0507
        )
        assertFalse(
            "В «Показать ранее» 04:37 -> 05:25 не должен возвращаться при наличии 05:07 -> 05:25",
            earlierBefore0507.any { it.departureTimeSec == sec(4, 37) }
        )
    }

    @Test
    fun raptorLatencyWithStopClusters_onLargePoznanScaleGraph_under20Ms() {
        // Генерируем граф масштаба реального Познаня: 3 000 остановок, 400 паттернов, 8 000 рейсов, 24 000 пересадок
        val stopCount = 3_000
        val stops = ArrayList<StopEntity>(stopCount)
        stops.add(StopEntity("RK_0", "RK0", "Rondo Kaponiera", 52.4080, 16.9120, "A", "1"))
        stops.add(StopEntity("RK_1", "RK1", "Rondo Kaponiera", 52.4084, 16.9126, "A", "2"))
        stops.add(StopEntity("PGL", "PG1", "Poznań Główny", 52.4021, 16.9122, "A", "1"))
        stops.add(StopEntity("GOR_0", "GR0", "Górczyn PKM", 52.3820, 16.8810, "A", "1"))
        stops.add(StopEntity("GOR_1", "GR1", "Górczyn PKM", 52.3816, 16.8809, "A", "2"))
        for (i in 5 until stopCount) {
            val row = i / 60
            val col = i % 60
            val lat = 52.34 + row * 0.0022
            val lon = 16.80 + col * 0.0032
            stops.add(StopEntity("S_$i", "C_$i", "Stop $i", lat, lon, "A", "1"))
        }

        val routes = (0 until 80).map { r ->
            RouteEntity("R_$r", "ztm", "${r + 1}", "Line ${r + 1}", if (r < 20) 0 else 3, null, null)
        }
        val trips = ArrayList<TripEntity>(8_000)
        val stopTimes = ArrayList<StopTimeEntity>(80_000)

        var tripCounter = 0
        for (p in 0 until 400) {
            val routeId = "R_${p % 80}"
            val seqStops = IntArray(10) { step ->
                when {
                    p % 25 == 0 && step == 0 -> 1 // RK_1
                    p % 25 == 0 && step == 4 -> 2 // PGL
                    p % 25 == 0 && step == 9 -> 4 // GOR_1
                    else -> 5 + ((p * 7 + step * 13) % (stopCount - 5))
                }
            }
            for (depIdx in 0 until 20) {
                val tid = "T_${tripCounter++}"
                val startSec = sec(6, 0) + depIdx * 1800 + (p % 10) * 60
                trips.add(TripEntity(tid, routeId, "WK", "Dest", p % 2, ""))
                for (step in seqStops.indices) {
                    val t = startSec + step * 120
                    stopTimes.add(StopTimeEntity(tid, step + 1, stops[seqStops[step]].stopId, t, t))
                }
            }
        }

        val transfers = ArrayList<TransferEntity>(24_000)
        for (s in 0 until stopCount) {
            for (off in 1..8) {
                val toIdx = (s + off) % stopCount
                transfers.add(TransferEntity(stops[s].stopId, stops[toIdx].stopId, 2, 60 + off * 15, 80 + off * 25))
            }
        }

        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, transfers).also {
            it.warmUpInMemoryIndexes()
        }
        val tripDelays = (0 until 200).associate { "T_$it" to 60 }
        val engine = RaptorEngine()

        // Прогрев JIT
        engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RK_0",
            originLat = 52.4080,
            originLon = 16.9120,
            targetStopId = "GOR_0",
            departureTimeSec = sec(8, 0),
            tripDelays = tripDelays,
            limit = 8
        )

        val t0Ns = System.nanoTime()
        val measured = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "RK_0",
            originLat = 52.4080,
            originLon = 16.9120,
            targetStopId = "GOR_0",
            departureTimeSec = sec(8, 10),
            tripDelays = tripDelays,
            limit = 8
        )
        val totalWallMs = (System.nanoTime() - t0Ns) / 1_000_000L

        assertTrue("Должны быть найдены маршруты в масштабном графе", measured.isNotEmpty())
        val singlePassMs = measured.first().searchDurationMs
        assertTrue(
            "Одиночный проход RAPTOR должен укладываться в < 20 мс (факт: ${singlePassMs} мс, весь Range-RAPTOR: ${totalWallMs} мс)",
            singlePassMs < 20L
        )
    }

    @Test
    fun railEndpointCluster700m_findsTrainToGoleczewo650mFromBusStop() {
        val stops = listOf(
            StopEntity("FAB", "FAB01", "Fabianowska", 52.3520, 16.8250, "B", "1"),
            StopEntity("GOR", "GOR01", "Górczyn PKM", 52.3820, 16.8810, "A", "1"),
            StopEntity("PGL_TRAM", "DWZ01", "Poznań Główny", 52.4025, 16.9125, "A", "1"),
            StopEntity("rail_PGL", "PGL", "Poznań Główny", 52.4021, 16.9122, "A", "2"),
            StopEntity("SOB", "SOB01", "Os. Sobieskiego", 52.4660, 16.9180, "A", "1"),
            // Ж/д станция Golęczewo в ~640 м от автобусной остановки Golęczewo/Obornicka
            StopEntity("rail_GOL", "RGOL", "Golęczewo", 52.53185, 16.82600, "B", "1"),
            StopEntity("GOL_OBO", "GOLO1", "Golęczewo/Obornicka", 52.53650, 16.83150, "B", "1")
        )
        val routes = listOf(
            RouteEntity("R703", "2", "703", "703", 3, null, null),
            RouteEntity("R14", "1", "14", "14", 0, null, null),
            RouteEntity("R907", "2", "907", "907", 3, null, null),
            RouteEntity("rail_KW", "rail_KW", "KW", "Poznań Główny - Piła", 2, null, null)
        )
        val trips = listOf(
            TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T14", "R14", "WK", "Os. Sobieskiego", 0, ""),
            TripEntity("T_KW", "rail_KW", "rail_WK", "Piła Główna", 0, ""),
            // Также есть медленная автобусная связка (чтобы 2-пересадочная электричка не была единственной)
            TripEntity("T907", "R907", "WK", "Golęczewo", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "FAB", sec(13, 20), sec(13, 20)),
            StopTimeEntity("T703", 2, "GOR", sec(13, 30), sec(13, 30)),
            StopTimeEntity("T14", 1, "GOR", sec(13, 34), sec(13, 34)),
            StopTimeEntity("T14", 2, "PGL_TRAM", sec(13, 42), sec(13, 42)),
            StopTimeEntity("T14", 3, "SOB", sec(14, 0), sec(14, 0)),
            // Быстрая электричка KW (13:50 -> 14:04 в Golęczewo + ~8-9 мин пешком 640 м -> 14:13)
            StopTimeEntity("T_KW", 1, "rail_PGL", sec(13, 50), sec(13, 50)),
            StopTimeEntity("T_KW", 2, "rail_GOL", sec(14, 4), sec(14, 4)),
            // Медленный автобус 907 от Sobieskiego (14:05 -> 14:31)
            StopTimeEntity("T907", 1, "SOB", sec(14, 5), sec(14, 5)),
            StopTimeEntity("T907", 2, "GOL_OBO", sec(14, 31), sec(14, 31))
        )
        val transfers = FootpathGenerator.generateFootpaths(stops)
        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, transfers).also {
            it.warmUpInMemoryIndexes()
        }
        val results = RaptorEngine().searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = 52.3520,
            originLon = 16.8250,
            targetStopId = "GOL_OBO",
            departureTimeSec = sec(13, 15),
            originName = "Fabianowska 144C",
            limit = 8
        )

        val railJourney = results.firstOrNull { j ->
            j.transitLegs.map { it.routeShortName } == listOf("703", "14", "KW")
        }
        assertNotNull("Должна находиться быстрая связка 703 -> 14 -> KW через станцию Golęczewo (~640 м): найдено ${results.map { it.transitLegs.map { l -> l.routeShortName } }}", railJourney)
        val lastWalk = railJourney!!.legs.last() as? JourneyLeg.WalkLeg
        assertNotNull("Должен добавляться финальный пеший подход ~640 м от станции до остановки", lastWalk)
        assertTrue("Дистанция до станции Golęczewo должна быть ~600..700 м: ${lastWalk!!.distanceMeters}", lastWalk.distanceMeters in 580..710)
    }

    @Test
    fun redundantIntermediateTransfer_prunedWhenSameFinalTripWithFewerTransfers() {
        val dummyTicket = TicketRecommendation(
            pureDurationMinutes = 60,
            delayMinutes = 0,
            bufferMinutes = 5,
            totalEstimatedMinutes = 65,
            recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first(),
            tightFitWarning = null,
            totalStopsPassed = 10,
            pekaCostPln = 4.0,
            cheapestChoice = pl.poznan.pyrtransit.domain.model.CheapestTicketChoice.PEKA_TPORTMONETKA,
            savingsPln = 1.0,
            zones = listOf("A", "B")
        )
        fun stop(id: String, name: String, timeSec: Int) = LegStop(
            stopId = id, stopName = name, platformCode = "1", zoneId = "A",
            latitude = 52.40, longitude = 16.90,
            scheduledTimeSec = timeSec, effectiveTimeSec = timeSec
        )
        fun transitLeg(tripId: String, line: String, from: String, to: String, dep: Int, arr: Int) =
            JourneyLeg.TransitLeg(
                tripId = tripId, routeShortName = line,
                routeType = if (line == "14" || line == "178") 0 else 3,
                routeColorHex = null, headsign = to, shapeId = "", delaySeconds = 0,
                stops = listOf(stop(from, from, dep), stop(to, to, arr)),
                startTimeSec = dep, endTimeSec = arr
            )

        // Вариант 1: 703 -> 14 -> 907 (2 пересадки, прибытие на T_907 в 14:31)
        val cleanerChain = TransitJourney(
            id = "clean_703_14_907",
            legs = listOf(
                transitLeg("T_703", "703", "FAB", "GOR", sec(13, 20), sec(13, 30)),
                transitLeg("T_14", "14", "GOR", "SOB", sec(13, 34), sec(14, 0)),
                transitLeg("T_907", "907", "SOB", "GOL", sec(14, 5), sec(14, 31))
            ),
            departureTimeSec = sec(13, 20),
            arrivalTimeSec = sec(14, 31),
            transferCount = 2,
            ticketRecommendation = dummyTicket,
            catchability = null
        )
        // Вариант 2: 703 -> 14 -> 178 -> 907 (лишняя промежуточная пересадка на 178, тот же финальный рейс T_907 в 14:31)
        val redundantChain = TransitJourney(
            id = "redundant_703_14_178_907",
            legs = listOf(
                transitLeg("T_703", "703", "FAB", "GOR", sec(13, 20), sec(13, 30)),
                transitLeg("T_14", "14", "GOR", "MOST", sec(13, 34), sec(13, 45)),
                transitLeg("T_178", "178", "MOST", "SOB", sec(13, 50), sec(14, 1)),
                transitLeg("T_907", "907", "SOB", "GOL", sec(14, 5), sec(14, 31))
            ),
            departureTimeSec = sec(13, 20),
            arrivalTimeSec = sec(14, 31),
            transferCount = 3,
            ticketRecommendation = dummyTicket,
            catchability = null
        )

        val prunedTemporal = GeneralizedCostRanker.pruneStrictTemporalDominance(listOf(redundantChain, cleanerChain))
        assertEquals(listOf("clean_703_14_907"), prunedTemporal.map { it.id })

        val prunedScore = GeneralizedCostRanker.pruneStrictlyDominated(listOf(redundantChain, cleanerChain), TripSettings())
        assertEquals(listOf("clean_703_14_907"), prunedScore.map { it.id })
    }

    @Test
    fun addressMultiSource800m_includesAlternativeCorridor716() {
        val stops = listOf(
            // Fabianowska 144C (52.3500, 16.8200) -> остановка 703 в 200 м, остановка 716 в ~757 м (внутри 800 м!)
            StopEntity("S_703", "S703", "Fabianowo 703", 52.3515, 16.8215, "A", "1"),
            StopEntity("S_716", "S716", "Kowalewicka 716", 52.3568, 16.8200, "A", "1"),
            StopEntity("GOR", "GOR01", "Górczyn PKM", 52.3820, 16.8810, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R703", "2", "703", "703", 3, null, null),
            RouteEntity("R716", "2", "716", "716", 3, null, null)
        )
        val trips = listOf(
            TripEntity("T703", "R703", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T716", "R716", "WK", "Górczyn PKM", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T703", 1, "S_703", sec(10, 5), sec(10, 5)),
            StopTimeEntity("T703", 2, "GOR", sec(10, 18), sec(10, 18)),
            // 716 стартует с остановки в 757 м позже и приезжает позже -> оба коридора недоминируемы
            StopTimeEntity("T716", 1, "S_716", sec(10, 20), sec(10, 20)),
            StopTimeEntity("T716", 2, "GOR", sec(10, 30), sec(10, 30))
        )
        val graph = TransitGraphBuilder.build(20261129, stops, routes, trips, stopTimes, emptyList())
        val results = RaptorEngine().searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = 52.3500,
            originLon = 16.8200,
            targetStopId = "GOR",
            departureTimeSec = sec(10, 0),
            originName = "Fabianowska 144C",
            limit = 8
        )
        val foundLines = results.flatMap { j -> j.transitLegs.map { it.routeShortName } }.toSet()
        assertTrue("Ожидался ближайший маршрут 703: $foundLines", "703" in foundLines)
        assertTrue("Ожидался альтернативный коридор 716 в радиусе 800 м от адреса: $foundLines", "716" in foundLines)
    }

    @Test
    fun staticTimetableVariantDetours_marksOptionalStopsAssignsIndicesAndBuildsLegend() {
        val stopA = StopEntity("SA", "A", "Górczyn PKM", 52.38, 16.88, "A", "1")
        val stopB = StopEntity("SB", "B", "Wirska", 52.35, 16.85, "B", "1")
        val stopOpt = StopEntity("SV", "V", "Komorniki/Magazyny", 52.335, 16.825, "B", "1")
        val stopEnd = StopEntity("SC", "C", "Konarzewo", 52.31, 16.79, "B", "1")
        val stopById = listOf(stopA, stopB, stopOpt, stopEnd).associateBy { it.stopId }

        val dirTrips = listOf(
            TripEntity("T_REG1", "703", "WK", "Konarzewo", 0, "", 1),
            TripEntity("T_REG2", "703", "WK", "Konarzewo", 0, "", 1),
            // Вариантный рейс с заездом на опциональную остановку Komorniki/Magazyny (12:47)
            TripEntity("T_VAR1", "703", "WK", "Konarzewo", 0, "", 1),
            // Укороченный рейс только до Wirska (14:15)
            TripEntity("T_SHORT", "703", "WK", "Wirska", 0, "", 0)
        )
        val stByTrip = mapOf(
            "T_REG1" to listOf(
                StopTimeEntity("T_REG1", 1, "SA", sec(10, 0), sec(10, 0)),
                StopTimeEntity("T_REG1", 2, "SB", sec(10, 10), sec(10, 10)),
                StopTimeEntity("T_REG1", 3, "SC", sec(10, 20), sec(10, 20))
            ),
            "T_REG2" to listOf(
                StopTimeEntity("T_REG2", 1, "SA", sec(11, 0), sec(11, 0)),
                StopTimeEntity("T_REG2", 2, "SB", sec(11, 10), sec(11, 10)),
                StopTimeEntity("T_REG2", 3, "SC", sec(11, 20), sec(11, 20))
            ),
            "T_VAR1" to listOf(
                StopTimeEntity("T_VAR1", 1, "SA", sec(12, 47), sec(12, 47)),
                StopTimeEntity("T_VAR1", 2, "SB", sec(12, 57), sec(12, 57)),
                StopTimeEntity("T_VAR1", 3, "SV", sec(13, 3), sec(13, 3)),
                StopTimeEntity("T_VAR1", 4, "SC", sec(13, 12), sec(13, 12))
            ),
            "T_SHORT" to listOf(
                StopTimeEntity("T_SHORT", 1, "SA", sec(14, 15), sec(14, 15)),
                StopTimeEntity("T_SHORT", 2, "SB", sec(14, 25), sec(14, 25))
            )
        )

        val dir = TransitGraphRepository.buildDirectionTimetable(0, dirTrips, stByTrip, stopById)
        assertNotNull(dir)
        val stops = dir!!.stops
        // Опциональная остановка встраивается между SB и SC
        assertEquals(listOf("SA", "SB", "SV", "SC"), stops.map { it.stopId })
        assertFalse(stops[0].isOptionalDetour)
        assertFalse(stops[1].isOptionalDetour)
        assertTrue("Опциональная остановка SV должна помечаться", stops[2].isOptionalDetour)
        assertFalse("Основная конечная SC не должна помечаться как опциональный заезд", stops[3].isOptionalDetour)

        // На основной остановке SA регулярные рейсы без индекса, заезд 12:47 -> 'a', укороченный 14:15 -> 'b'
        val mainDeps = stops[0].departures
        assertEquals(4, mainDeps.size)
        assertNull(mainDeps.first { it.departureTimeSec == sec(10, 0) }.variantCode)
        assertNull(mainDeps.first { it.departureTimeSec == sec(11, 0) }.variantCode)
        val varDep = mainDeps.first { it.departureTimeSec == sec(12, 47) }
        assertEquals("a", varDep.variantCode)
        val shortDep = mainDeps.first { it.departureTimeSec == sec(14, 15) }
        assertEquals("b", shortDep.variantCode)

        val legend = stops[0].variantLegend
        assertEquals(2, legend.size)
        assertEquals(StaticVariantKind.DETOUR_VIA, legend[0].kind)
        assertEquals("Komorniki/Magazyny", legend[0].targetLabel)
        assertEquals(StaticVariantKind.VARIANT_DESTINATION, legend[1].kind)
        assertEquals("Wirska", legend[1].targetLabel)

        // На самой опциональной остановке SV показываются ТОЛЬКО заезжающие туда рейсы (13:03)
        val optStop = stops[2]
        assertFalse(optStop.isTerminal)
        assertEquals(1, optStop.departures.size)
        assertEquals(sec(13, 3), optStop.departures.first().departureTimeSec)
        assertEquals("a", optStop.departures.first().variantCode)
    }
}
