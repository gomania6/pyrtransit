package pl.poznan.pyrtransit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Accessible
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.vehicleAirConditionerLabel
import pl.poznan.pyrtransit.ui.localization.vehicleBicycleSpaceLabel
import pl.poznan.pyrtransit.ui.localization.vehicleDriverTicketSalesLabel
import pl.poznan.pyrtransit.ui.localization.vehicleHighFloorLabel
import pl.poznan.pyrtransit.ui.localization.vehicleLowFloorLabel
import pl.poznan.pyrtransit.ui.localization.vehiclePartiallyLowFloorLabel
import pl.poznan.pyrtransit.ui.localization.vehicleRampLabel
import pl.poznan.pyrtransit.ui.localization.vehicleTicketMachineLabel
import pl.poznan.pyrtransit.ui.localization.vehicleUsbChargerLabel
import pl.poznan.pyrtransit.ui.localization.vehicleVoiceAnnouncementLabel
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.SkyBlueDark
import pl.poznan.pyrtransit.ui.theme.SkyBlueLight

/**
 * Аккуратная векторная стрелка направления (вместо тонкого текстового символа `→`).
 */
@Composable
fun DirectionArrowIcon(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 17.dp
) {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.TrendingFlat,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size)
    )
}

/**
 * Компактный бейдж бортового номера `#XXXX`.
 */
@Composable
fun VehicleFleetNumberPill(
    vehicleNumber: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = "#$vehicleNumber",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Компактный ряд максимум из 3 ключевых значков оснащения борта для экрана деталей поездки
 * и режима ведения («Еду» / `Jadę`):
 * 1. Низкий пол / рампа (или мягкая пометка «Высокий пол» для трамвая с `hf_lf_le == 0`)
 * 2. Кондиционер
 * 3. Билетомат в салоне
 *
 * При неизвестной маске (`0`) не рендерит ничего.
 */
@Composable
fun VehicleCompactEquipmentRow(
    equipmentMask: Short,
    isTram: Boolean,
    modifier: Modifier = Modifier
) {
    if (!VehicleEquipmentMask.isKnown(equipmentMask)) return

    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val greenTint = if (isDark) LiveGreen else Color(0xFF15803D)
    val acTint = if (isDark) SkyBlueDark else SkyBlueLight
    val highFloorTint = if (isDark) DelayAmber else Color(0xFF9A5B00)

    val hasLowFloorOrRamp = VehicleEquipmentMask.isLowFloor(equipmentMask) ||
        VehicleEquipmentMask.hasRamp(equipmentMask) ||
        VehicleEquipmentMask.isPartiallyLowFloor(equipmentMask)
    val showHighFloorTramNotice = isTram && VehicleEquipmentMask.isHighFloor(equipmentMask)
    val hasAc = VehicleEquipmentMask.hasAirConditioner(equipmentMask)
    val hasTicketMachine = VehicleEquipmentMask.hasTicketMachine(equipmentMask)

    if (!hasLowFloorOrRamp && !showHighFloorTramNotice && !hasAc && !hasTicketMachine) return

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (hasLowFloorOrRamp) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Accessible,
                contentDescription = s.vehicleLowFloorLabel,
                tint = greenTint,
                modifier = Modifier.size(14.dp)
            )
        } else if (showHighFloorTramNotice) {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = DelayAmber.copy(alpha = if (isDark) 0.16f else 0.12f),
                border = BorderStroke(0.6.dp, DelayAmber.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stairs,
                        contentDescription = null,
                        tint = highFloorTint,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = s.vehicleHighFloorLabel,
                        fontSize = 9.5.sp,
                        lineHeight = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = highFloorTint,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        if (hasAc) {
            Icon(
                imageVector = Icons.Rounded.AcUnit,
                contentDescription = s.vehicleAirConditionerLabel,
                tint = acTint,
                modifier = Modifier.size(14.dp)
            )
        }
        if (hasTicketMachine) {
            Icon(
                imageVector = Icons.Rounded.ConfirmationNumber,
                contentDescription = s.vehicleTicketMachineLabel,
                tint = greenTint,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

private data class EquipmentChipItem(
    val icon: ImageVector,
    val label: String,
    val tint: Color
)

/**
 * Полный набор аккуратных чипов удобств борта для BottomSheet при нажатии на маркер транспорта на карте.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VehicleEquipmentChipsRow(
    equipmentMask: Short,
    isTram: Boolean,
    modifier: Modifier = Modifier
) {
    if (!VehicleEquipmentMask.isKnown(equipmentMask)) return

    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val greenTint = if (isDark) LiveGreen else Color(0xFF15803D)
    val blueTint = if (isDark) SkyBlueDark else SkyBlueLight
    val amberTint = if (isDark) DelayAmber else Color(0xFF9A5B00)
    val neutralTint = MaterialTheme.colorScheme.onSurfaceVariant

    val items = buildList {
        when {
            VehicleEquipmentMask.isLowFloor(equipmentMask) ->
                add(EquipmentChipItem(Icons.AutoMirrored.Rounded.Accessible, s.vehicleLowFloorLabel, greenTint))
            VehicleEquipmentMask.isPartiallyLowFloor(equipmentMask) ->
                add(EquipmentChipItem(Icons.AutoMirrored.Rounded.Accessible, s.vehiclePartiallyLowFloorLabel, greenTint))
            isTram && VehicleEquipmentMask.isHighFloor(equipmentMask) ->
                add(EquipmentChipItem(Icons.Rounded.Stairs, s.vehicleHighFloorLabel, amberTint))
        }
        if (VehicleEquipmentMask.hasRamp(equipmentMask)) {
            add(EquipmentChipItem(Icons.AutoMirrored.Rounded.Accessible, s.vehicleRampLabel, greenTint))
        }
        if (VehicleEquipmentMask.hasAirConditioner(equipmentMask)) {
            add(EquipmentChipItem(Icons.Rounded.AcUnit, s.vehicleAirConditionerLabel, blueTint))
        }
        if (VehicleEquipmentMask.hasBicycleSpace(equipmentMask)) {
            add(EquipmentChipItem(Icons.AutoMirrored.Rounded.DirectionsBike, s.vehicleBicycleSpaceLabel, greenTint))
        }
        if (VehicleEquipmentMask.hasTicketMachine(equipmentMask)) {
            add(EquipmentChipItem(Icons.Rounded.ConfirmationNumber, s.vehicleTicketMachineLabel, greenTint))
        }
        if (VehicleEquipmentMask.hasDriverTicketSales(equipmentMask)) {
            add(EquipmentChipItem(Icons.Rounded.Payments, s.vehicleDriverTicketSalesLabel, neutralTint))
        }
        if (VehicleEquipmentMask.hasUsbCharger(equipmentMask)) {
            add(EquipmentChipItem(Icons.Rounded.Usb, s.vehicleUsbChargerLabel, blueTint))
        }
        if (VehicleEquipmentMask.hasVoiceAnnouncement(equipmentMask)) {
            add(EquipmentChipItem(Icons.AutoMirrored.Rounded.VolumeUp, s.vehicleVoiceAnnouncementLabel, neutralTint))
        }
    }

    if (items.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items.forEach { chip ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = chip.tint.copy(alpha = if (isDark) 0.14f else 0.10f),
                border = BorderStroke(0.6.dp, chip.tint.copy(alpha = 0.32f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = chip.icon,
                        contentDescription = null,
                        tint = chip.tint,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = chip.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
