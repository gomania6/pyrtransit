package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TripSettings
import java.time.LocalDate

data class LiveRouteStopPoint(
    val stopId: String,
    val stopName: String,
    val latitude: Double,
    val longitude: Double
)

data class VehicleRouteSnapshot(
    val routeShortName: String,
    val isTram: Boolean,
    val headsign: String,
    val shapeId: String,
    val stops: List<LiveRouteStopPoint>,
    val currentStopName: String?,
    val nextStopName: String?
)

data class TransitLegInsight(
    val alternativeLines: List<String> = emptyList(),
    val approxHeadwayMinutes: Int? = null
)

enum class TimetableDayType {
    TODAY,
    WEEKDAY,
    SATURDAY,
    SUNDAY
}

enum class StaticVariantKind {
    DETOUR_VIA,
    VARIANT_DESTINATION
}

@Immutable
data class StaticTimetableVariantNote(
    val code: String,
    val kind: StaticVariantKind,
    val targetLabel: String
)

@Immutable
data class StaticDepartureEntry(
    val departureTimeSec: Int,
    val isLowFloor: Boolean,
    val headsign: String,
    val variantCode: String? = null
)

@Immutable
data class StaticStopTimetable(
    val stopId: String,
    val stopName: String,
    val zoneId: String,
    val platformCode: String,
    val isTerminal: Boolean,
    val departures: List<StaticDepartureEntry>,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val isOptionalDetour: Boolean = false,
    val variantLegend: List<StaticTimetableVariantNote> = emptyList()
)

@Immutable
data class StaticDirectionTimetable(
    val directionId: Int,
    val headsign: String,
    val stops: List<StaticStopTimetable>,
    val routeShapePoints: List<Pair<Double, Double>> = emptyList(),
    val referenceStopPoints: List<Pair<Double, Double>> = emptyList()
)

data class ScheduleSlotStatus(
    val isPresent: Boolean,
    val isValid: Boolean,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val coversToday: Boolean = false
)

data class DualSlotStatusInfo(
    val currentSlot: ScheduleSlotStatus,
    val prevSlot: ScheduleSlotStatus,
    val activeSlotForToday: ScheduleSlotKind?
)

data class LocalScheduleStatus(
    val dbFileExists: Boolean,
    val dbFileSizeBytes: Long,
    val hasRows: Boolean,
    val maxValidDateYyyymmdd: Int?,
    val isCalendarCurrent: Boolean,
    val isReady: Boolean
)

data class CachedRouteResults(
    val request: RouteSearchRequest,
    val tripSettings: TripSettings,
    val journeys: List<TransitJourney>,
    val searchDurationMs: Long,
    val referenceNowSec: Int,
    val loadedDayOffset: Int,
    val maxDayOffset: Int,
    val noMoreEarlier: Boolean,
    val noMoreLater: Boolean,
    val originLat: Double,
    val originLon: Double,
    val gtfsGraphVersionHash: Long = 0L,
    val cachedAtEpochMs: Long = System.currentTimeMillis(),
    val realtimeFeedTimestampMs: Long = 0L,
    val containsRealtimeData: Boolean = false
)
