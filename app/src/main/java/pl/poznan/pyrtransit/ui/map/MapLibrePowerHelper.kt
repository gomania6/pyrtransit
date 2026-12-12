package pl.poznan.pyrtransit.ui.map

import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.renderer.MapRenderer
import pl.poznan.pyrtransit.data.location.UserLocation
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.routing.MapStopCluster
import kotlin.math.roundToInt

/**
 * Иммутабельный прямоугольник видимой области карты (VisibleRegion) с текущим масштабом [zoom].
 * Чистая Kotlin-модель без Android-зависимостей для безопасного использования на фоновых потоках и в JUnit.
 */
data class MapViewportBounds(
    val southLat: Double,
    val westLon: Double,
    val northLat: Double,
    val eastLon: Double,
    val zoom: Double
) {
    /**
     * Расширяет границы видимой области на [paddingFraction] (по умолчанию +18%, диапазон 15–20%)
     * по каждому краю экрана, чтобы при лёгком сдвиге камеры маркеры уже находились в буфере.
     */
    fun expandByPadding(paddingFraction: Double = MapViewportCuller.VIEWPORT_BUFFER_FRACTION): MapViewportBounds {
        val clampedFraction = paddingFraction.coerceIn(0.0, 0.5)
        val latSpan = (northLat - southLat).coerceAtLeast(0.0005)
        val lonSpan = (eastLon - westLon).coerceAtLeast(0.0005)
        val dLat = latSpan * clampedFraction
        val dLon = lonSpan * clampedFraction
        return MapViewportBounds(
            southLat = (southLat - dLat).coerceIn(-90.0, 90.0),
            westLon = (westLon - dLon).coerceIn(-180.0, 180.0),
            northLat = (northLat + dLat).coerceIn(-90.0, 90.0),
            eastLon = (eastLon + dLon).coerceIn(-180.0, 180.0),
            zoom = zoom
        )
    }

    fun contains(lat: Double, lon: Double): Boolean =
        lat in southLat..northLat && lon in westLon..eastLon

    companion object {
        fun fromMapLibre(bounds: LatLngBounds, zoom: Double): MapViewportBounds = MapViewportBounds(
            southLat = bounds.latitudeSouth,
            westLon = bounds.longitudeWest,
            northLat = bounds.latitudeNorth,
            eastLon = bounds.longitudeEast,
            zoom = zoom
        )
    }
}

/**
 * Безопасный viewport culling маркеров транспорта:
 * - при `zoom < 13.5` возвращает все маркеры (отдалённый обзор города);
 * - при `zoom >= 13.5` фильтрует маркеры по `VisibleRegion` с запасом **+18%** по краям экрана;
 * - выбранный пользователем борт [selectedVehicleId] никогда не скрывается.
 */
object MapViewportCuller {
    const val CULLING_MIN_ZOOM: Double = 13.5
    const val VIEWPORT_BUFFER_FRACTION: Double = 0.18
    const val CAMERA_MOVE_DEBOUNCE_MS: Long = 120L

    fun cullVehicles(
        vehicles: List<EnrichedMapVehicle>,
        viewport: MapViewportBounds?,
        selectedVehicleId: String? = null,
        bufferFraction: Double = VIEWPORT_BUFFER_FRACTION
    ): List<EnrichedMapVehicle> {
        if (vehicles.isEmpty() || viewport == null || viewport.zoom < CULLING_MIN_ZOOM) {
            return vehicles
        }
        val buffered = viewport.expandByPadding(bufferFraction)
        val result = ArrayList<EnrichedMapVehicle>(minOf(vehicles.size, 64))
        for (v in vehicles) {
            if (v.vehicleId == selectedVehicleId || buffered.contains(v.latitude, v.longitude)) {
                result.add(v)
            }
        }
        return result
    }
}

/**
 * Вычисляет лёгкие детерминированные 64-битные FNV-1a сигнатуры для дедупликации обновлений `GeoJsonSource`.
 * Позволяет полностью пропускать пересборку `FeatureCollection` и вызов `source.setGeoJson(...)`,
 * если входные данные (координаты, bearing, фильтр, выделение, тема) не изменились.
 */
object MapGeoJsonDeduplicator {
    private const val FNV_OFFSET_BASIS = -3750763034362895579L // 0xcbf29ce484222325
    private const val FNV_PRIME = 1099511628211L

    private fun mix(hash: Long, value: Long): Long = (hash xor value) * FNV_PRIME

    private fun mixString(hash: Long, value: String?): Long {
        if (value == null) return mix(hash, 0L)
        var h = mix(hash, value.length.toLong())
        for (i in value.indices) {
            h = mix(h, value[i].code.toLong())
        }
        return h
    }

    /** Округление координат до ~1.1 м (1e-5 град), чтобы отсечь микрошум без потери точности. */
    private fun quantizeCoord(deg: Double): Long = (deg * 100_000.0).roundToInt().toLong()

    /** Округление курса до шага 5° для дедупликации шума компаса. */
    private fun quantizeBearing(bearing: Float?): Long =
        if (bearing == null || !bearing.isFinite()) -1L else (bearing / 5f).roundToInt().toLong()

    fun vehiclesSignature(
        vehicles: List<EnrichedMapVehicle>,
        selectedVehicleId: String?,
        isDarkTheme: Boolean,
        filterKey: String = ""
    ): Long {
        var h = FNV_OFFSET_BASIS
        h = mix(h, vehicles.size.toLong())
        h = mix(h, if (isDarkTheme) 1L else 0L)
        h = mixString(h, selectedVehicleId)
        h = mixString(h, filterKey)
        for (v in vehicles) {
            h = mixString(h, v.vehicleId)
            h = mixString(h, v.lineLabel)
            h = mix(h, if (v.isTram) 1L else 0L)
            h = mix(h, if (v.isNight) 1L else 0L)
            h = mix(h, quantizeCoord(v.latitude))
            h = mix(h, quantizeCoord(v.longitude))
            h = mix(h, quantizeBearing(v.bearing))
        }
        return h
    }

    fun rawLiveVehiclesSignature(
        vehicles: List<LiveVehicle>,
        isDarkTheme: Boolean,
        extraTag: String = ""
    ): Long {
        var h = FNV_OFFSET_BASIS
        h = mix(h, vehicles.size.toLong())
        h = mix(h, if (isDarkTheme) 1L else 0L)
        h = mixString(h, extraTag)
        for (v in vehicles) {
            h = mixString(h, v.vehicleId)
            h = mixString(h, v.label)
            h = mixString(h, v.tripId)
            h = mix(h, quantizeCoord(v.latitude))
            h = mix(h, quantizeCoord(v.longitude))
            h = mix(h, quantizeBearing(v.bearing))
            h = mix(h, (v.inferredDelaySeconds ?: 0).toLong())
        }
        return h
    }

    fun selectedRouteSignature(
        selected: SelectedMapVehicleInfo?,
        isDarkTheme: Boolean
    ): Long {
        var h = FNV_OFFSET_BASIS
        h = mix(h, if (isDarkTheme) 1L else 0L)
        if (selected == null) return mix(h, 0L)
        h = mixString(h, selected.vehicle.vehicleId)
        h = mixString(h, selected.vehicle.lineLabel)
        h = mix(h, if (selected.vehicle.isTram) 1L else 0L)
        h = mix(h, if (selected.vehicle.isNight) 1L else 0L)
        h = mix(h, selected.routeCoordinates.size.toLong())
        if (selected.routeCoordinates.isNotEmpty()) {
            val first = selected.routeCoordinates.first()
            val mid = selected.routeCoordinates[selected.routeCoordinates.size / 2]
            val last = selected.routeCoordinates.last()
            h = mix(h, quantizeCoord(first.first))
            h = mix(h, quantizeCoord(first.second))
            h = mix(h, quantizeCoord(mid.first))
            h = mix(h, quantizeCoord(mid.second))
            h = mix(h, quantizeCoord(last.first))
            h = mix(h, quantizeCoord(last.second))
        }
        h = mix(h, selected.routeStops.size.toLong())
        for (stop in selected.routeStops) {
            h = mixString(h, stop.stopId)
            h = mix(h, quantizeCoord(stop.latitude))
            h = mix(h, quantizeCoord(stop.longitude))
        }
        return h
    }

    fun selectedStopPinSignature(
        selectedStopClusterId: String?,
        stopClusters: List<MapStopCluster>
    ): Long {
        var h = FNV_OFFSET_BASIS
        h = mixString(h, selectedStopClusterId)
        if (!selectedStopClusterId.isNullOrBlank()) {
            val found = stopClusters.firstOrNull { it.clusterId == selectedStopClusterId }
            if (found != null) {
                h = mix(h, quantizeCoord(found.latitude))
                h = mix(h, quantizeCoord(found.longitude))
            }
        }
        return h
    }

    fun stopClustersSignature(
        stopClusters: List<MapStopCluster>,
        isDarkTheme: Boolean
    ): Long {
        var h = FNV_OFFSET_BASIS
        h = mix(h, stopClusters.size.toLong())
        h = mix(h, if (isDarkTheme) 1L else 0L)
        if (stopClusters.isNotEmpty()) {
            val step = (stopClusters.size / 32).coerceAtLeast(1)
            var idx = 0
            while (idx < stopClusters.size) {
                val c = stopClusters[idx]
                h = mixString(h, c.clusterId)
                h = mix(h, (if (c.hasRail) 4L else 0L) or (if (c.hasTram) 2L else 0L))
                idx += step
            }
            h = mixString(h, stopClusters.last().clusterId)
        }
        return h
    }

    fun userLocationSignature(userLocation: UserLocation?): Long {
        var h = FNV_OFFSET_BASIS
        if (userLocation == null || userLocation.isFallbackCenter) {
            return mix(h, 0L)
        }
        h = mix(h, 1L)
        h = mix(h, quantizeCoord(userLocation.latitude))
        h = mix(h, quantizeCoord(userLocation.longitude))
        return h
    }

    fun interpolatedPointsSignature(
        points: List<Triple<String, Double, Double>>,
        isDarkTheme: Boolean
    ): Long {
        var h = FNV_OFFSET_BASIS
        h = mix(h, points.size.toLong())
        h = mix(h, if (isDarkTheme) 1L else 0L)
        for ((id, lat, lon) in points) {
            h = mixString(h, id)
            h = mix(h, quantizeCoord(lat))
            h = mix(h, quantizeCoord(lon))
        }
        return h
    }
}

/**
 * Трекер последней применённой сигнатуры для одного `GeoJsonSource`.
 * Гарантирует отсутствие повторных вызовов `source.setGeoJson(...)` при идентичном состоянии.
 */
class GeoJsonSourceTracker {
    private var appliedSignature: Long? = null

    fun needsUpdate(signature: Long, sourceExists: Boolean): Boolean =
        !sourceExists || appliedSignature != signature

    fun markApplied(signature: Long) {
        appliedSignature = signature
    }

    fun reset() {
        appliedSignature = null
    }
}

/**
 * Детерминированный автомат жизненного цикла `MapView` (`onStart`/`onResume`/`onPause`/`onStop`/`onDestroy`),
 * предотвращающий двойные вызовы, пропуски `onStop` и утечки нативных ресурсов OpenGL/MapLibre.
 * Выделен в чистый Kotlin-класс для 100% покрытия JUnit-тестами.
 */
class MapViewLifecycleStateMachine(
    private val onStartAction: () -> Unit,
    private val onResumeAction: () -> Unit,
    private val onPauseAction: () -> Unit,
    private val onStopAction: () -> Unit,
    private val onDestroyAction: () -> Unit
) {
    var isStarted: Boolean = false
        private set
    var isResumed: Boolean = false
        private set
    var isDestroyed: Boolean = false
        private set

    fun onLifecycleEvent(event: Lifecycle.Event) {
        if (isDestroyed) return
        when (event) {
            Lifecycle.Event.ON_START -> moveToStarted()
            Lifecycle.Event.ON_RESUME -> moveToResumed()
            Lifecycle.Event.ON_PAUSE -> moveToPaused()
            Lifecycle.Event.ON_STOP -> moveToStopped()
            Lifecycle.Event.ON_DESTROY -> destroy()
            else -> Unit
        }
    }

    fun moveToStarted() {
        if (isDestroyed || isStarted) return
        isStarted = true
        onStartAction()
    }

    fun moveToResumed() {
        if (isDestroyed || isResumed) return
        if (!isStarted) {
            isStarted = true
            onStartAction()
        }
        isResumed = true
        onResumeAction()
    }

    fun moveToPaused() {
        if (isDestroyed || !isResumed) return
        isResumed = false
        onPauseAction()
    }

    fun moveToStopped() {
        if (isDestroyed) return
        if (isResumed) {
            isResumed = false
            onPauseAction()
        }
        if (isStarted) {
            isStarted = false
            onStopAction()
        }
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        if (isResumed) {
            isResumed = false
            onPauseAction()
        }
        if (isStarted) {
            isStarted = false
            onStopAction()
        }
        onDestroyAction()
    }
}

/**
 * Утилиты управления энергосберегающим рендерингом MapLibre Android SDK `11.13.5`:
 * - Для `SurfaceViewMapRenderer` (стандартный `MapView`) включает режим `WHEN_DIRTY`,
 *   полностью останавливая холостую перерисовку кадров в статике.
 * - Для `TextureViewMapRenderer` (когда включён `textureMode(true)`) `setRenderingRefreshMode`
 *   не поддерживается SDK (`RuntimeException`) — безопасно пропускается, т.к. `TextureViewRenderThread`
 *   уже рисует только по сигналам `requestRender`.
 * - При любом обновлении данных/стиля/выделения/камеры [requestDirtyRepaint] вызывает `map.triggerRepaint()`.
 */
object MapLibrePowerHelper {
    /**
     * Включает отрисовку по требованию (`WHEN_DIRTY`), если `MapView` использует `SurfaceViewMapRenderer`.
     * Возвращает `true`, если режим `WHEN_DIRTY` успешно активирован.
     */
    fun enableOnDemandRendering(mapView: MapView): Boolean {
        if (mapView.isDestroyed) return false
        if (mapView.getRenderView() is TextureView) return false
        return runCatching {
            mapView.setRenderingRefreshMode(MapRenderer.RenderingRefreshMode.WHEN_DIRTY)
            true
        }.getOrDefault(false)
    }

    /**
     * Гарантированно инициирует перерисовку кадра в режиме `WHEN_DIRTY`
     * после изменения GeoJSON-источников, стиля, выделения или геометрии маршрута.
     */
    fun requestDirtyRepaint(mapView: MapView?, map: MapLibreMap?) {
        if (mapView == null || mapView.isDestroyed) return
        if (map != null) {
            runCatching { map.triggerRepaint() }
        } else {
            runCatching { mapView.queueEvent { /* wake GL render thread */ } }
        }
    }
}

/**
 * Привязывает [MapView] к Compose [LifecycleOwner] через [MapViewLifecycleStateMachine],
 * гарантируя корректный порядок `onStart`/`onResume`/`onPause`/`onStop`/`onDestroy` без утечек.
 */
@Composable
fun BindMapViewLifecycle(
    mapView: MapView,
    lifecycleOwner: LifecycleOwner,
    onBeforeDestroy: () -> Unit = {}
): MapViewLifecycleStateMachine {
    val stateMachine = remember(mapView) {
        MapViewLifecycleStateMachine(
            onStartAction = { mapView.onStart() },
            onResumeAction = { mapView.onResume() },
            onPauseAction = { mapView.onPause() },
            onStopAction = { mapView.onStop() },
            onDestroyAction = {
                onBeforeDestroy()
                mapView.onDestroy()
            }
        )
    }

    DisposableEffect(mapView) {
        onDispose {
            stateMachine.destroy()
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            stateMachine.onLifecycleEvent(event)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return stateMachine
}
