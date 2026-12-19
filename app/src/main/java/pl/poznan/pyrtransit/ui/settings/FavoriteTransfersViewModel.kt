package pl.poznan.pyrtransit.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.StrictLocationResult
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.PlatformLineDirection
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

@Immutable
data class TransferWalkPreview(
    val distanceMeters: Int,
    val walkDurationSec: Int,
    val polyline: List<Pair<Double, Double>>
)

class FavoriteTransfersViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val transitGraphRepository: TransitGraphRepository,
    private val pedestrianRouter: PedestrianRouter,
    private val mapDownloader: MapDownloader,
    private val locationProvider: LocationProvider
) : ViewModel() {

    val transfers: StateFlow<List<CustomTransfer>> = preferencesRepository.customTransfers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _platforms = MutableStateFlow<List<StopPlatformInfo>>(emptyList())
    val platforms: StateFlow<List<StopPlatformInfo>> = _platforms.asStateFlow()

    private val _isLoadingPlatforms = MutableStateFlow(false)
    val isLoadingPlatforms: StateFlow<Boolean> = _isLoadingPlatforms.asStateFlow()

    fun getLocalMapFile(): File? =
        mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }

    fun ensurePlatformsLoaded() {
        if (_platforms.value.isNotEmpty() || _isLoadingPlatforms.value) return
        viewModelScope.launch {
            _isLoadingPlatforms.value = true
            val loaded = suspendRunCatching { transitGraphRepository.getAllStopPlatforms() }
                .getOrDefault(emptyList())
            _platforms.value = loaded
            _isLoadingPlatforms.value = false
        }
    }

    suspend fun fetchCurrentGpsPair(): Pair<Double, Double>? {
        val loc = (locationProvider.getStrictCurrentLocation() as? StrictLocationResult.Success)?.location
        return loc?.let { it.latitude to it.longitude }
    }

    /** Считает пешую дистанцию, трассу и время перехода между платформами. */
    suspend fun computeWalkPreview(
        from: StopPlatformInfo,
        to: StopPlatformInfo
    ): TransferWalkPreview = withContext(Dispatchers.Default) {
        val routed = pedestrianRouter.routeFastSync(
            fromLat = from.latitude,
            fromLon = from.longitude,
            toLat = to.latitude,
            toLon = to.longitude,
            walkingSpeedMps = CustomTransfer.WALK_SPEED_MPS,
            isSameStopPlatformChange = from.stopName.equals(to.stopName, ignoreCase = true)
        )
        val distanceMeters = if (routed.isFromRoadGraph && routed.distanceMeters > 0) {
            routed.distanceMeters
        } else {
            GeoUtils.haversineMeters(from.latitude, from.longitude, to.latitude, to.longitude)
                .roundToInt()
                .coerceAtLeast(1)
        }
        val walkDurationSec = CustomTransfer.computeWalkDurationSec(distanceMeters.toDouble())
        val polyline = routed.points.takeIf { it.size >= 2 }
            ?: listOf(from.latitude to from.longitude, to.latitude to to.longitude)
        TransferWalkPreview(
            distanceMeters = distanceMeters,
            walkDurationSec = walkDurationSec,
            polyline = polyline
        )
    }

    fun saveCustomTransfer(
        fromPlatform: StopPlatformInfo,
        fromDirection: PlatformLineDirection?,
        toPlatform: StopPlatformInfo,
        toDirection: PlatformLineDirection?,
        walkDurationSec: Int
    ) {
        val entity = CustomTransfer(
            id = UUID.randomUUID().toString(),
            fromStopId = fromPlatform.stopId,
            fromStopName = fromPlatform.stopName,
            fromStopCode = fromPlatform.displayCode,
            fromRouteShortName = fromDirection?.routeShortName?.takeIf { it.isNotBlank() },
            fromHeadsign = fromDirection?.headsign?.takeIf { it.isNotBlank() },
            toStopId = toPlatform.stopId,
            toStopName = toPlatform.stopName,
            toStopCode = toPlatform.displayCode,
            toRouteShortName = toDirection?.routeShortName?.takeIf { it.isNotBlank() },
            toHeadsign = toDirection?.headsign?.takeIf { it.isNotBlank() },
            walkDurationSec = walkDurationSec.coerceAtLeast(CustomTransfer.WALK_BUFFER_SEC),
            isEnabled = true
        )
        viewModelScope.launch {
            preferencesRepository.addCustomTransfer(entity)
        }
    }

    fun toggleTransfer(id: String, enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setCustomTransferEnabled(id, enabled)
        }
    }

    fun removeTransfer(id: String) {
        viewModelScope.launch {
            preferencesRepository.removeCustomTransfer(id)
        }
    }
}
