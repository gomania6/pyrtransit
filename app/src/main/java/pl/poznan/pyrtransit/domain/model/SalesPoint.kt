package pl.poznan.pyrtransit.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * Тип пункта продаж билетов / билетомата в сети ZTM Poznań.
 */
@Serializable
enum class SalesPointType(val apiCode: String, val defaultPolishLabel: String) {
    /** Автоматический билетомат (обычно 24h) */
    B("b", "Biletomat"),

    /** Punkt Obsługi Klienta (ZTM) */
    POK("pok", "Punkt Obsługi Klienta"),

    /** Biuro Obsługi Klienta (ZTM) */
    BOK("bok", "Biuro Obsługi Klienta"),

    /** Партнёрский пункт продаж / киоск / магазин */
    PS("ps", "Punkt sprzedaży");

    companion object {
        fun fromApiValueOrLabel(value: String?, label: String? = null): SalesPointType {
            val v = value?.trim()?.lowercase().orEmpty()
            when (v) {
                "b", "biletomat" -> return B
                "pok" -> return POK
                "bok" -> return BOK
                "ps", "psd" -> return PS
            }
            val l = (label ?: value)?.trim()?.lowercase().orEmpty()
            return when {
                l.contains("biletomat") -> B
                l.contains("biuro obsługi") || l.contains("biuro obslugi") || l == "bok" -> BOK
                l.contains("punkt obsługi") || l.contains("punkt obslugi") || l == "pok" -> POK
                else -> PS
            }
        }
    }
}

/**
 * Компактная офлайн-сущность пункта продажи билетов или билетомата ZTM Poznań.
 */
@Immutable
@Serializable
data class SalesPoint(
    val id: Int,
    val title: String,
    val lat: Double,
    val lon: Double,
    val type: SalesPointType,
    val workdays: String,
    val saturday: String,
    val sunday: String,
    val payment: String,
    val tickets: String,
    val offInfo: String,
    val isActive: Boolean
)
