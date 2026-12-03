package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.ui.localization.stringsFor

class ViaAndFavoriteTransfersTest {

    private val engine = RaptorEngine()

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    @Test
    fun viaRouteComposer_cascadingSearchStitchesStagesRespectsBufferAndRecalculatesTariff() {
        // Граф: A (зона B) -> Via_P1 (зона A), а в 60 м от него Via_P2 (зона A, то же название) -> B (зона A)
        val stops = listOf(
            StopEntity("S_A", "A01", "Komorniki", 52.3400, 16.8100, "B", "1"),
            StopEntity("S_VIA_1", "VIA01", "Rondo Kaponiera", 52.4080, 16.9120, "A", "1"),
            StopEntity("S_VIA_2", "VIA02", "Rondo Kaponiera", 52.4085, 16.9125, "A", "2"),
            StopEntity("S_B", "B01", "Os. Sobieskiego", 52.4600, 16.9180, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_702", "ztm", "702", "Komorniki - Kaponiera", 3, "1565C0", "FFFFFF"),
            RouteEntity("R_14", "ztm", "14", "Kaponiera - Os. Sobieskiego", 0, "007A5E", "FFFFFF")
        )
        val trips = listOf(
            // Этап 1: прибытие в Via в 08:15 и второй рейс в 08:25
            TripEntity("T_702_1", "R_702", "WK", "Rondo Kaponiera", 0, "SH_702"),
            TripEntity("T_702_2", "R_702", "WK", "Rondo Kaponiera", 0, "SH_702"),
            // Этап 2:
            // - T_14_TOO_EARLY отправляется в 08:16 (через 1 мин после 08:15 — меньше буфера 2 мин!)
            TripEntity("T_14_TOO_EARLY", "R_14", "WK", "Os. Sobieskiego", 0, "SH_14"),
            // - T_14_OK1 отправляется в 08:18 (через 3 мин после 08:15 — подходит!)
            TripEntity("T_14_OK1", "R_14", "WK", "Os. Sobieskiego", 0, "SH_14"),
            // - T_14_OK2 отправляется в 08:30 (через 5 мин после 08:25 — подходит для 2-го варианта!)
            TripEntity("T_14_OK2", "R_14", "WK", "Os. Sobieskiego", 0, "SH_14")
        )
        val stopTimes = listOf(
            StopTimeEntity("T_702_1", 1, "S_A", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T_702_1", 2, "S_VIA_1", sec(8, 15), sec(8, 15)),

            StopTimeEntity("T_702_2", 1, "S_A", sec(8, 10), sec(8, 10)),
            StopTimeEntity("T_702_2", 2, "S_VIA_1", sec(8, 25), sec(8, 25)),

            StopTimeEntity("T_14_TOO_EARLY", 1, "S_VIA_2", sec(8, 16), sec(8, 16)),
            StopTimeEntity("T_14_TOO_EARLY", 2, "S_B", sec(8, 30), sec(8, 30)),

            StopTimeEntity("T_14_OK1", 1, "S_VIA_2", sec(8, 18), sec(8, 18)),
            StopTimeEntity("T_14_OK1", 2, "S_B", sec(8, 33), sec(8, 33)),

            StopTimeEntity("T_14_OK2", 1, "S_VIA_2", sec(8, 30), sec(8, 30)),
            StopTimeEntity("T_14_OK2", 2, "S_B", sec(8, 45), sec(8, 45))
        )

        val graph = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261202,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )

        val viaGroup = StopGroup(
            displayName = "Rondo Kaponiera",
            primaryStopId = "S_VIA_1",
            stopIds = listOf("S_VIA_1", "S_VIA_2"),
            zones = listOf("A"),
            platformCount = 2,
            latitude = 52.40825,
            longitude = 16.91225
        )

        val results = ViaRouteComposer.searchUpcomingVia(
            raptorEngine = engine,
            data = graph,
            originStopId = "S_A",
            originLat = 52.3400,
            originLon = 16.8100,
            originName = "Komorniki",
            via = RouteEndpoint.Stop(viaGroup),
            targetStopId = "S_B",
            targetLat = 52.4600,
            targetLon = 16.9180,
            targetName = "Os. Sobieskiego",
            departureTimeSec = sec(7, 55),
            viaPauseSec = 120
        )

        assertTrue("Должны быть найдены склеенные маршруты через Via", results.isNotEmpty())
        val first = results.first()

        // T_14_TOO_EARLY (08:16) должен быть отсечён буфером 2 мин (08:15 + 2 мин = 08:17)
        assertEquals("702", first.transitLegs[0].routeShortName)
        assertEquals("14", first.transitLegs[1].routeShortName)
        assertEquals("T_14_OK1", first.transitLegs[1].tripId)
        assertEquals(sec(8, 0), first.departureTimeSec)
        assertEquals(sec(8, 33), first.arrivalTimeSec)
        assertEquals(1, first.transferCount)

        // Между S_VIA_1 и S_VIA_2 (~65 м) должен быть вставлен связующий WalkLeg для сквозной геометрии
        assertTrue("Между разными платформами Via должен быть WalkLeg", first.legs.any { it is JourneyLeg.WalkLeg })

        // Сквозной тариф: зоны A + B, время от 08:00 до 08:33 = 33 мин (с буфером +5 = 38 мин -> билет 45 мин)
        assertEquals(listOf("A", "B"), first.ticketRecommendation.zones)
        assertEquals(33, first.ticketRecommendation.pureDurationMinutes)
        assertEquals(45, first.ticketRecommendation.recommendedTimeTicket.maxMinutes)
        // Пересадка в Via = 3 мин (<= 20 мин), значит PEKA tPortmonetka склеивает оба плеча в 1 группу
        assertEquals(listOf(2), first.ticketRecommendation.pekaStopGroups)

        // Результаты должны быть отсортированы по времени прибытия и без дубликатов
        for (i in 1 until results.size) {
            assertTrue(results[i - 1].arrivalTimeSec <= results[i].arrivalTimeSec)
        }
        assertEquals(results.size, results.map { it.id }.distinct().size)
    }

    @Test
    fun viaRouteComposer_stitchJourneys_splitsPekaGroupsOnLongPauseAndRejectsOverlap() {
        val leg1 = makeTransitLeg(
            tripId = "T1",
            route = "11",
            headsign = "Piątkowska",
            fromStopId = "S1",
            fromName = "Start",
            toStopId = "S_VIA",
            toName = "Via Stop",
            startSec = sec(9, 0),
            endSec = sec(9, 10)
        )
        val leg2After30Min = makeTransitLeg(
            tripId = "T2",
            route = "14",
            headsign = "Os. Sobieskiego",
            fromStopId = "S_VIA",
            fromName = "Via Stop",
            toStopId = "S3",
            toName = "Finish",
            startSec = sec(9, 40),
            endSec = sec(9, 55)
        )
        val leg2Overlapping = makeTransitLeg(
            tripId = "T2_BAD",
            route = "14",
            headsign = "Os. Sobieskiego",
            fromStopId = "S_VIA",
            fromName = "Via Stop",
            toStopId = "S3",
            toName = "Finish",
            startSec = sec(9, 8),
            endSec = sec(9, 20)
        )

        val stage1 = makeJourney("s1", listOf(leg1))
        val stage2Long = makeJourney("s2", listOf(leg2After30Min))
        val stage2Bad = makeJourney("s2_bad", listOf(leg2Overlapping))

        // Перекрытие по времени должно возвращать null
        assertNull(ViaRouteComposer.stitchJourneys(stage1, stage2Bad))

        val stitched = ViaRouteComposer.stitchJourneys(stage1, stage2Long)
        assertNotNull(stitched)
        stitched!!
        assertEquals(sec(9, 0), stitched.departureTimeSec)
        assertEquals(sec(9, 55), stitched.arrivalTimeSec)
        assertEquals(55, stitched.ticketRecommendation.pureDurationMinutes)
        // Пауза в Via = 30 мин (> 20 мин) -> PEKA tPortmonetka начинает новую поездку (2 группы по 1 остановке)
        assertEquals(listOf(1, 1), stitched.ticketRecommendation.pekaStopGroups)
    }

    @Test
    fun generalizedCostRanker_appliesDirected240SecBonusOnlyInForwardDirection() {
        val favoriteTransfer = CustomTransfer(
            id = "fav_winiary_solidarnosci",
            fromStopId = "OSWI01",
            fromStopName = "Os. Winiary",
            fromStopCode = "OSWI01",
            fromRouteShortName = "11",
            fromHeadsign = "Piątkowska",
            toStopId = "ASOL01",
            toStopName = "Aleje Solidarności",
            toStopCode = "ASOL01",
            toRouteShortName = "14",
            toHeadsign = "Os. Sobieskiego",
            walkDurationSec = 180,
            isEnabled = true
        )

        // Прямой маршрут: 11 → Piątkowska (высадка OSWI01) -> 14 → Os. Sobieskiego (посадка ASOL01)
        val forwardJourney = makeJourney(
            id = "fwd",
            legs = listOf(
                makeTransitLeg("T11", "11", "Piątkowska", "START", "Start", "OSWI01", "Os. Winiary", sec(8, 0), sec(8, 10)),
                makeTransitLeg("T14", "14", "Os. Sobieskiego", "ASOL01", "Aleje Solidarności", "END", "End", sec(8, 15), sec(8, 25))
            )
        )

        // Обратный маршрут (B → A): 14 → Górczyn (высадка ASOL02) -> 11 → Unii Lubelskiej (посадка OSWI02)
        val reverseJourney = makeJourney(
            id = "rev",
            legs = listOf(
                makeTransitLeg("T14R", "14", "Górczyn", "END", "End", "ASOL02", "Aleje Solidarności", sec(8, 0), sec(8, 10)),
                makeTransitLeg("T11R", "11", "Unii Lubelskiej", "OSWI02", "Os. Winiary", "START", "Start", sec(8, 15), sec(8, 25))
            )
        )

        // Даже если пересадка на тех же stop_id, но в обратную сторону (ASOL01 -> OSWI01)
        val reverseSameStopsJourney = makeJourney(
            id = "rev_same_stops",
            legs = listOf(
                makeTransitLeg("T14R2", "14", "Os. Sobieskiego", "END", "End", "ASOL01", "Aleje Solidarności", sec(8, 0), sec(8, 10)),
                makeTransitLeg("T11R2", "11", "Piątkowska", "OSWI01", "Os. Winiary", "START", "Start", sec(8, 15), sec(8, 25))
            )
        )

        // Те же платформы, но другое направление (headsign)
        val wrongHeadsignJourney = makeJourney(
            id = "wrong_headsign",
            legs = listOf(
                makeTransitLeg("T11W", "11", "Unii Lubelskiej", "START", "Start", "OSWI01", "Os. Winiary", sec(8, 0), sec(8, 10)),
                makeTransitLeg("T14W", "14", "Os. Sobieskiego", "ASOL01", "Aleje Solidarności", "END", "End", sec(8, 15), sec(8, 25))
            )
        )

        val settingsWithout = TripSettings()
        val settingsWith = TripSettings(customTransfers = listOf(favoriteTransfer))
        val settingsDisabled = TripSettings(customTransfers = listOf(favoriteTransfer.copy(isEnabled = false)))

        val baseForwardScore = GeneralizedCostRanker.score(forwardJourney, settingsWithout)
        val boostedForwardScore = GeneralizedCostRanker.score(forwardJourney, settingsWith)
        assertEquals(
            "Любимая пересадка должна давать бонус ровно -240 сек (-4.0 мин)",
            baseForwardScore - 4.0,
            boostedForwardScore,
            1e-6
        )

        // В обратную сторону бонус НЕ начисляется
        assertEquals(
            GeneralizedCostRanker.score(reverseJourney, settingsWithout),
            GeneralizedCostRanker.score(reverseJourney, settingsWith),
            1e-6
        )
        assertEquals(
            GeneralizedCostRanker.score(reverseSameStopsJourney, settingsWithout),
            GeneralizedCostRanker.score(reverseSameStopsJourney, settingsWith),
            1e-6
        )
        // При несовпадении направления бонус НЕ начисляется
        assertEquals(
            GeneralizedCostRanker.score(wrongHeadsignJourney, settingsWithout),
            GeneralizedCostRanker.score(wrongHeadsignJourney, settingsWith),
            1e-6
        )
        // При выключенной пересадке бонус НЕ начисляется
        assertEquals(
            baseForwardScore,
            GeneralizedCostRanker.score(forwardJourney, settingsDisabled),
            1e-6
        )
    }

    @Test
    fun raptorEngine_injectsUnidirectionalVirtualFootpathBeyondStandardRadiusAndNotInReverse() {
        // OSWI01 и ASOL01 разнесены примерно на ~650 м (превышает стандартный радиус 350 м -> обычного footpath нет)
        val stops = listOf(
            StopEntity("S_START", "ST01", "Dworzec", 52.4000, 16.9000, "A", "1"),
            StopEntity("OSWI01", "OSWI01", "Os. Winiary", 52.4260, 16.9100, "A", "1"),
            StopEntity("ASOL01", "ASOL01", "Aleje Solidarności", 52.4318, 16.9100, "A", "1"),
            StopEntity("S_END", "EN01", "Os. Sobieskiego", 52.4600, 16.9150, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_11", "ztm", "11", "Dworzec - Piątkowska", 0, "007A5E", "FFFFFF"),
            RouteEntity("R_14", "ztm", "14", "Aleje - Os. Sobieskiego", 0, "007A5E", "FFFFFF")
        )
        val trips = listOf(
            // Прямое направление: S_START -> OSWI01 (линия 11 -> Piątkowska) и ASOL01 -> S_END (линия 14 -> Os. Sobieskiego)
            TripEntity("T_11_FWD", "R_11", "WK", "Piątkowska", 0, "SH_11"),
            TripEntity("T_14_FWD", "R_14", "WK", "Os. Sobieskiego", 0, "SH_14"),
            // Обратное направление: S_END -> ASOL01 и OSWI01 -> S_START
            TripEntity("T_14_REV", "R_14", "WK", "Górczyn", 1, "SH_14R"),
            TripEntity("T_11_REV", "R_11", "WK", "Unii Lubelskiej", 1, "SH_11R")
        )
        val stopTimes = listOf(
            StopTimeEntity("T_11_FWD", 1, "S_START", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T_11_FWD", 2, "OSWI01", sec(8, 10), sec(8, 10)),

            StopTimeEntity("T_14_FWD", 1, "ASOL01", sec(8, 22), sec(8, 22)),
            StopTimeEntity("T_14_FWD", 2, "S_END", sec(8, 35), sec(8, 35)),

            StopTimeEntity("T_14_REV", 1, "S_END", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T_14_REV", 2, "ASOL01", sec(8, 10), sec(8, 10)),

            StopTimeEntity("T_11_REV", 1, "OSWI01", sec(8, 22), sec(8, 22)),
            StopTimeEntity("T_11_REV", 2, "S_START", sec(8, 35), sec(8, 35))
        )

        val graph = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261202,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList() // Нет предрасчитанных пересадок
        )

        // Без любимой пересадки маршрут S_START -> S_END не строится (расстояние 650 м > 350 м)
        val withoutCustom = engine.searchFromStop(
            data = graph,
            originStopId = "S_START",
            targetStopId = "S_END",
            departureTimeSec = sec(7, 55),
            tripSettings = TripSettings()
        )
        assertTrue("Без виртуального ребра маршрут не должен находиться", withoutCustom.isEmpty())

        val walkSec = CustomTransfer.computeWalkDurationSec(52.4260, 16.9100, 52.4318, 16.9100)
        val customTransfer = CustomTransfer(
            id = "custom_oswi_asol",
            fromStopId = "OSWI01",
            fromStopName = "Os. Winiary",
            fromStopCode = "OSWI01",
            fromRouteShortName = "11",
            fromHeadsign = "Piątkowska",
            toStopId = "ASOL01",
            toStopName = "Aleje Solidarności",
            toStopCode = "ASOL01",
            toRouteShortName = "14",
            toHeadsign = "Os. Sobieskiego",
            walkDurationSec = walkSec,
            isEnabled = true
        )
        val settingsWithCustom = TripSettings(customTransfers = listOf(customTransfer))

        // В прямом направлении (A -> B) виртуальное ребро работает!
        val forwardWithCustom = engine.searchFromStop(
            data = graph,
            originStopId = "S_START",
            targetStopId = "S_END",
            departureTimeSec = sec(7, 55),
            tripSettings = settingsWithCustom
        )
        assertTrue("В прямом направлении любимая пересадка должна построить маршрут", forwardWithCustom.isNotEmpty())
        val best = forwardWithCustom.first()
        assertEquals(2, best.transitLegs.size)
        assertEquals("OSWI01", best.transitLegs[0].alightingStop.stopId)
        assertEquals("ASOL01", best.transitLegs[1].boardingStop.stopId)

        // В обратном направлении (B -> A) одностороннее виртуальное ребро НЕ срабатывает!
        val reverseWithCustom = engine.searchFromStop(
            data = graph,
            originStopId = "S_END",
            targetStopId = "S_START",
            departureTimeSec = sec(7, 55),
            tripSettings = settingsWithCustom
        )
        assertTrue(
            "В обратном направлении односторонняя пересадка не должна срабатывать",
            reverseWithCustom.isEmpty()
        )
    }

    @Test
    fun customTransfer_walkFormulaAndAllFiveLocalesPresent() {
        // 250 м / 1.25 м/с + 30 сек = 230 сек
        assertEquals(230, CustomTransfer.computeWalkDurationSec(250.0))

        val locales = listOf(AppLanguage.RU, AppLanguage.PL, AppLanguage.EN, AppLanguage.UK, AppLanguage.DE)
        for (lang in locales) {
            val s = stringsFor(lang)
            assertFalse("viaLabel пуст для $lang", s.viaLabel.isBlank())
            assertFalse("favoriteTransfersTitle пуст для $lang", s.favoriteTransfersTitle.isBlank())
            assertFalse("addTransferFromMapAction пуст для $lang", s.addTransferFromMapAction.isBlank())
            assertFalse("anyTripFromPlatformLabel пуст для $lang", s.anyTripFromPlatformLabel.isBlank())
            assertFalse("transferSaveAction пуст для $lang", s.transferSaveAction.isBlank())
            assertTrue(s.favoriteTransfersCategoryDesc(2).contains("2"))
        }
    }

    private fun makeTransitLeg(
        tripId: String,
        route: String,
        headsign: String,
        fromStopId: String,
        fromName: String,
        toStopId: String,
        toName: String,
        startSec: Int,
        endSec: Int
    ): JourneyLeg.TransitLeg = JourneyLeg.TransitLeg(
        tripId = tripId,
        routeShortName = route,
        routeType = 0,
        routeColorHex = "#007A5E",
        headsign = headsign,
        shapeId = "SH_$route",
        delaySeconds = 0,
        stops = listOf(
            LegStop(fromStopId, fromName, "1", "A", 52.40, 16.90, startSec, startSec),
            LegStop(toStopId, toName, "1", "A", 52.43, 16.92, endSec, endSec)
        ),
        startTimeSec = startSec,
        endTimeSec = endSec
    )

    private fun makeJourney(id: String, legs: List<JourneyLeg>): TransitJourney {
        val transit = legs.filterIsInstance<JourneyLeg.TransitLeg>()
        return TransitJourney(
            id = id,
            legs = legs,
            departureTimeSec = legs.first().startTimeSec,
            arrivalTimeSec = legs.last().endTimeSec,
            transferCount = (transit.size - 1).coerceAtLeast(0),
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(legs),
            catchability = null
        )
    }
}
