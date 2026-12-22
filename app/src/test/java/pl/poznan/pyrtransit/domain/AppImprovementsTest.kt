package pl.poznan.pyrtransit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.local.RecentTimetableLine
import pl.poznan.pyrtransit.data.location.ReverseGeocoder
import pl.poznan.pyrtransit.data.realtime.AlertTextSegment
import pl.poznan.pyrtransit.data.realtime.ZtmAlertsRepository
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.util.Locale

class AppImprovementsTest {

    @Test
    fun appLanguage_defaultsToSystemFirstAndResolvesSupportedOrFallback() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.entries.first())
        assertEquals(AppLanguage.SYSTEM, AppSettings().language)
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode("system"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode("unknown_lang"))

        assertEquals(AppLanguage.PL, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("pl-PL")))
        assertEquals(AppLanguage.RU, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("ru-RU")))
        assertEquals(AppLanguage.UK, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("uk-UA")))
        assertEquals(AppLanguage.EN, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("en-US")))
        assertEquals(AppLanguage.DE, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("de-DE")))

        // Неподдерживаемый системный язык откатывается на язык по умолчанию (PL)
        assertEquals(AppLanguage.DEFAULT_FALLBACK, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("fr-FR")))
        assertEquals(AppLanguage.DEFAULT_FALLBACK, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("es-ES")))

        // Ручной выбор жёстко фиксируется независимо от системной локали
        assertEquals(AppLanguage.EN, AppLanguage.EN.resolve(Locale.forLanguageTag("ru-RU")))
        assertEquals(AppLanguage.DE, AppLanguage.DE.resolve(Locale.forLanguageTag("pl-PL")))

        // Проверяем корректный выбор строк и отображение названия «Системный (по умолчанию)»
        val ruStrings = stringsFor(AppLanguage.SYSTEM, Locale.forLanguageTag("ru-RU"))
        assertEquals("Системный (по умолчанию)", ruStrings.languageName(AppLanguage.SYSTEM))
        assertEquals("Polski", ruStrings.languageName(AppLanguage.PL))

        val plFallback = stringsFor(AppLanguage.SYSTEM, Locale.forLanguageTag("ja-JP"))
        assertEquals("pl", plFallback.localeTag)
        assertEquals("Systemowy (domyślny)", plFallback.languageName(AppLanguage.SYSTEM))
    }

    @Test
    fun stopSnapping_prioritizesNearestStopWithin20Meters() {
        val baseLat = 52.408200
        val baseLon = 16.912500
        // ~11.1 м на север (0.0001° широты ≈ 11.12 м)
        val stopNear = StopGroup(
            displayName = "Rondo Kaponiera",
            primaryStopId = "RKAP01",
            stopIds = listOf("RKAP01"),
            zones = listOf("A"),
            platformCount = 4,
            latitude = baseLat + 0.00010,
            longitude = baseLon,
            lines = listOf("5", "14", "18"),
            hasTram = true,
            hasBus = true
        )
        // ~17.8 м на юг
        val stopBorder = StopGroup(
            displayName = "Bałtyk",
            primaryStopId = "BALT01",
            stopIds = listOf("BALT01"),
            zones = listOf("A"),
            platformCount = 2,
            latitude = baseLat - 0.00016,
            longitude = baseLon,
            lines = listOf("6", "13"),
            hasTram = true
        )
        // ~33 м на восток — вне радиуса 20 м
        val stopFar = StopGroup(
            displayName = "Most Teatralny",
            primaryStopId = "MT01",
            stopIds = listOf("MT01"),
            zones = listOf("A"),
            platformCount = 2,
            latitude = baseLat + 0.00030,
            longitude = baseLon,
            lines = listOf("8", "10"),
            hasTram = true
        )

        // Из двух остановок в пределах 20 м выбирается ближайшая
        val snapped = ReverseGeocoder.findNearestStopWithin(
            lat = baseLat,
            lon = baseLon,
            stops = listOf(stopFar, stopBorder, stopNear)
        )
        assertNotNull(snapped)
        assertEquals("Rondo Kaponiera", snapped!!.displayName)
        assertEquals(listOf("5", "14", "18"), snapped.lines)

        // Если ближайшая остановка дальше 20 м — примагничивания нет (сработает обратный геокодинг адреса)
        val none = ReverseGeocoder.findNearestStopWithin(
            lat = baseLat,
            lon = baseLon,
            stops = listOf(stopFar)
        )
        assertNull(none)
    }

    @Test
    fun ztmAlertLinkParser_extractsHtmlAnchorsAndPlainUrlsCleanly() {
        val rssXml = """
            <rss><channel>
              <item>
                <title>Zmiana trasy linii 5, 14 i 703</title>
                <description><![CDATA[
                  <p>Szczegóły dostępne na stronie <a href="/pl/komunikaty/objazd-5">ZTM Poznań</a>
                  oraz pod adresem https://www.ztm.poznan.pl/pl/rozklad-jazdy/.</p>
                ]]></description>
                <link>https://www.ztm.poznan.pl/pl/komunikaty/objazd-5</link>
                <pubDate>Sat, 28 Nov 2026</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()

        val alerts = ZtmAlertsRepository.parseRssKomunikaty(rssXml)
        assertEquals(1, alerts.size)
        val alert = alerts.first()
        assertEquals(listOf("5", "14", "703"), alert.affectedLines)

        val segments = ZtmAlertsRepository.parseAlertTextSegments(alert.description)
        val links = segments.filterIsInstance<AlertTextSegment.Link>()
        assertEquals(2, links.size)
        assertEquals("ZTM Poznań", links[0].label)
        assertEquals("https://www.ztm.poznan.pl/pl/komunikaty/objazd-5", links[0].url)
        assertEquals("https://www.ztm.poznan.pl/pl/rozklad-jazdy/", links[1].label)
        assertEquals("https://www.ztm.poznan.pl/pl/rozklad-jazdy/", links[1].url)

        // Экранированный HTML-тег и небезопасная ссылка
        val cleaned = ZtmAlertsRepository.cleanHtmlPreservingLinks(
            "Zobacz &lt;a href=&quot;https://ztm.poznan.pl/info&quot;&gt;komunikat&lt;/a&gt; i <a href=\"javascript:evil()\">tekst</a>"
        )
        val parsed = ZtmAlertsRepository.parseAlertTextSegments(cleaned)
        val parsedLinks = parsed.filterIsInstance<AlertTextSegment.Link>()
        assertEquals(1, parsedLinks.size)
        assertEquals("komunikat", parsedLinks[0].label)
        assertEquals("https://ztm.poznan.pl/info", parsedLinks[0].url)
        assertTrue(parsed.filterIsInstance<AlertTextSegment.Plain>().any { it.text.contains("tekst") })
    }

    @Test
    fun recentTimetableLines_deduplicatesAndCapsAtFourMostRecent() {
        var list = emptyList<RecentTimetableLine>()
        list = PreferencesRepository.updateRecentTimetableLines(list, "r_5", "5")
        list = PreferencesRepository.updateRecentTimetableLines(list, "r_14", "14")
        list = PreferencesRepository.updateRecentTimetableLines(list, "r_703", "703")
        list = PreferencesRepository.updateRecentTimetableLines(list, "r_201", "201")
        list = PreferencesRepository.updateRecentTimetableLines(list, "r_169", "169")

        // Лимит 4 последние линии (5 вытеснена)
        assertEquals(listOf("169", "201", "703", "14"), list.map { it.shortName })

        // Повторный просмотр уже присутствующей линии поднимает её на первую позицию без дубликатов
        list = PreferencesRepository.updateRecentTimetableLines(list, "r_703_new", "703")
        assertEquals(listOf("703", "169", "201", "14"), list.map { it.shortName })
    }
}
