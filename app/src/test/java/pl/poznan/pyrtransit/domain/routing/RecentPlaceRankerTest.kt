package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.RecentPlace
import pl.poznan.pyrtransit.data.local.RecentPlaceType

class RecentPlaceRankerTest {

    private val baseNowMs = 1_750_000_000_000L
    private val oneHourMs = 3_600_000L

    private fun sampleAddress(
        id: String,
        title: String,
        useCount: Int,
        hoursAgo: Long,
        morningCount: Int = 0,
        eveningCount: Int = 0
    ) = RecentPlace(
        id = id,
        type = RecentPlaceType.ADDRESS,
        title = title,
        subtitle = "Bogucin",
        latitude = 52.435,
        longitude = 17.022,
        lastUsedTimestamp = baseNowMs - hoursAgo * oneHourMs,
        useCount = useCount,
        morningCount = morningCount,
        eveningCount = eveningCount
    )

    private fun sampleStop(
        id: String,
        title: String,
        useCount: Int,
        hoursAgo: Long,
        morningCount: Int = 0,
        eveningCount: Int = 0
    ) = RecentPlace(
        id = id,
        type = RecentPlaceType.STOP,
        title = title,
        subtitle = "Poznań",
        latitude = 52.406,
        longitude = 16.925,
        stopId = id,
        zones = listOf("A"),
        platformCount = 2,
        lastUsedTimestamp = baseNowMs - hoursAgo * oneHourMs,
        useCount = useCount,
        morningCount = morningCount,
        eveningCount = eveningCount
    )

    @Test
    fun frecency_prioritizesFrequentAddressOverSingleRecentStop() {
        val frequentAddress = sampleAddress(
            id = "addr_boczna_4",
            title = "ul. Boczna 4",
            useCount = 10,
            hoursAgo = 18
        )
        val oneOffStop = sampleStop(
            id = "stop_rondo",
            title = "Rondo Kaponiera",
            useCount = 1,
            hoursAgo = 1
        )
        val staleEqualStop = sampleStop(
            id = "stop_old",
            title = "Górczyn PKM",
            useCount = 10,
            hoursAgo = 24 * 30 // 30 days ago
        )

        val ranked = RecentPlaceRanker.rankFrequentPlaces(
            places = listOf(oneOffStop, staleEqualStop, frequentAddress),
            nowMs = baseNowMs,
            hourOfDay = 13,
            limit = 5
        )

        assertEquals(listOf("addr_boczna_4", "stop_old", "stop_rondo"), ranked.map { it.id })
    }

    @Test
    fun frecency_boostsMorningVsEveningDestinationsByTimeOfDay() {
        val workOffice = sampleAddress(
            id = "addr_office",
            title = "ul. Matyi 2",
            useCount = 8,
            hoursAgo = 12,
            morningCount = 7,
            eveningCount = 1
        )
        val homeAddress = sampleAddress(
            id = "addr_home",
            title = "ul. Boczna 4",
            useCount = 8,
            hoursAgo = 12,
            morningCount = 1,
            eveningCount = 7
        )

        val morningRanked = RecentPlaceRanker.rankFrequentPlaces(
            places = listOf(homeAddress, workOffice),
            nowMs = baseNowMs,
            hourOfDay = 8,
            limit = 5
        )
        assertEquals("addr_office", morningRanked.first().id)

        val eveningRanked = RecentPlaceRanker.rankFrequentPlaces(
            places = listOf(workOffice, homeAddress),
            nowMs = baseNowMs,
            hourOfDay = 18,
            limit = 5
        )
        assertEquals("addr_home", eveningRanked.first().id)
    }

    @Test
    fun frecency_respectsLimitAndHandlesEmptyInput() {
        assertTrue(RecentPlaceRanker.rankFrequentPlaces(emptyList(), baseNowMs, 12, 5).isEmpty())

        val places = (1..8).map { i ->
            sampleStop(
                id = "stop_$i",
                title = "Stop $i",
                useCount = i,
                hoursAgo = 2
            )
        }
        val top5 = RecentPlaceRanker.rankFrequentPlaces(places, baseNowMs, 12, limit = 5)
        assertEquals(5, top5.size)
        assertEquals(listOf("stop_8", "stop_7", "stop_6", "stop_5", "stop_4"), top5.map { it.id })
    }

    @Test
    fun matchFrequentPlaces_requiresTwoCharsAndRanksFrequentMatchesFirst() {
        val rareBoczna = sampleAddress("addr_rare", "ul. Boczna 12", useCount = 1, hoursAgo = 48)
        val frequentBoczna = sampleAddress("addr_freq", "ul. Boczna 4", useCount = 9, hoursAgo = 6)
        val otherStop = sampleStop("stop_kaponiera", "Rondo Kaponiera", useCount = 12, hoursAgo = 1)
        val all = listOf(rareBoczna, otherStop, frequentBoczna)

        // < 2 символов -> пустой список
        assertTrue(RecentPlaceRanker.matchFrequentPlaces(all, "b", baseNowMs, 12).isEmpty())

        // >= 2 символов -> популярная ul. Boczna 4 выше редкой ul. Boczna 12
        val matched = RecentPlaceRanker.matchFrequentPlaces(all, "bo", baseNowMs, 12)
        assertEquals(listOf("addr_freq", "addr_rare"), matched.map { it.id })
    }

    @Test
    fun ztmAlertsParser_extractsAffectedLinesAndRssItems() {
        val rss = """
            <rss><channel>
              <item>
                <title>Zmiana trasy linii 14, 15 oraz 703 w rejonie Górczyna</title>
                <description><![CDATA[Z powodu prac torowych autobusy linii 703 i tramwaje linii 14 kursują objazdem.]]></description>
                <link>https://www.ztm.poznan.pl/pl/komunikaty/zmiana-trasy</link>
                <pubDate>Sat, 28 Nov 2026</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()
        val parsed = pl.poznan.pyrtransit.data.realtime.ZtmAlertsRepository.parseRssKomunikaty(rss)
        assertEquals(1, parsed.size)
        assertEquals(listOf("14", "15", "703"), parsed.first().affectedLines)
        assertEquals("#C084FC", pl.poznan.pyrtransit.ui.details.RouteLegColors.hexForLeg(3, isDarkTheme = true))
        assertEquals("#7E22CE", pl.poznan.pyrtransit.ui.details.RouteLegColors.hexForLeg(3, isDarkTheme = false))
    }
}
