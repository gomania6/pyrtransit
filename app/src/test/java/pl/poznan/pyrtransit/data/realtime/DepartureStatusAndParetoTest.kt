package pl.poznan.pyrtransit.data.realtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.TransitGraphBuilder

class DepartureStatusAndParetoTest {

    private fun sampleTransitLeg(): JourneyLeg.TransitLeg {
        // Маршрут строго на север: Górczyn (52.3820) -> Rondo Kaponiera (52.4080)
        val board = LegStop(
            stopId = "S_BOARD",
            stopName = "Górczyn PKM",
            platformCode = "1",
            zoneId = "A",
            latitude = 52.3820,
            longitude = 16.8780,
            scheduledTimeSec = 10 * 3600, // 10:00:00
            effectiveTimeSec = 10 * 3600
        )
        val next = LegStop(
            stopId = "S_NEXT",
            stopName = "Rondo Kaponiera",
            platformCode = "2",
            zoneId = "A",
            latitude = 52.4080,
            longitude = 16.8780,
            scheduledTimeSec = 10 * 3600 + 600,
            effectiveTimeSec = 10 * 3600 + 600
        )
        return JourneyLeg.TransitLeg(
            tripId = "WK_T1",
            routeShortName = "5",
            routeType = 0,
            routeColorHex = null,
            headsign = "Rondo Kaponiera",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(board, next),
            startTimeSec = board.scheduledTimeSec,
            endTimeSec = next.scheduledTimeSec
        )
    }

    @Test
    fun stopLevelTripUpdate_prefersExactStopIdOverTripFallback() {
        val update = TripRealtimeUpdate(
            tripId = "WK_T1",
            tripDelaySeconds = 120,
            stopUpdates = listOf(
                StopTimeDelayEntry(stopId = "S_1", stopSequence = 1, delaySeconds = 180),
                StopTimeDelayEntry(stopId = "S_BOARD", stopSequence = 3, delaySeconds = 420)
            )
        )

        assertEquals(420, update.resolveDelayForStop(stopId = "S_BOARD"))
        assertEquals(180, update.resolveDelayForStop(stopId = "S_1"))
        assertEquals(120, update.resolveDelayForStop(stopId = "S_UNKNOWN"))
        assertEquals(420, update.resolveDelayForStop(stopId = "S_UNKNOWN", stopSequence = 4))
    }

    @Test
    fun departureStatus_usesPredictedTimeAndBlocksFalseDepartedViaSpatialAndSequenceLock() {
        val leg = sampleTransitLeg()

        // 1. Рейс по расписанию в 10:00, сейчас 10:02, но живое опоздание +5 мин -> прогноз 10:05 -> через 3 мин (НЕ отъехал!)
        val delayedRes = DepartureStatusResolver.resolve(
            firstLeg = leg,
            referenceNowSec = 10 * 3600 + 120,
            liveDelaySec = 300,
            matchedVehicle = null
        )
        assertEquals(10 * 3600 + 300, delayedRes.predictedDepartureSec)
        assertEquals(DepartureStatus.Upcoming(3), delayedRes.status)

        // 2. Сейчас 10:03 (прошло 3 мин после прогноза 10:00), но автобус по GPS ещё за 200 м ДО остановки (52.3800 < 52.3820)
        //    -> Spatial Lock блокирует «Отъехал» и показывает Approaching (0 мин / Подъезжает)!
        val approachingVehicle = LiveVehicle(
            vehicleId = "V1",
            label = "5",
            tripId = "WK_T1",
            routeId = "5",
            latitude = 52.3800,
            longitude = 16.8780,
            bearing = 0f,
            timestampEpochSec = 1_700_000_000L,
            currentStopId = null
        )
        val spatialLocked = DepartureStatusResolver.resolve(
            firstLeg = leg,
            referenceNowSec = 10 * 3600 + 180,
            liveDelaySec = 0,
            matchedVehicle = approachingVehicle
        )
        assertEquals(DepartureStatus.Approaching, spatialLocked.status)

        // 3. Автобус уже переехал остановку на 300 м вперёд (52.3850 > 52.3820) -> статус Departed!
        val passedVehicle = approachingVehicle.copy(latitude = 52.3850, currentStopId = "S_NEXT")
        val departedRes = DepartureStatusResolver.resolve(
            firstLeg = leg,
            referenceNowSec = 10 * 3600 + 180,
            liveDelaySec = 0,
            matchedVehicle = passedVehicle
        )
        assertTrue(departedRes.status is DepartureStatus.Departed)

        // 4. Прошло > 7 мин после прогноза -> Spatial Lock снимается, статус Departed
        val expiredLock = DepartureStatusResolver.resolve(
            firstLeg = leg,
            referenceNowSec = 10 * 3600 + 8 * 60,
            liveDelaySec = 0,
            matchedVehicle = approachingVehicle
        )
        assertTrue(expiredLock.status is DepartureStatus.Departed)
    }

    @Test
    fun staticScheduleDeparture_graceWindowWithinFirstMinute() {
        fun sec(h: Int, m: Int, s: Int = 0) = h * 3600 + m * 60 + s
        val dep1636 = sec(16, 36, 0)
        val leg = sampleTransitLeg().let { base ->
            val board = base.boardingStop.copy(scheduledTimeSec = dep1636, effectiveTimeSec = dep1636)
            val next = base.stops[1].copy(scheduledTimeSec = dep1636 + 600, effectiveTimeSec = dep1636 + 600)
            base.copy(
                stops = listOf(board, next),
                startTimeSec = dep1636,
                endTimeSec = dep1636 + 600
            )
        }

        // 16:35:00 -> 1 мин
        assertEquals(
            DepartureStatus.Upcoming(1),
            DepartureStatusResolver.resolve(leg, sec(16, 35, 0), liveDelaySec = null, matchedVehicle = null).status
        )
        // 16:35:45 -> < 1 мин (Upcoming(0))
        assertEquals(
            DepartureStatus.Upcoming(0),
            DepartureStatusResolver.resolve(leg, sec(16, 35, 45), liveDelaySec = null, matchedVehicle = null).status
        )
        // 16:36:00, 16:36:15, 16:36:30, 16:36:45, 16:36:59 -> ещё на посадке (< 1 мин / Approaching)
        for (s in listOf(0, 15, 30, 45, 59)) {
            assertEquals(
                "В 16:36:%02d без GTFS-RT статус должен оставаться < 1 мин".format(s),
                DepartureStatus.Approaching,
                DepartureStatusResolver.resolve(leg, sec(16, 36, s), liveDelaySec = null, matchedVehicle = null).status
            )
        }
        // 16:37:00, 16:37:30 -> Уехал 1 мин назад
        for (nowSec in listOf(sec(16, 37, 0), sec(16, 37, 30))) {
            assertEquals(
                DepartureStatus.Departed(1),
                DepartureStatusResolver.resolve(leg, nowSec, liveDelaySec = null, matchedVehicle = null).status
            )
        }
        // 16:38:00 -> Уехал 2 мин назад
        assertEquals(
            DepartureStatus.Departed(2),
            DepartureStatusResolver.resolve(leg, sec(16, 38, 0), liveDelaySec = null, matchedVehicle = null).status
        )

        // С живым транспортом в 16:36:15: если ещё на остановке -> Approaching; если уже проехал -> сразу Departed(1)
        val atStopVehicle = LiveVehicle(
            vehicleId = "V_LIVE",
            label = "5",
            tripId = "WK_T1",
            routeId = "5",
            latitude = leg.boardingStop.latitude,
            longitude = leg.boardingStop.longitude,
            bearing = 0f,
            timestampEpochSec = 1_700_000_000L,
            currentStopId = leg.boardingStop.stopId
        )
        assertEquals(
            DepartureStatus.Approaching,
            DepartureStatusResolver.resolve(leg, sec(16, 36, 15), liveDelaySec = 0, matchedVehicle = atStopVehicle).status
        )
        val passedEarlyVehicle = atStopVehicle.copy(latitude = 52.3850, currentStopId = "S_NEXT")
        assertEquals(
            DepartureStatus.Departed(1),
            DepartureStatusResolver.resolve(leg, sec(16, 36, 15), liveDelaySec = 0, matchedVehicle = passedEarlyVehicle).status
        )
    }

    @Test
    fun filterDepartedInNowMode_keepsDelayedAndApproachingJourneysBeyondStaticCutoff() {
        val leg = sampleTransitLeg() // 10:00:00
        val journey = pl.poznan.pyrtransit.domain.model.TransitJourney(
            id = "j_1000",
            legs = listOf(leg),
            departureTimeSec = leg.startTimeSec,
            arrivalTimeSec = leg.endTimeSec,
            transferCount = 0,
            ticketRecommendation = pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator.calculateForLegs(listOf(leg), false),
            catchability = null
        )
        val nowSec = 10 * 3600 + 6 * 60 // 10:06 (6 мин после планового -> > 5 мин)

        // Без RT-данных рейс 10:00 в 10:06 отсекается
        assertTrue(
            pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker.filterDepartedInNowMode(
                journeys = listOf(journey),
                nowSec = nowSec
            ).isEmpty()
        )

        // С живой задержкой +8 мин (прогноз 10:08) рейс НЕ должен отсекаться
        val withDelay = pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker.filterDepartedInNowMode(
            journeys = listOf(journey),
            nowSec = nowSec,
            delayLookup = { _, _ -> 8 * 60 }
        )
        assertEquals(1, withDelay.size)

        // С GPS-машиной, ещё не доехавшей до посадочной остановки (в пределах 7-мин Spatial Lock), рейс НЕ отсекается
        val approachingVehicle = LiveVehicle(
            vehicleId = "V1",
            label = "5",
            tripId = "WK_T1",
            routeId = "5",
            latitude = 52.3800,
            longitude = 16.8780,
            bearing = 0f,
            timestampEpochSec = 1_700_000_000L,
            currentStopId = null
        )
        val withSpatialLock = pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker.filterDepartedInNowMode(
            journeys = listOf(journey),
            nowSec = nowSec,
            vehicles = listOf(approachingVehicle)
        )
        assertEquals(1, withSpatialLock.size)
    }

    @Test
    fun threeCriteriaPareto_preservesZeroWalkHubTransferDespiteTwoMinuteLaterArrival() {
        val stops = listOf(
            StopEntity("S_START", "ST", "Komorniki", 52.3400, 16.8100, "B", "1"),
            // Пересадка с длинной ходьбой 200 м (быстрее на 2 мин)
            StopEntity("S_HUB_FAR", "HF", "Hub Far", 52.3800, 16.8750, "A", "1"),
            // Крупный узел Górczyn PKM — пересадка на той же платформе (0 м пешком!)
            StopEntity("S_GOR", "GOR", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("S_DEST", "DST", "Rondo Kaponiera", 52.4080, 16.9125, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_702", "ztm", "702", "702", 3, null, null),
            RouteEntity("R_703", "ztm", "703", "703", 3, null, null),
            RouteEntity("R_5", "ztm", "5", "5", 0, null, null)
        )
        val trips = listOf(
            // 702 высаживает на Hub Far в 08:09 (+ 200 м ходьбы = 167 сек -> прибытие на S_GOR в 08:11:47)
            TripEntity("T_702", "R_702", "WK", "Hub Far", 0, ""),
            // 703 едет прямо на Górczyn PKM к 08:12:30 (на 43 сек позже, но 0 м пешком!)
            TripEntity("T_703", "R_703", "WK", "Górczyn PKM", 0, ""),
            // Трамвай 5 с Górczyn PKM в 08:16 -> Rondo Kaponiera в 08:26
            TripEntity("T_5", "R_5", "WK", "Rondo Kaponiera", 0, "")
        )
        fun sec(h: Int, m: Int, s: Int = 0) = h * 3600 + m * 60 + s
        val stopTimes = listOf(
            StopTimeEntity("T_702", 1, "S_START", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T_702", 2, "S_HUB_FAR", sec(8, 9), sec(8, 9)),

            StopTimeEntity("T_703", 1, "S_START", sec(8, 1), sec(8, 1)),
            StopTimeEntity("T_703", 2, "S_GOR", sec(8, 12, 30), sec(8, 12, 30)),

            StopTimeEntity("T_5", 1, "S_GOR", sec(8, 16), sec(8, 16)),
            StopTimeEntity("T_5", 2, "S_DEST", sec(8, 26), sec(8, 26))
        )
        val transfers = listOf(
            TransferEntity("S_HUB_FAR", "S_GOR", 2, 167, 200)
        )
        val graph = TransitGraphBuilder.build(20261128, stops, routes, trips, stopTimes, transfers)

        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "S_START",
            originLat = 52.3400,
            originLon = 16.8100,
            targetStopId = "S_DEST",
            departureTimeSec = sec(7, 55),
            tripSettings = TripSettings(routePreference = RoutePreference.BEST, minTransferMinutes = 2),
            limit = 5
        )

        // Трёхкритериальный Парето-набор на S_GOR сохранил 0-пеший вариант 703 -> 5 (не затёрт более ранним 702 + 200м пешком!)
        assertTrue(
            "Должна находиться удобная стыковка 703 -> 5 на Górczyn PKM без ходьбы",
            results.any { j -> j.transitLegs.map { it.routeShortName } == listOf("703", "5") && j.totalWalkMeters == 0 }
        )
    }

    @Test
    fun rangeRaptor_45MinuteWindowFindsFullGridOfHubConnections() {
        val stops = listOf(
            StopEntity("S1", "S1", "Komorniki", 52.3400, 16.8100, "B", "1"),
            StopEntity("S_HUB", "SH", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("S_END", "SE", "Rondo Kaponiera", 52.4080, 16.9125, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_BUS", "ztm", "702", "702", 3, null, null),
            RouteEntity("R_TRAM", "ztm", "5", "5", 0, null, null)
        )
        fun sec(h: Int, m: Int) = h * 3600 + m * 60
        // 4 волны отправлений за 45 мин: 08:00, 08:15, 08:30, 08:45
        val trips = mutableListOf<TripEntity>()
        val stopTimes = mutableListOf<StopTimeEntity>()
        for (i in 0..3) {
            val dep = sec(8, i * 15)
            trips.add(TripEntity("TB_$i", "R_BUS", "WK", "Górczyn PKM", 0, ""))
            stopTimes.add(StopTimeEntity("TB_$i", 1, "S1", dep, dep))
            stopTimes.add(StopTimeEntity("TB_$i", 2, "S_HUB", dep + 600, dep + 600))

            trips.add(TripEntity("TT_$i", "R_TRAM", "WK", "Rondo Kaponiera", 0, ""))
            stopTimes.add(StopTimeEntity("TT_$i", 1, "S_HUB", dep + 840, dep + 840))
            stopTimes.add(StopTimeEntity("TT_$i", 2, "S_END", dep + 1500, dep + 1500))
        }
        val graph = TransitGraphBuilder.build(20261128, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()

        val results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = "S1",
            originLat = 52.3400,
            originLon = 16.8100,
            targetStopId = "S_END",
            departureTimeSec = sec(8, 0),
            limit = 8
        )

        assertEquals(4, results.size)
        assertEquals(listOf(sec(8, 0), sec(8, 15), sec(8, 30), sec(8, 45)), results.map { it.departureTimeSec })
    }
}
