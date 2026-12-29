package pl.poznan.pyrtransit.ui.localization

import java.util.Locale
import pl.poznan.pyrtransit.data.map.MapDownloadStats

val AppStrings.fewerTransfers: String
    get() = when (localeTag) {
        "ru" -> "Меньше пересадок"
        "uk" -> "Менше пересадок"
        "pl" -> "Mniej przesiadek"
        "de" -> "Weniger Umstiege"
        else -> "Fewer transfers"
    }

val AppStrings.fewerTransfersDesc: String
    get() = when (localeTag) {
        "ru" -> "Можно пройти больше пешком, чтобы реже пересаживаться"
        "uk" -> "Можна пройти далі пішки, щоб рідше пересідати"
        "pl" -> "Dłuższe dojście pieszo, jeśli pozwala uniknąć przesiadki"
        "de" -> "Längere Fußwege, wenn dadurch Umstiege entfallen"
        else -> "Walk farther to avoid transfers"
    }

val AppStrings.preferredTransportLabel: String
    get() = when (localeTag) {
        "ru" -> "Предпочитаемый транспорт"
        "uk" -> "Бажаний транспорт"
        "pl" -> "Preferowany transport"
        "de" -> "Bevorzugtes Verkehrsmittel"
        else -> "Preferred transport"
    }

val AppStrings.anyTransport: String
    get() = when (localeTag) {
        "ru" -> "Любой"
        "uk" -> "Будь-який"
        "pl" -> "Dowolny"
        "de" -> "Egal"
        else -> "Any"
    }

val AppStrings.mapBackground: String
    get() = when (localeTag) {
        "ru" -> "Скачать в фоне"
        "uk" -> "Завантажити у фоні"
        "pl" -> "Pobierz w tle"
        "de" -> "Im Hintergrund laden"
        else -> "Download in background"
    }

val AppStrings.continueBackground: String
    get() = when (localeTag) {
        "ru" -> "Продолжить в фоне"
        "uk" -> "Продовжити у фоні"
        "pl" -> "Kontynuuj w tle"
        "de" -> "Im Hintergrund fortfahren"
        else -> "Continue in background"
    }

val AppStrings.mapNeeded: String
    get() = when (localeTag) {
        "ru" -> "Для отображения карты Познани скачайте её на устройство."
        "uk" -> "Щоб переглянути карту Познані, завантажте її на пристрій."
        "pl" -> "Pobierz mapę Poznania, aby wyświetlić ją na urządzeniu."
        "de" -> "Lade die Karte von Posen herunter, um sie anzuzeigen."
        else -> "Download the Poznań map to view it on this device."
    }

val AppStrings.mapQueued: String
    get() = when (localeTag) {
        "ru" -> "Ожидание сети или повторной попытки"
        "uk" -> "Очікування мережі або повторної спроби"
        "pl" -> "Oczekiwanie na sieć lub ponowną próbę"
        "de" -> "Warten auf Netzwerk oder erneuten Versuch"
        else -> "Waiting for network or retry"
    }

val AppStrings.onlyWifiMap: String
    get() = when (localeTag) {
        "ru" -> "Только по Wi-Fi"
        "uk" -> "Лише через Wi-Fi"
        "pl" -> "Tylko przez Wi-Fi"
        "de" -> "Nur über WLAN"
        else -> "Wi-Fi only"
    }

val AppStrings.pauseMap: String
    get() = when (localeTag) {
        "ru" -> "Приостановить"
        "uk" -> "Призупинити"
        "pl" -> "Wstrzymaj"
        "de" -> "Pausieren"
        else -> "Pause"
    }

val AppStrings.resumeMap: String
    get() = when (localeTag) {
        "ru" -> "Продолжить"
        "uk" -> "Продовжити"
        "pl" -> "Wznów"
        "de" -> "Fortsetzen"
        else -> "Resume"
    }

val AppStrings.mapMobileOnce: String
    get() = when (localeTag) {
        "ru" -> "Скачать через мобильную сеть"
        "uk" -> "Завантажити через мобільну мережу"
        "pl" -> "Pobierz przez sieć komórkową"
        "de" -> "Über Mobilfunk laden"
        else -> "Download using mobile data"
    }

val AppStrings.mapPreparing: String
    get() = when (localeTag) {
        "ru" -> "Подготовка загрузки карты"
        "uk" -> "Підготовка завантаження карти"
        "pl" -> "Przygotowywanie pobierania mapy"
        "de" -> "Kartendownload wird vorbereitet"
        else -> "Preparing map download"
    }

val AppStrings.mapExtras: String
    get() = when (localeTag) {
        "ru" -> "Загрузка адресов и пешеходных дорожек"
        "uk" -> "Завантаження адрес і пішохідних доріжок"
        "pl" -> "Pobieranie adresów i ścieżek pieszych"
        "de" -> "Adressen und Fußwege werden geladen"
        else -> "Downloading addresses and footpaths"
    }

val AppStrings.mapChannel: String
    get() = when (localeTag) {
        "ru" -> "Загрузка карты"
        "uk" -> "Завантаження карти"
        "pl" -> "Pobieranie mapy"
        "de" -> "Kartendownload"
        else -> "Map download"
    }

val AppStrings.mapPaused: String
    get() = when (localeTag) {
        "ru" -> "Загрузка карты приостановлена"
        "uk" -> "Завантаження карти призупинено"
        "pl" -> "Pobieranie mapy wstrzymane"
        "de" -> "Kartendownload pausiert"
        else -> "Map download paused"
    }

internal fun AppStrings.mapTransferDetails(stats: MapDownloadStats): String {
    val locale = Locale.forLanguageTag(localeTag)
    fun mb(value: Long) = String.format(locale, "%.1f", value / 1_000_000.0)
    val size = if (stats.total > 0) "${mb(stats.bytes)} / ${mb(stats.total)} MB" else "${mb(stats.bytes)} MB"
    val rate = stats.bytesPerSecond
    if (rate <= 0) return size
    val speed = if (rate >= 1_000_000) "${mb(rate)} MB/$secShort" else "${(rate / 1000).coerceAtLeast(1)} kB/$secShort"
    val eta = stats.secondsLeft?.let {
        if (it < 60) " · ≈$it $secShort" else " · ≈${it / 60} $minShort ${it % 60} $secShort"
    }.orEmpty()
    return "$size · $speed$eta"
}

val AppStrings.setupMap: String
    get() = when (localeTag) {
        "ru" -> "Офлайн-карта"
        "uk" -> "Офлайн-карта"
        "pl" -> "Mapa offline"
        "de" -> "Offline-Karte"
        else -> "Offline map"
    }

val AppStrings.setupExtras: String
    get() = when (localeTag) {
        "ru" -> "Адреса и пешеходные дорожки"
        "uk" -> "Адреси й пішохідні доріжки"
        "pl" -> "Adresy i ścieżki piesze"
        "de" -> "Adressen und Fußwege"
        else -> "Addresses and footpaths"
    }

val AppStrings.mapExtrasFailed: String
    get() = when (localeTag) {
        "ru" -> "Не удалось загрузить адреса или пешеходные дорожки"
        "uk" -> "Не вдалося завантажити адреси або пішохідні доріжки"
        "pl" -> "Nie udało się pobrać adresów lub ścieżek pieszych"
        "de" -> "Adressen oder Fußwege konnten nicht geladen werden"
        else -> "Could not download addresses or footpaths"
    }

val AppStrings.setupReady: String
    get() = when (localeTag) {
        "ru" -> "Готово"
        "uk" -> "Готово"
        "pl" -> "Gotowe"
        "de" -> "Fertig"
        else -> "Ready"
    }

val AppStrings.setupLoading: String
    get() = when (localeTag) {
        "ru" -> "Загрузка"
        "uk" -> "Завантаження"
        "pl" -> "Pobieranie"
        "de" -> "Wird geladen"
        else -> "Downloading"
    }

val AppStrings.setupPending: String
    get() = when (localeTag) {
        "ru" -> "Ожидание"
        "uk" -> "Очікування"
        "pl" -> "Oczekiwanie"
        "de" -> "Warten"
        else -> "Waiting"
    }

val AppStrings.outsideOfflineMap: String
    get() = when (localeTag) {
        "ru" -> "Вы за пределами офлайн-карты. Показываем центр Познани."
        "uk" -> "Ви за межами офлайн-карти. Показуємо центр Познані."
        "pl" -> "Jesteś poza zasięgiem mapy offline. Pokazujemy centrum Poznania."
        "de" -> "Du bist außerhalb der Offline-Karte. Wir zeigen das Zentrum von Posen."
        else -> "You're outside the offline map. Showing central Poznań."
    }
