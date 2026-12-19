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
    SLOW("slow", 0.92),
    NORMAL("normal", RoutingConfig.WALK_SPEED_MPS),
    FAST("fast", 1.38);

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

/**
 * Компактные группы перевозчиков для фильтрации маршрутов в UI и RAPTOR.
 * В базе `ui_meta.db` при этом сохраняется реальный `agency_id` из GTFS (`2`, `11`, `16`, `KW`, `REG` и т.д.),
 * поэтому при необходимости группировку можно расширить без пересборки базы.
 */
enum class CarrierGroup(val key: String) {
    ZTM_MPK("ztm_mpk"),
    KW("kw"),
    POLREGIO("polregio"),
    SPK_SWARZEDZ("spk_swarzedz"),
    PKS("pks"),
    SUBURBAN_ZTM("suburban_ztm");

    companion object {
        val ALL: Set<CarrierGroup> = entries.toSet()

        private val SPK_LEGACY_LINES: Set<String> = setOf(
            "400", "401", "405", "406", "407", "412",
            "484", "485", "486", "490", "491", "492", "493", "494", "495", "497", "498", "499"
        )

        fun fromKey(key: String): CarrierGroup? =
            entries.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }

        fun resolve(agency: String?, routeType: Int, shortName: String): CarrierGroup {
            val upper = agency?.trim()?.uppercase(Locale.ROOT).orEmpty()
            val lineUpper = shortName.trim().uppercase(Locale.ROOT)

            // 1. Региональные поезда (KW / Polregio)
            if (upper == "KW" || upper.contains("KOLEJE")) return KW
            if (upper == "REG" || upper == "PR" || upper.contains("POLREGIO")) return POLREGIO
            if (routeType == 2 || routeType == 100 || routeType == 109) {
                return if (lineUpper.startsWith("PR") || lineUpper.startsWith("R")) POLREGIO else KW
            }

            // 2. Реальные agency_id из официального GTFS ZTM Poznań
            when (upper) {
                "2" -> return ZTM_MPK
                "11", "SKA" -> return SPK_SWARZEDZ
                "16" -> return PKS
                "4", "5", "6", "7", "8", "9", "10", "12", "13", "14", "15", "17" -> return SUBURBAN_ZTM
            }

            // 3. Fallback для уже скачанных legacy-баз (где agency == "ZTM" или пусто)
            if (lineUpper.contains("PKS")) return PKS
            if (lineUpper in SPK_LEGACY_LINES) return SPK_SWARZEDZ
            val digits = lineUpper.takeWhile { it.isDigit() }.toIntOrNull()
            if (digits != null && digits >= 300 && routeType != 0 && routeType != 900) {
                return SUBURBAN_ZTM
            }
            return ZTM_MPK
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
    val excludedAgencies: Set<String> = emptySet(),
    val lowFloorOnly: Boolean = false,
    val minTransferMinutes: Int = RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES,
    val allowRiskyTransfers: Boolean = false,
    val isUlgowyTicket: Boolean = false,
    val walkingPace: WalkingPace = WalkingPace.NORMAL,
    val maxOriginWalkMeters: Int = RoutingConfig.MAX_INITIAL_WALK_METERS.toInt(),
    /** Пользовательский лимит пешего подхода к первой остановке и отхода от последней (5 / 10 / 15 мин, по умолчанию 10 мин). */
    val maxAccessWalkMinutes: Int = RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES,
    val considerRushHourTraffic: Boolean = true,
    val customTransfers: List<CustomTransfer> = emptyList()
) {
    val effectiveMaxTransfers: Int
        get() = if (avoidTransfers) 1 else 3

    val minTransferSeconds: Int
        get() = minTransferMinutes.coerceIn(0, 30) * 60

    /**
     * Эффективный лимит времени пешего подхода/отхода (`walkDurationSeconds`) с обратной совместимостью:
     * - пресеты `5 / 10 / 15 мин` откалиброваны по базовой скорости ~5 км/ч (`417 / 833 / 1250 м` по уличной сети),
     *   пересчитанной в секунды модели [RoutingConfig.WALK_SPEED_MPS] (1.12 м/с включает запас на светофоры и переходы),
     *   при сохранении влияния индивидуального темпа ходьбы [walkingPace];
     * - если legacy-клиент изменил только [maxOriginWalkMeters] (при дефолтном 10 мин), пересчитывается по темпу ходьбы.
     */
    fun effectiveAccessWalkDurationLimitSec(isNightWindow: Boolean = false): Int {
        val clampedMin = maxAccessWalkMinutes.coerceIn(
            RoutingConfig.MIN_ACCESS_WALK_MINUTES,
            RoutingConfig.MAX_ACCESS_WALK_MINUTES
        )
        val isExplicitMinuteLimit = clampedMin != RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES
        val isLegacyMetersOverride = !isExplicitMinuteLimit &&
            maxOriginWalkMeters != RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()
        val daySec = if (isLegacyMetersOverride) {
            kotlin.math.ceil(maxOriginWalkMeters.coerceIn(300, 1250) / walkingPace.speedMps).toInt()
        } else {
            val paceCalibration = RoutingConfig.ACCESS_WALK_REF_SPEED_MPS / RoutingConfig.WALK_SPEED_MPS
            kotlin.math.ceil(clampedMin * 60.0 * paceCalibration).toInt()
        }
        return if (isNightWindow) {
            maxOf(daySec, RoutingConfig.NIGHT_MAX_ACCESS_WALK_SECONDS)
        } else {
            daySec
        }
    }

    /**
     * Радиус пространственного предфильтра по прямой для начального и финального подхода:
     * соответствует `5 мин ≈ 417 м`, `10 мин ≈ 833 м`, `15 мин ≈ 1250 м` при базовой скорости ~5 км/ч
     * (с учётом быстрого темпа ходьбы, чтобы не потерять достижимые по времени остановки).
     */
    fun effectiveAccessPrefilterRadiusMeters(isNightWindow: Boolean = false): Double {
        val clampedMin = maxAccessWalkMinutes.coerceIn(
            RoutingConfig.MIN_ACCESS_WALK_MINUTES,
            RoutingConfig.MAX_ACCESS_WALK_MINUTES
        )
        val isExplicitMinuteLimit = clampedMin != RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES
        val isLegacyMetersOverride = !isExplicitMinuteLimit &&
            maxOriginWalkMeters != RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()
        val dayRadius = if (isLegacyMetersOverride) {
            maxOriginWalkMeters.toDouble().coerceIn(300.0, RoutingConfig.DAY_MAX_WALK_METERS)
        } else {
            val refSpeed = maxOf(walkingPace.speedMps, RoutingConfig.ACCESS_WALK_REF_SPEED_MPS)
            kotlin.math.ceil(clampedMin * 60.0 * refSpeed)
        }
        return if (isNightWindow) {
            maxOf(dayRadius, RoutingConfig.NIGHT_MAX_WALK_METERS)
        } else {
            dayRadius
        }
    }

    fun isAgencyAllowed(agency: String?, routeType: Int, shortName: String): Boolean {
        if (excludedAgencies.isEmpty()) return true
        val group = CarrierGroup.resolve(agency, routeType, shortName)
        return excludedAgencies.none { it.trim().equals(group.key, ignoreCase = true) }
    }

    fun isLineAllowed(routeType: Int, shortName: String, agency: String? = null): Boolean {
        val normalized = shortName.trim().uppercase()
        if (excludedLines.any { it.trim().equals(normalized, ignoreCase = true) }) {
            return false
        }
        if (!isAgencyAllowed(agency, routeType, shortName)) {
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

    val activeFiltersCount: Int
        get() {
            var count = 0
            if (routePreference != RoutePreference.BEST) count++
            if (avoidTransfers) count++
            if (excludeBuses) count++
            if (enabledTransportModes != TransportMode.ALL) count++
            if (excludedLines.isNotEmpty()) count++
            if (preferredLines.isNotEmpty()) count++
            if (excludedZones.isNotEmpty()) count++
            if (excludedAgencies.isNotEmpty()) count++
            if (lowFloorOnly) count++
            if (minTransferMinutes != RoutingConfig.DEFAULT_MIN_TRANSFER_MINUTES) count++
            if (allowRiskyTransfers) count++
            if (walkingPace != WalkingPace.NORMAL) count++
            if (maxOriginWalkMeters != RoutingConfig.MAX_INITIAL_WALK_METERS.toInt()) count++
            if (maxAccessWalkMinutes != RoutingConfig.DEFAULT_ACCESS_WALK_MINUTES) count++
            return count
        }

    val hasActiveFilters: Boolean
        get() = activeFiltersCount > 0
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
    val batteryOptimizationPromptShown: Boolean = false,
    val isDeveloperModeEnabled: Boolean = false
)
