package pl.poznan.pyrtransit.data.realtime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.domain.routing.MmapRaptorSchedule
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.TransitGraphBuilder
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficAnalyzer
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot
import java.util.concurrent.ConcurrentHashMap

sealed interface RealtimeStatus {
    data class Live(
        val lastUpdatedEpochMs: Long,
        val trackedTrips: Int,
        val activeVehicles: Int
    ) : RealtimeStatus

    data class Offline(
        val reason: String = "Нет связи с ZTM"
    ) : RealtimeStatus
}

data class LiveVehicle(
    val vehicleId: String,
    val label: String,
    val tripId: String?,
    val routeId: String?,
    val latitude: Double,
    val longitude: Double,
    val bearing: Float?,
    val timestampEpochSec: Long?,
    val currentStopId: String? = null,
    val currentStopSequence: Int? = null
)

data class StopTimeDelayEntry(
    val stopId: String?,
    val stopSequence: Int?,
    val delaySeconds: Int
)

data class TripRealtimeUpdate(
    val tripId: String,
    val routeId: String? = null,
    val tripDelaySeconds: Int?,
    val stopUpdates: List<StopTimeDelayEntry>
) {
    /**
     * Точечный поиск задержки для конкретной остановки ([stopId] или [stopSequence]).
     * Если точного `StopTimeUpdate` нет — использует последнее предшествующее обновление по последовательности
     * или общую задержку рейса [tripDelaySeconds].
     */
    fun resolveDelayForStop(stopId: String? = null, stopSequence: Int? = null): Int? {
        if (!stopId.isNullOrBlank()) {
            stopUpdates.firstOrNull { it.stopId == stopId }?.let { return it.delaySeconds }
        }
        if (stopSequence != null) {
            stopUpdates.firstOrNull { it.stopSequence == stopSequence }?.let { return it.delaySeconds }
            // В GTFS-RT задержка распространяется вперёд от последнего известного StopTimeUpdate с меньшим stop_sequence
            stopUpdates
                .filter { it.stopSequence != null && it.stopSequence <= stopSequence }
                .maxByOrNull { it.stopSequence!! }
                ?.let { return it.delaySeconds }
        }
        return tripDelaySeconds ?: stopUpdates.lastOrNull()?.delaySeconds
    }
}

/**
 * Репозиторий живых данных ZTM Poznań (GTFS-RT).
 * Хранит задержки по рейсам и точечно по остановкам (`stop_id` / `stop_sequence`),
 * сбрасывает [lastUpdatedTimestamp] при каждом успешном получении пакета
 * и обеспечивает Graceful Fallback в офлайн-режим без ошибок и крашей.
 */
class RealtimeRepository(
    private val client: GtfsRtClient
) {
    /** Карта общих задержек `trip_id -> delay_seconds` для быстрого lock-free доступа из RAPTOR и табло */
    val tripDelaysSec: ConcurrentHashMap<String, Int> = ConcurrentHashMap()

    /** Детализированные обновления `trip_id -> TripRealtimeUpdate` с `StopTimeUpdate` по каждой остановке */
    val tripUpdates: ConcurrentHashMap<String, TripRealtimeUpdate> = ConcurrentHashMap()

    /** Индекс по суффиксу `trip_id` после `_` (для сопоставления при смене префикса service_id) */
    private val coreTripUpdates: ConcurrentHashMap<String, TripRealtimeUpdate> = ConcurrentHashMap()

    @Volatile
    private var binaryStore: RaptorBinaryStore? = null

    fun bindBinaryStore(store: RaptorBinaryStore?) {
        binaryStore = store
        if (store != null && tripDelaysSec.isNotEmpty()) {
            for ((rawId, delay) in tripDelaysSec) {
                if (rawId.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX)) continue
                val idx = store.findTripIndexByGtfsId(rawId)
                if (idx >= 0) {
                    store.liveDelaysSec[idx] = delay
                    val idxKey = "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx"
                    tripDelaysSec[idxKey] = delay
                    tripUpdates[rawId]?.let { tripUpdates[idxKey] = it }
                }
            }
        }
    }

    private val _status = MutableStateFlow<RealtimeStatus>(RealtimeStatus.Offline("Ожидание синхронизации"))
    val status: StateFlow<RealtimeStatus> = _status.asStateFlow()

    private val _vehicles = MutableStateFlow<List<LiveVehicle>>(emptyList())
    val vehicles: StateFlow<List<LiveVehicle>> = _vehicles.asStateFlow()

    /**
     * Метка времени (epoch ms) последнего успешного получения пакета `VehiclePosition` / `TripUpdate`.
     * Гарантированно сбрасывает счётчик «Обновлено: X сек назад» в 0 сек при каждом новом пакете.
     */
    private val _lastUpdatedTimestamp = MutableStateFlow(0L)
    val lastUpdatedTimestamp: StateFlow<Long> = _lastUpdatedTimestamp.asStateFlow()

    private val _corridorTrafficSnapshot = MutableStateFlow(CorridorTrafficSnapshot())
    val corridorTrafficSnapshot: StateFlow<CorridorTrafficSnapshot> = _corridorTrafficSnapshot.asStateFlow()

    /**
     * Запускает бесконечный цикл опроса с настраиваемым интервалом [intervalMsProvider]
     * (если интервал <= 0 — режим экономии трафика / оффлайн без опроса GTFS-RT).
     */
    suspend fun pollLoop(
        intervalMsProvider: () -> Long = { AppConfig.GTFS_RT_POLL_INTERVAL_MS }
    ) {
        withContext(Dispatchers.IO) {
            while (isActive) {
                val intervalMs = intervalMsProvider()
                if (intervalMs <= 0L) {
                    if (_status.value !is RealtimeStatus.Offline) {
                        _status.value = RealtimeStatus.Offline("Оффлайн-режим (настройки)")
                    }
                    delay(5_000L)
                } else {
                    refreshOnce()
                    delay(intervalMs.coerceAtLeast(10_000L))
                }
            }
        }
    }

    /**
     * Однократное обновление `trip_updates.pb` и `vehicle_positions.pb` с поддержкой `304 Not Modified`
     * и безопасным fallback.
     */
    suspend fun refreshOnce(): Boolean = withContext(Dispatchers.IO) {
        try {
            var anySuccess = false
            val tripRes = client.fetchTripUpdatesConditional()
            if (tripRes is GtfsRtFetchResult.Updated) {
                val tripFeed = tripRes.feed
                val updatedDelays = HashMap<String, Int>(tripFeed.entity.size)
                val updatedDetail = HashMap<String, TripRealtimeUpdate>(tripFeed.entity.size)
                val updatedCore = HashMap<String, TripRealtimeUpdate>(tripFeed.entity.size)

                for (entity in tripFeed.entity) {
                    val tu = entity.trip_update ?: continue
                    val tripId = tu.trip.trip_id ?: continue

                    val stopEntries = ArrayList<StopTimeDelayEntry>(tu.stop_time_update.size)
                    for (stu in tu.stop_time_update) {
                        val rawStuDelay = stu.departure?.delay ?: stu.arrival?.delay ?: continue
                        val normalizedDelay = rawStuDelay.coerceAtLeast(0)
                        stopEntries.add(
                            StopTimeDelayEntry(
                                stopId = stu.stop_id?.takeIf { it.isNotBlank() },
                                stopSequence = stu.stop_sequence,
                                delaySeconds = normalizedDelay
                            )
                        )
                    }

                    val tripLevelDelay = tu.delay?.coerceAtLeast(0)
                    val fallbackDelay = when {
                        tripLevelDelay != null && tripLevelDelay > 0 -> tripLevelDelay
                        stopEntries.isNotEmpty() -> stopEntries.last().delaySeconds
                        else -> tripLevelDelay ?: 0
                    }

                    val updateObj = TripRealtimeUpdate(
                        tripId = tripId,
                        routeId = tu.trip.route_id?.takeIf { it.isNotBlank() },
                        tripDelaySeconds = tripLevelDelay,
                        stopUpdates = stopEntries
                    )
                    updatedDelays[tripId] = fallbackDelay
                    updatedDetail[tripId] = updateObj
                    val store = binaryStore
                    if (store != null) {
                        val idx = store.findTripIndexByGtfsId(tripId)
                        if (idx >= 0) {
                            store.liveDelaysSec[idx] = fallbackDelay
                            val idxKey = "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx"
                            updatedDelays[idxKey] = fallbackDelay
                            updatedDetail[idxKey] = updateObj
                        }
                    }
                    val core = tripId.substringAfter('_', "")
                    if (core.isNotEmpty()) {
                        updatedCore[core] = updateObj
                    }
                }

                tripDelaysSec.clear()
                tripDelaysSec.putAll(updatedDelays)
                tripUpdates.clear()
                tripUpdates.putAll(updatedDetail)
                coreTripUpdates.clear()
                coreTripUpdates.putAll(updatedCore)
                _corridorTrafficSnapshot.value = CorridorTrafficAnalyzer.buildSnapshot(updatedDetail.values)
                anySuccess = true
            } else {
                // 304 Not Modified — данные актуальны, повторный парсинг пропущен
                anySuccess = true
            }

            val vehicleList = try {
                when (val vehicleRes = client.fetchVehiclePositionsConditional()) {
                    is GtfsRtFetchResult.Updated -> {
                        anySuccess = true
                        vehicleRes.feed.entity.mapNotNull { entity ->
                            val vp = entity.vehicle ?: return@mapNotNull null
                            val pos = vp.position ?: return@mapNotNull null
                            LiveVehicle(
                                vehicleId = vp.vehicle?.id ?: entity.id,
                                label = vp.vehicle?.label ?: vp.trip?.route_id.orEmpty(),
                                tripId = vp.trip?.trip_id,
                                routeId = vp.trip?.route_id,
                                latitude = pos.latitude.toDouble(),
                                longitude = pos.longitude.toDouble(),
                                bearing = pos.bearing,
                                timestampEpochSec = vp.timestamp,
                                currentStopId = vp.stop_id,
                                currentStopSequence = vp.current_stop_sequence
                            )
                        }
                    }
                    GtfsRtFetchResult.NotModified -> {
                        anySuccess = true
                        _vehicles.value
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _vehicles.value
            }

            if (anySuccess) {
                val nowMs = System.currentTimeMillis()
                _vehicles.value = vehicleList
                _lastUpdatedTimestamp.value = nowMs
                _status.value = RealtimeStatus.Live(
                    lastUpdatedEpochMs = nowMs,
                    trackedTrips = tripDelaysSec.size,
                    activeVehicles = vehicleList.size
                )
            }
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            // Graceful fallback: не сбрасываем приложение, переходим в статус Offline
            _status.value = RealtimeStatus.Offline(
                reason = e.localizedMessage ?: "Офлайн-режим"
            )
            false
        }
    }

    /**
     * Точечный поиск задержки для конкретного рейса и остановки посадки ([stopId] / [stopSequence]).
     * Возвращает `null`, если рейс отсутствует в живом потоке GTFS-RT.
     */
    fun getDelayForStop(
        tripId: String?,
        stopId: String? = null,
        stopSequence: Int? = null
    ): Int? {
        if (tripId.isNullOrBlank()) return null
        val lookupId = TransitGraphBuilder.stripOvernightPrefix(tripId)
        val update = tripUpdates[lookupId] ?: tripUpdates[tripId] ?: run {
            val core = lookupId.substringAfter('_', "")
            if (core.isNotEmpty()) coreTripUpdates[core] else null
        }
        if (update != null) {
            update.resolveDelayForStop(stopId = stopId, stopSequence = stopSequence)?.let { return it }
        }
        tripDelaysSec[lookupId]?.let { return it }
        tripDelaysSec[tripId]?.let { return it }
        val core = lookupId.substringAfter('_', "")
        if (core.isNotEmpty()) {
            tripDelaysSec.entries.firstOrNull { it.key.substringAfter('_', "") == core }?.let { return it.value }
        }
        return null
    }

    fun getDelaySeconds(tripId: String): Int = getDelayForStop(tripId) ?: 0

    fun isTripTracked(tripId: String): Boolean {
        val lookupId = TransitGraphBuilder.stripOvernightPrefix(tripId)
        if (tripUpdates.containsKey(lookupId) || tripDelaysSec.containsKey(lookupId) ||
            tripUpdates.containsKey(tripId) || tripDelaysSec.containsKey(tripId)
        ) {
            return true
        }
        val core = lookupId.substringAfter('_', "")
        return core.isNotEmpty() && coreTripUpdates.containsKey(core)
    }
}
