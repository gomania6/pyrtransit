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
import java.time.LocalDate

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
}
