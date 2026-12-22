package pl.poznan.pyrtransit.ui.details

import org.junit.Assert.*
import org.junit.Test

class TransferTimingTest {
    @Test fun platformChangeAndWaitAddUp() {
        val start = (17 * 60 + 24) * 60
        val timing = TransferTiming(start, start + 300, 60)
        assertEquals(5, timing.totalMinutes)
        assertEquals(1, timing.walkMinutes)
        assertEquals(4, timing.waitMinutes)
        assertFalse(timing.tooShort)
    }

    @Test fun sameStopAfterMidnight() {
        val timing = TransferTiming(86390, 86460)
        assertEquals(2, timing.waitMinutes)
        assertEquals(0, timing.walkMinutes)
    }

    @Test fun roundingDoesNotHideMissedConnections() {
        assertTrue(TransferTiming(59, 60, 30).tooShort)
        assertTrue(TransferTiming(300, 280).tooShort)
        assertEquals(0, TransferTiming(300, 280).waitMinutes)
    }
}
