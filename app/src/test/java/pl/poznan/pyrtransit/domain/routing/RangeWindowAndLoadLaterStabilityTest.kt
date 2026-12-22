package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.ui.results.RouteResultsViewModel
import java.time.LocalDate
import java.time.ZoneId

/**
 * Регрессионные тесты для:
 * 1) Расширенного начального окна Range-RAPTOR (180–210 мин → 8–10 карточек сразу на пригородном коридоре).
 * 2) Мягкого правила Парето для дублей прибытия в ту же минуту с разными линиями/пересадками (≤ 15 мин).
 * 3) Append-only поведения «Pokaż późniejsze» без вытеснения уже отрендеренных карточек.
 */
class RangeWindowAndLoadLaterStabilityTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun dummyTicket(): TicketRecommendation = TicketRecommendation(
        pureDurationMinutes = 65,
        delayMinutes = 0,
        bufferMinutes = 5,
        totalEstimatedMinutes = 70,
        recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first(),
        tightFitWarning = null,
        totalStopsPassed = 15,
        pekaCostPln = 4.60,
        cheapestChoice = CheapestTicketChoice.PEKA_TPORTMONETKA,
        savingsPln = 1.40,
        zones = listOf("A", "B")
    )

    private fun makeMultiLegJourney(
        id: String,
        depSec: Int,
        arrSec: Int,
        lines: List<String>,
        tripIds: List<String>,
        departureDate: LocalDate = LocalDate.of(2026, 12, 10)
    ): TransitJourney {
        require(lines.size == tripIds.size && lines.isNotEmpty())
        val totalDur = (arrSec - depSec).coerceAtLeast(lines.size * 120)
        val legDur = totalDur / lines.size
        val legs = lines.mapIndexed { idx, line ->
            val start = depSec + idx * legDur
            val end = if (idx == lines.lastIndex) arrSec else start + legDur - 60
            val fromId = if (idx == 0) "S_UP" else "S_HUB_$idx"
            val toId = if (idx == lines.lastIndex) "S_FAB" else "S_HUB_${idx + 1}"
            JourneyLeg.TransitLeg(
                tripId = tripIds[idx],
                routeShortName = line,
                routeType = if (line == "11" || line == "17") 0 else 3,
                routeColorHex = null,
                headsign = toId,
                shapeId = "SH_$line",
                delaySeconds = 0,
                stops = listOf(
                    LegStop(fromId, fromId, "1", "A", 52.426 - idx * 0.02, 16.900, start, start),
                    LegStop(toId, toId, "1", "B", 52.406 - idx * 0.02, 16.870, end, end)
                ),
                startTimeSec = start,
                endTimeSec = end
            )
        }
        return TransitJourney(
            id = id,
            legs = legs,
            departureTimeSec = depSec,
            arrivalTimeSec = arrSec,
            transferCount = (lines.size - 1).coerceAtLeast(0),
            ticketRecommendation = dummyTicket(),
            catchability = null,
            departureDate = departureDate
        )
    }

    /**
     * Воспроизводим коридор Университет Природничий -> Górczyn PKM -> Fabianowska 144C в 15:19:
     * частые городские подвозы (182 каждые 10 мин, 11+17 каждые 10 мин) стыкуются с пригородным 703
     * (интервал 20 мин с 16:30 до 19:50).
     * Ранее 45-минутное окно + ранняя остановка Stage 2 по `distinctFirstTrips` возвращали лишь 3 карточки.
     * Теперь первый запрос сразу возвращает 8–10 карточек за < 15 мс!
     */
    @Test
    fun initialRangeRaptorWindow_covers3Point5HoursAndReturns8To10VariantsImmediately() {
        assertTrue(
            "Базовое окно Range-RAPTOR должно быть 180–210 мин",
            RoutingConfig.RANGE_RAPTOR_WINDOW_SEC in (180 * 60)..(210 * 60)
        )

        val stops = listOf(
            StopEntity("S_UP", "UP1", "Uniwersytet Przyrodniczy", 52.4260, 16.9000, "A", "1"),
            StopEntity("S_MOST", "M1", "Most Teatralny", 52.4140, 16.9120, "A", "1"),
            StopEntity("S_GOR", "G1", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("S_FAB", "F1", "Fabianowska 144C", 52.3400, 16.8150, "B", "1")
        )
        val routes = listOf(
            RouteEntity("R182", "ztm", "182", "182", 3, null, null),
            RouteEntity("R11", "ztm", "11", "11", 0, null, null),
            RouteEntity("R17", "ztm", "17", "17", 0, null, null),
            RouteEntity("R703", "ztm", "703", "703", 3, null, null)
        )
        val trips = ArrayList<TripEntity>()
        val stopTimes = ArrayList<StopTimeEntity>()

        // Частые городские подвозы каждые 10 мин от 15:20 до 19:40:
        // - 182 прямо до Górczyn PKM (едет 38 мин)
        // - 11 до Most Teatralny (10 мин) + 17 до Górczyn PKM (14 мин) -> быстрее, но 2 пересадки!
        var idx = 0
        var dep = sec(15, 20)
        while (dep <= sec(19, 30)) {
            val t182 = "T182_$idx"
            trips.add(TripEntity(t182, "R182", "WK", "Górczyn PKM", 0, ""))
            stopTimes.add(StopTimeEntity(t182, 1, "S_UP", dep, dep))
            stopTimes.add(StopTimeEntity(t182, 2, "S_GOR", dep + 38 * 60, dep + 38 * 60))

            val t11 = "T11_$idx"
            val dep11 = dep + 4 * 60
            trips.add(TripEntity(t11, "R11", "WK", "Most Teatralny", 0, ""))
            stopTimes.add(StopTimeEntity(t11, 1, "S_UP", dep11, dep11))
            stopTimes.add(StopTimeEntity(t11, 2, "S_MOST", dep11 + 10 * 60, dep11 + 10 * 60))

            val t17 = "T17_$idx"
            val dep17 = dep11 + 13 * 60
            trips.add(TripEntity(t17, "R17", "WK", "Górczyn PKM", 0, ""))
            stopTimes.add(StopTimeEntity(t17, 1, "S_MOST", dep17, dep17))
            stopTimes.add(StopTimeEntity(t17, 2, "S_GOR", dep17 + 14 * 60, dep17 + 14 * 60))

            dep += 10 * 60
            idx++
        }

        // Пригородный 703 от Górczyn PKM до Fabianowska 144C каждые 20 мин (16:10 .. 20:10, едет 28 мин)
        var sIdx = 0
        var dep703 = sec(16, 10)
        while (dep703 <= sec(20, 10)) {
            val t703 = "T703_$sIdx"
            trips.add(TripEntity(t703, "R703", "WK", "Komorniki", 0, ""))
            stopTimes.add(StopTimeEntity(t703, 1, "S_GOR", dep703, dep703))
            stopTimes.add(StopTimeEntity(t703, 2, "S_FAB", dep703 + 28 * 60, dep703 + 28 * 60))
            dep703 += 20 * 60
            sIdx++
        }

        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()

        val results = engine.searchUpcomingJourneys(
            data = schedule,
            originStopId = "S_UP",
            originLat = 52.4260,
            originLon = 16.9000,
            targetStopId = "S_FAB",
            departureTimeSec = sec(15, 19),
            tripSettings = TripSettings(routePreference = RoutePreference.BEST),
            limit = RoutingConfig.MAX_RESULTS_COUNT
        )

        assertTrue(
            "Первичная выдача должна содержать 8–10 вариантов вместо 3, получено ${results.size}",
            results.size in 8..10
        )
        val spanMinutes = (results.last().transitDepartureTimeSec - results.first().transitDepartureTimeSec) / 60
        assertTrue(
            "Окно первичной выдачи должно покрывать >= 2 часов вперёд, получено $spanMinutes мин",
            spanMinutes >= 120
        )
    }

    /**
     * Мягкое правило Парето для дублей прибытия (17:50):
     * - `16:32` (`182 → 703`, 1 пересадка, 78 мин, прибытие `17:50`)
     * - `16:46` (`11 → 17 → 703`, 2 пересадки, 64 мин, прибытие `17:50`, разница 14 мин <= 15 мин)
     * Оба варианта должны сохраняться при первичной фильтрации!
     * Но дубль той же линии, вариант с разницей > 15 мин или с большим числом пересадок — по-прежнему отсекаются.
     */
    @Test
    fun softParetoSameArrivalMinute_preservesDistinctRouteWithin15MinAndStillPrunesRedundant() {
        val settings = TripSettings(routePreference = RoutePreference.BEST)
        val bus182 = makeMultiLegJourney(
            id = "j_1632_182_703",
            depSec = sec(16, 32),
            arrSec = sec(17, 50),
            lines = listOf("182", "703"),
            tripIds = listOf("T182_1632", "T703_1722")
        )
        val tram1117 = makeMultiLegJourney(
            id = "j_1646_11_17_703",
            depSec = sec(16, 46),
            arrSec = sec(17, 50),
            lines = listOf("11", "17", "703"),
            tripIds = listOf("T11_1646", "T17_1700", "T703_1722")
        )

        val temporalKept = GeneralizedCostRanker.pruneStrictTemporalDominance(listOf(bus182, tram1117))
        assertEquals(
            "Оба маршрута к 17:50 (182→703 и 11→17→703, разница 14 мин) должны сохраняться",
            setOf("j_1632_182_703", "j_1646_11_17_703"),
            temporalKept.map { it.id }.toSet()
        )

        val paretoKept = GeneralizedCostRanker.pruneStrictlyDominated(listOf(bus182, tram1117), settings)
        assertEquals(
            "pruneStrictlyDominated должен сохранять оба маршрута к 17:50",
            setOf("j_1632_182_703", "j_1646_11_17_703"),
            paretoKept.map { it.id }.toSet()
        )

        // Негативный тест 1: та же цепочка линий (182→703 в 16:22 vs 182→703 в 16:32 к 17:50) -> ранний дубль удаляется
        val sameChainEarlier = makeMultiLegJourney(
            id = "j_1622_182_703",
            depSec = sec(16, 22),
            arrSec = sec(17, 50),
            lines = listOf("182", "703"),
            tripIds = listOf("T182_1622", "T703_1722")
        )
        val sameChainPruned = GeneralizedCostRanker.pruneStrictTemporalDominance(listOf(sameChainEarlier, bus182))
        assertEquals(listOf("j_1632_182_703"), sameChainPruned.map { it.id })

        // Негативный тест 2: разница в длительности > 15 мин (16:25 [85 мин] vs 16:46 [64 мин], diff = 21 мин) -> удаляется
        val tooSlowEarlier = makeMultiLegJourney(
            id = "j_1625_182_703",
            depSec = sec(16, 25),
            arrSec = sec(17, 50),
            lines = listOf("182", "703"),
            tripIds = listOf("T182_1625", "T703_1722")
        )
        val slowPruned = GeneralizedCostRanker.pruneStrictTemporalDominance(listOf(tooSlowEarlier, tram1117))
        assertEquals(listOf("j_1646_11_17_703"), slowPruned.map { it.id })

        // Негативный тест 3: у более раннего БОЛЬШЕ пересадок (2 пересадки в 16:32 vs 1 пересадка в 16:46 к 17:50) -> удаляется
        val moreTransfersEarlier = makeMultiLegJourney(
            id = "j_1632_11_17_703",
            depSec = sec(16, 32),
            arrSec = sec(17, 50),
            lines = listOf("11", "17", "703"),
            tripIds = listOf("T11_1632", "T17_1650", "T703_1722")
        )
        val fewerTransfersLater = makeMultiLegJourney(
            id = "j_1646_182_703",
            depSec = sec(16, 46),
            arrSec = sec(17, 50),
            lines = listOf("182", "703"),
            tripIds = listOf("T182_1646", "T703_1722")
        )
        val moreTransfersPruned = GeneralizedCostRanker.pruneStrictTemporalDominance(
            listOf(moreTransfersEarlier, fewerTransfersLater)
        )
        assertEquals(listOf("j_1646_182_703"), moreTransfersPruned.map { it.id })

        // Сквозная проверка внутри RaptorEngine: оба варианта 16:32 (182→703) и 16:46 (11→17→703) к 17:50 попадают в выдачу!
        val stops = listOf(
            StopEntity("S_UP", "UP", "Uniwersytet Przyrodniczy", 52.4260, 16.9000, "A", "1"),
            StopEntity("S_MOST", "M", "Most Teatralny", 52.4140, 16.9120, "A", "1"),
            StopEntity("S_GOR", "G", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("S_FAB", "F", "Fabianowska 144C", 52.3400, 16.8150, "B", "1")
        )
        val routes = listOf(
            RouteEntity("R182", "ztm", "182", "182", 3, null, null),
            RouteEntity("R11", "ztm", "11", "11", 0, null, null),
            RouteEntity("R17", "ztm", "17", "17", 0, null, null),
            RouteEntity("R703", "ztm", "703", "703", 3, null, null)
        )
        val trips = listOf(
            TripEntity("T182", "R182", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T11", "R11", "WK", "Most Teatralny", 0, ""),
            TripEntity("T17", "R17", "WK", "Górczyn PKM", 0, ""),
            TripEntity("T703", "R703", "WK", "Komorniki", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T182", 1, "S_UP", sec(16, 32), sec(16, 32)),
            StopTimeEntity("T182", 2, "S_GOR", sec(17, 15), sec(17, 15)),
            StopTimeEntity("T11", 1, "S_UP", sec(16, 46), sec(16, 46)),
            StopTimeEntity("T11", 2, "S_MOST", sec(16, 56), sec(16, 56)),
            StopTimeEntity("T17", 1, "S_MOST", sec(17, 0), sec(17, 0)),
            StopTimeEntity("T17", 2, "S_GOR", sec(17, 16), sec(17, 16)),
            StopTimeEntity("T703", 1, "S_GOR", sec(17, 22), sec(17, 22)),
            StopTimeEntity("T703", 2, "S_FAB", sec(17, 50), sec(17, 50))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val e2e = RaptorEngine().searchUpcomingJourneys(
            data = schedule,
            originStopId = "S_UP",
            originLat = 52.4260,
            originLon = 16.9000,
            targetStopId = "S_FAB",
            departureTimeSec = sec(16, 25),
            tripSettings = settings,
            limit = 10
        )
        val chains = e2e.map { j -> j.transitLegs.joinToString("->") { it.routeShortName } }.toSet()
        assertTrue("В выдаче должен сохраниться вариант 182->703 (16:32), получено $chains", "182->703" in chains)
        assertTrue("В выдаче должен сохраниться вариант 11->17->703 (16:46), получено $chains", "11->17->703" in chains)
    }

    /**
     * Append-only тест «Pokaż późniejsze»:
     * фиксируем lastShownDepartureMillis последней карточки (16:32),
     * дозагружаем более поздние рейсы (включая 16:46 с тем же прибытием 17:50 и даже с >15 мин разницей!)
     * и убеждаемся, что все 3 ранее показанные карточки остаются на своих местах нетронутыми,
     * а новые уникальные варианты строго добавляются в конец.
     */
    @Test
    fun waitingRefreshKeepsDistinctTripsAndUpdatesExistingCard() {
        val today = LocalDate.of(2026, 12, 22)
        val a = makeMultiLegJourney("a", sec(16, 0), sec(17, 0), listOf("703"), listOf("A"), today)
        val b = makeMultiLegJourney("b", sec(16, 5), sec(16, 50), listOf("703"), listOf("B"), today)
        val newer = b.copy(id = "updated")
        val merged = RouteResultsViewModel.mergeWaitingJourneys(listOf(a, b), listOf(newer), today)
        assertEquals(listOf(newer, a), merged)
        assertEquals(merged, RouteResultsViewModel.mergeWaitingJourneys(merged, emptyList(), today))
    }

    @Test
    fun loadLaterAppendOnly_preservesAllExistingCardsUntouchedAndAppendsUniqueLaterJourneys() {
        val today = LocalDate.of(2026, 12, 10)
        val warsaw = ZoneId.of("Europe/Warsaw")
        val settings = TripSettings(routePreference = RoutePreference.BEST)

        val card1 = makeMultiLegJourney("c1_1556", sec(15, 56), sec(17, 10), listOf("182", "703"), listOf("T182_1", "T703_1"), today)
        val card2 = makeMultiLegJourney("c2_1616", sec(16, 16), sec(17, 30), listOf("182", "703"), listOf("T182_2", "T703_2"), today)
        val card3 = makeMultiLegJourney("c3_1632", sec(16, 32), sec(17, 50), listOf("182", "703"), listOf("T182_3", "T703_3"), today)
        val existing = listOf(card1, card2, card3)

        val anchor = RouteResultsViewModel.computeLastShownAnchor(
            journeys = existing,
            todayDate = today,
            fallbackTimeSec = sec(15, 19),
            zoneId = warsaw
        )
        assertEquals(sec(16, 32), anchor.lastShownDepartureSec)
        assertEquals(sec(16, 32), anchor.lastShownTransitDepartureSec)
        val expectedMillis = today.atStartOfDay(warsaw).toInstant().toEpochMilli() + sec(16, 32) * 1_000L
        assertEquals(expectedMillis, anchor.lastShownDepartureMillis)

        // Новая порция содержит:
        // - дубль card3 (должен отброситься)
        // - 16:46 (11→17→703 к 17:50)
        // - 16:52 (прямой гипотетический вариант к 17:50 с разницей 20 мин — даже он НЕ имеет права удалить уже показанную card3!)
        // - 17:06, 17:26, 17:46
        val duplicateCard3 = card3.copy(id = "dup_c3")
        val later1646 = makeMultiLegJourney("l_1646", sec(16, 46), sec(17, 50), listOf("11", "17", "703"), listOf("T11_4", "T17_4", "T703_3"), today)
        val later1652Express = makeMultiLegJourney("l_1652", sec(16, 52), sec(17, 50), listOf("703"), listOf("T703_EXP"), today)
        val later1706 = makeMultiLegJourney("l_1706", sec(17, 6), sec(18, 10), listOf("182", "703"), listOf("T182_5", "T703_5"), today)
        val later1726 = makeMultiLegJourney("l_1726", sec(17, 26), sec(18, 30), listOf("182", "703"), listOf("T182_6", "T703_6"), today)

        val merged = RouteResultsViewModel.appendLaterJourneys(
            existingJourneys = existing,
            incomingLater = listOf(duplicateCard3, later1726, later1646, later1706, later1652Express),
            settings = settings,
            todayDate = today
        )

        // Первые 3 карточки строго нетронуты и на своих позициях!
        assertEquals(listOf("c1_1556", "c2_1616", "c3_1632"), merged.take(3).map { it.id })
        assertFalse("Дубль card3 не должен добавляться повторно", merged.any { it.id == "dup_c3" })
        // Хвост содержит новые более поздние варианты в хронологическом порядке
        val appended = merged.drop(3)
        assertTrue("Должны быть добавлены новые более поздние варианты", appended.size >= 3)
        assertTrue(appended.any { it.id == "l_1706" })
        assertTrue(appended.any { it.id == "l_1726" })
        // Проверяем, что добавленный хвост отсортирован хронологически
        val appendedDeps = appended.map { it.transitDepartureTimeSec }
        assertEquals(appendedDeps.sorted(), appendedDeps)
    }

    /**
     * Проверка, что расширение окна Range-RAPTOR до 3.5 часов не пропускает частые ближайшие
     * отправления на городских трамваях (интервал 10 мин).
     */
    @Test
    fun frequentUrbanLine_expanded3Point5HourWindowDoesNotSkipNearTermDepartures() {
        val stops = listOf(
            StopEntity("S_A", "A", "Kaponiera", 52.4080, 16.9120, "A", "1"),
            StopEntity("S_B", "B", "Piątkowo", 52.4400, 16.9150, "A", "1")
        )
        val routes = listOf(RouteEntity("R14", "ztm", "14", "14", 0, null, null))
        val trips = ArrayList<TripEntity>()
        val stopTimes = ArrayList<StopTimeEntity>()
        for (i in 0 until 24) { // 10:00 .. 13:50 каждые 10 мин
            val dep = sec(10, 0) + i * 10 * 60
            val tid = "T14_$i"
            trips.add(TripEntity(tid, "R14", "WK", "Piątkowo", 0, ""))
            stopTimes.add(StopTimeEntity(tid, 1, "S_A", dep, dep))
            stopTimes.add(StopTimeEntity(tid, 2, "S_B", dep + 15 * 60, dep + 15 * 60))
        }
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val results = RaptorEngine().searchUpcomingJourneys(
            data = schedule,
            originStopId = "S_A",
            originLat = 52.4080,
            originLon = 16.9120,
            targetStopId = "S_B",
            departureTimeSec = sec(10, 0),
            limit = 10
        )

        assertEquals(10, results.size)
        val expectedFirstSix = List(6) { i -> sec(10, 0) + i * 10 * 60 }
        assertEquals(
            "Первые 6 трамваев (10:00..10:50) не должны пропускаться при расширенном окне 210 мин",
            expectedFirstSix,
            results.take(6).map { it.transitDepartureTimeSec }
        )
    }

    private fun connection(lines: List<String>, minute: Int, ride: Int, wait: Int, lastRide: Int): TransitJourney {
        val start = minute * 60
        val end = start + (ride + wait + lastRide) * 60
        val j = makeMultiLegJourney("transfer", start, end, lines, listOf("out", "back"))
        return j.copy(legs = listOf(
            j.transitLegs.first().copy(endTimeSec = start + ride * 60),
            j.transitLegs.last().copy(startTimeSec = end - lastRide * 60)
        ))
    }

    private fun checkSimplerOption(j: TransitJourney) {
        val direct = makeMultiLegJourney("direct", j.departureTimeSec + 300, j.arrivalTimeSec + 60,
            listOf("11"), listOf("directTrip"))
        val options = listOf(j, direct)
        assertEquals(listOf(direct), GeneralizedCostRanker.pruneWastefulTransfers(options, TripSettings()))
        assertEquals(listOf(j), GeneralizedCostRanker.pruneWastefulTransfers(listOf(j), TripSettings()))
        assertEquals(options, GeneralizedCostRanker.pruneWastefulTransfers(options,
            TripSettings(routePreference = RoutePreference.FASTEST)))
    }

    @Test fun rejectMidnightSameLineReturn() {
        val loop = connection(listOf("223", "223"), 23 * 60 + 30, 10, 36, 8)
        assertTrue(GeneralizedCostRanker.pruneWastefulTransfers(listOf(loop), TripSettings()).isEmpty())
    }

    @Test fun avoidHourWaitAfterShortTrain() =
        checkSimplerOption(connection(listOf("PKM2", "224"), 23 * 60 + 13, 4, 60, 7))

    @Test fun avoidTwoOneStopRides() =
        checkSimplerOption(connection(listOf("163", "222"), 23 * 60 + 11, 2, 9, 2))

    @Test fun avoidOneMinuteFeederToTram() =
        checkSimplerOption(connection(listOf("9", "11"), 21 * 60 + 57, 1, 10, 31))
}
