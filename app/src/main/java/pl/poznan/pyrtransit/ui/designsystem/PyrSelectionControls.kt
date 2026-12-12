package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * UI Kit Component #4a: Единый тумблер `PyrSwitch` с фирменным акцентом и тактильным откликом.
 */
@Composable
fun PyrSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = { next ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCheckedChange(next)
        },
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = tokens.onAccentPrimary,
            checkedTrackColor = tokens.accentPrimary,
            checkedBorderColor = tokens.accentPrimary,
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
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
        PyrSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Immutable
data class PyrSegmentOption<T>(
    val value: T,
    val label: String,
    val icon: ImageVector? = null
)

/**
 * UI Kit Component #4b: Горизонтальный сегментированный ряд `PyrSegmentedRow`.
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
    val haptic = LocalHapticFeedback.current
    val rowModifier = if (scrollable && !equalWidth) {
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
            val contentColor = if (isSelected) tokens.onAccentPrimaryContainer else tokens.textPrimary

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
                    .then(if (equalWidth) Modifier.weight(1f) else Modifier)
                    .height(if (compact) 32.dp else 38.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = if (compact) 10.dp else 12.dp),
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
