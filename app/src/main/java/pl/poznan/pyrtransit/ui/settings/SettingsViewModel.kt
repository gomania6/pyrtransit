package pl.poznan.pyrtransit.ui.settings

import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.data.gtfs.RailSource
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.WalkingPace
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import pl.poznan.pyrtransit.domain.routing.RouteTimeline
import pl.poznan.pyrtransit.domain.routing.RouteTimelineSnapshot
import pl.poznan.pyrtransit.domain.routing.ScheduleSlotKind
import pl.poznan.pyrtransit.domain.routing.ScheduleSlotStatus
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.time.format.DateTimeFormatter
import java.util.Locale

@Immutable
data class StorageStatusInfo(
    val stopsCount: Int = 0,
    val tripsCount: Int = 0,
    val buildDate: String = "",
    val feedVersion: String = "",
    val railSource: RailSource? = null,
    val currentSlotDateRange: String? = null,
    val prevSlotDateRange: String? = null,
    val activeSlotForToday: ScheduleSlotKind? = null,
    val hasAnyHybridSlot: Boolean = false,
    val mapSizeMb: String? = null,
    val mapUpdatedDate: String = "",
    val scheduleSizeMb: String = "0.0",
    val cacheSizeMb: String = "0.0",
    val totalStorageMb: String = "0.0",
    val isRebuildingCache: Boolean = false,
    val cacheRebuiltNotice: Boolean = false,
    val vehicleDictionaryCount: Int = 0,
    val salesPointsCount: Int = 0
)

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val transitGraphRepository: TransitGraphRepository,
    private val mapDownloader: MapDownloader,
    private val vehicleDictionaryRepository: VehicleDictionaryRepository,
    private val salesPointsRepository: SalesPointsRepository
) : ViewModel() {

    val routeSearchCount = preferencesRepository.routeSearchCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val appSettings: StateFlow<AppSettings> = preferencesRepository.appSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val recentTimelines: StateFlow<List<RouteTimelineSnapshot>> = RouteTimeline.recentHistory

    private val _storageStatus = MutableStateFlow(StorageStatusInfo())
    val storageStatus: StateFlow<StorageStatusInfo> = _storageStatus.asStateFlow()

    init {
        refreshStorageInfo()
        viewModelScope.launch {
            transitGraphRepository.localScheduleStatus.collect { status ->
                if (status != null) {
                    refreshStorageInfo()
                }
            }
        }
    }

    fun refreshStorageInfo() {
        viewModelScope.launch {
            val status = suspendRunCatching { transitGraphRepository.verifyLocalScheduleStatus() }.getOrNull()
            if (status?.isReady == true) {
                suspendRunCatching {
                    preferencesRepository.syncLocalSchedulePresenceIfNeeded(
                        dbLastModifiedMs = transitGraphRepository.getDatabaseLastModifiedMs()
                    )
                }
            }
            val (stops, trips) = if (status?.isReady == true) {
                suspendRunCatching { transitGraphRepository.getDatabaseCounts() }
                    .getOrDefault(0 to 0)
            } else {
                0 to 0
            }
            val meta = suspendRunCatching { preferencesRepository.getSyncMetadata() }.getOrNull()
            val dbModMs = transitGraphRepository.getDatabaseLastModifiedMs()
            val buildDate = meta?.prebuiltBuildDate?.takeIf { it.isNotBlank() }?.take(10)
                ?: meta?.lastModified?.takeIf { it.isNotBlank() }?.take(16)
                ?: if (status?.dbFileExists == true && dbModMs > 0L) {
                    java.time.Instant.ofEpochMilli(dbModMs)
                        .atZone(TransitTime.WARSAW_ZONE)
                        .toLocalDate()
                        .toString()
                } else {
                    "—"
                }
            val feedVersion = meta?.feedVersion.orEmpty()
            val mapFile = mapDownloader.getLocalMapFile()
            val validMap = suspendRunCatching { mapDownloader.isMapDownloaded() }.getOrDefault(false)
            val mapMb = if (validMap) {
                String.format(Locale.US, "%.1f", mapFile.length() / (1024.0 * 1024.0))
            } else {
                null
            }
            val mapDate = if (!validMap) "—" else meta?.mapUpdatedDate?.take(10)?.ifBlank { null }
                ?: if (mapFile.exists() && mapFile.length() > 0L) {
                    java.time.Instant.ofEpochMilli(mapFile.lastModified())
                        .atZone(TransitTime.WARSAW_ZONE)
                        .toLocalDate()
                        .toString()
                } else {
                    "—"
                }
            val dualSlot = suspendRunCatching { transitGraphRepository.getDualSlotStatus() }.getOrNull()
            val currentRange = dualSlot?.currentSlot?.let(::formatSlotDateRange)
            val prevRange = dualSlot?.prevSlot?.let(::formatSlotDateRange)
            val hasAnyHybrid = (dualSlot?.currentSlot?.isPresent == true) || (dualSlot?.prevSlot?.isPresent == true)

            val breakdown = suspendRunCatching { transitGraphRepository.getStorageBreakdown() }.getOrNull()
            val schedMb = String.format(Locale.US, "%.1f", (breakdown?.scheduleBytes ?: 0L) / (1024.0 * 1024.0))
            val cacheMb = String.format(Locale.US, "%.1f", (breakdown?.cacheBytes ?: 0L) / (1024.0 * 1024.0))
            val totalMb = String.format(Locale.US, "%.1f", (breakdown?.totalBytes ?: 0L) / (1024.0 * 1024.0))
            _storageStatus.update {
                it.copy(
                    stopsCount = stops,
                    tripsCount = trips,
                    buildDate = buildDate,
                    feedVersion = feedVersion,
                    railSource = meta?.railSourceJson?.let {
                        suspendRunCatching { kotlinx.serialization.json.Json.decodeFromString(RailSource.serializer(), it) }.getOrNull()
                    },
                    currentSlotDateRange = currentRange,
                    prevSlotDateRange = prevRange,
                    activeSlotForToday = dualSlot?.activeSlotForToday,
                    hasAnyHybridSlot = hasAnyHybrid,
                    mapSizeMb = mapMb,
                    mapUpdatedDate = mapDate,
                    scheduleSizeMb = schedMb,
                    cacheSizeMb = cacheMb,
                    totalStorageMb = totalMb,
                    vehicleDictionaryCount = vehicleDictionaryRepository.getLoadedCount(),
                    salesPointsCount = salesPointsRepository.salesPoints.value.size
                )
            }
        }
    }

    private fun formatSlotDateRange(slot: ScheduleSlotStatus): String? {
        if (!slot.isPresent || !slot.isValid) return null
        val start = slot.startDate ?: return null
        val end = slot.endDate ?: start
        return "${start.format(SLOT_DATE_FMT)} – ${end.format(SLOT_DATE_FMT)}"
    }

    companion object {
        private val SLOT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { preferencesRepository.setLanguage(language) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setPowerTrackingMode(mode: PowerTrackingMode) {
        viewModelScope.launch { preferencesRepository.setPowerTrackingMode(mode) }
    }

    fun setVisualStyle(style: AppVisualStyle) {
        viewModelScope.launch { preferencesRepository.setVisualStyle(style) }
    }

    fun setRoutePreference(pref: RoutePreference) {
        viewModelScope.launch { preferencesRepository.setRoutePreference(pref) }
    }

    fun setAvoidTransfers(avoid: Boolean) {
        viewModelScope.launch { preferencesRepository.setAvoidTransfers(avoid) }
    }

    fun toggleTransportMode(mode: TransportMode) {
        viewModelScope.launch { preferencesRepository.toggleTransportMode(mode) }
    }

    fun setPreferredTransport(mode: TransportMode?) {
        viewModelScope.launch { preferencesRepository.setPreferredTransport(mode) }
    }

    fun addExcludedLine(line: String) {
        viewModelScope.launch { preferencesRepository.addExcludedLine(line) }
    }

    fun removeExcludedLine(line: String) {
        viewModelScope.launch { preferencesRepository.removeExcludedLine(line) }
    }

    fun addPreferredLine(line: String) {
        viewModelScope.launch { preferencesRepository.addPreferredLine(line) }
    }

    fun removePreferredLine(line: String) {
        viewModelScope.launch { preferencesRepository.removePreferredLine(line) }
    }

    fun toggleExcludedZone(zone: String) {
        viewModelScope.launch { preferencesRepository.toggleExcludedZone(zone) }
    }

    fun toggleExcludedAgency(agencyKey: String) {
        viewModelScope.launch { preferencesRepository.toggleExcludedAgency(agencyKey) }
    }

    fun clearExcludedAgencies() {
        viewModelScope.launch { preferencesRepository.clearExcludedAgencies() }
    }

    fun setLowFloorOnly(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setLowFloorOnly(enabled) }
    }

    fun setMinTransferMinutes(minutes: Int) {
        viewModelScope.launch { preferencesRepository.setMinTransferMinutes(minutes) }
    }

    fun setAllowRiskyTransfers(allow: Boolean) {
        viewModelScope.launch { preferencesRepository.setAllowRiskyTransfers(allow) }
    }

    fun setUlgowyTicket(isUlgowy: Boolean) {
        viewModelScope.launch { preferencesRepository.setUlgowyTicket(isUlgowy) }
    }

    fun setWalkingPace(pace: WalkingPace) {
        viewModelScope.launch { preferencesRepository.setWalkingPace(pace) }
    }

    fun setMaxOriginWalkMeters(meters: Int) {
        viewModelScope.launch { preferencesRepository.setMaxOriginWalkMeters(meters) }
    }

    fun setMaxAccessWalkMinutes(minutes: Int) {
        viewModelScope.launch { preferencesRepository.setMaxAccessWalkMinutes(minutes) }
    }

    fun setConsiderRushHourTraffic(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setConsiderRushHourTraffic(enabled) }
    }

    fun setRealtimePollIntervalSec(seconds: Int) {
        viewModelScope.launch { preferencesRepository.setRealtimePollIntervalSec(seconds) }
    }

    fun setAutoUpdateSchedule(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoUpdateSchedule(enabled) }
    }

    fun setAutoUpdateWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoUpdateWifiOnly(wifiOnly) }
    }

    fun setDeveloperModeEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDeveloperModeEnabled(enabled) }
    }

    fun clearSessionRouteCache() {
        transitGraphRepository.routeCache.invalidateAll()
    }

    fun setShowMapLandmarks(show: Boolean) {
        viewModelScope.launch { preferencesRepository.setShowMapLandmarks(show) }
    }

    fun setMapMaxFps(fps: Int) {
        viewModelScope.launch { preferencesRepository.setMapMaxFps(fps) }
    }

    fun setHighAccuracyGps(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setHighAccuracyGps(enabled) }
    }

    fun setTripExitAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setTripExitAlertsEnabled(enabled) }
    }

    fun setTripExitVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setTripExitVibrationEnabled(enabled) }
    }

    fun setTripMirrorToSmartwatch(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setTripMirrorToSmartwatch(enabled) }
    }

    fun setTripAlertStopsBefore(stops: Int) {
        viewModelScope.launch { preferencesRepository.setTripAlertStopsBefore(stops) }
    }

    fun rebuildGraphCache() {
        viewModelScope.launch {
            _storageStatus.update { it.copy(isRebuildingCache = true, cacheRebuiltNotice = false) }
            suspendRunCatching { transitGraphRepository.clearGraphCachesAndReload() }
            refreshStorageInfo()
            _storageStatus.update { it.copy(isRebuildingCache = false, cacheRebuiltNotice = true) }
        }
    }

    fun resetTripSettings() {
        viewModelScope.launch { preferencesRepository.resetTripSettings() }
    }
}
