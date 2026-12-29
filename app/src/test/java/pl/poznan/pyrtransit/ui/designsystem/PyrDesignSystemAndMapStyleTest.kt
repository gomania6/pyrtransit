package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.components.blurWallpaper
import pl.poznan.pyrtransit.ui.map.PyrMapMarkerHelper
import pl.poznan.pyrtransit.ui.theme.liquidGlassPaletteFor

class PyrDesignSystemAndMapStyleTest {

    @Test
    fun glassBlur_preservesUniformColorEvenOnSmallPreviews() {
        val color = 0xFF1123C0.toInt()
        for (width in listOf(1, 2, 14)) {
            val pixels = IntArray(width * 3) { color }
            blurWallpaper(pixels, width, 3)
            assertTrue(pixels.all { it == color })
        }
    }

    @Test
    fun glassBlur_softensDiagonalEdgeWithoutWrappingRows() {
        val width = 41
        val pixels = IntArray(width * 23) { i ->
            if (i % width + i / width >= 31) 0xFF0000FF.toInt() else 0xFF000000.toInt()
        }
        blurWallpaper(pixels, width, 23)
        val center = 11 * width + 20
        assertTrue((pixels[center] and 255) in 100..160)
        assertEquals(pixels[center + 1], pixels[center + width])
        assertEquals(0xFF000000.toInt(), pixels[11 * width])
        assertEquals(0xFF0000FF.toInt(), pixels[12 * width - 1])
        assertTrue(pixels.all { (it ushr 8) == 0xFF0000 })
    }

    @Test
    fun liquidGlass_backdropFollowsThemeAndPreservesTextContrast() {
        for (dark in listOf(true, false)) {
            val glass = liquidGlassPaletteFor(dark)
            val tokens = pyrTokensFor(dark, AppVisualStyle.LIQUID_GLASS)
            assertEquals(tokens.surfaceBase, glass.backdropBase)
            assertTrue(glass.glassSurface.alpha in 0.25f..0.65f)
            assertTrue(glass.glassSurfaceElevated.alpha > glass.glassSurface.alpha)
            val text = tokens.textPrimary.luminance()
            for (stop in listOf(glass.backdropHighlight, glass.backdropBase, glass.backdropShade)) {
                val bg = stop.luminance()
                val contrast = (maxOf(bg, text) + 0.05f) / (minOf(bg, text) + 0.05f)
                assertTrue(contrast >= 4.5f)
            }
        }
    }

    @Test
    fun pyrTokens_providesCompletePaletteForAllThemesAndModes() {
        for (style in AppVisualStyle.entries) {
            for (dark in listOf(true, false)) {
                val tokens = pyrTokensFor(darkTheme = dark, visualStyle = style)
                assertEquals(dark, tokens.isDark)

                // Поверхности должны различаться по глубине (база != карточка) и иметь видимую обводку
                assertNotEquals("surfaceBase vs surfaceCard for $style/$dark", tokens.surfaceBase, tokens.surfaceCard)
                assertTrue("borderSubtle alpha for $style/$dark", tokens.borderSubtle.alpha > 0.9f)

                // Семантические акценты строго разделены
                assertNotEquals("accentPrimary vs semanticWarning", tokens.accentPrimary, tokens.semanticWarning)
                assertNotEquals("accentPrimary vs semanticDanger", tokens.accentPrimary, tokens.semanticDanger)
                assertNotEquals("semanticWarning vs semanticDanger", tokens.semanticWarning, tokens.semanticDanger)
                assertEquals("liveActive matches primary accent", tokens.accentPrimary, tokens.liveActive)

                // Статическая геометрия маршрута всегда строго белая с тёмным контрастным контуром
                assertEquals(PyrMarkerNeutralWhiteColor, tokens.markerNeutralWhite)
                assertEquals(PyrMarkerNeutralStrokeColor, tokens.markerNeutralStroke)
            }
        }
    }

    @Test
    fun mapMarkerHelper_usesStrictWhiteAndDarkContrastOutlineForStartMetaAndStops() {
        assertEquals("#FFFFFF", PyrMapMarkerHelper.PIN_FILL_HEX)
        assertEquals("#0D1512", PyrMapMarkerHelper.PIN_STROKE_HEX)
        assertEquals("#FFFFFF", PyrMapMarkerHelper.STOP_FILL_HEX)
        assertEquals("#0D1512", PyrMapMarkerHelper.STOP_STROKE_HEX)
        assertEquals("#FFFFFF", PyrMarkerHex.NEUTRAL_WHITE)
        assertEquals("#0D1512", PyrMarkerHex.NEUTRAL_STROKE)
    }

    @Test
    fun designSystemRadiiAndSpacing_matchSpecification() {
        assertEquals(12.dp, PyrRadius.Input)
        assertEquals(12.dp, PyrRadius.Button)
        assertEquals(16.dp, PyrRadius.Card)
        assertEquals(24.dp, PyrRadius.BottomSheet)
        assertEquals(1.dp, PyrSpacing.BorderWidth)
        assertEquals(16.dp, PyrSpacing.CardPadding)
    }

    @Test
    fun liquidGlassTokens_keepCoolNeutralsAndTealAccents() {
        val dark = pyrTokensFor(darkTheme = true, visualStyle = AppVisualStyle.LIQUID_GLASS)
        val light = pyrTokensFor(darkTheme = false, visualStyle = AppVisualStyle.LIQUID_GLASS)

        // Тёмная тема: графитовый фон (B > G > R), яркий белый текст, бирюзовый и янтарный акценты
        assertTrue("dark liquid glass backdrop should be cool graphite", dark.surfaceBase.blue > dark.surfaceBase.green)
        assertTrue("dark liquid glass primary text should be bright", dark.textPrimary.red > 0.9f && dark.textPrimary.blue > 0.95f)
        assertTrue("dark accent should be luminous aqua-mint", dark.accentPrimary.green > dark.accentPrimary.red && dark.accentPrimary.blue < 0.92f)
        assertTrue("dark warning accent should be warm amber", dark.semanticWarning.red > dark.semanticWarning.blue)

        // Светлая тема: жемчужно-ледяной фон, тёмный контрастный текст и сбалансированный морской акцент
        assertTrue("light liquid glass backdrop should be cool pearl mist", light.surfaceBase.blue > light.surfaceBase.red)
        assertTrue("light liquid glass primary text should be dark slate", light.textPrimary.red < 0.15f && light.textPrimary.green < 0.15f)
        assertTrue("light accent should be deep seafoam-teal", light.accentPrimary.green > light.accentPrimary.red && light.accentPrimary.blue < 0.72f)
    }
}
