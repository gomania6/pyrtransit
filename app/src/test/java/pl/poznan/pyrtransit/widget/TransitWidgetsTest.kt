package pl.poznan.pyrtransit.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import java.time.Instant
import java.time.LocalDate

class TransitWidgetsTest {
    @Test
    fun departureAfterMidnightUsesPreviousEveningInWarsaw() {
        val departure = Instant.parse("2026-12-20T23:03:00Z").toEpochMilli()
        assertEquals("00:03", widgetClock(leaveAt(departure, 0)))
        assertEquals("23:55", widgetClock(leaveAt(departure, 8)))
    }

    @Test
    fun summerTimeUsesWarsawOffset() {
        assertEquals("08:30", widgetClock(Instant.parse("2026-06-02T06:30:00Z").toEpochMilli()))
    }

    @Test
    fun quickActionsOnlySelectHomeAndWork() {
        assertEquals(QuickDestinationSlot.HOME, QuickWidget.slotFor("pl.poznan.pyrtransit.widget.HOME"))
        assertEquals(QuickDestinationSlot.WORK, QuickWidget.slotFor("pl.poznan.pyrtransit.widget.WORK"))
        assertNull(QuickWidget.slotFor("android.intent.action.MAIN"))
        assertNull(QuickWidget.slotFor(null))
    }

    @Test
    fun commuteSkipsWeekendOnlyWhenRequested() {
        val friday = LocalDate.of(2026, 12, 18)
        assertEquals(friday, commuteDay(friday, 30000, 32400, true))
        assertEquals(friday.plusDays(3), commuteDay(friday, 32400, 32400, true))
        assertEquals(friday.plusDays(1), commuteDay(friday, 32400, 32400, false))
    }

    @Test
    fun smartPanelUsesTimeAndLocationAvailability() {
        assertEquals(Panel.COMMUTE, smartMode(7, 2, false))
        assertEquals(Panel.NEARBY, smartMode(10, 7, true))
        assertEquals(Panel.DESTINATION, smartMode(17, 3, true))
        assertEquals(Panel.LAST, smartMode(22, 7, true))
    }

    @Test
    fun lineSelectionNormalizesAndLimitsEntries() {
        assertEquals(listOf("6", "N12", "174", "1"), lineNumbers("6, n12; 6 174 1 11"))
        assertEquals(emptyList<String>(), lineNumbers("  , "))
    }
}
