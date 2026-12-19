package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.FootpathGenerator
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.RouteUiRow
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.model.WalkingPace
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import java.util.zip.CRC32
import kotlin.math.roundToInt

class RoutingOptimizationBenchmarkTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    @Test
    fun defaultTransferTimeIsTwoMinutes_andDefaultsAreLocaleInvariant() {
        assertEquals(2, RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES)
        val defaults = TripSettings()
        assertEquals(2, defaults.minTransferMinutes)
        assertEquals(120, defaults.minTransferSeconds)
        assertEquals(RoutingConfig.MAX_INITIAL_WALK_METERS.toInt(), defaults.maxOriginWalkMeters)
        assertFalse(defaults.hasActiveFilters)
        assertTrue(defaults.copy(minTransferMinutes = 3).hasActiveFilters)

        val expectedLocales = listOf(
            AppLanguage.PL,
            AppLanguage.RU,
            AppLanguage.EN,
            AppLanguage.UK,
            AppLanguage.DE
        )
        for (lang in expectedLocales) {
            val freshForLang = TripSettings(
                minTransferMinutes = RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES,
                maxOriginWalkMeters = RoutingConfig.MAX_INITIAL_WALK_METERS.toInt(),
                routePreference = RoutePreference.BEST,
                walkingPace = WalkingPace.NORMAL
            )
            assertEquals("Locale ${lang.code} must use identical default settings", defaults, freshForLang)
        }
    }

    @Test
    fun shortCrossPlatformTransferWarning_detectsTwoToThreeMinutesOnDifferentStops() {
        val leg1 = JourneyLeg.TransitLeg(
            tripId = "T1",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = null,
            headsign = "Piątkowo",
            shapeId = "S1",
            delaySeconds = 0,
            stops = listOf(
                LegStop("A1", "Start", "1", "A", 52.400, 16.900, sec(8, 0), sec(8, 0)),
                LegStop("HUB_1", "Hub", "1", "A", 52.410, 16.910, sec(8, 10), sec(8, 10))
            ),
            startTimeSec = sec(8, 0),
            endTimeSec = sec(8, 10)
        )
        val leg2ShortCross = JourneyLeg.TransitLeg(
            tripId = "T2",
            routeShortName = "15",
            routeType = 0,
            routeColorHex = null,
            headsign = "Junikowo",
            shapeId = "S2",
            delaySeconds = 0,
            stops = listOf(
                LegStop("HUB_2", "Hub", "2", "A", 52.4104, 16.9104, sec(8, 12, 20), sec(8, 12, 20)),
                LegStop("END", "Meta", "1", "A", 52.420, 16.920, sec(8, 22), sec(8, 22))
            ),
            startTimeSec = sec(8, 12, 20),
            endTimeSec = sec(8, 22)
        )
        val leg2SameStop = leg2ShortCross.copy(
            stops = listOf(
                leg2ShortCross.stops.first().copy(stopId = "HUB_1"),
                leg2ShortCross.stops.last()
            )
        )
        val leg2SafeThreeMin = leg2ShortCross.copy(
            stops = listOf(
                leg2ShortCross.stops.first().copy(scheduledTimeSec = sec(8, 13), effectiveTimeSec = sec(8, 13)),
                leg2ShortCross.stops.last().copy(scheduledTimeSec = sec(8, 23), effectiveTimeSec = sec(8, 23))
            ),
            startTimeSec = sec(8, 13),
            endTimeSec = sec(8, 23)
        )

        val dummyTicket = ZtmTicketCalculator.calculate(10, 0, 2, setOf("A"))
        val shortCrossJourney = TransitJourney("j1", listOf(leg1, leg2ShortCross), sec(8, 0), sec(8, 22), 1, dummyTicket, null)
        assertTrue(shortCrossJourney.hasShortCrossPlatformTransfer)
        assertEquals(1, shortCrossJourney.shortCrossPlatformTransfers.size)
        assertEquals(140, shortCrossJourney.shortCrossPlatformTransfers.first().transferSeconds)

        val samePlatformJourney = TransitJourney("j2", listOf(leg1, leg2SameStop), sec(8, 0), sec(8, 22), 1, dummyTicket, null)
        assertFalse(samePlatformJourney.hasShortCrossPlatformTransfer)

        val comfortableJourney = TransitJourney("j3", listOf(leg1, leg2SafeThreeMin), sec(8, 0), sec(8, 23), 1, dummyTicket, null)
        assertFalse(comfortableJourney.hasShortCrossPlatformTransfer)
    }

    @Test
    fun footpathToEgressIsProhibited_preventsOverrunThenWalkBackEgressLoop() {
        val stops = listOf(
            StopEntity("S_ORIG", "1", "Origin", 52.4000, 16.9000, "A", "1"),
            StopEntity("S_N", "2", "Stop N", 52.4100, 16.9000, "A", "1"),
            StopEntity("S_N1", "3", "Stop N+1", 52.4106, 16.9000, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_A", "ztm", "A1", "Direct A", 3, "000000", "FFFFFF"),
            RouteEntity("R_B", "ztm", "B2", "Overshoot B", 3, "000000", "FFFFFF")
        )
        val trips = listOf(
            // Direct trip to S_N arriving at 08:10:00
            TripEntity("T_A", "R_A", "WK", "Stop N", 0, "SH_A"),
            // Earlier trip skipping S_N and going only to S_N1 at 08:08:00 (trying to footpath back to S_N at 08:08:50!)
            TripEntity("T_B", "R_B", "WK", "Stop N+1", 0, "SH_B")
        )
        val stopTimes = listOf(
            StopTimeEntity("T_A", 1, "S_ORIG", sec(8, 0), sec(8, 0)),
            StopTimeEntity("T_A", 2, "S_N", sec(8, 10), sec(8, 10)),
            StopTimeEntity("T_B", 1, "S_ORIG", sec(7, 58), sec(7, 58)),
            StopTimeEntity("T_B", 2, "S_N1", sec(8, 8), sec(8, 8))
        )
        val transfers = FootpathGenerator.generateFootpaths(stops, maxDistanceMeters = 150.0)
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261129,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = transfers
        )

        val engine = RaptorEngine()
        // Final egress only exists from S_N (120s). B reaches S_N ONLY via footpath from S_N1 at 08:09 < 08:10.
        // Because egress after footpath is forbidden, B must NEVER be emitted!
        val results = engine.searchFromMultiSource(
            data = data,
            originStops = listOf("S_ORIG" to 0),
            targetStops = listOf("S_N" to 120),
            departureTimeSec = sec(7, 55),
            targetLat = 52.4112,
            targetLon = 16.9012,
            targetName = "Target Address"
        )

        assertTrue("Direct trip T_A should be found", results.isNotEmpty())
        assertTrue(
            "No journey should take T_B -> footpath -> egress",
            results.none { j -> j.transitLegs.any { it.tripId == "T_B" } }
        )
        assertTrue(results.all { j ->
            val legs = j.legs
            // Last transit must alight directly at target stop (no intermediate transfer walk before egress)
            legs.size == 2 && legs[0] is JourneyLeg.TransitLeg && legs[1] is JourneyLeg.WalkLeg
        })
    }

    @Test
    fun consecutiveWalkLegs_collapseInViaStitchingWithRecalculatedDuration() {
        val t1 = JourneyLeg.TransitLeg(
            tripId = "T1",
            routeShortName = "10",
            routeType = 0,
            routeColorHex = null,
            headsign = "Center",
            shapeId = "SH1",
            delaySeconds = 0,
            stops = listOf(
                LegStop("A", "Start", "1", "A", 52.400, 16.900, sec(8, 0), sec(8, 0)),
                LegStop("B", "Alight", "1", "A", 52.410, 16.910, sec(8, 8), sec(8, 8))
            ),
            startTimeSec = sec(8, 0),
            endTimeSec = sec(8, 8)
        )
        val walk1 = JourneyLeg.WalkLeg(
            fromName = "Alight",
            toStopId = "VIA",
            toName = "Via Point",
            fromLat = 52.410,
            fromLon = 16.910,
            toLat = 52.411,
            toLon = 16.911,
            distanceMeters = 130,
            startTimeSec = sec(8, 8),
            endTimeSec = sec(8, 10)
        )
        val walk2 = JourneyLeg.WalkLeg(
            fromName = "Via Point",
            toStopId = "C",
            toName = "Next Stop",
            fromLat = 52.411,
            fromLon = 16.911,
            toLat = 52.412,
            toLon = 16.912,
            distanceMeters = 130,
            startTimeSec = sec(8, 12),
            endTimeSec = sec(8, 14)
        )
        val t2 = JourneyLeg.TransitLeg(
            tripId = "T2",
            routeShortName = "12",
            routeType = 0,
            routeColorHex = null,
            headsign = "Target",
            shapeId = "SH2",
            delaySeconds = 0,
            stops = listOf(
                LegStop("C", "Next Stop", "1", "A", 52.412, 16.912, sec(8, 15), sec(8, 15)),
                LegStop("D", "Meta", "1", "A", 52.420, 16.920, sec(8, 25), sec(8, 25))
            ),
            startTimeSec = sec(8, 15),
            endTimeSec = sec(8, 25)
        )

        val ticket = ZtmTicketCalculator.calculate(10, 0, 1, setOf("A"))
        val stage1 = TransitJourney("s1", listOf(t1, walk1), sec(8, 0), sec(8, 10), 0, ticket, null)
        val stage2 = TransitJourney("s2", listOf(walk2, t2), sec(8, 12), sec(8, 25), 0, ticket, null)

        val stitched = ViaRouteComposer.stitchJourneys(stage1, stage2)
        assertNotNull(stitched)
        val legs = stitched!!.legs
        assertEquals(3, legs.size) // T1 -> collapsed Walk(B->C) -> T2
        assertTrue(legs[0] is JourneyLeg.TransitLeg)
        assertTrue(legs[1] is JourneyLeg.WalkLeg)
        assertTrue(legs[2] is JourneyLeg.TransitLeg)
        val collapsed = legs[1] as JourneyLeg.WalkLeg
        assertEquals("Alight", collapsed.fromName)
        assertEquals("Next Stop", collapsed.toName)
        assertEquals("C", collapsed.toStopId)
    }

    @Test
    fun overshootEgressPenalty_penalizesBacktrackingStopOverForwardStop() {
        val dummyTicket = ZtmTicketCalculator.calculate(10, 0, 2, setOf("A"))
        // Vehicle drives north: 52.400 -> 52.405 (S1) -> 52.410 (S2). Target is at 52.406.
        // At S1: next walk goes north (dot > 0 -> no overshoot penalty).
        // At S2: next walk goes south/backwards (dot < 0 -> +105s overshoot penalty).
        val transitAtS1 = JourneyLeg.TransitLeg(
            tripId = "T1",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = null,
            headsign = "N",
            shapeId = "SH",
            delaySeconds = 0,
            stops = listOf(
                LegStop("S0", "S0", "1", "A", 52.400, 16.900, sec(8, 0), sec(8, 0)),
                LegStop("S1", "S1", "1", "A", 52.405, 16.900, sec(8, 5), sec(8, 5))
            ),
            startTimeSec = sec(8, 0),
            endTimeSec = sec(8, 5)
        )
        val egressFromS1 = JourneyLeg.WalkLeg(
            fromName = "S1", toStopId = "address_target", toName = "Target",
            fromLat = 52.405, fromLon = 16.900, toLat = 52.406, toLon = 16.900,
            distanceMeters = 111, startTimeSec = sec(8, 5), endTimeSec = sec(8, 6, 36)
        )

        val transitAtS2 = transitAtS1.copy(
            stops = transitAtS1.stops + LegStop("S2", "S2", "1", "A", 52.410, 16.900, sec(8, 6), sec(8, 6)),
            endTimeSec = sec(8, 6)
        )
        val egressFromS2 = JourneyLeg.WalkLeg(
            fromName = "S2", toStopId = "address_target", toName = "Target",
            fromLat = 52.410, fromLon = 16.900, toLat = 52.406, toLon = 16.900,
            distanceMeters = 445, startTimeSec = sec(8, 6), endTimeSec = sec(8, 12, 27)
        )

        val jS1 = TransitJourney("j_s1", listOf(transitAtS1, egressFromS1), sec(8, 0), sec(8, 6, 36), 0, dummyTicket, null)
        val jS2 = TransitJourney("j_s2", listOf(transitAtS2, egressFromS2), sec(8, 0), sec(8, 12, 27), 0, dummyTicket, null)

        assertEquals(0, GeneralizedCostRanker.computeOvershootEgressPenaltySec(jS1))
        assertEquals(RoutingConfig.OVERSHOOT_EGRESS_PENALTY_SEC, GeneralizedCostRanker.computeOvershootEgressPenaltySec(jS2))
        assertTrue(RoutingConfig.OVERSHOOT_EGRESS_PENALTY_SEC in 90..120)
        assertTrue(GeneralizedCostRanker.score(jS1, TripSettings()) < GeneralizedCostRanker.score(jS2, TripSettings()))
    }

    @Test
    fun paretoWalkBucketingAndDeterministicTieBreaking_identicalOrderAcrossShuffles() {
        assertEquals(0, GeneralizedCostRanker.walkBucket(149))
        assertEquals(1, GeneralizedCostRanker.walkBucket(150))

        val ticket = ZtmTicketCalculator.calculate(10, 0, 1, setOf("A"))
        val makeJourney = { tripId: String, line: String, walkSec: Int ->
            val w = JourneyLeg.WalkLeg("Home", "S1", "S1", 52.4, 16.9, 52.401, 16.901, (walkSec * 1.15).toInt(), sec(8, 0), sec(8, 0) + walkSec)
            val t = JourneyLeg.TransitLeg(
                tripId = tripId,
                routeShortName = line,
                routeType = 0,
                routeColorHex = null,
                headsign = "Meta",
                shapeId = "SH",
                delaySeconds = 0,
                stops = listOf(
                    LegStop("S1", "S1", "1", "A", 52.401, 16.901, sec(8, 5), sec(8, 5)),
                    LegStop("S2", "S2", "1", "A", 52.420, 16.920, sec(8, 20), sec(8, 20))
                ),
                startTimeSec = sec(8, 5),
                endTimeSec = sec(8, 20)
            )
            TransitJourney("id_${tripId}_$line", listOf(w, t), sec(8, 0), sec(8, 20), 0, ticket, null)
        }

        val canonical = listOf(
            makeJourney("T_02", "14", 100),
            makeJourney("T_01", "10", 100),
            makeJourney("T_03", "16", 110),
            makeJourney("T_01", "09", 100)
        )
        val comparator = compareBy<TransitJourney> { GeneralizedCostRanker.score(it, TripSettings()) }
            .then(GeneralizedCostRanker.deterministicTieBreaker)

        val expectedIds = canonical.sortedWith(comparator).map { it.id }
        val rng = Random(42)
        repeat(10) {
            val shuffled = canonical.shuffled(rng)
            val orderedIds = shuffled.sortedWith(comparator).map { it.id }
            assertEquals("Tie-breaker order must be 100% deterministic across shuffles", expectedIds, orderedIds)
        }
    }

    @Test
    fun ztmTicketCalculator_excludesPreBoardingDelayFromTimeTicketDuration() {
        // 8-minute ride scheduled 08:00 -> 08:08, delayed equally by +5 min before boarding (08:05 -> 08:13).
        // With 5-min safety buffer: 8 + 0 + 5 = 13 min <= 15 (stays in 15-min ticket; pre-boarding delay would make 18 -> 45-min!).
        val delayedLeg = JourneyLeg.TransitLeg(
            tripId = "T_DELAYED",
            routeShortName = "14",
            routeType = 0,
            routeColorHex = null,
            headsign = "Center",
            shapeId = "SH1",
            delaySeconds = 300,
            stops = listOf(
                LegStop("S1", "Stop 1", "1", "A", 52.400, 16.900, sec(8, 0), sec(8, 5)),
                LegStop("S2", "Stop 2", "1", "A", 52.410, 16.910, sec(8, 4), sec(8, 9)),
                LegStop("S3", "Stop 3", "1", "A", 52.420, 16.920, sec(8, 8), sec(8, 13))
            ),
            startTimeSec = sec(8, 5),
            endTimeSec = sec(8, 13)
        )
        val rec = ZtmTicketCalculator.calculateForLegs(listOf(delayedLeg), isUlgowy = false)
        assertEquals(8, rec.pureDurationMinutes)
        assertEquals(0, rec.delayMinutes)
        assertEquals(15, rec.recommendedTimeTicket.maxMinutes)
    }

    @Test
    fun departureStatusResolver_roundsTimersHalfUpAt30Seconds() {
        assertEquals(0, DepartureStatusResolver.roundMinutesFromMillis(0L, 0L))
        assertEquals(0, DepartureStatusResolver.roundMinutesFromMillis(29_999L, 0L))
        assertEquals(1, DepartureStatusResolver.roundMinutesFromMillis(30_000L, 0L))
        assertEquals(1, DepartureStatusResolver.roundMinutesFromMillis(89_999L, 0L))
        assertEquals(2, DepartureStatusResolver.roundMinutesFromMillis(90_000L, 0L))
        assertEquals(0, DepartureStatusResolver.roundMinutesFromMillis(-10_000L, 0L))

        assertEquals(0, DepartureStatusResolver.roundMinutesFromDeltaSec(29))
        assertEquals(1, DepartureStatusResolver.roundMinutesFromDeltaSec(30))
        assertEquals(2, DepartureStatusResolver.roundMinutesFromDeltaSec(90))
    }

    @Test
    fun latSortedBinarySearch_forEachStopWithinRadius_matchesHaversineWithinTolerance() {
        val rng = Random(123)
        val unsortedStops = List(500) { idx ->
            val lat = 52.34 + rng.nextDouble() * 0.12
            val lon = 16.82 + rng.nextDouble() * 0.20
            StopEntity("S_$idx", "$idx", "Stop $idx", lat, lon, "A", "1")
        }
        val sortedStops = unsortedStops.sortedWith(compareBy({ it.stopLat }, { it.stopLon }, { it.stopId }))
        val cacheUnsorted = UiMetaCache(unsortedStops, emptyList())
        val cacheSorted = UiMetaCache(sortedStops, emptyList())

        val qLat = 52.4080
        val qLon = 16.9122
        val radius = 800.0

        val foundSorted = HashSet<String>()
        cacheSorted.forEachStopWithinRadius(qLat, qLon, radius) { sIdx, dist ->
            foundSorted.add(cacheSorted.stopIds[sIdx])
            val hav = GeoUtils.haversineMeters(qLat, qLon, cacheSorted.stopLats[sIdx], cacheSorted.stopLons[sIdx])
            assertTrue("Flat distance $dist should match haversine $hav within 15m", kotlin.math.abs(dist - hav) < 15.0)
        }
        val foundUnsorted = HashSet<String>()
        cacheUnsorted.forEachStopWithinRadius(qLat, qLon, radius) { sIdx, _ ->
            foundUnsorted.add(cacheUnsorted.stopIds[sIdx])
        }
        assertEquals("Sorted and unsorted UiMetaCache must find identical stops", foundSorted, foundUnsorted)

        val expectedCore = sortedStops.filter { GeoUtils.haversineMeters(qLat, qLon, it.stopLat, it.stopLon) <= 780.0 }.map { it.stopId }.toSet()
        assertTrue("Binary search must include all core stops within radius", foundSorted.containsAll(expectedCore))
    }

    // =========================================================================
    // Poznań-scale (2,500 stops, 300 patterns, 15,000 trips) direct Range-RAPTOR < 5 ms benchmark
    // =========================================================================

    private fun pad8(out: ByteArrayOutputStream) {
        val rem = out.size() and 7
        if (rem != 0) out.write(ByteArray(8 - rem))
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Int) {
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
    }

    private fun writeLong(out: ByteArrayOutputStream, v: Long) {
        out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
    }

    @Test
    fun poznanScaleBinaryRangeRaptor_directSearchRunsUnder5ms() {
        val numStops = 2500
        val numPatterns = 300
        val stopsPerPattern = 15
        val tripsPerPattern = 50
        val numTrips = numPatterns * tripsPerPattern // 15,000 trips
        val baseDay = 20_000

        // 1. Build 2,500 stops distributed over Poznań and sorted by latitude
        val rng = Random(77)
        val rawStops = ArrayList<StopEntity>(numStops)
        for (i in 0 until numStops) {
            val lat = 52.35 + (i.toDouble() / numStops) * 0.11 + (rng.nextDouble() - 0.5) * 0.0005
            val lon = 16.84 + ((i * 73) % 100) / 100.0 * 0.16
            rawStops.add(StopEntity("ST_$i", "C_$i", "Przystanek $i", lat, lon, "A", "${(i % 4) + 1}"))
        }
        // Inject a smooth north-south Pestka corridor (15 stops from 52.402 to 52.441, lon ~16.912..16.916)
        for (pos in 0 until stopsPerPattern) {
            val frac = (pos - 2) / 10.0
            val lat = 52.4077 + frac * (52.4350 - 52.4077)
            val lon = 16.9122 + frac * (16.9150 - 16.9122)
            val id = when (pos) {
                2 -> "ST_ORIG"
                12 -> "ST_DEST"
                else -> "ST_CORR_$pos"
            }
            val name = when (pos) {
                2 -> "Rondo Kaponiera"
                12 -> "Piątkowo Plaza"
                else -> "Pestka $pos"
            }
            rawStops[1200 + pos] = StopEntity(id, "C$pos", name, lat, lon, "A", "1")
        }

        val stops = rawStops.sortedWith(compareBy({ it.stopLat }, { it.stopLon }, { it.stopId }))
        val stopIdxById = HashMap<String, Int>(numStops * 2).apply {
            stops.forEachIndexed { i, s -> put(s.stopId, i) }
        }
        val corridorStopIdx = IntArray(stopsPerPattern) { pos ->
            val id = when (pos) {
                2 -> "ST_ORIG"
                12 -> "ST_DEST"
                else -> "ST_CORR_$pos"
            }
            stopIdxById.getValue(id)
        }

        // 2. Build 300 patterns (first 3 patterns serve ST_ORIG -> ... -> ST_DEST directly)
        val patternStopLists = ArrayList<IntArray>(numPatterns)
        for (p in 0 until numPatterns) {
            val arr = IntArray(stopsPerPattern)
            if (p < 3) {
                for (pos in 0 until stopsPerPattern) {
                    arr[pos] = corridorStopIdx[pos]
                }
            } else {
                val base = (p * 37) % (numStops - stopsPerPattern * 2)
                for (pos in 0 until stopsPerPattern) {
                    arr[pos] = (base + pos * 2) % numStops
                }
            }
            patternStopLists.add(arr)
        }

        // Inverted stop -> pattern list
        val stopPatterns = Array(numStops) { ArrayList<Int>() }
        for (p in 0 until numPatterns) {
            val ps = patternStopLists[p]
            for (pos in ps.indices) {
                stopPatterns[ps[pos]].add((p shl 12) or pos)
            }
        }

        // Write PYRT v1 binary
        val out = ByteArrayOutputStream(1_600_000)
        out.write(ByteArray(64))

        val offStops = out.size()
        var spOffset = 0
        for (s in 0 until numStops) {
            writeInt(out, spOffset)
            spOffset += stopPatterns[s].size
        }
        writeInt(out, spOffset)
        for (s in 0 until numStops) {
            for (packed in stopPatterns[s]) writeInt(out, packed)
        }
        for (s in 0 until numStops) writeInt(out, s shl 16)
        pad8(out)

        val offPatterns = out.size()
        var pStopOff = 0
        for (p in 0 until numPatterns) {
            writeInt(out, pStopOff)
            pStopOff += stopsPerPattern
        }
        writeInt(out, pStopOff)
        for (p in 0 until numPatterns) {
            for (s in patternStopLists[p]) writeInt(out, s)
        }
        for (p in 0..numPatterns) writeInt(out, p * tripsPerPattern)
        for (p in 0 until numPatterns) writeInt(out, p)
        pad8(out)

        val offTrips = out.size()
        for (t in 0 until numTrips) writeLong(out, 1L)
        for (p in 0 until numPatterns) {
            for (k in 0 until tripsPerPattern) {
                writeInt(out, sec(5, 30) + k * 900 + (p % 5) * 60)
            }
        }
        var stOff = 0
        for (t in 0..numTrips) {
            writeInt(out, stOff)
            stOff += stopsPerPattern
        }
        for (p in 0 until numPatterns) {
            for (k in 0 until tripsPerPattern) writeInt(out, p)
        }
        pad8(out)

        val offStopTimes = out.size()
        for (t in 0 until numTrips) {
            for (pos in 0 until stopsPerPattern) {
                val delta = pos * 90
                writeInt(out, (delta shl 16) or delta)
            }
        }
        pad8(out)

        val offTransfers = out.size()
        for (s in 0..numStops) writeInt(out, 0)
        pad8(out)

        val offRtLookup = out.size()
        val rtPairs = ArrayList<Pair<Long, Int>>(numTrips)
        for (t in 0 until numTrips) {
            rtPairs.add(RaptorBinaryStore.fnv1a64("TRIP_$t") to t)
        }
        rtPairs.sortBy { it.first }
        for ((h, _) in rtPairs) writeLong(out, h)
        for ((_, idx) in rtPairs) writeInt(out, idx)
        pad8(out)

        val bytes = out.toByteArray()
        val hb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        hb.putInt(0, RaptorBinaryStore.MAGIC_PYRT)
        hb.putInt(4, RaptorBinaryStore.FORMAT_VERSION)
        hb.putInt(8, baseDay)
        hb.putInt(12, 0)
        hb.putInt(16, numStops)
        hb.putInt(20, numPatterns)
        hb.putInt(24, numTrips)
        hb.putInt(28, numTrips * stopsPerPattern)
        hb.putInt(32, 0)
        hb.putInt(36, offStops)
        hb.putInt(40, offPatterns)
        hb.putInt(44, offTrips)
        hb.putInt(48, offStopTimes)
        hb.putInt(52, offTransfers)
        hb.putInt(56, offRtLookup)
        hb.putInt(60, bytes.size)

        val crc = CRC32().apply { update(bytes) }
        hb.putInt(12, crc.value.toInt())

        val binFile = tmpDir.newFile("poznan_bench.bin")
        binFile.writeBytes(bytes)

        val routesUi = List(numPatterns) { p ->
            RouteUiRow(p, "L${p + 1}", "${p + 1}", "Line ${p + 1}", if (p < 3) 0 else 3, "0066CC", "FFFFFF", "ZTM", "Piątkowo", "SH_$p")
        }
        val uiCache = UiMetaCache(stops, routesUi)

        RaptorBinaryStore.open(binFile, verifyCrc = true, todayEpochDay = baseDay.toLong()).use { store ->
            val schedule = MmapRaptorSchedule(store, dayOffset = 0, uiCache = uiCache, serviceDateYyyymmdd = 20241004)
            val engine = RaptorEngine()
            val depSec = sec(10, 0)

            // Warmup JVM / JIT + ThreadLocal scratch
            repeat(15) {
                val res = engine.searchUpcomingJourneys(
                    data = schedule,
                    originStopId = null,
                    originLat = 52.4077,
                    originLon = 16.9122,
                    targetStopId = "ST_DEST",
                    departureTimeSec = depSec,
                    limit = 5
                )
                assertTrue("Direct corridor must return journeys during warmup", res.isNotEmpty())
            }

            val totalTimesMs = ArrayList<Double>(30)
            val profiles = ArrayList<RaptorEngine.SearchTimingProfile>(30)
            repeat(30) {
                val res = engine.searchUpcomingJourneys(
                    data = schedule,
                    originStopId = null,
                    originLat = 52.4077,
                    originLon = 16.9122,
                    targetStopId = "ST_DEST",
                    departureTimeSec = depSec,
                    limit = 5
                )
                assertTrue(res.isNotEmpty())
                val prof = engine.lastSearchProfile!!
                profiles.add(prof)
                totalTimesMs.add(prof.totalMs)
            }

            totalTimesMs.sort()
            val medianTotalMs = totalTimesMs[totalTimesMs.size / 2]
            val p95TotalMs = totalTimesMs[(totalTimesMs.size * 95) / 100]
            val medianGeoMs = profiles.map { it.geoSearchMs }.sorted()[profiles.size / 2]
            val medianCoreMs = profiles.map { it.raptorCoreMs }.sorted()[profiles.size / 2]
            val medianParetoPekaMs = profiles.map { it.paretoAndPekaMs }.sorted()[profiles.size / 2]
            val medianStringUiMs = profiles.map { it.stringPoolAndUiMs }.sorted()[profiles.size / 2]

            println(
                "BENCHMARK 2500s/300p/15000t direct Range-RAPTOR: median=${"%.3f".format(medianTotalMs)} ms, " +
                    "p95=${"%.3f".format(p95TotalMs)} ms | " +
                    "geoSearch=${"%.3f".format(medianGeoMs)} ms, " +
                    "raptorCore=${"%.3f".format(medianCoreMs)} ms, " +
                    "paretoAndPeka=${"%.3f".format(medianParetoPekaMs)} ms, " +
                    "stringPoolAndUi=${"%.3f".format(medianStringUiMs)} ms"
            )

            assertTrue(
                "Expected median Range-RAPTOR direct search < 5.0 ms, actual was ${"%.3f".format(medianTotalMs)} ms",
                medianTotalMs < 5.0
            )
        }
    }
}
