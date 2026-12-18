package pl.poznan.pyrtransit.data.realtime

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.model.VehicleTelemetry
import pl.poznan.pyrtransit.domain.routing.MmapRaptorSchedule
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.TransitGraphBuilder
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficAnalyzer
import pl.poznan.pyrtransit.domain.traffic.CorridorTrafficSnapshot
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

sealed interface RealtimeStatus {
    /** Идёт первичное подключение / синхронизация с ZTM (не показываем ложную плашку «Нет интернета»). */
    data object Connecting : RealtimeStatus

    data class Live(
        val lastUpdatedEpochMs: Long,
        val trackedTrips: Int,
        val activeVehicles: Int
    ) : RealtimeStatus

    data class Offline(
        val reason: String = "Нет связи с ZTM"
    ) : RealtimeStatus
}

@Immutable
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
    val speedMps: Float? = null,
    /** Внутренний ключ `idx:<tripIdx>` из [RaptorBinaryStore] для строгого сопоставления с mmap-графом */
    val resolvedTripIdxKey: String? = null,
    /** Фактическое отставание (сек), вычисленное по GPS-позиции (`timestamp` - плановое время остановки) */
    val inferredDelaySeconds: Int? = null,
    /** Числовой бортовой номер ZTM (`0..9999`), извлечённый из GTFS-RT `vehicle.id`/`label` */
    val vehicleNumber: Int? = null,
    /** Битовая маска оснащения борта из `vehicle_dictionary.csv` (`0` = неизвестно) */
    val equipmentMask: Short = VehicleEquipmentMask.UNKNOWN
) {
    val telemetry: VehicleTelemetry
        get() = VehicleTelemetry(
            vehicleNumber = vehicleNumber,
            equipmentMask = equipmentMask,
            isTram = vehicleNumber?.let { VehicleEquipmentMask.isTramFleetNumber(it) } ?: false
        )
}

@Immutable
data class StopTimeDelayEntry(
    val stopId: String?,
    val stopSequence: Int?,
    val delaySeconds: Int
)

@Immutable
data class TripRealtimeUpdate(
    val tripId: String,
    val routeId: String? = null,
    val tripDelaySeconds: Int?,
    val stopUpdates: List<StopTimeDelayEntry>,
    /** Бортовой номер `0..9999`, если указан в `TripUpdate.vehicle` */
    val vehicleNumber: Int? = null,
    /** Битовая маска оснащения борта из `VehicleDictionaryRepository` */
    val equipmentMask: Short = VehicleEquipmentMask.UNKNOWN
) {
    /**
     * Точечный поиск задержки для конкретной остановки ([stopId] или [stopSequence]).
     * Если точного `StopTimeUpdate` нет — использует последнее предшествующее обновление по последовательности
     * или общую задержку рейса [tripDelaySeconds].
     */
    fun resolveDelayForStop(stopId: String? = null, stopSequence: Int? = null): Int? {
        if (!stopId.isNullOrBlank()) {
            val normalizedStopId = RealtimeRepository.stripSchedulePrefixes(stopId)
            stopUpdates.firstOrNull {
                it.stopId == stopId ||
                    (it.stopId != null && RealtimeRepository.stripSchedulePrefixes(it.stopId) == normalizedStopId)
            }?.let { return it.delaySeconds }
        }
        if (stopSequence != null) {
            stopUpdates.firstOrNull { it.stopSequence == stopSequence }?.let { return it.delaySeconds }
            // В GTFS-RT задержка распространяется вперёд от последнего известного StopTimeUpdate с меньшим stop_sequence
            stopUpdates
                .filter { it.stopSequence != null && it.stopSequence <= stopSequence }
                .maxByOrNull { it.stopSequence ?: Int.MIN_VALUE }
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
    private val client: GtfsRtClient,
    private val vehicleDictionaryRepository: VehicleDictionaryRepository? = null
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
        // Всегда сбрасываем старые idx:-ключи от предыдущего бинарного графа перед пересчётом
        tripDelaysSec.keys.removeIf { it.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX) }
        tripUpdates.keys.removeIf { it.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX) }

        if (store != null) {
            store.beginBackgroundDelayUpdate()
            if (tripDelaysSec.isNotEmpty()) {
                val rawEntries = tripDelaysSec.entries
                    .filter { !it.key.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX) }
                    .map { it.key to it.value }
                for ((rawId, delay) in rawEntries) {
                    val idx = store.findTripIndexByGtfsId(rawId)
                    if (idx >= 0) {
                        store.setBackgroundLiveDelay(idx, delay)
                        val idxKey = "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx"
                        tripDelaysSec[idxKey] = delay
                        tripUpdates[rawId]?.let { tripUpdates[idxKey] = it }
                    }
                }
            }
            store.commitBackgroundDelayUpdate(tripDelaysSec)
        }

        if (_vehicles.value.isNotEmpty()) {
            _vehicles.value = _vehicles.value.map { v ->
                val rawTrip = v.tripId
                val idxKey = if (store != null && !rawTrip.isNullOrBlank()) {
                    val idx = store.findTripIndexByGtfsId(rawTrip)
                    if (idx >= 0) "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$idx" else null
                } else {
                    null
                }
                if (idxKey != v.resolvedTripIdxKey) v.copy(resolvedTripIdxKey = idxKey) else v
            }
        }
    }

    private val _status = MutableStateFlow<RealtimeStatus>(RealtimeStatus.Connecting)
    val status: StateFlow<RealtimeStatus> = _status.asStateFlow()

    private val _vehicles = MutableStateFlow<List<LiveVehicle>>(emptyList())
    val vehicles: StateFlow<List<LiveVehicle>> = _vehicles.asStateFlow()

    /**
     * Метка времени (epoch ms) последнего успешного получения пакета `VehiclePosition` / `TripUpdate`.
     * Гарантированно сбрасывает счётчик «Обновлено: X сек назад» в 0 сек при каждом новом пакете.
     */
    private val _lastUpdatedTimestamp = MutableStateFlow(0L)
    val lastUpdatedTimestamp: StateFlow<Long> = _lastUpdatedTimestamp.asStateFlow()

    val vehicleDictionaryVersion: StateFlow<Int> =
        vehicleDictionaryRepository?.dictionaryVersion ?: MutableStateFlow(0)

    private val _corridorTrafficSnapshot = MutableStateFlow(CorridorTrafficSnapshot())
    /** Краткосрочная память `vehicleId -> (tripId, routeId, lastSeenMs)` для удержания привязки при переходе между остановками */
    private val lastVehicleTripBinding = ConcurrentHashMap<String, Triple<String, String?, Long>>()
    /** Single-flight блокировка `refreshOnce()`: исключает гонки при параллельных вызовах из pollLoop и экранов. */
    private val refreshMutex = Mutex()
    /** Сигнал немедленного пробуждения `pollLoop` при появлении/смене сети (Wi-Fi ↔ LTE/5G). */
    private val pollWakeupChannel = Channel<Unit>(Channel.CONFLATED)
    @Volatile
    private var isPollingDisabledBySettings: Boolean = false

    val corridorTrafficSnapshot: StateFlow<CorridorTrafficSnapshot> = _corridorTrafficSnapshot.asStateFlow()

    /**
     * Вызывается из `ConnectivityManager.NetworkCallback` при появлении или смене сети (Wi-Fi ↔ LTE/5G).
     * Сбрасывает протухшие сокеты пула и мгновенно будит [pollLoop] без ожидания конца таймера.
     */
    fun onNetworkAvailable(evictConnections: Boolean = true) {
        if (evictConnections) {
            client.evictIdleConnections()
        }
        if (!isPollingDisabledBySettings &&
            _status.value is RealtimeStatus.Offline &&
            _lastUpdatedTimestamp.value == 0L
        ) {
            _status.value = RealtimeStatus.Connecting
        }
        pollWakeupChannel.trySend(Unit)
    }

    /**
     * Вызывается при потере активной сети: сразу очищает idle-сокеты пула.
     */
    fun onNetworkLost() {
        client.evictIdleConnections()
    }

    /**
     * Запускает бесконечный цикл опроса с настраиваемым интервалом [intervalMsProvider]
     * (если интервал <= 0 — режим экономии трафика / оффлайн без опроса GTFS-RT).
     * При кратковременном сбое (пробуждение модема, смена Wi-Fi ↔ LTE) делает быстрый retry
     * с экспоненциальным backoff (2 с → 4 с → 8 с) и мгновенно просыпается по [onNetworkAvailable].
     */
    suspend fun pollLoop(
        intervalMsProvider: () -> Long = { AppConfig.GTFS_RT_POLL_INTERVAL_MS }
    ) {
        withContext(Dispatchers.IO) {
            var consecutiveFailures = 0
            while (isActive) {
                val intervalMs = intervalMsProvider()
                if (intervalMs <= 0L) {
                    isPollingDisabledBySettings = true
                    consecutiveFailures = 0
                    if (_status.value !is RealtimeStatus.Offline) {
                        clearStaleDelays()
                        _status.value = RealtimeStatus.Offline("Оффлайн-режим (настройки)")
                    }
                    withTimeoutOrNull(5_000L) { pollWakeupChannel.receive() }
                } else {
                    isPollingDisabledBySettings = false
                    val ok = refreshOnce()
                    val waitMs = if (ok) {
                        consecutiveFailures = 0
                        intervalMs.coerceAtLeast(10_000L)
                    } else {
                        consecutiveFailures++
                        retryDelayMsForFailure(consecutiveFailures, intervalMs)
                    }
                    withTimeoutOrNull(waitMs) { pollWakeupChannel.receive() }
                }
            }
        }
    }

    /**
     * Однократное обновление `trip_updates.pb` и `vehicle_positions.pb` в параллельном режиме
     * с поддержкой `304 Not Modified`, ранней публикацией задержек `trip_updates.pb` и безопасным fallback.
     */
    suspend fun refreshOnce(): Boolean = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            refreshOnceLocked()
        }
    }

    private suspend fun refreshOnceLocked(): Boolean {
        val nowFetchMs = System.currentTimeMillis()
        var anySuccess = false
        var lastError: Exception? = null

        return coroutineScope {
            val tripDeferred = async {
                try {
                    Result.success(client.fetchTripUpdatesConditional())
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure<GtfsRtFetchResult>(e)
                }
            }
            val vehicleDeferred = async {
                try {
                    Result.success(client.fetchVehiclePositionsConditional())
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure<GtfsRtFetchResult>(e)
                }
            }

            // 1. Сначала обрабатываем trip_updates.pb и сразу публикуем задержки в UI,
            // не дожидаясь завершения vehicle_positions.pb (если тот задерживается на мобильной сети).
            val tripOutcome = tripDeferred.await()
            val tripRes = tripOutcome.getOrNull()
            if (tripRes != null) {
                if (tripRes is GtfsRtFetchResult.Updated) {
                    applyTripUpdatesFeed(tripRes.feed, nowFetchMs)
                }
                anySuccess = true
                // Ранняя публикация Live-статуса и задержек, чтобы опоздания появились сразу
                val earlyNowMs = System.currentTimeMillis()
                val uniqueTrackedTrips = tripDelaysSec.keys.count { !it.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX) }
                _lastUpdatedTimestamp.value = earlyNowMs
                _status.value = RealtimeStatus.Live(
                    lastUpdatedEpochMs = earlyNowMs,
                    trackedTrips = uniqueTrackedTrips,
                    activeVehicles = _vehicles.value.size
                )
            } else {
                lastError = tripOutcome.exceptionOrNull() as? Exception
            }

            // 2. Затем забираем результат параллельного vehicle_positions.pb
            val vehicleOutcome = vehicleDeferred.await()
            val vehicleRes = vehicleOutcome.getOrNull()
            val vehicleList = if (vehicleRes != null) {
                anySuccess = true
                when (vehicleRes) {
                    is GtfsRtFetchResult.Updated -> parseVehiclePositionsFeed(vehicleRes.feed, nowFetchMs)
                    GtfsRtFetchResult.NotModified -> _vehicles.value
                }
            } else {
                if (lastError == null) {
                    lastError = vehicleOutcome.exceptionOrNull() as? Exception
                }
                _vehicles.value
            }

            if (anySuccess) {
                val nowMs = System.currentTimeMillis()
                _vehicles.value = vehicleList
                val uniqueTripUpdates = tripUpdates.entries
                    .filter { !it.key.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX) }
                    .map { it.value }
                _corridorTrafficSnapshot.value = CorridorTrafficAnalyzer.buildSnapshot(
                    tripUpdates = uniqueTripUpdates,
                    vehicles = vehicleList
                )
                val uniqueTrackedTrips = tripDelaysSec.keys.count { !it.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX) }
                _lastUpdatedTimestamp.value = nowMs
                _status.value = RealtimeStatus.Live(
                    lastUpdatedEpochMs = nowMs,
                    trackedTrips = uniqueTrackedTrips,
                    activeVehicles = vehicleList.size
                )
            } else {
                // Защита от разового сетевого сбоя: пока последний успешный пакет свежее 90 с,
                // не сбрасываем задержки и не мигаем в Offline. Сброс только при реальном устаревании (> 90 с).
                val nowErrMs = System.currentTimeMillis()
                val lastOk = _lastUpdatedTimestamp.value
                val isStillWithinFreshWindow = lastOk > 0L && (nowErrMs - lastOk) <= REALTIME_STALE_TIMEOUT_MS
                if (!isStillWithinFreshWindow) {
                    clearStaleDelays()
                    _status.value = RealtimeStatus.Offline(
                        reason = lastError?.localizedMessage ?: "Офлайн-режим"
                    )
                }
            }
            anySuccess
        }
    }

    private fun applyTripUpdatesFeed(
        tripFeed: pl.poznan.pyrtransit.gtfsrt.FeedMessage,
        nowFetchMs: Long
    ) {
        val updatedDelays = HashMap<String, Int>(tripFeed.entity.size + 32)
        val updatedDetail = HashMap<String, TripRealtimeUpdate>(tripFeed.entity.size + 32)
        val updatedCore = HashMap<String, TripRealtimeUpdate>(tripFeed.entity.size + 32)
        val seenInFeed = HashSet<String>(tripFeed.entity.size * 2)
        val store = binaryStore
        val nowSecWarsaw = Instant.ofEpochMilli(nowFetchMs)
            .atZone(WARSAW_ZONE)
            .toLocalTime()
            .toSecondOfDay()
        store?.beginBackgroundDelayUpdate()

        for (entity in tripFeed.entity) {
            val tu = entity.trip_update ?: continue
            val tripId = tu.trip.trip_id ?: continue
            seenInFeed.add(tripId)
            tripLastSeenEpochMs[tripId] = nowFetchMs

            val prevUpdate = tripUpdates[tripId]
            val prevTripDelay = tripDelaysSec[tripId]
            val matchedTripIdx = store?.findTripIndexByGtfsId(tripId) ?: -1
            val isBeforeTripStart = if (store != null && matchedTripIdx >= 0) {
                isBeforeScheduledTripStart(
                    firstDepartureSec = store.tripFirstDepartureSec(matchedTripIdx),
                    nowSecOfDay = nowSecWarsaw
                )
            } else {
                false
            }

            val (stopEntries, stabilizedTripDelay, stabilizedTripLevel) = extractTripUpdateDelays(
                tu = tu,
                prevUpdate = prevUpdate,
                prevTripDelay = prevTripDelay,
                isBeforeScheduledTripStart = isBeforeTripStart
            )

            val tuVehicleNum = VehicleEquipmentMask.extractVehicleNumber(
                vehicleId = tu.vehicle?.id,
                label = tu.vehicle?.label
            )
            val tuEquipmentMask = if (tuVehicleNum != null) {
                vehicleDictionaryRepository?.lookupMask(tuVehicleNum) ?: VehicleEquipmentMask.UNKNOWN
            } else {
                VehicleEquipmentMask.UNKNOWN
            }

            val updateObj = TripRealtimeUpdate(
                tripId = tripId,
                routeId = tu.trip.route_id?.takeIf { it.isNotBlank() },
                tripDelaySeconds = stabilizedTripLevel,
                stopUpdates = stopEntries,
                vehicleNumber = tuVehicleNum,
                equipmentMask = tuEquipmentMask
            )
            updatedDelays[tripId] = stabilizedTripDelay
            updatedDetail[tripId] = updateObj
            if (store != null && matchedTripIdx >= 0) {
                store.setBackgroundLiveDelay(matchedTripIdx, stabilizedTripDelay)
                val idxKey = "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$matchedTripIdx"
                updatedDelays[idxKey] = stabilizedTripDelay
                updatedDetail[idxKey] = updateObj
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
                            store.setBackgroundLiveDelay(idx, keptDelay)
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

        // Атомарное обновление без пустого окна (сначала putAll, затем удаление устаревших ключей):
        // исключает мигание задержек в 0 при конкурентном чтении из UI.
        tripDelaysSec.putAll(updatedDelays)
        tripDelaysSec.keys.removeIf { it !in updatedDelays }
        store?.commitBackgroundDelayUpdate(tripDelaysSec)
        tripUpdates.putAll(updatedDetail)
        tripUpdates.keys.removeIf { it !in updatedDetail }
        coreTripUpdates.putAll(updatedCore)
        coreTripUpdates.keys.removeIf { it !in updatedCore }
    }

    private fun parseVehiclePositionsFeed(
        vehicleFeed: pl.poznan.pyrtransit.gtfsrt.FeedMessage,
        nowFetchMs: Long
    ): List<LiveVehicle> {
        val store = binaryStore
        return vehicleFeed.entity.mapNotNull { entity ->
            val vp = entity.vehicle ?: return@mapNotNull null
            val pos = vp.position ?: return@mapNotNull null
            val vehicleKey = vp.vehicle?.id?.takeIf { it.isNotBlank() } ?: entity.id
            val routeId = vp.trip?.route_id?.takeIf { it.isNotBlank() }
            val directTripId = vp.trip?.trip_id?.takeIf { it.isNotBlank() }
            val rawTripId = if (directTripId != null) {
                lastVehicleTripBinding[vehicleKey] = Triple(directTripId, routeId, nowFetchMs)
                directTripId
            } else {
                // При проезде остановки GTFS-RT иногда на 1 пакет очищает trip_id при том же vehicle_id:
                // удерживаем последнюю привязку до 90 сек, если совпадает линия (или линия не указана).
                val cached = lastVehicleTripBinding[vehicleKey]
                if (cached != null &&
                    (nowFetchMs - cached.third) <= VEHICLE_TRIP_BINDING_TTL_MS &&
                    (routeId == null || cached.second == null || routeId == cached.second)
                ) {
                    cached.first
                } else {
                    null
                }
            }
            val tripIdx = if (store != null && rawTripId != null) {
                store.findTripIndexByGtfsId(rawTripId)
            } else {
                -1
            }
            val resolvedIdxKey = if (tripIdx >= 0) "${MmapRaptorSchedule.TRIP_IDX_PREFIX}$tripIdx" else null
            val inferredDelay = if (store != null && tripIdx >= 0) {
                inferVehicleDelayFromSchedule(
                    store = store,
                    tripIdx = tripIdx,
                    stopSequence = vp.current_stop_sequence,
                    timestampEpochSec = vp.timestamp
                )
            } else {
                null
            }
            val vpVehicleId = vp.vehicle?.id ?: entity.id
            val vpVehicleLabel = vp.vehicle?.label ?: vp.trip?.route_id.orEmpty()
            val vpVehicleNumber = VehicleEquipmentMask.extractVehicleNumber(
                vehicleId = vp.vehicle?.id,
                label = vp.vehicle?.label
            ) ?: VehicleEquipmentMask.extractVehicleNumber(entity.id)
            val vpEquipmentMask = if (vpVehicleNumber != null) {
                vehicleDictionaryRepository?.lookupMask(vpVehicleNumber) ?: VehicleEquipmentMask.UNKNOWN
            } else {
                VehicleEquipmentMask.UNKNOWN
            }
            LiveVehicle(
                vehicleId = vpVehicleId,
                label = vpVehicleLabel,
                tripId = rawTripId,
                routeId = vp.trip?.route_id,
                latitude = pos.latitude.toDouble(),
                longitude = pos.longitude.toDouble(),
                bearing = pos.bearing,
                timestampEpochSec = vp.timestamp,
                currentStopId = vp.stop_id,
                currentStopSequence = vp.current_stop_sequence,
                directionId = vp.trip?.direction_id,
                speedMps = pos.speed,
                resolvedTripIdxKey = resolvedIdxKey,
                inferredDelaySeconds = inferredDelay,
                vehicleNumber = vpVehicleNumber,
                equipmentMask = vpEquipmentMask
            )
        }.also {
            if (lastVehicleTripBinding.size > 2048) {
                lastVehicleTripBinding.entries.removeIf { (_, v) ->
                    nowFetchMs - v.third > VEHICLE_TRIP_BINDING_TTL_MS
                }
            }
        }
    }

    /**
     * Проверяет, актуальны ли данные GTFS-RT (статус `Live` и последний успешный пакет получен <= 90 с назад).
     * В офлайне или при устаревании возвращает `false`, переводя расчёт на статическое расписание GTFS.
     */
    fun isRealtimeFresh(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (_status.value !is RealtimeStatus.Live) return false
        val ts = _lastUpdatedTimestamp.value
        if (ts <= 0L) return false
        return (nowEpochMs - ts) <= REALTIME_STALE_TIMEOUT_MS
    }

    /**
     * Возвращает актуальный снимок задержек GTFS-RT или пустую карту, если устройство офлайн / RT устарел.
     */
    fun activeTripDelaysSnapshot(nowEpochMs: Long = System.currentTimeMillis()): Map<String, Int> =
        if (isRealtimeFresh(nowEpochMs)) tripDelaysSec else emptyMap()

    /**
     * Сбрасывает устаревшие RT-задержки (`delay = 0`), не удаляя последнюю точку транспорта для офлайн-карты.
     */
    fun clearStaleDelays() {
        tripDelaysSec.clear()
        tripUpdates.clear()
        coreTripUpdates.clear()
        binaryStore?.let { store ->
            store.beginBackgroundDelayUpdate()
            store.commitBackgroundDelayUpdate(emptyMap())
        }
    }

    /**
     * Точечный поиск задержки для конкретного рейса и остановки посадки ([stopId] / [stopSequence]).
     * Возвращает `null`, если рейс отсутствует в живом потоке GTFS-RT либо RT-данные устарели / офлайн.
     */
    fun getDelayForStop(
        tripId: String?,
        stopId: String? = null,
        stopSequence: Int? = null
    ): Int? {
        if (tripId.isNullOrBlank()) return null
        if (!isRealtimeFresh()) return null
        val lookupId = stripSchedulePrefixes(tripId)
        val rawDelay: Int = run {
            val update = tripUpdates[tripId] ?: tripUpdates[lookupId] ?: run {
                val core = lookupId.substringAfter('_', "")
                if (core.isNotEmpty()) coreTripUpdates[core] else null
            }
            if (update != null) {
                update.resolveDelayForStop(stopId = stopId, stopSequence = stopSequence)?.let { return@run it }
            }
            tripDelaysSec[tripId]?.let { return@run it }
            tripDelaysSec[lookupId]?.let { return@run it }
            val core = lookupId.substringAfter('_', "")
            if (core.isNotEmpty()) {
                tripDelaysSec.entries.firstOrNull {
                    stripSchedulePrefixes(it.key).substringAfter('_', "") == core
                }?.let { return@run it.value }
            }
            return null
        }

        if (rawDelay >= 0) return rawDelay
        // На конечной отправления (stop_sequence == 1) или до планового времени старта рейса
        // транспорт стоит на отстое и не может считаться идущим «przed czasem».
        if (stopSequence != null && stopSequence <= 1) return 0
        val store = binaryStore
        if (store != null) {
            val idx = if (tripId.startsWith(MmapRaptorSchedule.TRIP_IDX_PREFIX)) {
                tripId.removePrefix(MmapRaptorSchedule.TRIP_IDX_PREFIX).toIntOrNull() ?: -1
            } else {
                store.findTripIndexByGtfsId(lookupId)
            }
            if (idx >= 0) {
                val nowSec = Instant.now().atZone(WARSAW_ZONE).toLocalTime().toSecondOfDay()
                if (isBeforeScheduledTripStart(store.tripFirstDepartureSec(idx), nowSec)) {
                    return 0
                }
            }
        }
        return rawDelay
    }

    fun getDelaySeconds(tripId: String): Int = getDelayForStop(tripId) ?: 0

    /**
     * Возвращает актуальную телеметрию (бортовой номер + битовую маску оснащения)
     * для назначенного на рейс [tripId] борта — объединяя `VehiclePositions` и `TripUpdates`
     * с O(1) дозапросом из [VehicleDictionaryRepository].
     */
    fun getVehicleTelemetryForTrip(
        tripId: String?,
        isTram: Boolean = false
    ): VehicleTelemetry? {
        if (tripId.isNullOrBlank()) return null
        val lookupId = stripSchedulePrefixes(tripId)

        // 1. Сначала ищем живой борт из VehiclePositions
        val matchedVehicle = _vehicles.value.firstOrNull { v ->
            val vTrip = v.tripId?.let(::stripSchedulePrefixes)
            v.tripId == tripId || vTrip == lookupId || v.resolvedTripIdxKey == tripId
        }
        if (matchedVehicle != null) {
            val num = matchedVehicle.vehicleNumber
                ?: VehicleEquipmentMask.extractVehicleNumber(matchedVehicle.vehicleId, matchedVehicle.label)
            val mask = when {
                num != null -> {
                    val liveMask = vehicleDictionaryRepository?.lookupMask(num) ?: VehicleEquipmentMask.UNKNOWN
                    if (VehicleEquipmentMask.isKnown(liveMask)) liveMask else matchedVehicle.equipmentMask
                }
                else -> matchedVehicle.equipmentMask
            }
            if (num != null || VehicleEquipmentMask.isKnown(mask)) {
                return VehicleTelemetry(
                    vehicleNumber = num,
                    equipmentMask = mask,
                    isTram = isTram || (num != null && VehicleEquipmentMask.isTramFleetNumber(num))
                )
            }
        }

        // 2. Если позиции нет — проверяем назначенный борт из TripUpdates
        val update = tripUpdates[tripId] ?: tripUpdates[lookupId] ?: run {
            val core = lookupId.substringAfter('_', "")
            if (core.isNotEmpty()) coreTripUpdates[core] else null
        }
        val tuNum = update?.vehicleNumber
        if (tuNum != null) {
            val freshMask = vehicleDictionaryRepository?.lookupMask(tuNum) ?: VehicleEquipmentMask.UNKNOWN
            val mask = if (VehicleEquipmentMask.isKnown(freshMask)) freshMask else update.equipmentMask
            return VehicleTelemetry(
                vehicleNumber = tuNum,
                equipmentMask = mask,
                isTram = isTram || VehicleEquipmentMask.isTramFleetNumber(tuNum)
            )
        }
        return null
    }

    /**
     * O(1) определение битовой маски оснащения по [LiveVehicle] (с актуализацией из словаря).
     */
    fun resolveTelemetryForVehicle(vehicle: LiveVehicle, isTramHint: Boolean? = null): VehicleTelemetry {
        val num = vehicle.vehicleNumber
            ?: VehicleEquipmentMask.extractVehicleNumber(vehicle.vehicleId, vehicle.label)
        val freshMask = if (num != null) {
            vehicleDictionaryRepository?.lookupMask(num) ?: VehicleEquipmentMask.UNKNOWN
        } else {
            VehicleEquipmentMask.UNKNOWN
        }
        val mask = if (VehicleEquipmentMask.isKnown(freshMask)) freshMask else vehicle.equipmentMask
        return VehicleTelemetry(
            vehicleNumber = num,
            equipmentMask = mask,
            isTram = isTramHint ?: (num != null && VehicleEquipmentMask.isTramFleetNumber(num))
        )
    }

    fun isTripTracked(tripId: String): Boolean {
        val lookupId = stripSchedulePrefixes(tripId)
        if (tripUpdates.containsKey(lookupId) || tripDelaysSec.containsKey(lookupId) ||
            tripUpdates.containsKey(tripId) || tripDelaysSec.containsKey(tripId)
        ) {
            return true
        }
        val core = lookupId.substringAfter('_', "")
        return core.isNotEmpty() && coreTripUpdates.containsKey(core)
    }

    companion object {
        private val WARSAW_ZONE: ZoneId = ZoneId.of("Europe/Warsaw")

        /** Порог устаревания GTFS-RT (90 с): старше этого окна расчёт принудительно падает на статическое расписание. */
        const val REALTIME_STALE_TIMEOUT_MS: Long = 90_000L

        /** Порог скрытия устаревших маркеров транспорта на офлайн-карте (4 мин после последнего обновления). */
        const val OFFLINE_MAP_VEHICLE_HIDE_TIMEOUT_MS: Long = 4 * 60_000L

        /** Единая проверка свежести RT-потока для UI и ViewModel. */
        fun isRealtimeFresh(
            status: RealtimeStatus,
            lastUpdatedEpochMs: Long,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (status !is RealtimeStatus.Live) return false
            if (lastUpdatedEpochMs <= 0L) return false
            return (nowEpochMs - lastUpdatedEpochMs) <= REALTIME_STALE_TIMEOUT_MS
        }

        /**
         * Вычисляет задержку повторного опроса после сбоя сети:
         * 1-й сбой → 2 с, 2-й → 4 с, 3-й → 8 с, далее обычный интервал (не меньше 10 с).
         */
        fun retryDelayMsForFailure(consecutiveFailures: Int, normalIntervalMs: Long): Long {
            val baseInterval = normalIntervalMs.coerceAtLeast(10_000L)
            return when (consecutiveFailures) {
                1 -> 2_000L
                2 -> 4_000L
                3 -> 8_000L
                else -> baseInterval
            }.coerceAtMost(baseInterval)
        }

        /**
         * Определяет, можно ли ещё показывать маркеры транспорта на карте:
         * в онлайне — всегда при свежем RT; в офлайне — только в течение 4 минут после последнего обновления.
         */
        fun shouldShowMapVehicles(
            status: RealtimeStatus,
            lastUpdatedEpochMs: Long,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (isRealtimeFresh(status, lastUpdatedEpochMs, nowEpochMs)) return true
            if (lastUpdatedEpochMs <= 0L) return false
            return (nowEpochMs - lastUpdatedEpochMs) <= OFFLINE_MAP_VEHICLE_HIDE_TIMEOUT_MS
        }

        /**
         * Вычисляет фактическое отставание транспорта (`timestamp - плановое время ближайшей остановки`)
         * по [RaptorBinaryStore], когда `TripUpdates` не содержит поля `delay`.
         */
        fun inferVehicleDelayFromSchedule(
            store: RaptorBinaryStore,
            tripIdx: Int,
            stopSequence: Int?,
            timestampEpochSec: Long?
        ): Int? {
            if (tripIdx < 0 || stopSequence == null || timestampEpochSec == null || timestampEpochSec <= 0L) return null
            val patternIdx = store.tripPatternIdx(tripIdx)
            val stopCount = store.patternStopCount(patternIdx)
            if (stopCount <= 0) return null
            val pos = (stopSequence - 1).coerceIn(0, stopCount - 1)
            val schedSec = store.tripDepartureSec(tripIdx, pos)
            val localTime = Instant.ofEpochSecond(timestampEpochSec).atZone(WARSAW_ZONE).toLocalTime()
            var vehicleSec = localTime.toSecondOfDay()
            if (schedSec >= 86_400 && vehicleSec < 18_000) {
                vehicleSec += 86_400
            }
            val diff = vehicleSec - schedSec
            // На начальной конечной (stopSequence <= 1) транспорт стоит в отстое до старта — отрицательная задержка запрещена
            val minDiff = if (stopSequence <= 1) 0 else -MAX_INFERRED_EARLY_SEC
            return if (diff in minDiff..(45 * 60)) diff else null
        }

        fun stripSchedulePrefixes(id: String): String {
            var current = TransitGraphBuilder.stripOvernightPrefix(id)
            while (true) {
                current = when {
                    current.startsWith("cur_") -> current.removePrefix("cur_")
                    current.startsWith("next_") -> current.removePrefix("next_")
                    else -> return current
                }
            }
        }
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
         * Время удержания привязки `vehicleId -> tripId` при временном обнулении `trip_id`
         * в `VehiclePositions` в момент проезда/переключения остановки (90 сек).
         */
        const val VEHICLE_TRIP_BINDING_TTL_MS: Long = 90_000L

        /** Максимальное реалистичное опережение графика на линии (5 мин = 300 с). Всё, что раньше (`< -300 с`), — отстой на конечной / артефакт трекера. */
        const val MAX_REASONABLE_EARLY_SEC: Int = 5 * 60
        /** Максимальное допустимое опоздание из GTFS-RT (3 часа). */
        const val MAX_REASONABLE_DELAY_SEC: Int = 180 * 60
        /** Максимальное опережение, вычисляемое по GPS-позиции на промежуточных остановках (5 мин = 300 с). */
        const val MAX_INFERRED_EARLY_SEC: Int = 5 * 60

        /**
         * Проверяет, находится ли текущее время [nowSecOfDay] раньше планового отправления рейса
         * с начальной конечной остановки ([firstDepartureSec]).
         * В этом состоянии транспорт находится на отстое (pętla) и не может идти «przed czasem».
         */
        fun isBeforeScheduledTripStart(firstDepartureSec: Int, nowSecOfDay: Int): Boolean {
            if (firstDepartureSec <= 0) return false
            var effectiveNowSec = nowSecOfDay
            if (firstDepartureSec >= 86_400 && effectiveNowSec < 5 * 3600) {
                effectiveNowSec += 86_400
            }
            // Защита от перехода через полночь для вечерних рейсов (напр. now=23:55, firstDep=00:05)
            val delta = firstDepartureSec - effectiveNowSec
            return delta in 1..(12 * 3600)
        }

        /**
         * Сохраняет знаковое целое значение `delay` из `TripUpdate` / `StopTimeEvent`
         * (включая реальные отрицательные значения «przed czasem», `-300..-1` с).
         * Аномальные отрицательные выбросы (`< -5 мин`, характерные для автобусов на конечной)
         * сбрасываются в `0`, а не обрезаются в ложные `-15 мин`.
         */
        fun normalizeSignedDelay(rawDelaySec: Int): Int = when {
            rawDelaySec < -MAX_REASONABLE_EARLY_SEC -> 0
            rawDelaySec > MAX_REASONABLE_DELAY_SEC -> MAX_REASONABLE_DELAY_SEC
            else -> rawDelaySec
        }

        /**
         * Выбирает итоговую задержку рейса: учитывает как положительные (`> 0`), так и отрицательные (`< 0`) значения.
         */
        fun selectFallbackTripDelay(
            tripLevelDelaySec: Int?,
            stopEntries: List<StopTimeDelayEntry>
        ): Int = when {
            tripLevelDelaySec != null && tripLevelDelaySec != 0 -> tripLevelDelaySec
            stopEntries.isNotEmpty() -> stopEntries.last().delaySeconds
            else -> tripLevelDelaySec ?: 0
        }

        /**
         * Извлекает знаковый [TripRealtimeUpdate] и общую задержку напрямую из Protobuf [pl.poznan.pyrtransit.gtfsrt.TripUpdate].
         * Если рейс ещё не дошёл до планового старта с конечной ([isBeforeScheduledTripStart]) или остановка — начальная (`stop_sequence == 1`),
         * отрицательные задержки (`< 0`) подавляются в `0`, чтобы транспорт на конечной не отображался как «przed czasem».
         */
        fun extractTripUpdateDelays(
            tu: pl.poznan.pyrtransit.gtfsrt.TripUpdate,
            prevUpdate: TripRealtimeUpdate? = null,
            prevTripDelay: Int? = null,
            isBeforeScheduledTripStart: Boolean = false
        ): Triple<List<StopTimeDelayEntry>, Int, Int?> {
            val stopEntries = ArrayList<StopTimeDelayEntry>(tu.stop_time_update.size)
            for (stu in tu.stop_time_update) {
                val rawStuDelay = stu.departure?.delay ?: stu.arrival?.delay ?: continue
                val baseNorm = normalizeSignedDelay(rawStuDelay)
                val isOriginStop = stu.stop_sequence != null && stu.stop_sequence <= 1
                val normalizedDelay = if (isBeforeScheduledTripStart || isOriginStop) {
                    baseNorm.coerceAtLeast(0)
                } else {
                    baseNorm
                }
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
            val rawTripLevelDelay = tu.delay?.let(::normalizeSignedDelay)?.let { d ->
                if (isBeforeScheduledTripStart) d.coerceAtLeast(0) else d
            }
            val rawFallbackDelay = selectFallbackTripDelay(
                tripLevelDelaySec = rawTripLevelDelay,
                stopEntries = stopEntries
            ).let { d ->
                if (isBeforeScheduledTripStart) d.coerceAtLeast(0) else d
            }
            val stabilizedTripDelay = applyDelayHysteresis(
                previousDelaySec = prevTripDelay,
                incomingDelaySec = rawFallbackDelay
            ).let { d ->
                if (isBeforeScheduledTripStart) d.coerceAtLeast(0) else d
            }
            val stabilizedTripLevel = rawTripLevelDelay?.let {
                applyDelayHysteresis(prevUpdate?.tripDelaySeconds ?: prevTripDelay, it)
            }?.let { d ->
                if (isBeforeScheduledTripStart) d.coerceAtLeast(0) else d
            }
            return Triple(stopEntries, stabilizedTripDelay, stabilizedTripLevel)
        }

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
