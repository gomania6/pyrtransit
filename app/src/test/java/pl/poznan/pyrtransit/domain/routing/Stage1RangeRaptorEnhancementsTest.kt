package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.RouteUiRow
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.JourneyAlternativeTag
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.util.Random
import java.util.zip.CRC32

/**
 * Этап 1: Доработка маршрутизации Range-RAPTOR:
 * 1. Независимые пешие лимиты 5/10/15 мин по расчётному времени (`walkDurationSeconds`) для начала/конца
 *    и строгий лимит `<= 400 м` для внутренних пересадок.
 * 2. Сохранение действительно прямых рейсов («Bezpośrednio») через постобработку (+20 мин порог) без дублей.
 * 3. Единичный учёт финального пешего участка в `arrivalTime` и `totalDuration` для адресных маршрутов.
 * 4. Инвалидация кэша RAPTOR при смене пешего лимита, версии GTFS и обновлении/истечении TTL GTFS-RT.
 * 5. Бенчмарк времени расчёта `< 30 мс` на полноразмерном графе Познани.
 */
class Stage1RangeRaptorEnhancementsTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    /**
     * Сценарий 1: Rondo Rataje -> Termy Maltańskie с лимитом 10 мин против 5 мин.
     * - Ближайшая остановка `RR_NEAR` (~150 м, ~2.5 мин ходьбы) не имеет прямого рейса к Термам,
     *   только короткий подвоз к пересадочной остановке.
     * - Дальняя остановка `RR_DIRECT` (~620 м по прямой, ~9.5 мин пешком с коэффициентом уличной сети)
     *   имеет прямой рейс 184 к `TM_STOP` (~120 м от входа Termy Maltańskie).
     * При лимите 10 мин прямая линия 184 доступна; при лимите 5 мин остановка `RR_DIRECT` отсекается по `walkDurationSeconds`.
     */
    @Test
    fun rondoRatajeToTermyMaltanskie_walkLimit10MinReachesDirectStop_while5MinExcludesIt() {
        val originLat = 52.3958
        val originLon = 16.9506
        val targetLat = 52.4041
        val targetLon = 16.9765

        val stops = listOf(
            // ~150 м от точки старта (~2.5 мин пешком) — проходит в лимит 5 мин
            StopEntity("RR_NEAR", "RR1", "Rondo Rataje", 52.3969, 16.9518, "A", "1"),
            // ~550 м по прямой (~8.3 мин пешком с учётом коэффициента 1.25 и скорости 1.15 м/с) — входит в 10 мин, но НЕ в 5 мин
            StopEntity("RR_DIRECT", "RR2", "Rondo Rataje Dworzec", 52.4005, 16.9532, "A", "2"),
            // Промежуточный узел для 1-пересадочного маршрута
            StopEntity("SR_HUB", "SR1", "Rondo Śródka", 52.4085, 16.9565, "A", "1"),
            // ~110 м от Termy Maltańskie
            StopEntity("TM_STOP", "TM1", "Termy Maltańskie", 52.4036, 16.9752, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_184", "ztm", "184", "Termy Direct", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_7", "ztm", "7", "Tram to Śródka", 0, "008844", "FFFFFF"),
            RouteEntity("R_184B", "ztm", "184B", "Śródka to Termy", 3, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            // Прямой автобус 184 от дальней остановки RR_DIRECT -> TM_STOP
            TripEntity("T_184_DIRECT", "R_184", "WK", "Termy Maltańskie", 0, "SH_184"),
            // Пересадочная связка от ближней остановки RR_NEAR -> SR_HUB -> TM_STOP
            TripEntity("T_7_FEEDER", "R_7", "WK", "Rondo Śródka", 0, "SH_7"),
            TripEntity("T_184B_LEG2", "R_184B", "WK", "Termy Maltańskie", 0, "SH_184B")
        )
        val stopTimes = listOf(
            StopTimeEntity("T_184_DIRECT", 1, "RR_DIRECT", sec(10, 12), sec(10, 12)),
            StopTimeEntity("T_184_DIRECT", 2, "TM_STOP", sec(10, 22), sec(10, 22)),

            StopTimeEntity("T_7_FEEDER", 1, "RR_NEAR", sec(10, 6), sec(10, 6)),
            StopTimeEntity("T_7_FEEDER", 2, "SR_HUB", sec(10, 15), sec(10, 15)),

            StopTimeEntity("T_184B_LEG2", 1, "SR_HUB", sec(10, 20), sec(10, 20)),
            StopTimeEntity("T_184B_LEG2", 2, "TM_STOP", sec(10, 32), sec(10, 32))
        )

        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val engine = RaptorEngine()

        val results10Min = engine.searchUpcomingJourneys(
            data = data,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = sec(10, 0),
            tripSettings = TripSettings(maxAccessWalkMinutes = 10),
            limit = 5,
            originName = "Rondo Rataje",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Termy Maltańskie"
        )
        assertTrue(
            "При лимите 10 мин прямой рейс 184 от дальней остановки RR_DIRECT должен быть найден",
            results10Min.any { j -> j.transitLegs.size == 1 && j.transitLegs.first().routeShortName == "184" }
        )

        val results5Min = engine.searchUpcomingJourneys(
            data = data,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = sec(10, 0),
            tripSettings = TripSettings(maxAccessWalkMinutes = 5),
            limit = 5,
            originName = "Rondo Rataje",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Termy Maltańskie"
        )
        assertTrue("При лимите 5 мин маршрут через ближнюю остановку RR_NEAR должен находиться", results5Min.isNotEmpty())
        assertTrue(
            "При лимите 5 мин остановка RR_DIRECT (~8.3 мин пешком) должна быть исключена по walkDurationSeconds",
            results5Min.none { j -> j.transitLegs.first().boardingStop.stopId == "RR_DIRECT" }
        )
    }

    /**
     * Сценарий 2: Прямой рейс медленнее пересадочного на 18 минут (в пределах порога 20 мин)
     * должен сохраняться через постобработку, помечаться `DIRECT` (`Bezpośrednio`) и не дублироваться.
     * Прямой рейс, медленнее более чем на 20 минут (например, +24 мин), не добавляется принудительно.
     */
    @Test
    fun directRouteWithin20MinSlowerThanTransfer_isPreservedAndTaggedBezposrednioWithoutDuplicates() {
        assertEquals("Bezpośrednio", stringsFor(AppLanguage.PL).directAlternativeTag)

        val stops = listOf(
            StopEntity("S_A", "A1", "Start", 52.4000, 16.9000, "A", "1"),
            StopEntity("S_HUB", "H1", "Hub", 52.4150, 16.9150, "A", "1"),
            StopEntity("S_B", "B1", "Target", 52.4300, 16.9300, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R_FAST1", "ztm", "12", "Fast Tram 1", 0, "00AA00", "FFFFFF"),
            RouteEntity("R_FAST2", "ztm", "16", "Fast Tram 2", 0, "00AA00", "FFFFFF"),
            RouteEntity("R_DIRECT", "ztm", "157", "Direct Bus", 3, "0066CC", "FFFFFF")
        )

        fun buildSchedule(directArrivalSec: Int): RaptorData {
            val trips = listOf(
                // Пересадочный экспресс: отправление 08:05, прибытие 08:25 (20 мин)
                TripEntity("T_F1", "R_FAST1", "WK", "Hub", 0, "SH_F1"),
                TripEntity("T_F2", "R_FAST2", "WK", "Target", 0, "SH_F2"),
                // Прямой автобус: отправление 08:02, прибытие directArrivalSec (доминируется по времени/выходу!)
                TripEntity("T_DIR", "R_DIRECT", "WK", "Target", 0, "SH_DIR")
            )
            val stopTimes = listOf(
                StopTimeEntity("T_F1", 1, "S_A", sec(8, 5), sec(8, 5)),
                StopTimeEntity("T_F1", 2, "S_HUB", sec(8, 13), sec(8, 13)),
                StopTimeEntity("T_F2", 1, "S_HUB", sec(8, 16), sec(8, 16)),
                StopTimeEntity("T_F2", 2, "S_B", sec(8, 25), sec(8, 25)),

                StopTimeEntity("T_DIR", 1, "S_A", sec(8, 2), sec(8, 2)),
                StopTimeEntity("T_DIR", 2, "S_B", directArrivalSec, directArrivalSec)
            )
            return TransitGraphBuilder.build(
                serviceDateYyyymmdd = 20261212,
                stops = stops,
                routes = routes,
                trips = trips,
                stopTimes = stopTimes,
                transfers = emptyList()
            )
        }

        val engine = RaptorEngine()

        // Кейс А: прямой рейс на 18 минут медленнее пересадочного (08:43 vs 08:25 -> +18 мин <= 20 мин)
        val within20MinResults = engine.searchUpcomingJourneys(
            data = buildSchedule(sec(8, 43)),
            originStopId = "S_A",
            originLat = 52.4000,
            originLon = 16.9000,
            targetStopId = "S_B",
            departureTimeSec = sec(8, 0),
            limit = 5
        )
        val transferWinner = within20MinResults.firstOrNull { it.transferCount > 0 }
        assertNotNull("Пересадочный маршрут должен присутствовать в выдаче", transferWinner)
        val directRoutes = within20MinResults.filter { it.transferCount == 0 && it.transitLegs.size == 1 }
        assertEquals("Прямой рейс должен присутствовать ровно один раз без дублей", 1, directRoutes.size)
        assertEquals("T_DIR", directRoutes.first().transitLegs.first().tripId)
        assertEquals(
            "Прямой рейс должен быть помечен тегом DIRECT (Bezpośrednio)",
            JourneyAlternativeTag.DIRECT,
            directRoutes.first().alternativeTag
        )
        assertEquals(
            "Все карточки в выдаче должны иметь уникальные цепочки рейсов",
            within20MinResults.size,
            within20MinResults.map { GeneralizedCostRanker.tripChainSignature(it) }.distinct().size
        )

        // Кейс Б: прямой рейс на 24 минуты медленнее пересадочного (08:49 vs 08:25 -> +24 мин > 20 мин)
        val over20MinResults = engine.searchUpcomingJourneys(
            data = buildSchedule(sec(8, 49)),
            originStopId = "S_A",
            originLat = 52.4000,
            originLon = 16.9000,
            targetStopId = "S_B",
            departureTimeSec = sec(8, 0),
            limit = 5
        )
        assertTrue(
            "Прямой рейс медленнее > 20 мин не должен принудительно добавляться постобработкой",
            over20MinResults.none { j -> j.transitLegs.size == 1 && j.transitLegs.first().tripId == "T_DIR" }
        )
    }

    /**
     * Сценарий 3: При увеличении пользовательского лимита подхода до 15 мин
     * внутренние пересадки между остановками внутри маршрута остаются строго `<= 400 м`.
     */
    @Test
    fun internalTransfersStayStrictlyUnder400Meters_evenWhenUserAccessWalkLimitIs15Minutes() {
        val stops = listOf(
            StopEntity("START", "S1", "Start", 52.4000, 16.9000, "A", "1"),
            StopEntity("XFER_FROM", "X1", "Hub West", 52.4100, 16.9000, "A", "1"),
            // ~550 м на восток от XFER_FROM (> 400 м — пересадка ЗАПРЕЩЕНА)
            StopEntity("XFER_FAR_550M", "X2", "Hub Far East", 52.4100, 16.9081, "A", "1"),
            // ~320 м на север от XFER_FROM (<= 400 м — пересадка РАЗРЕШЕНА)
            StopEntity("XFER_NEAR_320M", "X3", "Hub Near North", 52.4129, 16.9000, "A", "1"),
            StopEntity("END", "E1", "Meta", 52.4250, 16.9200, "A", "1")
        )
        val farDist = GeoUtils.haversineMeters(52.4100, 16.9000, 52.4100, 16.9081).toInt()
        val nearDist = GeoUtils.haversineMeters(52.4100, 16.9000, 52.4129, 16.9000).toInt()
        assertTrue("Тестовая дальняя пересадка должна быть > 400 м (actual=$farDist)", farDist > 400)
        assertTrue("Тестовая ближняя пересадка должна быть <= 400 м (actual=$nearDist)", nearDist <= 400)

        val routes = listOf(
            RouteEntity("R1", "ztm", "1", "Leg 1", 0, "00AA00", "FFFFFF"),
            RouteEntity("R_FAR", "ztm", "2", "Fast via 550m transfer", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_NEAR", "ztm", "3", "Valid via 320m transfer", 3, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T1", "R1", "WK", "Hub West", 0, "SH1"),
            // Через 550 м пересадку было бы на 5 мин быстрее, но её нельзя использовать
            TripEntity("T_FAR", "R_FAR", "WK", "Meta", 0, "SH2"),
            TripEntity("T_NEAR", "R_NEAR", "WK", "Meta", 0, "SH3")
        )
        val stopTimes = listOf(
            StopTimeEntity("T1", 1, "START", sec(9, 0), sec(9, 0)),
            StopTimeEntity("T1", 2, "XFER_FROM", sec(9, 10), sec(9, 10)),

            StopTimeEntity("T_FAR", 1, "XFER_FAR_550M", sec(9, 20), sec(9, 20)),
            StopTimeEntity("T_FAR", 2, "END", sec(9, 26), sec(9, 26)),

            StopTimeEntity("T_NEAR", 1, "XFER_NEAR_320M", sec(9, 20), sec(9, 20)),
            StopTimeEntity("T_NEAR", 2, "END", sec(9, 31), sec(9, 31))
        )
        // Намеренно добавляем в граф оба пеших ребра: 550 м и 320 м
        val transfers = listOf(
            TransferEntity("XFER_FROM", "XFER_FAR_550M", 2, 480, farDist),
            TransferEntity("XFER_FROM", "XFER_NEAR_320M", 2, 280, nearDist)
        )

        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = transfers
        )

        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "START",
            originLat = 52.4000,
            originLon = 16.9000,
            targetStopId = "END",
            departureTimeSec = sec(8, 55),
            tripSettings = TripSettings(maxAccessWalkMinutes = 15),
            limit = 5
        )

        assertTrue("Маршрут через допустимую пересадку <= 400 м должен быть найден", results.isNotEmpty())
        assertTrue(
            "Пересадка > 400 м (XFER_FAR_550M) не должна использоваться даже при maxAccessWalkMinutes=15",
            results.none { j -> j.transitLegs.any { it.tripId == "T_FAR" } }
        )
        for (journey in results) {
            val internalTransferWalks = journey.legs.filterIndexed { idx, leg ->
                leg is JourneyLeg.WalkLeg && idx > 0 && idx < journey.legs.lastIndex
            }.filterIsInstance<JourneyLeg.WalkLeg>()
            for (walk in internalTransferWalks) {
                assertTrue(
                    "Внутренняя пересадка (${walk.distanceMeters} м) превышает лимит 400 м",
                    walk.distanceMeters <= RoutingConfig.MAX_INTERNAL_TRANSFER_WALK_METERS
                )
            }
        }
    }

    /**
     * Сценарий 4: Единичный учёт финального пешего отрезка в `arrivalTimeSec` и `totalDuration`
     * для адресного маршрута (включая случай, когда `targetName == null`).
     */
    @Test
    fun addressRouteArrivalTimeAndTotalDuration_includeFinalWalkExactlyOnce() {
        val stops = listOf(
            StopEntity("S_ORIG", "O1", "Start Stop", 52.4000, 16.9000, "A", "1"),
            StopEntity("S_LAST", "L1", "Last Stop", 52.4150, 16.9150, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R10", "ztm", "10", "Tram 10", 0, "00AA00", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T10", "R10", "WK", "Last Stop", 0, "SH10")
        )
        val stopTimes = listOf(
            StopTimeEntity("T10", 1, "S_ORIG", sec(11, 10), sec(11, 10)),
            StopTimeEntity("T10", 2, "S_LAST", sec(11, 22), sec(11, 22))
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )

        val engine = RaptorEngine()
        // Адрес старта ~180 м от S_ORIG, адрес финиша ~350 м от S_LAST
        val results = engine.searchUpcomingJourneys(
            data = data,
            originStopId = null,
            originLat = 52.3985,
            originLon = 16.9000,
            targetStopId = null,
            departureTimeSec = sec(11, 0),
            tripSettings = TripSettings(maxAccessWalkMinutes = 10),
            limit = 5,
            originName = "ul. Startowa 1",
            targetLat = 52.4180,
            targetLon = 16.9150,
            targetName = null // проверяем также отсутствие регрессии при null targetName
        )

        assertTrue("Адресный маршрут должен быть найден", results.isNotEmpty())
        val journey = results.first()
        val lastTransit = journey.transitLegs.last()
        val finalWalk = journey.finalWalkLeg
        assertNotNull("Финальный пеший участок до адреса должен присутствовать в legs", finalWalk)
        assertTrue("Длительность финального пешего участка должна быть > 0", finalWalk!!.durationSec > 0)
        assertEquals(
            "Финальный пеший участок должен начинаться ровно в момент прибытия на последнюю остановку",
            lastTransit.endTimeSec,
            finalWalk.startTimeSec
        )
        assertEquals(
            "arrivalTimeSec должен равняться lastTransit.endTimeSec + finalWalk.durationSec без двойного суммирования",
            lastTransit.endTimeSec + finalWalk.durationSec,
            journey.arrivalTimeSec
        )
        assertEquals(journey.arrivalTimeSec, journey.doorArrivalTimeSec)
        assertEquals(
            journey.arrivalTimeSec - journey.departureTimeSec,
            journey.totalDurationSeconds
        )
        assertEquals(
            ((journey.totalDurationSeconds + 30) / 60).coerceAtLeast(1),
            journey.totalDurationMinutes
        )

        // Защита модели от двойного суммирования, даже если arrivalTimeSec был передан завышенным
        val doubleCountedCandidate = journey.copy(arrivalTimeSec = journey.arrivalTimeSec + finalWalk.durationSec)
        assertEquals(
            "doorArrivalTimeSec не должен дважды суммировать финальный пеший участок",
            lastTransit.endTimeSec + finalWalk.durationSec,
            doubleCountedCandidate.doorArrivalTimeSec
        )
    }

    /**
     * Сценарий 5: Инвалидация кэша RAPTOR при смене пешего лимита (`5/10/15 мин`),
     * при смене версии/хэша офлайн-графа GTFS и при обновлении/истечении TTL GTFS-RT.
     */
    @Test
    fun raptorRouteCache_invalidatesOnWalkLimitChange_gtfsVersionChange_andRealtimeExpiry() {
        val cache = RaptorRouteCache(
            maxEntries = 8,
            realtimeTtlMs = 30_000L,
            staticTtlMs = 300_000L
        )
        val stopA = RouteEndpoint.Stop(
            StopGroup("Rondo Rataje", "RR1", listOf("RR1"), listOf("A"), 1, 52.3958, 16.9506)
        )
        val stopB = RouteEndpoint.Address(
            AddressResult(
                id = "termy",
                displayName = "Termy Maltańskie",
                subtitle = "ul. Termalna 1, Poznań",
                latitude = 52.4041,
                longitude = 16.9765
            )
        )
        val request = RouteSearchRequest(
            from = stopA,
            to = stopB,
            plannedTime = PlannedTime(mode = TimeQueryMode.DEPART_AT, timeSec = sec(10, 0))
        )
        val date = LocalDate.of(2026, 12, 12)
        val settings10 = TripSettings(maxAccessWalkMinutes = 10)
        val settings5 = TripSettings(maxAccessWalkMinutes = 5)
        val settings15 = TripSettings(maxAccessWalkMinutes = 15)

        val keyV1Walk10 = RouteCacheKey.from(
            request = request,
            originLat = 52.3958,
            originLon = 16.9506,
            targetDate = date,
            queryTimeSec = sec(10, 0),
            tripSettings = settings10,
            gtfsGraphVersionHash = 1111L
        )
        val keyV1Walk5 = RouteCacheKey.from(
            request = request,
            originLat = 52.3958,
            originLon = 16.9506,
            targetDate = date,
            queryTimeSec = sec(10, 0),
            tripSettings = settings5,
            gtfsGraphVersionHash = 1111L
        )
        val keyV1Walk15 = RouteCacheKey.from(
            request = request,
            originLat = 52.3958,
            originLon = 16.9506,
            targetDate = date,
            queryTimeSec = sec(10, 0),
            tripSettings = settings15,
            gtfsGraphVersionHash = 1111L
        )
        val keyV2Walk10 = RouteCacheKey.from(
            request = request,
            originLat = 52.3958,
            originLon = 16.9506,
            targetDate = date,
            queryTimeSec = sec(10, 0),
            tripSettings = settings10,
            gtfsGraphVersionHash = 2222L
        )

        assertNotEquals(keyV1Walk10, keyV1Walk5)
        assertNotEquals(keyV1Walk10, keyV1Walk15)
        assertNotEquals(keyV1Walk10, keyV2Walk10)

        val dummyPayload = CachedRouteResults(
            request = request,
            tripSettings = settings10,
            journeys = emptyList(),
            searchDurationMs = 4L,
            referenceNowSec = sec(10, 0),
            loadedDayOffset = 0,
            maxDayOffset = 2,
            noMoreEarlier = false,
            noMoreLater = false,
            originLat = 52.3958,
            originLon = 16.9506,
            gtfsGraphVersionHash = 1111L,
            cachedAtEpochMs = 1_000_000L,
            realtimeFeedTimestampMs = 500_000L,
            containsRealtimeData = true
        )

        cache.put(
            key = keyV1Walk10,
            results = dummyPayload,
            nowEpochMs = 1_000_000L,
            realtimeFeedTimestampMs = 500_000L,
            containsRealtimeData = true
        )

        // 1. Попадание в кэш при тех же параметрах и свежем RT
        assertNotNull(
            cache.get(
                key = keyV1Walk10,
                nowEpochMs = 1_015_000L,
                currentRealtimeTimestampMs = 500_000L,
                isLiveQuery = true
            )
        )

        // 2. Промах при смене пешего лимита 10 -> 5 и 10 -> 15
        assertNull(
            cache.get(
                key = keyV1Walk5,
                nowEpochMs = 1_015_000L,
                currentRealtimeTimestampMs = 500_000L,
                isLiveQuery = true
            )
        )
        assertNull(
            cache.get(
                key = keyV1Walk15,
                nowEpochMs = 1_015_000L,
                currentRealtimeTimestampMs = 500_000L,
                isLiveQuery = true
            )
        )

        // 3. Инвалидация при приходе нового пакета GTFS-RT (новый timestamp)
        assertNull(
            "Новый пакет GTFS-RT должен сбрасывать кэшированный RT-прогноз",
            cache.get(
                key = keyV1Walk10,
                nowEpochMs = 1_016_000L,
                currentRealtimeTimestampMs = 515_000L,
                isLiveQuery = true
            )
        )

        // 4. Инвалидация по истечении RT TTL (> 30 сек)
        cache.put(
            key = keyV1Walk10,
            results = dummyPayload,
            nowEpochMs = 1_000_000L,
            realtimeFeedTimestampMs = 500_000L,
            containsRealtimeData = true
        )
        assertNull(
            "GTFS-RT прогноз не должен застревать в кэше дольше TTL (30 сек)",
            cache.get(
                key = keyV1Walk10,
                nowEpochMs = 1_031_000L,
                currentRealtimeTimestampMs = 500_000L,
                isLiveQuery = true
            )
        )

        // 5. Полная инвалидация при обновлении версии/хэша GTFS-графа
        cache.put(
            key = keyV1Walk10,
            results = dummyPayload.copy(containsRealtimeData = false),
            nowEpochMs = 2_000_000L,
            realtimeFeedTimestampMs = 0L,
            containsRealtimeData = false
        )
        assertEquals(1, cache.size)
        assertNull(
            "Смена версии GTFS-графа должна полностью инвалидировать кэш",
            cache.get(
                key = keyV2Walk10,
                nowEpochMs = 2_005_000L,
                currentRealtimeTimestampMs = 0L,
                isLiveQuery = false
            )
        )
        assertEquals(0, cache.size)
    }

    /**
     * Сценарий 6: Бенчмарк времени расчёта на полноразмерном графе Познани
     * (2500 остановок, 300 паттернов, 15 000 рейсов) с включённым 15-мин пешим подходом,
     * адресным выходом и постобработкой прямых рейсов: должен укладываться в `< 30 мс`.
     */
    @Test
    fun poznanScaleRangeRaptor_with15MinWalkAndDirectPostProcess_runsUnder30Ms() {
        val numStops = 2500
        val numPatterns = 300
        val stopsPerPattern = 18
        val tripsPerPattern = 50
        val numTrips = numPatterns * tripsPerPattern
        val baseDay = 20000
        val rng = Random(20261212L)

        val stops = ArrayList<StopEntity>(numStops)
        for (i in 0 until numStops) {
            val lat = 52.35 + rng.nextDouble() * 0.12
            val lon = 16.84 + rng.nextDouble() * 0.16
            stops.add(StopEntity("ST_$i", "C$i", "Stop $i", lat, lon, "A", "${(i % 4) + 1}"))
        }
        // Реальные координаты Rondo Rataje -> Termy Maltańskie
        stops[0] = StopEntity("ST_ORIG_NEAR", "O1", "Rondo Rataje", 52.3960, 16.9508, "A", "1")
        stops[1] = StopEntity("ST_ORIG_DIRECT", "O2", "Rondo Rataje Dworzec", 52.4002, 16.9530, "A", "2")
        stops[2] = StopEntity("ST_HUB", "H1", "Rondo Śródka", 52.4080, 16.9560, "A", "1")
        stops[3] = StopEntity("ST_DEST", "D1", "Termy Maltańskie", 52.4039, 16.9760, "A", "1")

        val patternStopLists = ArrayList<IntArray>(numPatterns)
        for (p in 0 until numPatterns) {
            val arr = IntArray(stopsPerPattern)
            when (p) {
                0 -> {
                    // Пересадочный этап 1: ST_ORIG_NEAR -> ST_HUB
                    arr[0] = 0
                    for (pos in 1 until stopsPerPattern - 1) arr[pos] = 10 + pos
                    arr[stopsPerPattern - 1] = 2
                }
                1 -> {
                    // Пересадочный этап 2: ST_HUB -> ST_DEST
                    arr[0] = 2
                    for (pos in 1 until stopsPerPattern - 1) arr[pos] = 40 + pos
                    arr[stopsPerPattern - 1] = 3
                }
                2 -> {
                    // Прямой маршрут: ST_ORIG_DIRECT -> ST_DEST
                    arr[0] = 1
                    for (pos in 1 until stopsPerPattern - 1) arr[pos] = 70 + pos
                    arr[stopsPerPattern - 1] = 3
                }
                else -> {
                    val base = (p * 41) % (numStops - stopsPerPattern * 2)
                    for (pos in 0 until stopsPerPattern) {
                        arr[pos] = 4 + ((base + pos * 2) % (numStops - 4))
                    }
                }
            }
            patternStopLists.add(arr)
        }

        val stopPatterns = Array(numStops) { ArrayList<Int>() }
        for (p in 0 until numPatterns) {
            val ps = patternStopLists[p]
            for (pos in ps.indices) {
                stopPatterns[ps[pos]].add((p shl 12) or pos)
            }
        }

        val out = ByteArrayOutputStream(1_600_000)
        out.write(ByteArray(64))

        fun writeInt(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun writeLong(v: Long) {
            writeInt(v.toInt())
            writeInt((v ushr 32).toInt())
        }
        fun pad8() {
            while (out.size() % 8 != 0) out.write(0)
        }

        val offStops = out.size()
        var spOffset = 0
        for (s in 0 until numStops) {
            writeInt(spOffset)
            spOffset += stopPatterns[s].size
        }
        writeInt(spOffset)
        for (s in 0 until numStops) {
            for (packed in stopPatterns[s]) writeInt(packed)
        }
        for (s in 0 until numStops) writeInt(s shl 16)
        pad8()

        val offPatterns = out.size()
        var pStopOff = 0
        for (p in 0 until numPatterns) {
            writeInt(pStopOff)
            pStopOff += stopsPerPattern
        }
        writeInt(pStopOff)
        for (p in 0 until numPatterns) {
            for (s in patternStopLists[p]) writeInt(s)
        }
        for (p in 0..numPatterns) writeInt(p * tripsPerPattern)
        for (p in 0 until numPatterns) writeInt(p)
        pad8()

        val offTrips = out.size()
        for (t in 0 until numTrips) writeLong(1L)
        for (p in 0 until numPatterns) {
            for (k in 0 until tripsPerPattern) {
                writeInt(sec(5, 30) + k * 900 + (p % 5) * 60)
            }
        }
        var stOff = 0
        for (t in 0..numTrips) {
            writeInt(stOff)
            stOff += stopsPerPattern
        }
        for (p in 0 until numPatterns) {
            for (k in 0 until tripsPerPattern) writeInt(p)
        }
        pad8()

        val offStopTimes = out.size()
        for (t in 0 until numTrips) {
            for (pos in 0 until stopsPerPattern) {
                val delta = pos * 60
                writeInt((delta shl 16) or delta)
            }
        }
        pad8()

        val offTransfers = out.size()
        for (s in 0..numStops) writeInt(0)
        pad8()

        val offRtLookup = out.size()
        val rtPairs = ArrayList<Pair<Long, Int>>(numTrips)
        for (t in 0 until numTrips) {
            rtPairs.add(RaptorBinaryStore.fnv1a64("TRIP_$t") to t)
        }
        rtPairs.sortBy { it.first }
        for ((h, _) in rtPairs) writeLong(h)
        for ((_, idx) in rtPairs) writeInt(idx)
        pad8()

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

        val binFile = tmpDir.newFile("poznan_stage1_bench.bin")
        binFile.writeBytes(bytes)

        val routesUi = List(numPatterns) { p ->
            RouteUiRow(p, "L${p + 1}", "${p + 1}", "Line ${p + 1}", if (p < 2) 0 else 3, "0066CC", "FFFFFF", "ZTM", "Termy", "SH_$p")
        }
        val uiCache = UiMetaCache(stops, routesUi)

        RaptorBinaryStore.open(binFile, verifyCrc = true, todayEpochDay = baseDay.toLong()).use { store ->
            val schedule = MmapRaptorSchedule(store, dayOffset = 0, uiCache = uiCache, serviceDateYyyymmdd = 20261212)
            assertNotEquals(0L, schedule.graphVersionHash)
            val engine = RaptorEngine()
            val settings = TripSettings(maxAccessWalkMinutes = 15)
            val depSec = sec(10, 0)

            // Warmup JIT
            repeat(15) {
                val res = engine.searchUpcomingJourneys(
                    data = schedule,
                    originStopId = null,
                    originLat = 52.3958,
                    originLon = 16.9506,
                    targetStopId = null,
                    departureTimeSec = depSec,
                    tripSettings = settings,
                    limit = 5,
                    originName = "Rondo Rataje",
                    targetLat = 52.4041,
                    targetLon = 16.9765,
                    targetName = "Termy Maltańskie"
                )
                assertTrue(res.isNotEmpty())
            }

            val totalMsList = ArrayList<Double>(30)
            repeat(30) {
                val t0 = System.nanoTime()
                val res = engine.searchUpcomingJourneys(
                    data = schedule,
                    originStopId = null,
                    originLat = 52.3958,
                    originLon = 16.9506,
                    targetStopId = null,
                    departureTimeSec = depSec,
                    tripSettings = settings,
                    limit = 5,
                    originName = "Rondo Rataje",
                    targetLat = 52.4041,
                    targetLon = 16.9765,
                    targetName = "Termy Maltańskie"
                )
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                assertTrue(res.isNotEmpty())
                totalMsList.add(elapsedMs)
            }

            totalMsList.sort()
            val medianMs = totalMsList[totalMsList.size / 2]
            val p95Ms = totalMsList[(totalMsList.size * 95) / 100]
            println(
                "BENCHMARK Stage1 2500s/300p/15000t (15min walk + direct post-process): " +
                    "median=${"%.3f".format(medianMs)} ms, p95=${"%.3f".format(p95Ms)} ms"
            )
            assertTrue(
                "Ожидается медианное время расчёта < 30 мс, получено ${"%.3f".format(medianMs)} ms",
                medianMs < 30.0
            )
            assertTrue(
                "Ожидается p95 время расчёта < 30 мс, получено ${"%.3f".format(p95Ms)} ms",
                p95Ms < 30.0
            )
        }
    }

    /**
     * Регрессионный сценарий 7: Встречная платформа той же остановочной группы через дорогу
     * (например, 435 м при лимите 5 мин ≈ 417 м, когда ближняя платформа в 390 м уже прошла лимит)
     * не должна отбрасываться — дневной рейс в нужном направлении обязан находиться сегодня.
     */
    @Test
    fun findNearbyAccesses_preservesOppositeDirectionSiblingPlatformAcrossStreet() {
        val stops = listOf(
            StopEntity("UP", "UP1", "Uniwersytet Przyrodniczy", 52.4265, 16.9000, "A", "1"),
            // Ближняя платформа "Fabianowo" (~385 м от целевого адреса, но туда нет рейса от UP)
            StopEntity("FAB_IN", "FAB1", "Fabianowo", 52.3625, 16.8600, "A", "1"),
            // Встречная платформа той же группы "Fabianowo" (~440 м — чуть за границей 5 мин = 417 м)
            StopEntity("FAB_OUT", "FAB2", "Fabianowo", 52.3630, 16.8600, "A", "2")
        )
        val routes = listOf(RouteEntity("R702", "ztm", "702", "Komorniki", 3, "0066CC", "FFFFFF"))
        val trips = listOf(TripEntity("T702_1740", "R702", "WK", "Komorniki", 0, "SH_702"))
        val stopTimes = listOf(
            StopTimeEntity("T702_1740", 1, "UP", sec(17, 40), sec(17, 40)),
            StopTimeEntity("T702_1740", 2, "FAB_OUT", sec(18, 12), sec(18, 12))
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "UP",
            originLat = 52.4265,
            originLon = 16.9000,
            targetStopId = null,
            departureTimeSec = sec(17, 36),
            tripSettings = TripSettings(maxAccessWalkMinutes = 5),
            limit = 5,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3590, // ~389 м до FAB_IN и ~445 м до FAB_OUT
            targetLon = 16.8600,
            targetName = "Fabianowska 144C"
        )
        assertTrue(
            "Дневной рейс на встречную платформу той же группы обязан находиться при лимите 5 мин",
            results.isNotEmpty()
        )
        assertEquals("702", results.first().transitLegs.first().routeShortName)
        assertEquals(sec(17, 40), results.first().transitDepartureTimeSec)
    }

    /**
     * Регрессионный сценарий 8 (кейс «Fabianowska 144C» в субботу в 17:36):
     * если рядом с пригородным адресом (< 400 м) есть неактивная остановка без субботних рейсов,
     * а активная магистральная остановка находится в ~1.4 км, `allowExtendedAccessWalkFallback = true`
     * находит сегодняшний дневной рейс в 17:45 вместо преждевременного перехода на завтра 00:00.
     */
    @Test
    fun suburbanAddressWithInactiveCloserStop_extendedFallbackFindsTodayDaytimeRoute() {
        val stops = listOf(
            StopEntity("UP", "UP1", "Uniwersytet Przyrodniczy", 52.4265, 16.9000, "A", "1"),
            // Неактивная остановка в 220 м от адреса (блокировала бы outOfRadiusFallback в узком радиусе)
            StopEntity("LOCAL_IDLE", "LI1", "Fabianowska n/ż", 52.3610, 16.8600, "A", "1"),
            // Активная остановка магистрального автобуса в ~1350 м от адреса
            StopEntity("GLOG_ACTIVE", "GA1", "Głogowska/Fabianowo", 52.3712, 16.8600, "A", "1")
        )
        val routes = listOf(RouteEntity("R703", "ztm", "703", "Konarzewo", 3, "0066CC", "FFFFFF"))
        val trips = listOf(TripEntity("T703_1745", "R703", "WK", "Konarzewo", 0, "SH_703"))
        val stopTimes = listOf(
            StopTimeEntity("T703_1745", 1, "UP", sec(17, 45), sec(17, 45)),
            StopTimeEntity("T703_1745", 2, "GLOG_ACTIVE", sec(18, 18), sec(18, 18))
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val engine = RaptorEngine()
        val strict5MinResults = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "UP",
            originLat = 52.4265,
            originLon = 16.9000,
            targetStopId = null,
            departureTimeSec = sec(17, 36),
            tripSettings = TripSettings(maxAccessWalkMinutes = 5),
            limit = 5,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3590,
            targetLon = 16.8600,
            targetName = "Fabianowska 144C"
        )
        assertTrue("В жёстком лимите 5 мин остановка в 1.35 км не попадает в выборку", strict5MinResults.isEmpty())

        val sparseAutoExpandedResults = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "UP",
            originLat = 52.4265,
            originLon = 16.9000,
            targetStopId = null,
            departureTimeSec = sec(17, 36),
            tripSettings = TripSettings(maxAccessWalkMinutes = 10),
            limit = 5,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3590,
            targetLon = 16.8600,
            targetName = "Fabianowska 144C"
        )
        assertTrue(
            "Симметричное авторасширение редкого финиша (egress) при лимите >= 10 мин обязано находить 703 в 1.35 км",
            sparseAutoExpandedResults.isNotEmpty()
        )
        assertEquals("703", sparseAutoExpandedResults.first().transitLegs.first().routeShortName)
        assertEquals(sec(17, 45), sparseAutoExpandedResults.first().transitDepartureTimeSec)

        val fallbackTodayResults = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "UP",
            originLat = 52.4265,
            originLon = 16.9000,
            targetStopId = null,
            departureTimeSec = sec(17, 36),
            tripSettings = TripSettings(maxAccessWalkMinutes = 5),
            limit = 5,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3590,
            targetLon = 16.8600,
            targetName = "Fabianowska 144C",
            allowExtendedAccessWalkFallback = true
        )
        assertTrue(
            "Расширенный дневной fallback на сегодняшнем графе обязан находить рейс в 17:45 вместо прыжка на завтра",
            fallbackTodayResults.isNotEmpty()
        )
        assertEquals("703", fallbackTodayResults.first().transitLegs.first().routeShortName)
        assertEquals(sec(17, 45), fallbackTodayResults.first().transitDepartureTimeSec)
    }

    /**
     * Регрессионный сценарий 9: Если Этап 1 Range-RAPTOR (`useRangeBestPruning = true`, где не включается
     * ослабление `CONVENIENT`/`BEST_MAX_TRANSFER_WAIT`) вернул 0 маршрутов, Этап 2 обязан начинать поиск
     * с `departureTimeSec` (17:36), а не перепрыгивать через `rangeWindowEnd` (+3.5 ч в 21:07).
     */
    @Test
    fun stage1EmptyUnderConvenientTransferWalk_stage2RecoversDaytimeDepartureAtQueryTime() {
        val stops = listOf(
            StopEntity("UP", "UP1", "Uniwersytet Przyrodniczy", 52.4265, 16.9000, "A", "1"),
            StopEntity("HUB_A", "HA1", "Ogrody A", 52.4100, 16.8900, "A", "1"),
            // Пересадка ~280 м: превышает CONVENIENT (220 м), но укладывается в relaxed (<= 400 м)
            StopEntity("HUB_B", "HB1", "Ogrody B", 52.4075, 16.8900, "A", "1"),
            StopEntity("DST", "DS1", "Fabianowo", 52.3650, 16.8600, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R182", "ztm", "182", "Górczyn", 3, "0066CC", "FFFFFF"),
            RouteEntity("R702", "ztm", "702", "Komorniki", 3, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T182_1740", "R182", "WK", "Górczyn", 0, "SH_182"),
            TripEntity("T702_1800", "R702", "WK", "Komorniki", 0, "SH_702")
        )
        val stopTimes = listOf(
            StopTimeEntity("T182_1740", 1, "UP", sec(17, 40), sec(17, 40)),
            StopTimeEntity("T182_1740", 2, "HUB_A", sec(17, 50), sec(17, 50)),
            StopTimeEntity("T702_1800", 1, "HUB_B", sec(18, 0), sec(18, 0)),
            StopTimeEntity("T702_1800", 2, "DST", sec(18, 25), sec(18, 25))
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = listOf(
                TransferEntity("HUB_A", "HUB_B", 2, 240, 280)
            )
        )
        val engine = RaptorEngine()
        val results = engine.searchUpcomingJourneys(
            data = data,
            originStopId = "UP",
            originLat = 52.4265,
            originLon = 16.9000,
            targetStopId = "DST",
            departureTimeSec = sec(17, 36),
            tripSettings = TripSettings(routePreference = RoutePreference.CONVENIENT),
            limit = 5,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3650,
            targetLon = 16.8600,
            targetName = "Fabianowo"
        )
        assertTrue(
            "Этап 2 обязан найти дневной рейс в 17:40 после пустого Этапа 1 в режиме CONVENIENT",
            results.isNotEmpty()
        )
        assertEquals(sec(17, 40), results.first().transitDepartureTimeSec)
    }

    /**
     * Регрессионный сценарий 10: Пригородная связка `Komorniki/Centrum -> Skórzewo/Kościół` в `09:08`.
     * - У старта `Komorniki/Centrum` (0 мин пешком) ходит объездная связка `703 + 182 + 729` (09:31 -> 10:50, 79 мин)
     *   и ещё 40 ближних остановок линии 703 (проверяет, что `MAX_ACCESS_PREFILTER_STOPS = 36` и `MAX_ACCESS_STOP_GROUPS`
     *   не отсекают остановку с уникальной линией `716`).
     * - В ~9 минутах пешком (~520 м по прямой) находится остановка линии `716` (09:20, 10:00, 10:35, 11:10, 11:46),
     *   стыкующаяся с `727` до `Skórzewo/Kościół` (~43 мин итого).
     * - Алгоритм обязан:
     *   1) найти и поставить на 1-е место связку `716 + 727` (`09:20 -> 09:54`, ~43 мин);
     *   2) вернуть последующие рейсы `10:00`, `10:35`, `11:10` без 4-часовой дыры до `13:29`.
     */
    @Test
    fun komornikiCentrumToSkorzewoKosciol_finds716Plus727FirstAndKeepsMorningDeparturesWithout4HourGap() {
        val originLat = 52.3375
        val originLon = 16.8140
        // ~520 м по прямой (~9 мин пешком с учётом 1.25x и 1.15 м/с) — в пределах дефолтного лимита 10 мин
        val stop716Lat = 52.34218
        val stop716Lon = 16.8140

        val stops = mutableListOf(
            StopEntity("KOM_CENTRUM", "KC1", "Komorniki/Centrum", originLat, originLon, "B", "1"),
            StopEntity("KOM_716", "K716", "Komorniki/Polna", stop716Lat, stop716Lon, "B", "1"),
            StopEntity("PLEW_HUB", "PL1", "Plewiska/Szkolna", 52.3680, 16.8050, "B", "1"),
            StopEntity("GORCZYN", "GR1", "Górczyn PKM", 52.3760, 16.8850, "A", "1"),
            StopEntity("OGRODY", "OG1", "Ogrody", 52.4110, 16.8850, "A", "1"),
            StopEntity("SKORZEWO", "SK1", "Skórzewo/Kościół", 52.3920, 16.7880, "B", "1")
        )
        // Добавляем 40 более близких остановочных групп (50..440 м) с линией 703,
        // чтобы KOM_716 оказался за пределами среза первых 36 остановок и 20 групп.
        for (i in 1..40) {
            val dLat = 0.00045 + i * 0.00008
            val dLon = (i % 5 - 2) * 0.00015
            stops.add(
                StopEntity(
                    stopId = "KOM_NEAR_$i",
                    stopCode = "KN$i",
                    stopName = "Komorniki/Boczna $i",
                    stopLat = originLat + dLat,
                    stopLon = originLon + dLon,
                    zoneId = "B",
                    platformCode = "1"
                )
            )
        }

        val routes = listOf(
            RouteEntity("R_703", "ztm", "703", "Komorniki - Górczyn", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_182", "ztm", "182", "Górczyn - Ogrody", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_729", "ztm", "729", "Ogrody - Skórzewo", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_716", "ztm", "716", "Komorniki - Plewiska", 3, "0066CC", "FFFFFF"),
            RouteEntity("R_727", "ztm", "727", "Plewiska - Skórzewo", 3, "0066CC", "FFFFFF")
        )

        val trips = mutableListOf<TripEntity>()
        val stopTimes = mutableListOf<StopTimeEntity>()

        // Объездная связка 703 + 182 + 729 (09:31 -> 10:50 = 79 мин, и 13:29 -> 14:48 = 79 мин)
        for ((tag, depMin) in listOf("0931" to (9 * 60 + 31), "1329" to (13 * 60 + 29))) {
            val t703 = "T703_$tag"
            val t182 = "T182_$tag"
            val t729 = "T729_$tag"
            trips.add(TripEntity(t703, "R_703", "WK", "Górczyn PKM", 0, "SH_703"))
            trips.add(TripEntity(t182, "R_182", "WK", "Ogrody", 0, "SH_182"))
            trips.add(TripEntity(t729, "R_729", "WK", "Skórzewo/Kościół", 0, "SH_729"))

            stopTimes.add(StopTimeEntity(t703, 1, "KOM_CENTRUM", depMin * 60, depMin * 60))
            // Чтобы ближние остановки тоже имели линию 703
            if (tag == "0931") {
                for (i in 1..40) {
                    val dummyTrip = "T703_DUMMY_$i"
                    trips.add(TripEntity(dummyTrip, "R_703", "WK", "Górczyn PKM", 0, "SH_703"))
                    stopTimes.add(StopTimeEntity(dummyTrip, 1, "KOM_NEAR_$i", (depMin + 1) * 60, (depMin + 1) * 60))
                    stopTimes.add(StopTimeEntity(dummyTrip, 2, "GORCZYN", (depMin + 24) * 60, (depMin + 24) * 60))
                }
            }
            stopTimes.add(StopTimeEntity(t703, 2, "GORCZYN", (depMin + 23) * 60, (depMin + 23) * 60))

            stopTimes.add(StopTimeEntity(t182, 1, "GORCZYN", (depMin + 28) * 60, (depMin + 28) * 60))
            stopTimes.add(StopTimeEntity(t182, 2, "OGRODY", (depMin + 51) * 60, (depMin + 51) * 60))

            stopTimes.add(StopTimeEntity(t729, 1, "OGRODY", (depMin + 56) * 60, (depMin + 56) * 60))
            stopTimes.add(StopTimeEntity(t729, 2, "SKORZEWO", (depMin + 79) * 60, (depMin + 79) * 60))
        }

        // Оптимальная пригородная связка 716 + 727: 09:20, 10:00, 10:35, 11:10, 11:46 (~43 мин от старта с 9 мин пешком)
        val suburbanWaveMinutes = listOf(
            9 * 60 + 20,
            10 * 60 + 0,
            10 * 60 + 35,
            11 * 60 + 10,
            11 * 60 + 46
        )
        for ((idx, depMin) in suburbanWaveMinutes.withIndex()) {
            val t716 = "T716_$idx"
            val t727 = "T727_$idx"
            trips.add(TripEntity(t716, "R_716", "WK", "Plewiska/Szkolna", 0, "SH_716"))
            trips.add(TripEntity(t727, "R_727", "WK", "Skórzewo/Kościół", 0, "SH_727"))

            stopTimes.add(StopTimeEntity(t716, 1, "KOM_716", depMin * 60, depMin * 60))
            stopTimes.add(StopTimeEntity(t716, 2, "PLEW_HUB", (depMin + 14) * 60, (depMin + 14) * 60))

            stopTimes.add(StopTimeEntity(t727, 1, "PLEW_HUB", (depMin + 18) * 60, (depMin + 18) * 60))
            stopTimes.add(StopTimeEntity(t727, 2, "SKORZEWO", (depMin + 34) * 60, (depMin + 34) * 60))
        }

        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val engine = RaptorEngine()

        // Проверяем оба сценария старта: по координатам/адресу (`originStopId = null`) и по остановке (`originStopId = "KOM_CENTRUM"`)
        for (originId in listOf(null, "KOM_CENTRUM")) {
            val results = engine.searchUpcomingJourneys(
                data = data,
                originStopId = originId,
                originLat = originLat,
                originLon = originLon,
                targetStopId = "SKORZEWO",
                departureTimeSec = sec(9, 8),
                tripSettings = TripSettings(),
                limit = 8,
                originName = "Komorniki/Centrum",
                targetLat = 52.3920,
                targetLon = 16.7880,
                targetName = "Skórzewo/Kościół"
            )

            assertTrue(
                "originStopId=$originId: ожидается непустая выдача маршрутов",
                results.isNotEmpty()
            )
            val first = results.first()
            val firstLines = first.transitLegs.map { it.routeShortName }
            assertEquals(
                "originStopId=$originId: на 1-м месте обязана быть связка 716 + 727 (вместо объезда 703+182+729)",
                listOf("716", "727"),
                firstLines
            )
            assertEquals(
                "originStopId=$originId: первый рейс 716 должен отправляться в 09:20",
                sec(9, 20),
                first.transitDepartureTimeSec
            )
            assertEquals(
                "originStopId=$originId: прибытие в Skórzewo/Kościół должно быть в 09:54",
                sec(9, 54),
                first.arrivalTimeSec
            )
            assertTrue(
                "originStopId=$originId: общая длительность 716+727 должна быть ~43 мин (<= 46 мин), actual=${first.totalDurationSeconds / 60} мин",
                first.totalDurationSeconds <= 46 * 60
            )

            val deps716 = results
                .filter { it.transitLegs.map { leg -> leg.routeShortName } == listOf("716", "727") }
                .map { it.transitDepartureTimeSec }
                .toSet()
            assertTrue(
                "originStopId=$originId: рейс 716+727 в 10:00 обязан попасть в выдачу (found=$deps716)",
                sec(10, 0) in deps716
            )
            assertTrue(
                "originStopId=$originId: рейс 716+727 в 10:35 обязан попасть в выдачу (found=$deps716)",
                sec(10, 35) in deps716
            )
            assertTrue(
                "originStopId=$originId: рейс 716+727 в 11:10 обязан попасть в выдачу (found=$deps716)",
                sec(11, 10) in deps716
            )
        }
    }

    @Test
    fun fastFirstPass_capturesImmediateDepartureAfterLookbackTrip() {
        // Регрессия Szymanowskiego -> Słowiańska: в окне now - 120s есть уже ушедший трамвай 12 (12:00:30),
        // а трамвай 14 отправляется прямо сейчас (12:02:15). Pass 1 (fastFirstPass = true) обязан
        // немедленно вернуть 14-й трамвай, а не перепрыгивать сразу на +15 минут.
        val stops = listOf(
            StopEntity("SZYM", "SZY1", "Szymanowskiego", 52.4590, 16.9150, "A", "1"),
            StopEntity("SLOW", "SLO1", "Słowiańska", 52.4260, 16.9180, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R12", "ztm", "12", "Starołęka", 0, "0066CC", "FFFFFF"),
            RouteEntity("R14", "ztm", "14", "Górczyn", 0, "0066CC", "FFFFFF"),
            RouteEntity("R15", "ztm", "15", "Budziszyńska", 0, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T12_1200", "R12", "WK", "Starołęka", 0, "SH_12"),
            TripEntity("T14_1202", "R14", "WK", "Górczyn", 0, "SH_14"),
            TripEntity("T15_1205", "R15", "WK", "Budziszyńska", 0, "SH_15")
        )
        val stopTimes = listOf(
            StopTimeEntity("T12_1200", 1, "SZYM", sec(12, 0) + 30, sec(12, 0) + 30),
            StopTimeEntity("T12_1200", 2, "SLOW", sec(12, 8) + 30, sec(12, 8) + 30),
            StopTimeEntity("T14_1202", 1, "SZYM", sec(12, 2) + 15, sec(12, 2) + 15),
            StopTimeEntity("T14_1202", 2, "SLOW", sec(12, 10) + 15, sec(12, 10) + 15),
            StopTimeEntity("T15_1205", 1, "SZYM", sec(12, 5), sec(12, 5)),
            StopTimeEntity("T15_1205", 2, "SLOW", sec(12, 13), sec(12, 13))
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261214,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val nowSec = sec(12, 2)
        val queryStartSec = nowSec - pl.poznan.pyrtransit.config.RoutingConfig.NOW_MODE_LOOKBACK_SEC
        val pass1 = RaptorEngine().searchUpcomingJourneys(
            data = data,
            originStopId = "SZYM",
            originLat = 52.4590,
            originLon = 16.9150,
            targetStopId = "SLOW",
            departureTimeSec = queryStartSec,
            tripSettings = TripSettings(),
            limit = 4,
            originName = "Szymanowskiego",
            targetName = "Słowiańska",
            fastFirstPass = true
        )
        val lines = pass1.mapNotNull { it.transitLegs.firstOrNull()?.routeShortName }.toSet()
        assertTrue("Pass 1 обязан захватить трамвай 14, отъезжающий прямо сейчас (lines=$lines)", "14" in lines)
    }

    @Test
    fun sparseEgressAutoExpansionFindsFasterFartherLineAlongsideRareNearbyBus() {
        // Регрессия Uniwersytet Przyrodniczy -> Fabianowska 144C:
        // рядом с адресом ходит только редкий 704 (1 рейс/час в 18:20), а в ~1.35 км (~16 мин пешком)
        // есть более ранний 703 (прибытие 18:10 с пешим выходом -> раньше 704 в 18:55).
        val stops = listOf(
            StopEntity("UP", "UP1", "Uniwersytet Przyrodniczy", 52.4265, 16.9000, "A", "1"),
            StopEntity("FAB_NEAR", "FN1", "Fabianowska", 52.3610, 16.8600, "A", "1"),
            StopEntity("GLOG_FAR", "GF1", "Głogowska/Fabianowo", 52.3712, 16.8600, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R704", "ztm", "704", "Komorniki", 3, "0066CC", "FFFFFF"),
            RouteEntity("R703", "ztm", "703", "Konarzewo", 3, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T704_1820", "R704", "WK", "Komorniki", 0, "SH_704"),
            TripEntity("T703_1740", "R703", "WK", "Konarzewo", 0, "SH_703")
        )
        val stopTimes = listOf(
            StopTimeEntity("T704_1820", 1, "UP", sec(18, 20), sec(18, 20)),
            StopTimeEntity("T704_1820", 2, "FAB_NEAR", sec(18, 52), sec(18, 52)),
            StopTimeEntity("T703_1740", 1, "UP", sec(17, 40), sec(17, 40)),
            StopTimeEntity("T703_1740", 2, "GLOG_FAR", sec(18, 5), sec(18, 5))
        )
        val data = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261214,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )
        val results = RaptorEngine().searchUpcomingJourneys(
            data = data,
            originStopId = "UP",
            originLat = 52.4265,
            originLon = 16.9000,
            targetStopId = null,
            departureTimeSec = sec(17, 36),
            tripSettings = TripSettings(maxAccessWalkMinutes = 10),
            limit = 6,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3590,
            targetLon = 16.8600,
            targetName = "Fabianowska 144C"
        )
        val lines = results.mapNotNull { it.transitLegs.firstOrNull()?.routeShortName }.toSet()
        assertTrue("Должен находиться 703 с длинным пешим выходом в редкой зоне (lines=$lines)", "703" in lines)
        assertTrue("Должен сохраняться и ближний 704 (lines=$lines)", "704" in lines)
    }

    @Test
    fun displayedDelayMinutes_matchesClockRoundingForEarlyAndLateDepartures() {
        // 13:41:00 -> 13:39:10 (-110s): на часах 13:41 -> 13:39, разница должна быть -2, а не -1
        assertEquals(
            -2,
            pl.poznan.pyrtransit.ui.components.TimeFormatUtils.displayedDelayMinutes(
                scheduledSec = sec(13, 41),
                predictedSec = sec(13, 41) - 110
            )
        )
        // 13:41:00 -> 13:40:00 (-60s): разница -1
        assertEquals(
            -1,
            pl.poznan.pyrtransit.ui.components.TimeFormatUtils.displayedDelayMinutes(
                scheduledSec = sec(13, 41),
                predictedSec = sec(13, 41) - 60
            )
        )
        // 13:41:00 -> 13:43:10 (+130s): разница +2
        assertEquals(
            2,
            pl.poznan.pyrtransit.ui.components.TimeFormatUtils.displayedDelayMinutes(
                scheduledSec = sec(13, 41),
                predictedSec = sec(13, 41) + 130
            )
        )
    }
}
