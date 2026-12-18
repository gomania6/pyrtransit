package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.CarrierGroup
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.ui.localization.carrierGroupLabel
import pl.poznan.pyrtransit.ui.localization.formatHiddenCarriersSummary
import pl.poznan.pyrtransit.ui.localization.fromGpsPlaceholder
import pl.poznan.pyrtransit.ui.localization.stringsFor
import pl.poznan.pyrtransit.ui.localization.toFieldPlaceholder
import pl.poznan.pyrtransit.ui.localization.useGpsTooltip

class CarrierFilterAndGpsUxTest {

    private val engine = RaptorEngine()

    private fun buildMultiCarrierGraph(): RaptorData {
        val stops = listOf(
            StopEntity("S_A", "A01", "Rondo Śródka", 52.4095, 16.9564, "A", "1"),
            StopEntity("S_B", "B01", "Swarzędz", 52.4045, 17.0734, "B", "1")
        )

        val routes = listOf(
            RouteEntity("rail_KW1", "KW", "KW 77401", "Poznań - Swarzędz", 2, "E6000A", "FFFFFF"),
            RouteEntity("401", "11", "401", "Rondo Śródka - Swarzędz", 3, "0B6E4F", "FFFFFF"),
            RouteEntity("173", "2", "173", "Rondo Śródka - Swarzędz", 3, "0066CC", "FFFFFF")
        )

        val trips = listOf(
            TripEntity("T_KW", "rail_KW1", "WK", "Swarzędz", 0, ""),
            TripEntity("T_SPK", "401", "WK", "Swarzędz", 0, ""),
            TripEntity("T_MPK", "173", "WK", "Swarzędz", 0, "")
        )

        fun sec(h: Int, m: Int): Int = h * 3600 + m * 60

        val stopTimes = listOf(
            // Быстрый поезд KW: 08:05 -> 08:15 (10 мин)
            StopTimeEntity("T_KW", 1, "S_A", sec(8, 5), sec(8, 5)),
            StopTimeEntity("T_KW", 2, "S_B", sec(8, 15), sec(8, 15)),
            // Автобус SPK Swarzędz 401: 08:06 -> 08:22 (16 мин)
            StopTimeEntity("T_SPK", 1, "S_A", sec(8, 6), sec(8, 6)),
            StopTimeEntity("T_SPK", 2, "S_B", sec(8, 22), sec(8, 22)),
            // Автобус MPK / ZTM 173: 08:07 -> 08:30 (23 мин)
            StopTimeEntity("T_MPK", 1, "S_A", sec(8, 7), sec(8, 7)),
            StopTimeEntity("T_MPK", 2, "S_B", sec(8, 30), sec(8, 30))
        )

        return TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261217,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
    }

    @Test
    fun carrierGroupResolve_mapsRealAgencyIdsAndLegacyFallback() {
        assertEquals(CarrierGroup.ZTM_MPK, CarrierGroup.resolve("2", 0, "10"))
        assertEquals(CarrierGroup.SPK_SWARZEDZ, CarrierGroup.resolve("11", 3, "401"))
        assertEquals(CarrierGroup.PKS, CarrierGroup.resolve("16", 3, "501"))
        assertEquals(CarrierGroup.SUBURBAN_ZTM, CarrierGroup.resolve("4", 3, "511"))
        assertEquals(CarrierGroup.SUBURBAN_ZTM, CarrierGroup.resolve("12", 3, "431"))
        assertEquals(CarrierGroup.KW, CarrierGroup.resolve("KW", 2, "KW 123"))
        assertEquals(CarrierGroup.POLREGIO, CarrierGroup.resolve("REG", 2, "R 77101"))

        // Legacy fallback when ui_meta.db still stores "ZTM"
        assertEquals(CarrierGroup.SPK_SWARZEDZ, CarrierGroup.resolve("ZTM", 3, "405"))
        assertEquals(CarrierGroup.PKS, CarrierGroup.resolve("ZTM", 3, "PKS 100"))
        assertEquals(CarrierGroup.SUBURBAN_ZTM, CarrierGroup.resolve("ZTM", 3, "702"))
        assertEquals(CarrierGroup.ZTM_MPK, CarrierGroup.resolve("ZTM", 0, "15"))
    }

    @Test
    fun raptorEngine_excludesBlockedCarriersAndFindsAlternativeRoutes() {
        val graph = buildMultiCarrierGraph()
        val depSec = 8 * 3600

        // Без блокировки: находится поезд KW
        val allResults = engine.searchFromStop(
            data = graph,
            originStopId = "S_A",
            targetStopId = "S_B",
            departureTimeSec = depSec,
            tripSettings = TripSettings()
        )
        assertTrue(allResults.any { it.transitLegs.any { leg -> leg.routeShortName == "KW 77401" } })

        // Блокируем KW -> RAPTOR строит альтернативу через SPK 401 (без KW в выдаче)
        val noKwResults = engine.searchFromStop(
            data = graph,
            originStopId = "S_A",
            targetStopId = "S_B",
            departureTimeSec = depSec,
            tripSettings = TripSettings(excludedAgencies = setOf(CarrierGroup.KW.key))
        )
        assertTrue("Должен найтись альтернативный маршрут", noKwResults.isNotEmpty())
        assertFalse(noKwResults.any { it.transitLegs.any { leg -> leg.routeShortName == "KW 77401" } })
        assertTrue(noKwResults.any { it.transitLegs.any { leg -> leg.routeShortName == "401" } })

        // Блокируем KW и SPK Swarzędz -> RAPTOR находит альтернативу MPK 173
        val onlyMpkResults = engine.searchFromStop(
            data = graph,
            originStopId = "S_A",
            targetStopId = "S_B",
            departureTimeSec = depSec,
            tripSettings = TripSettings(excludedAgencies = setOf(CarrierGroup.KW.key, CarrierGroup.SPK_SWARZEDZ.key))
        )
        assertTrue("Должен найтись маршрут MPK 173", onlyMpkResults.isNotEmpty())
        assertTrue(onlyMpkResults.all { j -> j.transitLegs.all { it.routeShortName == "173" } })
    }

    @Test
    fun tripSettings_tracksActiveFiltersForExcludedAgencies() {
        val defaultSettings = TripSettings()
        assertFalse(defaultSettings.hasActiveFilters)

        val filtered = TripSettings(excludedAgencies = setOf(CarrierGroup.KW.key))
        assertTrue(filtered.hasActiveFilters)
        assertEquals(1, filtered.activeFiltersCount)
    }

    @Test
    fun allLocales_haveGpsPlaceholderAndCarrierFilterStrings() {
        val locales = listOf(AppLanguage.PL, AppLanguage.RU, AppLanguage.UK, AppLanguage.EN, AppLanguage.DE)
        for (lang in locales) {
            val s = stringsFor(lang)
            assertTrue(s.fromGpsPlaceholder().isNotBlank())
            assertTrue(s.toFieldPlaceholder().isNotBlank())
            assertTrue(s.useGpsTooltip().isNotBlank())
            for (group in CarrierGroup.entries) {
                assertTrue(s.carrierGroupLabel(group).isNotBlank())
            }
            val summary = s.formatHiddenCarriersSummary(setOf(CarrierGroup.KW.key, CarrierGroup.PKS.key))
            assertTrue(summary.contains("2"))
        }
    }
}
