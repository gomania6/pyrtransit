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
