package pl.poznan.pyrtransit.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.ui.theme.LiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import kotlin.math.roundToInt

private val LocalWallpaper = staticCompositionLocalOf<GlassWallpaper?> { null }

@Composable
internal fun GlassScreen(
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    provideFrost: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    if (!preview && (!isLiquidGlassTheme || LocalWallpaper.current != null)) {
        Box(modifier.fillMaxSize(), content = content)
        return
    }
    val palette = LocalLiquidGlassPalette.current
    val resources = LocalContext.current.resources
    val logo = remember(resources) { BitmapFactory.decodeResource(resources, R.drawable.ic_pyrtransit_logo) }
    val density = LocalDensity.current.density
    val view = LocalView.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = constraints.maxWidth.coerceAtLeast(1)
        val height = constraints.maxHeight.coerceAtLeast(1)
        val wallpaper = remember(width, height, density, palette, logo, view) {
            GlassWallpaper(width, height, density, palette, logo, view)
        }
        Box(
            Modifier.matchParentSize()
                .onGloballyPositioned { wallpaper.origin.value = it.positionInRoot() }
                .drawBehind { wallpaper.draw(drawContext.canvas.nativeCanvas) }
        )
        CompositionLocalProvider(LocalWallpaper provides if (provideFrost) wallpaper else null) {
            content()
        }
    }
}

@Composable
internal fun Modifier.frostedWallpaper(): Modifier {
    val wallpaper = LocalWallpaper.current ?: return this
    // Диалог или выпадающее меню может унаследовать тему, но имеет собственное окно.
    if (wallpaper.view !== LocalView.current) return this
    val position = remember(wallpaper) { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position.value = it.positionInRoot() }
        .drawBehind {
            val offset = wallpaper.origin.value - position.value
            val canvas = drawContext.canvas.nativeCanvas
            canvas.save()
            // Небольшое увеличение внутри линзы смещает рисунок к краям стекла.
            canvas.scale(1.055f, 1.09f, size.width * 0.5f, size.height * 0.5f)
            canvas.translate(offset.x, offset.y)
            wallpaper.drawFrosted(canvas)
            canvas.restore()
        }
}

private class GlassWallpaper(
    width: Int,
    height: Int,
    density: Float,
    palette: LiquidGlassPalette,
    private val logo: Bitmap,
    val view: View
) {
    val origin = mutableStateOf(Offset.Zero)
    private val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
    private val dark = palette.isDark
    private val logoSize = minOf(width, height, (480f * density).roundToInt()) * 0.62f
    private val logoBounds = RectF(
        (width - logoSize) / 2, (height - logoSize) / 2,
        (width + logoSize) / 2, (height + logoSize) / 2
    )
    private val logoPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        alpha = if (dark) 38 else 48
        if (!dark) colorFilter = PorterDuffColorFilter(0xFF506076.toInt(), PorterDuff.Mode.MULTIPLY)
    }
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    private val background = Paint().apply {
        val base = palette.backdropBase.toArgb()
        val shade = palette.backdropShade.toArgb()
        val highlight = palette.backdropHighlight.toArgb()
        val blue = if (dark) 0xFF243F89.toInt() else 0xFFADBFEB.toInt()
        val cyan = if (dark) 0xFF468FC3.toInt() else 0xFFF5FAFF.toInt()
        val indigo = if (dark) 0xFF152657.toInt() else 0xFFCFDDF9.toInt()
        // Координата градиента пропорциональна x + y даже на вытянутых экранах.
        val end = (width + height) * 0.5f
        shader = LinearGradient(
            0f, 0f, end, end,
            intArrayOf(
                highlight, base, indigo, blue, cyan, shade,
                base, indigo, highlight, shade, base,
                indigo, blue, cyan, shade, base, indigo, blue, highlight, shade
            ),
            floatArrayOf(
                0f, .103f, .148f, .163f, .168f, .169f,
                .28f, .34f, .342f, .345f, .52f,
                .595f, .637f, .652f, .654f, .754f, .807f, .824f, .827f, 1f
            ),
            Shader.TileMode.CLAMP
        )
    }

    // Тонкие отражения идут вдоль основных полос и затухают около логотипа.
    private val threads = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (density * 0.65f).coerceAtLeast(1f)
        val light = if (dark) 0x528FCFFF else 0x98FFFFFF.toInt()
        shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(light, 0, 0, light),
            floatArrayOf(0f, 0.37f, 0.63f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    private val threadOffsets = floatArrayOf(.114f, .128f, .29f, .722f, .766f, .779f)

    // Одна уменьшенная копия на экран. При прокрутке меняется только смещение рисования.
    private val frosted = run {
        val step = maxOf(4f * density, maxOf(width, height) / 320f)
        val w = (width / step).roundToInt().coerceAtLeast(1)
        val h = (height / step).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(w.toFloat() / width, h.toFloat() / height)
        draw(canvas)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        blurWallpaper(pixels, w, h)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        bitmap
    }

    fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, background)
        for (fraction in threadOffsets) {
            val intercept = fraction * (bounds.width() + bounds.height())
            canvas.drawLine(0f, intercept, intercept, 0f, threads)
        }
        canvas.drawBitmap(logo, null, logoBounds, logoPaint)
    }

    fun drawFrosted(canvas: Canvas) {
        canvas.drawBitmap(frosted, null, bounds, filter)
    }
}

// Три прохода по обеим осям дают мягкий край. Фон непрозрачный, каналы можно усреднять отдельно.
internal fun blurWallpaper(pixels: IntArray, width: Int, height: Int) {
    val scratch = IntArray(pixels.size)
    fun pass(src: IntArray, dst: IntArray, length: Int, lines: Int, stride: Int, pitch: Int) {
        for (line in 0 until lines) {
            val start = line * pitch
            var r = 0
            var g = 0
            var b = 0
            for (i in -3 until length + 3) {
                val next = src[start + i.coerceIn(0, length - 1) * stride]
                r += (next shr 16) and 255
                g += (next shr 8) and 255
                b += next and 255
                if (i < 3) continue
                dst[start + (i - 3) * stride] = (255 shl 24) or
                    (((r + 3) / 7) shl 16) or (((g + 3) / 7) shl 8) or ((b + 3) / 7)
                val old = src[start + (i - 6).coerceAtLeast(0) * stride]
                r -= (old shr 16) and 255
                g -= (old shr 8) and 255
                b -= old and 255
            }
        }
    }
    repeat(3) {
        pass(pixels, scratch, width, height, 1, width)
        pass(scratch, pixels, height, width, width, 1)
    }
}
