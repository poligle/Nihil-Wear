package com.nihilshell.wear.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FitTest {
    @Test
    fun textGrowsWithTheFontSizeAndNeverGoesUnderItsFloor() {
        // A 192 dp screen at 1 px a dp: 0.036 of it was 6.9 dp.
        assertEquals(10f, Fit.text(192f, 0.036f, 1f, 10f), 0.001f)
        assertEquals(12f, Fit.text(192f, 0.0625f, 1f, 12f), 0.001f)
        assertEquals(14.88f, Fit.text(192f, 0.0625f, 1.24f, 12f * 1.24f), 0.01f)
        assertEquals(18.6f, Fit.text(240f, 0.0625f, 1.24f, 12f), 0.01f)
    }

    @Test
    fun theUnitGoesWhereTheLanguagePutsIt() {
        assertEquals("" to "%", Fit.around("50%", "50"))
        assertEquals("" to " %", Fit.around("50 %", "50"))
        assertEquals("%" to "", Fit.around("%50", "50"))
        assertEquals("" to "", Fit.around("—", "50"))
    }
}
