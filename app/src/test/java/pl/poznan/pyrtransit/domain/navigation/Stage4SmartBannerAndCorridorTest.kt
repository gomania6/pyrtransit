package pl.poznan.pyrtransit.domain.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.routing.RaptorSchedule
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.ui.localization.navCorridorLinesToggle
import pl.poznan.pyrtransit.ui.localization.navRerouteSubtitle
import pl.poznan.pyrtransit.ui.localization.navWalkPaceComfortable
import pl.poznan.pyrtransit.ui.localization.navWalkPaceHurry
import pl.poznan.pyrtransit.ui.localization.navWalkPaceLateTitle
import pl.poznan.pyrtransit.ui.localization.navWalkPaceSwitchAction
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.util.Locale

class Stage4SmartBannerAndCorridorTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    private fun buildWalkingAndTransferJourney(): TransitJourney {
        val walkOrigin = JourneyLeg.WalkLeg(
            fromName = "Start",
            toStopId = "S1",
            toName = "Kaponiera",
            fromLat = 52.4040,
            fromLon = 16.9120,
            toLat = 52.4080,
            toLon = 16.9120,
            distanceMeters = 440,
            startTimeSec = sec(10, 0),
            endTimeSec = sec(10, 6)
        )
        val leg1 = JourneyLeg.TransitLeg(
            tripId = "T14",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = "#10B981",
            headsign = "Piątkowo",
            shapeId = "SH14",
            delaySeconds = 0,
            stops = listOf(
                LegStop("S1", "Kaponiera", "1", "A", 52.4080, 16.9120, sec(10, 10), sec(10, 10)),
                LegStop("S2", "Most Teatralny", "1", "A", 52.4160, 16.9120, sec(10, 13), sec(10, 13)),
                LegStop("S3", "Słowiańska", "1", "A", 52.4260, 16.9120, sec(10, 16), sec(10, 16)),
                LegStop("S4", "Kurpińskiego", "1", "A", 52.4400, 16.9120, sec(10, 20), sec(10, 20))
            ),
            startTimeSec = sec(10, 10),
            endTimeSec = sec(10, 20)
        )
        val transferWalk = JourneyLeg.WalkLeg(
            fromName = "Kurpińskiego",
            toStopId = "S5",
            toName = "Kurpińskiego Bus",
            fromLat = 52.4400,
            fromLon = 16.9120,
            toLat = 52.4425,
            toLon = 16.9150,
            distanceMeters = 340,
            startTimeSec = sec(10, 20),
            endTimeSec = sec(10, 24)
        )
        val leg2 = JourneyLeg.TransitLeg(
            tripId = "T174",
            routeShortName = "174",
            routeType = 3,
            routeColorHex = "#2563EB",
            headsign = "Umultowo",
            shapeId = "SH174",
            delaySeconds = 0,
            stops = listOf(
                LegStop("S5", "Kurpińskiego Bus", "2", "A", 52.4425, 16.9150, sec(10, 27), sec(10, 27)),
                LegStop("S6", "Umultowo", "1", "A", 52.4550, 16.9250, sec(10, 34), sec(10, 34))
            ),
            startTimeSec = sec(10, 27),
            endTimeSec = sec(10, 34)
        )
        return TransitJourney(
            id = "STAGE4_PACE_J",
            legs = listOf(walkOrigin, leg1, transferWalk, leg2),
            departureTimeSec = sec(10, 0),
            arrivalTimeSec = sec(10, 34),
            transferCount = 1,
            ticketRecommendation = ZtmTicketCalculator.calculate(34, 1, 5, setOf("A")),
            catchability = null
        )
    }

    @Test
    fun walkPaceClassifiesComfortableHurryLate_andClearsWhenNotWalking() {
        val sm = TripNavigationStateMachine()
        val journey = buildWalkingAndTransferJourney()
        val t0 = 1_700_000_000_000L
        sm.startTrip(journey, PowerTrackingMode.BALANCED, t0)

        // Comfortable: at 10:03 (~440m to S1 at 1.4 m/s -> ~314s walk, dep 10:10 = 420s -> margin > 180s? move closer to ~200m so walk ~164s -> margin ~256s)
        var st = sm.onTick(
            nowMillis = t0 + 1_000L,
            nowSec = sec(10, 3),
            deviceLocation = DeviceLocationSample(52.4062, 16.9120, speedMps = 1.4f, timestampMs = t0 + 1_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.WALKING_TO_STOP, st.phase)
        assertEquals(WalkPaceStatus.COMFORTABLE, st.walkPaceStatus)
        assertTrue((st.walkMarginSeconds ?: 0) > TripNavigationStateMachine.WALK_PACE_COMFORTABLE_MARGIN_SEC)

        // Hurry: at 10:08 (~180m walk -> ~140s vs 120s? Keep at 52.4071 ~100m -> ~90s walk vs 120s remaining -> +30s margin in 0..180s)
        st = sm.onTick(
            nowMillis = t0 + 5_000L,
            nowSec = sec(10, 8),
            deviceLocation = DeviceLocationSample(52.4071, 16.9120, speedMps = 1.4f, timestampMs = t0 + 5_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(WalkPaceStatus.HURRY, st.walkPaceStatus)
        assertTrue((st.walkMarginSeconds ?: -1) in 0..TripNavigationStateMachine.WALK_PACE_COMFORTABLE_MARGIN_SEC)

        // Late: at 10:09:40 still ~200m away (~165s walk vs 20s left -> negative margin)
        st = sm.onTick(
            nowMillis = t0 + 10_000L,
            nowSec = sec(10, 9, 40),
            deviceLocation = DeviceLocationSample(52.4062, 16.9120, speedMps = 1.25f, timestampMs = t0 + 10_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(WalkPaceStatus.LATE, st.walkPaceStatus)
        assertTrue((st.walkMarginSeconds ?: 0) < 0)

        // Entering WAITING_AT_STOP clears walk pace
        st = sm.onTick(
            nowMillis = t0 + 20_000L,
            nowSec = sec(10, 9, 50),
            deviceLocation = DeviceLocationSample(52.4079, 16.9120, speedMps = 1.2f, timestampMs = t0 + 20_000L),
            matchedVehicle = null,
            shapePoints = emptyList(),
            tripDelaySec = 0,
            isNetworkAvailable = true
        )
        assertEquals(TripPhase.WAITING_AT_STOP, st.phase)
        assertNull(st.walkPaceStatus)
        assertNull(st.walkMarginSeconds)
    }

    @Test
    fun smartBannerResolverEnforcesSingleBannerStrictPriority() {
        val journey = buildWalkingAndTransferJourney()
        val intercept = EarlyInterceptProposal(
            routeShortName = "15",
            tripId = "T15",
            headsign = "Piątkowo",
            boardingStopName = "Kaponiera",
            departureInMinutes = 3,
            minutesSaved = 4,
            updatedJourney = journey
        )
        val criticalReroute = RerouteProposal(
            reason = RerouteTriggerReason.TRANSFER_MISSED_BY_DELAY,
            isCritical = true,
            anchorStopName = "Kaponiera",
            options = emptyList()
        )
        val nonCriticalReroute = criticalReroute.copy(
            reason = RerouteTriggerReason.FASTER_ALTERNATIVE_ON_DELAY,
            isCritical = false
        )

        // Inactive or completed -> always null
        assertNull(SmartBannerResolver.resolve(NavigationState(isActive = false, earlyIntercept = intercept)))
        assertNull(
            SmartBannerResolver.resolve(
                NavigationState(isActive = true, phase = TripPhase.COMPLETED, isScheduleFallback = true)
            )
        )

        // Critical disruption beats LATE pace & early intercept & fallback
        val topCritical = SmartBannerResolver.resolve(
            NavigationState(
                isActive = true,
                journey = journey,
                phase = TripPhase.WALKING_TO_STOP,
                walkPaceStatus = WalkPaceStatus.LATE,
                walkMarginSeconds = -45,
                earlyIntercept = intercept,
                isScheduleFallback = true,
                rerouteProposal = criticalReroute
            )
        )
        assertTrue(topCritical is SmartBanner.RerouteAlert)

        // LATE walk pace beats early intercept & non-critical reroute & schedule fallback
        val lateWins = SmartBannerResolver.resolve(
            NavigationState(
                isActive = true,
                journey = journey,
                phase = TripPhase.WALKING_TO_STOP,
                walkPaceStatus = WalkPaceStatus.LATE,
                walkMarginSeconds = -30,
                earlyIntercept = intercept,
                isScheduleFallback = true,
                rerouteProposal = nonCriticalReroute
            )
        )
        assertEquals(SmartBanner.WalkPace(WalkPaceStatus.LATE, -30), lateWins)

        // Early intercept beats non-critical reroute & fallback & HURRY pace
        val interceptWins = SmartBannerResolver.resolve(
            NavigationState(
                isActive = true,
                journey = journey,
                phase = TripPhase.WALKING_TO_STOP,
                walkPaceStatus = WalkPaceStatus.HURRY,
                walkMarginSeconds = 60,
                earlyIntercept = intercept,
                isScheduleFallback = true,
                rerouteProposal = nonCriticalReroute
            )
        )
        assertTrue(interceptWins is SmartBanner.EarlyIntercept)

        // Normal ON_BOARD with live signal and no disruption -> null (no clutter banners)
        assertNull(
            SmartBannerResolver.resolve(
                NavigationState(
                    isActive = true,
                    journey = journey,
                    phase = TripPhase.ON_BOARD,
                    walkPaceStatus = WalkPaceStatus.HURRY
                )
            )
        )
    }

    @Test
    fun corridorLinesFinderSelectsMatchingSharedCorridorRoutesAndExcludesCurrentOrOpposite() {
        val stopIds = arrayOf("S0", "S1", "S2", "S3", "OPP")
        val stopNames = arrayOf("Kaponiera", "Most", "Słowiańska", "Kurpińskiego", "South")
        val stopGroups = intArrayOf(0, 1, 2, 3, 4)
        val stopLats = doubleArrayOf(52.408, 52.416, 52.426, 52.440, 52.395)
        val stopLons = doubleArrayOf(16.912, 16.912, 16.912, 16.912, 16.912)
        val idToIdx = stopIds.withIndex().associate { (i, id) -> id to i }

        // Patterns:
        // p0: route "14" (current leg) -> S0, S1, S2, S3
        // p1: route "15" -> S0, S1, S2, S3 (reaches alighting S3, departs in 4 min)
        // p2: route "16" -> S0, S1, S2 (shares 2 downstream stops, departs in 7 min)
        // p3: route "10" (opposite) -> S0, OPP (0 shared downstream stops)
        // p4: route "99" (outside 30-min window) -> S0, S1, S2, S3 at 11:00
        val patterns = listOf(
            intArrayOf(0, 1, 2, 3),
            intArrayOf(0, 1, 2, 3),
            intArrayOf(0, 1, 2),
            intArrayOf(0, 4),
            intArrayOf(0, 1, 2, 3)
        )
        val pRoutes = arrayOf("14", "15", "16", "10", "99")
        val pTypes = intArrayOf(0, 0, 0, 3, 0)
        val pHeads = arrayOf("Piątkowo", "Os. Sobieskiego", "Batury", "Dębiec", "Nocna")
        val pShapes = arrayOf("SH14", "SH15", "SH16", "SH10", "SH99")
        val tripDeps = intArrayOf(sec(10, 2), sec(10, 4), sec(10, 7), sec(10, 3), sec(11, 0))

        // At S0, stop patterns 0,1,2,3,4 all start at pos=0
        val stopPatStart = intArrayOf(0, 5, 5, 5, 5)
        val stopPatEnd = intArrayOf(5, 5, 5, 5, 5)
        val stopPatAt = intArrayOf(0, 1, 2, 3, 4)

        val fakeSchedule = object : RaptorSchedule {
            override val serviceDateYyyymmdd: Int = 20261209
            override val stopCount: Int = stopIds.size
            override val patternCount: Int = patterns.size
            override val tripCount: Int = patterns.size
            override val stopIds = stopIds
            override val stopNames = stopNames
            override val stopLats = stopLats
            override val stopLons = stopLons
            override val stopZones = Array(stopIds.size) { "A" }
            override val stopPlatforms = Array(stopIds.size) { "1" }
            override val stopIdToIndex = idToIdx
            override val stopIndicesByNormalizedName = mapOf("kaponiera" to intArrayOf(0))
            override val stopGroupIds = stopGroups
            override val stopIsRail = BooleanArray(stopIds.size) { false }
            override val stopSameHubCrossModalMinTransferSec = IntArray(stopIds.size) { 0 }
            override val patternRouteShortName = pRoutes
            override val patternRouteType = pTypes
            override val patternRouteColor = Array<String?>(patterns.size) { null }
            override val patternHeadsign = pHeads
            override val hasOvernightTrips = false

            override fun patternShapeId(patternIdx: Int) = pShapes[patternIdx]
            override fun patternStopCount(patternIdx: Int) = patterns[patternIdx].size
            override fun patternStopAt(patternIdx: Int, pos: Int) = patterns[patternIdx][pos]
            override fun patternTripStart(patternIdx: Int) = patternIdx
            override fun patternTripEnd(patternIdx: Int) = patternIdx + 1
            override fun tripId(tripIdx: Int) = "TRIP_$tripIdx"
            override fun tripShapeId(tripIdx: Int) = pShapes[tripIdx]
            override fun tripPatternIndex(tripIdx: Int) = tripIdx
            override fun tripWheelchairAccessible(tripIdx: Int) = 1
            override fun tripFirstDepartureSec(tripIdx: Int) = tripDeps[tripIdx]
            override fun tripArrivalAt(tripIdx: Int, pos: Int) = tripDeps[tripIdx] + pos * 180
            override fun tripDepartureAt(tripIdx: Int, pos: Int) = tripDeps[tripIdx] + pos * 180
            override fun tripIsOnDemandAt(tripIdx: Int, pos: Int) = false
            override fun tripCanBoardAt(tripIdx: Int, pos: Int) = true
            override fun tripCanAlightAt(tripIdx: Int, pos: Int) = true
            override fun isTripActiveOnTargetDay(tripIdx: Int) = true
            override fun isTripActiveOnPrevDay(tripIdx: Int) = false
            override fun stopPatternStart(stopIdx: Int) = stopPatStart[stopIdx]
            override fun stopPatternEnd(stopIdx: Int) = stopPatEnd[stopIdx]
            override fun stopPatternAt(k: Int) = stopPatAt[k]
            override fun stopPatternPosAt(k: Int) = 0
            override fun footpathStart(stopIdx: Int) = 0
            override fun footpathEnd(stopIdx: Int) = 0
            override fun footpathToStopAt(k: Int) = 0
            override fun footpathWalkSecAt(k: Int) = 0
            override fun footpathDistanceMetersAt(k: Int) = 0
            override fun footpathHubMinTransferSecAt(k: Int) = 0
            override fun findTripIndex(tripId: String) = -1
            override fun findSiblingStopIndices(stopId: String) =
                idToIdx[stopId]?.let { intArrayOf(it) } ?: IntArray(0)
            override fun findStopsWithinRadiusCached(lat: Double, lon: Double, maxMeters: Double) = emptyList<Pair<Int, Double>>()
            override fun resolveTripDelayArray(tripDelays: Map<String, Int>): IntArray? = null
        }

        val leg1 = JourneyLeg.TransitLeg(
            tripId = "TRIP_0",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = null,
            headsign = "Piątkowo",
            shapeId = "SH14",
            delaySeconds = 0,
            stops = listOf(
                LegStop("S0", "Kaponiera", "1", "A", 52.408, 16.912, sec(10, 2), sec(10, 2)),
                LegStop("S1", "Most", "1", "A", 52.416, 16.912, sec(10, 5), sec(10, 5)),
                LegStop("S2", "Słowiańska", "1", "A", 52.426, 16.912, sec(10, 8), sec(10, 8)),
                LegStop("S3", "Kurpińskiego", "1", "A", 52.440, 16.912, sec(10, 11), sec(10, 11))
            ),
            startTimeSec = sec(10, 2),
            endTimeSec = sec(10, 11)
        )

        val corridor = CorridorLinesFinder.findCommonCorridorLines(
            schedule = fakeSchedule,
            currentLeg = leg1,
            nowSec = sec(10, 0),
            windowSec = 1800
        )

        assertEquals(listOf("15", "16"), corridor.map { it.routeShortName })
        assertTrue(corridor[0].reachesAlightingStop)
        assertFalse(corridor[1].reachesAlightingStop)
        assertEquals(4, corridor[0].sharedStopCoords.size)
    }

    @Test
    fun shortDepartingCaptionsAndStage4NavigationStringsAreLocalizedAcrossAll5Languages() {
        val expectedCaptions = mapOf(
            AppLanguage.RU to "Через",
            AppLanguage.UK to "За",
            AppLanguage.PL to "Za",
            AppLanguage.EN to "In",
            AppLanguage.DE to "In"
        )
        val lateProposal = RerouteProposal(
            reason = RerouteTriggerReason.LATE_FOR_BOARDING,
            isCritical = true,
            anchorStopName = "Kaponiera",
            options = emptyList()
        )
        for (lang in listOf(AppLanguage.RU, AppLanguage.UK, AppLanguage.PL, AppLanguage.DE, AppLanguage.EN)) {
            val s = stringsFor(lang, Locale.ENGLISH)
            assertEquals("Wrong departingCaption for $lang", expectedCaptions[lang], s.departingCaption)
            assertTrue(s.navWalkPaceComfortable(4).contains("4"))
            assertTrue(s.navWalkPaceHurry(1).contains("1"))
            assertTrue(s.navWalkPaceLateTitle.isNotBlank())
            assertTrue(s.navWalkPaceSwitchAction.isNotBlank())
            val toggle = s.navCorridorLinesToggle(listOf("15", "16"))
            assertTrue(toggle.contains("15") && toggle.contains("16"))
            assertTrue(s.navRerouteSubtitle(lateProposal).isNotBlank())
        }
    }
}
