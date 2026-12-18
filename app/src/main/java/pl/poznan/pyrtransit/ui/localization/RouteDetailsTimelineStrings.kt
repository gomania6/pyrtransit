package pl.poznan.pyrtransit.ui.localization

import java.util.Locale

/**
 * Локализация карточек таймлайна в деталях маршрута (пешие участки, пересадки, интервалы, остановки)
 * для всех 5 языков приложения: RU / UK / PL / EN / DE.
 */

fun AppStrings.formatWalkDistance(distanceMeters: Int): String {
    if (distanceMeters >= 1000) {
        val km = String.format(Locale.US, "%.1f", distanceMeters / 1000.0)
        val unit = when (localeTag) {
            "ru", "uk" -> "км"
            else -> "km"
        }
        return "$km $unit"
    }
    return "$distanceMeters $metersShort"
}

fun AppStrings.walkCardTitle(distanceMeters: Int, minutes: Int): String {
    val dist = formatWalkDistance(distanceMeters)
    return when (localeTag) {
        "ru" -> "Идти пешком: $dist • $minutes $minShort"
        "uk" -> "Йти пішки: $dist • $minutes $minShort"
        "pl" -> "Idź pieszo: $dist • $minutes $minShort"
        "de" -> "Zu Fuß: $dist • $minutes $minShort"
        else -> "Walk: $dist • $minutes $minShort"
    }
}

fun AppStrings.walkCardSubtitle(targetName: String, isToStop: Boolean): String = when (localeTag) {
    "ru" -> if (isToStop) "до остановки $targetName" else "до $targetName"
    "uk" -> if (isToStop) "до зупинки $targetName" else "до $targetName"
    "pl" -> if (isToStop) "do przystanku $targetName" else "do $targetName"
    "de" -> if (isToStop) "zur Haltestelle $targetName" else "nach $targetName"
    else -> if (isToStop) "to stop $targetName" else "to $targetName"
}

fun AppStrings.transferAtStopTitle(stopName: String): String = when (localeTag) {
    "ru" -> "Пересадка на $stopName"
    "uk" -> "Пересадка на $stopName"
    "pl" -> "Przesiadka na $stopName"
    "de" -> "Umstieg an $stopName"
    else -> "Transfer at $stopName"
}

fun AppStrings.transferToStopTitle(toStopName: String): String = when (localeTag) {
    "ru" -> "Пересадка → $toStopName"
    "uk" -> "Пересадка → $toStopName"
    "pl" -> "Przesiadka → $toStopName"
    "de" -> "Umstieg → $toStopName"
    else -> "Transfer → $toStopName"
}

val AppStrings.waitingLabel: String
    get() = when (localeTag) {
        "ru" -> "Ожидание"
        "uk" -> "Очікування"
        "pl" -> "Oczekiwanie"
        "de" -> "Wartezeit"
        else -> "Waiting"
    }

fun AppStrings.intervalEveryMinutes(minutes: Int): String = when (localeTag) {
    "ru" -> "Интервал: каждые $minutes $minShort"
    "uk" -> "Інтервал: кожні $minutes $minShort"
    "pl" -> "Interwał: co $minutes $minShort"
    "de" -> "Takt: alle $minutes $minShort"
    else -> "Interval: every $minutes $minShort"
}

fun AppStrings.stopsCountFull(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when (localeTag) {
        "ru" -> {
            val word = when {
                mod100 in 11..19 -> "остановок"
                mod10 == 1 -> "остановка"
                mod10 in 2..4 -> "остановки"
                else -> "остановок"
            }
            "$count $word"
        }
        "uk" -> {
            val word = when {
                mod100 in 11..19 -> "зупинок"
                mod10 == 1 -> "зупинка"
                mod10 in 2..4 -> "зупинки"
                else -> "зупинок"
            }
            "$count $word"
        }
        "pl" -> {
            val word = when {
                count == 1 -> "przystanek"
                mod100 !in 12..14 && mod10 in 2..4 -> "przystanki"
                else -> "przystanków"
            }
            "$count $word"
        }
        "de" -> if (count == 1) "$count Haltestelle" else "$count Haltestellen"
        else -> if (count == 1) "$count stop" else "$count stops"
    }
}

val AppStrings.possibleTraffic: String
    get() = when (localeTag) {
        "ru" -> "Возможны пробки"
        "uk" -> "Можливі затори"
        "pl" -> "Możliwe korki"
        "de" -> "Stau möglich"
        else -> "Possible congestion"
    }

fun AppStrings.transferRisk(line: String): String = when (localeTag) {
    "ru" -> "Риск не успеть на №$line"
    "uk" -> "Ризик не встигнути на №$line"
    "pl" -> "Możesz nie zdążyć na linię $line"
    "de" -> "Anschluss an Linie $line gefährdet"
    else -> "You may miss line $line"
}

val AppStrings.insufficientTime: String
    get() = when (localeTag) {
        "ru" -> "Времени на пересадку не хватает"
        "uk" -> "Бракує часу на пересадку"
        "pl" -> "Za mało czasu na przesiadkę"
        "de" -> "Zu wenig Zeit zum Umsteigen"
        else -> "Not enough time to transfer"
    }

val AppStrings.timelineTransfer: String
    get() = when (localeTag) {
        "ru" -> "Пересадка"
        "uk" -> "Пересадка"
        "pl" -> "Przesiadka"
        "de" -> "Umstieg"
        else -> "Transfer"
    }
