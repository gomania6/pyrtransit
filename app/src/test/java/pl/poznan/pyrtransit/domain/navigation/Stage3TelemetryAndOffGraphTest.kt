package pl.poznan.pyrtransit.domain.navigation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutDao
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutEntity
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.RouteLineOffsetCalculator
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import kotlin.math.abs

class Stage3TelemetryAndOffGraphTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun buildTwoLegJourney(): TransitJourney {
        val stopsLeg1 = listOf(
            LegStop("cur_S1", "Kaponiera", "1", "A", 52.4080, 16.9120, sec(10, 0), sec(10, 0)),
            LegStop("cur_S2", "Most Teatralny", "1", "A", 52.4160, 16.9120, sec(10, 3), sec(10, 3)),
            LegStop("cur_S3", "Słowiańska", "1", "A", 52.4260, 16.9120, sec(10, 6), sec(10, 6)),
            LegStop("cur_S4", "Kurpińskiego", "1", "A", 52.4400, 16.9120, sec(10, 10), sec(10, 10))
        )
        val leg1 = JourneyLeg.TransitLeg(
            tripId = "cur_T14",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = "#10B981",
            headsign = "Piątkowo",
            shapeId = "SH_14",
            delaySeconds = 0,
            stops = stopsLeg1,
            startTimeSec = sec(10, 0),
            endTimeSec = sec(10, 10)
        )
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
            routeColorHex = "#2563EB",
            headsign = "Umultowo",
            shapeId = "SH_174",
            delaySeconds = 0,
            stops = listOf(
                LegStop("cur_S5", "Kurpińskiego Bus", "2", "A", 52.4408, 16.9128, sec(10, 12), sec(10, 12)),
                LegStop("cur_S6", "Umultowo", "1", "A", 52.4550, 16.9250, sec(10, 18), sec(10, 18))
            ),
            startTimeSec = sec(10, 12),
            endTimeSec = sec(10, 18)
        )
        return TransitJourney(
            id = "STAGE3_TEST",
            legs = listOf(leg1, transferWalk, leg2),
            departureTimeSec = sec(10, 0),
            arrivalTimeSec = sec(10, 18),
            transferCount = 1,
            ticketRecommendation = ZtmTicketCalculator.calculate(18, 0, 4, setOf("A")),
            catchability = null
        )
    }

    @Test
    fun `on-board hides user marker until 180m pre-exit release and smooths vehicle with local GPS`() {
        val sm = TripNavigationStateMachine()
        val journey = buildTwoLegJourney()
        val shape = listOf(
            52.4080 to 16.9120,
            52.4160 to 16.9120,
            52.4260 to 16.9120,
            52.4400 to 16.9120
        )
        val t0 = 1_700_000_000_000L
        sm.startTrip(journey, PowerTrackingMode.PRECISE, t0)
        sm.confirmOnBoardManually(t0)

        val liveVeh = LiveVehicle(
            vehicleId = "V14",
            label = "14",
            tripId = "cur_T14",
            routeId = "14",
            latitude = 52.4100,
            longitude = 16.9120,
            bearing = 0f,
            timestampEpochSec = t0 / 1_000L,
            currentStopId = "cur_S1",
            speedMps = 10.0f
        )

        // Far from alighting (> 180 m, >= 2 stops left): user dot is merged/hidden, local GPS smooths vehicle along shape
        var st = sm.onTick(
            nowMillis = t0 + 4_000L,
            nowSec = sec(10, 1),
            deviceLocation = DeviceLocationSample(52.4112, 16.91215, speedMps = 11.0f, bearingDeg = 2f, timestampMs = t0 + 4_000L),
            matchedVehicle = liveVeh,
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.ON_BOARD, st.phase)
        assertFalse("User marker must be hidden mid-ride in ON_BOARD", st.showUserMarker)
        assertFalse(st.isPreExitReleaseActive)
        assertNotNull(st.vehiclePositionOnShape)
        // Snapped onto meridian shape (lon ~ 16.9120), smoothed past lagged server lat (52.4100 -> ~52.4112)
        assertEquals(16.9120, st.vehiclePositionOnShape!!.longitude, 1e-5)
        assertTrue(st.vehiclePositionOnShape!!.latitude > 52.4110)

        // Within <= 180 m of exit stop Kurpińskiego (52.4400, 16.9120): automatic pre-exit release restores user marker
        st = sm.onTick(
            nowMillis = t0 + 50_000L,
            nowSec = sec(10, 9),
            deviceLocation = DeviceLocationSample(52.4388, 16.9120, speedMps = 9.0f, bearingDeg = 0f, timestampMs = t0 + 50_000L),
            matchedVehicle = liveVeh.copy(latitude = 52.4388, currentStopId = "cur_S3", timestampEpochSec = (t0 + 50_000L) / 1_000L),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertTrue("Pre-exit release must activate <= 180m before alighting stop", st.isPreExitReleaseActive)
        assertTrue("User dot must return on pre-exit release", st.showUserMarker)
    }

    @Test
    fun `early exit hysteresis restores user marker and triggers GPS reroute after 10s over 70m`() {
        val sm = TripNavigationStateMachine()
        val journey = buildTwoLegJourney()
        val shape = listOf(52.4080 to 16.9120, 52.4160 to 16.9120, 52.4260 to 16.9120, 52.4400 to 16.9120)
        val t0 = 1_700_000_000_000L
        sm.startTrip(journey, PowerTrackingMode.PRECISE, t0)
        sm.confirmOnBoardManually(t0)

        val liveVeh = LiveVehicle(
            vehicleId = "V14",
            label = "14",
            tripId = "cur_T14",
            routeId = "14",
            latitude = 52.4160,
            longitude = 16.9120,
            bearing = 0f,
            timestampEpochSec = t0 / 1_000L,
            currentStopId = "cur_S2",
            speedMps = 10.0f
        )

        // Divergence ~135 m east starts at t+1s -> 6s later must NOT trigger yet
        var st = sm.onTick(
            nowMillis = t0 + 1_000L,
            nowSec = sec(10, 3),
            deviceLocation = DeviceLocationSample(52.4160, 16.9140, speedMps = 1.4f, bearingDeg = 90f, timestampMs = t0 + 1_000L),
            matchedVehicle = liveVeh,
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertFalse(st.earlyExitDetected)

        st = sm.onTick(
            nowMillis = t0 + 7_000L,
            nowSec = sec(10, 3, 6),
            deviceLocation = DeviceLocationSample(52.4160, 16.9140, speedMps = 1.4f, bearingDeg = 90f, timestampMs = t0 + 7_000L),
            matchedVehicle = liveVeh.copy(timestampEpochSec = (t0 + 7_000L) / 1_000L),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertFalse("Hysteresis must wait full 10 seconds before flagging early exit", st.earlyExitDetected)
        assertFalse(st.showUserMarker)

        // At t+12s (11s > 10s threshold) -> early exit triggers, user marker returns, and LiveRerouteEngine triggers EARLY_EXIT_DETECTED
        st = sm.onTick(
            nowMillis = t0 + 12_000L,
            nowSec = sec(10, 3, 11),
            deviceLocation = DeviceLocationSample(52.4160, 16.9142, speedMps = 1.4f, bearingDeg = 90f, timestampMs = t0 + 12_000L),
            matchedVehicle = liveVeh.copy(timestampEpochSec = (t0 + 12_000L) / 1_000L),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertTrue(st.earlyExitDetected)
        assertTrue(st.showUserMarker)
        assertEquals(PositionSource.DEVICE_GPS, st.positionSource)
        assertEquals(16.9142, st.estimatedPosition!!.longitude, 1e-5)

        val rerouteEngine = LiveRerouteEngine(RaptorEngine())
        val disruption = rerouteEngine.detectDisruption(
            state = st,
            vehicles = listOf(liveVeh),
            delayLookup = { _, _ -> 0 },
            tripSettings = TripSettings()
        )
        assertNotNull(disruption)
        assertEquals(RerouteTriggerReason.EARLY_EXIT_DETECTED, disruption!!.reason)
    }

    @Test
    fun `ghost trip uses phone GPS as virtual tracker along shape until live signal recovers`() {
        val sm = TripNavigationStateMachine()
        val journey = buildTwoLegJourney()
        val shape = listOf(52.4080 to 16.9120, 52.4160 to 16.9120, 52.4260 to 16.9120, 52.4400 to 16.9120)
        val t0 = 1_700_000_000_000L
        sm.startTrip(journey, PowerTrackingMode.ECO, t0)
        sm.confirmOnBoardManually(t0, isGhostTrip = true)

        assertTrue(sm.state.value.isGhostTripTrackerActive)
        assertTrue("Ghost trip keeps GPS active even in ECO", sm.state.value.gpsRequired)

        var st = sm.onTick(
            nowMillis = t0 + 5_000L,
            nowSec = sec(10, 2),
            deviceLocation = DeviceLocationSample(52.4140, 16.9122, speedMps = 12.0f, bearingDeg = 0f, timestampMs = t0 + 5_000L),
            matchedVehicle = null,
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertTrue(st.isGhostTripTrackerActive)
        assertNotNull(st.vehiclePositionOnShape)
        assertEquals(52.4140, st.vehiclePositionOnShape!!.latitude, 1e-4)
        assertEquals(16.9120, st.vehiclePositionOnShape!!.longitude, 1e-5)

        // When a real GTFS-RT vehicle packet finally appears, ghost mode hands off cleanly
        st = sm.onTick(
            nowMillis = t0 + 20_000L,
            nowSec = sec(10, 3),
            deviceLocation = null,
            matchedVehicle = LiveVehicle(
                vehicleId = "V14_LATE",
                label = "14",
                tripId = "cur_T14",
                routeId = "14",
                latitude = 52.4170,
                longitude = 16.9120,
                bearing = 0f,
                timestampEpochSec = (t0 + 20_000L) / 1_000L,
                speedMps = 10.0f
            ),
            shapePoints = shape,
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertFalse(st.isGhostTripTrackerActive)
    }

    @Test
    fun `telemetry engine projects onto aligned segment interpolates at 60fps decelerates at stop and fades stale 45s`() {
        val engine = VehicleTelemetryEngine()
        // U-turn shape: outbound goes North at lon=16.9120 (0..500m), inbound returns South at lon=16.9122 (500..1000m)
        val shape = listOf(
            52.4080 to 16.9120,
            52.4125 to 16.9120,
            52.4125 to 16.9122,
            52.4080 to 16.9122
        )
        val cumDist = VirtualRiderTracker.buildCumulativeDistances(shape)

        // Sample close to both tracks but heading South (180 deg) and already past s=400m -> must snap to inbound segment
        val proj = VehicleTelemetryEngine.projectOntoShapeConstrained(
            polyline = shape,
            cumDist = cumDist,
            lat = 52.4105,
            lon = 16.9121,
            bearingDeg = 180f,
            minSMeters = 400.0
        )
        assertEquals(16.9122, proj.lon, 1e-5)
        assertTrue(proj.sMeters > 500.0)

        // Dead reckoning on straight north track with stop ceiling at s=150m
        val straight = listOf(52.4000 to 16.9100, 52.4100 to 16.9100)
        val straightCum = VirtualRiderTracker.buildCumulativeDistances(straight)
        val t0 = 1_000_000L
        engine.updatePacket(
            vehicleKey = "v1",
            polyline = straight,
            cumDist = straightCum,
            lat = 52.4005,
            lon = 16.9100,
            bearingDeg = 0f,
            speedMps = 12.0f,
            packetEpochMs = t0,
            nowMillis = t0,
            nextStopSMeters = 160.0
        )
        val s3 = engine.interpolateAt("v1", t0 + 3_000L)!!
        val s18 = engine.interpolateAt("v1", t0 + 18_000L)!!
        assertTrue("Vehicle advances smoothly between packets", s3.lat > 52.4006)
        assertTrue("Vehicle must decelerate before stop instead of overshooting", s18.sMeters <= 160.0)
        assertFalse(s18.isStale)
        assertEquals(1.0f, s18.alpha, 1e-4f)

        // > 45s without fresh packet -> alpha drops to 0.55f
        val oldTime = t0 + 50_000L
        val staleSample = engine.interpolateAt("v1", oldTime)!!
        assertTrue(staleSample.isStale)
        assertEquals(0.55f, staleSample.alpha, 1e-4f)

        // Bug 5 regression: approaching bus 800m BEFORE a truncated boarding-to-alighting polyline
        // must NOT snap/stick to polyline[0] (the boarding stop); it keeps its real GPS coordinates.
        val boardingOnlyShape = listOf(52.4100 to 16.9100, 52.4200 to 16.9100)
        val boardingCum = VirtualRiderTracker.buildCumulativeDistances(boardingOnlyShape)
        val approachingLat = 52.4028 // ~800m south of boarding stop 52.4100
        val approachingLon = 16.9100
        val approachingSample = engine.updatePacket(
            vehicleKey = "approaching_703",
            polyline = boardingOnlyShape,
            cumDist = boardingCum,
            lat = approachingLat,
            lon = approachingLon,
            bearingDeg = 0f,
            speedMps = 10.0f,
            packetEpochMs = t0,
            nowMillis = t0
        )
        assertEquals("Approaching bus must keep real GPS lat instead of sticking to boarding stop", approachingLat, approachingSample.lat, 1e-5)
        assertEquals(approachingLon, approachingSample.lon, 1e-5)
    }

    @Test
    fun `route line offset calculator offsets overlapping transit legs and leaves separate legs unshifted`() {
        val legA = listOf(52.4080 to 16.9120, 52.4120 to 16.9120, 52.4160 to 16.9120)
        val legBOverlapping = listOf(52.4081 to 16.91205, 52.4121 to 16.91205, 52.4180 to 16.9160)
        val legCSeparate = listOf(52.4250 to 16.9350, 52.4300 to 16.9400)

        val offsets = RouteLineOffsetCalculator.computeLineOffsetsDp(listOf(legA, legBOverlapping, legCSeparate))
        assertTrue("Overlapping legs must have distinct non-zero offsets", abs(offsets[0] - offsets[1]) >= 2.0f)
        assertEquals(0f, offsets[2], 1e-4f)
    }

    @Test
    fun `scout effect detects peer slowdown and predicts tight missed transfer early`() {
        val scout = ScoutCorridorAnalyzer()
        val journey = buildTwoLegJourney()
        val leg1 = journey.transitLegs[0]
        val t0 = 1_700_000_000_000L

        // 2 peer vehicles on upcoming stop cur_S3 crawling at 1.4 m/s with growing delays (+30s -> +190s over 4 mins)
        scout.recordSnapshot(
            vehicles = listOf(
                LiveVehicle("P1", "15", "peer_15", "15", 52.4260, 16.9120, 0f, (t0 - 240_000L) / 1_000L, "cur_S3", speedMps = 1.5f),
                LiveVehicle("P2", "16", "peer_16", "16", 52.4262, 16.9120, 0f, (t0 - 240_000L) / 1_000L, "cur_S3", speedMps = 1.2f)
            ),
            delayLookup = { _, _ -> 30 },
            nowMillis = t0 - 240_000L
        )
        scout.recordSnapshot(
            vehicles = listOf(
                LiveVehicle("P1", "15", "peer_15", "15", 52.4263, 16.9120, 0f, t0 / 1_000L, "cur_S3", speedMps = 1.1f),
                LiveVehicle("P2", "16", "peer_16", "16", 52.4265, 16.9120, 0f, t0 / 1_000L, "cur_S3", speedMps = 1.0f)
            ),
            delayLookup = { _, _ -> 195 },
            nowMillis = t0
        )

        val pred = scout.predictExtraDelayForLeg(
            leg = leg1,
            currentStopIndex = 0,
            currentTripDelaySec = 0,
            nowMillis = t0
        )
        assertNotNull(pred)
        assertTrue("Scout must report >= 120s congestion delay", pred!!.extraDelaySec >= 120)

        // Valid 4-minute transfer (leg1 end 10:10 -> leg2 start 10:14) passes cleanly without Scout,
        // but with Scout congestion prediction (+195s) it predicts missed transfer early -> SCOUT_CORRIDOR_CONGESTION
        val origWalk = journey.legs[1] as JourneyLeg.WalkLeg
        val origLeg2 = journey.transitLegs[1]
        val paddedLeg2 = origLeg2.copy(
            startTimeSec = sec(10, 14),
            stops = origLeg2.stops.mapIndexed { idx, s ->
                if (idx == 0) s.copy(scheduledTimeSec = sec(10, 14)) else s
            }
        )
        val paddedJourney = journey.copy(
            legs = listOf(leg1, origWalk.copy(distanceMeters = 60, endTimeSec = sec(10, 11)), paddedLeg2)
        )
        val rerouteEngine = LiveRerouteEngine(RaptorEngine())
        val state = NavigationState(
            isActive = true,
            journey = paddedJourney,
            phase = TripPhase.ON_BOARD,
            currentTransitLegIndex = 0,
            currentStopIndex = 0
        )
        assertNull(
            rerouteEngine.detectDisruption(
                state = state,
                vehicles = emptyList(),
                delayLookup = { _, _ -> 0 },
                tripSettings = TripSettings(minTransferMinutes = 2),
                scoutAnalyzer = null,
                nowMillis = t0
            )
        )
        val check = rerouteEngine.detectDisruption(
            state = state,
            vehicles = emptyList(),
            delayLookup = { _, _ -> 0 },
            tripSettings = TripSettings(minTransferMinutes = 2),
            scoutAnalyzer = scout,
            nowMillis = t0
        )
        assertNotNull(check)
        assertEquals(RerouteTriggerReason.SCOUT_CORRIDOR_CONGESTION, check!!.reason)
        assertEquals("174", check.connectingRouteShortName)
    }

    @Test
    fun `off-graph walker builds shortcut ray and Room repo preloads learned median times`() {
        val walker = OffGraphWalker()
        val plannedOsrm = listOf(
            52.4000 to 16.9100,
            52.4000 to 16.9130, // detour east
            52.4030 to 16.9130,
            52.4030 to 16.9100
        )
        val targetLat = 52.4030
        val targetLon = 16.9100

        val t0 = 1_700_000_000_000L
        // Cut straight north through courtyard (> 28 m west of eastern OSRM detour), closing distance steadily
        walker.update(
            DeviceLocationSample(52.4008, 16.9102, speedMps = 1.4f, timestampMs = t0),
            plannedOsrm,
            targetLat,
            targetLon
        )
        val offState = walker.update(
            DeviceLocationSample(52.4013, 16.9102, speedMps = 1.4f, timestampMs = t0 + 15_000L),
            plannedOsrm,
            targetLat,
            targetLon
        )
        assertTrue(offState.isUsingDirectShortcutRay)
        assertTrue(offState.deviationMeters > 28.0)
        assertNotNull(offState.rayFrom)
        assertNotNull(offState.rayTo)
        val straightDist = GeoUtils.haversineMeters(52.4013, 16.9102, targetLat, targetLon)
        val expectedSec = ((straightDist * 1.15) / 1.4).toInt()
        assertTrue(abs(offState.estimatedRemainingSec - expectedSec) <= 3)

        // Room persistence & cold-start preload into lock-free memory cache
        val fakeDao = object : WalkShortcutDao {
            private val store = HashMap<String, WalkShortcutEntity>()
            override suspend fun get(geohash: String, stopId: String) = store["$geohash|$stopId"]
            override suspend fun getLearnedForGeohash(geohash: String, minCount: Int) =
                store.values.filter { it.startGeohash == geohash && it.fasterCount >= minCount }
            override suspend fun getAllLearned(minCount: Int) =
                store.values.filter { it.fasterCount >= minCount }
            override suspend fun upsert(entity: WalkShortcutEntity) {
                store["${entity.startGeohash}|${entity.stopId}"] = entity
            }
            override suspend fun clearAll() = store.clear()
        }

        val writeRepo = WalkShortcutRepository(fakeDao)
        runBlocking {
            val learnedFirst = writeRepo.recordApproach(CompletedWalkApproach(52.4000, 16.9100, "S_SHORT", 110, 210))
            assertFalse("Needs >= 2 faster completions to become learned", learnedFirst)
            val learnedSecond = writeRepo.recordApproach(CompletedWalkApproach(52.4000, 16.9100, "S_SHORT", 130, 210))
            assertTrue(learnedSecond)

            // Cold repo simulates fresh process start -> preloadAllLearnedToCache() warms synchronous RAPTOR cache
            val coldRepo = WalkShortcutRepository(fakeDao)
            assertTrue(coldRepo.getCachedLearnedWalkTimes(52.4000, 16.9100).isEmpty())
            coldRepo.preloadAllLearnedToCache()
            val cached = coldRepo.getCachedLearnedWalkTimes(52.4000, 16.9100)
            assertEquals(120, cached["S_SHORT"])
        }
    }
}
