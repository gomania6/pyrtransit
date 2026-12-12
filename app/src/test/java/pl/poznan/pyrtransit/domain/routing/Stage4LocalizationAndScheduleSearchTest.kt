package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.QuickDestination
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import pl.poznan.pyrtransit.data.local.SavedPlace
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.PlatformLineDirection
import pl.poznan.pyrtransit.domain.model.QuickDestinationLabelResolver
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import pl.poznan.pyrtransit.ui.localization.schedulesNoResults
import pl.poznan.pyrtransit.ui.localization.schedulesSearchPlaceholder
import pl.poznan.pyrtransit.ui.localization.schedulesSectionLines
import pl.poznan.pyrtransit.ui.localization.schedulesSectionStops
import pl.poznan.pyrtransit.ui.localization.stringsFor

/**
 * Этап 4:
 * 1. Нормализация польских диакритических знаков (`normalizePolishQuery`) без искажения оригинальных названий.
 * 2. Офлайн-поиск остановок и линий на вкладке расписаний (`Rozkłady`) с дедупликацией платформ
 *    с одинаковым `stop_name` и ограничением топ-15 релевантных результатов.
 * 3. Единая локализация стандартных плиток быстрого доступа (`PL / EN / RU / UK`) с сохранением
 *    пользовательских и переименованных названий без изменений.
 */
class Stage4LocalizationAndScheduleSearchTest {

    @Test
    fun normalizePolishQuery_replacesAllPolishDiacritics_withoutMutatingOriginalDisplayName() {
        assertEquals("lazarz", TextSearchUtils.normalizePolishQuery("Łazarz"))
        assertEquals("srodka", TextSearchUtils.normalizePolishQuery("Śródka"))
        assertEquals("glogowska", TextSearchUtils.normalizePolishQuery("Głogowska"))
        assertEquals("zegrze", TextSearchUtils.normalizePolishQuery("Żegrze"))
        assertEquals("acelnoszz", TextSearchUtils.normalizePolishQuery("  ĄĆĘŁŃÓŚŹŻ  "))
        assertEquals("rondo srodka", TextSearchUtils.normalizePolishQuery("  Rondo   Śródka "))
    }

    @Test
    fun offlineSchedulesStopSearch_matchesWithoutDiacritics_deduplicatesPlatforms_andLimitsTop15() {
        val platforms = buildList {
            // 5 платформ одного узла Głogowska/Hetmańska с разными направлениями/линиями
            add(platform("GH_1", "Głogowska/Hetmańska", "A", listOf("1", "5"), hasTram = true))
            add(platform("GH_2", "Głogowska/Hetmańska", "A", listOf("8", "14"), hasTram = true))
            add(platform("GH_3", "Głogowska/Hetmańska", "A", listOf("179"), hasBus = true))
            add(platform("GH_4", "Głogowska/Hetmańska", "A", listOf("1", "11"), hasTram = true))
            add(platform("GH_5", "Głogowska/Hetmańska", "A", listOf("213"), hasBus = true))

            // 4 платформы одного узла Rondo Śródka
            add(platform("SR_1", "Rondo Śródka", "A", listOf("6", "7"), hasTram = true))
            add(platform("SR_2", "Rondo Śródka", "A", listOf("17"), hasTram = true))
            add(platform("SR_3", "Rondo Śródka", "A", listOf("184"), hasBus = true))
            add(platform("SR_4", "Rondo Śródka", "A", listOf("183"), hasBus = true))

            add(platform("SR_W", "Śródka Dworzec", "A", listOf("173"), hasBus = true))
            add(platform("LZ_1", "Łazarz", "A", listOf("14"), hasTram = true))
            add(platform("ZG_1", "Żegrze I", "A", listOf("1"), hasTram = true))

            // 20 дополнительных остановок с общим словом "Poznań" для проверки лимита топ-15
            for (i in 1..20) {
                add(platform("PZ_$i", "Poznań Stacja $i", "A", listOf("KW"), hasRail = true))
            }
        }

        val deduped = TimetablesSearchEngine.deduplicateStops(platforms)

        // 5 платформ Głogowska/Hetmańska объединены ровно в 1 карточку узла
        val glogowskaHits = TimetablesSearchEngine.searchStops(deduped, "glogowska")
        assertEquals(1, glogowskaHits.size)
        assertEquals("Głogowska/Hetmańska", glogowskaHits.first().displayName)
        assertEquals(5, glogowskaHits.first().platformCount)
        assertTrue(glogowskaHits.first().hasTram && glogowskaHits.first().hasBus)
        assertEquals(listOf("1", "5", "8", "11", "14", "179", "213"), glogowskaHits.first().lines)

        // Запрос "srodka" находит оба узла с "Śródka", причём startsWith ("Śródka Dworzec") идёт раньше "Rondo Śródka"
        val srodkaHits = TimetablesSearchEngine.searchStops(deduped, "srodka")
        assertEquals(2, srodkaHits.size)
        assertEquals("Śródka Dworzec", srodkaHits[0].displayName)
        assertEquals("Rondo Śródka", srodkaHits[1].displayName)
        assertEquals(4, srodkaHits[1].platformCount)

        // Запросы "lazarz" и "zegrze" сохраняют оригинальные польские названия с диакритиками
        assertEquals("Łazarz", TimetablesSearchEngine.searchStops(deduped, "lazarz").first().displayName)
        assertEquals("Żegrze I", TimetablesSearchEngine.searchStops(deduped, "zegrze").first().displayName)

        // Лимит выдачи — строго топ-15
        val poznanHits = TimetablesSearchEngine.searchStops(deduped, "poznan")
        assertEquals(TimetablesSearchEngine.MAX_STOP_RESULTS, poznanHits.size)

        // Поиск линий: точное совпадение "1" всегда первым, далее префиксные "10", "11", "12"
        val routes = listOf(
            RouteEntity("r12", "ztm", "12", "Staroleka - Sobieskiego", 0, null, null),
            RouteEntity("r10", "ztm", "10", "Debiec - Blazeja", 0, null, null),
            RouteEntity("r1", "ztm", "1", "Junikowo - Franowo", 0, null, null),
            RouteEntity("r11", "ztm", "11", "Piatkowska - Unia", 0, null, null),
            RouteEntity("r21", "ztm", "21", "Line 21", 3, null, null)
        )
        val lineHits = TimetablesSearchEngine.searchLines(routes, "1")
        assertEquals(listOf("1", "10", "11", "12"), lineHits.map { it.shortName })
    }

    @Test
    fun quickAccessTilesLocalization_updatesStandardPresetsAcrossLocales_andPreservesCustomUserNames() {
        val standardHome = QuickDestination(
            slot = QuickDestinationSlot.HOME,
            title = "",
            stopId = "S1",
            stopName = "Rondo Rataje"
        )
        val standardWork = QuickDestination(
            slot = QuickDestinationSlot.WORK,
            title = "",
            stopId = "S2",
            stopName = "Most Teatralny"
        )
        val standardCenter = QuickDestination(
            slot = QuickDestinationSlot.CENTER,
            title = "",
            stopId = "S3",
            stopName = "Rondo Kaponiera",
            // Legacy сохранённая подпись из старой версии должна подхватывать текущий язык
            customLabel = "В центр"
        )
        val renamedWorkTile = QuickDestination(
            slot = QuickDestinationSlot.WORK,
            title = "",
            stopId = "S4",
            stopName = "Kampus Morasko",
            customLabel = "Uczelnia"
        )
        val customPlace1 = SavedPlace(title = "Бабушка", subtitle = "ul. Polna 5", latitude = 52.41, longitude = 16.90)
        val customPlace2 = SavedPlace(title = "Siłownia", subtitle = "ul. Głogowska 10", latitude = 52.40, longitude = 16.91)

        val expectedByLang = listOf(
            AppLanguage.PL to Triple("Dom", "Praca", "Centrum"),
            AppLanguage.EN to Triple("Home", "Work", "Center"),
            AppLanguage.RU to Triple("Дом", "Работа", "Центр"),
            AppLanguage.UK to Triple("Дім", "Робота", "Центр")
        )

        for ((lang, expected) in expectedByLang) {
            val s = stringsFor(lang)
            val (expHome, expWork, expCenter) = expected

            assertEquals(
                "HOME preset for ${lang.code}",
                expHome,
                QuickDestinationLabelResolver.resolveQuickTileTitle(standardHome, s.quickHome, s.quickWork, s.quickCenter)
            )
            assertEquals(
                "WORK preset for ${lang.code}",
                expWork,
                QuickDestinationLabelResolver.resolveQuickTileTitle(standardWork, s.quickHome, s.quickWork, s.quickCenter)
            )
            assertEquals(
                "CENTER preset (with legacy label) for ${lang.code}",
                expCenter,
                QuickDestinationLabelResolver.resolveQuickTileTitle(standardCenter, s.quickHome, s.quickWork, s.quickCenter)
            )
            assertEquals(
                "Manually renamed standard tile must NOT be overwritten in ${lang.code}",
                "Uczelnia",
                QuickDestinationLabelResolver.resolveQuickTileTitle(renamedWorkTile, s.quickHome, s.quickWork, s.quickCenter)
            )
            assertEquals(
                "Custom user place must preserve exact name in ${lang.code}",
                "Бабушка",
                QuickDestinationLabelResolver.resolveCustomPlaceTitle(customPlace1)
            )
            assertEquals(
                "Custom user place with Polish diacritics must preserve exact name in ${lang.code}",
                "Siłownia",
                QuickDestinationLabelResolver.resolveCustomPlaceTitle(customPlace2)
            )

            // Проверка непустоты новых локализованных строк раздела расписаний во всех 4 локалях
            assertTrue(s.schedulesSearchPlaceholder.isNotBlank())
            assertTrue(s.schedulesSectionLines.isNotBlank())
            assertTrue(s.schedulesSectionStops.isNotBlank())
            assertTrue(s.schedulesNoResults.isNotBlank())
        }
    }

    private fun platform(
        stopId: String,
        stopName: String,
        zoneId: String,
        lines: List<String>,
        hasTram: Boolean = false,
        hasBus: Boolean = false,
        hasRail: Boolean = false
    ): StopPlatformInfo = StopPlatformInfo(
        stopId = stopId,
        stopName = stopName,
        stopCode = stopId,
        platformCode = "1",
        zoneId = zoneId,
        latitude = 52.400,
        longitude = 16.920,
        hasTram = hasTram,
        hasBus = hasBus,
        hasRail = hasRail,
        bearingDegrees = null,
        boardingDirections = lines.map { line ->
            PlatformLineDirection(
                routeShortName = line,
                routeType = if (hasTram) 0 else if (hasRail) 2 else 3,
                headsign = "Meta",
                routeColorHex = null
            )
        },
        alightingDirections = emptyList()
    )
}
