package pl.poznan.pyrtransit.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickPlaceLayoutTest {
    @Test
    fun tilesReflowAsWidthAndFontScaleChange() {
        assertEquals(3, quickPlaceColumns(360f, 1f))
        assertEquals(2, quickPlaceColumns(330f, 1.3f))
        assertEquals(1, quickPlaceColumns(320f, 2f))
        assertEquals(3, quickPlaceColumns(620f, 2f))
    }
}
