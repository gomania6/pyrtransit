package pl.poznan.pyrtransit.domain.model

import pl.poznan.pyrtransit.data.local.QuickDestination
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import pl.poznan.pyrtransit.data.local.SavedPlace
import java.util.Locale

/**
 * Единый резолвер подписей плиток быстрого доступа на главном экране:
 * - Системные слоты (`HOME` / `WORK` / `CENTER`) без пользовательского переименования всегда
 *   отображаются на текущем выбранном языке приложения (`PL / EN / RU / UK / DE`).
 * - Если пользователь создал собственную плитку ([SavedPlace]) или вручную переименовал
 *   стандартную плитку (`customLabel`, напр. «Uczelnia», «Бабушка», «Siłownia»),
 *   заданное пользователем имя никогда не перезаписывается при смене языка.
 */
object QuickDestinationLabelResolver {

    /**
     * Набор стандартных системных подписей (включая legacy-значения из ранних версий),
     * чтобы не путать ранее сохранённые дефолтные подписи с кастомным пользовательским именем.
     */
    private val SYSTEM_PRESET_LABELS_NORMALIZED: Set<String> = setOf(
        // PL
        "dom", "praca", "centrum", "do domu", "do pracy", "do centrum",
        // EN
        "home", "work", "center", "centre",
        // RU
        "дом", "домой", "работа", "на работу", "центр", "в центр",
        // UK
        "дім", "додому", "робота", "на роботу", "у центр",
        // DE
        "zuhause", "arbeit", "zentrum",
        // Gwara poznańska
        "chata", "fyrtel"
    )

    fun isSystemPresetLabel(label: String?): Boolean {
        val norm = label?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return norm.isEmpty() || norm in SYSTEM_PRESET_LABELS_NORMALIZED
    }

    /**
     * Возвращает отображаемый заголовок стандартной плитки быстрого доступа:
     * пользовательское имя ([QuickDestination.customLabel]) сохраняется неизменным,
     * иначе подставляется локализованный системный пресет текущего языка.
     */
    fun resolveQuickTileTitle(
        destination: QuickDestination,
        localizedHome: String,
        localizedWork: String,
        localizedCenter: String
    ): String {
        val userLabel = destination.customLabel?.trim()
        if (!userLabel.isNullOrEmpty() && !isSystemPresetLabel(userLabel)) {
            return userLabel
        }
        return when (destination.slot) {
            QuickDestinationSlot.HOME -> localizedHome
            QuickDestinationSlot.WORK -> localizedWork
            QuickDestinationSlot.CENTER -> localizedCenter
        }
    }

    /**
     * Возвращает отображаемое имя пользовательской плитки ([SavedPlace]):
     * всегда сохраняет введённое пользователем название без перевода и перезаписи.
     */
    fun resolveCustomPlaceTitle(place: SavedPlace): String = place.title
}
