package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.model.TransportMode

class GeneralizedCostAndNightRoutingTest {

    @Test
    fun preferredTramBreaksTiesWithoutJumpingAheadOfEarlierBuses() {
        fun bus(id: String, dep: Int) = buildTwoStopTripJourney(
            id, id, "S", 52.403, 300, 240, dep, dep + 900, pekaPln = 4.0
        )
        val early = bus("early", sec(19, 59))
        val same = bus("same", sec(20, 22))
        val late = bus("late", sec(20, 42))
        val tram = same.copy(id = "tram", legs = same.legs.map {
            if (it is JourneyLeg.TransitLeg) it.copy(routeType = 0) else it
        })
        val settings = TripSettings(preferredTransport = TransportMode.TRAM)
        val sorted = GeneralizedCostRanker.sortChronologically(listOf(late, same, tram, early), settings)
        assertEquals(listOf("early", "tram", "same", "late"), sorted.map { it.id })
        assertTrue(settings.isLineAllowed(3, "703"))
        assertEquals(2.0, GeneralizedCostRanker.score(tram, TripSettings()) -
            GeneralizedCostRanker.score(tram, settings), 0.001)
    }

    @Test
    fun longerApproachCanReplaceTwoTransfers() {
        val settings = TripSettings(maxAccessWalkMinutes = 24, routePreference = RoutePreference.FEWER_TRANSFERS)
        assertEquals(1440, settings.effectiveAccessWalkDurationLimitSec())
        assertEquals(1800, settings.copy(maxAccessWalkMinutes = 40).effectiveAccessWalkDurationLimitSec())
        val direct = buildTwoStopTripJourney(
            "direct", "D", "S", 52.41, 1600, 1440, sec(12, 24), sec(12, 36), pekaPln = 4.0
        )
        val transfers = buildTwoStopTripJourney(
            "transfer", "T", "S", 52.401, 100, 120, sec(12, 2), sec(12, 31), pekaPln = 4.0
        ).copy(transferCount = 2)
        assertTrue(GeneralizedCostRanker.score(direct, settings) < GeneralizedCostRanker.score(transfers, settings))
    }

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun ticket(pricePln: Double, pekaPln: Double = pricePln): TicketRecommendation = TicketRecommendation(
        pureDurationMinutes = 15,
        delayMinutes = 0,
        bufferMinutes = 5,
        totalEstimatedMinutes = 20,
        recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first().copy(
            pricePln = pricePln,
            pricePlnZonesAbcd = pricePln
        ),
        tightFitWarning = null,
        totalStopsPassed = 4,
        pekaCostPln = pekaPln,
        cheapestChoice = CheapestTicketChoice.PEKA_TPORTMONETKA,
        savingsPln = (pricePln - pekaPln).coerceAtLeast(0.0),
        zones = listOf("A")
    )

    private fun buildTwoStopTripJourney(
        id: String,
        tripId: String,
        boardStopId: String,
        boardLat: Double,
        walkDistM: Int,
        walkSec: Int,
        boardDepSec: Int,
        arrSec: Int,
        pekaPln: Double,
        transferCount: Int = 0
    ): TransitJourney {
        val walkOrigin = JourneyLeg.WalkLeg(
            fromName = "Origin",
            toStopId = boardStopId,
            toName = "Stop $boardStopId",
            fromLat = 52.4000,
            fromLon = 16.9000,
            toLat = boardLat,
            toLon = 16.9000,
            distanceMeters = walkDistM,
            startTimeSec = boardDepSec - walkSec,
            endTimeSec = boardDepSec
        )
        val leg = JourneyLeg.TransitLeg(
            tripId = tripId,
            routeShortName = "703",
            routeType = 3,
            routeColorHex = null,
            headsign = "Górczyn",
            shapeId = "SH_703",
            delaySeconds = 0,
            stops = listOf(
                LegStop(boardStopId, "Stop $boardStopId", "1", "A", boardLat, 16.9000, boardDepSec, boardDepSec),
                LegStop("DEST", "Górczyn", "1", "A", 52.4500, 16.9000, arrSec, arrSec)
            ),
            startTimeSec = boardDepSec,
            endTimeSec = arrSec
        )
        return TransitJourney(
            id = id,
            legs = listOf(walkOrigin, leg),
            departureTimeSec = boardDepSec - walkSec,
            arrivalTimeSec = arrSec,
            transferCount = transferCount,
            ticketRecommendation = ticket(pricePln = 4.0, pekaPln = pekaPln),
            catchability = null
        )
    }

    @Test
    fun generalizedCostWeightsAndPricePenaltyBalanceWalkVersusSavings() {
        // 1. Small PEKA savings (0.35 zł) must NEVER justify 5 min extra walking
        val nearBoard = buildTwoStopTripJourney(
            id = "near", tripId = "T703", boardStopId = "S1", boardLat = 52.403,
            walkDistM = 300, walkSec = 4 * 60, boardDepSec = sec(10, 10), arrSec = sec(10, 25),
            pekaPln = 3.20
        )
        val walkAheadCheaper = buildTwoStopTripJourney(
            id = "far", tripId = "T703", boardStopId = "S2", boardLat = 52.407,
            walkDistM = 700, walkSec = 9 * 60, boardDepSec = sec(10, 12), arrSec = sec(10, 25),
            pekaPln = 2.85
        )
        assertTrue(
            GeneralizedCostRanker.computeGeneralizedCost(nearBoard, RoutePreference.BEST) <
                GeneralizedCostRanker.computeGeneralizedCost(walkAheadCheaper, RoutePreference.BEST)
        )

        // 2. Large fare difference (4.00 zł vs 8.40 zł = +6.60 pts) outweighs a 2-min in-vehicle edge
        val expensive = nearBoard.copy(id = "exp", ticketRecommendation = ticket(pricePln = 8.40, pekaPln = 8.40))
        val cheap = nearBoard.copy(
            id = "cheap",
            arrivalTimeSec = sec(10, 27),
            ticketRecommendation = ticket(pricePln = 4.00, pekaPln = 4.00)
        )
        assertTrue(
            GeneralizedCostRanker.computeGeneralizedCost(cheap, RoutePreference.BEST) <
                GeneralizedCostRanker.computeGeneralizedCost(expensive, RoutePreference.BEST)
        )
    }

    @Test
    fun antiWalkAheadDropsSameTripLongerWalk_unlessNearStopMissed() {
        val near = buildTwoStopTripJourney(
            id = "near", tripId = "T703", boardStopId = "NEAR", boardLat = 52.4108,
            walkDistM = 1200, walkSec = 4 * 60, boardDepSec = sec(6, 45), arrSec = sec(7, 0),
            pekaPln = 3.40
        )
        val farCheaper = buildTwoStopTripJourney(
            id = "far", tripId = "T703", boardStopId = "FAR", boardLat = 52.4144,
            walkDistM = 1600, walkSec = 9 * 60, boardDepSec = sec(6, 41), arrSec = sec(7, 0),
            pekaPln = 2.80
        )

        val pruned = GeneralizedCostRanker.pruneWalkAheadSameTrip(listOf(farCheaper, near))
        assertEquals(listOf("near"), pruned.map { it.id })

        // Exception: when near stop isn't reachable (only far candidate exists), far candidate is kept
        val keptOnlyFar = GeneralizedCostRanker.pruneWalkAheadSameTrip(listOf(farCheaper))
        assertEquals(listOf("far"), keptOnlyFar.map { it.id })
    }

    @Test
    fun raptorEngineBoardsAt1200mIdealStopInsteadOfWalking1600mToEarlierStop() {
        // Screenshot 3 regression test:
        // Origin at (52.4000, 16.9000).
        // Bus 703 stops at STOP_1600 (~1600m away, departs 06:41) -> STOP_1200 (~1200m away, departs 06:45) -> DEST.
        // Default daytime maxOriginWalkMeters = 1200 -> reaches STOP_1200 directly cleanly without walking 1600m!
        val originLat = 52.4000
        val originLon = 16.9000
        val lat1200 = 52.4106 // ~1180m north
        val lat1600 = 52.4144 // ~1600m north
        val latDest = 52.4500

        val schedule = buildSinglePatternSchedule(
            stopIds = arrayOf("STOP_1600", "STOP_1200", "DEST"),
            stopNames = arrayOf("Farther Earlier", "Ideal Closer", "Górczyn"),
            stopLats = doubleArrayOf(lat1600, lat1200, latDest),
            stopLons = doubleArrayOf(originLon, originLon, originLon),
            routeShortName = "703",
            tripDepartures = listOf(intArrayOf(sec(6, 41), sec(6, 45), sec(7, 0)))
        )

        val results = RaptorEngine().searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = "DEST",
            departureTimeSec = sec(6, 15),
            tripSettings = TripSettings()
        )
        assertTrue(results.isNotEmpty())
        val chosenBoardStop = results.first().transitLegs.first().boardingStop.stopId
        assertEquals("Must pick closer 1200m stop rather than 1600m earlier stop", "STOP_1200", chosenBoardStop)
    }

    @Test
    fun adaptiveDayNightWalkRadiusAndLongWalkAntiSpamWorkAsExpected() {
        assertTrue(RoutingConfig.isNightWalkWindowSec(sec(22, 0)))
        assertTrue(RoutingConfig.isNightWalkWindowSec(sec(23, 45)))
        assertTrue(RoutingConfig.isNightWalkWindowSec(sec(2, 30)))
        assertTrue(RoutingConfig.isNightWalkWindowSec(sec(4, 59)))
        assertFalse(RoutingConfig.isNightWalkWindowSec(sec(5, 0)))
        assertFalse(RoutingConfig.isNightWalkWindowSec(sec(14, 0)))
        assertFalse(RoutingConfig.isNightWalkWindowSec(sec(21, 59)))

        // Long-walk anti-spam in daytime when >= 2 fast nearby routes <= 500m exist
        val nearby1 = buildTwoStopTripJourney(
            id = "near1", tripId = "T1", boardStopId = "N1", boardLat = 52.402,
            walkDistM = 250, walkSec = 4 * 60, boardDepSec = sec(12, 10), arrSec = sec(12, 30), pekaPln = 3.20
        )
        val nearby2 = buildTwoStopTripJourney(
            id = "near2", tripId = "T2", boardStopId = "N2", boardLat = 52.403,
            walkDistM = 350, walkSec = 5 * 60, boardDepSec = sec(12, 15), arrSec = sec(12, 35), pekaPln = 3.20
        )
        val longWalkMarginal = buildTwoStopTripJourney(
            id = "longMarginal", tripId = "T3", boardStopId = "L1", boardLat = 52.411,
            walkDistM = 1150, walkSec = 17 * 60, boardDepSec = sec(12, 17), arrSec = sec(12, 25), pekaPln = 3.00
        )
        val longWalkMuchFaster = buildTwoStopTripJourney(
            id = "longFast", tripId = "T4", boardStopId = "L2", boardLat = 52.411,
            walkDistM = 1150, walkSec = 16 * 60, boardDepSec = sec(12, 16), arrSec = sec(12, 19), pekaPln = 3.00
        )

        val dayFiltered = GeneralizedCostRanker.filterLongWalkWhenNearbyAvailable(
            journeys = listOf(nearby1, nearby2, longWalkMarginal, longWalkMuchFaster),
            isNightWindow = false
        )
        assertFalse("Marginal 17-min walk saving only 5 min must be suppressed by day", dayFiltered.any { it.id == "longMarginal" })
        assertTrue("16-min walk saving 11 min (> 8 min) must be preserved", dayFiltered.any { it.id == "longFast" })

        val nightKept = GeneralizedCostRanker.filterLongWalkWhenNearbyAvailable(
            journeys = listOf(nearby1, nearby2, longWalkMarginal),
            isNightWindow = true
        )
        assertTrue("Night window never suppresses long walk options", nightKept.any { it.id == "longMarginal" })

        // Night mode (23:30) finds stop at ~2100m using 2400m adaptive radius
        val nightStopLat = 52.4189 // ~2100m north of 52.4000
        val nightSchedule = buildSinglePatternSchedule(
            stopIds = arrayOf("NIGHT_250", "DEST"),
            stopNames = arrayOf("Night Bus Stop", "Rondo"),
            stopLats = doubleArrayOf(nightStopLat, 52.4500),
            stopLons = doubleArrayOf(16.9000, 16.9000),
            routeShortName = "250",
            tripDepartures = listOf(intArrayOf(sec(23, 59), sec(24, 15)))
        )
        val nightResults = RaptorEngine().searchUpcomingJourneys(
            data = nightSchedule,
            originStopId = null,
            originLat = 52.4000,
            originLon = 16.9000,
            targetStopId = "DEST",
            departureTimeSec = sec(23, 25),
            tripSettings = TripSettings()
        )
        assertTrue("Night mode 22:00-05:00 must reach 2100m night stop", nightResults.isNotEmpty())
        assertEquals("NIGHT_250", nightResults.first().transitLegs.first().boardingStop.stopId)
    }

    @Test
    fun searchEarlierJourneysSpansFourHourNightGapInsteadOfReturningEmpty() {
        // Screenshot 1 regression test:
        // Trips at 00:39, 05:11, 05:16, 05:28.
        // Searching earlier before 05:11 must scan across the 01:00–05:00 night gap and find 00:39!
        val schedule = buildSinglePatternSchedule(
            stopIds = arrayOf("ORIG", "DEST"),
            stopNames = arrayOf("Uniwersytet Przyrodniczy", "Dworzec Zachodni"),
            stopLats = doubleArrayOf(52.4260, 52.4040),
            stopLons = doubleArrayOf(16.9000, 16.9120),
            routeShortName = "216",
            tripDepartures = listOf(
                intArrayOf(sec(0, 39), sec(0, 51)),
                intArrayOf(sec(5, 11), sec(5, 23)),
                intArrayOf(sec(5, 16), sec(5, 28)),
                intArrayOf(sec(5, 28), sec(5, 42))
            )
        )

        val earlier = RaptorEngine().searchEarlierJourneys(
            data = schedule,
            originStopId = "ORIG",
            originLat = 52.4260,
            originLon = 16.9000,
            targetStopId = "DEST",
            beforeDepartureSec = sec(5, 11),
            tripSettings = TripSettings(),
            limit = 5
        )
        assertTrue("Must bridge 4.5-hour gap down to 00:39 instead of returning empty", earlier.isNotEmpty())
        assertEquals(sec(0, 39), earlier.first().transitDepartureTimeSec)
    }

    @Test
    fun strictChronologicalSortingOrdersByActualDepartureAndUsesGeneralizedCostOnlyForSameMinuteTies() {
        // Bug 1 regression: 13:07 (cheaper/faster) must NEVER jump ahead of 13:02,
        // and 13:22 must NEVER jump ahead of 13:17. Only same-minute ties use GeneralizedCost.
        val j1302 = buildTwoStopTripJourney(
            id = "j1302", tripId = "T1", boardStopId = "S1", boardLat = 52.403,
            walkDistM = 300, walkSec = 4 * 60, boardDepSec = sec(13, 2), arrSec = sec(13, 28),
            pekaPln = 4.00
        )
        val j1307CheaperFaster = buildTwoStopTripJourney(
            id = "j1307", tripId = "T2", boardStopId = "S1", boardLat = 52.403,
            walkDistM = 300, walkSec = 4 * 60, boardDepSec = sec(13, 7), arrSec = sec(13, 25),
            pekaPln = 2.80
        )
        val j1307Slower = buildTwoStopTripJourney(
            id = "j1307_slow", tripId = "T3", boardStopId = "S1", boardLat = 52.403,
            walkDistM = 600, walkSec = 8 * 60, boardDepSec = sec(13, 7, 30), arrSec = sec(13, 33),
            pekaPln = 4.00
        )
        val j1317 = buildTwoStopTripJourney(
            id = "j1317", tripId = "T4", boardStopId = "S1", boardLat = 52.403,
            walkDistM = 300, walkSec = 4 * 60, boardDepSec = sec(13, 17), arrSec = sec(13, 42),
            pekaPln = 4.00
        )
        val j1322Faster = buildTwoStopTripJourney(
            id = "j1322", tripId = "T5", boardStopId = "S1", boardLat = 52.403,
            walkDistM = 300, walkSec = 4 * 60, boardDepSec = sec(13, 22), arrSec = sec(13, 40),
            pekaPln = 2.80
        )

        val sorted = GeneralizedCostRanker.sortChronologically(
            journeys = listOf(j1322Faster, j1307Slower, j1307CheaperFaster, j1317, j1302),
            settings = TripSettings()
        )
        assertEquals(
            listOf("j1302", "j1307", "j1307_slow", "j1317", "j1322"),
            sorted.map { it.id }
        )

        // GTFS-RT delay shifts j1302 (+8 min -> 13:10), so it must move AFTER 13:07
        val sortedWithRtDelay = GeneralizedCostRanker.sortChronologically(
            journeys = listOf(j1302, j1307CheaperFaster, j1317),
            settings = TripSettings(),
            delayLookup = { tripId, _ -> if (tripId == "T1") 8 * 60 else 0 }
        )
        assertEquals(
            listOf("j1307", "j1302", "j1317"),
            sortedWithRtDelay.map { it.id }
        )
    }

    @Test
    fun longWalkFilterUses25MinuteArrivalWindowAndKeepsGapAlternatives() {
        // Bug 2 regression: nearby stop has buses at 10:03 (arr 10:35) and 11:28 (arr 12:00).
        // Neighboring stops 703/707 with 17-min walk arriving in the free window (11:05, 11:25)
        // must be preserved instead of being globally wiped out by the 10:03 arrival.
        val nearbyEarly = buildTwoStopTripJourney(
            id = "near_1003", tripId = "N1", boardStopId = "N", boardLat = 52.402,
            walkDistM = 250, walkSec = 4 * 60, boardDepSec = sec(10, 3), arrSec = sec(10, 35), pekaPln = 3.20
        )
        val nearbyLate = buildTwoStopTripJourney(
            id = "near_1128", tripId = "N2", boardStopId = "N", boardLat = 52.402,
            walkDistM = 250, walkSec = 4 * 60, boardDepSec = sec(11, 28), arrSec = sec(12, 0), pekaPln = 3.20
        )
        val alt703InGap = buildTwoStopTripJourney(
            id = "703_gap", tripId = "T703_A", boardStopId = "FAR1", boardLat = 52.410,
            walkDistM = 1150, walkSec = 17 * 60, boardDepSec = sec(10, 35), arrSec = sec(11, 5), pekaPln = 3.20
        )
        val alt707InGap = buildTwoStopTripJourney(
            id = "707_gap", tripId = "T707_A", boardStopId = "FAR2", boardLat = 52.410,
            walkDistM = 1180, walkSec = 18 * 60, boardDepSec = sec(10, 55), arrSec = sec(11, 25), pekaPln = 3.20
        )
        val redundantNear1035 = buildTwoStopTripJourney(
            id = "703_redundant", tripId = "T703_R", boardStopId = "FAR1", boardLat = 52.410,
            walkDistM = 1150, walkSec = 17 * 60, boardDepSec = sec(10, 10), arrSec = sec(10, 40), pekaPln = 3.20
        )

        val kept = GeneralizedCostRanker.filterLongWalkWhenNearbyAvailable(
            journeys = listOf(nearbyEarly, redundantNear1035, alt703InGap, alt707InGap, nearbyLate),
            isNightWindow = false
        )
        val ids = kept.map { it.id }.toSet()
        assertTrue("703 in free gap must be preserved", "703_gap" in ids)
        assertTrue("707 in free gap must be preserved", "707_gap" in ids)
        assertFalse("Redundant long walk within 25-min arrival window of 10:35 must be suppressed", "703_redundant" in ids)
    }

    @Test
    fun sameTripNearerStopRuleUnconditionallyDeletesFartherStopUnlessMissed() {
        // Bug 3 regression: Magazynowa (closer, catchable) vs Nowa (400m farther, same tripId)
        // must unconditionally drop Nowa even with different downstream arrival/transfer count.
        val magazynowa = buildTwoStopTripJourney(
            id = "magazynowa", tripId = "T703_1", boardStopId = "MAG", boardLat = 52.406,
            walkDistM = 600, walkSec = 9 * 60, boardDepSec = sec(8, 15), arrSec = sec(8, 42),
            pekaPln = 3.40, transferCount = 1
        ).copy(
            catchability = pl.poznan.pyrtransit.domain.model.CatchabilityInfo(
                walkDistanceMeters = 600, walkTimeSeconds = 9 * 60,
                secondsUntilDeparture = 12 * 60, marginSeconds = 3 * 60,
                status = pl.poznan.pyrtransit.domain.model.CatchabilityStatus.COMFORTABLE
            )
        )
        val nowa = buildTwoStopTripJourney(
            id = "nowa", tripId = "T703_1", boardStopId = "NOWA", boardLat = 52.4096,
            walkDistM = 1000, walkSec = 15 * 60, boardDepSec = sec(8, 12), arrSec = sec(8, 39),
            pekaPln = 3.00, transferCount = 0
        ).copy(
            catchability = pl.poznan.pyrtransit.domain.model.CatchabilityInfo(
                walkDistanceMeters = 1000, walkTimeSeconds = 15 * 60,
                secondsUntilDeparture = 16 * 60, marginSeconds = 60,
                status = pl.poznan.pyrtransit.domain.model.CatchabilityStatus.HURRY
            )
        )

        val pruned = GeneralizedCostRanker.pruneWalkAheadSameTrip(listOf(nowa, magazynowa))
        assertEquals(listOf("magazynowa"), pruned.map { it.id })

        // Exception: when Magazynowa is missed (marginSeconds < 0), farther downstream stop is preserved
        val missedMagazynowa = magazynowa.copy(
            catchability = magazynowa.catchability!!.copy(
                marginSeconds = -60,
                status = pl.poznan.pyrtransit.domain.model.CatchabilityStatus.TOO_TIGHT
            )
        )
        val keptWhenMissed = GeneralizedCostRanker.pruneWalkAheadSameTrip(listOf(nowa, missedMagazynowa))
        assertTrue("Downstream farther stop must stay when closer stop is missed", keptWhenMissed.any { it.id == "nowa" })
    }

    @Test
    fun nightWalkRadiusIsCappedAt2300MetersAndTitleIsCompactPolish() {
        // Bug 4 regression: night radius is 2300m (cuts off 2350m/3300m stops, keeps 2100m stops)
        assertEquals(2300.0, RoutingConfig.NIGHT_MAX_WALK_METERS, 0.01)
        assertEquals(2300.0, RoutingConfig.NIGHT_WALK_ONLY_MAX_METERS, 0.01)

        val originLat = 52.4000
        val originLon = 16.9000
        val latNear2000 = 52.4180 // ~2000m north (<= 2300m)
        val latFar2600 = 52.4234  // ~2600m north (> 2300m)
        val schedule = buildSinglePatternSchedule(
            stopIds = arrayOf("STOP_FAR_LUBON", "STOP_NEAR_NIGHT", "DEST"),
            stopNames = arrayOf("Luboń Far", "Komorniki Night", "Rondo"),
            stopLats = doubleArrayOf(latFar2600, latNear2000, 52.4500),
            stopLons = doubleArrayOf(originLon, originLon, originLon),
            routeShortName = "250",
            tripDepartures = listOf(intArrayOf(sec(23, 45), sec(23, 55), sec(24, 15)))
        )
        val results = RaptorEngine().searchUpcomingJourneys(
            data = schedule,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = "DEST",
            departureTimeSec = sec(23, 15),
            tripSettings = TripSettings()
        )
        assertTrue(results.isNotEmpty())
        assertEquals("STOP_NEAR_NIGHT", results.first().transitLegs.first().boardingStop.stopId)

        // Bug 6 regression: Polish RouteDetails TopAppBar title is compact "Szczegóły trasy"
        val plStrings = pl.poznan.pyrtransit.ui.localization.stringsFor(pl.poznan.pyrtransit.domain.model.AppLanguage.PL)
        assertEquals("Szczegóły trasy", plStrings.mapAndDetailsTitle)
    }

    private fun buildSinglePatternSchedule(
        stopIds: Array<String>,
        stopNames: Array<String>,
        stopLats: DoubleArray,
        stopLons: DoubleArray,
        routeShortName: String,
        tripDepartures: List<IntArray>
    ): RaptorSchedule {
        val stopCount = stopIds.size
        val tripCount = tripDepartures.size
        val idToIdx = stopIds.withIndex().associate { (i, id) -> id to i }
        val byName = stopNames.withIndex().associate { (i, n) -> RaptorData.normalizeStopName(n) to intArrayOf(i) }
        return object : RaptorSchedule {
            override val serviceDateYyyymmdd = 20261209
            override val stopCount = stopCount
            override val patternCount = 1
            override val tripCount = tripCount
            override val stopIds = stopIds
            override val stopNames = stopNames
            override val stopLats = stopLats
            override val stopLons = stopLons
            override val stopZones = Array(stopCount) { "A" }
            override val stopPlatforms = Array(stopCount) { "1" }
            override val stopIdToIndex = idToIdx
            override val stopIndicesByNormalizedName = byName
            override val stopGroupIds = IntArray(stopCount) { it }
            override val stopIsRail = BooleanArray(stopCount) { false }
            override val stopSameHubCrossModalMinTransferSec = IntArray(stopCount) { 0 }
            override val patternRouteShortName = arrayOf(routeShortName)
            override val patternRouteType = intArrayOf(3)
            override val patternRouteColor = arrayOf<String?>(null)
            override val patternHeadsign = arrayOf(stopNames.last())
            override val hasOvernightTrips = false

            override fun patternShapeId(patternIdx: Int) = "SH_$routeShortName"
            override fun patternStopCount(patternIdx: Int) = stopCount
            override fun patternStopAt(patternIdx: Int, pos: Int) = pos
            override fun patternTripStart(patternIdx: Int) = 0
            override fun patternTripEnd(patternIdx: Int) = tripCount
            override fun tripId(tripIdx: Int) = "T_${routeShortName}_$tripIdx"
            override fun tripShapeId(tripIdx: Int) = "SH_$routeShortName"
            override fun tripPatternIndex(tripIdx: Int) = 0
            override fun tripWheelchairAccessible(tripIdx: Int) = 1
            override fun tripFirstDepartureSec(tripIdx: Int) = tripDepartures[tripIdx][0]
            override fun tripArrivalAt(tripIdx: Int, pos: Int) = tripDepartures[tripIdx][pos]
            override fun tripDepartureAt(tripIdx: Int, pos: Int) = tripDepartures[tripIdx][pos]
            override fun tripIsOnDemandAt(tripIdx: Int, pos: Int) = false
            override fun tripCanBoardAt(tripIdx: Int, pos: Int) = true
            override fun tripCanAlightAt(tripIdx: Int, pos: Int) = true
            override fun isTripActiveOnTargetDay(tripIdx: Int) = true
            override fun isTripActiveOnPrevDay(tripIdx: Int) = false
            override fun stopPatternStart(stopIdx: Int) = stopIdx
            override fun stopPatternEnd(stopIdx: Int) = stopIdx + 1
            override fun stopPatternAt(k: Int) = 0
            override fun stopPatternPosAt(k: Int) = k
            override fun footpathStart(stopIdx: Int) = 0
            override fun footpathEnd(stopIdx: Int) = 0
            override fun footpathToStopAt(k: Int) = 0
            override fun footpathWalkSecAt(k: Int) = 0
            override fun footpathDistanceMetersAt(k: Int) = 0
            override fun footpathHubMinTransferSecAt(k: Int) = 0
            override fun findTripIndex(tripId: String) = -1
            override fun findSiblingStopIndices(stopId: String) =
                idToIdx[stopId]?.let { intArrayOf(it) } ?: IntArray(0)
            override fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double): List<Pair<Int, Double>> {
                val hits = ArrayList<Pair<Int, Double>>()
                for (i in 0 until stopCount) {
                    val d = pl.poznan.pyrtransit.data.gtfs.GeoUtils.fastFlatDistanceMeters(lat, lon, stopLats[i], stopLons[i])
                    if (d <= maxMeters) hits.add(i to d)
                }
                return hits
            }
            override fun resolveTripDelayArray(tripDelays: Map<String, Int>): IntArray? = null
        }
    }
}
