package pl.poznan.pyrtransit.ui.localization

/**
 * Локализация индикатора актуальности результатов и скрытого «Режима разработчика»
 * для всех 5 языков приложения: PL / EN / RU / UK / DE.
 */

fun AppStrings.resultsHeaderLiveBadge(): String = when (localeTag) {
    "ru" -> "Live"
    "uk" -> "Live"
    "pl" -> "Live"
    "de" -> "Live"
    else -> "Live"
}

fun AppStrings.resultsHeaderOfflineBadge(): String = when (localeTag) {
    "ru" -> "Офлайн"
    "uk" -> "Офлайн"
    "pl" -> "Offline"
    "de" -> "Offline"
    else -> "Offline"
}

fun AppStrings.devModeCountdownMessage(remainingTaps: Int): String = when (localeTag) {
    "ru" -> when (remainingTaps) {
        1 -> "Ещё 1 нажатие, чтобы включить режим разработчика"
        else -> "Ещё $remainingTaps нажатия, чтобы включить режим разработчика"
    }
    "uk" -> when (remainingTaps) {
        1 -> "Ще 1 натискання, щоб увімкнути режим розробника"
        else -> "Ще $remainingTaps натискання, щоб увімкнути режим розробника"
    }
    "pl" -> when (remainingTaps) {
        1 -> "Jeszcze 1 kliknięcie, aby włączyć tryb deweloperski"
        else -> "Jeszcze $remainingTaps kliknięcia, aby włączyć tryb deweloperski"
    }
    "de" -> when (remainingTaps) {
        1 -> "Noch 1 Tipp, um den Entwicklermodus zu aktivieren"
        else -> "Noch $remainingTaps Tipps, um den Entwicklermodus zu aktivieren"
    }
    else -> when (remainingTaps) {
        1 -> "1 more tap to enable developer mode"
        else -> "$remainingTaps more taps to enable developer mode"
    }
}

fun AppStrings.devModeEnabledMessage(): String = when (localeTag) {
    "ru" -> "Режим разработчика включён"
    "uk" -> "Режим розробника увімкнено"
    "pl" -> "Tryb deweloperski włączony"
    "de" -> "Entwicklermodus aktiviert"
    else -> "Developer mode enabled"
}

fun AppStrings.devModeSectionTitle(): String = when (localeTag) {
    "ru" -> "Режим разработчика"
    "uk" -> "Режим розробника"
    "pl" -> "Tryb deweloperski"
    "de" -> "Entwicklermodus"
    else -> "Developer mode"
}

fun AppStrings.devModeSectionSubtitle(): String = when (localeTag) {
    "ru" -> "Телеметрия RouteTimeline, кэш и сводка баз"
    "uk" -> "Телеметрія RouteTimeline, кеш та зведення баз"
    "pl" -> "Telemetria RouteTimeline, pamięć podręczna i bazy"
    "de" -> "RouteTimeline-Telemetrie, Cache & Offline-Datenbanken"
    else -> "RouteTimeline telemetry, cache & offline databases"
}

fun AppStrings.devModeToggleLabel(): String = when (localeTag) {
    "ru" -> "Включить режим разработчика"
    "uk" -> "Увімкнути режим розробника"
    "pl" -> "Włącz tryb deweloperski"
    "de" -> "Entwicklermodus aktivieren"
    else -> "Enable developer mode"
}

fun AppStrings.devModeClearRouteCacheButton(): String = when (localeTag) {
    "ru" -> "Очистить кэш маршрутов"
    "uk" -> "Очистити кеш маршрутів"
    "pl" -> "Wyczyść pamięć podręczną tras"
    "de" -> "Routen-Cache leeren"
    else -> "Clear route cache"
}

fun AppStrings.devModeCacheClearedMessage(): String = when (localeTag) {
    "ru" -> "Сессионный кэш маршрутов очищен"
    "uk" -> "Сесійний кеш маршрутів очищено"
    "pl" -> "Pamięć podręczna tras została wyczyszczona"
    "de" -> "Routen-Cache wurde geleert"
    else -> "Session route cache cleared"
}

fun AppStrings.devModeOfflineDbSummaryTitle(): String = when (localeTag) {
    "ru" -> "Офлайн-базы данных"
    "uk" -> "Офлайн-бази даних"
    "pl" -> "Podsumowanie baz offline"
    "de" -> "Offline-Datenbanken"
    else -> "Offline databases summary"
}

fun AppStrings.devModeGtfsLabel(buildDate: String, feedVersion: String): String {
    val ver = feedVersion.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
    return when (localeTag) {
        "ru" -> "Граф GTFS: $buildDate$ver"
        "uk" -> "Граф GTFS: $buildDate$ver"
        "pl" -> "Graf GTFS: $buildDate$ver"
        "de" -> "GTFS-Graph: $buildDate$ver"
        else -> "GTFS graph: $buildDate$ver"
    }
}

fun AppStrings.devModeStopsCountLabel(count: Int): String = when (localeTag) {
    "ru" -> "Остановок в графе: $count"
    "uk" -> "Зупинок у графі: $count"
    "pl" -> "Przystanki w grafie: $count"
    "de" -> "Haltestellen im Graph: $count"
    else -> "Stops in graph: $count"
}

fun AppStrings.devModeVehiclesCountLabel(count: Int): String = when (localeTag) {
    "ru" -> "Бортов в словаре ZTM: $count"
    "uk" -> "Бортів у словнику ZTM: $count"
    "pl" -> "Pojazdy w słowniku ZTM: $count"
    "de" -> "Fahrzeuge im ZTM-Wörterbuch: $count"
    else -> "Vehicles in ZTM dictionary: $count"
}

fun AppStrings.devModeSalesPointsCountLabel(count: Int): String = when (localeTag) {
    "ru" -> "Точек продаж билетов: $count"
    "uk" -> "Точок продажу квитків: $count"
    "pl" -> "Punkty sprzedaży biletów: $count"
    "de" -> "Ticketverkaufsstellen: $count"
    else -> "Ticket sales points: $count"
}

fun AppStrings.devModeRecentTimelinesTitle(): String = when (localeTag) {
    "ru" -> "Последние 5 замеров RouteTimeline"
    "uk" -> "Останні 5 вимірів RouteTimeline"
    "pl" -> "Ostatnie 5 pomiarów RouteTimeline"
    "de" -> "Letzte 5 RouteTimeline-Messungen"
    else -> "Last 5 RouteTimeline runs"
}

fun AppStrings.devModeNoTimelinesYet(): String = when (localeTag) {
    "ru" -> "В этой сессии маршруты ещё не строились"
    "uk" -> "У цій сесії маршрути ще не будувалися"
    "pl" -> "Brak wyszukiwań tras w tej sesji"
    "de" -> "Noch keine Routensuchen in dieser Sitzung"
    else -> "No route searches recorded in this session yet"
}

fun AppStrings.devModeCopyLogButton(): String = when (localeTag) {
    "ru" -> "Копировать лог"
    "uk" -> "Копіювати лог"
    "pl" -> "Kopiuj log"
    "de" -> "Log kopieren"
    else -> "Copy log"
}

fun AppStrings.devModeCopyAllReportButton(): String = when (localeTag) {
    "ru" -> "Копировать полный отчёт"
    "uk" -> "Копіювати повний звіт"
    "pl" -> "Kopiuj pełny raport"
    "de" -> "Vollständigen Bericht kopieren"
    else -> "Copy full report"
}

fun AppStrings.devModeCopiedToClipboard(): String = when (localeTag) {
    "ru" -> "Отчёт скопирован в буфер обмена"
    "uk" -> "Звіт скопійовано до буфера обміну"
    "pl" -> "Skopiowano raport do schowka"
    "de" -> "Bericht in die Zwischenablage kopiert"
    else -> "Report copied to clipboard"
}

fun AppStrings.reportRouteProblemMenuItem(): String = when (localeTag) {
    "ru" -> "Сообщить о проблеме с маршрутом"
    "uk" -> "Повідомити про проблему з маршрутом"
    "pl" -> "Zgłoś problem z trasą"
    "de" -> "Routenproblem melden"
    else -> "Report route issue"
}

fun AppStrings.reportRouteProblemMoreOptions(): String = when (localeTag) {
    "ru" -> "Ещё"
    "uk" -> "Ще"
    "pl" -> "Więcej opcji"
    "de" -> "Mehr Optionen"
    else -> "More options"
}
