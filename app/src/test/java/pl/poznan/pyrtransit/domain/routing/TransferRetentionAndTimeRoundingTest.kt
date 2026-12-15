package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.realtime.DepartureStatus
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils

class TransferRetentionAndTimeRoundingTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    @Test
    fun gorczynPkmToUniwersytetPrzyrodniczy_retainsTramTransfersAlongsideFrequentDirectBus182() {
        val stops = listOf(
            // Górczyn PKM: отдельные перроны для автобуса и трамвая
            StopEntity("GOR_BUS", "GOR01", "Górczyn PKM", 52.3820, 16.8780, "A", "1"),
            StopEntity("GOR_TRAM", "GOR02", "Górczyn PKM", 52.3824, 16.8785, "A", "2"),
            // Узел пересадки трамваев (например, Most Teatralny / Głogowska-Hetmańska)
            StopEntity("HUB_TRAM", "HUB01", "Most Teatralny", 52.4110, 16.9120, "A", "1"),
            // Конечная Uniwersytet Przyrodniczy: автобусный и трамвайный перроны
            StopEntity("UP_BUS", "UP01", "Uniwersytet Przyrodniczy", 52.4265, 16.9000, "A", "1"),
            StopEntity("UP_TRAM", "UP02", "Uniwersytet Przyrodniczy", 52.4268, 16.9004, "A", "2")
        )
        val routes = listOf(
            RouteEntity("R_182", "ztm", "182", "Górczyn - Os. Wichrowe Wzgórze", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_17", "ztm", "17", "Górczyn - Starołęka", 0, "009933", "FFFFFF"),
            RouteEntity("R_5", "ztm", "5", "Górczyn - Zawady", 0, "009933", "FFFFFF"),
            RouteEntity("R_14", "ztm", "14", "Górczyn - Os. Sobieskiego", 0, "009933", "FFFFFF"),
            RouteEntity("R_11", "ztm", "11", "Unii Lubelskiej - Piątkowska", 0, "009933", "FFFFFF")
        )

        val trips = mutableListOf<TripEntity>()
        val stopTimes = mutableListOf<StopTimeEntity>()

        // Прямой автобус 182 каждые 15 мин с 07:07 до 09:37 (в пути 24 мин)
        for (i in 0..10) {
            val depMin = 7 * 60 + 7 + i * 15
            val tid = "T_182_$i"
            trips.add(TripEntity(tid, "R_182", "WK", "Os. Wichrowe Wzgórze", 0, ""))
            stopTimes.add(StopTimeEntity(tid, 1, "GOR_BUS", depMin * 60, depMin * 60))
            stopTimes.add(StopTimeEntity(tid, 2, "UP_BUS", (depMin + 24) * 60, (depMin + 24) * 60))
        }

        // Трамвай 17 -> 11: 07:03 -> 07:16 (пересадка 3 мин) -> 07:19 -> 07:28 (итого 25 мин, прибытие раньше 182!)
        trips.add(TripEntity("T_17_0703", "R_17", "WK", "Starołęka", 0, ""))
        stopTimes.add(StopTimeEntity("T_17_0703", 1, "GOR_TRAM", sec(7, 3), sec(7, 3)))
        stopTimes.add(StopTimeEntity("T_17_0703", 2, "HUB_TRAM", sec(7, 16), sec(7, 16)))
        trips.add(TripEntity("T_11_0719", "R_11", "WK", "Piątkowska", 0, ""))
        stopTimes.add(StopTimeEntity("T_11_0719", 1, "HUB_TRAM", sec(7, 19), sec(7, 19)))
        stopTimes.add(StopTimeEntity("T_11_0719", 2, "UP_TRAM", sec(7, 28), sec(7, 28)))

        // Трамвай 5 -> 11: 07:08 -> 07:21 (пересадка 3 мин) -> 07:24 -> 07:33 (уходит на 1 мин позже 182!)
        trips.add(TripEntity("T_5_0708", "R_5", "WK", "Zawady", 0, ""))
        stopTimes.add(StopTimeEntity("T_5_0708", 1, "GOR_TRAM", sec(7, 8), sec(7, 8)))
        stopTimes.add(StopTimeEntity("T_5_0708", 2, "HUB_TRAM", sec(7, 21), sec(7, 21)))
        trips.add(TripEntity("T_11_0724", "R_11", "WK", "Piątkowska", 0, ""))
        stopTimes.add(StopTimeEntity("T_11_0724", 1, "HUB_TRAM", sec(7, 24), sec(7, 24)))
        stopTimes.add(StopTimeEntity("T_11_0724", 2, "UP_TRAM", sec(7, 33), sec(7, 33)))

        // Трамвай 14 -> 11: 07:15 -> 07:27 (пересадка 2 мин) -> 07:29 -> 07:38 (23 мин, быстрее 182!)
        trips.add(TripEntity("T_14_0715", "R_14", "WK", "Os. Sobieskiego", 0, ""))
        stopTimes.add(StopTimeEntity("T_14_0715", 1, "GOR_TRAM", sec(7, 15), sec(7, 15)))
        stopTimes.add(StopTimeEntity("T_14_0715", 2, "HUB_TRAM", sec(7, 27), sec(7, 27)))
        trips.add(TripEntity("T_11_0729", "R_11", "WK", "Piątkowska", 0, ""))
        stopTimes.add(StopTimeEntity("T_11_0729", 1, "HUB_TRAM", sec(7, 29), sec(7, 29)))
        stopTimes.add(StopTimeEntity("T_11_0729", 2, "UP_TRAM", sec(7, 38), sec(7, 38)))

        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261215,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = listOf(TransferEntity("GOR_BUS", "GOR_TRAM", 2, 60, 60))
        )

        val engine = RaptorEngine()
        // Пользователь выбрал автобусную платформу GOR_BUS -> движок должен автоматически включить GOR_TRAM
        val results = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "GOR_BUS",
            originLat = 52.3820,
            originLon = 16.8780,
            targetStopId = "UP_BUS",
            departureTimeSec = sec(7, 1),
            tripSettings = TripSettings(),
            limit = 10,
            originName = "Górczyn PKM",
            targetLat = 52.4265,
            targetLon = 16.9000,
            targetName = "Uniwersytet Przyrodniczy"
        )

        val chains = results.map { j ->
            j.transitLegs.joinToString("->") { it.routeShortName }
        }
        assertTrue("Должен присутствовать ранний трамвайный маршрут 17->11 (07:03->07:28), найдено: $chains", "17->11" in chains)
        assertTrue("Должен присутствовать трамвайный маршрут 5->11 (07:08->07:33), найдено: $chains", "5->11" in chains)
        assertTrue("Должен присутствовать быстрый трамвайный маршрут 14->11 (07:15->07:38), найдено: $chains", "14->11" in chains)
        assertTrue("Прямой автобус 182 также должен оставаться в выдаче, найдено: $chains", "182" in chains)
        assertEquals("17->11", chains.first())
    }

    @Test
    fun earlyDelayBadge_alwaysMatchesDisplayedClockDifference() {
        val scheduled = sec(10, 8, 0)
        val delaySec = -80 // 10:08:00 - 80s = 10:06:40 -> отображается как 10:06
        val effective = scheduled + delaySec

        assertEquals("10:08", TimeFormatUtils.formatClock(scheduled))
        assertEquals("10:06", TimeFormatUtils.formatClock(effective))
        assertEquals(-2, TimeFormatUtils.displayedDelayMinutes(scheduled, effective))

        // При отсутствии расписания roundDelayMinutes корректно округляет -95s до -2 (а не trunc -1)
        assertEquals(-2, TimeFormatUtils.roundDelayMinutes(-95))
        assertEquals(2, TimeFormatUtils.roundDelayMinutes(95))
    }

    @Test
    fun countdownMinutes_alignsWithDisplayedDeviceClock() {
        val now = sec(7, 1, 45) // На часах устройства отображается 07:01
        assertEquals(6, DepartureStatusResolver.clockAlignedMinutesUntil(sec(7, 7, 0), now))
        assertEquals(21, DepartureStatusResolver.clockAlignedMinutesUntil(sec(7, 22, 0), now))
        assertEquals(36, DepartureStatusResolver.clockAlignedMinutesUntil(sec(7, 37, 0), now))

        // За 15 секунд до отправления (< 30 сек) по-прежнему 0 (< 1 мин)
        assertEquals(0, DepartureStatusResolver.clockAlignedMinutesUntil(sec(16, 36, 0), sec(16, 35, 45)))

        val leg = JourneyLeg.TransitLeg(
            tripId = "T_182",
            routeShortName = "182",
            routeType = 3,
            routeColorHex = null,
            headsign = "Os. Wichrowe Wzgórze",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(
                LegStop("GOR_BUS", "Górczyn PKM", "1", "A", 52.3820, 16.8780, sec(7, 7), sec(7, 7)),
                LegStop("UP_BUS", "Uniwersytet Przyrodniczy", "1", "A", 52.4265, 16.9000, sec(7, 31), sec(7, 31))
            ),
            startTimeSec = sec(7, 7),
            endTimeSec = sec(7, 31)
        )
        val resolved = DepartureStatusResolver.resolve(
            firstLeg = leg,
            referenceNowSec = now,
            liveDelaySec = null,
            matchedVehicle = null
        )
        assertEquals(DepartureStatus.Upcoming(6), resolved.status)
    }

    @Test
    fun totalDurationMinutes_matchesHalfUpSegmentRounding() {
        val walkLeg = JourneyLeg.WalkLeg(
            fromName = "Start",
            toStopId = "DZ",
            toName = "Dworzec Zachodni",
            fromLat = 52.400,
            fromLon = 16.900,
            toLat = 52.402,
            toLon = 16.905,
            distanceMeters = 420,
            startTimeSec = sec(10, 2, 45),
            endTimeSec = sec(10, 8, 0) // 315 сек = 5 мин 15 сек -> отображается как 5 мин
        )
        val tramLeg = JourneyLeg.TransitLeg(
            tripId = "T_11",
            routeShortName = "11",
            routeType = 0,
            routeColorHex = null,
            headsign = "Piątkowska",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(
                LegStop("DZ", "Dworzec Zachodni", "1", "A", 52.402, 16.905, sec(10, 8), sec(10, 8)),
                LegStop("UP", "Uniwersytet Przyrodniczy", "1", "A", 52.426, 16.900, sec(10, 22), sec(10, 22))
            ),
            startTimeSec = sec(10, 8),
            endTimeSec = sec(10, 22) // 840 сек = 14 мин
        )
        val journey = TransitJourney(
            id = "J1",
            legs = listOf(walkLeg, tramLeg),
            departureTimeSec = walkLeg.startTimeSec,
            arrivalTimeSec = tramLeg.endTimeSec,
            transferCount = 0,
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(tramLeg)),
            catchability = null
        )
        // 5 мин пешком + 14 мин трамвай = 19 мин (1155 сек округляется до 19, а не ceil 20)
        assertEquals(19, journey.totalDurationMinutes)
        assertEquals(19, journey.displayedTotalDurationMinutes)
    }

    @Test
    fun offlineOrStaleRealtime_forcesStaticScheduleClearsLiveSignalAndMarksDeparted() {
        val nowMs = 1_700_000_200_000L
        assertEquals(
            false,
            RealtimeRepository.isRealtimeFresh(
                status = RealtimeStatus.Offline("No internet"),
                lastUpdatedEpochMs = nowMs - 10_000L,
                nowEpochMs = nowMs
            )
        )
        assertEquals(
            false,
            RealtimeRepository.isRealtimeFresh(
                status = RealtimeStatus.Live(nowMs - 95_000L, 10, 10),
                lastUpdatedEpochMs = nowMs - 95_000L,
                nowEpochMs = nowMs
            )
        )
        assertEquals(
            true,
            RealtimeRepository.isRealtimeFresh(
                status = RealtimeStatus.Live(nowMs - 30_000L, 10, 10),
                lastUpdatedEpochMs = nowMs - 30_000L,
                nowEpochMs = nowMs
            )
        )

        // Рейс по расписанию в 14:46, текущее системное время 14:48, но заморожены старые RT-данные и позиция транспорта
        val leg = JourneyLeg.TransitLeg(
            tripId = "T_1446",
            routeShortName = "182",
            routeType = 3,
            routeColorHex = null,
            headsign = "Górczyn",
            shapeId = "",
            delaySeconds = 180,
            stops = listOf(
                LegStop("S1", "Start", "1", "A", 52.3820, 16.8780, sec(14, 46), sec(14, 49)),
                LegStop("S2", "End", "1", "A", 52.4000, 16.8780, sec(15, 0), sec(15, 3))
            ),
            startTimeSec = sec(14, 49),
            endTimeSec = sec(15, 3)
        )
        val deadVehicleBeforeStop = LiveVehicle(
            vehicleId = "V_DEAD",
            label = "182",
            tripId = "T_1446",
            routeId = "182",
            latitude = 52.3800,
            longitude = 16.8780,
            bearing = 0f,
            timestampEpochSec = (nowMs / 1_000L) - 210L, // > 3 мин (MAX_VEHICLE_TELEMETRY_AGE_MS)
            currentStopId = null
        )
        val ztmLaggingVehicleBeforeStop = deadVehicleBeforeStop.copy(
            vehicleId = "V_ZTM_LAG",
            timestampEpochSec = (nowMs / 1_000L) - 110L // 110 с отставания серверного timestamp ZTM (< 3 мин)
        )
        val freshVehicleBeforeStop = deadVehicleBeforeStop.copy(
            vehicleId = "V_FRESH",
            timestampEpochSec = (nowMs / 1_000L) - 15L
        )

        // 1. Онлайн + свежий маркер в пределах 6 мин после отправления -> Spatial Lock удерживает Approaching
        val onlineSpatialLocked = DepartureStatusResolver.resolve(
            firstLeg = leg.copy(delaySeconds = 0),
            referenceNowSec = sec(14, 48), // +2 мин после 14:46 (<= 6 мин)
            liveDelaySec = 0,
            matchedVehicle = freshVehicleBeforeStop,
            isFutureDay = false,
            isRealtimeActive = true,
            nowEpochMs = nowMs
        )
        assertEquals(DepartureStatus.Approaching, onlineSpatialLocked.status)
        assertEquals(true, onlineSpatialLocked.hasRealtimeSignal)

        // 1b. Онлайн + типичное отставание серверного timestamp ZTM на 110 с (свежий фид!) -> Spatial Lock НЕ дёргается
        val ztmLagStable = DepartureStatusResolver.resolve(
            firstLeg = leg.copy(delaySeconds = 0),
            referenceNowSec = sec(14, 48),
            liveDelaySec = 0,
            matchedVehicle = ztmLaggingVehicleBeforeStop,
            isFutureDay = false,
            isRealtimeActive = true,
            nowEpochMs = nowMs
        )
        assertEquals(DepartureStatus.Approaching, ztmLagStable.status)

        // 2. Онлайн + свежий маркер, но прошло > 6 мин после отправления -> жёсткий лимит MAX_SPATIAL_LOCK_HOLD_SEC снимает замок -> Departed
        val onlineLockExpired = DepartureStatusResolver.resolve(
            firstLeg = leg.copy(delaySeconds = 0),
            referenceNowSec = sec(14, 52, 1), // +6 мин 1 сек после 14:46 (> 360 с)
            liveDelaySec = 0,
            matchedVehicle = freshVehicleBeforeStop,
            isFutureDay = false,
            isRealtimeActive = true,
            nowEpochMs = nowMs
        )
        assertEquals(DepartureStatus.Departed(6), onlineLockExpired.status)

        // 3. Офлайн / устаревший RT: замок не срабатывает, delay=0, hasRealtimeSignal=false, статус Departed(2) по статическому GTFS
        val offlineResolved = DepartureStatusResolver.resolve(
            firstLeg = leg,
            referenceNowSec = sec(14, 48),
            liveDelaySec = 300,
            matchedVehicle = freshVehicleBeforeStop,
            isFutureDay = false,
            isRealtimeActive = false,
            nowEpochMs = nowMs
        )
        assertEquals(0, offlineResolved.liveDelaySec)
        assertEquals(sec(14, 46), offlineResolved.predictedDepartureSec)
        assertEquals(false, offlineResolved.hasRealtimeSignal)
        assertEquals(false, offlineResolved.isDelayed)
        assertEquals(DepartureStatus.Departed(2), offlineResolved.status)

        // 4. Даже при isRealtimeActive=true мёртвый маркер транспорта (> 3 мин) не блокирует переход в Departed
        val staleVehicleResolved = DepartureStatusResolver.resolve(
            firstLeg = leg.copy(delaySeconds = 0),
            referenceNowSec = sec(14, 48),
            liveDelaySec = 0,
            matchedVehicle = deadVehicleBeforeStop,
            isFutureDay = false,
            isRealtimeActive = true,
            nowEpochMs = nowMs
        )
        assertEquals(DepartureStatus.Departed(2), staleVehicleResolved.status)

        // 5. Мёртвая зона (deadband) для мелкого GPS-шума: -2 с не переключает 14:46 в 14:45
        val gpsJitter = DepartureStatusResolver.resolve(
            firstLeg = leg.copy(delaySeconds = 0),
            referenceNowSec = sec(14, 40),
            liveDelaySec = -2,
            matchedVehicle = freshVehicleBeforeStop,
            isFutureDay = false,
            isRealtimeActive = true,
            nowEpochMs = nowMs
        )
        assertEquals(0, gpsJitter.liveDelaySec)
        assertEquals("14:46", TimeFormatUtils.formatClock(gpsJitter.predictedDepartureSec))
        assertEquals(false, gpsJitter.isDelayed)
        assertEquals(true, gpsJitter.hasRealtimeSignal)

        // 6. Офлайн-карта: маркеры видны <= 4 мин после последнего обновления и скрываются позже
        assertEquals(
            true,
            RealtimeRepository.shouldShowMapVehicles(
                status = RealtimeStatus.Offline("No internet"),
                lastUpdatedEpochMs = nowMs - 3 * 60_000L,
                nowEpochMs = nowMs
            )
        )
        assertEquals(
            false,
            RealtimeRepository.shouldShowMapVehicles(
                status = RealtimeStatus.Offline("No internet"),
                lastUpdatedEpochMs = nowMs - 5 * 60_000L,
                nowEpochMs = nowMs
            )
        )
    }

    @Test
    fun displayedTotalDuration_eliminatesOneMinuteMismatchAcrossCardAndDetails() {
        // Кейс 1: скрытый микро-подход <= 15 м (45 сек) + поездка 1ч 01м -> обе длительности строго 61 мин (без 1h 1m vs 1h 2min)
        val microWalk = JourneyLeg.WalkLeg(
            fromName = "Start",
            toStopId = "S1",
            toName = "Stop 1",
            fromLat = 52.4000,
            fromLon = 16.9000,
            toLat = 52.4001,
            toLon = 16.9000,
            distanceMeters = 10,
            startTimeSec = sec(10, 0, 0),
            endTimeSec = sec(10, 0, 45)
        )
        val ride61 = JourneyLeg.TransitLeg(
            tripId = "T_61",
            routeShortName = "11",
            routeType = 0,
            routeColorHex = null,
            headsign = "Piątkowska",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(
                LegStop("S1", "Stop 1", "1", "A", 52.4001, 16.9000, sec(10, 0, 45), sec(10, 0, 45)),
                LegStop("S2", "Stop 2", "1", "A", 52.4500, 16.9000, sec(11, 1, 45), sec(11, 1, 45))
            ),
            startTimeSec = sec(10, 0, 45),
            endTimeSec = sec(11, 1, 45)
        )
        val j1 = TransitJourney(
            id = "J_61",
            legs = listOf(microWalk, ride61),
            departureTimeSec = microWalk.startTimeSec,
            arrivalTimeSec = ride61.endTimeSec,
            transferCount = 0,
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(ride61)),
            catchability = null
        )
        assertEquals(0, j1.displayedInitialWalkMinutes)
        assertEquals(61, j1.displayedTransitSpanMinutes)
        assertEquals(61, j1.displayedTotalDurationMinutes)

        // Кейс 2: подход 5м 20с (отображается 5 мин) + поездка 1ч 09м 20с (69 мин) -> строго 74 мин (5 + 69), без расхождения 74 vs 75
        val walk5m20s = microWalk.copy(distanceMeters = 420, startTimeSec = sec(10, 0, 0), endTimeSec = sec(10, 5, 20))
        val ride69m20s = ride61.copy(startTimeSec = sec(10, 5, 20), endTimeSec = sec(11, 14, 40))
        val j2 = j1.copy(
            id = "J_74",
            legs = listOf(walk5m20s, ride69m20s),
            departureTimeSec = walk5m20s.startTimeSec,
            arrivalTimeSec = ride69m20s.endTimeSec
        )
        assertEquals(5, j2.displayedInitialWalkMinutes)
        assertEquals(69, j2.displayedTransitSpanMinutes)
        assertEquals(74, j2.displayedTotalDurationMinutes)
    }
}
