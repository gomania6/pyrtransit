package pl.poznan.pyrtransit.ui.results

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.WalkingPace
import pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker
import java.time.LocalDate

class RouteResultsDateAndWalkConfigTest {

    private val dummyTicket = TicketRecommendation(
        pureDurationMinutes = 25,
        delayMinutes = 0,
        bufferMinutes = 5,
        totalEstimatedMinutes = 30,
        recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first(),
        tightFitWarning = null,
        totalStopsPassed = 10,
        pekaCostPln = 4.0,
        cheapestChoice = CheapestTicketChoice.PEKA_TPORTMONETKA,
        savingsPln = 1.0,
        zones = listOf("A", "B")
    )

    private fun stop(id: String, name: String, timeSec: Int) = LegStop(
        stopId = id,
        stopName = name,
        platformCode = "1",
        zoneId = "B",
        latitude = 52.34,
        longitude = 16.82,
        scheduledTimeSec = timeSec,
        effectiveTimeSec = timeSec
    )

    private fun makeBusJourneyWithFinalWalk(
        id: String,
        tripId: String,
        depSec: Int,
        alightSec: Int,
        alightStopName: String,
        finalWalkSec: Int,
        finalWalkMeters: Int,
        departureDate: LocalDate? = null
    ): TransitJourney {
        val busLeg = JourneyLeg.TransitLeg(
            tripId = tripId,
            routeShortName = "703",
            routeType = 3,
            routeColorHex = null,
            headsign = "Komorniki",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(
                stop("S_START", "Rondo Kaponiera", depSec),
                stop("S_END_$id", alightStopName, alightSec)
            ),
            startTimeSec = depSec,
            endTimeSec = alightSec
        )
        val walkLeg = JourneyLeg.WalkLeg(
            fromName = alightStopName,
            toStopId = "DEST_ADDR",
            toName = "ul. Fabianowska 144C, Komorniki",
            fromLat = 52.34,
            fromLon = 16.82,
            toLat = 52.342,
            toLon = 16.822,
            distanceMeters = finalWalkMeters,
            startTimeSec = alightSec,
            endTimeSec = alightSec + finalWalkSec
        )
        return TransitJourney(
            id = id,
            legs = listOf(busLeg, walkLeg),
            departureTimeSec = depSec,
            arrivalTimeSec = alightSec + finalWalkSec,
            transferCount = 0,
            ticketRecommendation = dummyTicket,
            catchability = null,
            departureDate = departureDate
        )
    }

    @Test
    fun routingConfig_walkingAndParetoParametersMatchUpdatedValues() {
        assertEquals(2.8, RoutingConfig.FINAL_WALK_WEIGHT, 0.0001)
        assertEquals(1.12, RoutingConfig.WALK_SPEED_MPS, 0.0001)
        assertEquals(0.92, WalkingPace.SLOW.speedMps, 0.0001)
        assertEquals(1.12, WalkingPace.NORMAL.speedMps, 0.0001)
        assertEquals(1.38, WalkingPace.FAST.speedMps, 0.0001)
        assertEquals(8, RoutingConfig.MAX_RESULTS_COUNT)
        assertEquals(3, RoutingConfig.PARETO_BAG_CAPACITY)
    }

    @Test
    fun generalizedCostAndTripDedup_preferRidingOneMoreStopToCloserSuburbanStop() {
        val depSec = 19 * 3600 + 25 * 60
        // Высадка на предыдущей остановке Komorniki/Nowa: короче на 2 мин в автобусе, но 6 мин пешком (415 м)
        val alightEarlyNowa = makeBusJourneyWithFinalWalk(
            id = "nowa",
            tripId = "trip_703_1925",
            depSec = depSec,
            alightSec = depSec + 24 * 60,
            alightStopName = "Komorniki/Nowa",
            finalWalkSec = 6 * 60,
            finalWalkMeters = 415
        )
        // Доезд до ближней Komorniki/Magazynowa: +2 мин в автобусе, но только 2 мин пешком (140 м),
        // и даже если фактическое время прибытия на 30 с позже, взвешенный штраф FINAL_WALK_WEIGHT = 2.8
        // должен предпочесть ближнюю остановку.
        val alightCloserMagazynowa = makeBusJourneyWithFinalWalk(
            id = "magazynowa",
            tripId = "trip_703_1925",
            depSec = depSec,
            alightSec = depSec + 28 * 60 + 30,
            alightStopName = "Komorniki/Magazynowa",
            finalWalkSec = 2 * 60,
            finalWalkMeters = 140
        )

        val costNowa = GeneralizedCostRanker.computeGeneralizedCost(alightEarlyNowa, RoutePreference.BEST)
        val costMagazynowa = GeneralizedCostRanker.computeGeneralizedCost(alightCloserMagazynowa, RoutePreference.BEST)
        assertTrue(
            "Expected closer stop Komorniki/Magazynowa ($costMagazynowa) to beat Komorniki/Nowa ($costNowa)",
            costMagazynowa < costNowa
        )
        assertTrue(
            "Expected same-trip dedup to prefer Komorniki/Magazynowa over Komorniki/Nowa",
            GeneralizedCostRanker.isBetterSameTripChainCandidate(alightCloserMagazynowa, alightEarlyNowa)
        )
    }

    @Test
    fun dayDivider_usesAbsoluteJourneyDateRelativeToTodayWithoutCumulativeDrift() {
        val today = LocalDate.of(2026, 11, 30) // пн 30 нояб.
        val tomorrow = LocalDate.of(2026, 12, 1) // вт 1 дек.
        val dayAfterTomorrow = LocalDate.of(2026, 12, 2) // ср 2 дек.

        val lateToday = makeBusJourneyWithFinalWalk(
            id = "today_2330",
            tripId = "t1",
            depSec = 23 * 3600 + 30 * 60,
            alightSec = 23 * 3600 + 55 * 60,
            alightStopName = "Komorniki/Magazynowa",
            finalWalkSec = 120,
            finalWalkMeters = 140,
            departureDate = today
        )
        val overnightTomorrow = makeBusJourneyWithFinalWalk(
            id = "overnight_0025",
            tripId = "t2",
            depSec = 24 * 3600 + 25 * 60,
            alightSec = 24 * 3600 + 50 * 60,
            alightStopName = "Komorniki/Magazynowa",
            finalWalkSec = 120,
            finalWalkMeters = 140,
            departureDate = tomorrow
        )
        val morningTomorrow0509 = makeBusJourneyWithFinalWalk(
            id = "d1_0509",
            tripId = "t3",
            depSec = 86_400 + 5 * 3600 + 9 * 60,
            alightSec = 86_400 + 5 * 3600 + 35 * 60,
            alightStopName = "Komorniki/Magazynowa",
            finalWalkSec = 120,
            finalWalkMeters = 140,
            departureDate = tomorrow
        )
        val morningTomorrow0533 = makeBusJourneyWithFinalWalk(
            id = "d1_0533",
            tripId = "t4",
            depSec = 86_400 + 5 * 3600 + 33 * 60,
            alightSec = 86_400 + 5 * 3600 + 59 * 60,
            alightStopName = "Komorniki/Magazynowa",
            finalWalkSec = 120,
            finalWalkMeters = 140,
            departureDate = tomorrow
        )
        val nextDayMorning = makeBusJourneyWithFinalWalk(
            id = "d2_0509",
            tripId = "t5",
            depSec = 2 * 86_400 + 5 * 3600 + 9 * 60,
            alightSec = 2 * 86_400 + 5 * 3600 + 35 * 60,
            alightStopName = "Komorniki/Magazynowa",
            finalWalkSec = 120,
            finalWalkMeters = 140,
            departureDate = dayAfterTomorrow
        )

        val list = listOf(lateToday, overnightTomorrow, morningTomorrow0509, morningTomorrow0533, nextDayMorning)

        assertNull(resolveJourneyDayDivider(list, 0, today))
        assertEquals(tomorrow, resolveJourneyDayDivider(list, 1, today))
        // Утренние рейсы 05:09 и 05:33 того же дня (1 дек.) не создают новый заголовок «Послезавтра, 2 дек.»
        assertNull(resolveJourneyDayDivider(list, 2, today))
        assertNull(resolveJourneyDayDivider(list, 3, today))
        assertEquals(dayAfterTomorrow, resolveJourneyDayDivider(list, 4, today))

        // Если список начинается сразу с 05:09 завтрашнего дня — заголовок строго «Завтра, ... 1 ...»
        val tomorrowOnlyList = listOf(morningTomorrow0509, morningTomorrow0533)
        assertEquals(tomorrow, resolveJourneyDayDivider(tomorrowOnlyList, 0, today))
        assertNull(resolveJourneyDayDivider(tomorrowOnlyList, 1, today))

        val tomorrowTitle = formatDayDividerTitle(
            date = tomorrow,
            todayDate = today,
            tomorrowLabel = "Завтра",
            dayAfterTomorrowLabel = "Послезавтра",
            localeTag = "ru"
        )
        assertTrue("Expected 'Завтра' prefix, got: $tomorrowTitle", tomorrowTitle.startsWith("Завтра, "))
        assertTrue("Expected day '1' in title, got: $tomorrowTitle", tomorrowTitle.contains("1"))

        val dayAfterTitle = formatDayDividerTitle(
            date = dayAfterTomorrow,
            todayDate = today,
            tomorrowLabel = "Завтра",
            dayAfterTomorrowLabel = "Послезавтра",
            localeTag = "ru"
        )
        assertTrue("Expected 'Послезавтра' prefix, got: $dayAfterTitle", dayAfterTitle.startsWith("Послезавтра, "))
        assertTrue("Expected day '2' in title, got: $dayAfterTitle", dayAfterTitle.contains("2"))
    }

    @Test
    fun offlineFirstInstantWalkAndTimeouts_eliminateBlockingNetworkDelays() {
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = null)
        val t0 = System.nanoTime()
        val fast = router.routeFastSync(
            fromLat = 52.3400,
            fromLon = 16.8200,
            toLat = 52.3440,
            toLon = 16.8240
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue("Local fast walk must finish instantly (< 50 ms), took ${elapsedMs}ms", elapsedMs < 50L)
        assertTrue("Distance must be positive", fast.distanceMeters > 400)
        assertTrue("Duration must be positive", fast.durationSeconds > 60)

        assertTrue("GPS timeout must be <= 1500 ms", LocationProvider.STRICT_GPS_TIMEOUT_MS <= 1_500L)
        assertEquals(2_000L, RouteResultsViewModel.OSRM_BACKGROUND_TIMEOUT_MS)
        assertEquals(180_000L, RouteResultsViewModel.REALTIME_CACHE_MAX_AGE_MS)
    }
}
