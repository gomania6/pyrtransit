package pl.poznan.pyrtransit.domain.model

import androidx.compose.runtime.Immutable

/**
 * Найденный адрес в Познани и агломерации (Geocoder / Nominatim).
 */
@Immutable
data class AddressResult(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val isPoi: Boolean = false
)

/**
 * Унифицированная точка маршрута (Пункт А или Пункт Б):
 * либо объединённая остановка [Stop], либо произвольный адрес [Address].
 */
@Immutable
sealed interface RouteEndpoint {
    val displayName: String
    val latitude: Double
    val longitude: Double

    @Immutable
    data class Stop(val group: StopGroup) : RouteEndpoint {
        override val displayName: String get() = group.displayName
        override val latitude: Double get() = group.latitude
        override val longitude: Double get() = group.longitude
    }

    @Immutable
    data class Address(val address: AddressResult) : RouteEndpoint {
        override val displayName: String get() = address.displayName
        override val latitude: Double get() = address.latitude
        override val longitude: Double get() = address.longitude
    }
}

enum class TimeQueryMode {
    DEPART_AT,
    ARRIVE_BY
}

/**
 * Запланированное время и дата поездки:
 * - [timeSec] == null и [dateEpochDay] == null -> «Сейчас» (текущее время)
 * - [dateEpochDay] == null -> сегодня; иначе конкретная дата (LocalDate.ofEpochDay)
 * - [mode] == DEPART_AT -> выезд в [timeSec]
 * - [mode] == ARRIVE_BY -> прибытие не позже [timeSec]
 */
@Immutable
data class PlannedTime(
    val mode: TimeQueryMode = TimeQueryMode.DEPART_AT,
    val timeSec: Int? = null,
    val dateEpochDay: Long? = null
) {
    val isNow: Boolean get() = timeSec == null && dateEpochDay == null

    fun resolveDate(today: java.time.LocalDate): java.time.LocalDate =
        dateEpochDay?.let { java.time.LocalDate.ofEpochDay(it) } ?: today
}

/**
 * Параметры запроса маршрута, передаваемые между HomeScreen и RouteResultsScreen.
 */
@Immutable
data class RouteSearchRequest(
    /** `null` = старт от текущего GPS-местоположения */
    val from: RouteEndpoint? = null,
    val to: RouteEndpoint,
    val plannedTime: PlannedTime = PlannedTime(),
    /** Опциональная промежуточная точка маршрута (`Via` / «Через») */
    val via: RouteEndpoint? = null,
    /** Минимальный буфер пересадки/паузы в точке `Via` в секундах (по умолчанию 2 минуты) */
    val viaPauseSec: Int = DEFAULT_VIA_PAUSE_SEC
) {
    companion object {
        const val DEFAULT_VIA_PAUSE_SEC: Int = 120
    }
}
