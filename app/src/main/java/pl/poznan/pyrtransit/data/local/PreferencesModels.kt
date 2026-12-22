package pl.poznan.pyrtransit.data.local

import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class QuickDestinationSlot {
    HOME,
    CENTER,
    WORK
}

@Immutable
@Serializable
data class SavedPlace(
    val title: String,
    val subtitle: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val stopId: String? = null,
    val customLabel: String? = null
) {
    val isAddress: Boolean
        get() = stopId.isNullOrBlank() && (latitude != 0.0 || longitude != 0.0)
}

@Immutable
data class QuickDestination(
    val slot: QuickDestinationSlot,
    val title: String = "",
    val stopId: String?,
    val stopName: String?,
    val savedPlace: SavedPlace? = null,
    val customLabel: String? = savedPlace?.customLabel
) {
    val displaySubtitle: String?
        get() = savedPlace?.title?.takeIf { it.isNotBlank() } ?: stopName
}

data class SyncMetadata(
    val etag: String?,
    val lastModified: String?,
    val archiveName: String?,
    val lastSyncEpochMs: Long,
    val prebuiltUiSha256: String? = null,
    val prebuiltDbSha256: String? = null,
    val railSourceJson: String? = null,
    val prebuiltBuildDate: String? = null,
    val feedVersion: String? = null,
    val mapVersion: String? = null,
    val mapSha256: String? = null,
    val mapUpdatedDate: String? = null,
    val pedestrianGraphSha256: String? = null,
    val addressesDbSha256: String? = null
)

@Immutable
@Serializable
data class TripHistoryEntry(
    val id: String,
    /** null означает текущую GPS-позицию. */
    val fromStopId: String? = null,
    val fromName: String? = null,
    val fromLat: Double? = null,
    val fromLon: Double? = null,
    val viaStopId: String? = null,
    val viaName: String? = null,
    val viaLat: Double? = null,
    val viaLon: Double? = null,
    val toStopId: String? = null,
    val toName: String,
    val toLat: Double = 0.0,
    val toLon: Double = 0.0,
    val timestampMs: Long = 0L,
    val viaPauseSec: Int = RouteSearchRequest.DEFAULT_VIA_PAUSE_SEC
)

internal fun RouteSearchRequest.toTripEntry(favorite: Boolean = false): TripHistoryEntry {
    val fromStopId = (from as? RouteEndpoint.Stop)?.group?.primaryStopId
    val viaStopId = (via as? RouteEndpoint.Stop)?.group?.primaryStopId
    val toStopId = (to as? RouteEndpoint.Stop)?.group?.primaryStopId
    // В избранном различаем одноимённые точки на карте. Старый формат ключей истории сохраняем.
    fun RouteEndpoint.key(): String = when (this) {
        is RouteEndpoint.Stop -> "stop:${group.primaryStopId}"
        is RouteEndpoint.Address -> "geo:$latitude,$longitude"
    }
    val key = if (favorite) {
        "${from?.key() ?: "GPS"}->${via?.key().orEmpty()}->${to.key()}"
    } else {
        val viaPart = if (via != null) "->${viaStopId ?: via?.displayName}" else ""
        "${fromStopId ?: from?.displayName ?: "GPS"}$viaPart->${toStopId ?: to.displayName}"
    }
    return TripHistoryEntry(
        id = key,
        fromStopId = fromStopId,
        fromName = from?.displayName,
        fromLat = from?.latitude,
        fromLon = from?.longitude,
        viaStopId = viaStopId,
        viaName = via?.displayName,
        viaLat = via?.latitude,
        viaLon = via?.longitude,
        toStopId = toStopId,
        toName = to.displayName,
        toLat = to.latitude,
        toLon = to.longitude,
        viaPauseSec = viaPauseSec,
        timestampMs = System.currentTimeMillis()
    )
}

@Serializable
enum class RecentPlaceType {
    STOP,
    ADDRESS
}

@Immutable
@Serializable
data class RecentPlace(
    val id: String,
    val type: RecentPlaceType,
    val title: String,
    val subtitle: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val stopId: String? = null,
    val zones: List<String> = listOf("A"),
    val platformCount: Int = 1,
    val isPoi: Boolean = false,
    val lastUsedTimestamp: Long = 0L,
    val useCount: Int = 1,
    val morningCount: Int = 0,
    val eveningCount: Int = 0
)

@Immutable
@Serializable
data class RecentStopEntry(
    val stopId: String,
    val displayName: String,
    val zones: List<String> = listOf("A"),
    val platformCount: Int = 1,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0
)

@Immutable
@Serializable
data class RecentTimetableLine(
    val routeId: String,
    val shortName: String
)
