package pl.poznan.pyrtransit.ui.localization

import pl.poznan.pyrtransit.domain.model.CarrierGroup

/**
 * Локализация фильтра блокировки перевозчиков (компактные группы)
 * для всех 5 языков приложения: PL / EN / RU / UK / DE.
 */

fun AppStrings.excludeCarriersTitle(): String = when (localeTag) {
    "ru" -> "Скрыть перевозчиков"
    "uk" -> "Приховати перевізників"
    "pl" -> "Ukryj przewoźników"
    "de" -> "Verkehrsbetriebe ausblenden"
    else -> "Hide carriers"
}

fun AppStrings.excludeCarriersSubtitle(): String = when (localeTag) {
    "ru" -> "Выбранные перевозчики исключаются при поиске — строятся альтернативные маршруты"
    "uk" -> "Обрані перевізники виключаються під час пошуку — будуються альтернативні маршрути"
    "pl" -> "Wybrani przewoźnicy są wykluczani podczas wyszukiwania — wyznaczane są trasy alternatywne"
    "de" -> "Ausgewählte Betreiber werden bei der Routensuche ausgeschlossen — es werden Alternativen gesucht"
    else -> "Selected carriers are excluded during routing so alternative paths are found"
}

fun AppStrings.carrierGroupLabel(group: CarrierGroup): String = when (group) {
    CarrierGroup.ZTM_MPK -> "ZTM / MPK"
    CarrierGroup.KW -> when (localeTag) {
        "ru" -> "Поезда KW"
        "uk" -> "Поїзди KW"
        "pl" -> "Pociągi KW"
        "de" -> "KW-Züge"
        else -> "KW Trains"
    }
    CarrierGroup.POLREGIO -> when (localeTag) {
        "ru" -> "Поезда Polregio"
        "uk" -> "Поїзди Polregio"
        "pl" -> "Pociągi Polregio"
        "de" -> "Polregio-Züge"
        else -> "Polregio Trains"
    }
    CarrierGroup.SPK_SWARZEDZ -> "Swarzędz (SPK)"
    CarrierGroup.PKS -> "PKS Poznań"
    CarrierGroup.SUBURBAN_ZTM -> when (localeTag) {
        "ru" -> "Пригородные ZTM"
        "uk" -> "Приміські ZTM"
        "pl" -> "Podmiejskie ZTM"
        "de" -> "Vorort-ZTM"
        else -> "Suburban ZTM"
    }
}

fun AppStrings.formatHiddenCarriersSummary(excludedKeys: Set<String>): String {
    val groups = CarrierGroup.entries.filter { it.key in excludedKeys }
    if (groups.isEmpty()) return ""
    val names = groups.joinToString(", ") { carrierGroupLabel(it) }
    val count = groups.size
    return when (localeTag) {
        "ru" -> "Скрыты перевозчики ($count): $names"
        "uk" -> "Приховані перевізники ($count): $names"
        "pl" -> "Ukryci przewoźnicy ($count): $names"
        "de" -> "Ausgeblendete Betreiber ($count): $names"
        else -> "Hidden carriers ($count): $names"
    }
}

fun AppStrings.resetHiddenCarriersTooltip(): String = when (localeTag) {
    "ru" -> "Сбросить фильтр перевозчиков"
    "uk" -> "Скинути фільтр перевізників"
    "pl" -> "Wyczyść filtr przewoźników"
    "de" -> "Betreiberfilter zurücksetzen"
    else -> "Clear carrier filter"
}

fun AppStrings.fromGpsPlaceholder(): String = when (localeTag) {
    "ru" -> "Откуда..."
    "uk" -> "Звідки..."
    "pl" -> "Skąd..."
    "de" -> "Von..."
    else -> "From..."
}

fun AppStrings.toFieldPlaceholder(): String = when (localeTag) {
    "ru" -> "Куда..."
    "uk" -> "Куди..."
    "pl" -> "Dokąd..."
    "de" -> "Nach..."
    else -> "To..."
}

fun AppStrings.useGpsTooltip(): String = when (localeTag) {
    "ru" -> "Определить по GPS"
    "uk" -> "Визначити за GPS"
    "pl" -> "Użyj mojej lokalizacji (GPS)"
    "de" -> "Aktuellen GPS-Standort nutzen"
    else -> "Use current GPS location"
}
