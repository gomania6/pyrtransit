package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.adaptiveDialogContainerColor
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

@Immutable
data class PyrDropdownOption<T>(
    val value: T,
    val label: String,
    val subtitle: String? = null,
    val icon: ImageVector? = null
)

/**
 * Выпадающий список `PyrDropdownMenu` в цветах `SurfaceElevated` с `1.dp` обводкой.
 */
@Composable
fun <T> PyrDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    options: List<PyrDropdownOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = PyrTokens.current
    val isGlass = isLiquidGlassTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val haptic = LocalHapticFeedback.current

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = if (isGlass) RoundedCornerShape(22.dp) else PyrRadius.CardShape,
        containerColor = if (isGlass) adaptiveDialogContainerColor() else tokens.surfaceElevated,
        border = BorderStroke(
            PyrSpacing.BorderWidth,
            if (isGlass) glassPalette.specularTop.copy(alpha = 0.65f) else tokens.borderSubtle
        ),
        modifier = modifier
    ) {
        options.forEach { option ->
            val isSelected = option.value == selected
            DropdownMenuItem(
                text = {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) tokens.accentPrimary else tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = option.icon?.let { vec ->
                    {
                        Icon(
                            imageVector = vec,
                            contentDescription = null,
                            tint = if (isSelected) tokens.accentPrimary else tokens.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                trailingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = tokens.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    null
                },
                modifier = if (isSelected) {
                    Modifier.background(tokens.accentPrimaryContainer.copy(alpha = 0.45f))
                } else {
                    Modifier
                },
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(option.value)
                    onDismissRequest()
                }
            )
        }
    }
}

/**
 * Поле выбора с выпадающим меню `PyrDropdownSelector`
 * (выбор языка `PL / EN / RU / UK / DE`, темы оформления, параметров сортировки).
 */
@Composable
fun <T> PyrDropdownSelector(
    selectedLabel: String,
    options: List<PyrDropdownOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val tokens = PyrTokens.current
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        GlassSurface(
            onClick = { expanded = true },
            originalShape = PyrRadius.InputShape,
            glassShape = RoundedCornerShape(20.dp),
            originalColor = tokens.surfaceInput,
            originalBorder = BorderStroke(
                PyrSpacing.BorderWidth,
                if (expanded) tokens.accentPrimary else tokens.borderSubtle
            ),
            variant = if (expanded) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.SUBTLE,
            glassAccentColor = if (expanded) tokens.accentPrimary else null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PyrSpacing.InputHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = tokens.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        PyrDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            options = options,
            selected = selected,
            onSelect = onSelect
        )
    }
}
