package pl.poznan.pyrtransit.domain.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.realtime.StopTimeDelayEntry
import pl.poznan.pyrtransit.data.realtime.TripRealtimeUpdate
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import java.time.LocalDate
import java.time.ZonedDateTime

class TrafficAnalyzerTest {

    private fun sec(h: Int, m: Int): Int = h * 3600 + m * 60

    private fun busLeg(
        shortName: String = "703",
        isTram: Boolean = false,
        depH: Int = 7,
        depM: Int = 30,
        arrH: Int = 7,
        arrM: Int = 48,
        stops: List<Triple<String, String, String>> = listOf(
            Triple("KOMC01", "Komorniki/Centrum", "B"),
            Triple("GLOG01", "Głogowska/Wiadukt", "A"),
            Triple("GORC01", "Górczyn PKM", "A")
        )
    ): JourneyLeg.TransitLeg {
        val depSec = sec(depH, depM)
        val arrSec = sec(arrH, arrM)
        val stopPoints = stops.mapIndexed { idx, (id, name, zone) ->
            val t = depSec + ((arrSec - depSec) * idx) / (stops.size - 1).coerceAtLeast(1)
            LegStop(
                stopId = id,
                stopName = name,
                latitude = 52.35 + idx * 0.01,
                longitude = 16.84 + idx * 0.01,
                scheduledTimeSec = t,
                effectiveTimeSec = t,
                zoneId = zone,
                platformCode = "1"
            )
        }
        return JourneyLeg.TransitLeg(
            tripId = "T_${shortName}_1",
            routeShortName = shortName,
            routeType = if (isTram) 0 else 3,
            routeColorHex = "15803D",
            headsign = stops.last().second,
            shapeId = "",
            delaySeconds = 0,
            stops = stopPoints,
            startTimeSec = depSec,
            endTimeSec = arrSec
        )
    }

    @Test
    fun corridorAnalyzer_detectsLiveJamWhenMedianBusDelayIsAtLeast4Min() {
        val updates = listOf(
            TripRealtimeUpdate(
                tripId = "T_701",
                routeId = "701",
                tripDelaySeconds = 480,
                stopUpdates = listOf(StopTimeDelayEntry("KOMC01", 1, 480)) // +8 мин
            ),
            TripRealtimeUpdate(
                tripId = "T_702",
                routeId = "702",
                tripDelaySeconds = 600,
                stopUpdates = listOf(StopTimeDelayEntry("GLOG01", 5, 600)) // +10 мин
            ),
            TripRealtimeUpdate(
                tripId = "T_610",
                routeId = "610",
                tripDelaySeconds = 720,
                stopUpdates = listOf(StopTimeDelayEntry("GORC01", 8, 720)) // +12 мин
            )
        )
        val snapshot = CorridorTrafficAnalyzer.buildSnapshot(updates)
        val warning = CorridorTrafficAnalyzer.analyzeLeg(busLeg(), snapshot)

        assertNotNull("Медиана 10 мин должна фиксировать живую пробку", warning)
        assertEquals(TrafficWarningSource.LIVE_CORRIDOR, warning!!.source)
        assertEquals(3, warning.sampleBusCount)
        assertTrue("Ожидался диапазон около 8–12 мин, получено ${warning.minDelayMinutes}–${warning.maxDelayMinutes}",
            warning.minDelayMinutes in 7..9 && warning.maxDelayMinutes in 11..13)
    }

    @Test
    fun corridorAnalyzer_ignoresMinorDelaysAndTrams() {
        val minorUpdates = listOf(
            TripRealtimeUpdate(
                tripId = "T_701",
                routeId = "701",
                tripDelaySeconds = 180,
                stopUpdates = listOf(StopTimeDelayEntry("KOMC01", 1, 180)) // +3 мин (< 4 мин)
            )
        )
        val minorSnapshot = CorridorTrafficAnalyzer.buildSnapshot(minorUpdates)
        assertNull(CorridorTrafficAnalyzer.analyzeLeg(busLeg(), minorSnapshot))

        val heavyUpdates = listOf(
            TripRealtimeUpdate(
                tripId = "T_701",
                routeId = "701",
                tripDelaySeconds = 600,
                stopUpdates = listOf(StopTimeDelayEntry("GORC01", 1, 600))
            )
        )
        val heavySnapshot = CorridorTrafficAnalyzer.buildSnapshot(heavyUpdates)
        assertNull(
            "Трамваи не должны получать предупреждение о дорожной пробке",
            CorridorTrafficAnalyzer.analyzeLeg(busLeg(shortName = "14", isTram = true), heavySnapshot)
        )
    }

    @Test
    fun rushHourProfile_warnsWeekdayPeakBusesAndSkipsTramsWeekendsAndOffPeak() {
        val monday = LocalDate.of(2026, 11, 30)   // Понедельник
        val saturday = LocalDate.of(2026, 11, 28) // Суббота

        // Утренний час пик 07:30 на коридоре Komorniki -> Górczyn PKM
        val morningWarn = RushHourTrafficProfile.evaluateLeg(busLeg(depH = 7, depM = 30, arrH = 7, arrM = 48), monday, enabled = true)
        assertNotNull(morningWarn)
        assertEquals(TrafficWarningSource.RUSH_HOUR_PROFILE, morningWarn!!.source)
        assertEquals(8, morningWarn.minDelayMinutes)
        assertEquals(12, morningWarn.maxDelayMinutes)

        // Вечерний час пик 16:15 на ул. Przybyszewskiego
        val eveningBus = busLeg(
            shortName = "182",
            depH = 16,
            depM = 15,
            arrH = 16,
            arrM = 32,
            stops = listOf(
                Triple("PRZY01", "Przybyszewskiego", "A"),
                Triple("BUKO01", "Bukowska", "A")
            )
        )
        val eveningWarn = RushHourTrafficProfile.evaluateLeg(eveningBus, monday, enabled = true)
        assertNotNull(eveningWarn)

        // Выходной день -> null
        assertNull(RushHourTrafficProfile.evaluateLeg(busLeg(depH = 7, depM = 30, arrH = 7, arrM = 48), saturday, enabled = true))
        // Вне часа пик (12:00) -> null
        assertNull(RushHourTrafficProfile.evaluateLeg(busLeg(depH = 12, depM = 0, arrH = 12, arrM = 18), monday, enabled = true))
        // Трамвай в час пик -> null
        assertNull(RushHourTrafficProfile.evaluateLeg(busLeg(shortName = "14", isTram = true, depH = 7, depM = 30, arrH = 7, arrM = 48), monday, enabled = true))
        // Выключенный тумблер -> null
        assertNull(RushHourTrafficProfile.evaluateLeg(busLeg(depH = 7, depM = 30, arrH = 7, arrM = 48), monday, enabled = false))
    }

    @Test
    fun transferRisk_triggersOnlyWhenPreviousBusHasTrafficAndBufferUnder6Min() {
        val warning = TrafficDelayWarning(TrafficWarningSource.RUSH_HOUR_PROFILE, 8, 12)
        assertTrue(JourneyTrafficEvaluator.isHighRiskTrafficTransfer(warning, transferWaitMinutes = 4))
        assertTrue(JourneyTrafficEvaluator.isHighRiskTrafficTransfer(warning, transferWaitMinutes = 5))
        assertFalse(JourneyTrafficEvaluator.isHighRiskTrafficTransfer(warning, transferWaitMinutes = 6))
        assertFalse(JourneyTrafficEvaluator.isHighRiskTrafficTransfer(null, transferWaitMinutes = 3))
    }

    private fun buildJourney(
        leg: JourneyLeg.TransitLeg,
        dayOffset: Int = 0,
        departureDate: LocalDate
    ): TransitJourney {
        val shift = dayOffset * 86_400
        val shiftedLeg = if (shift == 0) {
            leg
        } else {
            leg.copy(
                startTimeSec = leg.startTimeSec + shift,
                endTimeSec = leg.endTimeSec + shift,
                stops = leg.stops.map {
                    it.copy(
                        scheduledTimeSec = it.scheduledTimeSec + shift,
                        effectiveTimeSec = it.effectiveTimeSec + shift
                    )
                }
            )
        }
        return TransitJourney(
            id = if (dayOffset > 0) "d${dayOffset}_j1" else "j1",
            legs = listOf(shiftedLeg),
            departureTimeSec = shiftedLeg.startTimeSec,
            arrivalTimeSec = shiftedLeg.endTimeSec,
            transferCount = 0,
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(shiftedLeg), isUlgowy = false),
            catchability = null,
            departureDate = departureDate
        )
    }

    @Test
    fun evaluateJourney_todayUsesOnlyLiveDelaysAndNeverStaticProfile() {
        val thursday = LocalDate.of(2026, 12, 3) // Четверг
        val leg = busLeg(shortName = "703", depH = 7, depM = 30, arrH = 7, arrM = 48)
        val journey = buildJourney(leg, dayOffset = 0, departureDate = thursday)

        val liveSnapshot = CorridorTrafficAnalyzer.buildSnapshot(
            listOf(
                TripRealtimeUpdate(
                    tripId = "T_701",
                    routeId = "701",
                    tripDelaySeconds = 540,
                    stopUpdates = listOf(StopTimeDelayEntry("KOMC01", 1, 540))
                )
            )
        )

        val liveWarn = JourneyTrafficEvaluator.evaluateJourney(
            journey = journey,
            todayDate = thursday,
            corridorSnapshot = liveSnapshot,
            rushHourEnabled = true
        )
        assertNotNull(liveWarn)
        assertEquals(TrafficWarningSource.LIVE_CORRIDOR, liveWarn!!.source)

        // Без живых задержек сегодня плашка пробок не должна гореть (никаких ложных статических предупреждений на сегодня)
        val noLiveWarn = JourneyTrafficEvaluator.evaluateJourney(
            journey = journey,
            todayDate = thursday,
            corridorSnapshot = CorridorTrafficSnapshot(),
            rushHourEnabled = true
        )
        assertNull(noLiveWarn)
    }

    @Test
    fun evaluateJourney_futureEarlyMorning0613_doesNotTriggerRushHourTraffic() {
        val saturdayToday = LocalDate.of(2026, 12, 19)
        val mondayFuture = LocalDate.of(2026, 12, 21)

        val bus704 = busLeg(
            shortName = "704",
            depH = 6,
            depM = 13,
            arrH = 6,
            arrM = 30,
            stops = listOf(
                Triple("KMAL01", "Komorniki/Malinowa", "B"),
                Triple("GORC01", "Górczyn PKM", "A")
            )
        )
        val bus182 = busLeg(
            shortName = "182",
            depH = 6,
            depM = 35,
            arrH = 7,
            arrM = 0,
            stops = listOf(
                Triple("GORC02", "Górczyn PKM", "A"),
                Triple("UP01", "Uniwersytet Przyrodniczy", "A")
            )
        )
        val earlyJourney = TransitJourney(
            id = "d2_early_704_182",
            legs = listOf(bus704, bus182),
            departureTimeSec = bus704.startTimeSec,
            arrivalTimeSec = bus182.endTimeSec,
            transferCount = 1,
            ticketRecommendation = ZtmTicketCalculator.calculateForLegs(listOf(bus704, bus182)),
            catchability = null,
            departureDate = mondayFuture
        )
        assertNull(
            "Ранний утренний рейс 06:13 -> 07:00 не должен помечаться пробками",
            JourneyTrafficEvaluator.evaluateJourney(
                journey = earlyJourney,
                todayDate = saturdayToday,
                corridorSnapshot = CorridorTrafficSnapshot(),
                rushHourEnabled = true
            )
        )
    }

    @Test
    fun evaluateJourney_tomorrowWeekdayRushHour_doesNotDoubleShiftDateAndIgnoresTodayLiveData() {
        val thursdayToday = LocalDate.of(2026, 12, 3) // Четверг
        val fridayTomorrow = LocalDate.of(2026, 12, 4) // Пятница (если бы был двойной сдвиг +1+1, стала бы Суббота!)

        val morningLeg = busLeg(shortName = "703", depH = 7, depM = 45, arrH = 8, arrM = 5)
        val tomorrowMorningJourney = buildJourney(morningLeg, dayOffset = 1, departureDate = fridayTomorrow)

        // Даже если сегодня в GTFS-RT огромная живая пробка, на завтра должен использоваться RushHourTrafficProfile
        val todayLiveSnapshot = CorridorTrafficAnalyzer.buildSnapshot(
            listOf(
                TripRealtimeUpdate(
                    tripId = "T_701",
                    routeId = "701",
                    tripDelaySeconds = 900,
                    stopUpdates = listOf(StopTimeDelayEntry("KOMC01", 1, 900))
                )
            )
        )

        val warn = JourneyTrafficEvaluator.evaluateJourney(
            journey = tomorrowMorningJourney,
            todayDate = thursdayToday,
            corridorSnapshot = todayLiveSnapshot,
            rushHourEnabled = true
        )
        assertNotNull("Пятница 07:45 (завтра от четверга) должна давать прогноз пробок", warn)
        assertEquals(TrafficWarningSource.RUSH_HOUR_PROFILE, warn!!.source)
        assertFalse(warn.isEveningRush)

        // Вечерний час пик на завтра (16:15) должен помечать isEveningRush = true
        val eveningLeg = busLeg(
            shortName = "182",
            depH = 16,
            depM = 15,
            arrH = 16,
            arrM = 32,
            stops = listOf(
                Triple("PRZY01", "Przybyszewskiego", "A"),
                Triple("BUKO01", "Bukowska", "A")
            )
        )
        val tomorrowEveningJourney = buildJourney(eveningLeg, dayOffset = 1, departureDate = fridayTomorrow)
        val eveningWarn = JourneyTrafficEvaluator.evaluateJourney(
            journey = tomorrowEveningJourney,
            todayDate = thursdayToday,
            corridorSnapshot = todayLiveSnapshot,
            rushHourEnabled = true
        )
        assertNotNull(eveningWarn)
        assertEquals(TrafficWarningSource.RUSH_HOUR_PROFILE, eveningWarn!!.source)
        assertTrue(eveningWarn.isEveningRush)
    }

    @Test
    fun evaluateJourney_tomorrowWeekend_neverTriggersRushHourEvenWithDayOffsetShift() {
        val saturdayToday = LocalDate.of(2026, 12, 5) // Суббота
        val sundayTomorrow = LocalDate.of(2026, 12, 6) // Воскресенье (при двойном сдвиге стала бы Понедельником!)

        val leg = busLeg(shortName = "703", depH = 8, depM = 0, arrH = 8, arrM = 20)
        val tomorrowSundayJourney = buildJourney(leg, dayOffset = 1, departureDate = sundayTomorrow)

        val warn = JourneyTrafficEvaluator.evaluateJourney(
            journey = tomorrowSundayJourney,
            todayDate = saturdayToday,
            corridorSnapshot = CorridorTrafficSnapshot(),
            rushHourEnabled = true
        )
        assertNull("Завтрашнее воскресенье не должно показывать плашку пробок", warn)
    }

    @Test
    fun evaluateJourney_nightTimeAndDelayedTrams_doNotTriggerTrafficWarning() {
        val monday = LocalDate.of(2026, 12, 7)

        // Ночной рейс в 01:30 и ночная линия 214
        val lateNightLeg = busLeg(shortName = "214", depH = 1, depM = 30, arrH = 1, arrM = 50)
        val lateNightJourney = buildJourney(lateNightLeg, dayOffset = 0, departureDate = monday)
        assertNull(
            JourneyTrafficEvaluator.evaluateJourney(
                journey = lateNightJourney,
                todayDate = monday,
                corridorSnapshot = CorridorTrafficSnapshot(),
                rushHourEnabled = true
            )
        )

        val midnightBus = busLeg(shortName = "703", depH = 23, depM = 40, arrH = 23, arrM = 58)
        val midnightJourney = buildJourney(midnightBus, dayOffset = 1, departureDate = monday.plusDays(1))
        assertNull(
            JourneyTrafficEvaluator.evaluateJourney(
                journey = midnightJourney,
                todayDate = monday,
                corridorSnapshot = CorridorTrafficSnapshot(),
                rushHourEnabled = true
            )
        )

        // Задержанный трамвай на выделенных путях не должен получать плашку дорожной пробки
        val delayedTram = busLeg(shortName = "14", isTram = true, depH = 7, depM = 45, arrH = 8, arrM = 0)
            .copy(delaySeconds = 420)
        val tramJourney = buildJourney(delayedTram, dayOffset = 0, departureDate = monday)
        assertNull(
            "Задержанный трамвай не должен помечаться дорожной пробкой",
            JourneyTrafficEvaluator.evaluateJourney(
                journey = tramJourney,
                todayDate = monday,
                corridorSnapshot = CorridorTrafficSnapshot(),
                rushHourEnabled = true,
                liveDelayLookup = { 420 }
            )
        )

        // Проверка корректной конвертации epochSec в локальную дату Europe/Warsaw (23:30 UTC -> следующий день 00:30 CET)
        val lateUtc = ZonedDateTime.parse("2026-12-03T23:30:00Z").toEpochSecond()
        assertEquals(LocalDate.of(2026, 12, 4), JourneyTrafficEvaluator.resolveWarsawDate(lateUtc))
    }
}
