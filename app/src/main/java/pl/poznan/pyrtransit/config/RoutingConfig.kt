package pl.poznan.pyrtransit.config

import pl.poznan.pyrtransit.core.time.TransitTime

/**
 * Централизованная конфигурация движка маршрутизации (RAPTOR, Generalized Cost, GTFS-RT).
 */
object RoutingConfig {

    // Пешие подходы, кластеры остановок и радиусы
    const val MAX_INITIAL_WALK_METERS: Double = 1200.0
    const val MAX_FINAL_WALK_METERS: Double = 1200.0

    const val ACCESS_WALK_LIMIT_5_MIN: Int = 5
    const val ACCESS_WALK_LIMIT_10_MIN: Int = 10
    const val ACCESS_WALK_LIMIT_15_MIN: Int = 15
    const val DEFAULT_ACCESS_WALK_MINUTES: Int = ACCESS_WALK_LIMIT_10_MIN
    const val MIN_ACCESS_WALK_MINUTES: Int = ACCESS_WALK_LIMIT_5_MIN
    const val MAX_ACCESS_WALK_MINUTES: Int = ACCESS_WALK_LIMIT_15_MIN

    /** Опорная скорость (~5 км/ч) для перевода 5/10/15 мин в предфильтр радиуса. */
    const val ACCESS_WALK_REF_SPEED_MPS: Double = 5_000.0 / 3_600.0
    const val MAX_ACCESS_PREFILTER_STOPS: Int = 36
    const val MAX_INTERNAL_TRANSFER_WALK_METERS: Int = 400
    const val DIRECT_ALTERNATIVE_MAX_EXTRA_ARRIVAL_SEC: Int = 20 * 60

    const val DAY_MAX_WALK_METERS: Double = 1250.0
    const val NIGHT_MAX_WALK_METERS: Double = 2300.0
    const val NIGHT_MAX_ACCESS_WALK_SECONDS: Int = 30 * 60
    const val NIGHT_WALK_ONLY_MAX_METERS: Double = 2300.0

    /** Расширение стартового подхода для пригородов с редким транспортом. */
    const val SPARSE_ORIGIN_MAX_UNIQUE_LINES: Int = 2
    const val SPARSE_ORIGIN_MAX_HOUR_DEPARTURES: Int = 3
    const val SPARSE_ORIGIN_MAX_WALK_METERS: Double = 1600.0
    const val SPARSE_ORIGIN_MAX_WALK_SECONDS: Int = 25 * 60

    /** Пороги подавления длинных подходов днём при наличии быстрых остановок рядом. */
    const val NEARBY_FAST_STOP_RADIUS_METERS: Int = 500
    const val LONG_WALK_SUPPRESS_THRESHOLD_SEC: Int = 15 * 60
    const val LONG_WALK_MIN_ARRIVAL_GAIN_SEC: Int = 8 * 60
    const val LONG_WALK_COMPARISON_WINDOW_SEC: Int = 25 * 60

    /** Вклад разницы цены билета в Generalized Cost (~1.5 балла за 1.00 zł). */
    const val PRICE_PENALTY_PER_PLN: Double = 1.5

    /** Ночное окно (22:00–05:00) с расширенным пешим радиусом. */
    fun isNightWalkWindowSec(timeSec: Int): Boolean {
        val normalized = TransitTime.normalizeDaySeconds(timeSec)
        return normalized >= 22 * TransitTime.SECONDS_PER_HOUR ||
            normalized < 5 * TransitTime.SECONDS_PER_HOUR
    }

    /** Базовая расчётная скорость пешехода (~4.03 км/ч, с учётом переходов и светофоров), масштабируется по WalkingPace. */
    const val WALK_SPEED_MPS: Double = 1.12
    const val INITIAL_WALK_WEIGHT: Double = 2.2
    const val FINAL_WALK_WEIGHT: Double = 2.8
    const val TRANSFER_WALK_WEIGHT: Double = 2.0
    const val WALK_WEIGHT_CONVENIENT: Double = 3.0
    const val WALK_WEIGHT_FASTEST: Double = 1.4

    const val MAX_DIRECT_WALK_METERS: Double = 450.0
    const val STOP_ACCESS_GRAPH_PENALTY_FACTOR: Double = 1.0
    const val STOP_CLUSTER_RADIUS_METERS: Double = 350.0
    const val STOP_ORIGIN_MAX_WALK_RADIUS_METERS: Double = 900.0
    const val RAIL_ENDPOINT_CLUSTER_RADIUS_METERS: Double = 700.0

    const val MAX_ACCESS_STOP_GROUPS: Int = 20
    const val FAST_PASS_MAX_ACCESS_STOP_GROUPS: Int = 12

    // Пересадки и раунды RAPTOR
    const val MAX_ROUNDS: Int = 4
    const val TRANSFER_BASE_PENALTY_SEC: Int = 6 * 60
    const val TRANSFER_PENALTY_CONVENIENT_SEC: Int = 12 * 60
    const val TRANSFER_PENALTY_FASTEST_SEC: Int = 3 * 60

    const val MIN_TRANSFER_BUFFER_SEC: Int = 2 * 60
    const val DEFAULT_MIN_TRANSFER_MINUTES: Int = MIN_TRANSFER_BUFFER_SEC / 60
    const val SHORT_TRANSFER_WARNING_MIN_SEC: Int = 2 * 60
    const val SHORT_TRANSFER_WARNING_MAX_SEC: Int = 3 * 60

    /** Штраф за переезд целевого адреса на конечном пешем отходе (egress backtracking). */
    const val OVERSHOOT_EGRESS_PENALTY_SEC: Int = 105
    const val PARETO_WALK_BUCKET_SEC: Int = 150

    const val MIN_SAME_STOP_TRANSFER_SEC: Int = 60
    const val TRANSFER_SAFETY_BUFFER_SEC: Int = 60
    const val MAX_TRANSFER_WALK_METERS: Int = 350
    const val MAX_TRANSFER_WALK_CONVENIENT_METERS: Int = 150
    const val EVENING_MAX_TRANSFER_WALK_METERS: Int = MAX_INTERNAL_TRANSFER_WALK_METERS
    const val RAIL_TRANSFER_WALK_METERS: Int = MAX_INTERNAL_TRANSFER_WALK_METERS
    const val HUB_TRANSFER_MULTIPLIER: Double = 1.0

    const val BEST_MAX_TRANSFER_WAIT_SEC: Int = 20 * 60
    const val DAY_MAX_TRANSFER_WAIT_SEC: Int = 45 * 60
    const val NIGHT_MAX_TRANSFER_WAIT_SEC: Int = 60 * 60

    // Веса времени в пути, ожидания и видов транспорта
    const val IN_VEHICLE_WEIGHT: Double = 1.0
    const val WAITING_AT_STOP_WEIGHT: Double = 1.2
    const val EARLY_DEPARTURE_ALLOWANCE_SEC: Int = 3 * 60
    const val MAX_EXPECTED_DELAY_SEC: Int = 20 * 60
    const val RAIL_MODE_BONUS_SEC: Int = 45
    const val TRAM_MODE_BONUS_SEC: Int = 20
    const val CUSTOM_TRANSFER_BONUS_SEC: Int = 240

    // Фильтрация, дедупликация и ранжирование выдачи
    const val MAX_RESULTS_COUNT: Int = 8
    const val SUBOPTIMAL_ARRIVAL_WINDOW_SEC: Int = 15 * 60
    const val RT_DELAY_GRACE_SEC: Int = 60
    const val NOW_MODE_LOOKBACK_SEC: Int = 120
    const val DEFAULT_DEPARTED_CUTOFF_SEC: Int = 5 * 60
    const val DIRECT_ADVANTAGE_THRESHOLD_SEC: Int = 3 * 60
    const val CHAIN_DEDUP_ARRIVAL_DIFF_SEC: Int = 3 * 60
    const val CHAIN_DEDUP_DEPARTURE_DIFF_SEC: Int = 60

    const val RANGE_RAPTOR_WINDOW_SEC: Int = 210 * 60
    const val MAX_RANGE_PROBES: Int = 32
    const val MAX_UPCOMING_JUMP_MINUTES: Int = 25
    const val MAX_UPCOMING_JUMP_SEC: Int = MAX_UPCOMING_JUMP_MINUTES * 60

    const val SOFT_PARETO_SAME_ARRIVAL_MAX_DURATION_DIFF_SEC: Int = 15 * 60
    const val PARETO_BAG_CAPACITY: Int = 3
    const val MICRO_HOP_MAX_DURATION_SEC: Int = 5 * 60
    const val MICRO_HOP_MAX_EXTRA_ARRIVAL_SEC: Int = 12 * 60
    const val WAVE_GROUPING_WINDOW_SEC: Int = 5 * 60
    const val MAX_TRANSFER_WALK_FASTEST_METERS: Int = MAX_TRANSFER_WALK_METERS
    const val THREE_TRANSFER_SUPPRESS_WINDOW_SEC: Int = SUBOPTIMAL_ARRIVAL_WINDOW_SEC

    const val UPCOMING_SEARCH_HORIZON_SEC: Int = 8 * TransitTime.SECONDS_PER_HOUR
    const val EVENING_SEARCH_HORIZON_SEC: Int = 10 * TransitTime.SECONDS_PER_HOUR

    const val MIN_SIMPLE_ROUTES_TO_HIDE_TWO_TRANSFERS: Int = 5
    const val FASTEST_TWO_TRANSFER_MIN_SAVING_SEC: Int = 2 * 60
    const val MAX_MODAL_ALT_DELAY_SEC: Int = 90 * 60

    // Пороги анти-объезда и отсечения микро-поездок
    const val MIN_DIST_FOR_DETOUR_CHECK_METERS: Double = 800.0
    const val MAX_DETOUR_DISTANCE_RATIO: Double = 2.50
    const val EVENING_MAX_DETOUR_DISTANCE_RATIO: Double = 3.50
    const val MAX_MODAL_DETOUR_RATIO: Double = 2.25
    const val MAX_DETOUR_DURATION_RATIO: Double = 1.65
    const val EVENING_MAX_DETOUR_DURATION_RATIO: Double = 2.20
    const val MAX_DETOUR_EXTRA_SEC: Int = 10 * 60
    const val EVENING_MAX_DETOUR_EXTRA_SEC: Int = 20 * 60

    const val MIN_TRANSIT_LEG_DISPLACEMENT_METERS: Double = 120.0
    const val MIN_NET_TRANSIT_DISPLACEMENT_METERS: Double = 150.0
    const val MIN_PROGRESS_TOWARD_TARGET_METERS: Double = 100.0
    const val MIN_WALK_SAVING_METERS: Double = 200.0
    const val SHORT_TRIP_WALK_RATIO_MAX_DIST_METERS: Double = 1500.0
    const val MAX_SHORT_TRIP_WALK_RATIO: Double = 0.80
}
