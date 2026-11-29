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

        // 1. Проверка точных формул score для BEST (1.8 / 5.0), CONVENIENT (2.2 / 10.0), FASTEST (1.2 / 2.0)
        //    totalDuration = 20 мин, walk = 5 мин, transfers = 1
        val sample = makeJourney("sample", sec(10, 0), sec(10, 20), walkSec = 5 * 60, lines = listOf("10", "5"))
        // BEST: 20 + (1.8 - 1.0)*5 + 5.0*1 = 20 + 4.0 + 5.0 = 29.0
        assertEquals(29.0, GeneralizedCostRanker.computeGeneralizedCost(sample, RoutePreference.BEST), 0.001)
        // CONVENIENT: 20 + (2.2 - 1.0)*5 + 10.0*1 = 20 + 6.0 + 10.0 = 36.0
        assertEquals(36.0, GeneralizedCostRanker.computeGeneralizedCost(sample, RoutePreference.CONVENIENT), 0.001)
        // FASTEST: 20 + (1.2 - 1.0)*5 + 2.0*1 = 20 + 1.0 + 2.0 = 23.0
        assertEquals(23.0, GeneralizedCostRanker.computeGeneralizedCost(sample, RoutePreference.FASTEST), 0.001)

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
}
