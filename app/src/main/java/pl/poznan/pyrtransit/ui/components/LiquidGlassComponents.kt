package pl.poznan.pyrtransit.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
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
import androidx.compose.ui.unit.sp
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenDark
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme

/**
 * Дополнительный нижний отступ для контента, когда поверх экрана в теме Liquid Glass
 * отображается плавающая стеклянная капсула навигации.
 * В теме [AppVisualStyle.ORIGINAL] всегда равен `0.dp`.
 */
val LocalFloatingNavBarBottomPadding = compositionLocalOf { 0.dp }

enum class GlassSurfaceVariant {
    /** Стандартная карточка: полупрозрачное тонированное стекло + блик по контуру */
    STANDARD,

    /** Верхние шапки, диалоги, всплывающие карточки поверх карты — чуть выше плотность для идеальной читаемости */
    ELEVATED,

    /** Вложенные капсулы, поля ввода и второстепенные элементы внутри стеклянных карточек */
    SUBTLE
}


/**
 * Тактильная физика нажатия для стеклянных элементов Liquid Glass:
 * плавное spring-сжатие и мягкая глянцевая вспышка по поверхности при касании.
 */
fun Modifier.liquidGlassTactilePress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.974f
): Modifier = composed {
    if (!isLiquidGlassTheme) return@composed this
    val palette = LocalLiquidGlassPalette.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "liquidGlassTactileScale"
    )
    val pressSheenAlpha by animateFloatAsState(
        targetValue = if (isPressed) (if (palette.isDark) 0.14f else 0.24f) else 0f,
        animationSpec = tween(140),
        label = "liquidGlassTactileSheen"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (pressSheenAlpha > 0.005f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = pressSheenAlpha),
                        1.0f to Color.Transparent
                    )
                )
            }
        }
}

/** Мягкий блик вдоль верхнего края, без повторного контура у вложенных элементов. */
fun Modifier.liquidGlassBorderAndSheen(
    shape: Shape = RoundedCornerShape(24.dp),
    variant: GlassSurfaceVariant = GlassSurfaceVariant.STANDARD,
    accentBorderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    tintOverride: Color? = null
): Modifier = composed {
    if (!isLiquidGlassTheme) return@composed this
    val palette = LocalLiquidGlassPalette.current
    val fillColor = tintOverride ?: when (variant) {
        GlassSurfaceVariant.STANDARD -> palette.glassSurface
        GlassSurfaceVariant.ELEVATED -> palette.glassSurfaceElevated
        GlassSurfaceVariant.SUBTLE -> palette.glassSurfaceSubtle
    }
    val rim = remember(palette, accentBorderColor) {
        Brush.linearGradient(
            0f to palette.specularTop,
            0.38f to (accentBorderColor ?: palette.specularMid),
            0.68f to (accentBorderColor ?: palette.specularBottom),
            1f to palette.specularTop
        )
    }
    val sheen = remember(palette) {
        Brush.verticalGradient(
            0f to palette.sheenTop,
            0.18f to palette.sheenTop.copy(alpha = palette.sheenTop.alpha * 0.32f),
            0.55f to Color.Transparent,
            0.88f to palette.sheenBottom,
            1f to palette.specularMid.copy(alpha = 0.045f)
        )
    }
    val depth = when (variant) {
        GlassSurfaceVariant.SUBTLE -> 0.dp
        GlassSurfaceVariant.STANDARD -> 3.dp
        GlassSurfaceVariant.ELEVATED -> 6.dp
    }
    val frost = if (variant != GlassSurfaceVariant.SUBTLE &&
        (tintOverride == null || tintOverride == palette.glassTopBar || tintOverride == palette.glassNavCapsule)
    ) Modifier.frostedWallpaper() else Modifier
    this.shadow(depth, shape, clip = false, ambientColor = palette.shadowAmbient, spotColor = palette.shadowAmbient)
        .clip(shape)
        .then(frost)
        .background(fillColor)
        .background(sheen)
        .drawWithCache {
            val radius = minOf(size.width * 0.62f, size.height * 1.65f).coerceAtLeast(1f)
            val glint = Brush.radialGradient(
                listOf(Color.White.copy(alpha = if (palette.isDark) 0.055f else 0.19f), Color.Transparent),
                center = Offset(size.width * 0.13f, -radius * 0.3f),
                radius = radius
            )
            val reflection = Brush.radialGradient(
                listOf(Color(0x1974CCFF), Color.Transparent),
                center = Offset(size.width * 0.9f, size.height + radius * 0.25f),
                radius = radius
            )
            onDrawBehind {
                drawRect(glint)
                drawRect(reflection)
            }
        }
        .border(borderWidth, rim, shape)
}

fun Modifier.liquidGlassHaloRing(
    shape: Shape = CircleShape,
    elevated: Boolean = false
): Modifier = composed {
    if (!isLiquidGlassTheme) return@composed this
    val palette = LocalLiquidGlassPalette.current
    liquidGlassBorderAndSheen(
        shape = shape,
        variant = if (elevated) GlassSurfaceVariant.STANDARD else GlassSurfaceVariant.SUBTLE,
        tintOverride = palette.haloRingFill
    )
}

/**
 * Переиспользуемый контейнер `GlassSurface`:
 * - В режиме [AppVisualStyle.ORIGINAL] рендерит стандартный Material3 [Surface] 1-в-1 без каких-либо отличий.
 * - В режиме [AppVisualStyle.LIQUID_GLASS] применяет полупрозрачное тонированное стекло, внутренний световой блик,
 *   градиентный 1.dp контур (сверху белый блик -> снизу мягкий акцент) и увеличенные скругления (22–28.dp).
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    originalShape: Shape = RoundedCornerShape(16.dp),
    glassShape: Shape = RoundedCornerShape(24.dp),
    originalColor: Color = MaterialTheme.colorScheme.surface,
    originalBorder: BorderStroke? = null,
    originalShadowElevation: Dp = 0.dp,
    originalTonalElevation: Dp = 0.dp,
    variant: GlassSurfaceVariant = GlassSurfaceVariant.STANDARD,
    glassAccentColor: Color? = null,
    glassBorderWidth: Dp = 1.dp,
    glassTintOverride: Color? = null,
    content: @Composable () -> Unit
) {
    if (!isLiquidGlassTheme) {
        val ztmBorder = if (isZtmPoznanTheme) {
            originalBorder ?: BorderStroke(0.85.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            originalBorder
        }
        Surface(
            modifier = modifier,
            shape = originalShape,
            color = originalColor,
            border = ztmBorder,
            shadowElevation = originalShadowElevation,
            tonalElevation = originalTonalElevation,
            content = content
        )
    } else {
        Box(
            modifier = modifier.liquidGlassBorderAndSheen(
                shape = glassShape,
                variant = variant,
                accentBorderColor = glassAccentColor,
                borderWidth = glassBorderWidth,
                tintOverride = glassTintOverride
            )
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    }
}

/**
 * Кликабельный вариант `GlassSurface` (в режиме `ORIGINAL` 1-в-1 делегирует в `Surface(onClick = ...)`).
 */
@Composable
fun GlassSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    originalShape: Shape = RoundedCornerShape(16.dp),
    glassShape: Shape = RoundedCornerShape(24.dp),
    originalColor: Color = MaterialTheme.colorScheme.surface,
    originalBorder: BorderStroke? = null,
    originalShadowElevation: Dp = 0.dp,
    originalTonalElevation: Dp = 0.dp,
    variant: GlassSurfaceVariant = GlassSurfaceVariant.STANDARD,
    glassAccentColor: Color? = null,
    glassBorderWidth: Dp = 1.dp,
    glassTintOverride: Color? = null,
    content: @Composable () -> Unit
) {
    if (!isLiquidGlassTheme) {
        val ztmBorder = if (isZtmPoznanTheme) {
            originalBorder ?: BorderStroke(0.85.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            originalBorder
        }
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = originalShape,
            color = originalColor,
            border = ztmBorder,
            shadowElevation = originalShadowElevation,
            tonalElevation = originalTonalElevation,
            content = content
        )
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.978f)
                .liquidGlassBorderAndSheen(
                    shape = glassShape,
                    variant = variant,
                    accentBorderColor = glassAccentColor,
                    borderWidth = glassBorderWidth,
                    tintOverride = glassTintOverride
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick
                )
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    }
}

/**
 * Вариант `GlassSurface` с поддержкой долгого нажатия (`combinedClickable`) для карточек быстрого доступа.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCombinedClickableSurface(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    originalShape: Shape = RoundedCornerShape(14.dp),
    glassShape: Shape = RoundedCornerShape(22.dp),
    originalColor: Color = MaterialTheme.colorScheme.surface,
    originalBorder: BorderStroke? = null,
    variant: GlassSurfaceVariant = GlassSurfaceVariant.STANDARD,
    glassAccentColor: Color? = null,
    content: @Composable () -> Unit
) {
    if (!isLiquidGlassTheme) {
        Surface(
            modifier = modifier
                .clip(originalShape)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                ),
            shape = originalShape,
            color = originalColor,
            border = originalBorder,
            content = content
        )
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .liquidGlassTactilePress(interactionSource = interactionSource, pressedScale = 0.968f)
                .liquidGlassBorderAndSheen(
                    shape = glassShape,
                    variant = variant,
                    accentBorderColor = glassAccentColor
                )
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    }
}

/**
 * Фирменная двухцветная полоса-акцент в стиле познаньских трамваев Moderus Gamma / автобусов Solaris:
 * насыщенный трамвайно-изумрудный + солнечно-жёлтый (`#F5C400`).
 */
@Composable
fun ZtmPoznanAccentStripe(
    modifier: Modifier = Modifier,
    height: Dp = 3.dp
) {
    val isDark = LocalLiquidGlassPalette.current.isDark
    val green = if (isDark) ZtmPoznanGreenDark else ZtmPoznanGreenLight
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.horizontalGradient(
                    0.0f to green,
                    0.66f to green,
                    0.74f to ZtmPoznanYellow,
                    1.0f to ZtmPoznanYellow
                )
            )
    )
}

/**
 * Полноширинная прямоугольная верхняя панель (TopBar):
 * - В режиме [AppVisualStyle.ORIGINAL] рендерит стандартный прямоугольный [Surface] 1-в-1;
 * - В режиме [AppVisualStyle.BIMBA_BUS] рендерит прямоугольный [Surface] с зелёно-жёлтой
 *   полосой-акцентом познаньского транспорта вдоль нижней кромки;
 * - В режиме [AppVisualStyle.LIQUID_GLASS] плавно примыкает к статус-бару без закруглений углов,
 *   сохраняя эффект стекла и тонкую 1.dp нижнюю границу-блик по всей ширине экрана.
 */
@Composable
fun GlassTopBarSurface(
    modifier: Modifier = Modifier,
    originalColor: Color = MaterialTheme.colorScheme.surface,
    glassTintOverride: Color? = null,
    roundedBottom: Boolean = true,
    content: @Composable () -> Unit
) {
    if (!isLiquidGlassTheme) {
        val isZtm = isZtmPoznanTheme
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RectangleShape,
            color = originalColor
        ) {
            if (isZtm) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    content()
                    ZtmPoznanAccentStripe(height = 3.dp)
                }
            } else {
                content()
            }
        }
    } else {
        val palette = LocalLiquidGlassPalette.current
        val fillColor = glassTintOverride ?: palette.glassTopBar
        val bottomCornerDp = if (roundedBottom) 26.dp else 0.dp
        val headerShape = if (roundedBottom) {
            RoundedCornerShape(bottomStart = bottomCornerDp, bottomEnd = bottomCornerDp)
        } else {
            RectangleShape
        }
        Box(
            modifier = modifier.fillMaxWidth().liquidGlassBorderAndSheen(
                shape = headerShape,
                variant = GlassSurfaceVariant.STANDARD,
                tintOverride = fillColor
            )
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    }
}


/**
 * Описание вкладки плавающей стеклянной капсулы навигации.
 */
data class LiquidGlassNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

// Свет рисуется под подписями и перемещается вместе с выделенной вкладкой.
@Composable
internal fun Modifier.glassNavLens(shape: Shape): Modifier {
    val palette = LocalLiquidGlassPalette.current
    val edge = remember(palette) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = if (palette.isDark) 0.52f else 0.9f),
            0.32f to palette.specularMid,
            0.68f to palette.specularBottom,
            1f to Color(0x7394F7E5)
        )
    }
    return clip(shape)
        .background(palette.glassNavDroplet)
        .drawWithCache {
            val radius = size.height.coerceAtLeast(1f)
            val upperLight = Brush.radialGradient(
                listOf(Color.White.copy(alpha = if (palette.isDark) 0.28f else 0.72f), Color.Transparent),
                center = Offset(size.width * 0.19f, -radius * 0.21f),
                radius = radius * 0.83f
            )
            val lowerLight = Brush.radialGradient(
                listOf(if (palette.isDark) Color(0x665AF0CF) else Color(0x4211AC96), Color.Transparent),
                center = Offset(size.width * 0.82f, radius * 1.15f),
                radius = radius * 0.82f
            )
            val depth = Brush.verticalGradient(
                0f to palette.sheenTop,
                0.35f to Color.Transparent,
                0.79f to Color(0x14032937),
                1f to Color(0x297AEDDC)
            )
            onDrawBehind {
                drawRect(depth)
                drawRect(upperLight)
                drawRect(lowerLight)
            }
        }
        .border(1.dp, edge, shape)
}

/**
 * Плавающая стеклянная капсула нижней навигации
 * с отступами от краёв экрана, градиентным бликом и плавной `spring`-анимацией «капли» активной вкладки.
 */
@Composable
fun LiquidGlassFloatingNavBar(
    items: List<LiquidGlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val palette = LocalLiquidGlassPalette.current
    val capsuleShape = RoundedCornerShape(50)
    val dropletShape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .liquidGlassBorderAndSheen(
                    shape = capsuleShape,
                    variant = GlassSurfaceVariant.ELEVATED,
                    tintOverride = palette.glassNavCapsule
                )
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val itemWidth = maxWidth / items.size
                val dropletOffset by animateDpAsState(
                    targetValue = itemWidth * safeIndex,
                    animationSpec = spring(
                        dampingRatio = 0.68f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "liquidGlassNavDropletOffset"
                )

                // Подсветка активной вкладки перемещается под иконками.
                Box(
                    modifier = Modifier
                        .offset(x = dropletOffset)
                        .width(itemWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp, vertical = 1.dp)
                        .glassNavLens(dropletShape)
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    items.forEachIndexed { index, item ->
                        val isSelected = index == safeIndex
                        val iconScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.08f else 0.96f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "liquidNavIconScale_$index"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) {
                                if (palette.isDark) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = tween(200),
                            label = "liquidNavColor_$index"
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(dropletShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelect(index) }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = contentColor,
                                modifier = Modifier
                                    .size(22.dp)
                                    .scale(iconScale)
                            )
                            Text(
                                text = item.label,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Переключатель с плавным растяжением ползунка при смене состояния. */
@Composable
fun LiquidGlassLensSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalLiquidGlassPalette.current
    val haptic = LocalHapticFeedback.current
    val accent = MaterialTheme.colorScheme.primary

    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.70f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "liquidGlassSwitchProgress"
    )
    val trackFill by animateColorAsState(
        targetValue = if (checked) palette.switchTrackOn else palette.switchTrackOff,
        animationSpec = tween(220),
        label = "liquidGlassSwitchTrackFill"
    )
    val trackBorderBrush = remember(palette, checked, accent) {
        Brush.linearGradient(
            0.0f to palette.specularTop,
            0.45f to palette.specularMid,
            1.0f to if (checked) accent.copy(alpha = 0.72f) else palette.specularBottom
        )
    }

    val trackWidth = 58.dp
    val trackHeight = 32.dp
    val trackShape = RoundedCornerShape(50)
    // В середине хода линза слегка вытягивается по горизонтали, имитируя поверхностное натяжение жидкости
    val midMotionStretch = (1f - kotlin.math.abs(progress * 2f - 1f)).coerceIn(0f, 1f)
    val thumbHeight = 26.dp
    val thumbWidth = 26.dp + (5.dp * midMotionStretch)
    val maxTravel = trackWidth - thumbWidth - 6.dp
    val thumbOffsetX = 3.dp + (maxTravel * progress)

    val interactionModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onValueChange = { next ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(next)
            }
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(trackShape)
            .background(trackFill, trackShape)
            .border(BorderStroke(1.dp, trackBorderBrush), trackShape)
            .then(interactionModifier),
        contentAlignment = Alignment.CenterStart
    ) {
        val lensShape = RoundedCornerShape(50)
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetX)
                .size(width = thumbWidth, height = thumbHeight)
                .shadow(
                    elevation = 2.dp,
                    shape = lensShape,
                    ambientColor = palette.shadowAmbient,
                    spotColor = palette.shadowAmbient,
                    clip = false
                )
                .clip(lensShape)
                .background(palette.switchLensCenter)
                .border(1.dp, palette.switchLensRim, lensShape),
            contentAlignment = Alignment.Center
        ) {
            if (progress > 0.35f) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color(0xFF075C50),
                    modifier = Modifier
                        .size(14.dp)
                        .graphicsLayer { alpha = ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f) }
                )
            }
        }
    }
}

/**
 * Возвращает адаптивный цвет разделителя: мягкий стеклянный в Liquid Glass, стандартный `outlineVariant` в Original.
 */
@Composable
fun adaptiveDividerColor(): Color =
    if (isLiquidGlassTheme) LocalLiquidGlassPalette.current.divider else MaterialTheme.colorScheme.outlineVariant

/**
 * Возвращает адаптивный цвет контейнера для диалогов и bottom sheet
 * (в теме Liquid Glass — плотное тонированное стекло alpha ~0.92–0.94 для чёткой читаемости без «каши»).
 */
@Composable
fun adaptiveDialogContainerColor(): Color =
    if (isLiquidGlassTheme) LocalLiquidGlassPalette.current.glassDialogContainer else MaterialTheme.colorScheme.surface

/**
 * Возвращает адаптивный цвет затемняющей подложки (`scrim`) за модальными шторками.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun adaptiveModalScrimColor(): Color =
    if (isLiquidGlassTheme) LocalLiquidGlassPalette.current.glassModalScrim else BottomSheetDefaults.ScrimColor
