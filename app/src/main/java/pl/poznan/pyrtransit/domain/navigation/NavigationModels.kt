package pl.poznan.pyrtransit.domain.navigation

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask

/**
 * Состояния конечного автомата активной поездки («Еду»).
 */
enum class TripPhase {
    /** Пеший подход к начальной остановке/платформе. */
    WALKING_TO_STOP,

    /** Ожидание прибытия транспорта на платформе. */
    WAITING_AT_STOP,

    /** Поездка внутри транспорта. */
    ON_BOARD,

    /** Переход между платформами на пересадке. */
    TRANSFER_WALK,

    /** Финальный пеший участок от последней остановки до пункта назначения. */
    FINAL_WALK,

    /** Прибытие в цель (удержание < 45 м в течение 15 сек). */
    COMPLETED
}

/**
 * Профиль энергопотребления режима сопровождения («Виртуальный пассажир»).
 */
enum class PowerTrackingMode(val key: String) {
    /** GPS активен только пешком; в салоне координаты берутся с трекера борта (с пробуждением за 60–90 с до выхода). */
    ECO("eco"),

    /** По умолчанию: в салоне > 900 м от выхода GPS спит; < 900 м включается PRIORITY_HIGH_ACCURACY. */
    BALANCED("balanced"),

    /** Постоянный GPS на протяжении всей поездки. */
    PRECISE("precise");

    fun next(): PowerTrackingMode = when (this) {
        ECO -> BALANCED
        BALANCED -> PRECISE
        PRECISE -> ECO
    }

    companion object {
        fun fromKey(key: String?): PowerTrackingMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BALANCED
    }
}

/**
 * Источник текущей отображаемой позиции пассажира.
 */
enum class PositionSource {
    /** Собственный GPS телефона (FusedLocationProviderClient). */
    DEVICE_GPS,

    /** Привязка к GPS-трекеру транспорта из vehicle_positions.pb + интерполяция по shape_id. */
    VEHICLE_TRACKER,

    /** Резервная интерполяция по расписанию + последняя известная задержка из trip_updates.pb. */
    SCHEDULE_FALLBACK
}

@Immutable
data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

@Immutable
data class DeviceLocationSample(
    val latitude: Double,
    val longitude: Double,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val accuracyMeters: Float? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Состояние гибридного пешеходного трекинга вне графа OSRM («Народные тропы»).
 */
@Immutable
data class OffGraphWalkState(
    /** true, если пользователь отклонился от линии OSRM > 28 м и стабильно сближается с целью. */
    val isUsingDirectShortcutRay: Boolean = false,
    /** Текущее отклонение от полилинии пешего маршрута в метрах. */
    val deviationMeters: Double = 0.0,
    /** Скорость сближения (Closure Rate) в м/с (> 0 — сближение с целью). */
    val closureRateMps: Double = 0.0,
    /** Расстояние по прямой до целевой остановки/точки в метрах. */
    val directDistanceMeters: Double = 0.0,
    /** Ограниченная скорость ходьбы в диапазоне 1.0–1.8 м/с. */
    val clampedSpeedMps: Double = 1.25,
    /** Динамически пересчитанное оставшееся время пешком (distance * 1.15 / clampedSpeedMps). */
    val estimatedRemainingSec: Int = 0,
    /** Начало визуального пунктирного луча (текущая позиция пользователя). */
    val rayFrom: GeoPoint? = null,
    /** Конец визуального пунктирного луча (целевая остановка/финиш). */
    val rayTo: GeoPoint? = null
)

/**
 * Предложение раннего перехвата рейса благодаря срезу пути («народной тропе»).
 */
@Immutable
data class EarlyInterceptProposal(
    val routeShortName: String,
    val tripId: String,
    val headsign: String,
    val boardingStopName: String,
    val departureInMinutes: Int,
    val minutesSaved: Int,
    val updatedJourney: TransitJourney
)

enum class WalkPaceStatus {
    /** Запас до отправления > 3 мин (зелёный). */
    COMFORTABLE,

    /** Запас от 0 до 3 мин — нужно ускориться (жёлтый). */
    HURRY,

    /** Прогнозируемое опоздание к отправлению < 0 с (красный). */
    LATE
}

enum class RerouteTriggerReason {
    /** Прогноз прибытия текущего борта + буфер пересадки > прогноз отправления следующего рейса. */
    TRANSFER_MISSED_BY_DELAY,

    /** По vehicle_positions.pb стыковочный транспорт уже прошёл платформу пересадки. */
    CONNECTING_VEHICLE_PASSED,

    /** Текущий транспорт задерживается на посадке, и другой маршрут доставит быстрее. */
    FASTER_ALTERNATIVE_ON_DELAY,

    /** Зафиксирован досрочный выход из салона (> 70 м от борта > 10 с). */
    EARLY_EXIT_DETECTED,

    /** Попутные борты на общем участке замедлились/задерживаются («эффект разведчика»). */
    SCOUT_CORRIDOR_CONGESTION,

    /** Пользователь не успевает к отправлению пешком — предложить следующий рейс. */
    LATE_FOR_BOARDING,

    /** Пользователь вручную открыл подбор альтернативного маршрута. */
    MANUAL_REQUEST
}

enum class RerouteOptionTag {
    FASTEST,
    FEWEST_TRANSFERS
}

@Immutable
data class RerouteOption(
    val tag: RerouteOptionTag,
    val journey: TransitJourney,
    /** Разница во времени прибытия относительно текущего маршрута (отрицательная = быстрее). */
    val arrivalDeltaMinutes: Int,
    /** Краткая подпись цены билета. */
    val ticketPriceLabel: String
)

@Immutable
data class RerouteProposal(
    val reason: RerouteTriggerReason,
    val isCritical: Boolean,
    val anchorStopName: String,
    val options: List<RerouteOption>,
    val createdAtMs: Long = System.currentTimeMillis(),
    val affectedRouteShortName: String? = null,
    val delayMinutes: Int = 0,
    val connectingRouteShortName: String? = null,
    val transferStopName: String? = null
)

/**
 * Зафиксированный пеший подход от области старта к остановке для локального обучения в Room.
 */
data class CompletedWalkApproach(
    val startLat: Double,
    val startLon: Double,
    val stopId: String,
    val actualDurationSec: Int,
    val estimatedOsrmDurationSec: Int
)

/**
 * Утилита округления обратного отсчёта в минутах.
 * Использует формулу `((etaMillis - nowMillis + 30_000) / 60_000).coerceAtLeast(0)`,
 * чтобы избежать «залипания» на 1 минуте.
 */
object NavigationTimeUtils {
    fun roundCountdownMinutes(etaMillis: Long, nowMillis: Long): Int {
        return ((etaMillis - nowMillis + 30_000L) / 60_000L)
            .coerceAtLeast(0L)
            .toInt()
    }

    fun secondsToEtaMillis(nowMillis: Long, nowSec: Int, targetSec: Int): Long {
        val deltaSec = (targetSec - nowSec).toLong()
        return nowMillis + deltaSec * 1_000L
    }
}

/**
 * Полный снимок состояния активной навигации «Еду».
 */
@Immutable
data class NavigationState(
    val isActive: Boolean = false,
    val journey: TransitJourney? = null,
    val phase: TripPhase = TripPhase.WALKING_TO_STOP,
    /** Индекс текущего транзитного сегмента в `journey.transitLegs`. */
    val currentTransitLegIndex: Int = 0,
    /** Индекс текущей остановки внутри текущего `TransitLeg.stops`. */
    val currentStopIndex: Int = 0,
    val stopsRemaining: Int = 0,
    val totalStopsInCurrentLeg: Int = 0,
    val powerMode: PowerTrackingMode = PowerTrackingMode.BALANCED,
    val positionSource: PositionSource = PositionSource.DEVICE_GPS,
    /** true, если сработал Dead-man switch (нет связи с трекером борта — ведём по расписанию). */
    val isScheduleFallback: Boolean = false,
    val estimatedPosition: GeoPoint? = null,
    val bearingDeg: Float? = null,
    val trackedVehicleId: String? = null,
    /** Числовой бортовой номер отслеживаемого транспорта (`0..9999`) */
    val trackedVehicleNumber: Int? = null,
    /** Битовая маска оснащения отслеживаемого борта из словаря ZTM (`0` = неизвестно) */
    val trackedVehicleEquipmentMask: Short = VehicleEquipmentMask.UNKNOWN,
    /** Расстояние до целевой точки текущего этапа (остановка посадки / высадки / финиш). */
    val distanceToTargetMeters: Double? = null,
    /** Расстояние до приближающегося транспорта в состоянии WAITING_AT_STOP. */
    val waitingVehicleDistanceMeters: Double? = null,
    /** Прогнозное время события текущего этапа (посадка / высадка / финиш) в epoch ms. */
    val etaMillis: Long = 0L,
    /** Обратный отсчёт в минутах по формуле ближайшей минуты. */
    val countdownMinutes: Int = 0,
    /** Общий прогресс маршрута 0..100%. */
    val progressPct: Int = 0,
    /** Нужно ли держать FusedLocationProviderClient включённым. */
    val gpsRequired: Boolean = true,
    /** Нужно ли использовать PRIORITY_HIGH_ACCURACY. */
    val gpsHighAccuracy: Boolean = true,
    /** Пробуждён ли GPS заранее (за 60–90 с до выхода в ECO-режиме). */
    val gpsWokenForExit: Boolean = false,
    /** Состояние «народных троп» на пешем участке. */
    val offGraphWalk: OffGraphWalkState = OffGraphWalkState(),
    /** Неблокирующее предложение раннего перехвата рейса. */
    val earlyIntercept: EarlyInterceptProposal? = null,
    /** Предложение перестроения маршрута при срыве стыковки. */
    val rerouteProposal: RerouteProposal? = null,
    /** Триггер Heads-Up оповещения перед выходом для данного индекса транзитного сегмента. */
    val exitAlertLegIndex: Int? = null,
    /** Время непрерывного нахождения в радиусе < 45 м от конечной цели (сек). */
    val destinationHoldSeconds: Int = 0,
    /** Последняя известная задержка текущего рейса (сек). */
    val currentLegDelaySec: Int = 0,
    /** Показывать ли синюю точку пользователя на карте (в ON_BOARD скрыта до «отпускания» или досрочного выхода). */
    val showUserMarker: Boolean = true,
    /** true за 150–200 м (или за 1 остановку) до высадки — точка пользователя возвращается с конусом направления. */
    val isPreExitReleaseActive: Boolean = false,
    /** true для «рейса-призрака» без GPS-трекера, когда локальный GPS телефона ведёт борт по shape_id. */
    val isGhostTripTrackerActive: Boolean = false,
    /** true при срабатывании гистерезиса досрочного выхода (> 70 м от борта > 10 с). */
    val earlyExitDetected: Boolean = false,
    /** Спроецированная на shape_id позиция активного борта (с учётом сглаживания локальным GPS). */
    val vehiclePositionOnShape: GeoPoint? = null,
    val vehicleBearingDeg: Float? = null,
    val vehicleSpeedMps: Float? = null,
    /** true, если от трекера борта нет обновлений > 45 с (прозрачность 0.55f). */
    val isVehicleTelemetryStale: Boolean = false,
    /** Прогнозируемая дополнительная задержка перегона от попутных бортов («эффект разведчика»). */
    val scoutExtraDelaySec: Int = 0,
    /** Оценка темпа ходьбы к посадке (зелёный / жёлтый / красный). */
    val walkPaceStatus: WalkPaceStatus? = null,
    /** Запас времени к моменту отправления рейса в секундах (< 0 — не успевает). */
    val walkMarginSeconds: Int? = null
)
