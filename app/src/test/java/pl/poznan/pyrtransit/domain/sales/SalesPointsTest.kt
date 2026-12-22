package pl.poznan.pyrtransit.domain.sales

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.SalesPointType
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.ui.localization.salesPointCompactTicketLine
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.nio.file.Files
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

class SalesPointsTest {

    @Test
    fun parseSalesNetworkJson_filtersInactiveOffInfoAndInvalidCoords() {
        val raw = """
            {
              "Siec sprzedazy": { "Ilosc punktow": 5 },
              "data": [
                {
                  "id": 6873,
                  "title": "Poznań, ul. 28 Czerwca 1956r. 132",
                  "point_data": {
                    "point_latlon": "  52.39050 ,  16.91904 ",
                    "point_workdays": "07:00-17:00",
                    "point_saturday": "07:00-13:00",
                    "point_sunday": "nieczynne",
                    "point_type": { "value": "ps", "label": "Punkt sprzedaży" },
                    "point_payment": "gotówka,karta płatnicza",
                    "point_ticket": "bilety jednorazowe, karty na okaziciela",
                    "point_off_info": "",
                    "point_active": true
                  }
                },
                {
                  "id": 2546,
                  "title": "Poznań, Rondo Kaponiera",
                  "point_data": {
                    "point_latlon": "52.40765, 16.91230",
                    "point_workdays": "24h",
                    "point_saturday": "24h",
                    "point_sunday": "24h",
                    "point_type": { "value": "b", "label": "Biletomat" },
                    "point_payment": [" karta płatnicza"],
                    "point_ticket": ["bilety okresowe, bilety jednorazowe"],
                    "point_off_info": "",
                    "point_active": true
                  }
                },
                {
                  "id": 9001,
                  "title": "Inactive point",
                  "point_data": {
                    "point_latlon": "52.40000, 16.92000",
                    "point_type": { "value": "b", "label": "Biletomat" },
                    "point_off_info": "",
                    "point_active": false
                  }
                },
                {
                  "id": 9002,
                  "title": "Temporarily disabled point",
                  "point_data": {
                    "point_latlon": "52.40100, 16.92100",
                    "point_type": { "value": "pok", "label": "Punkt Obsługi Klienta" },
                    "point_off_info": "Awaria do odwołania",
                    "point_active": true
                  }
                },
                {
                  "id": 9003,
                  "title": "Broken coords point",
                  "point_data": {
                    "point_latlon": "52.372135.16.950145",
                    "point_type": { "value": "ps", "label": "Punkt sprzedaży" },
                    "point_off_info": "",
                    "point_active": true
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = SalesPointsRepository.parseSalesNetworkJson(raw)
        assertEquals(2, parsed.size)

        val ps = parsed.first { it.id == 6873 }
        assertEquals("Poznań, ul. 28 Czerwca 1956r. 132", ps.title)
        assertEquals(52.39050, ps.lat, 1e-6)
        assertEquals(16.91904, ps.lon, 1e-6)
        assertEquals(SalesPointType.PS, ps.type)
        assertEquals("07:00-17:00", ps.workdays)
        assertEquals("gotówka, karta płatnicza", ps.payment)
        assertTrue(ps.isActive)

        val bil = parsed.first { it.id == 2546 }
        assertEquals(SalesPointType.B, bil.type)
        assertEquals("karta płatnicza", bil.payment)
    }

    @Test
    fun extractAndParsePointsDataFromHtml_parsesFallbackScript() {
        val html = """
            <html><body><script>
            var pointsData = [
              {"id":101,"title":"Poznań, Dworzec Główny","workdays":"24h","saturday":"24h","sunday":"24h","type":"Biletomat","payment":"gotówka,karta płatnicza","tickets":"bilety jednorazowe","latlang":"52.4018, 16.9122","active":true,"off_info":""},
              {"id":102,"title":"Poznań, Zamknięty","workdays":"24h","saturday":"24h","sunday":"24h","type":"Biletomat","payment":"gotówka","tickets":"","latlang":"52.4019, 16.9123","active":false,"off_info":""}
            ];
            </script></body></html>
        """.trimIndent()

        val parsed = SalesPointsRepository.extractAndParsePointsDataFromHtml(html)
        assertEquals(1, parsed.size)
        assertEquals(101, parsed[0].id)
        assertEquals(SalesPointType.B, parsed[0].type)
    }

    @Test
    fun atomicCachePersistenceAndSevenDayStalenessCheck() {
        val tempDir = Files.createTempDirectory("sales_points_test").toFile()
        try {
            val client = OkHttpClient()
            val repo = SalesPointsRepository(tempDir, client)
            assertTrue(repo.isCacheStale(nowEpochMs = 1_000_000L))

            val sample = listOf(
                samplePoint(id = 1, type = SalesPointType.B, lat = 52.4082, lon = 16.9125)
            )
            val savedAt = 10_000_000L
            repo.persistAtomically(sample, savedAt)

            val repo2 = SalesPointsRepository(tempDir, client)
            assertEquals(1, repo2.salesPoints.value.size)
            assertEquals(savedAt, repo2.getLastUpdatedEpochMs())
            assertFalse(repo2.isCacheStale(nowEpochMs = savedAt + 6L * 24 * 60 * 60 * 1000))
            assertTrue(repo2.isCacheStale(nowEpochMs = savedAt + SalesPointsRepository.SYNC_INTERVAL_MS))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun openingHoursParser_handlesStandardDotWeekdayAndSundayFormats() {
        // 24h variants
        assertEquals(
            SalesPointOpenStatus.Open24h,
            SalesPointFinder.evaluateDaySchedule("24h", DayOfWeek.MONDAY, LocalTime.of(3, 15))
        )
        assertEquals(
            SalesPointOpenStatus.Open24h,
            SalesPointFinder.evaluateDaySchedule("24 H", DayOfWeek.SUNDAY, LocalTime.of(23, 50))
        )
        assertEquals(
            SalesPointOpenStatus.Closed,
            SalesPointFinder.evaluateDaySchedule("nieczynne", DayOfWeek.SUNDAY, LocalTime.of(12, 0))
        )

        // Colon and dot formats
        assertEquals(
            SalesPointOpenStatus.OpenUntil("17:00"),
            SalesPointFinder.evaluateDaySchedule("07:00-17:00", DayOfWeek.TUESDAY, LocalTime.of(16, 59))
        )
        assertEquals(
            SalesPointOpenStatus.Closed,
            SalesPointFinder.evaluateDaySchedule("07:00-17:00", DayOfWeek.TUESDAY, LocalTime.of(17, 0))
        )
        assertEquals(
            SalesPointOpenStatus.OpenUntil("23:00"),
            SalesPointFinder.evaluateDaySchedule("06.00-23.00", DayOfWeek.SATURDAY, LocalTime.of(21, 30))
        )

        // Weekday-specific schedule
        val weekdayRule = "pon.10:00-20:00; wt.-pt. 09:00-19:00"
        assertEquals(
            SalesPointOpenStatus.Closed,
            SalesPointFinder.evaluateDaySchedule(weekdayRule, DayOfWeek.MONDAY, LocalTime.of(9, 30))
        )
        assertEquals(
            SalesPointOpenStatus.OpenUntil("20:00"),
            SalesPointFinder.evaluateDaySchedule(weekdayRule, DayOfWeek.MONDAY, LocalTime.of(19, 30))
        )
        assertEquals(
            SalesPointOpenStatus.OpenUntil("19:00"),
            SalesPointFinder.evaluateDaySchedule(weekdayRule, DayOfWeek.WEDNESDAY, LocalTime.of(9, 30))
        )

        // Trading vs non-trading Sundays
        assertEquals(
            SalesPointOpenStatus.OpenUntil("21:00"),
            SalesPointFinder.evaluateDaySchedule(
                "06:00-23:00 handlowe, 09:00-21:00 nie handlowe",
                DayOfWeek.SUNDAY,
                LocalTime.of(15, 0)
            )
        )
        assertEquals(
            SalesPointOpenStatus.Closed,
            SalesPointFinder.evaluateDaySchedule(
                "09:00-21:00 handlowe",
                DayOfWeek.SUNDAY,
                LocalTime.of(15, 0)
            )
        )
    }

    @Test
    fun findNearest_prioritizesBiletomat24hThenPokBokThenOpenPsWithinRadius() {
        val originLat = 52.4080
        val originLon = 16.9120
        val midday = LocalDateTime.of(2026, 12, 11, 12, 0) // Friday 12:00
        val midnight = LocalDateTime.of(2026, 12, 11, 23, 30) // Friday 23:30

        // ~30 m away: PS open 07:00-17:00
        val nearPs = samplePoint(
            id = 1,
            type = SalesPointType.PS,
            lat = 52.40825,
            lon = 16.9120,
            workdays = "07:00-17:00",
            saturday = "nieczynne",
            sunday = "nieczynne"
        )
        // ~90 m away: POK open 07:00-20:00
        val midPok = samplePoint(
            id = 2,
            type = SalesPointType.POK,
            lat = 52.4088,
            lon = 16.9120,
            workdays = "07:00-20:00",
            saturday = "nieczynne",
            sunday = "nieczynne"
        )
        // ~180 m away: 24h Biletomat
        val farBiletomat = samplePoint(
            id = 3,
            type = SalesPointType.B,
            lat = 52.4096,
            lon = 16.9120,
            workdays = "24h",
            saturday = "24h",
            sunday = "24h"
        )
        // ~500 m away (outside 350 m radius)
        val tooFarBiletomat = samplePoint(
            id = 4,
            type = SalesPointType.B,
            lat = 52.4126,
            lon = 16.9120,
            workdays = "24h",
            saturday = "24h",
            sunday = "24h"
        )

        // All three present -> 24h Biletomat wins over closer POK and PS
        val winAll = SalesPointFinder.findNearest(listOf(nearPs, midPok, farBiletomat), originLat, originLon, midday)
        assertNotNull(winAll)
        assertEquals(3, winAll!!.point.id)
        assertEquals(SalesPointOpenStatus.Open24h, winAll.openStatus)

        // Without Biletomat at midday -> POK wins over closer PS
        val winPok = SalesPointFinder.findNearest(listOf(nearPs, midPok), originLat, originLon, midday)
        assertNotNull(winPok)
        assertEquals(2, winPok!!.point.id)

        // Only PS at midday -> PS returned
        val winPs = SalesPointFinder.findNearest(listOf(nearPs), originLat, originLon, midday)
        assertNotNull(winPs)
        assertEquals(1, winPs!!.point.id)

        // Only PS & POK at midnight -> both closed -> null
        val closedAtNight = SalesPointFinder.findNearest(listOf(nearPs, midPok), originLat, originLon, midnight)
        assertNull(closedAtNight)

        // Outside 350 m -> null
        val outOfRange = SalesPointFinder.findNearest(listOf(tooFarBiletomat), originLat, originLon, midday)
        assertNull(outOfRange)
    }

    @Test
    fun findBestForJourney_checksBoarding300mThenTransfer200m() {
        val boardLat = 52.4000
        val boardLon = 16.9000
        val transferLat = 52.4100
        val transferLon = 16.9200
        val destLat = 52.4200
        val destLon = 16.9400

        val journey = buildTwoLegJourney(boardLat, boardLon, transferLat, transferLon, destLat, destLon)
        val today = LocalDate.of(2026, 12, 11) // Friday
        val now = LocalTime.of(12, 0)

        // Case 1: Biletomat ~100 m from boarding stop -> boarding hint
        val boardBiletomat = samplePoint(id = 10, type = SalesPointType.B, lat = 52.4009, lon = 16.9000)
        val transferBiletomat = samplePoint(id = 20, type = SalesPointType.B, lat = 52.4105, lon = 16.9200)

        val hint1 = SalesPointFinder.findBestForJourney(listOf(boardBiletomat, transferBiletomat), journey, today, now)
        assertNotNull(hint1)
        assertEquals(10, hint1!!.point.id)
        assertFalse(hint1.isTransferStop)

        // Case 2: No point near boarding, Biletomat ~55 m from transfer -> transfer hint
        val hint2 = SalesPointFinder.findBestForJourney(listOf(transferBiletomat), journey, today, now)
        assertNotNull(hint2)
        assertEquals(20, hint2!!.point.id)
        assertTrue(hint2.isTransferStop)

        // Case 3: Point is 260 m from transfer (> 200 m transfer limit) -> null
        val tooFarTransfer = samplePoint(id = 30, type = SalesPointType.B, lat = 52.4124, lon = 16.9200)
        val hint3 = SalesPointFinder.findBestForJourney(listOf(tooFarTransfer), journey, today, now)
        assertNull(hint3)

        // Stop-level map for timeline badges
        val byStop = SalesPointFinder.findByStopsForJourney(
            points = listOf(boardBiletomat, transferBiletomat),
            journey = journey,
            todayDate = today,
            nowTime = now
        )
        assertEquals(2, byStop.size)
        assertEquals(10, byStop["s1"]?.point?.id)
        assertEquals(20, byStop["s2"]?.point?.id)
        assertNull(byStop["s3"])
    }

    @Test
    fun compactTicketLineFormatting_matchesExpectedPolishAndRussianCopy() {
        val bilHint = JourneySalesPointHint(
            point = samplePoint(
                id = 1,
                type = SalesPointType.B,
                lat = 52.4082,
                lon = 16.9125,
                payment = "gotówka, karta płatnicza"
            ),
            distanceMeters = 85,
            openStatus = SalesPointOpenStatus.Open24h,
            stopLat = 52.4080,
            stopLon = 16.9125,
            stopName = "Rondo Kaponiera",
            isTransferStop = false
        )
        val pl = stringsFor(AppLanguage.PL, Locale.forLanguageTag("pl"))
        val ru = stringsFor(AppLanguage.RU, Locale.forLanguageTag("ru"))
        assertEquals("Biletomat przy przystanku (85 m) • karta, gotówka", pl.salesPointCompactTicketLine(bilHint))
        assertEquals("Билетомат у остановки (85 м) • карта, наличные", ru.salesPointCompactTicketLine(bilHint))

        val psHint = JourneySalesPointHint(
            point = samplePoint(
                id = 2,
                type = SalesPointType.PS,
                lat = 52.4082,
                lon = 16.9125,
                workdays = "07:00-17:00",
                payment = "gotówka"
            ),
            distanceMeters = 140,
            openStatus = SalesPointOpenStatus.OpenUntil("17:00"),
            stopLat = 52.4080,
            stopLon = 16.9125,
            stopName = "Most Teatralny",
            isTransferStop = false
        )
        assertEquals("Punkt sprzedaży (140 m • do 17:00)", pl.salesPointCompactTicketLine(psHint))
        assertEquals("Пункт продаж (140 м • до 17:00)", ru.salesPointCompactTicketLine(psHint))
    }

    private fun samplePoint(
        id: Int,
        type: SalesPointType,
        lat: Double,
        lon: Double,
        workdays: String = "24h",
        saturday: String = "24h",
        sunday: String = "24h",
        payment: String = "gotówka, karta płatnicza"
    ): SalesPoint = SalesPoint(
        id = id,
        title = "Poznań, test #$id",
        lat = lat,
        lon = lon,
        type = type,
        workdays = workdays,
        saturday = saturday,
        sunday = sunday,
        payment = payment,
        tickets = "bilety jednorazowe",
        offInfo = "",
        isActive = true
    )

    private fun buildTwoLegJourney(
        boardLat: Double,
        boardLon: Double,
        transferLat: Double,
        transferLon: Double,
        destLat: Double,
        destLon: Double
    ): TransitJourney {
        val t1Start = 12 * 3600 + 10 * 60
        val t1End = 12 * 3600 + 20 * 60
        val t2Start = 12 * 3600 + 25 * 60
        val t2End = 12 * 3600 + 35 * 60

        val leg1 = JourneyLeg.TransitLeg(
            tripId = "t1",
            routeShortName = "12",
            routeType = 0,
            routeColorHex = null,
            headsign = "Staroleka",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(
                LegStop("s1", "Start", "01", "A", boardLat, boardLon, t1Start, t1Start),
                LegStop("s2", "Transfer", "02", "A", transferLat, transferLon, t1End, t1End)
            ),
            startTimeSec = t1Start,
            endTimeSec = t1End
        )
        val leg2 = JourneyLeg.TransitLeg(
            tripId = "t2",
            routeShortName = "15",
            routeType = 0,
            routeColorHex = null,
            headsign = "Junikowo",
            shapeId = "",
            delaySeconds = 0,
            stops = listOf(
                LegStop("s2", "Transfer", "02", "A", transferLat, transferLon, t2Start, t2Start),
                LegStop("s3", "Dest", "03", "A", destLat, destLon, t2End, t2End)
            ),
            startTimeSec = t2Start,
            endTimeSec = t2End
        )
        val ticket: TicketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(leg1, leg2))
        return TransitJourney(
            id = "test_j",
            legs = listOf(leg1, leg2),
            departureTimeSec = t1Start,
            arrivalTimeSec = t2End,
            transferCount = 1,
            ticketRecommendation = ticket,
            catchability = null
        )
    }
}
