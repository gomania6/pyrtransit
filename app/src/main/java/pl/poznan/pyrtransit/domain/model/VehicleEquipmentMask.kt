package pl.poznan.pyrtransit.domain.model

import androidx.compose.runtime.Immutable

/**
 * Компактная битовая маска (`Short`) оснащения борта ZTM Poznań (Zero-Allocation).
 *
 * Биты 0–8 соответствуют полям официального `vehicle_dictionary.csv` ZTM Poznań:
 * - `bit 0` (`1 << 0`): низкопольный (`hf_lf_le == 1`)
 * - `bit 1` (`1 << 1`): частично низкопольный (`hf_lf_le == 2`)
 * - `bit 2` (`1 << 2`): рампа / пандус (`ramp == 1`)
 * - `bit 3` (`1 << 3`): кондиционер (`air_conditioner == 1`)
 * - `bit 4` (`1 << 4`): место для велосипеда (`place_for_transp_bicycles == 1`)
 * - `bit 5` (`1 << 5`): билетомат в салоне (`ticket_machine == 1`)
 * - `bit 6` (`1 << 6`): покупка билета у водителя (`ticket_sales_by_the_driver == 1`)
 * - `bit 7` (`1 << 7`): USB-зарядка (`usb_charger == 1`)
 * - `bit 8` (`1 << 8`): голосовое объявление остановок (`voice_announcement_sys == 1`)
 * - `bit 9` (`1 << 9`): маркер наличия борта в словаре (отличает высокопольный борт без удобств от неизвестного `0`).
 */
object VehicleEquipmentMask {
    const val UNKNOWN: Short = 0

    const val BIT_LOW_FLOOR: Int = 1 shl 0
    const val BIT_PARTIALLY_LOW_FLOOR: Int = 1 shl 1
    const val BIT_RAMP: Int = 1 shl 2
    const val BIT_AIR_CONDITIONER: Int = 1 shl 3
    const val BIT_BICYCLE: Int = 1 shl 4
    const val BIT_TICKET_MACHINE: Int = 1 shl 5
    const val BIT_DRIVER_TICKET_SALES: Int = 1 shl 6
    const val BIT_USB_CHARGER: Int = 1 shl 7
    const val BIT_VOICE_ANNOUNCEMENT: Int = 1 shl 8
    const val BIT_KNOWN: Int = 1 shl 9

    const val MAX_VEHICLE_NUMBER: Int = 9_999

    fun pack(
        hfLfLe: Int,
        ramp: Boolean,
        airConditioner: Boolean,
        bicycleSpace: Boolean,
        ticketMachine: Boolean,
        driverTicketSales: Boolean,
        usbCharger: Boolean,
        voiceAnnouncement: Boolean
    ): Short {
        var bits = BIT_KNOWN
        when (hfLfLe) {
            1 -> bits = bits or BIT_LOW_FLOOR
            2 -> bits = bits or BIT_PARTIALLY_LOW_FLOOR
        }
        if (ramp) bits = bits or BIT_RAMP
        if (airConditioner) bits = bits or BIT_AIR_CONDITIONER
        if (bicycleSpace) bits = bits or BIT_BICYCLE
        if (ticketMachine) bits = bits or BIT_TICKET_MACHINE
        if (driverTicketSales) bits = bits or BIT_DRIVER_TICKET_SALES
        if (usbCharger) bits = bits or BIT_USB_CHARGER
        if (voiceAnnouncement) bits = bits or BIT_VOICE_ANNOUNCEMENT
        return bits.toShort()
    }

    fun isKnown(mask: Short): Boolean = mask != UNKNOWN

    fun isLowFloor(mask: Short): Boolean = (mask.toInt() and BIT_LOW_FLOOR) != 0

    fun isPartiallyLowFloor(mask: Short): Boolean = (mask.toInt() and BIT_PARTIALLY_LOW_FLOOR) != 0

    fun hasRamp(mask: Short): Boolean = (mask.toInt() and BIT_RAMP) != 0

    /** true, если борт полностью/частично низкопольный или оснащён пандусом */
    fun hasAccessibility(mask: Short): Boolean =
        (mask.toInt() and (BIT_LOW_FLOOR or BIT_PARTIALLY_LOW_FLOOR or BIT_RAMP)) != 0

    /** true, если борт есть в словаре ZTM, но его пол высокий (`hf_lf_le == 0`) */
    fun isHighFloor(mask: Short): Boolean =
        isKnown(mask) && (mask.toInt() and (BIT_LOW_FLOOR or BIT_PARTIALLY_LOW_FLOOR)) == 0

    fun hasAirConditioner(mask: Short): Boolean = (mask.toInt() and BIT_AIR_CONDITIONER) != 0

    fun hasBicycleSpace(mask: Short): Boolean = (mask.toInt() and BIT_BICYCLE) != 0

    fun hasTicketMachine(mask: Short): Boolean = (mask.toInt() and BIT_TICKET_MACHINE) != 0

    fun hasDriverTicketSales(mask: Short): Boolean = (mask.toInt() and BIT_DRIVER_TICKET_SALES) != 0

    fun hasUsbCharger(mask: Short): Boolean = (mask.toInt() and BIT_USB_CHARGER) != 0

    fun hasVoiceAnnouncement(mask: Short): Boolean = (mask.toInt() and BIT_VOICE_ANNOUNCEMENT) != 0

    /** true, если в ZTM Poznań этот бортовой номер относится к трамваям (`0..999`) */
    fun isTramFleetNumber(vehicleNumber: Int): Boolean = vehicleNumber in 0..999

    /**
     * Извлекает числовой бортовой номер `0..9999` из `vehicle.id` или `vehicle.label` GTFS-RT.
     * Поддерживает строки вида `"512"`, `"1423"`, `"#1423"`, `"MPK_1423"`, `"1423/12"`.
     */
    fun extractVehicleNumber(vehicleId: String?, label: String? = null): Int? {
        parseFleetNumberToken(vehicleId)?.let { return it }
        parseFleetNumberToken(label)?.let { return it }
        return null
    }

    private fun parseFleetNumberToken(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().removePrefix("#")
        // 1. Быстрый путь — чистое целое число (0 аллокаций)
        trimmed.toIntOrNull()?.let { num ->
            return if (num in 0..MAX_VEHICLE_NUMBER) num else null
        }
        // 2. Формат вроде "1423/12" или "veh_1423" — берём первую группу из 1–4 цифр
        var start = -1
        for (i in trimmed.indices) {
            val c = trimmed[i]
            if (c in '0'..'9') {
                if (start < 0) start = i
            } else if (start >= 0) {
                val len = i - start
                if (len in 1..4) {
                    val v = trimmed.substring(start, i).toIntOrNull()
                    if (v != null && v in 0..MAX_VEHICLE_NUMBER) return v
                }
                start = -1
            }
        }
        if (start >= 0) {
            val len = trimmed.length - start
            if (len in 1..4) {
                val v = trimmed.substring(start).toIntOrNull()
                if (v != null && v in 0..MAX_VEHICLE_NUMBER) return v
            }
        }
        return null
    }
}

/**
 * Компактная телеметрия назначенного борта активного рейса (бортовой номер + битовая маска оснащения).
 */
@Immutable
data class VehicleTelemetry(
    val vehicleNumber: Int? = null,
    val equipmentMask: Short = VehicleEquipmentMask.UNKNOWN,
    val isTram: Boolean = false
) {
    val hasKnownEquipment: Boolean
        get() = VehicleEquipmentMask.isKnown(equipmentMask)

    val hasTicketMachine: Boolean
        get() = VehicleEquipmentMask.hasTicketMachine(equipmentMask)
}
