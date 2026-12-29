package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.LiquidGlassLensSwitch
import pl.poznan.pyrtransit.ui.components.liquidGlassBorderAndSheen
import pl.poznan.pyrtransit.ui.components.liquidGlassTactilePress
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

/**
 * Единый тумблер `PyrSwitch` с фирменным акцентом и тактильным откликом.
 */
@Composable
fun PyrSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (isLiquidGlassTheme) {
        LiquidGlassLensSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )
        return
    }
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change ->
            { next ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                change(next)
            }
        },
        thumbContent = if (checked) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = tokens.onAccentPrimary,
            checkedTrackColor = tokens.accentPrimary,
            checkedBorderColor = tokens.accentPrimary,
            checkedIconColor = tokens.accentPrimary,
            uncheckedThumbColor = tokens.textSecondary,
            uncheckedTrackColor = tokens.surfaceInput,
            uncheckedBorderColor = tokens.borderSubtle
        )
    )
}

/**
 * Готовая строка настройки с заголовком, подзаголовком, опциональной иконкой и [PyrSwitch].
 */
@Composable
fun PyrSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    val spaciousText = LocalDensity.current.fontScale >= 1.3f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch) { next ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(next)
            }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null && !spaciousText) {
            leadingIcon()
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = tokens.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
        }
        PyrSwitch(checked = checked, onCheckedChange = null)
    }
}

@Immutable
data class PyrSegmentOption<T>(
    val value: T,
    val label: String,
    val icon: ImageVector? = null
)

/**
 * Горизонтальный сегментированный ряд `PyrSegmentedRow`.
 *
 * Используется для фильтров (`Wszystkie / Tramwaje / Autobusy`), лимитов ходьбы (`5 / 10 / 15 min`),
 * выбора тарифной льготы (`Normalny / Ulgowy`) и вкладок категорий (*Tramwaje / Autobusy / Pociągi*).
 */
@Composable
fun <T> PyrSegmentedRow(
    options: List<PyrSegmentOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    equalWidth: Boolean = false,
    scrollable: Boolean = false,
    compact: Boolean = false,
    elevated: Boolean = false
) {
    val tokens = PyrTokens.current
    val isGlass = isLiquidGlassTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val haptic = LocalHapticFeedback.current
    val useWeights = equalWidth && LocalDensity.current.fontScale < 1.15f
    val rowModifier = if (!useWeights && (scrollable || equalWidth)) {
        modifier.horizontalScroll(rememberScrollState())
    } else {
        modifier
    }

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { option ->
            val isSelected = option.value == selected
            val contentColor = if (isSelected) tokens.onAccentPrimaryContainer else tokens.textPrimary

            if (isGlass) {
                val pillShape = RoundedCornerShape(50)
                val interactionSource = remember { MutableInteractionSource() }
                val glassTint by animateColorAsState(
                    targetValue = when {
                        isSelected && glassPalette.isDark -> tokens.accentPrimary.copy(alpha = 0.22f)
                        isSelected -> Color(0xF0FFFFFF)
                        elevated -> glassPalette.glassSurfaceElevated
                        else -> glassPalette.glassSurfaceSubtle
                    },
                    animationSpec = tween(180),
                    label = "pyrGlassSegmentBg"
                )
                Box(
                    modifier = Modifier
                        .semantics { this.selected = isSelected }
                        .then(if (useWeights) Modifier.weight(1f) else Modifier)
                        .heightIn(min = if (compact) 34.dp else 40.dp)
                        .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.962f)
                        .liquidGlassBorderAndSheen(
                            shape = pillShape,
                            variant = if (isSelected || elevated) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.SUBTLE,
                            accentBorderColor = if (isSelected) tokens.accentPrimary else null,
                            borderWidth = if (isSelected) 1.15.dp else 1.dp,
                            tintOverride = glassTint
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab
                        ) {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(option.value)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (compact && equalWidth) 5.dp else if (compact) 11.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                    ) {
                        if (option.icon != null) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = null,
                                tint = if (isSelected) tokens.accentPrimary else tokens.textSecondary,
                                modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                            )
                        }
                        Text(
                            text = option.label,
                            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected && glassPalette.isDark) Color.White else contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                val bgColor by animateColorAsState(
                    targetValue = when {
                        isSelected -> tokens.accentPrimaryContainer
                        elevated -> tokens.surfaceElevated.copy(alpha = 0.94f)
                        else -> tokens.surfaceInput
                    },
                    animationSpec = tween(150),
                    label = "pyrSegmentBg"
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) tokens.accentPrimary else tokens.borderSubtle,
                    animationSpec = tween(150),
                    label = "pyrSegmentBorder"
                )

                Surface(
                    onClick = {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(option.value)
                        }
                    },
                    shape = PyrRadius.ChipShape,
                    color = bgColor,
                    border = BorderStroke(PyrSpacing.BorderWidth, borderColor),
                    shadowElevation = if (elevated) 3.dp else 0.dp,
                    modifier = Modifier
                        .semantics { this.selected = isSelected }
                        .then(if (useWeights) Modifier.weight(1f) else Modifier)
                        .heightIn(min = if (compact) 32.dp else 38.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (compact && equalWidth) 4.dp else if (compact) 10.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                    ) {
                        if (option.icon != null) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = null,
                                tint = if (isSelected) tokens.accentPrimary else tokens.textSecondary,
                                modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                            )
                        }
                        Text(
                            text = option.label,
                            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
