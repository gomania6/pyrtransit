package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant

enum class PyrButtonVariant {
    Primary,
    Secondary,
    Ghost,
    Danger
}

/**
 * Стандартизированная кнопка `PyrButton` (`12.dp` скругление + тактильный отклик).
 * Варианты: [PyrButtonVariant.Primary] (CTA `Jadę`, поиск), [PyrButtonVariant.Secondary] (контурная),
 * [PyrButtonVariant.Ghost] (текстовая) и [PyrButtonVariant.Danger] (деструктивные действия).
 */
@Composable
fun PyrButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: PyrButtonVariant = PyrButtonVariant.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    compact: Boolean = false,
    shape: Shape = PyrRadius.ButtonShape,
    contentPadding: PaddingValues = if (compact) {
        PaddingValues(horizontal = 12.dp, vertical = 6.dp)
    } else {
        PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    }
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    val minHeight = if (compact) 36.dp else PyrSpacing.ButtonHeight
    val effectiveEnabled = enabled && !loading
    val performClick: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }

    val innerContent: @Composable RowScope.() -> Unit = {
        if (loading) {
            PyrLoadingIndicator(
                size = if (compact) 14.dp else 18.dp,
                strokeWidth = 2.dp,
                color = when (variant) {
                    PyrButtonVariant.Primary -> tokens.onAccentPrimary
                    PyrButtonVariant.Danger -> tokens.onSemanticDanger
                    PyrButtonVariant.Secondary, PyrButtonVariant.Ghost -> tokens.accentPrimary
                }
            )
            Spacer(Modifier.width(8.dp))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 16.dp else 18.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis
        )
    }

    when (variant) {
        PyrButtonVariant.Primary -> Button(
            onClick = performClick,
            enabled = effectiveEnabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.accentPrimary,
                contentColor = tokens.onAccentPrimary,
                disabledContainerColor = tokens.accentPrimary.copy(alpha = 0.38f),
                disabledContentColor = tokens.onAccentPrimary.copy(alpha = 0.65f)
            ),
            contentPadding = contentPadding,
            modifier = modifier.defaultMinSize(minHeight = minHeight),
            content = innerContent
        )

        PyrButtonVariant.Danger -> Button(
            onClick = performClick,
            enabled = effectiveEnabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.semanticDanger,
                contentColor = tokens.onSemanticDanger,
                disabledContainerColor = tokens.semanticDanger.copy(alpha = 0.38f),
                disabledContentColor = tokens.onSemanticDanger.copy(alpha = 0.65f)
            ),
            contentPadding = contentPadding,
            modifier = modifier.defaultMinSize(minHeight = minHeight),
            content = innerContent
        )

        PyrButtonVariant.Secondary -> OutlinedButton(
            onClick = performClick,
            enabled = effectiveEnabled,
            shape = shape,
            border = BorderStroke(
                PyrSpacing.BorderWidth,
                if (effectiveEnabled) tokens.borderSubtle else tokens.borderSubtle.copy(alpha = 0.5f)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = tokens.surfaceCard.copy(alpha = 0.85f),
                contentColor = tokens.textPrimary
            ),
            contentPadding = contentPadding,
            modifier = modifier.defaultMinSize(minHeight = minHeight),
            content = innerContent
        )

        PyrButtonVariant.Ghost -> TextButton(
            onClick = performClick,
            enabled = effectiveEnabled,
            shape = shape,
            colors = ButtonDefaults.textButtonColors(
                contentColor = tokens.accentPrimary
            ),
            contentPadding = contentPadding,
            modifier = modifier.defaultMinSize(minHeight = if (compact) 32.dp else 40.dp),
            content = innerContent
        )
    }
}

/**
 * Компактная круглая/скруглённая иконочная кнопка UI Kit с единой обводкой и тактильным откликом.
 */
@Composable
fun PyrIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    tint: Color = PyrTokens.current.textPrimary,
    containerColor: Color = PyrTokens.current.surfaceElevated,
    borderColor: Color? = PyrTokens.current.borderSubtle,
    shape: Shape = CircleShape,
    elevated: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    GlassSurface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        originalShape = shape,
        glassShape = shape,
        originalColor = containerColor,
        originalBorder = borderColor?.let { BorderStroke(PyrSpacing.BorderWidth, it) },
        originalShadowElevation = if (elevated) 6.dp else 0.dp,
        variant = if (elevated) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.SUBTLE,
        modifier = modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else tint.copy(alpha = 0.42f),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Компактная чип-кнопка UI Kit (`ChipButton`) для фильтров, быстрых действий и переключения режимов.
 */
@Composable
fun PyrChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 36.dp
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    val bgColor = if (selected) tokens.accentPrimaryContainer else tokens.surfaceElevated.copy(alpha = 0.94f)
    val fgColor = if (selected) tokens.onAccentPrimaryContainer else tokens.textPrimary
    val borderColor = if (selected) tokens.accentPrimary else tokens.borderSubtle

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        shape = PyrRadius.ChipShape,
        color = bgColor,
        border = BorderStroke(PyrSpacing.BorderWidth, borderColor),
        modifier = modifier.heightIn(min = height)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (selected) tokens.accentPrimary else tokens.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = if (selected) tokens.accentPrimary else tokens.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
