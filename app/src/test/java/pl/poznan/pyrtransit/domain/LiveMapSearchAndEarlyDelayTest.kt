package pl.poznan.pyrtransit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.realtime.DepartureStatus
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.navigation.DeviceLocationSample
import pl.poznan.pyrtransit.domain.navigation.TripNavigationStateMachine
import pl.poznan.pyrtransit.domain.navigation.TripPhase
import pl.poznan.pyrtransit.domain.navigation.WalkPaceStatus
import pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoardBuilder
import pl.poznan.pyrtransit.domain.routing.TransitGraphBuilder
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.gtfsrt.TripDescriptor
import pl.poznan.pyrtransit.gtfsrt.TripUpdate
import pl.poznan.pyrtransit.ui.localization.earlyDepartureBadge
import pl.poznan.pyrtransit.ui.localization.stringsFor
import pl.poznan.pyrtransit.ui.map.EnrichedMapVehicle
import pl.poznan.pyrtransit.ui.map.LiveMapLineSuggestion
import pl.poznan.pyrtransit.ui.map.LiveMapVehicleFilter
import pl.poznan.pyrtransit.ui.map.LiveMapViewModel

class LiveMapSearchAndEarlyDelayTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun sampleVehicle(
        id: String,
        line: String,
        isTram: Boolean = false
    ) = EnrichedMapVehicle(
        vehicleId = id,
        lineLabel = line,
        isTram = isTram,
        isNight = false,
        headsign = "Centrum",
        tripId = "T_$id",
        routeId = line,
        latitude = 52.4064,
        longitude = 16.9252,
        bearing = 0f,
        delaySeconds = 0,
        timestampEpochSec = 1_700_000_000L,
        currentStopId = null,
        colorHex = if (isTram) "#34D399" else "#38BDF8"
    )

    @Test
    fun smartMapSearch_prefersExactRouteOverPrefixAndNeverUsesContains() {
        val routes = listOf(
            LiveMapLineSuggestion("1", isTram = true),
            LiveMapLineSuggestion("10", isTram = true),
            LiveMapLineSuggestion("11", isTram = true),
            LiveMapLineSuggestion("12", isTram = true),
            LiveMapLineSuggestion("144", isTram = false),
            LiveMapLineSuggestion("163", isTram = false),
            LiveMapLineSuggestion("169", isTram = false),
            LiveMapLineSuggestion("190", isTram = false),
            LiveMapLineSuggestion("216", isTram = false),
            LiveMapLineSuggestion("N21", isTram = false, isNight = true)
        )
        val vehicles = listOf(
            sampleVehicle("v1a", "1", isTram = true),
            sampleVehicle("v1b", "1", isTram = true),
            sampleVehicle("v10", "10", isTram = true),
            sampleVehicle("v11", "11", isTram = true),
            sampleVehicle("v12", "12", isTram = true),
            sampleVehicle("v163", "163", isTram = false),
            sampleVehicle("v169", "169", isTram = false),
            sampleVehicle("v190", "190", isTram = false),
            sampleVehicle("v216", "216", isTram = false),
            sampleVehicle("vn21", "N21", isTram = false)
        )

        // 1. Ввод "1" -> в базе есть точный маршрут "1" -> на карте ТОЛЬКО борта линии "1"
        val exact1 = LiveMapViewModel.applyFilter(vehicles, routes, LiveMapVehicleFilter.ALL, "1")
        assertEquals(listOf("v1a", "v1b"), exact1.map { it.vehicleId })

        // 2. Чипы-подсказки для "1": сначала точное совпадение "1", далее по префиксу в естественном порядке
        val suggestions1 = LiveMapViewModel.buildLineSuggestions(routes, vehicles, LiveMapVehicleFilter.ALL, "1")
        assertEquals(listOf("1", "10", "11", "12", "144", "163", "169", "190"), suggestions1.map { it.shortName })
        assertEquals(2, suggestions1.first().activeVehicleCount)

        // 3. Ввод "16" (точного маршрута "16" нет) -> префиксный поиск: 163, 169 (НО НЕ 216 через contains!)
        val prefix16 = LiveMapViewModel.applyFilter(vehicles, routes, LiveMapVehicleFilter.ALL, "16")
        assertEquals(listOf("163", "169"), prefix16.map { it.lineLabel })

        // 4. Регистронезависимый префиксный поиск "n2" -> находит "N21"
        val prefixN2 = LiveMapViewModel.applyFilter(vehicles, routes, LiveMapVehicleFilter.ALL, "n2")
        assertEquals(listOf("N21"), prefixN2.map { it.lineLabel })

        // 5. Если в базе есть "1", но сейчас активных бортов "1" нет -> НЕ подмешиваем 10/11/163!
        val vehiclesWithoutLine1 = vehicles.filter { it.lineLabel != "1" }
        val exact1Empty = LiveMapViewModel.applyFilter(vehiclesWithoutLine1, routes, LiveMapVehicleFilter.ALL, "1")
        assertTrue(exact1Empty.isEmpty())
    }

    @Test
    fun stopVirtualBoard_removesDeparturesOlderThan30SecEvenWithLiveVehicleAndPreservesLineFilter() {
        val stops = listOf(
            StopEntity("GORC01", "GORC01", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("GLOG01", "GLOG01", "Głogowska/Hetmańska", 52.3900, 16.8950, "A", "1"),
            StopEntity("NEXT01", "NEXT01", "Rynek Łazarski", 52.3950, 16.9000, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R5", "ztm", "5", "5", 0, "15803D", "FFFFFF"),
            RouteEntity("R11", "ztm", "11", "11", 0, "15803D", "FFFFFF")
        )
        val trips = listOf(
            // Ушёл в 08:30 (7 минут назад при текущем 08:37) — даже с живым бортом обязан исчезнуть!
            TripEntity("T5_OLD", "R5", "WK", "Górczyn PKM", 0, ""),
            // Ушёл 35 сек назад (08:36:25) -> старше порога 30 с -> обязан исчезнуть!
            TripEntity("T5_35S_AGO", "R5", "WK", "Górczyn PKM", 0, ""),
            // Отправляется 20 сек назад (08:36:40) -> в окне 30 с -> ещё на табло (< 1 min)
            TripEntity("T5_20S_AGO", "R5", "WK", "Górczyn PKM", 0, ""),
            // Идёт с опережением на -2 мин на промежуточной остановке GLOG01 (pos == 1):
            // планово 08:38:00, фактически 08:36:00 (ушёл 60 с назад!) -> обязан исчезнуть!
            TripEntity("T5_EARLY_GONE", "R5", "WK", "Górczyn PKM", 0, ""),
            // Идёт с опережением на -2 мин на промежуточной остановке GLOG01 (pos == 1):
            // планово 08:42:00, фактически 08:40:00 (через 3 мин) -> остаётся с delay=-120!
            TripEntity("T5_EARLY_SOON", "R5", "WK", "Górczyn PKM", 0, ""),
            // Линия 11 в 08:39:00
            TripEntity("T11_OK", "R11", "WK", "Piątkowska", 0, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T5_OLD", 1, "GORC01", sec(8, 25, 0), sec(8, 25, 0)),
            StopTimeEntity("T5_OLD", 2, "GLOG01", sec(8, 30, 0), sec(8, 30, 0)),
            StopTimeEntity("T5_OLD", 3, "NEXT01", sec(8, 34, 0), sec(8, 34, 0)),

            StopTimeEntity("T5_35S_AGO", 1, "GORC01", sec(8, 31, 0), sec(8, 31, 0)),
            StopTimeEntity("T5_35S_AGO", 2, "GLOG01", sec(8, 36, 25), sec(8, 36, 25)),
            StopTimeEntity("T5_35S_AGO", 3, "NEXT01", sec(8, 40, 0), sec(8, 40, 0)),

            StopTimeEntity("T5_20S_AGO", 1, "GORC01", sec(8, 32, 0), sec(8, 32, 0)),
            StopTimeEntity("T5_20S_AGO", 2, "GLOG01", sec(8, 36, 40), sec(8, 36, 40)),
            StopTimeEntity("T5_20S_AGO", 3, "NEXT01", sec(8, 41, 0), sec(8, 41, 0)),

            StopTimeEntity("T5_EARLY_GONE", 1, "GORC01", sec(8, 33, 0), sec(8, 33, 0)),
            StopTimeEntity("T5_EARLY_GONE", 2, "GLOG01", sec(8, 38, 0), sec(8, 38, 0)),
            StopTimeEntity("T5_EARLY_GONE", 3, "NEXT01", sec(8, 42, 0), sec(8, 42, 0)),

            StopTimeEntity("T5_EARLY_SOON", 1, "GORC01", sec(8, 37, 0), sec(8, 37, 0)),
            StopTimeEntity("T5_EARLY_SOON", 2, "GLOG01", sec(8, 42, 0), sec(8, 42, 0)),
            StopTimeEntity("T5_EARLY_SOON", 3, "NEXT01", sec(8, 46, 0), sec(8, 46, 0)),

            StopTimeEntity("T11_OK", 1, "GORC01", sec(8, 34, 0), sec(8, 34, 0)),
            StopTimeEntity("T11_OK", 2, "GLOG01", sec(8, 39, 0), sec(8, 39, 0)),
            StopTimeEntity("T11_OK", 3, "NEXT01", sec(8, 43, 0), sec(8, 43, 0))
        )
        val schedule = TransitGraphBuilder.build(20261212, stops, routes, trips, stopTimes, emptyList())
        val primary = StopPlatformInfo(
            stopId = "GLOG01", stopName = "Głogowska/Hetmańska", stopCode = "GLOG01", platformCode = "1",
            latitude = 52.3900, longitude = 16.8950, zoneId = "A",
            hasTram = true, hasBus = false, hasRail = false, bearingDegrees = null,
            alightingDirections = emptyList(), boardingDirections = emptyList()
        )
        val oldLiveVehicle = LiveVehicle(
            vehicleId = "V_OLD", label = "5", tripId = "T5_OLD", routeId = "R5",
            latitude = 52.3910, longitude = 16.8960, bearing = 0f, timestampEpochSec = 1_700_000_000L
        )

        val nowEpochMs = 1_765_525_020_000L // 08:37:00
        val boardAll = StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = primary,
            targetStopIds = listOf("GLOG01"),
            platformLabelsByStopId = mapOf("GLOG01" to "GLOG01"),
            siblingPlatformCount = 1,
            includeAllSiblingPlatforms = false,
            nowTimeSec = sec(8, 37, 0),
            nowEpochMs = nowEpochMs,
            delayProvider = { tripId, _, _ ->
                when (tripId) {
                    "T5_EARLY_GONE" -> -120
                    "T5_EARLY_SOON" -> -120
                    else -> null
                }
            },
            vehicles = listOf(oldLiveVehicle)
        )

        assertEquals(
            listOf("T5_20S_AGO", "T11_OK", "T5_EARLY_SOON"),
            boardAll.departures.map { it.tripId }
        )
        val earlyDep = boardAll.departures.first { it.tripId == "T5_EARLY_SOON" }
        assertEquals(-120, earlyDep.delaySeconds)
        assertEquals(sec(8, 42, 0), earlyDep.scheduledDepartureSec)
        assertEquals(sec(8, 40, 0), earlyDep.predictedDepartureSec)

        // Спустя 15 секунд (08:37:15) рейс T5_20S_AGO (08:36:40) стал старше 35 с -> удаляется тикером!
        val after15s = StopVirtualBoardBuilder.filterActiveDepartures(
            departures = boardAll.departures,
            nowEpochMs = nowEpochMs + 15_000L,
            lineFilter = null
        )
        assertEquals(listOf("T11_OK", "T5_EARLY_SOON"), after15s.map { it.tripId })

        // При обновлении с выбранным чипом линии "5" остаются все чипы маршрутов, но только рейсы линии 5
        val boardLine5 = StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = primary,
            targetStopIds = listOf("GLOG01"),
            platformLabelsByStopId = mapOf("GLOG01" to "GLOG01"),
            siblingPlatformCount = 1,
            includeAllSiblingPlatforms = false,
            nowTimeSec = sec(8, 37, 0),
            nowEpochMs = nowEpochMs,
            delayProvider = { tripId, _, _ -> if (tripId.contains("EARLY")) -120 else null },
            vehicles = listOf(oldLiveVehicle),
            routeShortNameFilter = "5"
        )
        assertEquals(listOf("5", "11"), boardLine5.routes.map { it.routeShortName })
        assertEquals(listOf("T5_20S_AGO", "T5_EARLY_SOON"), boardLine5.departures.map { it.tripId })
    }

    @Test
    fun gtfsRtParser_preservesSignedNegativeDelays_andEarlyBadgeFormatsAllLanguages() {
        val protoUpdate = TripUpdate(
            trip = TripDescriptor(trip_id = "WK_T12_EARLY", route_id = "12"),
            delay = -180,
            stop_time_update = listOf(
                TripUpdate.StopTimeUpdate(
                    stop_sequence = 1,
                    stop_id = "S1",
                    departure = TripUpdate.StopTimeEvent(delay = -120)
                ),
                TripUpdate.StopTimeUpdate(
                    stop_sequence = 2,
                    stop_id = "S2",
                    arrival = TripUpdate.StopTimeEvent(delay = -150)
                )
            )
        )

        val (stopEntries, tripDelay, tripLevel) = RealtimeRepository.extractTripUpdateDelays(protoUpdate)
        // На начальной конечной (stop_sequence == 1) отрицательный delay обнуляется; на промежуточной (seq == 2) сохраняется!
        assertEquals(0, stopEntries[0].delaySeconds)
        assertEquals(-150, stopEntries[1].delaySeconds)
        assertEquals(-180, tripDelay)
        assertEquals(-180, tripLevel)

        // Если trip-level delay отсутствует (null), отрицательная задержка берётся из stop_time_update
        val stopOnlyEarly = TripUpdate(
            trip = TripDescriptor(trip_id = "WK_T12_EARLY2", route_id = "12"),
            delay = null,
            stop_time_update = listOf(
                TripUpdate.StopTimeUpdate(
                    stop_sequence = 3,
                    stop_id = "S3",
                    departure = TripUpdate.StopTimeEvent(delay = -90)
                )
            )
        )
        val (stopOnlyEntries, fallbackDelay, _) = RealtimeRepository.extractTripUpdateDelays(stopOnlyEarly)
        assertEquals(-90, stopOnlyEntries.single().delaySeconds)
        assertEquals(-90, fallbackDelay)

        // Проверка локализации бейджа опережения на ключевых языках
        assertEquals("-2 min (przed czasem)", stringsFor(AppLanguage.PL).earlyDepartureBadge(2))
        assertEquals("-2 мин (раньше)", stringsFor(AppLanguage.RU).earlyDepartureBadge(2))
        assertEquals("-2 min (early)", stringsFor(AppLanguage.EN).earlyDepartureBadge(2))
    }

    @Test
    fun earlyDeparture_filtersDepartedAndUpdatesWalkPaceInJadaMode() {
        val board = LegStop(
            stopId = "S_BOARD", stopName = "Głogowska/Hetmańska", platformCode = "1", zoneId = "A",
            latitude = 52.3900, longitude = 16.8950,
            scheduledTimeSec = sec(10, 5, 0), effectiveTimeSec = sec(10, 5, 0)
        )
        val alight = LegStop(
            stopId = "S_ALIGHT", stopName = "Rondo Kaponiera", platformCode = "2", zoneId = "A",
            latitude = 52.4080, longitude = 16.9120,
            scheduledTimeSec = sec(10, 15, 0), effectiveTimeSec = sec(10, 15, 0)
        )
        val transitLeg = JourneyLeg.TransitLeg(
            tripId = "WK_EARLY_1", routeShortName = "5", routeType = 0, routeColorHex = null,
            headsign = "Górczyn PKM", shapeId = "", delaySeconds = 0,
            stops = listOf(board, alight),
            startTimeSec = board.scheduledTimeSec, endTimeSec = alight.scheduledTimeSec
        )
        val walkLeg = JourneyLeg.WalkLeg(
            fromName = "Start", toName = board.stopName, toStopId = board.stopId,
            fromLat = 52.3870, fromLon = 16.8950,
            toLat = board.latitude, toLon = board.longitude,
            distanceMeters = 330,
            startTimeSec = sec(10, 0, 0), endTimeSec = sec(10, 4, 0)
        )
        val journey = TransitJourney(
            id = "j_early",
            legs = listOf(walkLeg, transitLeg),
            departureTimeSec = walkLeg.startTimeSec,
            arrivalTimeSec = alight.scheduledTimeSec,
            transferCount = 0,
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(walkLeg, transitLeg), false),
            catchability = null
        )

        // 1. В 10:08:00 плановое 10:05 прошло всего 3 мин назад (< 5 мин), но с опережением -3 мин (10:02)
        //    рейс ушёл 6 минут назад (> 5 мин) -> обязан быть отфильтрован!
        val kept = GeneralizedCostRanker.filterDepartedInNowMode(
            journeys = listOf(journey),
            nowSec = sec(10, 8, 0),
            delayLookup = { _, _ -> -180 }
        )
        assertTrue("Рейс, ушедший на 3 мин раньше (10:02), должен отсекаться в 10:08", kept.isEmpty())

        // DepartureStatusResolver также использует раннее время: в 10:03:15 при delay=-180 (10:02) уже Departed(1)
        val depInfo = DepartureStatusResolver.resolve(
            firstLeg = transitLeg,
            referenceNowSec = sec(10, 3, 15),
            liveDelaySec = -180,
            matchedVehicle = null
        )
        assertEquals(sec(10, 2, 0), depInfo.predictedDepartureSec)
        assertTrue(depInfo.status is DepartureStatus.Departed)

        // 2. В режиме «Еду» (Jadę): идём к остановке ~330 м (~5 мин ходьбы) в 09:56:00 к рейсу 10:05:00
        //    - По расписанию (delay = 0): запас > 180 с -> COMFORTABLE
        //    - С опережением -2 мин (delay = -120 -> 10:03:00): запас 0..180 с -> HURRY
        //    - С опережением -4 мин (delay = -240 -> 10:01:00): запас < 0 -> LATE!
        val smOnTime = TripNavigationStateMachine()
        smOnTime.startTrip(journey, nowMillis = 1_765_530_000_000L)
        val userLoc = DeviceLocationSample(
            latitude = 52.3870, longitude = 16.8950,
            speedMps = 1.2f, bearingDeg = 0f, accuracyMeters = 5f,
            timestampMs = 1_765_530_000_000L
        )
        val stateOnTime = smOnTime.onTick(
            nowMillis = 1_765_530_000_000L,
            nowSec = sec(9, 56, 0),
            deviceLocation = userLoc,
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.WALKING_TO_STOP, stateOnTime.phase)
        assertEquals(WalkPaceStatus.COMFORTABLE, stateOnTime.walkPaceStatus)
        assertTrue((stateOnTime.walkMarginSeconds ?: 0) > 180)

        val stateEarlyHurry = smOnTime.onTick(
            nowMillis = 1_765_530_005_000L,
            nowSec = sec(9, 56, 5),
            deviceLocation = userLoc.copy(timestampMs = 1_765_530_005_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = -120,
            isNetworkAvailable = true
        )
        assertEquals(-120, stateEarlyHurry.currentLegDelaySec)
        assertEquals(WalkPaceStatus.HURRY, stateEarlyHurry.walkPaceStatus)

        val stateEarlyLate = smOnTime.onTick(
            nowMillis = 1_765_530_010_000L,
            nowSec = sec(9, 56, 10),
            deviceLocation = userLoc.copy(timestampMs = 1_765_530_010_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = -240,
            isNetworkAvailable = true
        )
        assertEquals(-240, stateEarlyLate.currentLegDelaySec)
        assertFalse(stateEarlyLate.walkPaceStatus == WalkPaceStatus.COMFORTABLE)
        assertEquals(WalkPaceStatus.LATE, stateEarlyLate.walkPaceStatus)
        assertTrue((stateEarlyLate.walkMarginSeconds ?: 0) < 0)
    }

    @Test
    fun terminusLayoverAndAnomalousEarlyDelay_areSuppressedToOnSchedule() {
        // 1. Автобус 701 стоит на Górczyn PKM в 15:49 в ожидании старта в 16:02 (и 175 в 16:15)
        assertTrue(RealtimeRepository.isBeforeScheduledTripStart(firstDepartureSec = sec(16, 2), nowSecOfDay = sec(15, 49)))
        assertTrue(RealtimeRepository.isBeforeScheduledTripStart(firstDepartureSec = sec(15, 32), nowSecOfDay = sec(15, 30)))
        assertFalse(RealtimeRepository.isBeforeScheduledTripStart(firstDepartureSec = sec(15, 30), nowSecOfDay = sec(15, 35)))

        // 2. Аномальные отрицательные выбросы (> 5 мин, напр. -12 мин и -26 мин на конечной) сбрасываются в 0,
        //    а реальное опережение на линии (-2 мин) сохраняется
        assertEquals(0, RealtimeRepository.normalizeSignedDelay(-780))
        assertEquals(0, RealtimeRepository.normalizeSignedDelay(-1560))
        assertEquals(-120, RealtimeRepository.normalizeSignedDelay(-120))
        assertEquals(240, RealtimeRepository.normalizeSignedDelay(240))

        // 3. До планового старта рейса (isBeforeScheduledTripStart = true) даже -2 мин подавляются в 0,
        //    но реальное опоздание (+3 мин) сохраняется
        val tram5OnLoop = TripUpdate(
            trip = TripDescriptor(trip_id = "WK_5_LOOP", route_id = "5"),
            delay = -120,
            stop_time_update = listOf(
                TripUpdate.StopTimeUpdate(stop_sequence = 1, stop_id = "GORC01", departure = TripUpdate.StopTimeEvent(delay = -120)),
                TripUpdate.StopTimeUpdate(stop_sequence = 2, stop_id = "SIEL01", departure = TripUpdate.StopTimeEvent(delay = -120))
            )
        )
        val (loopEntries, loopTripDelay, loopTripLevel) = RealtimeRepository.extractTripUpdateDelays(
            tu = tram5OnLoop,
            isBeforeScheduledTripStart = true
        )
        assertEquals(listOf(0, 0), loopEntries.map { it.delaySeconds })
        assertEquals(0, loopTripDelay)
        assertEquals(0, loopTripLevel)

        // 4. Виртуальное табло на конечной (pos == 0, Górczyn PKM) не показывает «przed czasem» для автобуса 701
        val stops = listOf(
            StopEntity("GORC01", "GORC01", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("SIEL01", "SIEL01", "Sielska", 52.3860, 16.8850, "A", "1")
        )
        val routes = listOf(RouteEntity("R701", "ztm", "701", "701", 3, "0284C7", "FFFFFF"))
        val trips = listOf(TripEntity("T701_1602", "R701", "WK", "Komorniki/Jeziorna", 0, ""))
        val stopTimes = listOf(
            StopTimeEntity("T701_1602", 1, "GORC01", sec(16, 2), sec(16, 2)),
            StopTimeEntity("T701_1602", 2, "SIEL01", sec(16, 6), sec(16, 6))
        )
        val schedule = TransitGraphBuilder.build(20261212, stops, routes, trips, stopTimes, emptyList())
        val gorczyn = StopPlatformInfo(
            stopId = "GORC01", stopName = "Górczyn PKM", stopCode = "GORC01", platformCode = "1",
            latitude = 52.3820, longitude = 16.8780, zoneId = "A",
            hasTram = true, hasBus = true, hasRail = false, bearingDegrees = null,
            alightingDirections = emptyList(), boardingDirections = emptyList()
        )
        val boardAtTerminus = StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = gorczyn,
            targetStopIds = listOf("GORC01"),
            platformLabelsByStopId = mapOf("GORC01" to "GORC01"),
            siblingPlatformCount = 1,
            includeAllSiblingPlatforms = false,
            nowTimeSec = sec(15, 49),
            delayProvider = { _, _, _ -> -720 }
        )
        assertEquals(1, boardAtTerminus.departures.size)
        assertEquals(0, boardAtTerminus.departures[0].delaySeconds)
        assertEquals(sec(16, 2), boardAtTerminus.departures[0].predictedDepartureSec)

        // 5. Карточка транспорта на карте: трамвай #447 на конечной Górczyn PKM не показывает «-2 min (przed czasem)»,
        //    а после выезда на следующую остановку Sielska — показывает!
        assertEquals(
            0,
            LiveMapViewModel.sanitizeVehicleDelayAtTerminus(
                delaySeconds = -120,
                currentStopSequence = 1,
                currentStopName = "Górczyn PKM",
                firstRouteStopName = "Górczyn PKM"
            )
        )
        assertEquals(
            0,
            LiveMapViewModel.sanitizeVehicleDelayAtTerminus(
                delaySeconds = -120,
                currentStopSequence = null,
                currentStopName = "Górczyn PKM",
                firstRouteStopName = "Górczyn PKM"
            )
        )
        assertEquals(
            -120,
            LiveMapViewModel.sanitizeVehicleDelayAtTerminus(
                delaySeconds = -120,
                currentStopSequence = 2,
                currentStopName = "Sielska",
                firstRouteStopName = "Górczyn PKM"
            )
        )
    }
}
