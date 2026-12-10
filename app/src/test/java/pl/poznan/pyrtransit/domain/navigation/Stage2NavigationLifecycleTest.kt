package pl.poznan.pyrtransit.domain.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator

class Stage2NavigationLifecycleTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun buildJourney(hasTransfer: Boolean = true, hasFinalWalk: Boolean = true): TransitJourney {
        val stopsLeg1 = listOf(
            LegStop("cur_S1", "Kaponiera", "1", "A", 52.4080, 16.9120, sec(10, 0), sec(10, 0)),
            LegStop("cur_S2", "Most Teatralny", "1", "A", 52.4160, 16.9120, sec(10, 3), sec(10, 3)),
            LegStop("cur_S3", "Słowiańska", "1", "A", 52.4260, 16.9120, sec(10, 6), sec(10, 6)),
            LegStop("cur_S4", "Kurpińskiego", "1", "A", 52.4400, 16.9120, sec(10, 10), sec(10, 10))
        )
        val walkOrigin = JourneyLeg.WalkLeg(
            fromName = "Origin",
            toStopId = "cur_S1",
            toName = "Kaponiera",
            fromLat = 52.4050,
            fromLon = 16.9120,
            toLat = 52.4080,
            toLon = 16.9120,
            distanceMeters = 330,
            startTimeSec = sec(9, 55),
            endTimeSec = sec(10, 0)
        )
        val leg1 = JourneyLeg.TransitLeg(
            tripId = "cur_T14",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = null,
            headsign = "Piątkowo",
            shapeId = "SH_14",
            delaySeconds = 0,
            stops = stopsLeg1,
            startTimeSec = sec(10, 0),
            endTimeSec = sec(10, 10)
        )

        val legs = mutableListOf<JourneyLeg>(walkOrigin, leg1)
        if (hasTransfer) {
            val transferWalk = JourneyLeg.WalkLeg(
                fromName = "Kurpińskiego",
                toStopId = "cur_S5",
                toName = "Kurpińskiego Bus",
                fromLat = 52.4400,
                fromLon = 16.9120,
                toLat = 52.4408,
                toLon = 16.9128,
                distanceMeters = 105,
                startTimeSec = sec(10, 10),
                endTimeSec = sec(10, 12)
            )
            val leg2 = JourneyLeg.TransitLeg(
                tripId = "cur_T174",
                routeShortName = "174",
                routeType = 3,
                routeColorHex = null,
                headsign = "Umultowo",
                shapeId = "SH_174",
                delaySeconds = 0,
                stops = listOf(
                    LegStop("cur_S5", "Kurpińskiego Bus", "2", "A", 52.4408, 16.9128, sec(10, 14), sec(10, 14)),
                    LegStop("cur_S6", "Umultowo", "1", "A", 52.4550, 16.9250, sec(10, 20), sec(10, 20))
                ),
                startTimeSec = sec(10, 14),
                endTimeSec = sec(10, 20)
            )
            legs.add(transferWalk)
            legs.add(leg2)
        }

        if (hasFinalWalk) {
            val lastStop = (legs.last() as JourneyLeg.TransitLeg).alightingStop
            legs.add(
                JourneyLeg.WalkLeg(
                    fromName = lastStop.stopName,
                    toStopId = "DEST",
                    toName = "Destination",
                    fromLat = lastStop.latitude,
                    fromLon = lastStop.longitude,
                    toLat = lastStop.latitude + 0.0012,
                    toLon = lastStop.longitude + 0.0012,
                    distanceMeters = 155,
                    startTimeSec = legs.last().endTimeSec,
                    endTimeSec = legs.last().endTimeSec + 135
                )
            )
        }

        val endSec = legs.last().endTimeSec
        val ticket = ZtmTicketCalculator.calculate(15, 0, 3, setOf("A"))
        return TransitJourney(
            id = "STAGE2_J_${hasTransfer}_${hasFinalWalk}",
            legs = legs,
            departureTimeSec = walkOrigin.startTimeSec,
            arrivalTimeSec = endSec,
            transferCount = if (hasTransfer) 1 else 0,
            ticketRecommendation = ticket,
            catchability = null
        )
    }

    @Test
    fun autoBoarding_worksFromWalkingWaitingAndTransferWalkWithFallbackStops_andUpdatesGpsImmediately() {
        val journey = buildJourney(hasTransfer = true, hasFinalWalk = true)
        val sm = TripNavigationStateMachine()
        val nowMs = 1_700_000_000_000L

        // 1. Auto-boarding directly from WALKING_TO_STOP even when shapePoints is empty (falls back to leg.stops)
        sm.startTrip(journey, PowerTrackingMode.ECO, nowMs)
        assertEquals(TripPhase.WALKING_TO_STOP, sm.state.value.phase)
        assertTrue(sm.state.value.gpsRequired)

        var st = sm.onTick(
            nowMillis = nowMs + 10_000L,
            nowSec = sec(10, 1),
            deviceLocation = DeviceLocationSample(52.4090, 16.9120, speedMps = 6.5f, bearingDeg = 0f, timestampMs = nowMs + 10_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.ON_BOARD, st.phase)
        assertEquals(3, st.stopsRemaining)
        assertEquals(3, st.totalStopsInCurrentLeg)
        // In ECO mode far from alighting stop (> 90s), GPS must turn OFF immediately on boarding
        assertFalse(st.gpsRequired)
        assertEquals(PositionSource.VEHICLE_TRACKER, st.positionSource)

        // 2. Arrive at alighting stop S4 (leg1 ends) -> enters TRANSFER_WALK
        st = sm.onTick(
            nowMillis = nowMs + 600_000L,
            nowSec = sec(10, 10),
            deviceLocation = DeviceLocationSample(52.4400, 16.9120, speedMps = 1.0f, timestampMs = nowMs + 600_000L),
            matchedVehicle = LiveVehicle("V14", "14", "cur_T14", "14", 52.4400, 16.9120, 0f, (nowMs + 600_000L) / 1000L, currentStopId = "cur_S4", speedMps = 0.5f),
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.TRANSFER_WALK, st.phase)
        assertEquals(1, st.currentTransitLegIndex)
        assertTrue(st.gpsRequired)

        // 3. Auto-boarding from TRANSFER_WALK on second leg (> 15 km/h NE bearing ~30 deg)
        st = sm.onTick(
            nowMillis = nowMs + 840_000L,
            nowSec = sec(10, 15),
            deviceLocation = DeviceLocationSample(52.4430, 16.9150, speedMps = 6.0f, bearingDeg = 30f, timestampMs = nowMs + 840_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.ON_BOARD, st.phase)
        assertEquals(1, st.currentTransitLegIndex)
        assertFalse(st.gpsRequired)
    }

    @Test
    fun manualBoarding_confirmOnBoardManuallyWorksFromWalkWaitingAndTransfer() {
        val journey = buildJourney(hasTransfer = true, hasFinalWalk = true)
        val sm = TripNavigationStateMachine()
        val nowMs = 1_700_000_000_000L

        sm.startTrip(journey, PowerTrackingMode.BALANCED, nowMs)
        assertEquals(TripPhase.WALKING_TO_STOP, sm.state.value.phase)
        sm.confirmOnBoardManually(nowMs + 5_000L)
        assertEquals(TripPhase.ON_BOARD, sm.state.value.phase)
        // Far from S4 (~3.5 km > 900 m): BALANCED puts phone GPS to sleep
        assertFalse(sm.state.value.gpsRequired)

        // Manual confirm from WAITING_AT_STOP
        sm.startTrip(journey, PowerTrackingMode.PRECISE, nowMs)
        sm.onTick(
            nowMillis = nowMs + 30_000L,
            nowSec = sec(9, 59),
            deviceLocation = DeviceLocationSample(52.4080, 16.9120, speedMps = 0.5f, timestampMs = nowMs + 30_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.WAITING_AT_STOP, sm.state.value.phase)
        sm.confirmOnBoardManually(nowMs + 60_000L)
        assertEquals(TripPhase.ON_BOARD, sm.state.value.phase)
        assertTrue(sm.state.value.gpsRequired)
        assertTrue(sm.state.value.gpsHighAccuracy)
    }

    @Test
    fun balancedMode_wakesUpWithin900mAndUses1050mHysteresisToPreventFlapping() {
        val journey = buildJourney(hasTransfer = false, hasFinalWalk = true)
        val sm = TripNavigationStateMachine()
        val nowMs = 1_700_000_000_000L
        val shape = listOf(52.4080 to 16.9120, 52.4160 to 16.9120, 52.4260 to 16.9120, 52.4400 to 16.9120)

        sm.startTrip(journey, PowerTrackingMode.BALANCED, nowMs)
        sm.confirmOnBoardManually(nowMs)

        // 1. Far from S4 (at 52.4160 -> ~2,670 m away): GPS sleeps
        var st = sm.onTick(
            nowMillis = nowMs + 120_000L,
            nowSec = sec(10, 3),
            deviceLocation = null,
            matchedVehicle = LiveVehicle("V14", "14", "cur_T14", "14", 52.4160, 16.9120, 0f, (nowMs + 120_000L) / 1000L, speedMps = 10f),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertFalse(st.gpsRequired)
        assertEquals(PositionSource.VEHICLE_TRACKER, st.positionSource)

        // 2. Vehicle approaches ~780 m from S4 (52.4330): wakes HIGH_ACCURACY GPS
        st = sm.onTick(
            nowMillis = nowMs + 360_000L,
            nowSec = sec(10, 7),
            deviceLocation = null,
            matchedVehicle = LiveVehicle("V14", "14", "cur_T14", "14", 52.4330, 16.9120, 0f, (nowMs + 360_000L) / 1000L, speedMps = 10f),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertTrue(st.gpsRequired)
        assertTrue(st.gpsHighAccuracy)
        assertTrue(st.gpsWokenForExit)

        // 3. Even if noisy GPS drifts momentarily to ~970 m (within 1050 m hysteresis band), GPS stays ON (no flapping!)
        st = sm.onTick(
            nowMillis = nowMs + 365_000L,
            nowSec = sec(10, 7, 5),
            deviceLocation = DeviceLocationSample(52.4313, 16.9120, speedMps = 8f, timestampMs = nowMs + 365_000L),
            matchedVehicle = LiveVehicle("V14", "14", "cur_T14", "14", 52.4313, 16.9120, 0f, (nowMs + 365_000L) / 1000L, speedMps = 8f),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertTrue("GPS should stay awake inside 1050m hysteresis band", st.gpsRequired)
        assertTrue(st.gpsWokenForExit)
        assertEquals(PositionSource.DEVICE_GPS, st.positionSource)
    }

    @Test
    fun ecoMode_deadManSwitch_headsUpAlert_andConditionalPreExitGpsWakeup() {
        val shape = listOf(52.4080 to 16.9120, 52.4160 to 16.9120, 52.4260 to 16.9120, 52.4400 to 16.9120)
        val nowMs = 1_700_000_000_000L

        // A. Trip with following walk -> wakes GPS 60-90s before exit + fires 1-stop Heads-Up alert
        val journeyWithWalk = buildJourney(hasTransfer = false, hasFinalWalk = true)
        val sm = TripNavigationStateMachine()
        sm.startTrip(journeyWithWalk, PowerTrackingMode.ECO, nowMs)
        sm.confirmOnBoardManually(nowMs)

        // Vehicle loses signal offline mid-trip (10:05:30 with +60s delay -> between S2 10:04 and S3 10:07, eta 330s -> GPS stays OFF)
        var st = sm.onTick(
            nowMillis = nowMs + 270_000L,
            nowSec = sec(10, 5, 30),
            deviceLocation = null,
            matchedVehicle = null,
            shapePoints = shape,
            tripDelaySec = 60,
            isNetworkAvailable = false
        )
        assertEquals(PositionSource.SCHEDULE_FALLBACK, st.positionSource)
        assertTrue(st.isScheduleFallback)
        assertFalse(st.gpsRequired)
        assertEquals(2, st.stopsRemaining)
        assertEquals(null, st.exitAlertLegIndex)

        // At 1 stop remaining (~70s before effective alight 10:11:00 = sec(10, 9, 50)): Heads-Up alert + GPS wake!
        st = sm.onTick(
            nowMillis = nowMs + 590_000L,
            nowSec = sec(10, 9, 50),
            deviceLocation = null,
            matchedVehicle = LiveVehicle(
                "V14", "14", "cur_T14", "14", 52.4265, 16.9120, 0f,
                (nowMs + 590_000L) / 1000L, currentStopId = "S3", speedMps = 9f
            ),
            shapePoints = shape,
            tripDelaySec = 60,
            isNetworkAvailable = true
        )
        assertEquals(2, st.currentStopIndex) // Resolved via prefix-stripped S3 == cur_S3
        assertEquals(1, st.stopsRemaining)
        assertEquals(0, st.exitAlertLegIndex)
        assertTrue("ECO must wake phone GPS 60-90s before exit when walk follows", st.gpsRequired)
        assertTrue(st.gpsHighAccuracy)
        assertTrue(st.gpsWokenForExit)

        // B. Trip WITHOUT following walk (alighting stop IS final destination) -> ECO does NOT wake GPS early
        val journeyNoWalk = buildJourney(hasTransfer = false, hasFinalWalk = false)
        val smNoWalk = TripNavigationStateMachine()
        smNoWalk.startTrip(journeyNoWalk, PowerTrackingMode.ECO, nowMs)
        smNoWalk.confirmOnBoardManually(nowMs)

        val stNoWalk = smNoWalk.onTick(
            nowMillis = nowMs + 590_000L,
            nowSec = sec(10, 9, 50),
            deviceLocation = null,
            matchedVehicle = LiveVehicle("V14", "14", "cur_T14", "14", 52.4265, 16.9120, 0f, (nowMs + 590_000L) / 1000L, currentStopId = "cur_S3", speedMps = 9f),
            shapePoints = shape,
            tripDelaySec = 60,
            isNetworkAvailable = true
        )
        assertEquals(0, stNoWalk.exitAlertLegIndex)
        assertFalse("ECO keeps GPS OFF when no walk follows alighting stop", stNoWalk.gpsRequired)
    }

    @Test
    fun destinationCompletionHold_resetsIfUserStepsOutside45m_andCompletesAfterContinuous15s() {
        val journey = buildJourney(hasTransfer = false, hasFinalWalk = true)
        val finalWalk = journey.legs.last() as JourneyLeg.WalkLeg
        val walkOnly = journey.copy(id = "WALK_HOLD_TEST", legs = listOf(finalWalk))
        val sm = TripNavigationStateMachine()
        val nowMs = 1_700_000_000_000L

        sm.startTrip(walkOnly, PowerTrackingMode.PRECISE, nowMs)
        assertEquals(TripPhase.FINAL_WALK, sm.state.value.phase)

        // Enter < 45m at t=0
        var st = sm.onTick(
            nowMillis = nowMs,
            nowSec = sec(10, 12),
            deviceLocation = DeviceLocationSample(finalWalk.toLat, finalWalk.toLon, timestampMs = nowMs),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.FINAL_WALK, st.phase)
        assertEquals(0, st.destinationHoldSeconds)

        // Hold for 10s inside < 45m -> still FINAL_WALK
        st = sm.onTick(
            nowMillis = nowMs + 10_000L,
            nowSec = sec(10, 12, 10),
            deviceLocation = DeviceLocationSample(finalWalk.toLat, finalWalk.toLon, timestampMs = nowMs + 10_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(10, st.destinationHoldSeconds)
        assertEquals(TripPhase.FINAL_WALK, st.phase)

        // Step outside > 45m (approx +100m North) -> hold timer resets to 0
        st = sm.onTick(
            nowMillis = nowMs + 12_000L,
            nowSec = sec(10, 12, 12),
            deviceLocation = DeviceLocationSample(finalWalk.toLat + 0.001, finalWalk.toLon, timestampMs = nowMs + 12_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(0, st.destinationHoldSeconds)
        assertEquals(TripPhase.FINAL_WALK, st.phase)

        // Re-enter < 45m at t=15s, verify at t=29s still waiting (14s < 15s), then at t=31s COMPLETED (16s >= 15s)
        sm.onTick(nowMs + 15_000L, sec(10, 12, 15), DeviceLocationSample(finalWalk.toLat, finalWalk.toLon, timestampMs = nowMs + 15_000L), null, emptyList(), 0, true)
        st = sm.onTick(nowMs + 29_000L, sec(10, 12, 29), DeviceLocationSample(finalWalk.toLat, finalWalk.toLon, timestampMs = nowMs + 29_000L), null, emptyList(), 0, true)
        assertEquals(TripPhase.FINAL_WALK, st.phase)
        assertEquals(14, st.destinationHoldSeconds)

        st = sm.onTick(nowMs + 31_000L, sec(10, 12, 31), DeviceLocationSample(finalWalk.toLat, finalWalk.toLon, timestampMs = nowMs + 31_000L), null, emptyList(), 0, true)
        assertEquals(TripPhase.COMPLETED, st.phase)
        assertFalse(st.gpsRequired)
        assertFalse(st.gpsHighAccuracy)
        assertNotNull(st.estimatedPosition)
    }

    @Test
    fun setPowerMode_switchesImmediatelyBetweenEcoBalancedAndPrecise() {
        val journey = buildJourney(hasTransfer = false, hasFinalWalk = true)
        val sm = TripNavigationStateMachine()
        val nowMs = 1_700_000_000_000L

        sm.startTrip(journey, PowerTrackingMode.PRECISE, nowMs)
        sm.confirmOnBoardManually(nowMs)
        assertTrue(sm.state.value.gpsRequired)

        sm.setPowerMode(PowerTrackingMode.ECO, nowMs)
        assertEquals(PowerTrackingMode.ECO, sm.state.value.powerMode)
        assertFalse(sm.state.value.gpsRequired)

        sm.setPowerMode(PowerTrackingMode.PRECISE, nowMs)
        assertEquals(PowerTrackingMode.PRECISE, sm.state.value.powerMode)
        assertTrue(sm.state.value.gpsRequired)
        assertTrue(sm.state.value.gpsHighAccuracy)
    }
}
