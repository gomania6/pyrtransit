package pl.poznan.pyrtransit.ui.localization

import pl.poznan.pyrtransit.domain.model.SalesPointType
import pl.poznan.pyrtransit.domain.sales.JourneySalesPointHint
import pl.poznan.pyrtransit.domain.sales.SalesPointFinder
import pl.poznan.pyrtransit.domain.sales.SalesPointOpenStatus

/**
 * Локализация сети билетоматов и пунктов продаж ZTM Poznań
 * для всех 5 языков приложения: PL / EN / RU / UK / DE.
 */

fun AppStrings.salesPointTypeLabel(type: SalesPointType): String = when (type) {
    SalesPointType.B -> when (localeTag) {
        "ru" -> "Билетомат"
        "uk" -> "Квиткомат"
        "pl" -> "Biletomat"
        "de" -> "Fahrkartenautomat"
        else -> "Ticket machine"
    }
    SalesPointType.POK -> when (localeTag) {
        "ru" -> "POK (Обслуживание клиентов)"
        "uk" -> "POK (Обслуговування клієнтів)"
        "pl" -> "POK (Punkt Obsługi Klienta)"
        "de" -> "POK (Kundenservice)"
        else -> "POK (Customer Service)"
    }
    SalesPointType.BOK -> when (localeTag) {
        "ru" -> "BOK (Офис обслуживания)"
        "uk" -> "BOK (Офіс обслуговування)"
        "pl" -> "BOK (Biuro Obsługi Klienta)"
        "de" -> "BOK (Kundenbüro)"
        else -> "BOK (Customer Office)"
    }
    SalesPointType.PS -> when (localeTag) {
        "ru" -> "Пункт продаж"
        "uk" -> "Пункт продажу"
        "pl" -> "Punkt sprzedaży"
        "de" -> "Verkaufsstelle"
        else -> "Sales point"
    }
}

fun AppStrings.salesPointShortTypeLabel(type: SalesPointType): String = when (type) {
    SalesPointType.B -> salesPointTypeLabel(SalesPointType.B)
    SalesPointType.POK -> "POK"
    SalesPointType.BOK -> "BOK"
    SalesPointType.PS -> salesPointTypeLabel(SalesPointType.PS)
}

fun AppStrings.salesPointPaymentLabel(payment: String, slashStyle: Boolean = false): String? {
    val cap = SalesPointFinder.parsePaymentCapabilities(payment)
    val sep = if (slashStyle) " / " else ", "
    return when {
        cap.hasCard && cap.hasCash -> when (localeTag) {
            "ru" -> "карта${sep}наличные"
            "uk" -> "картка${sep}готівка"
            "pl" -> "karta${sep}gotówka"
            "de" -> "Karte${sep}Bargeld"
            else -> "card${sep}cash"
        }
        cap.hasCard -> when (localeTag) {
            "ru" -> "только карта"
            "uk" -> "лише картка"
            "pl" -> "tylko karta"
            "de" -> "nur Karte"
            else -> "card only"
        }
        cap.hasCash -> when (localeTag) {
            "ru" -> "наличные"
            "uk" -> "готівка"
            "pl" -> "gotówka"
            "de" -> "Bargeld"
            else -> "cash"
        }
        else -> null
    }
}

fun AppStrings.salesPointOpenStatusShort(status: SalesPointOpenStatus): String = when (status) {
    SalesPointOpenStatus.Open24h -> "24h"
    is SalesPointOpenStatus.OpenUntil -> when (localeTag) {
        "ru" -> "до ${status.closeTimeText}"
        "uk" -> "до ${status.closeTimeText}"
        "pl" -> "do ${status.closeTimeText}"
        "de" -> "bis ${status.closeTimeText}"
        else -> "until ${status.closeTimeText}"
    }
    SalesPointOpenStatus.Closed -> when (localeTag) {
        "ru" -> "Закрыто"
        "uk" -> "Зачинено"
        "pl" -> "Nieczynne"
        "de" -> "Geschlossen"
        else -> "Closed"
    }
}

fun AppStrings.salesPointOpenBadge(status: SalesPointOpenStatus): String = when (status) {
    SalesPointOpenStatus.Open24h -> "24h"
    is SalesPointOpenStatus.OpenUntil -> when (localeTag) {
        "ru" -> "Открыто до ${status.closeTimeText}"
        "uk" -> "Відчинено до ${status.closeTimeText}"
        "pl" -> "Otwarte do ${status.closeTimeText}"
        "de" -> "Geöffnet bis ${status.closeTimeText}"
        else -> "Open until ${status.closeTimeText}"
    }
    SalesPointOpenStatus.Closed -> salesPointOpenStatusShort(status)
}

/**
 * Одна компактная информационная строка для низа карточки «Bejmy • Rekomendacja biletu».
 *
 * Примеры (PL):
 * - `Biletomat przy przystanku (85 m) • karta, gotówka`
 * - `Punkt sprzedaży (140 m • do 17:00)`
 */
fun AppStrings.salesPointCompactTicketLine(hint: JourneySalesPointHint): String {
    val distText = "${hint.distanceMeters} $metersShort"
    val paymentShort = salesPointPaymentLabel(hint.point.payment, slashStyle = false)
    val openShort = salesPointOpenStatusShort(hint.openStatus)

    return if (hint.point.type == SalesPointType.B) {
        val placePhrase = if (hint.isTransferStop) {
            when (localeTag) {
                "ru" -> "Билетомат на пересадке"
                "uk" -> "Квиткомат на пересадці"
                "pl" -> "Biletomat przy przesiadce"
                "de" -> "Automat am Umstieg"
                else -> "Ticket machine at transfer"
            }
        } else {
            when (localeTag) {
                "ru" -> "Билетомат у остановки"
                "uk" -> "Квиткомат біля зупинки"
                "pl" -> "Biletomat przy przystanku"
                "de" -> "Automat an Haltestelle"
                else -> "Ticket machine by stop"
            }
        }
        val details = buildList {
            if (!hint.openStatus.is24h) add(openShort)
            if (paymentShort != null) add(paymentShort)
        }.joinToString(" • ")
        if (details.isNotEmpty()) "$placePhrase ($distText) • $details" else "$placePhrase ($distText)"
    } else {
        val typeName = salesPointShortTypeLabel(hint.point.type)
        val suffix = if (hint.isTransferStop) {
            when (localeTag) {
                "ru" -> "$typeName (пересадка, $distText • $openShort)"
                "uk" -> "$typeName (пересадка, $distText • $openShort)"
                "pl" -> "$typeName (przesiadka, $distText • $openShort)"
                "de" -> "$typeName (Umstieg, $distText • $openShort)"
                else -> "$typeName (transfer, $distText • $openShort)"
            }
        } else {
            "$typeName ($distText • $openShort)"
        }
        suffix
    }
}

/**
 * Развёрнутая фраза способов оплаты для второй строки плашки билетомата (`• płatność kartą i gotówką`).
 */
fun AppStrings.salesPointPaymentSentence(payment: String): String? {
    val cap = SalesPointFinder.parsePaymentCapabilities(payment)
    return when {
        cap.hasCard && cap.hasCash -> when (localeTag) {
            "ru" -> "оплата картой и наличными"
            "uk" -> "оплата карткою та готівкою"
            "pl" -> "płatność kartą i gotówką"
            "de" -> "Zahlung mit Karte und Bargeld"
            else -> "card and cash payment"
        }
        cap.hasCard -> when (localeTag) {
            "ru" -> "оплата только картой"
            "uk" -> "оплата лише карткою"
            "pl" -> "płatność tylko kartą"
            "de" -> "nur Kartenzahlung"
            else -> "card payment only"
        }
        cap.hasCash -> when (localeTag) {
            "ru" -> "оплата наличными"
            "uk" -> "оплата готівкою"
            "pl" -> "płatność gotówką"
            "de" -> "Barzahlung"
            else -> "cash payment"
        }
        else -> null
    }
}

/**
 * Двухстрочное представление ближайшей точки продаж для нижней плашки карточки рекомендаций билета:
 * first = заголовок (`Biletomat przy przystanku (177 m)` с неразрывным пробелом внутри скобок),
 * second = детали без ведущей точки (`płatność kartą i gotówką`), либо null.
 */
fun AppStrings.salesPointTicketRowLines(hint: JourneySalesPointHint): Pair<String, String?> {
    val distText = "${hint.distanceMeters}\u00A0$metersShort"
    val paymentSentence = salesPointPaymentSentence(hint.point.payment)
    val openShort = salesPointOpenStatusShort(hint.openStatus)

    return if (hint.point.type == SalesPointType.B) {
        val placePhrase = if (hint.isTransferStop) {
            when (localeTag) {
                "ru" -> "Билетомат на пересадке"
                "uk" -> "Квиткомат на пересадці"
                "pl" -> "Biletomat przy przesiadce"
                "de" -> "Automat am Umstieg"
                else -> "Ticket machine at transfer"
            }
        } else {
            when (localeTag) {
                "ru" -> "Билетомат у остановки"
                "uk" -> "Квиткомат біля зупинки"
                "pl" -> "Biletomat przy przystanku"
                "de" -> "Automat an Haltestelle"
                else -> "Ticket machine by stop"
            }
        }
        val details = buildList {
            if (!hint.openStatus.is24h) add(openShort)
            if (paymentSentence != null) add(paymentSentence)
        }.joinToString(" • ").takeIf { it.isNotEmpty() }
        "$placePhrase ($distText)" to details
    } else {
        val typeName = salesPointShortTypeLabel(hint.point.type)
        val header = if (hint.isTransferStop) {
            when (localeTag) {
                "ru" -> "$typeName (пересадка, $distText)"
                "uk" -> "$typeName (пересадка, $distText)"
                "pl" -> "$typeName (przesiadka, $distText)"
                "de" -> "$typeName (Umstieg, $distText)"
                else -> "$typeName (transfer, $distText)"
            }
        } else {
            "$typeName ($distText)"
        }
        val details = buildList {
            add(openShort)
            if (paymentSentence != null) add(paymentSentence)
        }.joinToString(" • ").takeIf { it.isNotEmpty() }
        header to details
    }
}

fun AppStrings.pekaTicketFooterNote(savingsFormatted: String?): String = if (savingsFormatted != null) {
    when (localeTag) {
        "ru" -> "Оплата с tPortmonetki • экономия $savingsFormatted"
        "uk" -> "Оплата з tPortmonetki • економія $savingsFormatted"
        "pl" -> "Opłata z tPortmonetki • oszczędzasz $savingsFormatted"
        "de" -> "Zahlung per tPortmonetka • spare $savingsFormatted"
        else -> "Paid via tPortmonetka • save $savingsFormatted"
    }
} else {
    when (localeTag) {
        "ru" -> "Оплата с tPortmonetki"
        "uk" -> "Оплата з tPortmonetki"
        "pl" -> "Opłata z tPortmonetki"
        "de" -> "Zahlung per tPortmonetka"
        else -> "Paid via tPortmonetka"
    }
}

val AppStrings.standardTimeTicketFooterNote: String
    get() = when (localeTag) {
        "ru" -> "Стандартный временной билет"
        "uk" -> "Стандартний часовий квиток"
        "pl" -> "Standardowy bilet czasowy"
        "de" -> "Standard-Zeitticket"
        else -> "Standard time ticket"
    }

fun AppStrings.pekaStopsCountLabel(count: Int): String = when (localeTag) {
    "pl" -> {
        val mod10 = count % 10
        val mod100 = count % 100
        val word = when {
            count == 1 -> "przystanek"
            mod10 in 2..4 && mod100 !in 12..14 -> "przystanki"
            else -> "przystanków"
        }
        "$count $word"
    }
    "ru" -> {
        val mod10 = count % 10
        val mod100 = count % 100
        val word = when {
            mod10 == 1 && mod100 != 11 -> "остановка"
            mod10 in 2..4 && mod100 !in 12..14 -> "остановки"
            else -> "остановок"
        }
        "$count $word"
    }
    "uk" -> {
        val mod10 = count % 10
        val mod100 = count % 100
        val word = when {
            mod10 == 1 && mod100 != 11 -> "зупинка"
            mod10 in 2..4 && mod100 !in 12..14 -> "зупинки"
            else -> "зупинок"
        }
        "$count $word"
    }
    "de" -> if (count == 1) "1 Haltestelle" else "$count Haltestellen"
    else -> if (count == 1) "1 stop" else "$count stops"
}

val AppStrings.salesPointHoursWorkdaysShort: String
    get() = when (localeTag) {
        "ru" -> "Пн–Пт"
        "uk" -> "Пн–Пт"
        "pl" -> "Pn–Pt"
        "de" -> "Mo–Fr"
        else -> "Mon–Fri"
    }

val AppStrings.salesPointHoursSaturdayShort: String
    get() = when (localeTag) {
        "ru" -> "Сб"
        "uk" -> "Сб"
        "pl" -> "Sob"
        "de" -> "Sa"
        else -> "Sat"
    }

val AppStrings.salesPointHoursSundayShort: String
    get() = when (localeTag) {
        "ru" -> "Вс"
        "uk" -> "Нд"
        "pl" -> "Nd"
        "de" -> "So"
        else -> "Sun"
    }

val AppStrings.salesPointClosedWord: String
    get() = when (localeTag) {
        "ru" -> "закрыто"
        "uk" -> "зачинено"
        "pl" -> "nieczynne"
        "de" -> "geschlossen"
        else -> "closed"
    }
