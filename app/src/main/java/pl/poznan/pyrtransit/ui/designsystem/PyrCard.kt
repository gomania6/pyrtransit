package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassCombinedClickableSurface
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant

/**
 * UI Kit Component #2: Базовая карточка `PyrCard`.
 *
 * Единый контейнер для карточек маршрутов в ленте, блока *Bejmy*, плиток быстрого доступа
 * (`Dom / Praca / Centrum`), карточек настроек и всплывающих карточек:
 * - скругление `16.dp` (в Liquid Glass — `24.dp`),
 * - тонкая обводка `1.dp` (`borderSubtle`),
 * - стандартные внутренние отступы `16.dp` (можно переопределить через [contentPadding]).
 */
@Composable
fun PyrCard(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    containerColor: Color? = null,
    borderColor: Color? = null,
    shape: Shape = PyrRadius.CardShape,
    glassShape: Shape = RoundedCornerShape(24.dp),
    shadowElevation: Dp = if (elevated) 6.dp else 0.dp,
    contentPadding: PaddingValues = PaddingValues(PyrSpacing.CardPadding),
    accentBorderColor: Color? = null,
    content: @Composable () -> Unit
) {
    val tokens = PyrTokens.current
    val resolvedColor = containerColor ?: if (elevated) tokens.surfaceElevated else tokens.surfaceCard
    val resolvedBorder = borderColor ?: accentBorderColor ?: tokens.borderSubtle

    GlassSurface(
        modifier = modifier,
        originalShape = shape,
        glassShape = glassShape,
        originalColor = resolvedColor,
        originalBorder = BorderStroke(PyrSpacing.BorderWidth, resolvedBorder),
        originalShadowElevation = shadowElevation,
        variant = if (elevated) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.STANDARD,
        glassAccentColor = accentBorderColor
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

/**
 * Кликабельный вариант `PyrCard` с тактильным откликом.
 */
@Composable
fun PyrCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    elevated: Boolean = false,
    containerColor: Color? = null,
    borderColor: Color? = null,
    shape: Shape = PyrRadius.CardShape,
    glassShape: Shape = RoundedCornerShape(24.dp),
    shadowElevation: Dp = if (elevated) 6.dp else 0.dp,
    contentPadding: PaddingValues = PaddingValues(PyrSpacing.CardPadding),
    accentBorderColor: Color? = null,
    hapticFeedback: Boolean = true,
    content: @Composable () -> Unit
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    val resolvedColor = containerColor ?: if (elevated) tokens.surfaceElevated else tokens.surfaceCard
    val resolvedBorder = borderColor ?: accentBorderColor ?: tokens.borderSubtle

    GlassSurface(
        onClick = {
            if (hapticFeedback) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        },
        enabled = enabled,
        modifier = modifier,
        originalShape = shape,
        glassShape = glassShape,
        originalColor = resolvedColor,
        originalBorder = BorderStroke(PyrSpacing.BorderWidth, resolvedBorder),
        originalShadowElevation = shadowElevation,
        variant = if (elevated) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.STANDARD,
        glassAccentColor = accentBorderColor
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

/**
 * Вариант `PyrCard` с поддержкой долгого нажатия (плитки быстрого доступа `Dom / Praca / Centrum`).
 */
@Composable
fun PyrLongClickableCard(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    containerColor: Color? = null,
    borderColor: Color? = null,
    shape: Shape = PyrRadius.CardShape,
    glassShape: Shape = RoundedCornerShape(22.dp),
    contentPadding: PaddingValues = PaddingValues(PyrSpacing.CompactPadding),
    accentBorderColor: Color? = null,
    content: @Composable () -> Unit
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    val resolvedColor = containerColor ?: if (elevated) tokens.surfaceElevated else tokens.surfaceCard
    val resolvedBorder = borderColor ?: accentBorderColor ?: tokens.borderSubtle

    GlassCombinedClickableSurface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongClick()
        },
        modifier = modifier,
        originalShape = shape,
        glassShape = glassShape,
        originalColor = resolvedColor,
        originalBorder = BorderStroke(PyrSpacing.BorderWidth, resolvedBorder),
        variant = if (elevated) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.STANDARD,
        glassAccentColor = accentBorderColor
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}
