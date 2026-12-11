package pl.poznan.pyrtransit.ui.localization

/**
 * Локализация словаря транспортных средств ZTM Poznań (значки и чипы оснащения борта)
 * для всех 5 языков приложения: PL / EN / RU / UK / DE.
 */

val AppStrings.vehicleLowFloorLabel: String
    get() = when (localeTag) {
        "ru" -> "Низкий пол"
        "uk" -> "Низька підлога"
        "pl" -> "Niska podłoga"
        "de" -> "Niederflur"
        else -> "Low floor"
    }

val AppStrings.vehiclePartiallyLowFloorLabel: String
    get() = when (localeTag) {
        "ru" -> "Частично низкий пол"
        "uk" -> "Частково низька підлога"
        "pl" -> "Częściowo niska podłoga"
        "de" -> "Teilweise Niederflur"
        else -> "Partially low floor"
    }

val AppStrings.vehicleHighFloorLabel: String
    get() = when (localeTag) {
        "ru" -> "Высокий пол"
        "uk" -> "Висока підлога"
        "pl" -> "Wysoka podłoga"
        "de" -> "Hochflur"
        else -> "High floor"
    }

val AppStrings.vehicleRampLabel: String
    get() = when (localeTag) {
        "ru" -> "Пандус"
        "uk" -> "Пандус"
        "pl" -> "Rampa"
        "de" -> "Rampe"
        else -> "Ramp"
    }

val AppStrings.vehicleAirConditionerLabel: String
    get() = when (localeTag) {
        "ru" -> "Кондиционер"
        "uk" -> "Кондиціонер"
        "pl" -> "Klimatyzacja"
        "de" -> "Klimaanlage"
        else -> "A/C"
    }

val AppStrings.vehicleBicycleSpaceLabel: String
    get() = when (localeTag) {
        "ru" -> "Велосипед"
        "uk" -> "Велосипед"
        "pl" -> "Rower"
        "de" -> "Fahrrad"
        else -> "Bicycle"
    }

val AppStrings.vehicleTicketMachineLabel: String
    get() = when (localeTag) {
        "ru" -> "Билетомат"
        "uk" -> "Квиткомат"
        "pl" -> "Biletomat"
        "de" -> "Automat"
        else -> "Ticket machine"
    }

val AppStrings.vehicleDriverTicketSalesLabel: String
    get() = when (localeTag) {
        "ru" -> "Билет у водителя"
        "uk" -> "Квиток у водія"
        "pl" -> "Bilet u kierowcy"
        "de" -> "Ticket beim Fahrer"
        else -> "Driver tickets"
    }

val AppStrings.vehicleUsbChargerLabel: String
    get() = when (localeTag) {
        "ru" -> "USB-зарядка"
        "uk" -> "USB-зарядка"
        "pl" -> "USB"
        "de" -> "USB"
        else -> "USB"
    }

val AppStrings.vehicleVoiceAnnouncementLabel: String
    get() = when (localeTag) {
        "ru" -> "Голос. объявления"
        "uk" -> "Голос. оголошення"
        "pl" -> "Zapowiedzi"
        "de" -> "Ansagen"
        else -> "Voice"
    }

fun AppStrings.onboardTicketMachineHint(vehicleNumber: Int): String = when (localeTag) {
    "ru" -> "Билетомат в салоне (борт №$vehicleNumber)"
    "uk" -> "Квиткомат у салоні (борт №$vehicleNumber)"
    "pl" -> "Biletomat w pojeździe (nr taborowy $vehicleNumber)"
    "de" -> "Fahrkartenautomat im Fahrzeug (Nr. $vehicleNumber)"
    else -> "Ticket machine on board (fleet #$vehicleNumber)"
}
