package pl.poznan.pyrtransit.ui.localization

import pl.poznan.pyrtransit.domain.navigation.PositionSource
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import pl.poznan.pyrtransit.domain.navigation.RerouteOptionTag
import pl.poznan.pyrtransit.domain.navigation.RerouteProposal
import pl.poznan.pyrtransit.domain.navigation.RerouteTriggerReason
import pl.poznan.pyrtransit.domain.navigation.TripPhase

/**
 * Локализация режима активного сопровождения поездки («Еду» / Live Navigation & Virtual Rider)
 * на все 5 языков приложения: PL / EN / RU / UK / DE.
 */

val AppStrings.navGoButton: String
    get() = when (localeTag) {
        "ru" -> "Еду"
        "uk" -> "Їду"
        "pl" -> "Jadę"
        "de" -> "Los"
        else -> "Go"
    }

val AppStrings.navResumeTripAction: String
    get() = when (localeTag) {
        "ru" -> "Вернуться"
        "uk" -> "Повернутися"
        "pl" -> "Wróć"
        "de" -> "Zurück"
        else -> "Resume"
    }

val AppStrings.navActiveTripBannerTitle: String
    get() = when (localeTag) {
        "ru" -> "Активная поездка"
        "uk" -> "Активна поїздка"
        "pl" -> "Aktywna podróż"
        "de" -> "Aktive Fahrt"
        else -> "Active trip"
    }

val AppStrings.navStopShort: String
    get() = when (localeTag) {
        "ru" -> "Прекратить"
        "uk" -> "Припинити"
        "pl" -> "Zakończ"
        "de" -> "Beenden"
        else -> "Stop"
    }

val AppStrings.navStopDialogTitle: String
    get() = when (localeTag) {
        "ru" -> "Прекратить поездку?"
        "uk" -> "Припинити поїздку?"
        "pl" -> "Zakończyć podróż?"
        "de" -> "Fahrt beenden?"
        else -> "Stop trip?"
    }

val AppStrings.navStopDialogBody: String
    get() = when (localeTag) {
        "ru" -> "Активное сопровождение и фоновое уведомление будут остановлены."
        "uk" -> "Активний супровід і фонове сповіщення буде зупинено."
        "pl" -> "Aktywna nawigacja i powiadomienie w tle zostaną zatrzymane."
        "de" -> "Aktive Begleitung und Hintergrund-Benachrichtigung werden gestoppt."
        else -> "Active navigation and the background notification will be stopped."
    }

val AppStrings.navContinueTripAction: String
    get() = when (localeTag) {
        "ru" -> "Продолжить"
        "uk" -> "Продовжити"
        "pl" -> "Kontynuuj"
        "de" -> "Weiter"
        else -> "Continue"
    }

val AppStrings.navImOnBoardAction: String
    get() = when (localeTag) {
        "ru" -> "Я в салоне"
        "uk" -> "Я в салоні"
        "pl" -> "Jestem w pojeździe"
        "de" -> "Ich bin eingestiegen"
        else -> "I'm on board"
    }

val AppStrings.navRerouteShortAction: String
    get() = when (localeTag) {
        "ru" -> "Перестроить"
        "uk" -> "Перебудувати"
        "pl" -> "Przelicz trasę"
        "de" -> "Neu berechnen"
        else -> "Reroute"
    }

val AppStrings.navRerouteQuestion: String
    get() = when (localeTag) {
        "ru" -> "Перестроить маршрут?"
        "uk" -> "Перебудувати маршрут?"
        "pl" -> "Przeliczyć trasę?"
        "de" -> "Route neu berechnen?"
        else -> "Reroute trip?"
    }

val AppStrings.navRerouteSheetTitle: String
    get() = when (localeTag) {
        "ru" -> "Перестроение маршрута"
        "uk" -> "Перебудова маршруту"
        "pl" -> "Nowa trasa"
        "de" -> "Routenalternativen"
        else -> "Reroute options"
    }

fun AppStrings.navRerouteFromStop(stopName: String): String = when (localeTag) {
    "ru" -> "От остановки: $stopName"
    "uk" -> "Від зупинки: $stopName"
    "pl" -> "Z przystanku: $stopName"
    "de" -> "Ab Haltestelle: $stopName"
    else -> "From stop: $stopName"
}

val AppStrings.navRerouteOptionsButton: String
    get() = when (localeTag) {
        "ru" -> "Варианты"
        "uk" -> "Варіанти"
        "pl" -> "Opcje"
        "de" -> "Optionen"
        else -> "Options"
    }

val AppStrings.navRerouteScheduleNotLoaded: String
    get() = when (localeTag) {
        "ru" -> "Граф расписания ещё не загружен"
        "uk" -> "Граф розкладу ще не завантажено"
        "pl" -> "Rozkład jazdy nie jest jeszcze załadowany"
        "de" -> "Fahrplan ist noch nicht geladen"
        else -> "Schedule graph is not loaded yet"
    }

val AppStrings.navRerouteNoAlternatives: String
    get() = when (localeTag) {
        "ru" -> "Нет более быстрых альтернативных маршрутов"
        "uk" -> "Немає швидших альтернативних маршрутів"
        "pl" -> "Brak szybszych tras alternatywnych"
        "de" -> "Keine schnelleren Alternativrouten verfügbar"
        else -> "No faster alternative routes found"
    }

val AppStrings.navScheduleFallbackBanner: String
    get() = when (localeTag) {
        "ru" -> "Ведём по расписанию (нет связи с трекером борта)"
        "uk" -> "Ведемо за розкладом (немає зв'язку з трекером борту)"
        "pl" -> "Prowadzimy wg rozkładu (brak sygnału GPS pojazdu)"
        "de" -> "Führung nach Fahrplan (kein Fahrzeug-GPS-Signal)"
        else -> "Following schedule (no vehicle tracker signal)"
    }

val AppStrings.navFollowPositionTooltip: String
    get() = when (localeTag) {
        "ru" -> "Следовать за позицией"
        "uk" -> "Слідкувати за позицією"
        "pl" -> "Śledź pozycję"
        "de" -> "Position folgen"
        else -> "Follow position"
    }

fun AppStrings.navPhaseTitle(phase: TripPhase): String = when (phase) {
    TripPhase.WALKING_TO_STOP -> when (localeTag) {
        "ru" -> "Пешком к остановке"
        "uk" -> "Пішки до зупинки"
        "pl" -> "Pieszo na przystanek"
        "de" -> "Zu Fuß zur Haltestelle"
        else -> "Walking to stop"
    }
    TripPhase.WAITING_AT_STOP -> when (localeTag) {
        "ru" -> "Ожидание на платформе"
        "uk" -> "Очікування на платформі"
        "pl" -> "Oczekiwanie na przystanku"
        "de" -> "Warten an der Haltestelle"
        else -> "Waiting at stop"
    }
    TripPhase.ON_BOARD -> when (localeTag) {
        "ru" -> "В транспорте"
        "uk" -> "У транспорті"
        "pl" -> "W pojeździe"
        "de" -> "Im Fahrzeug"
        else -> "On board"
    }
    TripPhase.TRANSFER_WALK -> when (localeTag) {
        "ru" -> "Переход на пересадку"
        "uk" -> "Перехід на пересадку"
        "pl" -> "Przesiadka"
        "de" -> "Umstieg zu Fuß"
        else -> "Transfer walk"
    }
    TripPhase.FINAL_WALK -> when (localeTag) {
        "ru" -> "Финальный путь пешком"
        "uk" -> "Фінальний шлях пішки"
        "pl" -> "Dojście do celu"
        "de" -> "Fußweg zum Ziel"
        else -> "Final walk"
    }
    TripPhase.COMPLETED -> when (localeTag) {
        "ru" -> "Прибытие в цель"
        "uk" -> "Прибуття до цілі"
        "pl" -> "Dotarłeś do celu"
        "de" -> "Ziel erreicht"
        else -> "Arrived"
    }
}

fun AppStrings.navPowerModeShort(mode: PowerTrackingMode): String = when (mode) {
    PowerTrackingMode.ECO -> when (localeTag) {
        "ru" -> "Эко"
        "uk" -> "Еко"
        "pl" -> "Eko"
        "de" -> "Öko"
        else -> "Eco"
    }
    PowerTrackingMode.BALANCED -> when (localeTag) {
        "ru" -> "Баланс"
        "uk" -> "Баланс"
        "pl" -> "Balans"
        "de" -> "Ausgeglichen"
        else -> "Balanced"
    }
    PowerTrackingMode.PRECISE -> when (localeTag) {
        "ru" -> "Точный GPS"
        "uk" -> "Точний GPS"
        "pl" -> "Stały GPS"
        "de" -> "Dauer-GPS"
        else -> "Always GPS"
    }
}

val AppStrings.navPowerModeSettingsTitle: String
    get() = when (localeTag) {
        "ru" -> "Режим трекинга «Еду» (Виртуальный пассажир)"
        "uk" -> "Режим трекінгу «Їду» (Віртуальний пасажир)"
        "pl" -> "Tryb śledzenia «Jadę» (Wirtualny pasażer)"
        "de" -> "Tracking-Modus «Los» (Virtueller Fahrgast)"
        else -> "Live Navigation tracking mode (Virtual Rider)"
    }

fun AppStrings.navPowerModeSettingsDesc(mode: PowerTrackingMode): String = when (mode) {
    PowerTrackingMode.ECO -> when (localeTag) {
        "ru" -> "Экономный: GPS спит в транспорте, позиция берётся с трекера борта (пробуждение за 60–90 с до выхода)."
        "uk" -> "Економний: GPS спить у транспорті, позиція береться з трекера борту (пробудження за 60–90 с до виходу)."
        "pl" -> "Oszczędny: GPS śpi w pojeździe, pozycja pochodzi z nadajnika pojazdu (wybudzenie 60–90 s przed wysiadką)."
        "de" -> "Sparsam: GPS ruht im Fahrzeug, Position über Fahrzeug-Tracker (Weckruf 60–90 s vor Ausstieg)."
        else -> "Eco: phone GPS sleeps on board and tracks via vehicle feed (wakes 60–90s before alighting)."
    }
    PowerTrackingMode.BALANCED -> when (localeTag) {
        "ru" -> "Сбалансированный: GPS спит > 900 м от выхода, ближе 900 м включается высокая точность."
        "uk" -> "Збалансований: GPS спить > 900 м від виходу, ближче 900 м вмикається висока точність."
        "pl" -> "Zbalansowany: GPS śpi > 900 m od przystanku wysiadki, bliżej 900 m włącza wysoką dokładność."
        "de" -> "Ausgeglichen: GPS ruht > 900 m vor Ausstieg, innerhalb 900 m hohe Genauigkeit."
        else -> "Balanced: GPS sleeps > 900 m from exit stop, switches to high accuracy within 900 m."
    }
    PowerTrackingMode.PRECISE -> when (localeTag) {
        "ru" -> "Точный: постоянный GPS на протяжении всей поездки."
        "uk" -> "Точний: постійний GPS протягом усієї поїздки."
        "pl" -> "Dokładny: stały GPS telefonu przez całą podróż."
        "de" -> "Präzise: durchgehendes GPS während der gesamten Fahrt."
        else -> "Precise: continuous phone GPS throughout the entire trip."
    }
}

fun AppStrings.navPositionSourceLabel(source: PositionSource, gpsRequired: Boolean): String = when {
    source == PositionSource.SCHEDULE_FALLBACK -> when (localeTag) {
        "ru" -> "Источник: расписание + задержка"
        "uk" -> "Джерело: розклад + затримка"
        "pl" -> "Źródło: rozkład + opóźnienie"
        "de" -> "Quelle: Fahrplan + Verspätung"
        else -> "Source: schedule + delay"
    }
    source == PositionSource.VEHICLE_TRACKER && !gpsRequired -> when (localeTag) {
        "ru" -> "Виртуальный пассажир • GPS телефона спит"
        "uk" -> "Віртуальний пасажир • GPS телефону спить"
        "pl" -> "Wirtualny pasażer • GPS telefonu śpi"
        "de" -> "Virtueller Fahrgast • Handy-GPS ruht"
        else -> "Virtual Rider • Phone GPS sleeping"
    }
    source == PositionSource.VEHICLE_TRACKER -> when (localeTag) {
        "ru" -> "Трекер борта + пробуждение GPS"
        "uk" -> "Трекер борту + пробудження GPS"
        "pl" -> "Nadajnik pojazdu + wybudzanie GPS"
        "de" -> "Fahrzeug-Tracker + GPS-Weckruf"
        else -> "Vehicle tracker + GPS wake-up"
    }
    else -> when (localeTag) {
        "ru" -> "Источник: GPS телефона"
        "uk" -> "Джерело: GPS телефону"
        "pl" -> "Źródło: GPS telefonu"
        "de" -> "Quelle: Handy-GPS"
        else -> "Source: Phone GPS"
    }
}

fun AppStrings.navEarlyInterceptText(route: String, mins: Int): String = when (localeTag) {
    "ru" -> "Успеваете на более ранний $route (через $mins мин) — переключить?"
    "uk" -> "Встигаєте на раніший $route (через $mins хв) — перемкнути?"
    "pl" -> "Zdążysz na wcześniejszy $route (za $mins min) — przełączyć?"
    "de" -> "Frühere Linie $route erreichbar (in $mins Min.) — wechseln?"
    else -> "You can catch earlier $route (in $mins min) — switch?"
}

val AppStrings.navYesShort: String
    get() = when (localeTag) {
        "ru" -> "Да"
        "uk" -> "Так"
        "pl" -> "Tak"
        "de" -> "Ja"
        else -> "Yes"
    }

val AppStrings.navMinUnit: String
    get() = when (localeTag) {
        "ru" -> "мин"
        "uk" -> "хв"
        "pl" -> "min"
        "de" -> "Min."
        else -> "min"
    }

val AppStrings.navMeterUnit: String
    get() = when (localeTag) {
        "ru", "uk" -> "м"
        else -> "m"
    }

fun AppStrings.navCountdownText(mins: Int): String =
    if (mins <= 0) "<1 $navMinUnit" else "$mins $navMinUnit"

/**
 * Подробное описание причины перестроения маршрута с указанием маршрута и времени опоздания.
 */
fun AppStrings.navRerouteSubtitle(proposal: RerouteProposal): String {
    val line = proposal.affectedRouteShortName?.takeIf { it.isNotBlank() }
    val nextLine = proposal.connectingRouteShortName?.takeIf { it.isNotBlank() }
    val delay = proposal.delayMinutes
    val delayStr = if (delay > 0) "+$delay $navMinUnit" else ""

    val linePrefix = when (localeTag) {
        "ru" -> "линия"
        "uk" -> "лінія"
        "pl" -> "linia"
        "de" -> "Linie"
        else -> "line"
    }

    val routeDetail = when {
        line != null && nextLine != null && delayStr.isNotEmpty() -> "$linePrefix $line ($delayStr) → $nextLine"
        line != null && nextLine != null -> "$linePrefix $line → $nextLine"
        line != null && delayStr.isNotEmpty() -> "$linePrefix $line ($delayStr)"
        line != null -> "$linePrefix $line"
        delayStr.isNotEmpty() -> delayStr
        else -> ""
    }

    return when (proposal.reason) {
        RerouteTriggerReason.TRANSFER_MISSED_BY_DELAY -> when (localeTag) {
            "ru" -> if (routeDetail.isNotEmpty()) "Риск срыва пересадки: $routeDetail" else "Риск срыва пересадки из-за задержки"
            "uk" -> if (routeDetail.isNotEmpty()) "Ризик зриву пересадки: $routeDetail" else "Ризик зриву пересадки через затримку"
            "pl" -> if (routeDetail.isNotEmpty()) "Ryzyko utraty przesiadki: $routeDetail" else "Ryzyko utraty przesiadki przez opóźnienie"
            "de" -> if (routeDetail.isNotEmpty()) "Umstieg gefährdet: $routeDetail" else "Umstieg durch Verspätung gefährdet"
            else -> if (routeDetail.isNotEmpty()) "Missed transfer risk: $routeDetail" else "Transfer at risk due to delay"
        }
        RerouteTriggerReason.CONNECTING_VEHICLE_PASSED -> when (localeTag) {
            "ru" -> if (nextLine != null) "Стыковочный рейс $nextLine уже прошёл платформу" else "Стыковочный борт уже прошёл платформу"
            "uk" -> if (nextLine != null) "Стиковий рейс $nextLine вже пройшов платформу" else "Стиковий борт вже пройшов платформу"
            "pl" -> if (nextLine != null) "Przesiadkowa linia $nextLine już odjechała z przystanku" else "Pojazd przesiadkowy już odjechał"
            "de" -> if (nextLine != null) "Anschlusslinie $nextLine ist bereits abgefahren" else "Anschlussfahrzeug ist bereits abgefahren"
            else -> if (nextLine != null) "Connecting line $nextLine already passed the stop" else "Connecting vehicle already passed the stop"
        }
        RerouteTriggerReason.FASTER_ALTERNATIVE_ON_DELAY -> when (localeTag) {
            "ru" -> if (routeDetail.isNotEmpty()) "Задержка $routeDetail — есть более быстрый вариант" else "Найден более быстрый вариант из-за задержки"
            "uk" -> if (routeDetail.isNotEmpty()) "Затримка $routeDetail — є швидший варіант" else "Знайдено швидший варіант через затримку"
            "pl" -> if (routeDetail.isNotEmpty()) "Opóźnienie $routeDetail — jest szybsza trasa" else "Znaleziono szybszą trasę z powodu opóźnienia"
            "de" -> if (routeDetail.isNotEmpty()) "Verspätung $routeDetail — schnellere Route verfügbar" else "Schnellere Alternative wegen Verspätung"
            else -> if (routeDetail.isNotEmpty()) "Delay on $routeDetail — faster route available" else "Faster alternative found due to delay"
        }
        RerouteTriggerReason.EARLY_EXIT_DETECTED -> when (localeTag) {
            "ru" -> "Вы вышли раньше запланированной остановки"
            "uk" -> "Ви вийшли раніше запланованої зупинки"
            "pl" -> "Wysiadłeś wcześniej niż zaplanowano"
            "de" -> "Vorzeitig vor dem Zielhalt ausgestiegen"
            else -> "Exited earlier than planned stop"
        }
        RerouteTriggerReason.SCOUT_CORRIDOR_CONGESTION -> when (localeTag) {
            "ru" -> if (routeDetail.isNotEmpty()) "Попутные рейсы замедлились: $routeDetail" else "Затор впереди по маршруту — стыковка под угрозой"
            "uk" -> if (routeDetail.isNotEmpty()) "Попутні рейси сповільнились: $routeDetail" else "Затор попереду — стикування під загрозою"
            "pl" -> if (routeDetail.isNotEmpty()) "Korki przed Tobą: $routeDetail" else "Zator na trasie — przesiadka zagrożona"
            "de" -> if (routeDetail.isNotEmpty()) "Stau voraus: $routeDetail" else "Stau auf dem Korridor — Anschluss gefährdet"
            else -> if (routeDetail.isNotEmpty()) "Ahead corridor slowdown: $routeDetail" else "Corridor congestion ahead — transfer at risk"
        }
        RerouteTriggerReason.LATE_FOR_BOARDING -> when (localeTag) {
            "ru" -> "Следующие доступные рейсы"
            "uk" -> "Наступні доступні рейси"
            "pl" -> "Następne dostępne kursy"
            "de" -> "Nächste verfügbare Verbindungen"
            else -> "Next available departures"
        }
        RerouteTriggerReason.MANUAL_REQUEST -> when (localeTag) {
            "ru" -> "Альтернативные варианты маршрута"
            "uk" -> "Альтернативні варіанти маршруту"
            "pl" -> "Alternatywne warianty trasy"
            "de" -> "Alternative Routenoptionen"
            else -> "Alternative route options"
        }
    }
}

fun AppStrings.navHeadlineToStop(stopName: String): String = when (localeTag) {
    "ru" -> "К остановке $stopName"
    "uk" -> "До зупинки $stopName"
    "pl" -> "Do przystanku $stopName"
    "de" -> "Zur Haltestelle $stopName"
    else -> "To stop $stopName"
}

fun AppStrings.navHeadlineAlight(stopName: String): String = when (localeTag) {
    "ru" -> "Выход: $stopName"
    "uk" -> "Вихід: $stopName"
    "pl" -> "Wysiadka: $stopName"
    "de" -> "Ausstieg: $stopName"
    else -> "Exit: $stopName"
}

fun AppStrings.navHeadlineTransfer(stopName: String): String = when (localeTag) {
    "ru" -> "Пересадка: $stopName"
    "uk" -> "Пересадка: $stopName"
    "pl" -> "Przesiadka: $stopName"
    "de" -> "Umstieg: $stopName"
    else -> "Transfer: $stopName"
}

val AppStrings.navHeadlineFinalWalk: String
    get() = when (localeTag) {
        "ru" -> "Пешком до цели"
        "uk" -> "Пішки до цілі"
        "pl" -> "Pieszo do celu"
        "de" -> "Zu Fuß zum Ziel"
        else -> "Walk to destination"
    }

val AppStrings.navHeadlineArrived: String
    get() = when (localeTag) {
        "ru" -> "Вы на месте!"
        "uk" -> "Ви на місці!"
        "pl" -> "Jesteś na miejscu!"
        "de" -> "Sie sind am Ziel!"
        else -> "You have arrived!"
    }

val AppStrings.navArrivedSubtitle: String
    get() = when (localeTag) {
        "ru" -> "Маршрут успешно завершён"
        "uk" -> "Маршрут успішно завершено"
        "pl" -> "Podróż została zakończona"
        "de" -> "Fahrt erfolgreich abgeschlossen"
        else -> "Trip completed"
    }

val AppStrings.navDirectShortcutBadge: String
    get() = when (localeTag) {
        "ru" -> "Прямой срез"
        "uk" -> "Прямий зріз"
        "pl" -> "Skrót pieszy"
        "de" -> "Direkte Abkürzung"
        else -> "Direct shortcut"
    }

fun AppStrings.navVehicleAwayMeters(meters: Int): String = when (localeTag) {
    "ru" -> "Борт в $meters м"
    "uk" -> "Борт за $meters м"
    "pl" -> "Pojazd za $meters m"
    "de" -> "Fahrzeug in $meters m"
    else -> "Vehicle $meters m away"
}

fun AppStrings.navPlatformLabel(stopName: String): String = when (localeTag) {
    "ru" -> "Платформа $stopName"
    "uk" -> "Платформа $stopName"
    "pl" -> "Przystanek $stopName"
    "de" -> "Haltestelle $stopName"
    else -> "Platform $stopName"
}

fun AppStrings.navStopsRemainingLabel(remaining: Int, total: Int): String = when (localeTag) {
    "ru" -> "Осталось остановок: $remaining из $total"
    "uk" -> "Залишилось зупинок: $remaining з $total"
    "pl" -> "Pozostało przystanków: $remaining z $total"
    "de" -> "Verbleibende Haltestellen: $remaining von $total"
    else -> "Stops remaining: $remaining of $total"
}

fun AppStrings.navRerouteOptionTitle(index: Int, tag: RerouteOptionTag): String = when (tag) {
    RerouteOptionTag.FASTEST -> when (localeTag) {
        "ru" -> "Вариант $index — Самый быстрый"
        "uk" -> "Варіант $index — Найшвидший"
        "pl" -> "Wariant $index — Najszybszy"
        "de" -> "Option $index — Am schnellsten"
        else -> "Option $index — Fastest"
    }
    RerouteOptionTag.FEWEST_TRANSFERS -> when (localeTag) {
        "ru" -> "Вариант $index — Минимум пересадок"
        "uk" -> "Варіант $index — Мінімум пересадок"
        "pl" -> "Wariant $index — Najmniej przesiadek"
        "de" -> "Option $index — Wenigste Umstiege"
        else -> "Option $index — Fewest transfers"
    }
}

fun AppStrings.navArrivalDeltaText(deltaMinutes: Int): String = when {
    deltaMinutes < 0 -> when (localeTag) {
        "ru" -> "$deltaMinutes мин быстрее"
        "uk" -> "$deltaMinutes хв швидше"
        "pl" -> "$deltaMinutes min szybciej"
        "de" -> "$deltaMinutes Min. schneller"
        else -> "${-deltaMinutes} min faster"
    }
    deltaMinutes > 0 -> "+$deltaMinutes $navMinUnit"
    else -> when (localeTag) {
        "ru" -> "То же время"
        "uk" -> "Той самий час"
        "pl" -> "Ten sam czas"
        "de" -> "Gleiche Zeit"
        else -> "Same time"
    }
}

fun AppStrings.navArrivalAndTransfers(clock: String, transfers: Int): String = when (localeTag) {
    "ru" -> "Прибытие: $clock • Пересадок: $transfers"
    "uk" -> "Прибуття: $clock • Пересадок: $transfers"
    "pl" -> "Przyjazd: $clock • Przesiadki: $transfers"
    "de" -> "Ankunft: $clock • Umstiege: $transfers"
    else -> "Arrival: $clock • Transfers: $transfers"
}

val AppStrings.navBatteryDialogTitle: String
    get() = when (localeTag) {
        "ru" -> "Стабильная работа в фоне"
        "uk" -> "Стабільна робота у фоні"
        "pl" -> "Stabilna praca w tle"
        "de" -> "Stabiler Hintergrundbetrieb"
        else -> "Reliable background navigation"
    }

fun AppStrings.navBatteryDialogBody(firmware: String): String = when (localeTag) {
    "ru" -> "Прошивка $firmware может останавливать фоновое сопровождение через 10 минут с выключенным экраном. Разрешите PyrTransit работать без ограничений батареи, чтобы не пропустить оповещение о выходе."
    "uk" -> "Прошивка $firmware може зупиняти фоновий супровід через 10 хвилин із вимкненим екраном. Дозвольте PyrTransit працювати без обмежень батареї, щоб не пропустити сповіщення про вихід."
    "pl" -> "System $firmware może zatrzymywać nawigację w tle po 10 minutach przy wygaszonym ekranie. Zezwól aplikacji PyrTransit na pracę bez ograniczeń baterii, aby nie przegapić powiadomienia o wysiadce."
    "de" -> "$firmware kann die Hintergrundbegleitung nach 10 Minuten bei ausgeschaltetem Bildschirm beenden. Erlaube PyrTransit den Betrieb ohne Akku-Einschränkung, um keinen Ausstieg zu verpassen."
    else -> "$firmware may stop background tracking after 10 minutes with the screen off. Allow PyrTransit to run unrestricted so you never miss your exit alert."
}

val AppStrings.navConfigureAction: String
    get() = when (localeTag) {
        "ru" -> "Настроить"
        "uk" -> "Налаштувати"
        "pl" -> "Ustawienia"
        "de" -> "Einstellungen"
        else -> "Settings"
    }

val AppStrings.navLaterAction: String
    get() = when (localeTag) {
        "ru" -> "Позже"
        "uk" -> "Пізніше"
        "pl" -> "Później"
        "de" -> "Später"
        else -> "Later"
    }

val AppStrings.navFullRouteSheetTitle: String
    get() = when (localeTag) {
        "ru" -> "Полный маршрут"
        "uk" -> "Повний маршрут"
        "pl" -> "Pełna trasa"
        "de" -> "Gesamte Route"
        else -> "Full route"
    }

val AppStrings.navTapForFullRouteHint: String
    get() = when (localeTag) {
        "ru" -> "Нажмите, чтобы открыть полный маршрут"
        "uk" -> "Натисніть, щоб відкрити повний маршрут"
        "pl" -> "Dotknij, aby zobaczyć pełną trasę"
        "de" -> "Tippen für die gesamte Route"
        else -> "Tap to view full route"
    }

fun AppStrings.navWalkSegmentLabel(distanceMeters: Int, minutes: Int): String = when (localeTag) {
    "ru" -> "Пешком • $distanceMeters м (~$minutes мин)"
    "uk" -> "Пішки • $distanceMeters м (~$minutes хв)"
    "pl" -> "Pieszo • $distanceMeters m (~$minutes min)"
    "de" -> "Zu Fuß • $distanceMeters m (~$minutes Min.)"
    else -> "Walk • $distanceMeters m (~$minutes min)"
}

val AppStrings.navCurrentStopBadge: String
    get() = when (localeTag) {
        "ru" -> "Сейчас"
        "uk" -> "Зараз"
        "pl" -> "Teraz"
        "de" -> "Jetzt"
        else -> "Now"
    }

val AppStrings.navCloseAction: String
    get() = when (localeTag) {
        "ru" -> "Закрыть"
        "uk" -> "Закрити"
        "pl" -> "Zamknij"
        "de" -> "Schließen"
        else -> "Close"
    }

fun AppStrings.navNotifModePrefix(mode: PowerTrackingMode): String = when (localeTag) {
    "ru" -> "Режим: ${navPowerModeShort(mode)}"
    "uk" -> "Режим: ${navPowerModeShort(mode)}"
    "pl" -> "Tryb: ${navPowerModeShort(mode)}"
    "de" -> "Modus: ${navPowerModeShort(mode)}"
    else -> "Mode: ${navPowerModeShort(mode)}"
}

fun AppStrings.navNotifExitNext(stopName: String, nextRoute: String?): String = when (localeTag) {
    "ru" -> if (nextRoute != null) "Выход на следующей: $stopName → $nextRoute" else "Выход на следующей: $stopName"
    "uk" -> if (nextRoute != null) "Вихід на наступній: $stopName → $nextRoute" else "Вихід на наступній: $stopName"
    "pl" -> if (nextRoute != null) "Wysiadka na następnym: $stopName → $nextRoute" else "Wysiadka na następnym: $stopName"
    "de" -> if (nextRoute != null) "Nächster Halt Ausstieg: $stopName → $nextRoute" else "Nächster Halt Ausstieg: $stopName"
    else -> if (nextRoute != null) "Exit at next stop: $stopName → $nextRoute" else "Exit at next stop: $stopName"
}

fun AppStrings.navNotifStopsLeft(stopsLeft: Int, minsLabel: String, stopName: String): String = when (localeTag) {
    "ru" -> "Осталось $stopsLeft ост. ($minsLabel) • $stopName"
    "uk" -> "Залишилось $stopsLeft зуп. ($minsLabel) • $stopName"
    "pl" -> "Pozostało $stopsLeft przyst. ($minsLabel) • $stopName"
    "de" -> "Noch $stopsLeft Halte ($minsLabel) • $stopName"
    else -> "$stopsLeft stops left ($minsLabel) • $stopName"
}

fun AppStrings.navNotifBoardingIn(minsLabel: String, vehicleMeters: Int?): String {
    val distPart = vehicleMeters?.let { " • ${navVehicleAwayMeters(it)}" }.orEmpty()
    return when (localeTag) {
        "ru" -> "Посадка через $minsLabel$distPart"
        "uk" -> "Посадка через $minsLabel$distPart"
        "pl" -> "Odjazd za $minsLabel$distPart"
        "de" -> "Abfahrt in $minsLabel$distPart"
        else -> "Boarding in $minsLabel$distPart"
    }
}

fun AppStrings.navNotifWalkToTarget(meters: Int, minsLabel: String): String = when (localeTag) {
    "ru" -> "До цели $meters м ($minsLabel)"
    "uk" -> "До цілі $meters м ($minsLabel)"
    "pl" -> "Do celu $meters m ($minsLabel)"
    "de" -> "Noch $meters m ($minsLabel)"
    else -> "$meters m to go ($minsLabel)"
}

fun AppStrings.navExitAlertTitle(stopName: String, hasNextLeg: Boolean): String = when (localeTag) {
    "ru" -> if (hasNextLeg) "Скоро пересадка • $stopName" else "Приготовьтесь к выходу • $stopName"
    "uk" -> if (hasNextLeg) "Скоро пересадка • $stopName" else "Приготуйтеся до виходу • $stopName"
    "pl" -> if (hasNextLeg) "Wkrótce przesiadka • $stopName" else "Przygotuj się do wysiadki • $stopName"
    "de" -> if (hasNextLeg) "Gleich umsteigen • $stopName" else "Zum Ausstieg bereithalten • $stopName"
    else -> if (hasNextLeg) "Transfer coming up • $stopName" else "Prepare to exit • $stopName"
}

fun AppStrings.navExitAlertBody(route: String, stopsLeft: Int, stopName: String, nextRoute: String?): String = when (localeTag) {
    "ru" -> if (nextRoute != null) {
        "Линия $route: выходите через $stopsLeft ост. ($stopName) → $nextRoute"
    } else {
        "Линия $route: до выхода $stopName осталось $stopsLeft ост."
    }
    "uk" -> if (nextRoute != null) {
        "Лінія $route: виходьте через $stopsLeft зуп. ($stopName) → $nextRoute"
    } else {
        "Лінія $route: до виходу $stopName залишилось $stopsLeft зуп."
    }
    "pl" -> if (nextRoute != null) {
        "Linia $route: wysiądź za $stopsLeft przyst. ($stopName) → $nextRoute"
    } else {
        "Linia $route: do wysiadki $stopName pozostało $stopsLeft przyst."
    }
    "de" -> if (nextRoute != null) {
        "Linie $route: in $stopsLeft Halten aussteigen ($stopName) → $nextRoute"
    } else {
        "Linie $route: noch $stopsLeft Halte bis $stopName"
    }
    else -> if (nextRoute != null) {
        "Line $route: exit in $stopsLeft stops ($stopName) → $nextRoute"
    } else {
        "Line $route: $stopsLeft stops left until $stopName"
    }
}

val AppStrings.navBatterySettingsTitle: String
    get() = when (localeTag) {
        "ru" -> "Работа в фоне без ограничений"
        "uk" -> "Робота у фоні без обмежень"
        "pl" -> "Praca w tle bez ograniczeń"
        "de" -> "Hintergrundbetrieb ohne Einschränkung"
        else -> "Unrestricted background battery"
    }

val AppStrings.navBatteryUnrestrictedLabel: String
    get() = when (localeTag) {
        "ru" -> "Разрешено (рекомендуется) — сервис «Еду» защищён"
        "uk" -> "Дозволено (рекомендовано) — сервіс «Їду» захищений"
        "pl" -> "Dozwolono (zalecane) — tryb «Jadę» chroniony"
        "de" -> "Erlaubt (empfohlen) — Navigation geschützt"
        else -> "Allowed (recommended) — live trip protected"
    }

fun AppStrings.navBatteryRestrictedDesc(firmware: String): String = when (localeTag) {
    "ru" -> "Сейчас ограничено ($firmware). Нажмите, чтобы выбрать «Нет ограничений»."
    "uk" -> "Зараз обмежено ($firmware). Натисніть, щоб обрати «Без обмежень»."
    "pl" -> "Obecnie ograniczone ($firmware). Kliknij, aby ustawić «Bez ograniczeń»."
    "de" -> "Derzeit eingeschränkt ($firmware). Tippen für «Nicht optimieren»."
    else -> "Currently restricted ($firmware). Tap to set unrestricted."
}

fun AppStrings.navWalkPaceComfortable(marginMin: Int): String = when (localeTag) {
    "ru" -> "Спокойный темп • запас +$marginMin мин"
    "uk" -> "Спокійний темп • запас +$marginMin хв"
    "pl" -> "Spokojne tempo • zapas +$marginMin min"
    "de" -> "Entspanntes Tempo • +$marginMin Min. Puffer"
    else -> "Comfortable pace • +$marginMin min spare"
}

fun AppStrings.navWalkPaceHurry(marginMin: Int): String = when (localeTag) {
    "ru" -> "Нужно ускориться • запас ~$marginMin мин"
    "uk" -> "Потрібно прискоритися • запас ~$marginMin хв"
    "pl" -> "Trzeba przyspieszyć • zapas ~$marginMin min"
    "de" -> "Beeilen • ~$marginMin Min. Puffer"
    else -> "Hurry up • ~$marginMin min spare"
}

val AppStrings.navWalkPaceLateTitle: String
    get() = when (localeTag) {
        "ru" -> "Не успеваете — переключить на следующий?"
        "uk" -> "Не встигаєте — перемкнути на наступний?"
        "pl" -> "Nie zdążysz — przełączyć na następny?"
        "de" -> "Nicht rechtzeitig — auf nächsten wechseln?"
        else -> "Won't make it — switch to next?"
    }

val AppStrings.navWalkPaceSwitchAction: String
    get() = when (localeTag) {
        "ru" -> "Следующий"
        "uk" -> "Наступний"
        "pl" -> "Następny"
        "de" -> "Nächster"
        else -> "Next"
    }

fun AppStrings.navCorridorLinesToggle(lineNames: List<String>): String {
    val list = lineNames.joinToString(", ")
    return when (localeTag) {
        "ru" -> "Попутные: $list"
        "uk" -> "Попутні: $list"
        "pl" -> "Wspólne linie: $list"
        "de" -> "Parallellinien: $list"
        else -> "Shared lines: $list"
    }
}
