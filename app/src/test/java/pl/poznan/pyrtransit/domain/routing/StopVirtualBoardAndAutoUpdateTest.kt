package pl.poznan.pyrtransit.domain.routing

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.worker.GtfsSyncWorker
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo

class StopVirtualBoardAndAutoUpdateTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    @Test
    fun autoUpdateWifiOnly_defaultsTrue_andAllowsMobileDataWhenDisabled() {
        val defaults = AppSettings()
        assertTrue("По умолчанию автообновление должно быть только по Wi-Fi", defaults.autoUpdateWifiOnly)

        assertEquals(NetworkType.UNMETERED, GtfsSyncWorker.requiredNetworkType(wifiOnly = true))
        assertEquals(NetworkType.CONNECTED, GtfsSyncWorker.requiredNetworkType(wifiOnly = false))

        // Wi-Fi only = true -> требует unmetered сеть
        assertTrue(GtfsSyncWorker.isAutoUpdateNetworkAllowed(wifiOnly = true, isUnmetered = true, hasInternet = true))
        assertFalse(GtfsSyncWorker.isAutoUpdateNetworkAllowed(wifiOnly = true, isUnmetered = false, hasInternet = true))
        assertFalse(GtfsSyncWorker.isAutoUpdateNetworkAllowed(wifiOnly = true, isUnmetered = false, hasInternet = false))

        // Wi-Fi only = false -> разрешает мобильные данные (metered + hasInternet)
        assertTrue(GtfsSyncWorker.isAutoUpdateNetworkAllowed(wifiOnly = false, isUnmetered = false, hasInternet = true))
        assertTrue(GtfsSyncWorker.isAutoUpdateNetworkAllowed(wifiOnly = false, isUnmetered = true, hasInternet = true))
        assertFalse(GtfsSyncWorker.isAutoUpdateNetworkAllowed(wifiOnly = false, isUnmetered = false, hasInternet = false))
    }

    @Test
    fun stopVirtualBoard_buildsRoutesAndRealtimeDeparturesAndSkipsTerminusAlighting() {
        val stops = listOf(
            StopEntity("RKAP01", "RKAP01", "Rondo Kaponiera", 52.4080, 16.9120, "A", "1"),
            StopEntity("RKAP02", "RKAP02", "Rondo Kaponiera", 52.4083, 16.9124, "A", "2"),
            StopEntity("MTEA01", "MTEA01", "Most Teatralny", 52.4130, 16.9125, "A", "1"),
            StopEntity("GORC01", "GORC01", "Górczyn PKM", 52.3820, 16.8780, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R12", "ztm", "12", "12", 0, "15803D", "FFFFFF"),
            RouteEntity("R169", "ztm", "169", "169", 3, "0284C7", "FFFFFF"),
            RouteEntity("R213", "ztm", "213", "213", 3, null, null),
            RouteEntity("R8", "ztm", "8", "8", 0, "15803D", "FFFFFF")
        )
        val trips = listOf(
            // Трамвай 12 с RKAP01 -> MTEA01 (по расписанию 10:05, задержка +4 мин -> 10:09, живой GPS)
            TripEntity("T12_1", "R12", "WK", "Os. Sobieskiego", 0, ""),
            // Автобус 169 с RKAP01 -> GORC01 (по расписанию 10:07, без задержки)
            TripEntity("T169_1", "R169", "WK", "Os. Kopernika", 0, ""),
            // Ночной 213 с RKAP01 -> GORC01 (далеко ночью в 23:30, должен попасть в список маршрутов, но не в окно 2 ч)
            TripEntity("T213_1", "R213", "WK", "Dębiec PKM", 0, ""),
            // Трамвай 8 ЗАКАНЧИВАЕТ маршрут на RKAP01 (конечная высадка — не должен попадать в табло посадки!)
            TripEntity("T8_END", "R8", "WK", "Rondo Kaponiera", 0, ""),
            // Трамвай 12 с соседней платформы RKAP02 -> GORC01 (10:03)
            TripEntity("T12_SIB", "R12", "WK", "Starołęka PKM", 1, "")
        )
        val stopTimes = listOf(
            StopTimeEntity("T12_1", 1, "RKAP01", sec(10, 5), sec(10, 5)),
            StopTimeEntity("T12_1", 2, "MTEA01", sec(10, 10), sec(10, 10)),
            StopTimeEntity("T169_1", 1, "RKAP01", sec(10, 7), sec(10, 7)),
            StopTimeEntity("T169_1", 2, "GORC01", sec(10, 20), sec(10, 20)),
            StopTimeEntity("T213_1", 1, "RKAP01", sec(23, 30), sec(23, 30)),
            StopTimeEntity("T213_1", 2, "GORC01", sec(23, 45), sec(23, 45)),
            StopTimeEntity("T8_END", 1, "MTEA01", sec(10, 0), sec(10, 0)),
            StopTimeEntity("T8_END", 2, "RKAP01", sec(10, 6), sec(10, 6)),
            StopTimeEntity("T12_SIB", 1, "RKAP02", sec(10, 3), sec(10, 3)),
            StopTimeEntity("T12_SIB", 2, "GORC01", sec(10, 18), sec(10, 18))
        )

        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val primaryPlatform = StopPlatformInfo(
            stopId = "RKAP01",
            stopName = "Rondo Kaponiera",
            stopCode = "RKAP01",
            platformCode = "1",
            latitude = 52.4080,
            longitude = 16.9120,
            zoneId = "A",
            hasTram = true,
            hasBus = true,
            hasRail = false,
            bearingDegrees = 0f,
            alightingDirections = emptyList(),
            boardingDirections = emptyList()
        )
        val liveVehicle12 = LiveVehicle(
            vehicleId = "V_TRAM_12",
            label = "12",
            tripId = "T12_1",
            routeId = "R12",
            latitude = 52.4060,
            longitude = 16.9110,
            bearing = 0f,
            timestampEpochSec = 1_700_000_000L
        )

        // 1. Только выбранная платформа RKAP01 в 10:00
        val singleBoard = StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = primaryPlatform,
            targetStopIds = listOf("RKAP01"),
            platformLabelsByStopId = mapOf("RKAP01" to "RKAP01"),
            siblingPlatformCount = 2,
            includeAllSiblingPlatforms = false,
            nowTimeSec = sec(10, 0),
            delayProvider = { tripId, _, _ -> if (tripId == "T12_1") 240 else null },
            vehicles = listOf(liveVehicle12)
        )

        // Маршруты на RKAP01: трамвай 12 -> автобус 169 -> ночной 213 (линия 8 только на высадку — исключена!)
        assertEquals(listOf("12", "169", "213"), singleBoard.routes.map { it.routeShortName })

        // Отправления в ближайшие 2 часа: сначала 169 (10:07), затем задержанный 12 (10:05 + 4 мин = 10:09)
        assertEquals(2, singleBoard.departures.size)
        assertEquals("169", singleBoard.departures[0].routeShortName)
        assertEquals(sec(10, 7), singleBoard.departures[0].predictedDepartureSec)
        assertFalse(singleBoard.departures[0].hasRealtimeSignal)
        assertNull(singleBoard.departures[0].matchedVehicleId)

        assertEquals("12", singleBoard.departures[1].routeShortName)
        assertEquals(sec(10, 5), singleBoard.departures[1].scheduledDepartureSec)
        assertEquals(sec(10, 9), singleBoard.departures[1].predictedDepartureSec)
        assertEquals(240, singleBoard.departures[1].delaySeconds)
        assertTrue(singleBoard.departures[1].hasRealtimeSignal)
        assertEquals("V_TRAM_12", singleBoard.departures[1].matchedVehicleId)

        // 2. Вся остановка (обе платформы RKAP01 + RKAP02)
        val combinedBoard = StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = primaryPlatform,
            targetStopIds = listOf("RKAP01", "RKAP02"),
            platformLabelsByStopId = mapOf("RKAP01" to "RKAP01", "RKAP02" to "RKAP02"),
            siblingPlatformCount = 2,
            includeAllSiblingPlatforms = true,
            nowTimeSec = sec(10, 0),
            delayProvider = { tripId, _, _ -> if (tripId == "T12_1") 240 else null },
            vehicles = listOf(liveVehicle12)
        )

        assertEquals(3, combinedBoard.departures.size)
        assertEquals("RKAP02", combinedBoard.departures[0].platformLabel)
        assertEquals(sec(10, 3), combinedBoard.departures[0].predictedDepartureSec)
        assertEquals("RKAP01", combinedBoard.departures[1].platformLabel)
        assertNotNull(combinedBoard.routes.first { it.routeShortName == "12" }.nextDepartureSec)
    }

    @Test
    fun stopVirtualBoard_keepsDelayedTripWhoseScheduledTimeAlreadyPassed() {
        val stops = listOf(
            StopEntity("S1", "S1", "Fredry", 52.4090, 16.9180, "A", "1"),
            StopEntity("S2", "S2", "Okrąglak", 52.4085, 16.9240, "A", "1")
        )
        val routes = listOf(RouteEntity("R3", "ztm", "3", "3", 0, null, null))
        val trips = listOf(TripEntity("T3_LATE", "R3", "WK", "Unii Lubelskiej", 0, ""))
        val stopTimes = listOf(
            StopTimeEntity("T3_LATE", 1, "S1", sec(12, 0), sec(12, 0)),
            StopTimeEntity("T3_LATE", 2, "S2", sec(12, 4), sec(12, 4))
        )
        val schedule = TransitGraphBuilder.build(20261210, stops, routes, trips, stopTimes, emptyList())
        val primary = StopPlatformInfo(
            stopId = "S1", stopName = "Fredry", stopCode = "S1", platformCode = "1",
            latitude = 52.4090, longitude = 16.9180, zoneId = "A",
            hasTram = true, hasBus = false, hasRail = false, bearingDegrees = null,
            alightingDirections = emptyList(), boardingDirections = emptyList()
        )

        // Сейчас 12:04, плановое 12:00 уже прошло, но трамвай опаздывает на +7 мин (прогноз 12:07) -> должен быть на табло!
        val board = StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = primary,
            targetStopIds = listOf("S1"),
            platformLabelsByStopId = mapOf("S1" to "S1"),
            siblingPlatformCount = 1,
            includeAllSiblingPlatforms = false,
            nowTimeSec = sec(12, 4),
            delayProvider = { _, _, _ -> 420 }
        )

        assertEquals(1, board.departures.size)
        assertEquals(sec(12, 7), board.departures[0].predictedDepartureSec)
        assertEquals(420, board.departures[0].delaySeconds)
        assertTrue(board.departures[0].hasRealtimeSignal)
    }

    @Test
    fun clusterPlatformsByName_mergesNearbySameNamePlatformsAndKeepsDistantTownsSeparate() {
        val platforms = listOf(
            StopPlatformInfo(
                stopId = "RKAP01", stopName = "Rondo Kaponiera", stopCode = "RKAP01", platformCode = "1",
                latitude = 52.4080, longitude = 16.9120, zoneId = "A",
                hasTram = true, hasBus = false, hasRail = false, bearingDegrees = 0f,
                alightingDirections = emptyList(), boardingDirections = emptyList()
            ),
            StopPlatformInfo(
                stopId = "RKAP02", stopName = "Rondo Kaponiera", stopCode = "RKAP02", platformCode = "2",
                latitude = 52.4084, longitude = 16.9126, zoneId = "A",
                hasTram = false, hasBus = true, hasRail = false, bearingDegrees = 180f,
                alightingDirections = emptyList(), boardingDirections = emptyList()
            ),
            // Одноимённая остановка «Szkoła» в двух разных населённых пунктах (~10 км друг от друга)
            StopPlatformInfo(
                stopId = "SZK_A1", stopName = "Szkoła", stopCode = "SZK1", platformCode = "1",
                latitude = 52.3500, longitude = 16.8200, zoneId = "B",
                hasTram = false, hasBus = true, hasRail = false, bearingDegrees = null,
                alightingDirections = emptyList(), boardingDirections = emptyList()
            ),
            StopPlatformInfo(
                stopId = "SZK_A2", stopName = "Szkoła", stopCode = "SZK2", platformCode = "2",
                latitude = 52.3502, longitude = 16.8203, zoneId = "B",
                hasTram = false, hasBus = true, hasRail = false, bearingDegrees = null,
                alightingDirections = emptyList(), boardingDirections = emptyList()
            ),
            StopPlatformInfo(
                stopId = "SZK_FAR", stopName = "Szkoła", stopCode = "SZK9", platformCode = "1",
                latitude = 52.4400, longitude = 17.0500, zoneId = "C",
                hasTram = false, hasBus = true, hasRail = false, bearingDegrees = null,
                alightingDirections = emptyList(), boardingDirections = emptyList()
            )
        )

        val clusters = StopVirtualBoardBuilder.clusterPlatformsByName(platforms)
        assertEquals(3, clusters.size)

        val rkap = clusters.first { it.stopName == "Rondo Kaponiera" }
        assertEquals(listOf("RKAP01", "RKAP02"), rkap.stopIds)
        assertTrue(rkap.hasTram)
        assertTrue(rkap.hasBus)
        assertEquals(listOf("A"), rkap.zones)
        assertEquals(52.4082, rkap.latitude, 1e-6)
        assertEquals(16.9123, rkap.longitude, 1e-6)

        val szkClusters = clusters.filter { it.stopName == "Szkoła" }
        assertEquals(2, szkClusters.size)
        assertTrue(szkClusters.any { it.stopIds == listOf("SZK_A1", "SZK_A2") && it.zones == listOf("B") })
        assertTrue(szkClusters.any { it.stopIds == listOf("SZK_FAR") && it.zones == listOf("C") })
    }
}
