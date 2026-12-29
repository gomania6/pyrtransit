package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.liquidGlassBorderAndSheen
import pl.poznan.pyrtransit.ui.components.liquidGlassHaloRing
import pl.poznan.pyrtransit.ui.components.liquidGlassTactilePress
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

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
    val isGlass = isLiquidGlassTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val haptic = LocalHapticFeedback.current
    val minHeight = if (compact) 36.dp else PyrSpacing.ButtonHeight
    val effectiveEnabled = enabled && !loading
    val performClick: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }

    val primaryContentColor = if (isGlass) glassPalette.primaryButtonContent else tokens.onAccentPrimary

    val innerContent: @Composable RowScope.() -> Unit = {
        if (loading) {
            PyrLoadingIndicator(
                size = if (compact) 14.dp else 18.dp,
                strokeWidth = 2.dp,
                color = when (variant) {
                    PyrButtonVariant.Primary -> primaryContentColor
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

    if (isGlass) {
        val pillShape = RoundedCornerShape(50)
        val interactionSource = remember { MutableInteractionSource() }
        when (variant) {
            PyrButtonVariant.Primary -> {
                val fillBrush = remember(glassPalette) {
                    Brush.verticalGradient(
                        0.0f to glassPalette.primaryButtonTop,
                        1.0f to glassPalette.primaryButtonBottom
                    )
                }
                val rimBrush = remember(glassPalette) {
                    Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.48f),
                        0.55f to glassPalette.specularMid,
                        1.0f to Color.White.copy(alpha = 0.28f)
                    )
                }
                Box(
                    modifier = modifier
                        .defaultMinSize(minHeight = minHeight)
                        .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.968f)
                        .graphicsLayer { alpha = if (effectiveEnabled) 1f else 0.45f }
                        .shadow(
                            elevation = if (effectiveEnabled) 4.dp else 0.dp,
                            shape = pillShape,
                            ambientColor = glassPalette.shadowAmbient,
                            spotColor = tokens.accentPrimary.copy(alpha = 0.34f),
                            clip = false
                        )
                        .clip(pillShape)
                        .background(fillBrush, pillShape)
                        .drawWithContent {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to Color.White.copy(alpha = if (glassPalette.isDark) 0.09f else 0.05f),
                                    0.48f to Color.Transparent
                                )
                            )
                            drawContent()
                        }
                        .border(BorderStroke(1.dp, rimBrush), pillShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            enabled = effectiveEnabled,
                            role = Role.Button,
                            onClick = performClick
                        )
                        .padding(contentPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(LocalContentColor provides primaryContentColor) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            content = innerContent
                        )
                    }
                }
            }

            PyrButtonVariant.Secondary -> {
                Box(
                    modifier = modifier
                        .defaultMinSize(minHeight = minHeight)
                        .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.972f)
                        .graphicsLayer { alpha = if (effectiveEnabled) 1f else 0.48f }
                        .liquidGlassBorderAndSheen(
                            shape = pillShape,
                            variant = GlassSurfaceVariant.STANDARD
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            enabled = effectiveEnabled,
                            role = Role.Button,
                            onClick = performClick
                        )
                        .padding(contentPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(LocalContentColor provides tokens.textPrimary) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            content = innerContent
                        )
                    }
                }
            }

            PyrButtonVariant.Danger -> {
                val dangerBrush = remember(tokens) {
                    Brush.verticalGradient(
                        0.0f to tokens.semanticDanger.copy(alpha = 0.94f),
                        1.0f to tokens.semanticDanger.copy(alpha = 0.80f)
                    )
                }
                Box(
                    modifier = modifier
                        .defaultMinSize(minHeight = minHeight)
                        .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.968f)
                        .graphicsLayer { alpha = if (effectiveEnabled) 1f else 0.45f }
                        .shadow(
                            elevation = if (effectiveEnabled) 7.dp else 0.dp,
                            shape = pillShape,
                            ambientColor = tokens.semanticDanger.copy(alpha = 0.34f),
                            spotColor = tokens.semanticDanger.copy(alpha = 0.34f),
                            clip = false
                        )
                        .clip(pillShape)
                        .background(dangerBrush, pillShape)
                        .drawWithContent {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to Color.White.copy(alpha = 0.14f),
                                    0.45f to Color.Transparent
                                )
                            )
                            drawContent()
                        }
                        .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.27f)), pillShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            enabled = effectiveEnabled,
                            role = Role.Button,
                            onClick = performClick
                        )
                        .padding(contentPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(LocalContentColor provides tokens.onSemanticDanger) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            content = innerContent
                        )
                    }
                }
            }

            PyrButtonVariant.Ghost -> TextButton(
                onClick = performClick,
                enabled = effectiveEnabled,
                shape = pillShape,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = tokens.accentPrimary
                ),
                contentPadding = contentPadding,
                modifier = modifier.defaultMinSize(minHeight = if (compact) 32.dp else 40.dp),
                content = innerContent
            )
        }
        return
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
    if (isLiquidGlassTheme) {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .size(size)
                .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.92f)
                .liquidGlassHaloRing(shape = shape, elevated = elevated)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else tint.copy(alpha = 0.42f),
                modifier = Modifier.size(iconSize)
            )
        }
        return
    }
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
    val isGlass = isLiquidGlassTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val haptic = LocalHapticFeedback.current
    if (isGlass) {
        val pillShape = RoundedCornerShape(50)
        val interactionSource = remember { MutableInteractionSource() }
        val glassTint = when {
            selected && glassPalette.isDark -> tokens.accentPrimary.copy(alpha = 0.22f)
            selected -> Color(0xF0FFFFFF)
            else -> glassPalette.glassSurfaceSubtle
        }
        val fgColor = if (selected && glassPalette.isDark) Color.White else if (selected) tokens.onAccentPrimaryContainer else tokens.textPrimary
        Box(
            modifier = modifier
                .heightIn(min = height)
                .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.96f)
                .graphicsLayer { alpha = if (enabled) 1f else 0.48f }
                .liquidGlassBorderAndSheen(
                    shape = pillShape,
                    variant = if (selected) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.SUBTLE,
                    accentBorderColor = if (selected) tokens.accentPrimary else null,
                    borderWidth = if (selected) 1.15.dp else 1.dp,
                    tintOverride = glassTint
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp),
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
        return
    }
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
