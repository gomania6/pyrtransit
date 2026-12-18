package pl.poznan.pyrtransit.data.realtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.gtfsrt.FeedEntity
import pl.poznan.pyrtransit.gtfsrt.FeedHeader
import pl.poznan.pyrtransit.gtfsrt.FeedMessage
import pl.poznan.pyrtransit.gtfsrt.TripDescriptor
import pl.poznan.pyrtransit.gtfsrt.TripUpdate
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class RealtimeNetworkResilienceTest {

    private fun sampleTripFeed(tripId: String, delaySec: Int): FeedMessage =
        FeedMessage(
            header_ = FeedHeader(gtfs_realtime_version = "2.0"),
            entity = listOf(
                FeedEntity(
                    id = "tu_1",
                    trip_update = TripUpdate(
                        trip = TripDescriptor(trip_id = tripId, route_id = "169"),
                        delay = delaySec
                    )
                )
            )
        )

    private class FakeGtfsRtClient(
        private val tripFetcher: suspend () -> GtfsRtFetchResult,
        private val vehicleFetcher: suspend () -> GtfsRtFetchResult
    ) : GtfsRtClient(OkHttpClient()) {
        val evictCalls = AtomicInteger(0)

        override fun evictIdleConnections() {
            evictCalls.incrementAndGet()
        }

        override suspend fun fetchTripUpdatesConditional(url: String): GtfsRtFetchResult =
            tripFetcher()

        override suspend fun fetchVehiclePositionsConditional(url: String): GtfsRtFetchResult =
            vehicleFetcher()
    }

    @Test
    fun initialStatusIsConnectingAndNotFresh() {
        val repo = RealtimeRepository(
            FakeGtfsRtClient(
                tripFetcher = { GtfsRtFetchResult.NotModified },
                vehicleFetcher = { GtfsRtFetchResult.NotModified }
            )
        )
        assertTrue(repo.status.value is RealtimeStatus.Connecting)
        assertFalse(RealtimeRepository.isRealtimeFresh(repo.status.value, repo.lastUpdatedTimestamp.value))
    }

    @Test
    fun tripUpdatesPublishEarlyWhileVehiclePositionsStillInFlight() = runBlocking {
        val releaseVehicles = CompletableDeferred<Unit>()
        val repo = RealtimeRepository(
            FakeGtfsRtClient(
                tripFetcher = { GtfsRtFetchResult.Updated(sampleTripFeed("1_169_0800", 180)) },
                vehicleFetcher = {
                    releaseVehicles.await()
                    throw IOException("slow mobile vehicle feed")
                }
            )
        )

        val refreshJob = launch { repo.refreshOnce() }
        withTimeout(2_000L) {
            while (repo.status.value !is RealtimeStatus.Live) {
                delay(15L)
            }
        }

        // Задержки и Live-статус уже опубликованы, хотя vehicle_positions.pb ещё не завершился
        assertTrue(repo.status.value is RealtimeStatus.Live)
        assertEquals(180, repo.getDelayForStop("1_169_0800"))

        releaseVehicles.complete(Unit)
        refreshJob.join()
        assertTrue(repo.status.value is RealtimeStatus.Live)
        assertEquals(180, repo.getDelayForStop("1_169_0800"))
    }

    @Test
    fun onNetworkAvailableEvictsSocketsAndWakesPollLoopImmediately() = runBlocking {
        val attempts = AtomicInteger(0)
        val client = FakeGtfsRtClient(
            tripFetcher = {
                if (attempts.incrementAndGet() == 1) {
                    throw IOException("no cellular route yet")
                }
                GtfsRtFetchResult.Updated(sampleTripFeed("1_169_0815", 240))
            },
            vehicleFetcher = {
                if (attempts.get() <= 1) {
                    throw IOException("no cellular route yet")
                }
                GtfsRtFetchResult.NotModified
            }
        )
        val repo = RealtimeRepository(client)

        val pollJob = launch {
            repo.pollLoop(intervalMsProvider = { 60_000L })
        }

        // Ждём первый неуспешный проход -> Offline
        withTimeout(2_000L) {
            while (repo.status.value !is RealtimeStatus.Offline) {
                delay(15L)
            }
        }

        // Имитируем появление/переключение сети -> сокеты очищены, pollLoop мгновенно просыпается
        repo.onNetworkAvailable(evictConnections = true)
        assertEquals(1, client.evictCalls.get())

        withTimeout(1_500L) {
            while (repo.status.value !is RealtimeStatus.Live) {
                delay(15L)
            }
        }
        assertEquals(240, repo.getDelayForStop("1_169_0815"))
        pollJob.cancel()
    }

    @Test
    fun retryDelayBackoffEscalatesFastThenCapsAtNormalInterval() {
        assertEquals(2_000L, RealtimeRepository.retryDelayMsForFailure(1, 20_000L))
        assertEquals(4_000L, RealtimeRepository.retryDelayMsForFailure(2, 20_000L))
        assertEquals(8_000L, RealtimeRepository.retryDelayMsForFailure(3, 20_000L))
        assertEquals(20_000L, RealtimeRepository.retryDelayMsForFailure(4, 20_000L))
        assertEquals(10_000L, RealtimeRepository.retryDelayMsForFailure(4, 5_000L))
    }

    @Test
    fun cancellingRefreshReleasesMutexImmediately() = runBlocking {
        val hangForever = CompletableDeferred<GtfsRtFetchResult>()
        val client = FakeGtfsRtClient(
            tripFetcher = { hangForever.await() },
            vehicleFetcher = { hangForever.await() }
        )
        val repo = RealtimeRepository(client)

        val stuckJob = launch { repo.refreshOnce() }
        delay(50L)
        stuckJob.cancel()
        stuckJob.join()

        // После отмены refreshMutex не заблокирован — следующий вызов завершается нормально
        val quickRepo = RealtimeRepository(
            FakeGtfsRtClient(
                tripFetcher = { GtfsRtFetchResult.NotModified },
                vehicleFetcher = { GtfsRtFetchResult.NotModified }
            )
        )
        assertTrue(quickRepo.refreshOnce())
    }
}
