package pl.poznan.pyrtransit.domain.model

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import java.util.Locale

enum class AppLanguage(val code: String, val nativeName: String) {
    SYSTEM("system", ""),
    PL("pl", "Polski"),
    RU("ru", "Русский"),
    UK("uk", "Українська"),
    EN("en", "English"),
    DE("de", "Deutsch");

    /**
     * Возвращает конкретный язык интерфейса: если выбран [SYSTEM],
     * считывает текущий системный [systemLocale] с откатом на [DEFAULT_FALLBACK].
     */
    fun resolve(systemLocale: Locale = Locale.getDefault()): AppLanguage =
        if (this == SYSTEM) fromSystemLocale(systemLocale) else this

    companion object {
        val DEFAULT_FALLBACK: AppLanguage = PL

        fun fromCode(code: String?): AppLanguage {
            if (code.isNullOrBlank()) return SYSTEM
            return entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: SYSTEM
        }

        fun fromSystemLocale(locale: Locale?): AppLanguage {
            val lang = locale?.language?.lowercase(Locale.ROOT).orEmpty()
            return when (lang) {
                "pl" -> PL
                "ru" -> RU
                "uk" -> UK
                "en" -> EN
                "de" -> DE
                else -> DEFAULT_FALLBACK
            }
        }
    }
}

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SYSTEM
    }
}

enum class AppVisualStyle(val key: String) {
    ORIGINAL("original"),
    LIQUID_GLASS("liquid_glass"),
    BIMBA_BUS("bimba_bus");

    companion object {
        fun fromKey(key: String?): AppVisualStyle {
            // Обратная совместимость со старым ключом в DataStore
            if (key.equals("ztm_poznan", ignoreCase = true)) return BIMBA_BUS
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ORIGINAL
        }
    }
}

enum class RoutePreference(val key: String) {
    CONVENIENT("convenient"),
    BEST("best"),
    FASTEST("fastest");

    companion object {
        fun fromKey(key: String?): RoutePreference =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BEST
    }
}

enum class WalkingPace(val key: String, val speedMps: Double) {
    SLOW("slow", 0.95),
    NORMAL("normal", RoutingConfig.WALK_SPEED_MPS),
    FAST("fast", 1.55);

    companion object {
        fun fromKey(key: String?): WalkingPace =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: NORMAL
    }
}

/**
 * Все виды транспорта, встречающиеся в GTFS и на транспортных схемах.
 */
enum class TransportMode(val key: String, val gtfsRouteType: Int?) {
    TRAM("tram", 0),
    BUS("bus", 3),
    NIGHT("night", null),
    RAIL("rail", 2),
    SUBWAY("subway", 1),
    TROLLEYBUS("trolleybus", 11),
    FERRY("ferry", 4);

    companion object {
        val ALL: Set<TransportMode> = entries.toSet()

        fun fromKey(key: String): TransportMode? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        /**
         * Определяет, является ли линия ночной (в ZTM Poznań это номера 201–299 или начинающиеся на N).
         */
        fun isNightLine(shortName: String): Boolean {
            val trimmed = shortName.trim().uppercase()
            if (trimmed.startsWith("N") && trimmed.length >= 2 && trimmed[1].isDigit()) return true
            val num = trimmed.toIntOrNull()
            return num != null && num in 201..299
        }

        fun matches(routeType: Int, shortName: String, enabled: Set<TransportMode>): Boolean {
            if (isNightLine(shortName) && NIGHT !in enabled) return false
            val modeForType = when (routeType) {
                0, 900 -> TRAM
                1, 400 -> SUBWAY
                2, 100, 109 -> RAIL
                3, 700 -> BUS
                4, 1000 -> FERRY
                11, 800 -> TROLLEYBUS
                else -> BUS
            }
            return modeForType in enabled
        }
    }
}

data class TripSettings(
    val routePreference: RoutePreference = RoutePreference.BEST,
    val avoidTransfers: Boolean = false,
    val enabledTransportModes: Set<TransportMode> = TransportMode.ALL,
    val excludeBuses: Boolean = false,
    val excludedLines: Set<String> = emptySet(),
    val preferredLines: Set<String> = emptySet(),
    val excludedZones: Set<String> = emptySet(),
    val lowFloorOnly: Boolean = false,
    val minTransferMinutes: Int = RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES,
    val allowRiskyTransfers: Boolean = false,
    val isUlgowyTicket: Boolean = false,
    val walkingPace: WalkingPace = WalkingPace.NORMAL,
    val maxOriginWalkMeters: Int = RoutingConfig.MAX_INITIAL_WALK_METERS.toInt(),
    val considerRushHourTraffic: Boolean = true,
    val customTransfers: List<CustomTransfer> = emptyList()
) {
    val effectiveMaxTransfers: Int
        get() = if (avoidTransfers) 1 else 3

    val minTransferSeconds: Int
        get() = minTransferMinutes.coerceIn(0, 30) * 60

    fun isLineAllowed(routeType: Int, shortName: String): Boolean {
        val normalized = shortName.trim().uppercase()
        if (excludedLines.any { it.trim().equals(normalized, ignoreCase = true) }) {
            return false
        }
        if (excludeBuses && (routeType == 3 || routeType == 700)) {
            return false
        }
        return TransportMode.matches(routeType, shortName, enabledTransportModes)
    }

    fun isLinePreferred(shortName: String): Boolean {
        if (preferredLines.isEmpty()) return false
        val normalized = shortName.trim().uppercase()
        return preferredLines.any { it.trim().equals(normalized, ignoreCase = true) }
    }

    fun isZoneAllowed(zoneId: String): Boolean {
        if (excludedZones.isEmpty()) return true
        val normalized = zoneId.trim().uppercase().ifEmpty { "A" }
        return excludedZones.none { it.trim().equals(normalized, ignoreCase = true) }
    }

    val hasActiveFilters: Boolean
        get() = routePreference != RoutePreference.BEST ||
            avoidTransfers ||
            excludeBuses ||
            enabledTransportModes != TransportMode.ALL ||
            excludedLines.isNotEmpty() ||
            preferredLines.isNotEmpty() ||
            excludedZones.isNotEmpty() ||
            lowFloorOnly ||
            minTransferMinutes != RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES ||
            allowRiskyTransfers ||
            walkingPace != WalkingPace.NORMAL ||
            maxOriginWalkMeters != RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()
}

data class TripNotificationSettings(
    val exitAlertsEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val mirrorToSmartwatch: Boolean = true,
    /** За сколько остановок предупреждать перед пересадкой или выходом: 1 или 2 */
    val alertStopsBefore: Int = 1
)

data class AppSettings(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val visualStyle: AppVisualStyle = AppVisualStyle.ORIGINAL,
    val tripSettings: TripSettings = TripSettings(),
    val tripNotifications: TripNotificationSettings = TripNotificationSettings(),
    val realtimePollIntervalSec: Int = 20,
    val autoUpdateSchedule: Boolean = true,
    val autoUpdateWifiOnly: Boolean = true,
    val showMapLandmarks: Boolean = true,
    val mapMaxFps: Int = 60,
    val highAccuracyGps: Boolean = true,
    val powerTrackingMode: PowerTrackingMode = PowerTrackingMode.BALANCED,
    val batteryOptimizationPromptShown: Boolean = false
)
