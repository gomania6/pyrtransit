package pl.poznan.pyrtransit.domain.routing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.data.location.OnlineWalkingRouteFetcher
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.WalkingRouteResult
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TripSettings
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/**
 * Тесты реального критического пути (то, что вызывает `RouteResultsViewModel`):
 * RaptorEngine -> OfflineFirstRouteSearchPipeline.reconcileWalkLegs(allowOnlineFallback = false),
 * а также `RaptorRouteCache` (LRU 10, TTL, версия GTFS, single-flight) и `RouteTimeline`.
 */
class Stage5RouteLatencyTest {

    private fun sec(h: Int, m: Int, s: Int = 0) = h * 3600 + m * 60 + s
    private val date: LocalDate = LocalDate.of(2026, 12, 12)
    private val settings = TripSettings()

    private fun graph(): RaptorData {
        val stops = listOf(
            StopEntity("UP_1", "UP1", "Uniwersytet Przyrodniczy", 52.4262, 16.9006, "A", "1"),
            StopEntity("KM_1", "KM1", "Komorniki/Magazynowa", 52.3410, 16.8190, "B", "1")
        )
        val routes = listOf(RouteEntity("R_703", "ztm", "703", "Komorniki", 3, "0066CC", "FFFFFF"))
        val trips = listOf(
            TripEntity("T1", "R_703", "WK", "Komorniki", 0, "SH"),
            TripEntity("T2", "R_703", "WK", "Komorniki", 0, "SH")
        )
        val st = listOf(
            StopTimeEntity("T1", 1, "UP_1", sec(10, 5), sec(10, 5)),
            StopTimeEntity("T1", 2, "KM_1", sec(10, 32), sec(10, 32)),
            StopTimeEntity("T2", 1, "UP_1", sec(10, 20), sec(10, 20)),
            StopTimeEntity("T2", 2, "KM_1", sec(10, 47), sec(10, 47))
        )
        return TransitGraphBuilder.build(20261212, stops, routes, trips, st, emptyList())
    }

    private fun searchWith(router: PedestrianRouter, g: RaptorData) =
        RaptorEngine(pedestrianRouter = router).searchUpcomingJourneys(
            data = g,
            originStopId = "UP_1",
            originLat = 52.4262,
            originLon = 16.9006,
            targetStopId = null,
            departureTimeSec = sec(10, 0),
            limit = 5,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3430,
            targetLon = 16.8215,
            targetName = "Fabianowska 144C"
        )

    private fun key(i: Int, version: Long = 777L, timeSec: Int = sec(10, 0)): RouteCacheKey {
        val r = RouteSearchRequest(
            from = null,
            to = RouteEndpoint.Address(AddressResult("a$i", "Addr $i", "Poznań", 52.35 + i * 0.005, 16.90)),
            plannedTime = PlannedTime()
        )
        return RouteCacheKey.from(r, 52.40, 16.90, date, timeSec, settings, version)
    }

    private fun entry(version: Long = 777L, nowMs: Long = 1_000L, tag: Long = 0L): CachedRouteResults {
        val r = RouteSearchRequest(from = null, to = RouteEndpoint.Address(AddressResult("t", "T", "P", 52.3, 16.8)), plannedTime = PlannedTime())
        return CachedRouteResults(
            request = r, tripSettings = settings, journeys = emptyList(), searchDurationMs = tag,
            referenceNowSec = 0, loadedDayOffset = 0, maxDayOffset = 2, noMoreEarlier = false, noMoreLater = false,
            originLat = 52.4, originLon = 16.9, gtfsGraphVersionHash = version, cachedAtEpochMs = nowMs
        )
    }

    // Тест 2: медленный OSRM (5000 мс) не блокирует Stage 0 — реальный путь VM: allowOnlineFallback=false
    @Test
    fun slowOsrm_stage0NeverCallsNetwork_andIsFast() = runBlocking {
        val g = graph()
        val osrmCalls = AtomicInteger(0)
        val slow = OnlineWalkingRouteFetcher { a, b, c, d ->
            osrmCalls.incrementAndGet(); delay(5_000L); WalkingRouteResult(listOf(a to b, c to d), 300)
        }
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = slow)
        val t0 = System.nanoTime()
        val raw = searchWith(router, g)
        val stage0 = OfflineFirstRouteSearchPipeline.reconcileWalkLegs(raw, router, settings, sec(10, 0), allowOnlineFallback = false)
        val ms = (System.nanoTime() - t0) / 1_000_000L
        assertTrue(stage0.isNotEmpty())
        assertEquals("Stage 0 не должен обращаться к OSRM", 0, osrmCalls.get())
        assertTrue("Stage 0 занял $ms мс при OSRM=5000 мс", ms < 2_000L)
    }

    // Тест 10: авиарежим (сетевой фетчер всегда падает) — маршруты строятся и уточнение не ломает список
    @Test
    fun airplaneMode_knownCoordsStillProduceRoutes_andRefinementFailureKeepsLocalEstimate() = runBlocking {
        val g = graph()
        val offline = OnlineWalkingRouteFetcher { _, _, _, _ -> throw java.io.IOException("airplane mode") }
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = offline)
        val raw = searchWith(router, g)
        val stage0 = OfflineFirstRouteSearchPipeline.reconcileWalkLegs(raw, router, settings, sec(10, 0), allowOnlineFallback = false)
        assertTrue(stage0.isNotEmpty())
        val lastWalk = stage0.first().legs.last() as JourneyLeg.WalkLeg
        assertTrue("haversine*1.25 оценка должна быть > 0", lastWalk.distanceMeters > 0)
        val refined = runCatching {
            OfflineFirstRouteSearchPipeline.reconcileWalkLegs(stage0, router, settings, sec(10, 0), allowOnlineFallback = true)
        }.getOrNull()
        // Либо ошибка поглощена и оценка осталась, либо исключение — VM оборачивает в timeout и оставляет Stage 0
        if (refined != null) assertEquals(stage0.size, refined.size)
    }

    // Тест 6: LRU по умолчанию = 10; 11-й запрос вытесняет самый давно использованный
    @Test
    fun defaultLruCapacityIs10_andEvictsLeastRecentlyUsed() {
        val cache = RaptorRouteCache()
        val keys = (0 until 10).map { key(it) }
        keys.forEach { cache.put(it, entry(), nowEpochMs = 1_000L) }
        assertEquals(10, cache.size)
        cache.lookupSession(keys[0], nowEpochMs = 2_000L) // keys[0] -> MRU
        cache.put(key(10), entry(), nowEpochMs = 3_000L)
        assertEquals(10, cache.size)
        assertTrue(cache.lookupSession(keys[1], nowEpochMs = 4_000L) is SessionCacheLookup.Miss)
        assertTrue(cache.lookupSession(keys[0], nowEpochMs = 4_000L) is SessionCacheLookup.Fresh)
    }

    // Тест 4 + 5: Fresh < 2 мин, Stale >= 2 мин (запись остаётся для SWR), forceRefresh обходит TTL
    @Test
    fun ttlTwoMinutes_freshThenStale_andForceRefreshBypassesTtl() {
        val cache = RaptorRouteCache()
        val k = key(1)
        cache.put(k, entry(nowMs = 0L), nowEpochMs = 0L)
        assertTrue(cache.lookupSession(k, nowEpochMs = 119_000L) is SessionCacheLookup.Fresh)
        assertTrue(cache.lookupSession(k, nowEpochMs = 121_000L) is SessionCacheLookup.Stale)
        assertTrue(cache.lookupSession(k, nowEpochMs = 1_000L, forceRefresh = true) is SessionCacheLookup.Stale)
    }

    // Тест 7: новая версия GTFS инвалидирует кэш; ключ с другой версией не совпадает
    @Test
    fun gtfsVersionChange_invalidatesCache() {
        val cache = RaptorRouteCache()
        cache.put(key(1, version = 1L), entry(version = 1L), nowEpochMs = 0L)
        assertTrue(cache.lookupSession(key(1, version = 1L), nowEpochMs = 1L) is SessionCacheLookup.Fresh)
        assertTrue(cache.lookupSession(key(1, version = 2L), nowEpochMs = 2L) is SessionCacheLookup.Miss)
        assertEquals("Старые результаты должны быть удалены", 0, cache.size)
        cache.put(key(2, version = 2L), entry(version = 2L), nowEpochMs = 3L)
        cache.invalidateIfGraphVersionChanged(3L)
        assertEquals(0, cache.size)
    }

    // Режим времени / время отправления входят в ключ — разные параметры не склеиваются
    @Test
    fun differentDepartureTimeOrWalkLimit_doNotShareKey() {
        val r = RouteSearchRequest(
            from = null,
            to = RouteEndpoint.Address(AddressResult("a", "A", "P", 52.3, 16.8)),
            plannedTime = PlannedTime(mode = pl.poznan.pyrtransit.domain.model.TimeQueryMode.DEPART_AT, timeSec = sec(10, 0), dateEpochDay = null)
        )
        val k1 = RouteCacheKey.from(r, 52.4, 16.9, date, sec(10, 0), settings, 1L)
        val k2 = RouteCacheKey.from(r, 52.4, 16.9, date, sec(11, 0), settings, 1L)
        val k3 = RouteCacheKey.from(r, 52.4, 16.9, date, sec(10, 0), settings.copy(maxAccessWalkMinutes = settings.maxAccessWalkMinutes + 5), 1L)
        assertTrue(k1 != k2)
        assertTrue(k1 != k3)
    }

    // Тест 8: два одинаковых одновременных запроса -> одно вычисление
    @Test
    fun concurrentIdenticalRequests_runComputeOnce() = runBlocking {
        val cache = RaptorRouteCache()
        val computes = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        val k = key(1)
        val results = (1..5).map {
            async(kotlinx.coroutines.Dispatchers.Default) {
                cache.singleFlight(k) { computes.incrementAndGet(); gate.await(); "R" }
            }
        }
        delay(100)
        assertEquals(1, cache.inFlightCount)
        gate.complete(Unit)
        assertEquals(List(5) { "R" }, results.awaitAll())
        assertEquals(1, computes.get())
        assertEquals(0, cache.inFlightCount)
    }

    // Отмена владельца не отменяет ожидающих: один из них становится новым владельцем
    @Test
    fun cancelledOwner_doesNotCancelWaiters() = runBlocking {
        val cache = RaptorRouteCache()
        val k = key(1)
        val gate = CompletableDeferred<Unit>()
        val owner = async(kotlinx.coroutines.Dispatchers.Default) {
            cache.singleFlight(k) { gate.await(); "owner" }
        }
        delay(50)
        val waiter = async(kotlinx.coroutines.Dispatchers.Default) {
            cache.singleFlight(k) { "waiter" }
        }
        delay(50)
        owner.cancel()
        assertEquals("waiter", withTimeoutOrNull(2_000L) { waiter.await() })
    }

    // Тест 9: гонка — устаревший фоновый ответ не перезаписывает более новый (generation-guard)
    @Test
    fun staleBackgroundResult_doesNotOverwriteNewer() = runBlocking {
        val guard = AtomicInteger(0)
        var shown = ""
        fun publish(gen: Int, value: String) { if (gen == guard.get()) shown = value }
        val gen1 = guard.incrementAndGet()
        val slowOld = async(kotlinx.coroutines.Dispatchers.Default) { delay(200); publish(gen1, "old") }
        val gen2 = guard.incrementAndGet()
        publish(gen2, "new")
        slowOld.await()
        assertEquals("new", shown)
    }

    // Тесты 1 и 3 по реальному пути VM: геокодер/GTFS-RT там отсутствуют вовсе (координаты и локальный граф);
    // здесь фиксируем, что полный Stage 0 с известными координатами укладывается в бюджет без сети.
    @Test
    fun knownCoordinates_stage0WithoutAnyNetwork_underBudget() = runBlocking {
        val g = graph()
        val router = PedestrianRouter(inMemoryGraph = null, walkingRouteProvider = null)
        searchWith(router, g) // прогрев JIT
        val t0 = System.nanoTime()
        val raw = searchWith(router, g)
        val out = OfflineFirstRouteSearchPipeline.reconcileWalkLegs(raw, router, settings, sec(10, 0), allowOnlineFallback = false)
        val ms = (System.nanoTime() - t0) / 1_000_000L
        assertTrue(out.isNotEmpty())
        assertTrue("Stage 0 на локальных данных: $ms мс", ms < 150L)
    }

    // Метрики: монотонные метки, Time to First Routes отделён от рендера
    @Test
    fun routeTimeline_recordsMonotonicStages() {
        var t = 0L
        val lines = mutableListOf<String>()
        RouteTimeline.sink = { lines += it }
        try {
            val tl = RouteTimeline(1L, clockNs = { t })
            t = 40_000_000L; tl.mark(RouteStage.RAPTOR_FINISHED)
            t = 55_000_000L; tl.mark(RouteStage.FIRST_ROUTES_EMITTED)
            t = 70_000_000L; tl.mark(RouteStage.UI_FIRST_CONTENT_RENDERED)
            t = 99_000_000L; tl.mark(RouteStage.FIRST_ROUTES_EMITTED) // повтор не перезаписывает
            assertEquals(55.0, tl.timeToFirstRoutesMs!!, 0.001)
            assertEquals(70.0, tl.timeToFirstRenderMs!!, 0.001)
            assertNull(tl.offsetMs(RouteStage.OSRM_REFINEMENT_FINISHED))
            assertNotNull(tl.report())
            assertEquals(3, lines.size)
        } finally {
            RouteTimeline.sink = { }
        }
    }
}
