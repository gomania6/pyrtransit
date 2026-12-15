package pl.poznan.pyrtransit.ui.localization

fun AppStrings.timePickerDayHeader(): String = when (localeTag) {
    "ru" -> "День"
    "uk" -> "День"
    "pl" -> "Dzień"
    "de" -> "Tag"
    else -> "Day"
}

fun AppStrings.timePickerHourHeader(): String = when (localeTag) {
    "ru" -> "Час"
    "uk" -> "Година"
    "pl" -> "Godzina"
    "de" -> "Stunde"
    else -> "Hour"
}

fun AppStrings.timePickerMinuteHeader(): String = when (localeTag) {
    "ru" -> "Минута"
    "uk" -> "Хвилина"
    "pl" -> "Minuta"
    "de" -> "Minute"
    else -> "Minute"
}
