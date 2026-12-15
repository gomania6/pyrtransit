package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.ui.localization.devModeCountdownMessage
import pl.poznan.pyrtransit.ui.localization.devModeEnabledMessage
import pl.poznan.pyrtransit.ui.localization.devModeSectionTitle
import pl.poznan.pyrtransit.ui.localization.reportRouteProblemMenuItem
import pl.poznan.pyrtransit.ui.localization.resultsHeaderLiveBadge
import pl.poznan.pyrtransit.ui.localization.resultsHeaderOfflineBadge
import pl.poznan.pyrtransit.ui.localization.stringsFor

class DeveloperModeAndHeaderTest {

    @Test
    fun headerStrings_neverMentionRaptorOrMilliseconds_inAnyLocale() {
        val locales = listOf(AppLanguage.PL, AppLanguage.EN, AppLanguage.RU, AppLanguage.UK, AppLanguage.DE)
        for (lang in locales) {
            val s = stringsFor(lang)
            for (count in listOf(1, 2, 5, 7, 12)) {
                val text = s.foundVariantsMeta(count)
                assertFalse("Header must not mention RAPTOR ($lang): $text", text.contains("RAPTOR", ignoreCase = true))
                assertFalse("Header must not mention ms ($lang): $text", text.contains(" ms", ignoreCase = true))
                assertFalse("Header must not mention мс ($lang): $text", text.contains(" мс", ignoreCase = true))
                assertFalse("Header must not mention Prep ($lang): $text", text.contains("Prep", ignoreCase = true))
                assertFalse("Header must not mention Post ($lang): $text", text.contains("Post", ignoreCase = true))
                assertTrue("Header should include count $count ($lang): $text", text.contains(count.toString()))
            }
            assertTrue(s.resultsHeaderLiveBadge().isNotBlank())
            assertTrue(s.resultsHeaderOfflineBadge().isNotBlank())
            assertTrue(s.devModeCountdownMessage(3).contains("3"))
            assertTrue(s.devModeEnabledMessage().isNotBlank())
            assertTrue(s.devModeSectionTitle().isNotBlank())
        }
    }

    @Test
    fun developerMode_disabledByDefault_andActiveFiltersCountWorks() {
        val defaults = AppSettings()
        assertFalse(defaults.isDeveloperModeEnabled)
        assertEquals(0, defaults.tripSettings.activeFiltersCount)
        assertFalse(defaults.tripSettings.hasActiveFilters)

        val filtered = TripSettings(
            routePreference = RoutePreference.FASTEST,
            maxAccessWalkMinutes = 15,
            excludedLines = setOf("141")
        )
        assertEquals(3, filtered.activeFiltersCount)
        assertTrue(filtered.hasActiveFilters)
    }

    @Test
    fun routeTimeline_snapshotAndHistoryKeepLast5() {
        RouteTimeline.clearHistory()
        RouteTimeline.sink = { }
        for (i in 1L..7L) {
            var clock = 0L
            val tl = RouteTimeline(requestId = i, clockNs = { clock })
            tl.setMetadata("GPS → Stop $i", RouteCacheStatus.MISS, activeFiltersCount = 2)
            tl.recordPrepDurationMs(12)
            tl.recordPass1DurationMs(35)
            tl.recordFullDurationMs(140)
            tl.recordPostDurationMs(8)
            tl.recordOsrmDurationMs(180)
            tl.recordGtfsRtDurationMs(220)
            tl.recordRoutesCount(7)
            clock = 55_000_000L
            tl.mark(RouteStage.FIRST_ROUTES_EMITTED)
            clock = 62_000_000L
            tl.mark(RouteStage.UI_FIRST_CONTENT_RENDERED)
            val snap = tl.publishToHistory()
            assertEquals(62L, snap.totalMs)
            assertEquals(12L, snap.prepMs)
            assertEquals(35L, snap.pass1Ms)
            assertEquals(140L, snap.fullMs)
            assertEquals(8L, snap.postMs)
            assertEquals(180L, snap.osrmMs)
            assertEquals(220L, snap.gtfsRtMs)
            assertEquals(RouteCacheStatus.MISS, snap.cacheStatus)
            assertEquals(2, snap.activeFiltersCount)
            assertTrue(snap.fullReport.contains("RAPTOR Pass 1: 35 ms"))
            assertTrue(snap.fullReport.contains("Cache: MISS"))
        }

        val history = RouteTimeline.recentHistory.value
        assertEquals(5, history.size)
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), history.map { it.requestId })
        RouteTimeline.clearHistory()
    }

    @Test
    fun stopSpatialGrid_matchesBruteForceOnPoznanScale() {
        val g = PoznanScaleRaptorBenchmarkTest.poznanGraph
        val queryLat = 52.4064
        val queryLon = 16.9252
        val radiusMeters = 1250.0

        val expected = HashSet<Int>()
        for (i in 0 until g.stopCount) {
            val d = GeoUtils.fastFlatDistanceMeters(queryLat, queryLon, g.stopLats[i], g.stopLons[i])
            if (d <= radiusMeters) expected.add(i)
        }

        val actual = HashSet<Int>()
        g.forEachStopWithinRadius(queryLat, queryLon, radiusMeters) { idx, dist ->
            assertTrue(dist <= radiusMeters + 1e-6)
            actual.add(idx)
        }

        assertEquals(expected, actual)
        assertTrue("Expected non-empty stops within 1250 m", actual.isNotEmpty())
    }

    @Test
    fun routeSearchDiagnostics_formatsFullReportAndCompactSummaryWithTop8Dropped() {
        val rawDropped = (1..12).map { i ->
            DroppedRouteDiagnostic(
                lines = "L$i",
                departureSec = 15 * 3600 + i * 60,
                arrivalSec = 15 * 3600 + (30 - i) * 60,
                transferCount = 1,
                totalWalkSec = 300,
                reason = if (i % 2 == 0) DropReason.STRICT_DOMINANCE else DropReason.DETOUR_FILTER
            )
        }
        val topDropped = RouteSearchDiagnostics.selectTopDropped(rawDropped)
        assertEquals(8, topDropped.size)
        assertEquals("L12", topDropped.first().lines)

        val diag = RouteSearchDiagnostics(
            queryMode = "isNow",
            queryTimeSec = 15 * 3600 + 34 * 60,
            serviceDate = "2026-12-14",
            dayProfile = "Mon/weekday",
            routePreference = "BEST",
            maxAccessWalkMinutes = 10,
            sparseOriginExpanded = false,
            originRadiusMeters = 833,
            originWalkLimitSec = 600,
            sparseEgressExpanded = true,
            egressRadiusMeters = 1600,
            egressWalkLimitSec = 1200,
            originStops = listOf(ClusterStopDiagnostic("Górczyn PKM", 0, 0, "exact")),
            egressStops = listOf(ClusterStopDiagnostic("Sycowska Centrum Handlowe", 160, 213, "graph")),
            rawCount = 18,
            afterFinalizeCount = 6,
            afterRankerCount = 4,
            shownRoutes = listOf(
                ShownRouteDiagnostic(
                    rank = 1,
                    lines = "703",
                    departureSec = 15 * 3600 + 45 * 60,
                    arrivalSec = 15 * 3600 + 57 * 60,
                    transferCount = 0,
                    initialWalkSec = 0,
                    finalWalkSec = 180,
                    generalizedCost = 17.4,
                    isLiveMatched = true,
                    liveDelaySec = 60
                )
            ),
            topDroppedRoutes = topDropped,
            scheduleGraphHash = "abc123def456",
            scheduleServiceDate = "20261214",
            rtStatus = "Live",
            rtAgeSec = 14L,
            liveMatchedRoutesCount = 1
        )
        val compact = diag.formatCompactDevSummary()
        assertTrue(compact.contains("Funnel: 18→6→4"))
        assertTrue(compact.contains("E:1600m"))
        assertTrue(compact.contains("RT: Live (14s, live 1/4)"))

        val tl = RouteTimeline(requestId = 99L, clockNs = { 0L })
        tl.setMetadata("Górczyn PKM → Auchan Komorniki", RouteCacheStatus.MISS, 0)
        tl.setSearchDiagnostics(diag)
        val report = tl.snapshot().fullReport
        assertTrue(report.contains("--- Parameters & Calendar ---"))
        assertTrue(report.contains("SparseEgress: EXPANDED (radius=1600m, walkLimit=20m)"))
        assertTrue(report.contains("--- Stop Clusters ---"))
        assertTrue(report.contains("Sycowska Centrum Handlowe (160s/213m, graph)"))
        assertTrue(report.contains("--- Shown Routes (1) ---"))
        assertTrue(report.contains("cost=17.4"))
        assertTrue(report.contains("--- Top Dropped Routes (8) ---"))
        assertTrue(report.contains("strict_dominance"))

        for (lang in listOf(AppLanguage.PL, AppLanguage.EN, AppLanguage.RU, AppLanguage.UK, AppLanguage.DE)) {
            assertTrue(stringsFor(lang).reportRouteProblemMenuItem().isNotBlank())
        }
        assertEquals("Zgłoś problem z trasą", stringsFor(AppLanguage.PL).reportRouteProblemMenuItem())
    }

    @Test
    fun raptorEngine_populatesLastSearchTraceWithStrictDominanceDrop() {
        val stops = listOf(
            StopEntity("GOR", "G1", "Górczyn PKM", 52.3814, 16.8810, "A", "1"),
            StopEntity("SYC_180", "S1", "Sycowska Centrum Handlowe", 52.35416, 16.83858, "A", "1"),
            StopEntity("SYC_703", "S2", "Sycowska Centrum Handlowe", 52.35479, 16.83832, "A", "2")
        )
        val routes = listOf(
            RouteEntity("R180", "ztm", "180", "Sycowska CH", 3, "525252", "FFFFFF"),
            RouteEntity("R703", "ztm", "703", "Konarzewo", 3, "525252", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T180", "R180", "WK", "Sycowska CH", 0, "SH180"),
            TripEntity("T703", "R703", "WK", "Konarzewo", 0, "SH703")
        )
        val stopTimes = listOf(
            StopTimeEntity("T180", 1, "GOR", 15 * 3600 + 40 * 60, 15 * 3600 + 40 * 60),
            StopTimeEntity("T180", 2, "SYC_180", 16 * 3600, 16 * 3600),
            StopTimeEntity("T703", 1, "GOR", 15 * 3600 + 45 * 60, 15 * 3600 + 45 * 60),
            StopTimeEntity("T703", 2, "SYC_703", 15 * 3600 + 57 * 60, 15 * 3600 + 57 * 60)
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261214,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "GOR",
            originLat = 52.3814,
            originLon = 16.8810,
            targetStopId = null,
            departureTimeSec = 15 * 3600 + 34 * 60,
            tripSettings = TripSettings(),
            limit = 6,
            originName = "Górczyn PKM",
            targetLat = 52.3541,
            targetLon = 16.8354,
            targetName = "Auchan Komorniki"
        )
        assertEquals(listOf("703"), results.map { it.transitLegs.first().routeShortName })
        val trace = engine.lastSearchTrace
        assertTrue("lastSearchTrace must be populated", trace != null)
        assertTrue("Origin cluster must list Górczyn PKM", trace!!.originStops.any { it.stopName == "Górczyn PKM" })
        assertTrue("Egress cluster must list Sycowska Centrum Handlowe", trace.egressStops.any { it.stopName == "Sycowska Centrum Handlowe" })
        assertTrue(
            "180 must be recorded in droppedRoutes (drops=${trace.droppedRoutes})",
            trace.droppedRoutes.any { it.lines == "180" && it.reason == DropReason.STRICT_DOMINANCE }
        )
    }
}
