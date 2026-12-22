package pl.poznan.pyrtransit.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RouteSearchCounterTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun concurrentSearchesPersistAcrossReopen() = runBlocking {
        val file = folder.root.resolve("searches.preferences_pb")
        suspend fun withStore(block: suspend (RouteSearchCounter) -> Unit) {
            val job = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
                block(RouteSearchCounter(store))
            } finally {
                job.cancelAndJoin()
            }
        }
        withStore { counter ->
            assertEquals(0L, counter.count.first())
            coroutineScope { repeat(40) { launch(Dispatchers.Default) { counter.increment() } } }
            assertEquals(40L, counter.count.first())
        }
        withStore { counter -> assertEquals(40L, counter.count.first()) }
    }
}
