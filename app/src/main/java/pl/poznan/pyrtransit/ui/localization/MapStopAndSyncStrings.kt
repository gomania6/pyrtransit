package pl.poznan.pyrtransit.ui.localization

/**
 * Локализация настройки автообновления по Wi-Fi / мобильным данным
 * и интерактивного табло остановок (маршруты + виртуальное табло) на карте
 * для всех 5 языков приложения: PL / EN / RU / UK / DE.
 */

val AppStrings.autoUpdateWifiOnlyTitle: String
    get() = when (localeTag) {
        "ru" -> "Автообновление только по Wi-Fi"
        "uk" -> "Автооновлення лише через Wi-Fi"
        "pl" -> "Autoaktualizacja tylko przez Wi-Fi"
        "de" -> "Auto-Update nur über WLAN"
        else -> "Auto-update on Wi-Fi only"
    }

val AppStrings.autoUpdateWifiOnlyDesc: String
    get() = when (localeTag) {
        "ru" -> "Выключите, чтобы разрешить фоновое обновление расписания и карты через мобильные данные"
        "uk" -> "Вимкніть, щоб дозволити фонове оновлення розкладу й карти через мобільні дані"
        "pl" -> "Wyłącz, aby zezwolić na aktualizację rozkładu i mapy przez dane komórkowe"
        "de" -> "Deaktivieren, um automatische Fahrplan- und Karten-Updates über mobile Daten zu erlauben"
        else -> "Turn off to allow automatic schedule and map updates over mobile data"
    }

val AppStrings.mobileDataAutoSyncNote: String
    get() = when (localeTag) {
        "ru" -> "Фоновые обновления расписания и карты разрешены по Wi-Fi и мобильным данным."
        "uk" -> "Фонові оновлення розкладу й карти дозволені через Wi-Fi та мобільні дані."
        "pl" -> "Automatyczne aktualizacje rozkładu i mapy działają przez Wi-Fi oraz dane komórkowe."
        "de" -> "Automatische Hintergrund-Updates für Fahrplan und Karte laufen über WLAN und mobile Daten."
        else -> "Background schedule and map auto-updates are allowed over Wi-Fi and mobile data."
    }

val AppStrings.liveMapTapStopOrVehicleHint: String
    get() = when (localeTag) {
        "ru" -> "Нажмите на транспорт или остановку, чтобы открыть табло"
        "uk" -> "Натисніть на транспорт або зупинку, щоб відкрити табло"
        "pl" -> "Dotknij pojazdu lub przystanku, aby otworzyć tablicę"
        "de" -> "Tippen Sie auf ein Fahrzeug oder eine Haltestelle für die Abfahrtstafel"
        else -> "Tap a vehicle or stop to open its departure board"
    }

val AppStrings.stopBoardVirtualTab: String
    get() = when (localeTag) {
        "ru" -> "Виртуальное табло"
        "uk" -> "Віртуальне табло"
        "pl" -> "Wirtualny monitor"
        "de" -> "Abfahrtstafel"
        else -> "Virtual board"
    }

val AppStrings.stopBoardRoutesTab: String
    get() = when (localeTag) {
        "ru" -> "Маршруты"
        "uk" -> "Маршрути"
        "pl" -> "Linie"
        "de" -> "Linien"
        else -> "Routes"
    }

val AppStrings.stopBoardThisPlatform: String
    get() = when (localeTag) {
        "ru" -> "Эта платформа"
        "uk" -> "Ця платформа"
        "pl" -> "Ten słupek"
        "de" -> "Dieser Steig"
        else -> "This platform"
    }

fun AppStrings.stopBoardAllPlatforms(count: Int): String = when (localeTag) {
    "ru" -> "Вся остановка ($count)"
    "uk" -> "Уся зупинка ($count)"
    "pl" -> "Cały przystanek ($count)"
    "de" -> "Alle Steige ($count)"
    else -> "All platforms ($count)"
}

val AppStrings.stopBoardAllLinesChip: String
    get() = when (localeTag) {
        "ru" -> "Все"
        "uk" -> "Усі"
        "pl" -> "Wszystkie"
        "de" -> "Alle"
        else -> "All"
    }

val AppStrings.stopBoardNoDepartures: String
    get() = when (localeTag) {
        "ru" -> "Ближайших отправлений в ближайшие 2 часа не найдено"
        "uk" -> "Найближчих відправлень у найближчі 2 години не знайдено"
        "pl" -> "Brak odjazdów w ciągu najbliższych 2 godzin"
        "de" -> "Keine Abfahrten in den nächsten 2 Stunden gefunden"
        else -> "No departures found in the next 2 hours"
    }

val AppStrings.stopBoardNoRoutes: String
    get() = when (localeTag) {
        "ru" -> "Нет активных маршрутов на этой платформе"
        "uk" -> "Немає активних маршрутів на цій платформі"
        "pl" -> "Brak aktywnych linii na tym słupku"
        "de" -> "Keine aktiven Linien an diesem Steig"
        else -> "No active routes on this platform"
    }

val AppStrings.stopBoardOnDemandBadge: String
    get() = when (localeTag) {
        "ru" -> "По треб."
        "uk" -> "На вимогу"
        "pl" -> "NŻ"
        "de" -> "Bedarf"
        else -> "On req."
    }

val AppStrings.stopBoardScheduledLabel: String
    get() = when (localeTag) {
        "ru" -> "По расписанию"
        "uk" -> "За розкладом"
        "pl" -> "Rozkładowo"
        "de" -> "Planmäßig"
        else -> "Scheduled"
    }

fun AppStrings.vehicleUpcomingStopsHeader(count: Int): String = when (localeTag) {
    "ru" -> "Следующие остановки ($count)"
    "uk" -> "Наступні зупинки ($count)"
    "pl" -> "Następne przystanki ($count)"
    "de" -> "Nächste Haltestellen ($count)"
    else -> "Next stops ($count)"
}

val AppStrings.vehicleTerminusBadge: String
    get() = when (localeTag) {
        "ru" -> "Конечная"
        "uk" -> "Кінцева"
        "pl" -> "Meta • Koniec trasy"
        "de" -> "Endhaltestelle"
        else -> "Terminus"
    }

val AppStrings.routePinStartLabel: String
    get() = "Start"

val AppStrings.routePinMetaLabel: String
    get() = when (localeTag) {
        "pl" -> "Meta"
        "de" -> "Ziel"
        else -> "Meta"
    }

val AppStrings.schedulesSearchPlaceholder: String
    get() = when (localeTag) {
        "ru" -> "Поиск линии или остановки (напр. 12, Śródka)…"
        "uk" -> "Пошук лінії або зупинки (напр. 12, Śródka)…"
        "pl" -> "Szukaj linii lub przystanku (np. 12, Śródka)…"
        "de" -> "Linie oder Haltestelle suchen (z. B. 12, Śródka)…"
        else -> "Search line or stop (e.g. 12, Śródka)…"
    }

val AppStrings.schedulesSectionLines: String
    get() = when (localeTag) {
        "ru" -> "Линии"
        "uk" -> "Лінії"
        "pl" -> "Linie"
        "de" -> "Linien"
        else -> "Lines"
    }

val AppStrings.schedulesSectionStops: String
    get() = when (localeTag) {
        "ru" -> "Остановки"
        "uk" -> "Зупинки"
        "pl" -> "Przystanki"
        "de" -> "Haltestellen"
        else -> "Stops"
    }

val AppStrings.schedulesNoResults: String
    get() = when (localeTag) {
        "ru" -> "Линии и остановки не найдены"
        "uk" -> "Ліній та зупинок не знайдено"
        "pl" -> "Nie znaleziono linii ani przystanków"
        "de" -> "Keine passenden Linien oder Haltestellen gefunden"
        else -> "No matching lines or stops found"
    }

val AppStrings.stopBoardLiveLabel: String
    get() = when (localeTag) {
        "ru" -> "Онлайн GPS"
        "uk" -> "Онлайн GPS"
        "pl" -> "Na żywo GPS"
        "de" -> "Live-GPS"
        else -> "Live GPS"
    }

val AppStrings.stopBoardNextPrefix: String
    get() = when (localeTag) {
        "ru" -> "Ближайший"
        "uk" -> "Найближчий"
        "pl" -> "Najbliższy"
        "de" -> "Nächste"
        else -> "Next"
    }

fun AppStrings.stopBoardPlatformLabel(code: String): String = when (localeTag) {
    "ru" -> "Платф. $code"
    "uk" -> "Платф. $code"
    "pl" -> "Słupek $code"
    "de" -> "Steig $code"
    else -> "Plat. $code"
}

val AppStrings.stopBoardLocateVehicleHint: String
    get() = when (localeTag) {
        "ru" -> "Показать на карте"
        "uk" -> "Показати на карті"
        "pl" -> "Pokaż na mapie"
        "de" -> "Auf Karte zeigen"
        else -> "Show on map"
    }

/**
 * Компактный предупреждающий бейдж опережения расписания (`delaySeconds <= -60`).
 */
fun AppStrings.earlyDepartureBadge(earlyMinutes: Int): String {
    val m = earlyMinutes.coerceAtLeast(1)
    return when (localeTag) {
        "pl" -> "-$m min (przed czasem)"
        "ru" -> "-$m мин (раньше)"
        "uk" -> "-$m хв (раніше)"
        "de" -> "-$m Min. (zu früh)"
        else -> "-$m min (early)"
    }
}
