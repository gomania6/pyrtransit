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
    val currentStopSequence: Int? = null,
    val directionId: Int? = null,
    /** Внутренний ключ `idx:<tripIdx>` из [RaptorBinaryStore] для строгого сопоставления с mmap-графом */
    val resolvedTripIdxKey: String? = null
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

    /** Метка времени (epoch ms) последнего получения прогноза для каждого `trip_id` (Grace TTL 40 с) */
    private val tripLastSeenEpochMs: ConcurrentHashMap<String, Long> = ConcurrentHashMap()

    /** Флаг нахождения UI на переднем плане (управляется `MainActivity` в `repeatOnLifecycle(STARTED)`) */
    @Volatile
    var isUiForeground: Boolean = false

    @Volatile
    private var binaryStore: RaptorBinaryStore? = null

    /** Флаг активного переднего плана UI (ON_START .. ON_STOP) для координации редкого фонового опроса */
    @Volatile
    var isAppInForeground: Boolean = false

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
        if (store != null && _vehicles.value.isNotEmpty()) {
            _vehicles.value = _vehicles.value.map { v ->
                val rawTrip = v.tripId
                val idxKey = if (!rawTrip.isNullOrBlank()) {
                    val idx = store.findTripIndexByGtfsId(rawTrip)
                    if (idx >= 0) "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx" else null
                } else {
                    null
                }
                if (idxKey != v.resolvedTripIdxKey) v.copy(resolvedTripIdxKey = idxKey) else v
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
            val nowFetchMs = System.currentTimeMillis()
            val tripRes = client.fetchTripUpdatesConditional()
            if (tripRes is GtfsRtFetchResult.Updated) {
                val tripFeed = tripRes.feed
                val updatedDelays = HashMap<String, Int>(tripFeed.entity.size + 32)
                val updatedDetail = HashMap<String, TripRealtimeUpdate>(tripFeed.entity.size + 32)
                val updatedCore = HashMap<String, TripRealtimeUpdate>(tripFeed.entity.size + 32)
                val seenInFeed = HashSet<String>(tripFeed.entity.size * 2)
                val store = binaryStore

                for (entity in tripFeed.entity) {
                    val tu = entity.trip_update ?: continue
                    val tripId = tu.trip.trip_id ?: continue
                    seenInFeed.add(tripId)
                    tripLastSeenEpochMs[tripId] = nowFetchMs

                    val prevUpdate = tripUpdates[tripId]
                    val prevTripDelay = tripDelaysSec[tripId]

                    val stopEntries = ArrayList<StopTimeDelayEntry>(tu.stop_time_update.size)
                    for (stu in tu.stop_time_update) {
                        val rawStuDelay = stu.departure?.delay ?: stu.arrival?.delay ?: continue
                        val normalizedDelay = rawStuDelay.coerceAtLeast(0)
                        val stopId = stu.stop_id?.takeIf { it.isNotBlank() }
                        val prevStopDelay = prevUpdate?.resolveDelayForStop(
                            stopId = stopId,
                            stopSequence = stu.stop_sequence
                        )
                        val stabilizedStopDelay = applyDelayHysteresis(
                            previousDelaySec = prevStopDelay,
                            incomingDelaySec = normalizedDelay
                        )
                        stopEntries.add(
                            StopTimeDelayEntry(
                                stopId = stopId,
                                stopSequence = stu.stop_sequence,
                                delaySeconds = stabilizedStopDelay
                            )
                        )
                    }

                    val rawTripLevelDelay = tu.delay?.coerceAtLeast(0)
                    val rawFallbackDelay = when {
                        rawTripLevelDelay != null && rawTripLevelDelay > 0 -> rawTripLevelDelay
                        stopEntries.isNotEmpty() -> stopEntries.last().delaySeconds
                        else -> rawTripLevelDelay ?: 0
                    }
                    val stabilizedTripDelay = applyDelayHysteresis(
                        previousDelaySec = prevTripDelay,
                        incomingDelaySec = rawFallbackDelay
                    )
                    val stabilizedTripLevel = rawTripLevelDelay?.let {
                        applyDelayHysteresis(prevUpdate?.tripDelaySeconds ?: prevTripDelay, it)
                    }

                    val updateObj = TripRealtimeUpdate(
                        tripId = tripId,
                        routeId = tu.trip.route_id?.takeIf { it.isNotBlank() },
                        tripDelaySeconds = stabilizedTripLevel,
                        stopUpdates = stopEntries
                    )
                    updatedDelays[tripId] = stabilizedTripDelay
                    updatedDetail[tripId] = updateObj
                    if (store != null) {
                        val idx = store.findTripIndexByGtfsId(tripId)
                        if (idx >= 0) {
                            store.liveDelaysSec[idx] = stabilizedTripDelay
                            val idxKey = "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx"
                            updatedDelays[idxKey] = stabilizedTripDelay
                            updatedDetail[idxKey] = updateObj
                        }
                    }
                    val core = tripId.substringAfter('_', "")
                    if (core.isNotEmpty()) {
                        updatedCore[core] = updateObj
                    }
                }

                // Grace TTL (40 сек): если рейс временно пропал из очередного пакета TripUpdates,
                // удерживаем его последний известный прогноз вместо мгновенного отката к статическому расписанию.
                val staleKeys = ArrayList<String>()
                for ((prevTripId, lastSeenMs) in tripLastSeenEpochMs) {
                    if (prevTripId in seenInFeed) continue
                    if (nowFetchMs - lastSeenMs <= MISSING_TRIP_GRACE_TTL_MS) {
                        val keptDelay = tripDelaysSec[prevTripId]
                        val keptDetail = tripUpdates[prevTripId]
                        if (keptDelay != null) {
                            updatedDelays[prevTripId] = keptDelay
                            if (keptDetail != null) {
                                updatedDetail[prevTripId] = keptDetail
                                val core = prevTripId.substringAfter('_', "")
                                if (core.isNotEmpty() && core !in updatedCore) {
                                    updatedCore[core] = keptDetail
                                }
                            }
                            if (store != null) {
                                val idx = store.findTripIndexByGtfsId(prevTripId)
                                if (idx >= 0) {
                                    store.liveDelaysSec[idx] = keptDelay
                                    val idxKey = "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx"
                                    updatedDelays[idxKey] = keptDelay
                                    if (keptDetail != null) updatedDetail[idxKey] = keptDetail
                                }
                            }
                        }
                    } else {
                        staleKeys.add(prevTripId)
                    }
                }
                for (k in staleKeys) {
                    tripLastSeenEpochMs.remove(k)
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
                // 304 Not Modified или идентичный SHA-256 тела — данные актуальны, парсинг пропущен
                anySuccess = true
            }

            val vehicleList = try {
                when (val vehicleRes = client.fetchVehiclePositionsConditional()) {
                    is GtfsRtFetchResult.Updated -> {
                        anySuccess = true
                        val store = binaryStore
                        vehicleRes.feed.entity.mapNotNull { entity ->
                            val vp = entity.vehicle ?: return@mapNotNull null
                            val pos = vp.position ?: return@mapNotNull null
                            val rawTripId = vp.trip?.trip_id?.takeIf { it.isNotBlank() }
                            val resolvedIdxKey = if (store != null && rawTripId != null) {
                                val idx = store.findTripIndexByGtfsId(rawTripId)
                                if (idx >= 0) "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx" else null
                            } else {
                                null
                            }
                            LiveVehicle(
                                vehicleId = vp.vehicle?.id ?: entity.id,
                                label = vp.vehicle?.label ?: vp.trip?.route_id.orEmpty(),
                                tripId = rawTripId,
                                routeId = vp.trip?.route_id,
                                latitude = pos.latitude.toDouble(),
                                longitude = pos.longitude.toDouble(),
                                bearing = pos.bearing,
                                timestampEpochSec = vp.timestamp,
                                currentStopId = vp.stop_id,
                                currentStopSequence = vp.current_stop_sequence,
                                directionId = vp.trip?.direction_id,
                                resolvedTripIdxKey = resolvedIdxKey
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

    companion object {
        /**
         * Зона нечувствительности (гистерезис) для обновлений задержки GTFS-RT (18 сек — в диапазоне 15–20 с).
         * Предотвращает перескакивание обратного отсчёта «2 мин → 1 мин → 2 мин» из-за шума GPS ±5–10 сек.
         */
        const val DELAY_HYSTERESIS_SEC: Int = 18

        /**
         * Время удержания последнего известного прогноза GTFS-RT (Grace TTL = 40 сек — в диапазоне 30–45 с)
         * при временном пропадании `trip_id` из очередного пакета `TripUpdates`.
         */
        const val MISSING_TRIP_GRACE_TTL_MS: Long = 40_000L

        /**
         * Применяет гистерезис [hysteresisSec] к новому значению задержки GTFS-RT:
         * если изменение меньше порога, сохраняет текущую зафиксированную задержку.
         */
        fun applyDelayHysteresis(
            previousDelaySec: Int?,
            incomingDelaySec: Int,
            hysteresisSec: Int = DELAY_HYSTERESIS_SEC
        ): Int {
            if (previousDelaySec == null) return incomingDelaySec
            return if (kotlin.math.abs(incomingDelaySec - previousDelaySec) < hysteresisSec) {
                previousDelaySec
            } else {
                incomingDelaySec
            }
        }
    }
}
