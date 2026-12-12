package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.ui.localization.devModeCountdownMessage
import pl.poznan.pyrtransit.ui.localization.devModeEnabledMessage
import pl.poznan.pyrtransit.ui.localization.devModeSectionTitle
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
}
