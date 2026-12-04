package pl.poznan.pyrtransit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.localization.stringsFor
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleName
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleSectionTitle

class VisualStyleTest {

    @Test
    fun appSettings_defaultsToOriginalStyle() {
        val settings = AppSettings()
        assertEquals(AppVisualStyle.ORIGINAL, settings.visualStyle)
    }

    @Test
    fun appVisualStyle_hasThreeStylesAndParsesCaseInsensitivelyWithSafeDefault() {
        assertEquals(3, AppVisualStyle.entries.size)
        assertEquals(
            listOf(AppVisualStyle.ORIGINAL, AppVisualStyle.LIQUID_GLASS, AppVisualStyle.BIMBA_BUS),
            AppVisualStyle.entries
        )
        assertEquals(AppVisualStyle.ORIGINAL, AppVisualStyle.fromKey(null))
        assertEquals(AppVisualStyle.ORIGINAL, AppVisualStyle.fromKey(""))
        assertEquals(AppVisualStyle.ORIGINAL, AppVisualStyle.fromKey("unknown_theme"))
        assertEquals(AppVisualStyle.ORIGINAL, AppVisualStyle.fromKey("original"))
        assertEquals(AppVisualStyle.ORIGINAL, AppVisualStyle.fromKey("ORIGINAL"))
        assertEquals(AppVisualStyle.LIQUID_GLASS, AppVisualStyle.fromKey("liquid_glass"))
        assertEquals(AppVisualStyle.LIQUID_GLASS, AppVisualStyle.fromKey("LIQUID_GLASS"))
        assertEquals(AppVisualStyle.BIMBA_BUS, AppVisualStyle.fromKey("bimba_bus"))
        assertEquals(AppVisualStyle.BIMBA_BUS, AppVisualStyle.fromKey("BIMBA_BUS"))
        // Обратная совместимость со старым ключом DataStore
        assertEquals(AppVisualStyle.BIMBA_BUS, AppVisualStyle.fromKey("ztm_poznan"))
        assertEquals(AppVisualStyle.BIMBA_BUS, AppVisualStyle.fromKey("ZTM_POZNAN"))
    }

    @Test
    fun allSupportedLanguages_haveNonEmptyVisualStyleLocalizations() {
        val supported = listOf(
            AppLanguage.RU,
            AppLanguage.UK,
            AppLanguage.PL,
            AppLanguage.EN,
            AppLanguage.DE
        )
        for (lang in supported) {
            val s = stringsFor(lang)
            assertTrue("sectionTitle blank for $lang", s.visualStyleSectionTitle.isNotBlank())
            assertTrue("originalTitle blank for $lang", s.visualStyleOriginalTitle.isNotBlank())
            assertEquals("AMOLED", s.visualStyleOriginalBadge)
            assertTrue("originalDesc blank for $lang", s.visualStyleOriginalDesc.isNotBlank())
            assertTrue("liquidGlassTitle blank for $lang", s.visualStyleLiquidGlassTitle.isNotBlank())
            assertEquals("Android 17", s.visualStyleLiquidGlassBadge)
            assertTrue("liquidGlassDesc blank for $lang", s.visualStyleLiquidGlassDesc.isNotBlank())
            assertEquals("Bimba & Bus", s.visualStyleBimbaBusTitle)
            assertEquals("POZNAŃ", s.visualStyleBimbaBusBadge)
            assertTrue("bimbaBusDesc blank for $lang", s.visualStyleBimbaBusDesc.isNotBlank())
            assertFalse("bimbaBusDesc must not mention ZTM for $lang", s.visualStyleBimbaBusDesc.contains("ZTM", ignoreCase = true))
            assertFalse("bimbaBusDesc must not mention MPK for $lang", s.visualStyleBimbaBusDesc.contains("MPK", ignoreCase = true))
            assertTrue("visualStyleName(ORIGINAL) blank for $lang", s.visualStyleName(AppVisualStyle.ORIGINAL).isNotBlank())
            assertTrue("visualStyleName(LIQUID_GLASS) blank for $lang", s.visualStyleName(AppVisualStyle.LIQUID_GLASS).contains("Android 17"))
            assertTrue("visualStyleName(BIMBA_BUS) blank for $lang", s.visualStyleName(AppVisualStyle.BIMBA_BUS).contains("Bimba & Bus"))
            assertFalse("visualStyleName(BIMBA_BUS) must not mention ZTM for $lang", s.visualStyleName(AppVisualStyle.BIMBA_BUS).contains("ZTM", ignoreCase = true))
            assertFalse("visualStyleName(BIMBA_BUS) must not mention MPK for $lang", s.visualStyleName(AppVisualStyle.BIMBA_BUS).contains("MPK", ignoreCase = true))
        }

        // Проверяем ключевые локализованные названия
        assertEquals("Оригинальная", stringsFor(AppLanguage.RU).visualStyleOriginalTitle)
        assertEquals("Жидкое стекло", stringsFor(AppLanguage.RU).visualStyleLiquidGlassTitle)
        assertEquals("Рідке скло", stringsFor(AppLanguage.UK).visualStyleLiquidGlassTitle)
        assertEquals("Płynne szkło", stringsFor(AppLanguage.PL).visualStyleLiquidGlassTitle)
        assertEquals("Liquid Glass", stringsFor(AppLanguage.EN).visualStyleLiquidGlassTitle)
        assertEquals("Flüssigglas", stringsFor(AppLanguage.DE).visualStyleLiquidGlassTitle)
        assertEquals("Bimba & Bus", stringsFor(AppLanguage.PL).visualStyleBimbaBusTitle)
    }
}
