package pl.poznan.pyrtransit.data.realtime

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.model.VehicleTelemetry

sealed interface RealtimeStatus {
    /** Идёт первичное подключение к ZTM (не показываем ложную плашку «Нет интернета»). */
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
    /** Внутренний ключ `idx:<tripIdx>` из `RaptorBinaryStore` для строгого сопоставления с mmap-графом. */
    val resolvedTripIdxKey: String? = null,
    val inferredDelaySeconds: Int? = null,
    val vehicleNumber: Int? = null,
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
    val vehicleNumber: Int? = null,
    val equipmentMask: Short = VehicleEquipmentMask.UNKNOWN
) {
    /**
     * Ищет задержку для конкретной остановки ([stopId] или [stopSequence]).
     * Если точного `StopTimeUpdate` нет — использует последнее предшествующее обновление
     * по последовательности или общую задержку рейса [tripDelaySeconds].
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
            // В GTFS-RT задержка распространяется вперёд от последнего StopTimeUpdate с меньшим stop_sequence
            stopUpdates
                .filter { it.stopSequence != null && it.stopSequence <= stopSequence }
                .maxByOrNull { it.stopSequence ?: Int.MIN_VALUE }
                ?.let { return it.delaySeconds }
        }
        return tripDelaySeconds ?: stopUpdates.lastOrNull()?.delaySeconds
    }
}
