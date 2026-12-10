package pl.poznan.pyrtransit.domain.navigation

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.config.ZtmTariffConfig
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutDao
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutEntity
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.ui.localization.navResumeTripAction
import pl.poznan.pyrtransit.ui.localization.navRerouteSubtitle
import pl.poznan.pyrtransit.ui.localization.navStopShort
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.util.Locale

class LiveNavigationAndVirtualRiderTest {

    private fun dummyTicket(): TicketRecommendation = TicketRecommendation(
        pureDurationMinutes = 15,
        delayMinutes = 0,
        bufferMinutes = 5,
        totalEstimatedMinutes = 20,
        recommendedTimeTicket = ZtmTariffConfig.TIME_TICKETS.first(),
        tightFitWarning = null,
        totalStopsPassed = 3,
        pekaCostPln = 3.20,
        cheapestChoice = CheapestTicketChoice.PEKA_TPORTMONETKA,
        savingsPln = 0.80,
        zones = listOf("A")
    )

    private fun sampleJourneyWithTransfer(): TransitJourney {
        val stopA = LegStop("S1", "Kaponiera", "1", "A", 52.4080, 16.9120, 36_000, 36_000)
        val stopB = LegStop("S2", "Most Teatralny", "1", "A", 52.4120, 16.9120, 36_180, 36_180)
        val stopC = LegStop("S3", "Rondo Śródka", "1", "A", 52.4250, 16.9120, 36_600, 36_600)

        val stopC2 = LegStop("S3_2", "Rondo Śródka", "2", "A", 52.4254, 16.9125, 36_840, 36_840)
        val stopD = LegStop("S4", "Politechnika", "1", "A", 52.4040, 16.9490, 37_200, 37_200)

        val walkStart = JourneyLeg.WalkLeg(
            fromName = "Старт",
            toStopId = "S1",
            toName = "Kaponiera",
            fromLat = 52.4050,
            fromLon = 16.9120,
            toLat = 52.4080,
            toLon = 16.9120,
            distanceMeters = 330,
            startTimeSec = 35_700,
            endTimeSec = 36_000,
            polyline = listOf(52.4050 to 16.9120, 52.4080 to 16.9120)
        )
        val leg1 = JourneyLeg.TransitLeg(
            tripId = "T1",
            routeShortName = "12",
            routeType = 0,
            routeColorHex = "#008000",
            headsign = "Starołęka",
            shapeId = "SH1",
            delaySeconds = 0,
            stops = listOf(stopA, stopB, stopC),
            startTimeSec = 36_000,
            endTimeSec = 36_600
        )
        val transferWalk = JourneyLeg.WalkLeg(
            fromName = "Rondo Śródka 1",
            toStopId = "S3_2",
            toName = "Rondo Śródka 2",
            fromLat = 52.4250,
            fromLon = 16.9120,
            toLat = 52.4254,
            toLon = 16.9125,
            distanceMeters = 60,
            startTimeSec = 36_600,
            endTimeSec = 36_660
        )
        val leg2 = JourneyLeg.TransitLeg(
            tripId = "T2",
            routeShortName = "6",
            routeType = 0,
            routeColorHex = "#008000",
            headsign = "Miłostowo",
            shapeId = "SH2",
            delaySeconds = 0,
            stops = listOf(stopC2, stopD),
            startTimeSec = 36_840,
            endTimeSec = 37_200
        )
        val finalWalk = JourneyLeg.WalkLeg(
            fromName = "Politechnika",
            toStopId = "DEST",
            toName = "Кампус",
            fromLat = 52.4040,
            fromLon = 16.9490,
            toLat = 52.4030,
            toLon = 16.9500,
            distanceMeters = 130,
            startTimeSec = 37_200,
            endTimeSec = 37_320
        )

        return TransitJourney(
            id = "J_TEST_1",
            legs = listOf(walkStart, leg1, transferWalk, leg2, finalWalk),
            departureTimeSec = 35_700,
            arrivalTimeSec = 37_320,
            transferCount = 1,
            ticketRecommendation = dummyTicket(),
            catchability = null
        )
    }

    @Test
    fun `roundCountdownMinutes uses nearest-minute formula without sticking at 1 min`() {
        val now = 1_000_000L
        assertEquals(0, NavigationTimeUtils.roundCountdownMinutes(now - 5_000L, now))
        assertEquals(0, NavigationTimeUtils.roundCountdownMinutes(now + 29_999L, now))
        assertEquals(1, NavigationTimeUtils.roundCountdownMinutes(now + 30_000L, now))
        assertEquals(1, NavigationTimeUtils.roundCountdownMinutes(now + 89_999L, now))
        assertEquals(2, NavigationTimeUtils.roundCountdownMinutes(now + 90_000L, now))
    }

    @Test
    fun `power tracking profiles control GPS activation in ON_BOARD accurately`() {
        // ECO: GPS OFF in ON_BOARD when far (> 90s to exit)
        val ecoFar = TripNavigationStateMachine.computeGpsRequirement(
            phase = TripPhase.ON_BOARD,
            powerMode = PowerTrackingMode.ECO,
            distanceToAlightMeters = 1_500.0,
            etaToAlightSec = 240,
            hasFollowingWalk = true
        )
        assertFalse(ecoFar.first)

        // ECO: GPS wakes up 60-90s before arrival if there is a following walk
        val ecoWake = TripNavigationStateMachine.computeGpsRequirement(
            phase = TripPhase.ON_BOARD,
            powerMode = PowerTrackingMode.ECO,
            distanceToAlightMeters = 450.0,
            etaToAlightSec = 75,
            hasFollowingWalk = true
        )
        assertTrue(ecoWake.first)
        assertTrue(ecoWake.second)
        assertTrue(ecoWake.third)

        // BALANCED: GPS sleeps > 900m, wakes up with HIGH_ACCURACY <= 900m
        val balFar = TripNavigationStateMachine.computeGpsRequirement(
            phase = TripPhase.ON_BOARD,
            powerMode = PowerTrackingMode.BALANCED,
            distanceToAlightMeters = 1_100.0,
            etaToAlightSec = 200,
            hasFollowingWalk = true
        )
        assertFalse(balFar.first)

        val balNear = TripNavigationStateMachine.computeGpsRequirement(
            phase = TripPhase.ON_BOARD,
            powerMode = PowerTrackingMode.BALANCED,
            distanceToAlightMeters = 850.0,
            etaToAlightSec = 140,
            hasFollowingWalk = true
        )
        assertTrue(balNear.first)
        assertTrue(balNear.second)

        // PRECISE: GPS always ON
        val precise = TripNavigationStateMachine.computeGpsRequirement(
            phase = TripPhase.ON_BOARD,
            powerMode = PowerTrackingMode.PRECISE,
            distanceToAlightMeters = 5_000.0,
            etaToAlightSec = 600,
            hasFollowingWalk = false
        )
        assertTrue(precise.first)
        assertTrue(precise.second)
    }

    @Test
    fun `state machine transitions automatically on speed above 15 kmh and completes only after 15s inside 45m`() {
        val sm = TripNavigationStateMachine()
        val journey = sampleJourneyWithTransfer()
        val shape1 = listOf(52.4080 to 16.9120, 52.4120 to 16.9120, 52.4250 to 16.9120)

        var nowMs = 1_700_000_000_000L
        sm.startTrip(journey, PowerTrackingMode.BALANCED, nowMs)
        assertEquals(TripPhase.WALKING_TO_STOP, sm.state.value.phase)

        // Arrive at stop S1 -> WAITING_AT_STOP
        nowMs += 60_000L
        var st = sm.onTick(
            nowMillis = nowMs,
            nowSec = 35_950,
            deviceLocation = DeviceLocationSample(52.4080, 16.9120, speedMps = 1.0f, bearingDeg = 0f, timestampMs = nowMs),
            matchedVehicle = null,
            shapePoints = shape1,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.WAITING_AT_STOP, st.phase)

        // Moving North (bearing 0 deg) along shape1 at 7 m/s (25.2 km/h > 15 km/h) -> ON_BOARD
        nowMs += 10_000L
        st = sm.onTick(
            nowMillis = nowMs,
            nowSec = 36_010,
            deviceLocation = DeviceLocationSample(52.4090, 16.9120, speedMps = 7.0f, bearingDeg = 0f, timestampMs = nowMs),
            matchedVehicle = null,
            shapePoints = shape1,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.ON_BOARD, st.phase)

        // Mid-ride with network lost -> Dead-man switch activates schedule fallback
        nowMs += 60_000L
        st = sm.onTick(
            nowMillis = nowMs,
            nowSec = 36_300,
            deviceLocation = null,
            matchedVehicle = null,
            shapePoints = shape1,
            tripDelaySec = 0,
            isNetworkAvailable = false
        )
        assertTrue(st.isActive)
        assertEquals(TripPhase.ON_BOARD, st.phase)
        assertTrue(st.isScheduleFallback)

        // Even far past arrival time, route NEVER auto-resets!
        nowMs += 3_600_000L
        st = sm.onTick(
            nowMillis = nowMs,
            nowSec = 42_000,
            deviceLocation = null,
            matchedVehicle = null,
            shapePoints = shape1,
            tripDelaySec = 0,
            isNetworkAvailable = false
        )
        assertTrue(st.isActive)

        // Test destination hold: create single-walk journey to verify <45m for 15s rule
        val walkOnly = journey.copy(id = "WALK_ONLY", legs = listOf(journey.legs.last()))
        sm.startTrip(walkOnly, PowerTrackingMode.BALANCED, nowMs)
        assertEquals(TripPhase.FINAL_WALK, sm.state.value.phase)

        // Enter < 45m radius at t=0 -> still FINAL_WALK (0s hold)
        st = sm.onTick(
            nowMillis = nowMs,
            nowSec = 37_300,
            deviceLocation = DeviceLocationSample(52.40305, 16.9500, timestampMs = nowMs),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.FINAL_WALK, st.phase)

        // At t+10s -> still FINAL_WALK
        st = sm.onTick(
            nowMillis = nowMs + 10_000L,
            nowSec = 37_310,
            deviceLocation = DeviceLocationSample(52.40305, 16.9500, timestampMs = nowMs + 10_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.FINAL_WALK, st.phase)
        assertEquals(10, st.destinationHoldSeconds)

        // At t+16s -> COMPLETED!
        st = sm.onTick(
            nowMillis = nowMs + 16_000L,
            nowSec = 37_316,
            deviceLocation = DeviceLocationSample(52.40305, 16.9500, timestampMs = nowMs + 16_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.COMPLETED, st.phase)
    }

    @Test
    fun `virtual rider tracks exact vehicle feed without artificial stepping and falls back to schedule when offline`() {
        val tracker = VirtualRiderTracker()
        val journey = sampleJourneyWithTransfer()
        val leg = journey.transitLegs.first()
        val shape = listOf(52.4080 to 16.9120, 52.4120 to 16.9120, 52.4250 to 16.9120)

        val t0 = 1_700_000_000_000L
        val vehicle0 = LiveVehicle(
            vehicleId = "V100",
            label = "12",
            tripId = "T1",
            routeId = "12",
            latitude = 52.4085,
            longitude = 16.9120,
            bearing = 0f,
            timestampEpochSec = t0 / 1_000L,
            speedMps = 10.0f
        )

        val est0 = tracker.estimatePosition(leg, shape, vehicle0, t0, 36_020, 0, isNetworkAvailable = true)
        assertEquals(PositionSource.VEHICLE_TRACKER, est0.source)
        assertFalse(est0.isScheduleFallback)
        assertEquals(52.4085, est0.position.latitude, 1e-5)

        // 5 seconds later with the SAME vehicle packet -> stays at exact reported vehicle coordinates (no small-step extrapolation)
        val est5 = tracker.estimatePosition(leg, shape, vehicle0, t0 + 5_000L, 36_025, 0, isNetworkAvailable = true)
        assertEquals(PositionSource.VEHICLE_TRACKER, est5.source)
        assertEquals(est0.position.latitude, est5.position.latitude, 1e-6)
        assertEquals(est0.position.longitude, est5.position.longitude, 1e-6)

        // New vehicle packet arrives -> updates directly to new coordinates
        val vehicle1 = vehicle0.copy(latitude = 52.4105, timestampEpochSec = (t0 + 10_000L) / 1_000L)
        val est10 = tracker.estimatePosition(leg, shape, vehicle1, t0 + 10_000L, 36_030, 0, isNetworkAvailable = true)
        assertEquals(52.4105, est10.position.latitude, 1e-5)

        // Network lost -> Dead-man switch activates schedule fallback
        val estOffline = tracker.estimatePosition(leg, shape, vehicle1, t0 + 15_000L, 36_180, 60, isNetworkAvailable = false)
        assertEquals(PositionSource.SCHEDULE_FALLBACK, estOffline.source)
        assertTrue(estOffline.isScheduleFallback)
    }

    @Test
    fun `off-graph walker switches to direct ray on deviation over 28m with positive closure rate`() {
        val walker = OffGraphWalker()
        val plannedLine = listOf(52.4050 to 16.9120, 52.4080 to 16.9120)
        val targetLat = 52.4080
        val targetLon = 16.9120

        // User cuts through courtyard ~60m East of planned OSRM line, steadily approaching target
        val t0 = 100_000L
        walker.update(DeviceLocationSample(52.4055, 16.9130, speedMps = 1.4f, timestampMs = t0), plannedLine, targetLat, targetLon)
        walker.update(DeviceLocationSample(52.4060, 16.9129, speedMps = 1.4f, timestampMs = t0 + 5_000L), plannedLine, targetLat, targetLon)
        val res = walker.update(DeviceLocationSample(52.4065, 16.9128, speedMps = 2.5f, timestampMs = t0 + 10_000L), plannedLine, targetLat, targetLon)

        assertTrue(res.deviationMeters > 28.0)
        assertTrue(res.closureRateMps > 0.25)
        assertTrue(res.isUsingDirectShortcutRay)
        assertNotNull(res.rayFrom)
        assertNotNull(res.rayTo)
        // Speed must be clamped to [1.0, 1.8] m/s
        assertEquals(1.8, res.clampedSpeedMps, 0.001)
    }

    @Test
    fun `walk shortcut repository learns median duration after 2 faster approaches`() = runTest {
        val fakeStorage = HashMap<String, WalkShortcutEntity>()
        val fakeDao = object : WalkShortcutDao {
            override suspend fun get(geohash: String, stopId: String): WalkShortcutEntity? =
                fakeStorage["$geohash:$stopId"]

            override suspend fun getLearnedForGeohash(geohash: String, minCount: Int): List<WalkShortcutEntity> =
                fakeStorage.values.filter { it.startGeohash == geohash && it.fasterCount >= minCount }

            override suspend fun getAllLearned(minCount: Int): List<WalkShortcutEntity> =
                fakeStorage.values.filter { it.fasterCount >= minCount }

            override suspend fun upsert(entity: WalkShortcutEntity) {
                fakeStorage["${entity.startGeohash}:${entity.stopId}"] = entity
            }

            override suspend fun clearAll() {
                fakeStorage.clear()
            }
        }
        val repo = WalkShortcutRepository(fakeDao)

        // 1st faster walk -> recorded, not yet learned
        val learned1 = repo.recordApproach(
            CompletedWalkApproach(52.4050, 16.9120, "S1", actualDurationSec = 140, estimatedOsrmDurationSec = 240)
        )
        assertFalse(learned1)
        assertTrue(repo.getLearnedWalkTimesForOrigin(52.4050, 16.9120).isEmpty())

        // 2nd faster walk -> learned! median(140, 160) = 150
        val learned2 = repo.recordApproach(
            CompletedWalkApproach(52.4050, 16.9120, "S1", actualDurationSec = 160, estimatedOsrmDurationSec = 240)
        )
        assertTrue(learned2)
        val learnedMap = repo.getLearnedWalkTimesForOrigin(52.4050, 16.9120)
        assertEquals(150, learnedMap["S1"])
    }

    @Test
    fun `live reroute engine detects missed transfer by delay and passed connecting vehicle`() {
        val engine = LiveRerouteEngine(RaptorEngine())
        val journey = sampleJourneyWithTransfer()
        val navState = NavigationState(
            isActive = true,
            journey = journey,
            phase = TripPhase.ON_BOARD,
            currentTransitLegIndex = 0
        )

        // Trigger 1: leg1 delayed by +300s (ETA 36900 + buffer > ETD2 36840)
        val missedByDelay = engine.detectDisruption(
            state = navState,
            vehicles = emptyList(),
            delayLookup = { tripId, _ -> if (tripId == "T1") 300 else 0 },
            tripSettings = TripSettings()
        )
        assertNotNull(missedByDelay)
        assertEquals(RerouteTriggerReason.TRANSFER_MISSED_BY_DELAY, missedByDelay!!.reason)
        assertTrue(missedByDelay.isCritical)
        assertEquals("12", missedByDelay.affectedRouteShortName)
        assertEquals(5, missedByDelay.delayMinutes)
        assertEquals("6", missedByDelay.connectingRouteShortName)
        assertEquals("Rondo Śródka", missedByDelay.transferStopName)

        // Trigger 2: connecting vehicle for T2 already at stop S4 (passed transfer platform S3_2)
        val passedVehicle = LiveVehicle(
            vehicleId = "V2",
            label = "6",
            tripId = "T2",
            routeId = "6",
            latitude = 52.4040,
            longitude = 16.9490,
            bearing = 90f,
            timestampEpochSec = 1_700_000_000L,
            currentStopId = "S4"
        )
        val passedCheck = engine.detectDisruption(
            state = navState,
            vehicles = listOf(passedVehicle),
            delayLookup = { _, _ -> 0 },
            tripSettings = TripSettings()
        )
        assertNotNull(passedCheck)
        assertEquals(RerouteTriggerReason.CONNECTING_VEHICLE_PASSED, passedCheck!!.reason)
        assertTrue(passedCheck.isCritical)
        assertEquals("6", passedCheck.connectingRouteShortName)

        // No disruption when everything is on time and connecting vehicle hasn't passed
        val okCheck = engine.detectDisruption(
            state = navState,
            vehicles = emptyList(),
            delayLookup = { _, _ -> 0 },
            tripSettings = TripSettings()
        )
        assertNull(okCheck)
    }

    @Test
    fun `direct route and final transit leg never trigger missed transfer disruption`() {
        val engine = LiveRerouteEngine(RaptorEngine())
        val transferJourney = sampleJourneyWithTransfer()

        // 1. Final transit leg (index 1 of 2) with heavy delay (+600s) -> NO transfer disruption
        val lastLegState = NavigationState(
            isActive = true,
            journey = transferJourney,
            phase = TripPhase.ON_BOARD,
            currentTransitLegIndex = 1
        )
        assertNull(
            engine.detectDisruption(
                state = lastLegState,
                vehicles = emptyList(),
                delayLookup = { _, _ -> 600 },
                tripSettings = TripSettings()
            )
        )

        // 2. Direct single-leg route with heavy delay (+600s) while ON_BOARD -> NO transfer disruption
        val directJourney = transferJourney.copy(
            id = "DIRECT_TEST",
            legs = listOf(transferJourney.transitLegs.first()),
            transferCount = 0
        )
        val directOnBoardState = NavigationState(
            isActive = true,
            journey = directJourney,
            phase = TripPhase.ON_BOARD,
            currentTransitLegIndex = 0
        )
        assertNull(
            engine.detectDisruption(
                state = directOnBoardState,
                vehicles = emptyList(),
                delayLookup = { _, _ -> 600 },
                tripSettings = TripSettings()
            )
        )
    }

    @Test
    fun `live navigation strings are localized across all 5 languages with route and delay details`() {
        val proposal = RerouteProposal(
            reason = RerouteTriggerReason.TRANSFER_MISSED_BY_DELAY,
            isCritical = true,
            anchorStopName = "Kaponiera",
            options = emptyList(),
            affectedRouteShortName = "12",
            delayMinutes = 5,
            connectingRouteShortName = "6"
        )

        val expectedStops = mapOf(
            AppLanguage.RU to "Прекратить",
            AppLanguage.UK to "Припинити",
            AppLanguage.PL to "Zakończ",
            AppLanguage.DE to "Beenden",
            AppLanguage.EN to "Stop"
        )
        val expectedResumes = mapOf(
            AppLanguage.RU to "Вернуться",
            AppLanguage.UK to "Повернутися",
            AppLanguage.PL to "Wróć",
            AppLanguage.DE to "Zurück",
            AppLanguage.EN to "Resume"
        )

        for (lang in listOf(AppLanguage.RU, AppLanguage.UK, AppLanguage.PL, AppLanguage.DE, AppLanguage.EN)) {
            val s = stringsFor(lang, Locale.ENGLISH)
            assertEquals(expectedStops[lang], s.navStopShort)
            assertEquals(expectedResumes[lang], s.navResumeTripAction)
            val subtitle = s.navRerouteSubtitle(proposal)
            assertTrue("Missing route 12 in $lang subtitle: $subtitle", subtitle.contains("12"))
            assertTrue("Missing delay +5 in $lang subtitle: $subtitle", subtitle.contains("+5"))
            assertTrue("Missing connecting route 6 in $lang subtitle: $subtitle", subtitle.contains("6"))
        }
    }
}
