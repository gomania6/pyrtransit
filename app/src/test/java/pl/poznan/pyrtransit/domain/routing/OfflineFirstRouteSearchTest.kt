package pl.poznan.pyrtransit.domain.routing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.OnlineWalkingRouteFetcher
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.WalkingRouteResult
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.domain.model.TripSettings
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/**
 * Тесты Offline-First конвейера поиска маршрутов и сессионного In-Memory LRU-кэша:
 * 1. Задержка OSRM / геокодера / GTFS-RT на 5000 мс не задерживает первичный emit маршрутов (< 150 мс).
 * 2. Фоновое уточнение OSRM плавно обновляет пеший участок без очистки списка и без спиннера.
 * 3. Сессионный LRU-кэш: повторный запрос в пределах 2-минутного TTL (даже через границу минуты)
 *    отдаётся мгновенно без пересчёта RAPTOR, а по истечении TTL запускается Stale-While-Revalidate
 *    без очистки текущего списка; обновление версии GTFS очищает кэш.
 * 4. Округление координат до ~15 м и вытеснение LRU при превышении лимита записей.
 * 5. Жёсткий таймаут геокодера 1500 мс для адресов без координат.
 */
class OfflineFirstRouteSearchTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    /**
     * Синтетический граф: Uniwersytet Przyrodniczy -> Komorniki/Magazynowa -> пешком до Fabianowska 144C.
     */
    private fun buildPoznanSampleGraph(): RaptorData {
        val stops = listOf(
            StopEntity("UP_1", "UP1", "Uniwersytet Przyrodniczy", 52.4262, 16.9006, "A", "1"),
            StopEntity("KM_1", "KM1", "Komorniki/Magazynowa", 52.3410, 16.8190, "B", "1")
        )
        val routes = listOf(
            RouteEntity("R_703", "ztm", "703", "Komorniki", 3, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            TripEntity("T_703_1", "R_703", "WK", "Komorniki", 0, "SH_703"),
            TripEntity("T_703_2", "R_703", "WK", "Komorniki", 0, "SH_703")
        )
        val stopTimes = listOf(
            StopTimeEntity("T_703_1", 1, "UP_1", sec(10, 5), sec(10, 5)),
            StopTimeEntity("T_703_1", 2, "KM_1", sec(10, 32), sec(10, 32)),
            StopTimeEntity("T_703_2", 1, "UP_1", sec(10, 20), sec(10, 20)),
            StopTimeEntity("T_703_2", 2, "KM_1", sec(10, 47), sec(10, 47))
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

    private fun buildSampleRequest(): RouteSearchRequest = RouteSearchRequest(
        from = RouteEndpoint.Stop(
            StopGroup(
                displayName = "Uniwersytet Przyrodniczy",
                primaryStopId = "UP_1",
                stopIds = listOf("UP_1"),
                zones = listOf("A"),
                platformCount = 1,
                latitude = 52.4262,
                longitude = 16.9006
            )
        ),
        to = RouteEndpoint.Address(
            AddressResult(
                id = "home_fabianowska",
                displayName = "ul. Fabianowska 144C, Komorniki",
                subtitle = "Komorniki",
                latitude = 52.3430,
                longitude = 16.8215
            )
        ),
        plannedTime = PlannedTime(mode = TimeQueryMode.DEPART_AT, timeSec = null, dateEpochDay = null)
    )

    @Test
    fun nonBlockingPipeline_slowOsrmAndGeocoder5000ms_doesNotDelayPrimaryRouteEmit() = runBlocking {
        val graph = buildPoznanSampleGraph()
        val request = buildSampleRequest()
        val cache = RaptorRouteCache(maxEntries = 10)
        val geocoderCalls = AtomicInteger(0)
        val osrmCalls = AtomicInteger(0)
        val rtCalls = AtomicInteger(0)

        // Имитируем экстремально медленный OSRM (5000 мс)
        val slowOsrm = OnlineWalkingRouteFetcher { fromLat, fromLon, toLat, toLon ->
            osrmCalls.incrementAndGet()
            delay(5_000L)
            WalkingRouteResult(
                points = listOf(fromLat to fromLon, toLat to toLon),
                distanceMeters = 310
            )
        }
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = slowOsrm)
        val engine = RaptorEngine(pedestrianRouter = router)
        val pipeline = OfflineFirstRouteSearchPipeline(
            routeCache = cache,
            pedestrianRouter = router,
            osrmTimeoutMs = 300L, // короткий таймаут для быстрого завершения теста после проверки Stage 0
            geocoderTimeoutMs = AddressSearchProvider.ONLINE_GEOCODER_TIMEOUT_MS
        )

        val startWallMs = System.nanoTime()
        val firstEmission = pipeline.execute(
            request = request,
            originLat = 52.4262,
            originLon = 16.9006,
            targetDate = LocalDate.of(2026, 12, 12),
            queryTimeSec = sec(10, 0),
            referenceNowSec = sec(10, 0),
            tripSettings = TripSettings(),
            gtfsGraphVersionHash = graph.graphVersionHash,
            geocodeMissingCoords = {
                geocoderCalls.incrementAndGet()
                delay(5_000L)
                52.3430 to 16.8215
            },
            triggerRealtimeRefreshAsync = {
                rtCalls.incrementAndGet()
                delay(5_000L)
            },
            computeStage0Journeys = { oLat, oLon, tLat, tLon ->
                engine.searchUpcomingJourneys(
                    data = graph,
                    originStopId = "UP_1",
                    originLat = oLat,
                    originLon = oLon,
                    targetStopId = null,
                    departureTimeSec = sec(10, 0),
                    limit = 5,
                    originName = "Uniwersytet Przyrodniczy",
                    targetLat = tLat,
                    targetLon = tLon,
                    targetName = "ul. Fabianowska 144C, Komorniki"
                )
            }
        ).first()
        val firstEmitWallMs = (System.nanoTime() - startWallMs) / 1_000_000L

        assertEquals(RouteEmissionStage.OFFLINE_STAGE0, firstEmission.stage)
        assertFalse(firstEmission.isRevalidating)
        assertTrue("Маршруты должны быть найдены на Этапе 0", firstEmission.journeys.isNotEmpty())
        assertTrue(
            "Первичный emit не должен ждать 5000 мс OSRM/геокодер/RT (< 150 мс), фактически ${firstEmitWallMs} мс",
            firstEmitWallMs < 150L
        )
        assertEquals(
            "При передаче известных координат сетевой геокодер вообще не должен вызываться",
            0,
            geocoderCalls.get()
        )
        val finalWalk = firstEmission.journeys.first().legs.last() as JourneyLeg.WalkLeg
        assertTrue("Локальный пеший подход haversine*1.25 должен быть рассчитан", finalWalk.distanceMeters > 200)
    }

    @Test
    fun nonBlockingPipeline_fastOsrmRefinesWalkInBackground_withoutClearingList() = runBlocking {
        val graph = buildPoznanSampleGraph()
        val request = buildSampleRequest()
        val cache = RaptorRouteCache(maxEntries = 10)

        val fastOsrm = OnlineWalkingRouteFetcher { fromLat, fromLon, toLat, toLon ->
            delay(40L)
            WalkingRouteResult(
                points = listOf(fromLat to fromLon, 52.3420 to 16.8202, toLat to toLon),
                distanceMeters = 410
            )
        }
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = fastOsrm)
        val engine = RaptorEngine(pedestrianRouter = router)
        val pipeline = OfflineFirstRouteSearchPipeline(
            routeCache = cache,
            pedestrianRouter = router,
            osrmTimeoutMs = 2_000L
        )

        val emissions = pipeline.execute(
            request = request,
            originLat = 52.4262,
            originLon = 16.9006,
            targetDate = LocalDate.of(2026, 12, 12),
            queryTimeSec = sec(10, 0),
            referenceNowSec = sec(10, 0),
            tripSettings = TripSettings(),
            gtfsGraphVersionHash = graph.graphVersionHash,
            computeStage0Journeys = { oLat, oLon, tLat, tLon ->
                engine.searchUpcomingJourneys(
                    data = graph,
                    originStopId = "UP_1",
                    originLat = oLat,
                    originLon = oLon,
                    targetStopId = null,
                    departureTimeSec = sec(10, 0),
                    limit = 5,
                    originName = "Uniwersytet Przyrodniczy",
                    targetLat = tLat,
                    targetLon = tLon,
                    targetName = "ul. Fabianowska 144C, Komorniki"
                )
            }
        ).toList()

        assertEquals(2, emissions.size)
        assertEquals(RouteEmissionStage.OFFLINE_STAGE0, emissions[0].stage)
        assertEquals(RouteEmissionStage.OSRM_REFINED, emissions[1].stage)
        assertTrue("Список никогда не очищается при уточнении OSRM", emissions.all { it.journeys.isNotEmpty() })

        val stage0Walk = emissions[0].journeys.first().legs.last() as JourneyLeg.WalkLeg
        val refinedWalk = emissions[1].journeys.first().legs.last() as JourneyLeg.WalkLeg
        assertNotEquals(stage0Walk.distanceMeters, refinedWalk.distanceMeters)
        assertEquals(410, refinedWalk.distanceMeters)
        assertEquals(3, refinedWalk.polyline.size)
    }

    @Test
    fun sessionLruCache_hitWithinTtlSkipsRecalc_andExpiryTriggersSwrWithoutClearingList() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val graph = buildPoznanSampleGraph()
        val request = buildSampleRequest()
        val cache = RaptorRouteCache(
            maxEntries = 10,
            sessionFreshTtlMs = 120_000L // 2 минуты
        )
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = null)
        val engine = RaptorEngine(pedestrianRouter = router)

        var fakeNowMs = 1_000_000L
        val computeCount = AtomicInteger(0)

        val pipeline = OfflineFirstRouteSearchPipeline(
            routeCache = cache,
            pedestrianRouter = router,
            clockEpochMs = { fakeNowMs },
            computeDispatcher = testDispatcher
        )

        suspend fun runQuery(querySec: Int, versionHash: Long = graph.graphVersionHash): List<RouteSearchEmission> =
            pipeline.execute(
                request = request,
                originLat = 52.4262,
                originLon = 16.9006,
                targetDate = LocalDate.of(2026, 12, 12),
                queryTimeSec = querySec,
                referenceNowSec = querySec,
                tripSettings = TripSettings(),
                gtfsGraphVersionHash = versionHash,
                computeStage0Journeys = { oLat, oLon, tLat, tLon ->
                    computeCount.incrementAndGet()
                    engine.searchUpcomingJourneys(
                        data = graph,
                        originStopId = "UP_1",
                        originLat = oLat,
                        originLon = oLon,
                        targetStopId = null,
                        departureTimeSec = querySec,
                        limit = 5,
                        originName = "Uniwersytet Przyrodniczy",
                        targetLat = tLat,
                        targetLon = tLon,
                        targetName = "ul. Fabianowska 144C, Komorniki"
                    )
                }
            ).toList()

        // 1. Первый поиск (T = 0 с): Cache Miss -> запускается RAPTOR
        val firstRun = runQuery(querySec = sec(10, 0))
        assertEquals(1, firstRun.size)
        assertEquals(RouteEmissionStage.OFFLINE_STAGE0, firstRun[0].stage)
        assertFalse(firstRun[0].fromCache)
        assertEquals(1, computeCount.get())

        // 2. Повторный поиск через 65 секунд (перешли границу минуты, но < 2 мин TTL!):
        //    должен вернуться из памяти мгновенно БЕЗ пересчёта RAPTOR!
        fakeNowMs += 65_000L
        val secondRun = runQuery(querySec = sec(10, 1, 5))
        assertEquals(1, secondRun.size)
        assertEquals(RouteEmissionStage.CACHE_FRESH, secondRun[0].stage)
        assertTrue(secondRun[0].fromCache)
        assertFalse(secondRun[0].isRevalidating)
        assertEquals("Повторный запрос в пределах TTL не должен вызывать RAPTOR", 1, computeCount.get())
        assertEquals(firstRun[0].journeys, secondRun[0].journeys)

        // 3. Повторный поиск через 2.5 минуты (> 2 мин TTL) в режиме «Сейчас»:
        //    сначала мгновенно отдаётся кэш (Stale-While-Revalidate без очистки списка),
        //    а затем фоново приходит обновлённый расчёт!
        fakeNowMs += 90_000L // итого 155 с > 120 с
        val thirdRun = runQuery(querySec = sec(10, 2, 35))
        assertEquals(2, thirdRun.size)
        assertEquals(RouteEmissionStage.CACHE_STALE_REVALIDATING, thirdRun[0].stage)
        assertTrue(thirdRun[0].fromCache)
        assertTrue(thirdRun[0].isRevalidating)
        assertTrue("Кэшированные карточки должны остаться на экране во время ревалидации", thirdRun[0].journeys.isNotEmpty())

        assertEquals(RouteEmissionStage.OFFLINE_STAGE0, thirdRun[1].stage)
        assertFalse(thirdRun[1].fromCache)
        assertFalse(thirdRun[1].isRevalidating)
        assertTrue(thirdRun[1].journeys.isNotEmpty())
        assertEquals("После истечения TTL должен выполниться ровно один фоновый пересчёт", 2, computeCount.get())

        // 4. Обновление бинарной базы GTFS (новый graphVersionHash) должно очистить LRU-кэш
        fakeNowMs += 5_000L
        val afterGtfsUpdate = runQuery(querySec = sec(10, 2, 40), versionHash = graph.graphVersionHash + 999L)
        assertEquals(1, afterGtfsUpdate.size)
        assertEquals(RouteEmissionStage.OFFLINE_STAGE0, afterGtfsUpdate[0].stage)
        assertFalse(afterGtfsUpdate[0].fromCache)
        assertEquals(3, computeCount.get())
    }

    @Test
    fun sessionLruCache_evictsLeastRecentlyUsedAndRoundsCoordsTo15Meters() {
        val date = LocalDate.of(2026, 12, 12)
        val settings = TripSettings()

        // Проверка округления координат ~15 м: 5 м смещения -> тот же ключ; 45 м -> разный ключ
        val reqGps = RouteSearchRequest(
            from = null,
            to = RouteEndpoint.Address(AddressResult("t", "Fabianowska 144C", "Komorniki", 52.3430, 16.8215)),
            plannedTime = PlannedTime()
        )
        val keyBase = RouteCacheKey.from(reqGps, 52.426200, 16.900600, date, sec(10, 0), settings, 777L)
        val keyNear5m = RouteCacheKey.from(reqGps, 52.426220, 16.900615, date, sec(10, 0), settings, 777L)
        val keyFar45m = RouteCacheKey.from(reqGps, 52.426600, 16.900600, date, sec(10, 0), settings, 777L)

        assertEquals("Смещение ~2-5 м должно попадать в тот же ~15 м бакет ключа", keyBase, keyNear5m)
        assertNotEquals("Смещение ~45 м должно формировать новый ключ кэша", keyBase, keyFar45m)

        // Проверка LRU-вытеснения при лимите 10 записей
        val cache = RaptorRouteCache(maxEntries = 10, sessionFreshTtlMs = 120_000L)
        fun makeKey(i: Int): RouteCacheKey {
            val r = RouteSearchRequest(
                from = null,
                to = RouteEndpoint.Address(AddressResult("a$i", "Addr $i", "Poznań", 52.35 + i * 0.005, 16.90)),
                plannedTime = PlannedTime()
            )
            return RouteCacheKey.from(r, 52.40, 16.90, date, sec(10, 0), settings, 777L)
        }
        fun dummyEntry(k: RouteCacheKey) = CachedRouteResults(
            request = reqGps,
            tripSettings = settings,
            journeys = emptyList(),
            searchDurationMs = 5L,
            referenceNowSec = sec(10, 0),
            loadedDayOffset = 0,
            maxDayOffset = 2,
            noMoreEarlier = false,
            noMoreLater = false,
            originLat = 52.40,
            originLon = 16.90,
            gtfsGraphVersionHash = 777L,
            cachedAtEpochMs = 1_000L
        )

        val keys = (0 until 10).map(::makeKey)
        keys.forEach { k -> cache.put(k, dummyEntry(k), nowEpochMs = 1_000L) }
        assertEquals(10, cache.size)

        // Обращаемся к keys[0], делая его самым свежим (MRU), поэтому LRU становится keys[1]
        assertTrue(cache.lookupSession(keys[0], nowEpochMs = 2_000L, isNowMode = true) is SessionCacheLookup.Fresh)

        val key11 = makeKey(10)
        cache.put(key11, dummyEntry(key11), nowEpochMs = 3_000L)
        assertEquals(10, cache.size)
        assertTrue("MRU-ключ keys[0] должен сохраниться в кэше", cache.lookupSession(keys[0], nowEpochMs = 4_000L) is SessionCacheLookup.Fresh)
        assertTrue("LRU-ключ keys[1] должен быть вытеснен", cache.lookupSession(keys[1], nowEpochMs = 4_000L) is SessionCacheLookup.Miss)
        assertTrue("Новый ключ key11 должен быть в кэше", cache.lookupSession(key11, nowEpochMs = 4_000L) is SessionCacheLookup.Fresh)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun missingCoordsGeocoder_enforcesHard1500msTimeout() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val graph = buildPoznanSampleGraph()
        val cache = RaptorRouteCache(maxEntries = 10)
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = null)
        val pipeline = OfflineFirstRouteSearchPipeline(
            routeCache = cache,
            pedestrianRouter = router,
            computeDispatcher = testDispatcher,
            geocoderTimeoutMs = AddressSearchProvider.ONLINE_GEOCODER_TIMEOUT_MS
        )

        assertEquals(1_500L, AddressSearchProvider.ONLINE_GEOCODER_TIMEOUT_MS)

        // Адрес без координат (0.0, 0.0) + зависший геокодер 5000 мс -> должен прерваться ровно по 1500 мс
        val unknownCoordsReq = RouteSearchRequest(
            from = RouteEndpoint.Address(AddressResult("u1", "Unknown Street 99", "Poznań", 0.0, 0.0)),
            to = RouteEndpoint.Address(AddressResult("t1", "Fabianowska 144C", "Komorniki", 52.3430, 16.8215)),
            plannedTime = PlannedTime()
        )
        val startVirtualMs = testScheduler.currentTime
        val emissions = pipeline.execute(
            request = unknownCoordsReq,
            originLat = 0.0,
            originLon = 0.0,
            targetDate = LocalDate.of(2026, 12, 12),
            queryTimeSec = sec(10, 0),
            referenceNowSec = sec(10, 0),
            tripSettings = TripSettings(),
            gtfsGraphVersionHash = graph.graphVersionHash,
            geocodeMissingCoords = {
                delay(5_000L)
                52.4262 to 16.9006
            },
            computeStage0Journeys = { _, _, _, _ -> emptyList() }
        ).toList()
        val elapsedVirtualMs = testScheduler.currentTime - startVirtualMs

        assertEquals(1, emissions.size)
        assertTrue(
            "Таймаут геокодера должен жёстко обрывать запрос не позже 1500 мс (фактически ${elapsedVirtualMs} мс)",
            elapsedVirtualMs <= 1_500L
        )
    }
}
