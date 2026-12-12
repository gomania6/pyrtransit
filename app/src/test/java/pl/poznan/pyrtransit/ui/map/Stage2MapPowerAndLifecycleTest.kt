package pl.poznan.pyrtransit.ui.map

import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.location.UserLocation

/**
 * Этап 2: Оптимизация энергопотребления MapLibre, дедупликация GeoJSON,
 * безопасный VisibleRegion culling (+18% буфер при zoom >= 13.5) и строгий контроль lifecycle.
 */
class Stage2MapPowerAndLifecycleTest {

    private fun vehicle(
        id: String,
        line: String = "12",
        isTram: Boolean = true,
        lat: Double = 52.4064,
        lon: Double = 16.9252,
        bearing: Float? = 90f
    ): EnrichedMapVehicle = EnrichedMapVehicle(
        vehicleId = id,
        lineLabel = line,
        isTram = isTram,
        isNight = false,
        headsign = "Os. Sobieskiego",
        tripId = "T_$id",
        routeId = "R_$line",
        latitude = lat,
        longitude = lon,
        bearing = bearing,
        delaySeconds = 0,
        timestampEpochSec = 1_765_000_000L,
        currentStopId = "S1",
        colorHex = "#34D399"
    )

    @Test
    fun geoJsonDeduplicator_skipsRedundantSetGeoJsonOnIdenticalTick_andUpdatesOnRealChange() {
        val tracker = GeoJsonSourceTracker()
        val initialVehicles = listOf(
            vehicle("v1", "12", isTram = true, lat = 52.40640, lon = 16.92520, bearing = 90f),
            vehicle("v2", "163", isTram = false, lat = 52.41100, lon = 16.93100, bearing = 180f)
        )

        val sig1 = MapGeoJsonDeduplicator.vehiclesSignature(
            vehicles = initialVehicles,
            selectedVehicleId = null,
            isDarkTheme = true,
            filterKey = "ALL|"
        )
        // Первичное создание источника -> требуется обновление
        assertTrue(tracker.needsUpdate(sig1, sourceExists = false))
        tracker.markApplied(sig1)

        // Повторный тик с теми же координатами и микрошумом < 0.3 м и курсом внутри 5° бакета -> НЕ триггерит setGeoJson
        val identicalTickVehicles = listOf(
            vehicle("v1", "12", isTram = true, lat = 52.406402, lon = 16.925201, bearing = 91f),
            vehicle("v2", "163", isTram = false, lat = 52.411001, lon = 16.931002, bearing = 181f)
        )
        val sigSameTick = MapGeoJsonDeduplicator.vehiclesSignature(
            vehicles = identicalTickVehicles,
            selectedVehicleId = null,
            isDarkTheme = true,
            filterKey = "ALL|"
        )
        assertEquals(sig1, sigSameTick)
        assertFalse(
            "Повторный тик с идентичными координатами не должен триггерить source.setGeoJson",
            tracker.needsUpdate(sigSameTick, sourceExists = true)
        )

        // Реальное перемещение борта (> 10 м) -> триггерит обновление
        val movedVehicles = listOf(
            vehicle("v1", "12", isTram = true, lat = 52.40665, lon = 16.92550, bearing = 90f),
            vehicle("v2", "163", isTram = false, lat = 52.41100, lon = 16.93100, bearing = 180f)
        )
        val sigMoved = MapGeoJsonDeduplicator.vehiclesSignature(
            vehicles = movedVehicles,
            selectedVehicleId = null,
            isDarkTheme = true,
            filterKey = "ALL|"
        )
        assertNotEquals(sig1, sigMoved)
        assertTrue(tracker.needsUpdate(sigMoved, sourceExists = true))
        tracker.markApplied(sigMoved)

        // Смена фильтра -> триггерит обновление
        val sigFilterChanged = MapGeoJsonDeduplicator.vehiclesSignature(
            vehicles = movedVehicles,
            selectedVehicleId = null,
            isDarkTheme = true,
            filterKey = "TRAMS|12"
        )
        assertTrue(tracker.needsUpdate(sigFilterChanged, sourceExists = true))
        tracker.markApplied(sigFilterChanged)

        // Выбор борта -> триггерит обновление
        val sigSelected = MapGeoJsonDeduplicator.vehiclesSignature(
            vehicles = movedVehicles,
            selectedVehicleId = "v1",
            isDarkTheme = true,
            filterKey = "TRAMS|12"
        )
        assertTrue(tracker.needsUpdate(sigSelected, sourceExists = true))
        tracker.markApplied(sigSelected)

        // Сброс при перезагрузке стиля -> обязательно перерисует источник
        tracker.reset()
        assertTrue(tracker.needsUpdate(sigSelected, sourceExists = true))

        // Дедупликация пользовательской геопозиции
        val locSig1 = MapGeoJsonDeduplicator.userLocationSignature(UserLocation(52.40640, 16.92520))
        val locSig2 = MapGeoJsonDeduplicator.userLocationSignature(UserLocation(52.406401, 16.925202))
        val locSigMoved = MapGeoJsonDeduplicator.userLocationSignature(UserLocation(52.40710, 16.92610))
        assertEquals(locSig1, locSig2)
        assertNotEquals(locSig1, locSigMoved)
    }

    @Test
    fun visibleRegionCulling_keepsBufferedVehicles_hidesFarOnes_andRestoresWhenCameraReturnsOrZoomsOut() {
        // Экран: центр Познани [52.4000..52.4100] x [16.9100..16.9300], spanLat=0.010, spanLon=0.020
        // +18% буфер: dLat = 0.0018 -> [52.3982..52.4118], dLon = 0.0036 -> [16.9064..16.9336]
        val centerViewport = MapViewportBounds(
            southLat = 52.4000,
            westLon = 16.9100,
            northLat = 52.4100,
            eastLon = 16.9300,
            zoom = 14.5
        )
        val vInside = vehicle("v_in", lat = 52.4050, lon = 16.9200)
        val vInBuffer = vehicle("v_buf", lat = 52.4112, lon = 16.9200) // за краем экрана, но внутри +18% буфера (<= 52.4118)
        val vOutsideFar = vehicle("v_out", lat = 52.4450, lon = 16.9600) // далеко на севере (Piątkowo)
        val vSelectedOutside = vehicle("v_sel_out", lat = 52.3600, lon = 16.8600) // далеко на юге, но выбран пользователем
        val all = listOf(vInside, vInBuffer, vOutsideFar, vSelectedOutside)

        // 1. При zoom = 14.5 (>= 13.5): внутри экрана + внутри +18% буфера + выбранный борт сохраняются, далёкий скрыт
        val culledAtZoom145 = MapViewportCuller.cullVehicles(
            vehicles = all,
            viewport = centerViewport,
            selectedVehicleId = "v_sel_out"
        )
        val ids145 = culledAtZoom145.map { it.vehicleId }.toSet()
        assertTrue("Маркер внутри экрана должен оставаться", "v_in" in ids145)
        assertTrue("Маркер в +18% буфере должен оставаться для плавного сдвига", "v_buf" in ids145)
        assertTrue("Выбранный пользователем борт не должен скрываться", "v_sel_out" in ids145)
        assertFalse("Маркер далеко за пределами буфера должен скрываться", "v_out" in ids145)

        // 2. При сдвиге камеры на север (в область v_out): скрытый ранее v_out гарантированно восстанавливается
        val northViewport = MapViewportBounds(
            southLat = 52.4400,
            westLon = 16.9500,
            northLat = 52.4500,
            eastLon = 16.9700,
            zoom = 14.5
        )
        val culledNorth = MapViewportCuller.cullVehicles(
            vehicles = all,
            viewport = northViewport,
            selectedVehicleId = null
        )
        val idsNorth = culledNorth.map { it.vehicleId }.toSet()
        assertEquals(setOf("v_out"), idsNorth)

        // 3. При возврате камеры в центр: v_in и v_buf снова на месте
        val returnedCenter = MapViewportCuller.cullVehicles(
            vehicles = all,
            viewport = centerViewport,
            selectedVehicleId = null
        ).map { it.vehicleId }.toSet()
        assertEquals(setOf("v_in", "v_buf"), returnedCenter)

        // 4. При отдалении карты (zoom < 13.5): все 4 борта гарантированно восстанавливаются
        val zoomedOut = centerViewport.copy(zoom = 12.8)
        val restoredAll = MapViewportCuller.cullVehicles(
            vehicles = all,
            viewport = zoomedOut,
            selectedVehicleId = null
        )
        assertEquals(all.size, restoredAll.size)
        assertEquals(all.map { it.vehicleId }.toSet(), restoredAll.map { it.vehicleId }.toSet())
    }

    @Test
    fun mapViewLifecycleStateMachine_enforcesExactOrderWithoutDuplicateCallsOrLeaks() {
        val events = mutableListOf<String>()
        val sm = MapViewLifecycleStateMachine(
            onStartAction = { events.add("onStart") },
            onResumeAction = { events.add("onResume") },
            onPauseAction = { events.add("onPause") },
            onStopAction = { events.add("onStop") },
            onDestroyAction = { events.add("onDestroy") }
        )

        // Обычный цикл открытия -> сворачивания -> повторного открытия -> закрытия экрана
        sm.onLifecycleEvent(Lifecycle.Event.ON_START)
        sm.onLifecycleEvent(Lifecycle.Event.ON_RESUME)
        // Повторный ON_RESUME игнорируется
        sm.onLifecycleEvent(Lifecycle.Event.ON_RESUME)
        sm.onLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        sm.onLifecycleEvent(Lifecycle.Event.ON_STOP)
        // Повторный ON_STOP игнорируется
        sm.onLifecycleEvent(Lifecycle.Event.ON_STOP)
        // Возврат на экран (только ON_RESUME должен автоматически поднять onStart + onResume)
        sm.onLifecycleEvent(Lifecycle.Event.ON_RESUME)
        // Dispose без предварительного ON_PAUSE/ON_STOP должен корректно вызвать onPause -> onStop -> onDestroy
        sm.destroy()
        // Повторный destroy и события после destroy полностью игнорируются
        sm.destroy()
        sm.onLifecycleEvent(Lifecycle.Event.ON_START)
        sm.onLifecycleEvent(Lifecycle.Event.ON_RESUME)

        assertEquals(
            listOf(
                "onStart",
                "onResume",
                "onPause",
                "onStop",
                "onStart",
                "onResume",
                "onPause",
                "onStop",
                "onDestroy"
            ),
            events
        )
        assertTrue(sm.isDestroyed)
        assertFalse(sm.isStarted)
        assertFalse(sm.isResumed)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lifecycleGatedSubscriptions_cancelImmediatelyOnPauseStop_andResumeCleanlyOnReturn() = runTest {
        val isScreenActive = MutableStateFlow(true)
        var ticksObserved = 0
        var activeTickerInstances = 0

        val collectorJob = launch {
            isScreenActive.flatMapLatest { active ->
                if (!active) {
                    emptyFlow()
                } else {
                    flow {
                        activeTickerInstances++
                        try {
                            while (coroutineContext.isActive) {
                                emit(Unit)
                                delay(15_000L)
                            }
                        } finally {
                            activeTickerInstances--
                        }
                    }
                }
            }.collect {
                ticksObserved++
            }
        }

        runCurrent()
        assertEquals(1, ticksObserved)
        assertEquals(1, activeTickerInstances)

        // Через 15 секунд при активном экране приходит 2-й тик
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(2, ticksObserved)
        assertEquals(1, activeTickerInstances)

        // Переход в ON_PAUSE / ON_STOP: тикер и подписка немедленно отменяются
        isScreenActive.value = false
        runCurrent()
        assertEquals("При уходе с экрана не должно оставаться активных корутин-тикеров", 0, activeTickerInstances)

        // За 2 минуты в фоне ни одного холостого тика
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(2, ticksObserved)
        assertEquals(0, activeTickerInstances)

        // Возврат на экран: подписка мгновенно возобновляется
        isScreenActive.value = true
        runCurrent()
        assertEquals(3, ticksObserved)
        assertEquals(1, activeTickerInstances)

        collectorJob.cancel()
        runCurrent()
        assertEquals(0, activeTickerInstances)
    }
}
