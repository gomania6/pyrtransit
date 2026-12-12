package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.map.PyrMapMarkerHelper

class PyrDesignSystemAndMapStyleTest {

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
}
