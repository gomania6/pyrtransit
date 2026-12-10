package pl.poznan.pyrtransit.ui.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.theme.LocalAppVisualStyle
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenDark
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme
import java.io.File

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
 * Аппаратное размытие через Android 12+ (`API 31+`) `RenderEffect` с кэшированием экземпляра
 * для 60 FPS без аллокаций при скролле. На API 26–30 безопасно работает как no-op
 * (используется плавный градиентно-морозный фолбэк).
 */
fun Modifier.liquidGlassBlur(radius: Dp): Modifier = composed {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || radius <= 0.dp) {
        return@composed this
    }
    val density = LocalDensity.current
    val radiusPx = remember(radius, density) { with(density) { radius.toPx() } }
    if (radiusPx <= 0.5f) return@composed this

    val renderEffect = remember(radiusPx) {
        AndroidRenderEffect.createBlurEffect(
            radiusPx,
            radiusPx,
            Shader.TileMode.CLAMP
        ).asComposeRenderEffect()
    }
    this.graphicsLayer {
        this.renderEffect = renderEffect
        clip = false
    }
}

/**
 * Модификатор стеклянной поверхности в стиле Android 17 Liquid Glass.
 * В режиме [AppVisualStyle.ORIGINAL] возвращает модификатор без изменений.
 */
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
    val bottomBorder = accentBorderColor?.copy(alpha = 0.72f) ?: palette.specularBottom
    val borderBrush = remember(palette, bottomBorder) {
        Brush.linearGradient(
            colors = listOf(
                palette.specularTop,
                palette.specularMid,
                bottomBorder
            )
        )
    }
    val sheenBrush = remember(palette) {
        Brush.verticalGradient(
            colors = listOf(
                palette.sheenTop,
                Color.Transparent,
                palette.sheenBottom
            )
        )
    }
    val shadowElev = when (variant) {
        GlassSurfaceVariant.ELEVATED -> 10.dp
        GlassSurfaceVariant.STANDARD -> 3.dp
        GlassSurfaceVariant.SUBTLE -> 0.dp
    }
    val shadowTint = if (palette.isDark) Color(0xAA020B08) else Color(0x380E402D)

    this
        .then(
            if (shadowElev > 0.dp) {
                Modifier.shadow(
                    elevation = shadowElev,
                    shape = shape,
                    ambientColor = shadowTint,
                    spotColor = shadowTint,
                    clip = false
                )
            } else {
                Modifier
            }
        )
        .clip(shape)
        .background(fillColor, shape)
        .drawWithContent {
            drawRect(brush = sheenBrush)
            drawContent()
        }
        .border(BorderStroke(borderWidth, borderBrush), shape)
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
        Box(
            modifier = modifier
                .liquidGlassBorderAndSheen(
                    shape = glassShape,
                    variant = variant,
                    accentBorderColor = glassAccentColor,
                    borderWidth = glassBorderWidth,
                    tintOverride = glassTintOverride
                )
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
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
        Box(
            modifier = modifier
                .liquidGlassBorderAndSheen(
                    shape = glassShape,
                    variant = variant,
                    accentBorderColor = glassAccentColor
                )
                .combinedClickable(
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
        val sheenBrush = remember(palette) {
            Brush.verticalGradient(
                colors = listOf(
                    palette.sheenTop.copy(alpha = if (palette.isDark) 0.12f else 0.42f),
                    Color.Transparent,
                    palette.sheenBottom
                )
            )
        }
        val bottomSpecularBrush = remember(palette) {
            Brush.horizontalGradient(
                colors = listOf(
                    palette.specularMid,
                    palette.specularTop,
                    palette.specularBottom,
                    palette.specularMid
                )
            )
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(fillColor)
                .drawWithContent {
                    drawRect(brush = sheenBrush)
                    drawContent()
                    val strokePx = 1.dp.toPx()
                    drawLine(
                        brush = bottomSpecularBrush,
                        start = Offset(0f, size.height - strokePx * 0.5f),
                        end = Offset(size.width, size.height - strokePx * 0.5f),
                        strokeWidth = strokePx
                    )
                }
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    }
}

/**
 * Фирменный атмосферный фон главного экрана в теме [AppVisualStyle.LIQUID_GLASS]:
 * глубокий графитово-изумрудный градиент со световыми бликами и крупным полупрозрачным
 * водяным знаком оригинального логотипа PyrTransit (без зелёного фона и без нагрузки карты на GPU).
 */
@Composable
fun LiquidGlassHomeBackdrop(
    modifier: Modifier = Modifier
) {
    if (!isLiquidGlassTheme) return
    val palette = LocalLiquidGlassPalette.current
    val baseGradient = remember(palette.isDark) {
        if (palette.isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF070F0D),
                    Color(0xFF061612),
                    Color(0xFF030B09)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFE2EFE9),
                    Color(0xFFECF5F1),
                    Color(0xFFDCEBE4)
                )
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseGradient)
    ) {
        // Мягкие размытые графитово-изумрудные и серебристые световые блики
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBlur(42.dp)
        ) {
            val w = size.width
            val h = size.height
            // Верхне-левое графитово-изумрудное свечение
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (palette.isDark) Color(0x3610B981) else Color(0x526EE7B7),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.16f, h * 0.18f),
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.16f, h * 0.18f)
            )
            // Право-средний холодный световой блик (эффект преломления стекла)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (palette.isDark) Color(0x2294D2C4) else Color(0x5CFFFFFF),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.86f, h * 0.44f),
                    radius = w * 0.72f
                ),
                radius = w * 0.72f,
                center = Offset(w * 0.86f, h * 0.44f)
            )
            // Нижнее глубокое хвойно-изумрудное свечение за плавающей капсулой
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (palette.isDark) Color(0x45065F46) else Color(0x4AA7F3D0),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.46f, h * 0.88f),
                    radius = w * 0.92f
                ),
                radius = w * 0.92f,
                center = Offset(w * 0.46f, h * 0.88f)
            )
        }

        // Тонкий диагональный стеклянный световой луч для глубины
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        if (palette.isDark) Color(0x0DFFFFFF) else Color(0x38FFFFFF),
                        Color.Transparent
                    ),
                    start = Offset(w * 0.05f, h * 0.15f),
                    end = Offset(w * 0.95f, h * 0.78f)
                )
            )
        }

        // Крупный полупрозрачный водяной знак оригинального логотипа PyrTransit (жёлтая картошка + белый пин без зелёного фона)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 140.dp, bottom = 56.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(280.dp)
                    .graphicsLayer {
                        alpha = if (palette.isDark) 0.14f else 0.17f
                    }
            )
        }
    }
}

/**
 * Фоновый атмосферный градиентный слой с мягким `RenderEffect`-размытием на Android 12+
 * (и гладким радиальным фолбэком на Android 8–11).
 * Используется на экранах без карты и в качестве подложки под векторную карту.
 */
@Composable
fun LiquidGlassScreenBackdrop(
    modifier: Modifier = Modifier
) {
    if (!isLiquidGlassTheme) return
    val palette = LocalLiquidGlassPalette.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backdropBase)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBlur(36.dp)
        ) {
            val w = size.width
            val h = size.height
            // Верхне-левое изумрудное свечение
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.backdropOrbPrimary.copy(alpha = if (palette.isDark) 0.34f else 0.44f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.14f, h * 0.14f),
                    radius = w * 0.82f
                ),
                radius = w * 0.82f,
                center = Offset(w * 0.14f, h * 0.14f)
            )
            // Право-среднее небесно-бирюзовое свечение
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.backdropOrbSecondary.copy(alpha = if (palette.isDark) 0.24f else 0.36f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.88f, h * 0.42f),
                    radius = w * 0.78f
                ),
                radius = w * 0.78f,
                center = Offset(w * 0.88f, h * 0.42f)
            )
            // Нижнее глубокое хвойно-изумрудное свечение за плавающей капсулой навигации
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.backdropOrbTertiary.copy(alpha = if (palette.isDark) 0.46f else 0.48f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.42f, h * 0.90f),
                    radius = w * 0.90f
                ),
                radius = w * 0.90f,
                center = Offset(w * 0.42f, h * 0.90f)
            )
        }
    }
}

/**
 * Подложка с векторной офлайн-картой города (`poznan.pmtiles`) для экранов маршрутов в теме [AppVisualStyle.LIQUID_GLASS].
 * - Использует `TextureView` (`textureMode(true)`), чтобы на Android 12+ (`API 31+`) реальное GPU-размытие
 *   `RenderEffect` мягко размывало карту города прямо за стеклянными карточками без просадок FPS при скролле.
 * - Отключает жесты и ограничивает частоту отрисовки (`15 FPS`) для минимального расхода батареи.
 * - На API < 31 и при отсутствии загруженного файла карты плавно деградирует к морозной градиентной вуали.
 */
@Composable
fun LiquidGlassAmbientMapBackdrop(
    localMapFile: File?,
    isDarkTheme: Boolean,
    focusLat: Double = AppConfig.POZNAN_CENTER_LAT,
    focusLon: Double = AppConfig.POZNAN_CENTER_LON,
    zoom: Double = 13.0,
    blurRadius: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    if (!isLiquidGlassTheme) return
    val palette = LocalLiquidGlassPalette.current
    val hasLocalMap = localMapFile != null && localMapFile.exists() && localMapFile.length() > 0L

    Box(modifier = modifier.fillMaxSize()) {
        LiquidGlassScreenBackdrop(modifier = Modifier.fillMaxSize())

        if (hasLocalMap) {
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val styleJson = remember(localMapFile?.absolutePath, isDarkTheme) {
                OfflineMapStyleHelper.buildOfflineMapStyleJson(localMapFile, isDarkTheme)
            }
            var appliedStyle by remember { mutableStateOf<String?>(null) }
            var appliedTarget by remember { mutableStateOf<Pair<Double, Double>?>(null) }

            val mapView = remember {
                val options = MapLibreMapOptions.createFromAttributes(context)
                    .textureMode(true)
                    .compassEnabled(false)
                    .logoEnabled(false)
                    .attributionEnabled(false)
                MapView(context, options).apply {
                    onCreate(null)
                    setMaximumFps(15)
                }
            }

            val lifecycleState = remember(mapView) {
                object {
                    var started = false
                    var resumed = false
                    var destroyed = false
                }
            }
            DisposableEffect(mapView) {
                onDispose {
                    if (!lifecycleState.destroyed) {
                        lifecycleState.destroyed = true
                        if (lifecycleState.resumed) {
                            lifecycleState.resumed = false
                            mapView.onPause()
                        }
                        if (lifecycleState.started) {
                            lifecycleState.started = false
                            mapView.onStop()
                        }
                        mapView.onDestroy()
                    }
                }
            }
            DisposableEffect(lifecycleOwner, mapView) {
                val observer = LifecycleEventObserver { _, event ->
                    if (lifecycleState.destroyed) return@LifecycleEventObserver
                    when (event) {
                        Lifecycle.Event.ON_START -> if (!lifecycleState.started) {
                            lifecycleState.started = true
                            mapView.onStart()
                        }
                        Lifecycle.Event.ON_RESUME -> if (!lifecycleState.resumed) {
                            if (!lifecycleState.started) {
                                lifecycleState.started = true
                                mapView.onStart()
                            }
                            lifecycleState.resumed = true
                            mapView.onResume()
                        }
                        Lifecycle.Event.ON_PAUSE -> if (lifecycleState.resumed) {
                            lifecycleState.resumed = false
                            mapView.onPause()
                        }
                        Lifecycle.Event.ON_STOP -> if (lifecycleState.started) {
                            if (lifecycleState.resumed) {
                                lifecycleState.resumed = false
                                mapView.onPause()
                            }
                            lifecycleState.started = false
                            mapView.onStop()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            val latestLat by rememberUpdatedState(focusLat)
            val latestLon by rememberUpdatedState(focusLon)
            val latestZoom by rememberUpdatedState(zoom)

            AndroidView(
                factory = { mapView },
                modifier = Modifier
                    .fillMaxSize()
                    .liquidGlassBlur(blurRadius),
                update = { mv ->
                    mv.getMapAsync { map ->
                        map.uiSettings.apply {
                            setAllGesturesEnabled(false)
                            isCompassEnabled = false
                            isLogoEnabled = false
                            isAttributionEnabled = false
                        }
                        val targetPair = latestLat to latestLon
                        if (appliedTarget != targetPair) {
                            appliedTarget = targetPair
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(latestLat, latestLon))
                                .zoom(latestZoom)
                                .build()
                        }
                        if (appliedStyle != styleJson) {
                            appliedStyle = styleJson
                            map.setStyle(Style.Builder().fromJson(styleJson))
                        }
                    }
                }
            )

            // Мягкая дымчато-изумрудная или морозная вуаль поверх карты:
            // на API < 31 чуть плотнее для компенсации отсутствия RenderEffect, сохраняя идеальный контраст
            val scrimBrush = remember(palette) {
                val boost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 1f else 1.18f
                Brush.verticalGradient(
                    colors = listOf(
                        palette.mapScrimTop.copy(alpha = (palette.mapScrimTop.alpha * boost).coerceAtMost(0.92f)),
                        palette.mapScrimBottom.copy(alpha = (palette.mapScrimBottom.alpha * boost).coerceAtMost(0.86f)),
                        palette.mapScrimTop.copy(alpha = (palette.mapScrimTop.alpha * boost).coerceAtMost(0.92f))
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimBrush)
            )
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

/**
 * Плавающая стеклянная капсула нижней навигации (`Android 17 Liquid Glass`)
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
    val capsuleShape = RoundedCornerShape(30.dp)
    val dropletShape = RoundedCornerShape(24.dp)

    val capsuleBorderBrush = remember(palette) {
        Brush.linearGradient(
            colors = listOf(
                palette.specularTop,
                palette.specularMid,
                palette.specularBottom
            )
        )
    }
    val capsuleSheenBrush = remember(palette) {
        Brush.verticalGradient(
            colors = listOf(
                palette.sheenTop,
                Color.Transparent,
                palette.sheenBottom
            )
        )
    }
    val dropletBrush = remember(palette) {
        Brush.verticalGradient(
            colors = listOf(
                palette.glassNavDropletHighlight,
                palette.glassNavDroplet
            )
        )
    }
    val shadowTint = if (palette.isDark) Color(0xCC010806) else Color(0x450B3B28)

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
                .height(66.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = capsuleShape,
                    ambientColor = shadowTint,
                    spotColor = shadowTint,
                    clip = false
                )
                .clip(capsuleShape)
                .background(palette.glassNavCapsule, capsuleShape)
                .drawWithContent {
                    drawRect(brush = capsuleSheenBrush)
                    drawContent()
                }
                .border(BorderStroke(1.dp, capsuleBorderBrush), capsuleShape)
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

                // «Капля» подсветки активной вкладки, перетекающая с spring-физикой
                Box(
                    modifier = Modifier
                        .offset(x = dropletOffset)
                        .width(itemWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp, vertical = 1.dp)
                        .clip(dropletShape)
                        .background(dropletBrush, dropletShape)
                        .border(
                            BorderStroke(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        palette.specularTop,
                                        palette.glassNavDropletBorder
                                    )
                                )
                            ),
                            dropletShape
                        )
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
