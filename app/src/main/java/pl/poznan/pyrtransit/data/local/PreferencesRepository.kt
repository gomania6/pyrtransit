package pl.poznan.pyrtransit.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.domain.model.CustomTransfer
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.TripNotificationSettings
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.model.WalkingPace
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import java.time.LocalTime
import java.time.ZoneId

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "offdojade_prefs")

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
    /** Необязательное пользовательское имя плитки (если пользователь вручную переименовал стандартный слот). */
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
    /** null = GPS */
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
    val timestampMs: Long = 0L
)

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

class PreferencesRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val LAST_GTFS_ETAG = stringPreferencesKey("last_gtfs_etag")
        val LAST_GTFS_MODIFIED = stringPreferencesKey("last_gtfs_modified")
        val LAST_GTFS_ARCHIVE_NAME = stringPreferencesKey("last_gtfs_archive_name")
        val LAST_GTFS_SYNC_MS = longPreferencesKey("last_gtfs_sync_ms")
        val LAST_PREBUILT_UI_SHA256 = stringPreferencesKey("last_prebuilt_ui_sha256")
        val LAST_PREBUILT_SHA256 = stringPreferencesKey("last_prebuilt_sha256")
        val RAIL_SOURCE = stringPreferencesKey("rail_source")
        val LAST_PREBUILT_BUILD_DATE = stringPreferencesKey("last_prebuilt_build_date")
        val LAST_FEED_VERSION = stringPreferencesKey("last_feed_version")
        val LAST_MAP_VERSION = stringPreferencesKey("last_map_version")
        val LAST_MAP_SHA256 = stringPreferencesKey("last_map_sha256")
        val LAST_MAP_UPDATED_DATE = stringPreferencesKey("last_map_updated_date")
        val LAST_PEDESTRIAN_SHA256 = stringPreferencesKey("last_pedestrian_sha256")
        val LAST_ADDRESSES_SHA256 = stringPreferencesKey("last_addresses_sha256")

        val HOME_STOP_ID = stringPreferencesKey("home_stop_id")
        val HOME_STOP_NAME = stringPreferencesKey("home_stop_name")
        val HOME_PLACE_JSON = stringPreferencesKey("home_place_json")
        val CENTER_STOP_ID = stringPreferencesKey("center_stop_id")
        val CENTER_STOP_NAME = stringPreferencesKey("center_stop_name")
        val CENTER_PLACE_JSON = stringPreferencesKey("center_place_json")
        val WORK_STOP_ID = stringPreferencesKey("work_stop_id")
        val WORK_STOP_NAME = stringPreferencesKey("work_stop_name")
        val WORK_PLACE_JSON = stringPreferencesKey("work_place_json")
        val CUSTOM_SAVED_PLACES_JSON = stringPreferencesKey("custom_saved_places_json")

        val FAVORITE_STOP_IDS = stringSetPreferencesKey("favorite_stop_ids")

        // App & Trip Settings
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VISUAL_STYLE = stringPreferencesKey("visual_style")
        val ROUTE_PREFERENCE = stringPreferencesKey("route_preference")
        val AVOID_TRANSFERS = booleanPreferencesKey("avoid_transfers")
        val ENABLED_TRANSPORT_MODES = stringSetPreferencesKey("enabled_transport_modes")
        val EXCLUDE_BUSES = booleanPreferencesKey("exclude_buses")
        val EXCLUDED_LINES = stringSetPreferencesKey("excluded_lines")
        val PREFERRED_LINES = stringSetPreferencesKey("preferred_lines")
        val EXCLUDED_ZONES = stringSetPreferencesKey("excluded_zones")
        val EXCLUDED_AGENCIES = stringSetPreferencesKey("excluded_agencies")
        val LOW_FLOOR_ONLY = booleanPreferencesKey("low_floor_only")
        val MIN_TRANSFER_MINUTES = intPreferencesKey("min_transfer_minutes")
        val ALLOW_RISKY_TRANSFERS = booleanPreferencesKey("allow_risky_transfers")
        val IS_ULGOWY_TICKET = booleanPreferencesKey("is_ulgowy_ticket")
        val WALKING_PACE = stringPreferencesKey("walking_pace")
        val MAX_ORIGIN_WALK_METERS = intPreferencesKey("max_origin_walk_meters")
        val MAX_ACCESS_WALK_MINUTES = intPreferencesKey("max_access_walk_minutes")
        val CONSIDER_RUSH_HOUR_TRAFFIC = booleanPreferencesKey("consider_rush_hour_traffic")
        val REALTIME_POLL_INTERVAL_SEC = intPreferencesKey("realtime_poll_interval_sec")
        val AUTO_UPDATE_SCHEDULE = booleanPreferencesKey("auto_update_schedule")
        val AUTO_UPDATE_WIFI_ONLY = booleanPreferencesKey("auto_update_wifi_only")
        val SHOW_MAP_LANDMARKS = booleanPreferencesKey("show_map_landmarks")
        val MAP_MAX_FPS = intPreferencesKey("map_max_fps")
        val HIGH_ACCURACY_GPS = booleanPreferencesKey("high_accuracy_gps")
        val POWER_TRACKING_MODE = stringPreferencesKey("power_tracking_mode")
        val BATTERY_OPT_PROMPT_SHOWN = booleanPreferencesKey("battery_opt_prompt_shown")
        val DEVELOPER_MODE_ENABLED = booleanPreferencesKey("developer_mode_enabled")

        // Trip Notification Settings
        val TRIP_EXIT_ALERTS_ENABLED = booleanPreferencesKey("trip_exit_alerts_enabled")
        val TRIP_EXIT_VIBRATION_ENABLED = booleanPreferencesKey("trip_exit_vibration_enabled")
        val TRIP_MIRROR_TO_SMARTWATCH = booleanPreferencesKey("trip_mirror_to_smartwatch")
        val TRIP_ALERT_STOPS_BEFORE = intPreferencesKey("trip_alert_stops_before")

        // History
        val TRIP_HISTORY_JSON = stringPreferencesKey("trip_history_json")
        val RECENT_STOPS_JSON = stringPreferencesKey("recent_stops_json")
        val RECENT_PLACES_JSON = stringPreferencesKey("recent_places_json")
        val RECENT_TIMETABLE_LINES_JSON = stringPreferencesKey("recent_timetable_lines_json")

        // Custom / Favorite directed transfers
        val CUSTOM_TRANSFERS_JSON = stringPreferencesKey("custom_transfers_json")
    }

    val onboardingCompleted: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ONBOARDING_COMPLETED] ?: false
    }

    val syncMetadata: Flow<SyncMetadata> = context.dataStore.data.map { prefs ->
        SyncMetadata(
            etag = prefs[Keys.LAST_GTFS_ETAG],
            lastModified = prefs[Keys.LAST_GTFS_MODIFIED],
            archiveName = prefs[Keys.LAST_GTFS_ARCHIVE_NAME],
            lastSyncEpochMs = prefs[Keys.LAST_GTFS_SYNC_MS] ?: 0L,
            prebuiltUiSha256 = prefs[Keys.LAST_PREBUILT_UI_SHA256],
            prebuiltDbSha256 = prefs[Keys.LAST_PREBUILT_SHA256],
            railSourceJson = prefs[Keys.RAIL_SOURCE],
            prebuiltBuildDate = prefs[Keys.LAST_PREBUILT_BUILD_DATE],
            feedVersion = prefs[Keys.LAST_FEED_VERSION],
            mapVersion = prefs[Keys.LAST_MAP_VERSION],
            mapSha256 = prefs[Keys.LAST_MAP_SHA256],
            mapUpdatedDate = prefs[Keys.LAST_MAP_UPDATED_DATE],
            pedestrianGraphSha256 = prefs[Keys.LAST_PEDESTRIAN_SHA256],
            addressesDbSha256 = prefs[Keys.LAST_ADDRESSES_SHA256]
        )
    }

    val quickDestinations: Flow<List<QuickDestination>> = context.dataStore.data.map { prefs ->
        fun decodePlace(raw: String?, legacyStopId: String?, legacyStopName: String?): SavedPlace? {
            if (!raw.isNullOrBlank()) {
                runCatching { json.decodeFromString<SavedPlace>(raw) }.getOrNull()?.let { return it }
            }
            if (!legacyStopName.isNullOrBlank() || !legacyStopId.isNullOrBlank()) {
                return SavedPlace(
                    title = legacyStopName ?: legacyStopId.orEmpty(),
                    stopId = legacyStopId
                )
            }
            return null
        }

        val homePlace = decodePlace(prefs[Keys.HOME_PLACE_JSON], prefs[Keys.HOME_STOP_ID], prefs[Keys.HOME_STOP_NAME])
        val centerPlace = decodePlace(
            prefs[Keys.CENTER_PLACE_JSON],
            prefs[Keys.CENTER_STOP_ID],
            prefs[Keys.CENTER_STOP_NAME] ?: "Rondo Kaponiera"
        )
        val workPlace = decodePlace(prefs[Keys.WORK_PLACE_JSON], prefs[Keys.WORK_STOP_ID], prefs[Keys.WORK_STOP_NAME])

        listOf(
            QuickDestination(
                slot = QuickDestinationSlot.HOME,
                title = "",
                stopId = homePlace?.stopId,
                stopName = homePlace?.title,
                savedPlace = homePlace,
                customLabel = homePlace?.customLabel
            ),
            QuickDestination(
                slot = QuickDestinationSlot.CENTER,
                title = "",
                stopId = centerPlace?.stopId,
                stopName = centerPlace?.title ?: "Rondo Kaponiera",
                savedPlace = centerPlace,
                customLabel = centerPlace?.customLabel
            ),
            QuickDestination(
                slot = QuickDestinationSlot.WORK,
                title = "",
                stopId = workPlace?.stopId,
                stopName = workPlace?.title,
                savedPlace = workPlace,
                customLabel = workPlace?.customLabel
            )
        )
    }

    val favoriteStopIds: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[Keys.FAVORITE_STOP_IDS] ?: emptySet()
    }

    val tripHistory: Flow<List<TripHistoryEntry>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.TRIP_HISTORY_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<TripHistoryEntry>>(raw) }.getOrDefault(emptyList())
    }

    val recentStops: Flow<List<RecentStopEntry>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.RECENT_STOPS_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<RecentStopEntry>>(raw) }.getOrDefault(emptyList())
    }

    val recentTimetableLines: Flow<List<RecentTimetableLine>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.RECENT_TIMETABLE_LINES_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<RecentTimetableLine>>(raw) }
            .getOrDefault(emptyList())
            .take(MAX_RECENT_TIMETABLE_LINES)
    }

    /**
     * Единый поток недавних мест (остановки + точные адреса) с автоматическим подхватом
     * старого списка `recent_stops_json` для обратной совместимости.
     */
    val recentPlaces: Flow<List<RecentPlace>> = context.dataStore.data.map { prefs ->
        val rawPlaces = prefs[Keys.RECENT_PLACES_JSON]
        if (!rawPlaces.isNullOrBlank()) {
            runCatching { json.decodeFromString<List<RecentPlace>>(rawPlaces) }
                .getOrDefault(emptyList())
                .sortedByDescending { it.lastUsedTimestamp }
        } else {
            val legacy = prefs[Keys.RECENT_STOPS_JSON]
                ?.let { runCatching { json.decodeFromString<List<RecentStopEntry>>(it) }.getOrNull() }
                .orEmpty()
            val now = System.currentTimeMillis()
            legacy.mapIndexed { idx, s ->
                RecentPlace(
                    id = "stop_${s.stopId}",
                    type = RecentPlaceType.STOP,
                    title = s.displayName,
                    subtitle = s.zones.joinToString("/").ifEmpty { "A" },
                    latitude = s.latitude,
                    longitude = s.longitude,
                    stopId = s.stopId,
                    zones = s.zones,
                    platformCount = s.platformCount,
                    lastUsedTimestamp = now - idx * 60_000L,
                    useCount = 1
                )
            }
        }
    }

    suspend fun addTripHistory(entry: TripHistoryEntry) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.TRIP_HISTORY_JSON]
                ?.let { runCatching { json.decodeFromString<List<TripHistoryEntry>>(it) }.getOrNull() }
                .orEmpty()
            val updated = (listOf(entry) + current.filterNot { it.id == entry.id }).take(10)
            prefs[Keys.TRIP_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun removeTripHistory(id: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.TRIP_HISTORY_JSON]
                ?.let { runCatching { json.decodeFromString<List<TripHistoryEntry>>(it) }.getOrNull() }
                .orEmpty()
            val updated = current.filterNot { it.id == id }
            prefs[Keys.TRIP_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearTripHistory() {
        context.dataStore.edit { it.remove(Keys.TRIP_HISTORY_JSON) }
    }

    suspend fun addRecentStop(entry: RecentStopEntry) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_STOPS_JSON]
                ?.let { runCatching { json.decodeFromString<List<RecentStopEntry>>(it) }.getOrNull() }
                .orEmpty()
            val updated = (listOf(entry) + current.filterNot {
                it.displayName.equals(entry.displayName, ignoreCase = true)
            }).take(10)
            prefs[Keys.RECENT_STOPS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearRecentStops() {
        context.dataStore.edit {
            it.remove(Keys.RECENT_STOPS_JSON)
            it.remove(Keys.RECENT_PLACES_JSON)
        }
    }

    suspend fun recordRecentPlace(
        place: RecentPlace,
        nowMs: Long = System.currentTimeMillis(),
        hourOfDay: Int = LocalTime.now(ZoneId.of("Europe/Warsaw")).hour
    ) {
        val isMorning = hourOfDay in 6..10
        val isEvening = hourOfDay in 15..21
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_PLACES_JSON]
                ?.let { runCatching { json.decodeFromString<List<RecentPlace>>(it) }.getOrNull() }
                ?: prefs[Keys.RECENT_STOPS_JSON]
                    ?.let { runCatching { json.decodeFromString<List<RecentStopEntry>>(it) }.getOrNull() }
                    ?.mapIndexed { idx, s ->
                        RecentPlace(
                            id = "stop_${s.stopId}",
                            type = RecentPlaceType.STOP,
                            title = s.displayName,
                            subtitle = s.zones.joinToString("/").ifEmpty { "A" },
                            latitude = s.latitude,
                            longitude = s.longitude,
                            stopId = s.stopId,
                            zones = s.zones,
                            platformCount = s.platformCount,
                            lastUsedTimestamp = nowMs - (idx + 1) * 60_000L,
                            useCount = 1
                        )
                    }
                    .orEmpty()

            val existing = current.firstOrNull { sameRecentPlace(it, place) }
            val merged = if (existing != null) {
                existing.copy(
                    title = place.title.ifBlank { existing.title },
                    subtitle = place.subtitle.ifBlank { existing.subtitle },
                    latitude = if (place.latitude != 0.0) place.latitude else existing.latitude,
                    longitude = if (place.longitude != 0.0) place.longitude else existing.longitude,
                    stopId = place.stopId ?: existing.stopId,
                    zones = if (place.zones.isNotEmpty()) place.zones else existing.zones,
                    platformCount = maxOf(place.platformCount, existing.platformCount),
                    isPoi = place.isPoi,
                    lastUsedTimestamp = nowMs,
                    useCount = existing.useCount + 1,
                    morningCount = existing.morningCount + if (isMorning) 1 else 0,
                    eveningCount = existing.eveningCount + if (isEvening) 1 else 0
                )
            } else {
                place.copy(
                    lastUsedTimestamp = nowMs,
                    useCount = 1,
                    morningCount = if (isMorning) 1 else 0,
                    eveningCount = if (isEvening) 1 else 0
                )
            }

            val updated = (listOf(merged) + current.filterNot { sameRecentPlace(it, merged) })
                .sortedByDescending { it.lastUsedTimestamp }
                .take(30)
            prefs[Keys.RECENT_PLACES_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun removeRecentPlace(id: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_PLACES_JSON]
                ?.let { runCatching { json.decodeFromString<List<RecentPlace>>(it) }.getOrNull() }
                ?: run {
                    val legacy = prefs[Keys.RECENT_STOPS_JSON]
                        ?.let { runCatching { json.decodeFromString<List<RecentStopEntry>>(it) }.getOrNull() }
                        .orEmpty()
                    val now = System.currentTimeMillis()
                    legacy.mapIndexed { idx, s ->
                        RecentPlace(
                            id = "stop_${s.stopId}",
                            type = RecentPlaceType.STOP,
                            title = s.displayName,
                            subtitle = s.zones.joinToString("/").ifEmpty { "A" },
                            latitude = s.latitude,
                            longitude = s.longitude,
                            stopId = s.stopId,
                            zones = s.zones,
                            platformCount = s.platformCount,
                            lastUsedTimestamp = now - idx * 60_000L,
                            useCount = 1
                        )
                    }
                }
            val updated = current.filterNot { it.id == id }
            prefs[Keys.RECENT_PLACES_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearRecentPlaces() {
        clearRecentStops()
    }

    suspend fun recordRecentTimetableLine(routeId: String, shortName: String) {
        val cleanShort = shortName.trim()
        if (cleanShort.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_TIMETABLE_LINES_JSON]
                ?.let { runCatching { json.decodeFromString<List<RecentTimetableLine>>(it) }.getOrNull() }
                .orEmpty()
            val updated = updateRecentTimetableLines(
                current = current,
                routeId = routeId,
                shortName = cleanShort,
                maxSize = MAX_RECENT_TIMETABLE_LINES
            )
            prefs[Keys.RECENT_TIMETABLE_LINES_JSON] = json.encodeToString(updated)
        }
    }

    private fun sameRecentPlace(a: RecentPlace, b: RecentPlace): Boolean {
        if (a.type != b.type) return false
        return when (a.type) {
            RecentPlaceType.STOP ->
                (!a.stopId.isNullOrBlank() && a.stopId == b.stopId) ||
                    a.title.trim().equals(b.title.trim(), ignoreCase = true)
            RecentPlaceType.ADDRESS ->
                a.title.trim().equals(b.title.trim(), ignoreCase = true) &&
                    a.subtitle.trim().equals(b.subtitle.trim(), ignoreCase = true)
        }
    }

    val appSettings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val rawModes = prefs[Keys.ENABLED_TRANSPORT_MODES]
        val enabledModes = if (rawModes == null) {
            TransportMode.ALL
        } else {
            rawModes.mapNotNull { TransportMode.fromKey(it) }.toSet()
        }
        AppSettings(
            language = AppLanguage.fromCode(prefs[Keys.APP_LANGUAGE]),
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE]),
            visualStyle = AppVisualStyle.fromKey(prefs[Keys.VISUAL_STYLE]),
            tripSettings = TripSettings(
                routePreference = RoutePreference.fromKey(prefs[Keys.ROUTE_PREFERENCE]),
                avoidTransfers = prefs[Keys.AVOID_TRANSFERS] ?: false,
                enabledTransportModes = enabledModes,
                excludeBuses = prefs[Keys.EXCLUDE_BUSES] ?: false,
                excludedLines = prefs[Keys.EXCLUDED_LINES] ?: emptySet(),
                preferredLines = prefs[Keys.PREFERRED_LINES] ?: emptySet(),
                excludedZones = prefs[Keys.EXCLUDED_ZONES] ?: emptySet(),
                excludedAgencies = prefs[Keys.EXCLUDED_AGENCIES] ?: emptySet(),
                lowFloorOnly = prefs[Keys.LOW_FLOOR_ONLY] ?: false,
                minTransferMinutes = prefs[Keys.MIN_TRANSFER_MINUTES] ?: RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES,
                allowRiskyTransfers = prefs[Keys.ALLOW_RISKY_TRANSFERS] ?: false,
                isUlgowyTicket = prefs[Keys.IS_ULGOWY_TICKET] ?: false,
                walkingPace = WalkingPace.fromKey(prefs[Keys.WALKING_PACE]),
                maxOriginWalkMeters = (prefs[Keys.MAX_ORIGIN_WALK_METERS] ?: RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()).coerceIn(300, 1250),
                maxAccessWalkMinutes = (prefs[Keys.MAX_ACCESS_WALK_MINUTES] ?: RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES)
                    .coerceIn(RoutingConfig.MIN_ACCESS_WALK_MINUTES, RoutingConfig.MAX_ACCESS_WALK_MINUTES),
                considerRushHourTraffic = prefs[Keys.CONSIDER_RUSH_HOUR_TRAFFIC] ?: true,
                customTransfers = prefs[Keys.CUSTOM_TRANSFERS_JSON]
                    ?.let { runCatching { json.decodeFromString<List<CustomTransfer>>(it) }.getOrNull() }
                    .orEmpty()
            ),
            tripNotifications = TripNotificationSettings(
                exitAlertsEnabled = prefs[Keys.TRIP_EXIT_ALERTS_ENABLED] ?: true,
                vibrationEnabled = prefs[Keys.TRIP_EXIT_VIBRATION_ENABLED] ?: true,
                mirrorToSmartwatch = prefs[Keys.TRIP_MIRROR_TO_SMARTWATCH] ?: true,
                alertStopsBefore = (prefs[Keys.TRIP_ALERT_STOPS_BEFORE] ?: 1).coerceIn(1, 2)
            ),
            realtimePollIntervalSec = prefs[Keys.REALTIME_POLL_INTERVAL_SEC] ?: 20,
            autoUpdateSchedule = prefs[Keys.AUTO_UPDATE_SCHEDULE] ?: true,
            autoUpdateWifiOnly = prefs[Keys.AUTO_UPDATE_WIFI_ONLY] ?: true,
            showMapLandmarks = prefs[Keys.SHOW_MAP_LANDMARKS] ?: true,
            mapMaxFps = if ((prefs[Keys.MAP_MAX_FPS] ?: 60) <= 30) 30 else 60,
            highAccuracyGps = prefs[Keys.HIGH_ACCURACY_GPS] ?: true,
            powerTrackingMode = PowerTrackingMode.fromKey(prefs[Keys.POWER_TRACKING_MODE]),
            batteryOptimizationPromptShown = prefs[Keys.BATTERY_OPT_PROMPT_SHOWN] ?: false,
            isDeveloperModeEnabled = prefs[Keys.DEVELOPER_MODE_ENABLED] ?: false
        )
    }

    suspend fun getAppSettings(): AppSettings = appSettings.first()

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setVisualStyle(style: AppVisualStyle) {
        context.dataStore.edit { it[Keys.VISUAL_STYLE] = style.key }
    }

    suspend fun setRoutePreference(pref: RoutePreference) {
        context.dataStore.edit { it[Keys.ROUTE_PREFERENCE] = pref.key }
    }

    suspend fun setAvoidTransfers(avoid: Boolean) {
        context.dataStore.edit { it[Keys.AVOID_TRANSFERS] = avoid }
    }

    suspend fun toggleTransportMode(mode: TransportMode) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.ENABLED_TRANSPORT_MODES]
                ?.mapNotNull { TransportMode.fromKey(it) }
                ?.toMutableSet()
                ?: TransportMode.ALL.toMutableSet()
            if (!current.add(mode)) {
                if (current.size > 1) {
                    current.remove(mode)
                }
            }
            prefs[Keys.ENABLED_TRANSPORT_MODES] = current.map { it.key }.toSet()
            if (mode == TransportMode.BUS) {
                prefs[Keys.EXCLUDE_BUSES] = TransportMode.BUS !in current
            }
        }
    }

    suspend fun setExcludeBuses(exclude: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.ENABLED_TRANSPORT_MODES]
                ?.mapNotNull { TransportMode.fromKey(it) }
                ?.toMutableSet()
                ?: TransportMode.ALL.toMutableSet()
            if (exclude) {
                if (current.size > 1) {
                    current.remove(TransportMode.BUS)
                }
            } else {
                current.add(TransportMode.BUS)
            }
            prefs[Keys.EXCLUDE_BUSES] = TransportMode.BUS !in current
            prefs[Keys.ENABLED_TRANSPORT_MODES] = current.map { it.key }.toSet()
        }
    }

    suspend fun addExcludedLine(line: String) {
        val clean = line.trim().uppercase()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.EXCLUDED_LINES] ?: emptySet()).toMutableSet()
            current.add(clean)
            prefs[Keys.EXCLUDED_LINES] = current
            // Убираем из предпочитаемых, если была там
            val preferred = (prefs[Keys.PREFERRED_LINES] ?: emptySet()).toMutableSet()
            if (preferred.remove(clean)) {
                prefs[Keys.PREFERRED_LINES] = preferred
            }
        }
    }

    suspend fun removeExcludedLine(line: String) {
        val clean = line.trim().uppercase()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.EXCLUDED_LINES] ?: emptySet()).toMutableSet()
            current.remove(clean)
            prefs[Keys.EXCLUDED_LINES] = current
        }
    }

    suspend fun addPreferredLine(line: String) {
        val clean = line.trim().uppercase()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.PREFERRED_LINES] ?: emptySet()).toMutableSet()
            current.add(clean)
            prefs[Keys.PREFERRED_LINES] = current
            // Убираем из исключённых, если была там
            val excluded = (prefs[Keys.EXCLUDED_LINES] ?: emptySet()).toMutableSet()
            if (excluded.remove(clean)) {
                prefs[Keys.EXCLUDED_LINES] = excluded
            }
        }
    }

    suspend fun removePreferredLine(line: String) {
        val clean = line.trim().uppercase()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.PREFERRED_LINES] ?: emptySet()).toMutableSet()
            current.remove(clean)
            prefs[Keys.PREFERRED_LINES] = current
        }
    }

    suspend fun toggleExcludedZone(zone: String) {
        val clean = zone.trim().uppercase()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.EXCLUDED_ZONES] ?: emptySet()).toMutableSet()
            if (!current.add(clean)) {
                current.remove(clean)
            }
            prefs[Keys.EXCLUDED_ZONES] = current
        }
    }

    suspend fun toggleExcludedAgency(agencyKey: String) {
        val clean = agencyKey.trim().lowercase()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.EXCLUDED_AGENCIES] ?: emptySet()).toMutableSet()
            if (!current.add(clean)) {
                current.remove(clean)
            }
            prefs[Keys.EXCLUDED_AGENCIES] = current
        }
    }

    suspend fun clearExcludedAgencies() {
        context.dataStore.edit { prefs ->
            prefs[Keys.EXCLUDED_AGENCIES] = emptySet()
        }
    }

    suspend fun setLowFloorOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LOW_FLOOR_ONLY] = enabled }
    }

    suspend fun setMinTransferMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.MIN_TRANSFER_MINUTES] = minutes.coerceIn(0, 15) }
    }

    suspend fun setAllowRiskyTransfers(allow: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_RISKY_TRANSFERS] = allow }
    }

    suspend fun setUlgowyTicket(isUlgowy: Boolean) {
        context.dataStore.edit { it[Keys.IS_ULGOWY_TICKET] = isUlgowy }
    }

    suspend fun setWalkingPace(pace: WalkingPace) {
        context.dataStore.edit { it[Keys.WALKING_PACE] = pace.key }
    }

    suspend fun setMaxOriginWalkMeters(meters: Int) {
        context.dataStore.edit { it[Keys.MAX_ORIGIN_WALK_METERS] = meters.coerceIn(300, 1250) }
    }

    suspend fun setMaxAccessWalkMinutes(minutes: Int) {
        val snapped = when {
            minutes <= 7 -> RoutingConfig.ACCESS_WALK_LIMIT_5_MIN
            minutes <= 12 -> RoutingConfig.ACCESS_WALK_LIMIT_10_MIN
            else -> RoutingConfig.ACCESS_WALK_LIMIT_15_MIN
        }
        context.dataStore.edit {
            it[Keys.MAX_ACCESS_WALK_MINUTES] = snapped
            it[Keys.MAX_ORIGIN_WALK_METERS] = RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()
        }
    }

    suspend fun setConsiderRushHourTraffic(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONSIDER_RUSH_HOUR_TRAFFIC] = enabled }
    }

    suspend fun setRealtimePollIntervalSec(seconds: Int) {
        context.dataStore.edit { it[Keys.REALTIME_POLL_INTERVAL_SEC] = seconds.coerceIn(0, 120) }
    }

    suspend fun setAutoUpdateSchedule(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_UPDATE_SCHEDULE] = enabled }
    }

    suspend fun setAutoUpdateWifiOnly(wifiOnly: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_UPDATE_WIFI_ONLY] = wifiOnly }
    }

    suspend fun setShowMapLandmarks(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_MAP_LANDMARKS] = show }
    }

    suspend fun setMapMaxFps(fps: Int) {
        context.dataStore.edit { it[Keys.MAP_MAX_FPS] = if (fps <= 30) 30 else 60 }
    }

    suspend fun setHighAccuracyGps(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIGH_ACCURACY_GPS] = enabled }
    }

    suspend fun setPowerTrackingMode(mode: PowerTrackingMode) {
        context.dataStore.edit { it[Keys.POWER_TRACKING_MODE] = mode.key }
    }

    suspend fun markBatteryOptimizationPromptShown() {
        context.dataStore.edit { it[Keys.BATTERY_OPT_PROMPT_SHOWN] = true }
    }

    suspend fun setDeveloperModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DEVELOPER_MODE_ENABLED] = enabled }
    }

    suspend fun setTripExitAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TRIP_EXIT_ALERTS_ENABLED] = enabled }
    }

    suspend fun setTripExitVibrationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TRIP_EXIT_VIBRATION_ENABLED] = enabled }
    }

    suspend fun setTripMirrorToSmartwatch(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TRIP_MIRROR_TO_SMARTWATCH] = enabled }
    }

    suspend fun setTripAlertStopsBefore(stops: Int) {
        context.dataStore.edit { it[Keys.TRIP_ALERT_STOPS_BEFORE] = stops.coerceIn(1, 2) }
    }

    suspend fun resetTripSettings() {
        context.dataStore.edit { prefs ->
            prefs[Keys.ROUTE_PREFERENCE] = RoutePreference.BEST.key
            prefs[Keys.AVOID_TRANSFERS] = false
            prefs[Keys.ENABLED_TRANSPORT_MODES] = TransportMode.ALL.map { it.key }.toSet()
            prefs[Keys.EXCLUDE_BUSES] = false
            prefs[Keys.EXCLUDED_LINES] = emptySet()
            prefs[Keys.PREFERRED_LINES] = emptySet()
            prefs[Keys.EXCLUDED_ZONES] = emptySet()
            prefs[Keys.EXCLUDED_AGENCIES] = emptySet()
            prefs[Keys.LOW_FLOOR_ONLY] = false
            prefs[Keys.MIN_TRANSFER_MINUTES] = RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES
            prefs[Keys.ALLOW_RISKY_TRANSFERS] = false
            prefs[Keys.WALKING_PACE] = WalkingPace.NORMAL.key
            prefs[Keys.MAX_ORIGIN_WALK_METERS] = RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()
            prefs[Keys.MAX_ACCESS_WALK_MINUTES] = RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES
            prefs[Keys.CONSIDER_RUSH_HOUR_TRAFFIC] = true
        }
    }

    suspend fun getSyncMetadata(): SyncMetadata = syncMetadata.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    /**
     * Синхронизирует флаги готовности базы расписаний в DataStore с фактическим наличием
     * валидного файла GTFS на диске, чтобы статус на главном экране и в настройках всегда совпадал.
     */
    suspend fun syncLocalSchedulePresenceIfNeeded(
        dbLastModifiedMs: Long,
        fallbackSyncEpochMs: Long = System.currentTimeMillis()
    ) {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.ONBOARDING_COMPLETED] != true) {
                prefs[Keys.ONBOARDING_COMPLETED] = true
            }
            if ((prefs[Keys.LAST_GTFS_SYNC_MS] ?: 0L) <= 0L) {
                prefs[Keys.LAST_GTFS_SYNC_MS] = if (dbLastModifiedMs > 0L) dbLastModifiedMs else fallbackSyncEpochMs
            }
            if (prefs[Keys.LAST_PREBUILT_BUILD_DATE].isNullOrBlank() && dbLastModifiedMs > 0L) {
                val dateStr = java.time.Instant.ofEpochMilli(dbLastModifiedMs)
                    .atZone(ZoneId.of("Europe/Warsaw"))
                    .toLocalDate()
                    .toString()
                prefs[Keys.LAST_PREBUILT_BUILD_DATE] = dateStr
            }
        }
    }

    suspend fun updateSyncMetadata(
        etag: String?,
        lastModified: String?,
        archiveName: String?,
        syncEpochMs: Long = System.currentTimeMillis(),
        clearPrebuiltHash: Boolean = false
    ) {
        context.dataStore.edit { prefs ->
            if (etag != null) prefs[Keys.LAST_GTFS_ETAG] = etag
            if (lastModified != null) prefs[Keys.LAST_GTFS_MODIFIED] = lastModified
            if (archiveName != null) prefs[Keys.LAST_GTFS_ARCHIVE_NAME] = archiveName
            if (clearPrebuiltHash) {
                prefs.remove(Keys.LAST_PREBUILT_SHA256)
                prefs.remove(Keys.LAST_PREBUILT_UI_SHA256)
                prefs.remove(Keys.RAIL_SOURCE)
                prefs.remove(Keys.LAST_PREBUILT_BUILD_DATE)
            }
            prefs[Keys.LAST_GTFS_SYNC_MS] = syncEpochMs
        }
    }

    suspend fun updatePrebuiltDbMetadata(
        sha256: String,
        uiSha256: String,
        buildDate: String,
        feedVersion: String? = null,
        railSourceJson: String? = null,
        syncEpochMs: Long = System.currentTimeMillis()
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_PREBUILT_SHA256] = sha256
            prefs[Keys.LAST_PREBUILT_UI_SHA256] = uiSha256
            if (railSourceJson == null) prefs.remove(Keys.RAIL_SOURCE)
            else prefs[Keys.RAIL_SOURCE] = railSourceJson
            prefs[Keys.LAST_PREBUILT_BUILD_DATE] = buildDate
            if (!feedVersion.isNullOrBlank()) {
                prefs[Keys.LAST_FEED_VERSION] = feedVersion
            }
            prefs[Keys.LAST_GTFS_SYNC_MS] = syncEpochMs
        }
    }

    /**
     * Сбрасывает метаданные последней синхронизации расписания, если локальные файлы
     * `raptor_engine.bin` / `ui_meta.db` отсутствуют или были удалены проверкой целостности.
     */
    suspend fun clearScheduleSyncMetadata() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.LAST_PREBUILT_SHA256)
            prefs.remove(Keys.LAST_PREBUILT_UI_SHA256)
            prefs.remove(Keys.LAST_PREBUILT_BUILD_DATE)
            prefs.remove(Keys.RAIL_SOURCE)
            prefs.remove(Keys.LAST_FEED_VERSION)
            prefs.remove(Keys.LAST_GTFS_SYNC_MS)
            prefs.remove(Keys.LAST_GTFS_ETAG)
            prefs.remove(Keys.LAST_GTFS_MODIFIED)
            prefs.remove(Keys.LAST_GTFS_ARCHIVE_NAME)
        }
    }

    suspend fun updateMapMetadata(
        mapVersion: String,
        mapSha256: String,
        mapUpdatedDate: String
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_MAP_VERSION] = mapVersion
            prefs[Keys.LAST_MAP_SHA256] = mapSha256
            prefs[Keys.LAST_MAP_UPDATED_DATE] = mapUpdatedDate
        }
    }

    suspend fun updateOsmPacksMetadata(
        pedestrianGraphSha256: String? = null,
        addressesDbSha256: String? = null
    ) {
        context.dataStore.edit { prefs ->
            if (!pedestrianGraphSha256.isNullOrBlank()) {
                prefs[Keys.LAST_PEDESTRIAN_SHA256] = pedestrianGraphSha256
            }
            if (!addressesDbSha256.isNullOrBlank()) {
                prefs[Keys.LAST_ADDRESSES_SHA256] = addressesDbSha256
            }
        }
    }

    suspend fun setQuickDestination(slot: QuickDestinationSlot, stopId: String, stopName: String) {
        setQuickDestinationPlace(
            slot = slot,
            place = SavedPlace(title = stopName, stopId = stopId)
        )
    }

    suspend fun setQuickDestinationPlace(slot: QuickDestinationSlot, place: SavedPlace) {
        val encoded = json.encodeToString(place)
        context.dataStore.edit { prefs ->
            when (slot) {
                QuickDestinationSlot.HOME -> {
                    prefs[Keys.HOME_PLACE_JSON] = encoded
                    if (place.stopId != null) prefs[Keys.HOME_STOP_ID] = place.stopId else prefs.remove(Keys.HOME_STOP_ID)
                    prefs[Keys.HOME_STOP_NAME] = place.title
                }
                QuickDestinationSlot.CENTER -> {
                    prefs[Keys.CENTER_PLACE_JSON] = encoded
                    if (place.stopId != null) prefs[Keys.CENTER_STOP_ID] = place.stopId else prefs.remove(Keys.CENTER_STOP_ID)
                    prefs[Keys.CENTER_STOP_NAME] = place.title
                }
                QuickDestinationSlot.WORK -> {
                    prefs[Keys.WORK_PLACE_JSON] = encoded
                    if (place.stopId != null) prefs[Keys.WORK_STOP_ID] = place.stopId else prefs.remove(Keys.WORK_STOP_ID)
                    prefs[Keys.WORK_STOP_NAME] = place.title
                }
            }
        }
    }

    val customSavedPlaces: Flow<List<SavedPlace>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.CUSTOM_SAVED_PLACES_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<SavedPlace>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun saveCustomPlace(place: SavedPlace, previousTitle: String? = null) {
        val cleanTitle = place.title.trim()
        if (cleanTitle.isEmpty()) return
        val normalized = place.copy(title = cleanTitle)
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.CUSTOM_SAVED_PLACES_JSON]
                ?.let { runCatching { json.decodeFromString<List<SavedPlace>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
            val updated = existing
                .filterNot {
                    it.title.equals(cleanTitle, ignoreCase = true) ||
                        (previousTitle != null && it.title.equals(previousTitle.trim(), ignoreCase = true))
                } + normalized
            prefs[Keys.CUSTOM_SAVED_PLACES_JSON] = json.encodeToString(updated.takeLast(24))
        }
    }

    suspend fun deleteCustomPlace(title: String) {
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.CUSTOM_SAVED_PLACES_JSON]
                ?.let { runCatching { json.decodeFromString<List<SavedPlace>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
            val updated = existing.filterNot { it.title.equals(title.trim(), ignoreCase = true) }
            prefs[Keys.CUSTOM_SAVED_PLACES_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun toggleFavoriteStop(stopId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_STOP_IDS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(stopId)) {
                current.remove(stopId)
            }
            prefs[Keys.FAVORITE_STOP_IDS] = current
        }
    }

    val customTransfers: Flow<List<CustomTransfer>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.CUSTOM_TRANSFERS_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<CustomTransfer>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun addCustomTransfer(transfer: CustomTransfer) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_TRANSFERS_JSON]
                ?.let { runCatching { json.decodeFromString<List<CustomTransfer>>(it) }.getOrNull() }
                .orEmpty()
            val updated = listOf(transfer) + current.filterNot { it.id == transfer.id }
            prefs[Keys.CUSTOM_TRANSFERS_JSON] = json.encodeToString(updated.take(50))
        }
    }

    suspend fun setCustomTransferEnabled(id: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_TRANSFERS_JSON]
                ?.let { runCatching { json.decodeFromString<List<CustomTransfer>>(it) }.getOrNull() }
                .orEmpty()
            val updated = current.map { if (it.id == id) it.copy(isEnabled = enabled) else it }
            prefs[Keys.CUSTOM_TRANSFERS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun removeCustomTransfer(id: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_TRANSFERS_JSON]
                ?.let { runCatching { json.decodeFromString<List<CustomTransfer>>(it) }.getOrNull() }
                .orEmpty()
            val updated = current.filterNot { it.id == id }
            prefs[Keys.CUSTOM_TRANSFERS_JSON] = json.encodeToString(updated)
        }
    }

    companion object {
        const val MAX_RECENT_TIMETABLE_LINES = 4

        fun updateRecentTimetableLines(
            current: List<RecentTimetableLine>,
            routeId: String,
            shortName: String,
            maxSize: Int = MAX_RECENT_TIMETABLE_LINES
        ): List<RecentTimetableLine> {
            val cleanShort = shortName.trim()
            if (cleanShort.isEmpty() || maxSize <= 0) return current.take(maxSize.coerceAtLeast(0))
            val entry = RecentTimetableLine(routeId = routeId, shortName = cleanShort)
            return (listOf(entry) + current.filterNot {
                it.routeId == routeId || it.shortName.trim().equals(cleanShort, ignoreCase = true)
            }).take(maxSize)
        }
    }
}
