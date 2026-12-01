package pl.poznan.pyrtransit.domain.tariff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop

class ZtmTicketCalculatorTest {

    @Test
    fun bufferCheck_13minPureBecomes18minAndRecommends45minTicket() {
        val rec = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 13,
            delayMinutes = 0,
            totalStopsPassed = 6,
            zones = setOf("A")
        )

        assertEquals(18, rec.totalEstimatedMinutes)
        assertEquals("t45", rec.recommendedTimeTicket.id)
        assertEquals(7.00, rec.recommendedTimeTicketPricePln, 0.001)
        assertNotNull("Должно быть предупреждение, что 15-минутный билет впритык", rec.tightFitWarning)
        assertTrue(rec.tightFitWarning!!.contains("15 мин"))
        assertTrue(rec.tightFitWarning!!.contains("45 мин"))
    }

    @Test
    fun bufferCheck_10minPureNoDelayFits15minTicketWithoutWarning() {
        val rec = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 10,
            delayMinutes = 0,
            totalStopsPassed = 4,
            zones = setOf("A")
        )

        assertEquals(15, rec.totalEstimatedMinutes)
        assertEquals("t15", rec.recommendedTimeTicket.id)
        assertEquals(5.00, rec.recommendedTimeTicketPricePln, 0.001)
        assertNull("При 10 + 5 = 15 мин предупреждения быть не должно", rec.tightFitWarning)
    }

    @Test
    fun delayPushes10minTripOver15minThreshold() {
        val rec = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 10,
            delayMinutes = 3,
            totalStopsPassed = 5,
            zones = setOf("A")
        )

        assertEquals(18, rec.totalEstimatedMinutes)
        assertEquals("t45", rec.recommendedTimeTicket.id)
        assertEquals(7.00, rec.recommendedTimeTicketPricePln, 0.001)
        assertNotNull(rec.tightFitWarning)
        assertTrue(rec.tightFitWarning!!.contains("+3 мин"))
    }

    @Test
    fun shortTermTickets_24hAnd7dDependOnZonesAndUlgowy() {
        val over90ZoneA = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 95,
            delayMinutes = 0,
            totalStopsPassed = 30,
            zones = setOf("A")
        )
        assertEquals("t24h", over90ZoneA.recommendedTimeTicket.id)
        assertEquals(18.00, over90ZoneA.recommendedTimeTicketPricePln, 0.001)

        val over90ZonesAb = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 95,
            delayMinutes = 0,
            totalStopsPassed = 30,
            zones = setOf("A", "B")
        )
        assertEquals("t24h", over90ZonesAb.recommendedTimeTicket.id)
        assertEquals(24.00, over90ZonesAb.recommendedTimeTicketPricePln, 0.001)

        val t24h = ZtmTariffConfig.SHORT_TERM_TICKETS.first { it.id == "t24h" }
        assertEquals(9.00, t24h.priceFor(isUlgowy = true, requiresAbcdZones = false), 0.001)
        assertEquals(12.00, t24h.priceFor(isUlgowy = true, requiresAbcdZones = true), 0.001)

        val t7d = ZtmTariffConfig.SHORT_TERM_TICKETS.first { it.id == "t7d" }
        assertEquals(59.00, t7d.priceFor(isUlgowy = false, requiresAbcdZones = false), 0.001)
        assertEquals(29.50, t7d.priceFor(isUlgowy = true, requiresAbcdZones = false), 0.001)
        assertEquals(94.00, t7d.priceFor(isUlgowy = false, requiresAbcdZones = true), 0.001)
        assertEquals(47.00, t7d.priceFor(isUlgowy = true, requiresAbcdZones = true), 0.001)
    }

    @Test
    fun pekaDegressivePricing_matchesOfficialZtmStopTiers() {
        // Normalny
        assertEquals(0.86, ZtmTariffConfig.calculatePekaCostPln(1), 0.001)
        assertEquals(1.58, ZtmTariffConfig.calculatePekaCostPln(2), 0.001)
        assertEquals(2.30, ZtmTariffConfig.calculatePekaCostPln(3), 0.001)
        assertEquals(2.78, ZtmTariffConfig.calculatePekaCostPln(4), 0.001)
        assertEquals(3.26, ZtmTariffConfig.calculatePekaCostPln(5), 0.001)
        assertEquals(3.48, ZtmTariffConfig.calculatePekaCostPln(6), 0.001)
        assertEquals(3.70, ZtmTariffConfig.calculatePekaCostPln(7), 0.001)
        assertEquals(3.80, ZtmTariffConfig.calculatePekaCostPln(8), 0.001)
        assertEquals(5.00, ZtmTariffConfig.calculatePekaCostPln(20), 0.001)
        assertEquals(5.06, ZtmTariffConfig.calculatePekaCostPln(21), 0.001)
        assertEquals(5.96, ZtmTariffConfig.calculatePekaCostPln(36), 0.001)

        // Ulgowy 50%
        assertEquals(0.43, ZtmTariffConfig.calculatePekaCostPln(1, isUlgowy = true), 0.001)
        assertEquals(0.79, ZtmTariffConfig.calculatePekaCostPln(2, isUlgowy = true), 0.001)
        assertEquals(1.15, ZtmTariffConfig.calculatePekaCostPln(3, isUlgowy = true), 0.001)
        assertEquals(1.39, ZtmTariffConfig.calculatePekaCostPln(4, isUlgowy = true), 0.001)
        assertEquals(1.63, ZtmTariffConfig.calculatePekaCostPln(5, isUlgowy = true), 0.001)
        assertEquals(1.74, ZtmTariffConfig.calculatePekaCostPln(6, isUlgowy = true), 0.001)
        assertEquals(1.85, ZtmTariffConfig.calculatePekaCostPln(7, isUlgowy = true), 0.001)
        assertEquals(1.90, ZtmTariffConfig.calculatePekaCostPln(8, isUlgowy = true), 0.001)
        assertEquals(2.50, ZtmTariffConfig.calculatePekaCostPln(20, isUlgowy = true), 0.001)
        assertEquals(2.53, ZtmTariffConfig.calculatePekaCostPln(21, isUlgowy = true), 0.001)
        assertEquals(2.98, ZtmTariffConfig.calculatePekaCostPln(36, isUlgowy = true), 0.001)
    }

    @Test
    fun comparison_highlightsPekaForShortTripAndTimeTicketForLongMultiTransferTrip() {
        // Короткая поездка: 5 остановок (PEKA = 3.26 zł) vs временной 15 мин (5.00 zł) -> выгоднее PEKA
        val shortRec = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 8,
            delayMinutes = 0,
            totalStopsPassed = 5,
            zones = setOf("A")
        )
        assertEquals(CheapestTicketChoice.PEKA_TPORTMONETKA, shortRec.cheapestChoice)
        assertEquals(3.26, shortRec.pekaCostPln, 0.001)

        // Поездка с пересадкой > 20 мин: 10 ост (4.00) + 10 ост (4.00) = 8.00 zł vs 45 мин (7.00 zł) -> выгоднее временной
        val longRec = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 35,
            delayMinutes = 0,
            totalStopsPassed = 20,
            zones = setOf("A", "B"),
            pekaStopGroups = listOf(10, 10)
        )
        assertEquals(8.00, longRec.pekaCostPln, 0.001)
        assertEquals(7.00, longRec.recommendedTimeTicketPricePln, 0.001)
        assertEquals(CheapestTicketChoice.TIME_TICKET, longRec.cheapestChoice)
        assertEquals("Зоны: A + B", longRec.zonesBadgeText)
    }

    @Test
    fun ulgowy50Percent_halvesTimeTicketsAndPekaAndRespects18And9PlnCaps() {
        // Обычный потолок tPortmonetka: при 300 остановках не превышает 18.00 zł
        assertEquals(18.00, ZtmTariffConfig.calculatePekaCostPln(300, isUlgowy = false), 0.001)
        // Льготный (Ulgowy 50%) потолок tPortmonetka: при 300 остановках не превышает 9.00 zł
        assertEquals(9.00, ZtmTariffConfig.calculatePekaCostPln(300, isUlgowy = true), 0.001)

        // 5 остановок: нормальный = 3.26 zł -> ulgowy = 1.63 zł; билет 15 мин: 5.00 zł -> 2.50 zł
        val ulgowyShort = ZtmTicketCalculator.calculate(
            pureTransitMinutes = 8,
            delayMinutes = 0,
            totalStopsPassed = 5,
            zones = setOf("A"),
            isUlgowy = true
        )
        assertTrue(ulgowyShort.isUlgowy)
        assertEquals(1.63, ulgowyShort.pekaCostPln, 0.001)
        assertEquals(2.50, ulgowyShort.recommendedTimeTicketPricePln, 0.001)
        assertEquals(CheapestTicketChoice.PEKA_TPORTMONETKA, ulgowyShort.cheapestChoice)
    }

    private fun makeLeg(
        id: String,
        stopCount: Int,
        startMin: Int,
        endMin: Int,
        routeType: Int = 3,
        boardStopName: String = "Stop 0",
        alightStopName: String = "Stop $stopCount",
        zoneId: String = "A"
    ): JourneyLeg.TransitLeg {
        val stops = (0..stopCount).map { idx ->
            val t = if (idx == stopCount) endMin * 60 else (startMin + idx) * 60
            val name = when (idx) {
                0 -> boardStopName
                stopCount -> alightStopName
                else -> "Stop $idx"
            }
            LegStop("S_${id}_$idx", name, "1", zoneId, 52.4, 16.9, t, t)
        }
        return JourneyLeg.TransitLeg(
            tripId = id,
            routeShortName = id,
            routeType = routeType,
            routeColorHex = null,
            headsign = "Test",
            shapeId = "",
            delaySeconds = 0,
            stops = stops,
            startTimeSec = startMin * 60,
            endTimeSec = endMin * 60
        )
    }

    @Test
    fun pekaTransferRule_continuesWithin20MinUpTo3TransfersAndResetsOver20MinOr4thTransfer() {
        // Пересадка ровно 15 мин (<= 20 мин): 6 + 4 = 10 остановок в одном непрерывном тарифе = 4.00 zł
        val continuous = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg("L1", stopCount = 6, startMin = 600, endMin = 610),
                makeLeg("L2", stopCount = 4, startMin = 625, endMin = 635)
            ),
            isUlgowy = false
        )
        assertEquals(listOf(10), continuous.pekaStopGroups)
        assertEquals(4.00, continuous.pekaCostPln, 0.001)

        // Пересадка 21 мин (> 20 мин): счётчик сбрасывается — 6 ост (3.48) + 4 ост (2.78) = 6.26 zł
        val split = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg("L1", stopCount = 6, startMin = 600, endMin = 610),
                makeLeg("L2", stopCount = 4, startMin = 631, endMin = 641)
            ),
            isUlgowy = false
        )
        assertEquals(listOf(6, 4), split.pekaStopGroups)
        assertEquals(6.26, split.pekaCostPln, 0.001)

        // Льготный (Ulgowy 50%) для пересадки > 20 мин: 1.74 + 1.39 = 3.13 zł
        val splitUlgowy = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg("L1", stopCount = 6, startMin = 600, endMin = 610),
                makeLeg("L2", stopCount = 4, startMin = 631, endMin = 641)
            ),
            isUlgowy = true
        )
        assertEquals(3.13, splitUlgowy.pekaCostPln, 0.001)

        // 4 пересадки (5 плеч) с интервалом 5 мин: первые 4 плеча (3 пересадки) суммируются, 5-е сбрасывается
        val fiveLegs = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg("L1", stopCount = 2, startMin = 600, endMin = 605),
                makeLeg("L2", stopCount = 2, startMin = 610, endMin = 615),
                makeLeg("L3", stopCount = 2, startMin = 620, endMin = 625),
                makeLeg("L4", stopCount = 2, startMin = 630, endMin = 635),
                makeLeg("L5", stopCount = 2, startMin = 640, endMin = 645)
            ),
            isUlgowy = false
        )
        assertEquals(listOf(8, 2), fiveLegs.pekaStopGroups)
        assertEquals(5.38, fiveLegs.pekaCostPln, 0.001) // 3.80 + 1.58
    }

    @Test
    fun railOnly_withinPoznanVsOutsidePoznan_hidesZtmPriceAndSetsCorrectPoznanFlag() {
        val railInPoznan = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg(
                    id = "PKM1",
                    stopCount = 3,
                    startMin = 600,
                    endMin = 615,
                    routeType = 2,
                    boardStopName = "Poznań Główny",
                    alightStopName = "Kiekrz"
                )
            )
        )
        assertTrue(railInPoznan.hasRailLeg)
        assertFalse(railInPoznan.hasZtmLegs)
        assertTrue(railInPoznan.isRailWithinPoznan)
        assertTrue(railInPoznan.showSeparateRailTicketOnlyInResults)
        assertEquals(0, railInPoznan.totalStopsPassed)
        assertEquals(0.0, railInPoznan.pekaCostPln, 0.001)

        val railOutsidePoznan = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg(
                    id = "REG",
                    stopCount = 4,
                    startMin = 600,
                    endMin = 620,
                    routeType = 2,
                    boardStopName = "Poznań Główny",
                    alightStopName = "Luboń k. Poznania"
                )
            )
        )
        assertTrue(railOutsidePoznan.hasRailLeg)
        assertFalse(railOutsidePoznan.hasZtmLegs)
        assertFalse(railOutsidePoznan.isRailWithinPoznan)
        assertTrue(railOutsidePoznan.showSeparateRailTicketOnlyInResults)
    }

    @Test
    fun mixedZtmAndRail_excludesRailStopsAndTimeFromZtmCalculation() {
        // Трамвай 12 (5 остановок, 10 мин) + поезд PKM2 (10 остановок, 15 мин) в пределах Познани
        val mixedInPoznan = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg(
                    id = "12",
                    stopCount = 5,
                    startMin = 600,
                    endMin = 610,
                    routeType = 0,
                    boardStopName = "Rondo Starołęka",
                    alightStopName = "Dworzec Zachodni"
                ),
                makeLeg(
                    id = "PKM2",
                    stopCount = 10,
                    startMin = 615,
                    endMin = 630,
                    routeType = 2,
                    boardStopName = "Poznań Główny",
                    alightStopName = "Poznań Wschód"
                )
            )
        )
        assertTrue(mixedInPoznan.hasRailLeg)
        assertTrue(mixedInPoznan.hasZtmLegs)
        assertTrue(mixedInPoznan.isRailWithinPoznan)
        assertTrue(mixedInPoznan.showSeparateRailTicketOnlyInResults)
        assertEquals(5, mixedInPoznan.totalStopsPassed)
        assertEquals(10, mixedInPoznan.pureDurationMinutes)
        assertEquals(3.26, mixedInPoznan.pekaCostPln, 0.001)
        assertEquals("t15", mixedInPoznan.recommendedTimeTicket.id)
        assertEquals(5.00, mixedInPoznan.recommendedTimeTicketPricePln, 0.001)
        assertEquals(CheapestTicketChoice.PEKA_TPORTMONETKA, mixedInPoznan.cheapestChoice)

        // Смешанный маршрут с поездом за пределы Познани (Puszczykowo): ZTM считается только по автобусу, но в списке показывается Bilet KW / POLREGIO
        val mixedOutside = ZtmTicketCalculator.calculateForLegs(
            listOf(
                makeLeg(
                    id = "171",
                    stopCount = 4,
                    startMin = 600,
                    endMin = 608,
                    routeType = 3
                ),
                makeLeg(
                    id = "KW",
                    stopCount = 6,
                    startMin = 615,
                    endMin = 635,
                    routeType = 2,
                    boardStopName = "Poznań Główny",
                    alightStopName = "Puszczykowo"
                )
            )
        )
        assertTrue(mixedOutside.hasRailLeg)
        assertTrue(mixedOutside.hasZtmLegs)
        assertFalse(mixedOutside.isRailWithinPoznan)
        assertTrue(mixedOutside.showSeparateRailTicketOnlyInResults)
        assertEquals(4, mixedOutside.totalStopsPassed)
        assertEquals(2.78, mixedOutside.pekaCostPln, 0.001)
    }

    @Test
    fun isRailLeg_recognizesAllPkmAndRailPrefixesAndRouteTypes100To117() {
        val pkm2AsBusType = makeLeg(id = "PKM2", stopCount = 2, startMin = 300, endMin = 310, routeType = 3)
        val prLine = makeLeg(id = "PR77", stopCount = 2, startMin = 300, endMin = 310, routeType = 3)
        val icLine = makeLeg(id = "IC123", stopCount = 2, startMin = 300, endMin = 310, routeType = 3)
        val tlkLine = makeLeg(id = "TLK45", stopCount = 2, startMin = 300, endMin = 310, routeType = 3)
        val extRailType = makeLeg(id = "S1", stopCount = 2, startMin = 300, endMin = 310, routeType = 106)
        val regularBus = makeLeg(id = "701", stopCount = 4, startMin = 300, endMin = 310, routeType = 3)

        assertTrue(ZtmTicketCalculator.isRailLeg(pkm2AsBusType))
        assertTrue(ZtmTicketCalculator.isRailLeg(prLine))
        assertTrue(ZtmTicketCalculator.isRailLeg(icLine))
        assertTrue(ZtmTicketCalculator.isRailLeg(tlkLine))
        assertTrue(ZtmTicketCalculator.isRailLeg(extRailType))
        assertTrue(ZtmTicketCalculator.isRailLeg(regularBus, agency = "Koleje Wielkopolskie"))
        assertFalse(ZtmTicketCalculator.isRailLeg(regularBus))
    }

    @Test
    fun limitVariantsPerFirstTrip_keepsAtMostTwoBestVariantsIncludingUrbanAndFastestRail() {
        val bus701 = makeLeg(id = "701", stopCount = 6, startMin = 245, endMin = 265, routeType = 3)
        val tram6 = makeLeg(id = "6", stopCount = 8, startMin = 270, endMin = 290, routeType = 0)
        val pkm2Fast = makeLeg(id = "PKM2", stopCount = 2, startMin = 270, endMin = 278, routeType = 2)
        val tram6AfterPkm = makeLeg(id = "6", stopCount = 3, startMin = 282, endMin = 288, routeType = 0)
        val bus911AfterPkm = makeLeg(id = "911", stopCount = 3, startMin = 282, endMin = 289, routeType = 3)
        val pkm3Slow = makeLeg(id = "PKM3", stopCount = 2, startMin = 270, endMin = 282, routeType = 2)
        val tram6AfterPkm3 = makeLeg(id = "6", stopCount = 3, startMin = 286, endMin = 292, routeType = 0)

        fun buildJourney(id: String, legs: List<JourneyLeg.TransitLeg>) =
            pl.poznan.pyrtransit.domain.model.TransitJourney(
                id = id,
                legs = legs,
                departureTimeSec = legs.first().startTimeSec,
                arrivalTimeSec = legs.last().endTimeSec,
                transferCount = legs.size - 1,
                ticketRecommendation = ZtmTicketCalculator.calculateForLegs(legs),
                catchability = null
            )

        val urban = buildJourney("j_urban", listOf(bus701, tram6))
        val rail1 = buildJourney("j_rail_pkm2_6", listOf(bus701, pkm2Fast, tram6AfterPkm))
        val rail2 = buildJourney("j_rail_pkm2_911", listOf(bus701, pkm2Fast, bus911AfterPkm))
        val rail3 = buildJourney("j_rail_pkm3_6", listOf(bus701, pkm3Slow, tram6AfterPkm3))

        val limited = pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker.limitVariantsPerFirstTrip(
            journeys = listOf(urban, rail1, rail2, rail3),
            settings = pl.poznan.pyrtransit.domain.model.TripSettings()
        )

        assertEquals(2, limited.size)
        assertTrue("Должен остаться городской вариант ZTM", limited.any { it.id == "j_urban" })
        assertTrue("Должен остаться самый быстрый ж/д вариант (PKM2 -> 6)", limited.any { it.id == "j_rail_pkm2_6" })
    }

    @Test
    fun railBetweenTwoZtmLegs_usesThroughTimeAndSplitsPekaOver20Min() {
        // 701 [04:05–04:22] (17 мин, 6 ост.) → PKM2 [04:28–04:55] (27 мин) → 6 [05:00–05:12] (12 мин, 5 ост.)
        val legs = listOf(
            makeLeg(
                id = "701",
                stopCount = 6,
                startMin = 4 * 60 + 5,
                endMin = 4 * 60 + 22,
                routeType = 3,
                boardStopName = "Kórnik",
                alightStopName = "Poznań Starołęka",
                zoneId = "A"
            ),
            makeLeg(
                id = "PKM2",
                stopCount = 4,
                startMin = 4 * 60 + 28,
                endMin = 4 * 60 + 55,
                routeType = 2,
                boardStopName = "Poznań Starołęka",
                alightStopName = "Poznań Główny",
                zoneId = "A"
            ),
            makeLeg(
                id = "6",
                stopCount = 5,
                startMin = 5 * 60,
                endMin = 5 * 60 + 12,
                routeType = 0,
                boardStopName = "Dworzec Zachodni",
                alightStopName = "Junikowo",
                zoneId = "A"
            )
        )

        val rec = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = false)
        assertTrue(rec.hasRailLeg)
        assertTrue(rec.hasZtmLegs)
        // Реальное сквозное время 04:05 -> 05:12 = 67 мин (НЕ 17 + 12 = 29 мин!)
        assertEquals(67, rec.pureDurationMinutes)
        assertEquals(72, rec.totalEstimatedMinutes)
        // 45-минутный билет сгорел бы в поезде; нужен единый Czasowy 90 min (9.00 zł < 2 × 7.00 = 14.00 zł)
        assertEquals("t90", rec.recommendedTimeTicket.id)
        assertFalse(rec.usesSplitTimeTickets)
        assertEquals(9.00, rec.recommendedTimeTicketPricePln, 0.001)
        // Разрыв между выходом из 701 (04:22) и входом в 6 (05:00) = 38 мин > 20 мин -> две отдельные поездки tPortmonetka
        assertEquals(11, rec.totalStopsPassed)
        assertEquals(listOf(6, 5), rec.pekaStopGroups)
        // 6 ост. (3.48) + 5 ост. (3.26) = 6.74 zł (а не непрерывные 11 ост. = 4.10 zł)
        assertEquals(6.74, rec.pekaCostPln, 0.001)
        assertEquals(CheapestTicketChoice.PEKA_TPORTMONETKA, rec.cheapestChoice)

        // Проверка Ulgowy 50% на том же маршруте: t90 = 4.50 zł, tPortmonetka = 1.74 + 1.63 = 3.37 zł
        val recUlgowy = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = true)
        assertEquals("t90", recUlgowy.recommendedTimeTicket.id)
        assertEquals(4.50, recUlgowy.recommendedTimeTicketPricePln, 0.001)
        assertEquals(listOf(6, 5), recUlgowy.pekaStopGroups)
        assertEquals(3.37, recUlgowy.pekaCostPln, 0.001)
    }

    @Test
    fun railBetweenTwoZtmLegs_prefersTwoSeparateTimeTicketsWhenCheaperThanSingle24hTicket() {
        // 171 [10:00–10:10] (10 мин, 4 ост.) → PKM2 [10:15–11:30] (75 мин) → 6 [11:35–11:45] (10 мин, 4 ост.)
        // Сквозное время = 105 мин (+5 буфер = 110 мин > 90 мин) -> один билет это 24h (18.00 zł),
        // но два отдельных билета 15 мин стоят 5.00 + 5.00 = 10.00 zł, что дешевле!
        val legs = listOf(
            makeLeg(id = "171", stopCount = 4, startMin = 600, endMin = 610, routeType = 3),
            makeLeg(
                id = "PKM2",
                stopCount = 8,
                startMin = 615,
                endMin = 690,
                routeType = 2,
                boardStopName = "Poznań Główny",
                alightStopName = "Gniezno"
            ),
            makeLeg(id = "6", stopCount = 4, startMin = 695, endMin = 705, routeType = 0)
        )

        val rec = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = false)
        assertEquals(105, rec.pureDurationMinutes)
        assertEquals(110, rec.totalEstimatedMinutes)
        assertTrue(rec.usesSplitTimeTickets)
        assertEquals(listOf("t15", "t15"), rec.splitTimeTickets.map { it.id })
        assertEquals(10.00, rec.recommendedTimeTicketPricePln, 0.001)
        assertNull(rec.tightFitWarning)
        assertEquals(listOf(4, 4), rec.pekaStopGroups)
        assertEquals(5.56, rec.pekaCostPln, 0.001) // 2.78 + 2.78

        // Ulgowy 50%: 2 × 2.50 = 5.00 zł (< 9.00 zł за 24h ulgowy)
        val recUlgowy = ZtmTicketCalculator.calculateForLegs(legs, isUlgowy = true)
        assertTrue(recUlgowy.usesSplitTimeTickets)
        assertEquals(5.00, recUlgowy.recommendedTimeTicketPricePln, 0.001)
        assertEquals(2.78, recUlgowy.pekaCostPln, 0.001)
    }
}
