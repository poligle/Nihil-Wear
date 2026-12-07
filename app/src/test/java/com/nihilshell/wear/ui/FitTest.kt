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

    @Test
    fun theKeyInTheMiddleIsAtLeast48Across() {
        // The deck's three keys under the volume on a 192 dp watch, at 1 px a dp.
        val xs = floatArrayOf(96f - 38.4f, 96f, 96f + 38.4f)
        val radii = floatArrayOf(13f, 13f, 13f)
        val bounds = Fit.cells(xs, radii, 48f)
        assertEquals(48f, bounds[1] - bounds[0], 0.001f)
        // and never over its neighbours' circles.
        assertEquals(true, bounds[0] >= xs[0] + radii[0])
        assertEquals(0, Fit.cell(40f, bounds))
        assertEquals(1, Fit.cell(73f, bounds))
        assertEquals(1, Fit.cell(119f, bounds))
        assertEquals(2, Fit.cell(121f, bounds))
        // Wide apart, half-way is enough.
        assertEquals(floatArrayOf(75f, 125f).toList(), Fit.cells(floatArrayOf(50f, 100f, 150f), radii, 48f).toList())
        // Too close for 48, it stops at the neighbours.
        val tight = Fit.cells(floatArrayOf(80f, 100f, 120f), floatArrayOf(5f, 5f, 5f), 48f)
        assertEquals(85f, tight[0], 0.001f)
        assertEquals(115f, tight[1], 0.001f)
    }

    @Test
    fun rowsStepDownTheGreysAndTheOnesThatOpenStayReadable() {
        assertEquals(Nihil.INK, Fit.shade(0f))
        assertEquals(Nihil.DIM, Fit.shade(1f))
        assertEquals(Nihil.MUTED, Fit.shade(2f))
        assertEquals(Nihil.FAINT, Fit.shade(3f))
        assertEquals(Nihil.FAINT, Fit.shade(7f))
        var d = 0f
        while (d <= Fit.REACH) {
            assertEquals("at $d", true, contrast(Fit.shade(d)) >= 4.5)
            d += 0.01f
        }
        assertEquals(true, contrast(Fit.shade(3f)) < 4.5)
    }

    @Test
    fun aRoundScreenNarrowsTowardsItsEdge() {
        assertEquals(96f, Fit.chord(96f, 0f), 0.001f)
        assertEquals(0f, Fit.chord(96f, 100f), 0.001f)
        assertEquals(76.8f, Fit.chord(96f, 57.6f), 0.01f)
    }

    @Test
    fun aQuickTurnOfTheCrownLosesNoStep() {
        // From row 2, a step is on its way to 3 and has gone a third of the way.
        val first = Fit.aim(null, 2f, 1, 10)
        assertEquals(3, first)
        // The next click comes before it gets there: on to 4, not to 3 again.
        assertEquals(4, Fit.aim(first, 2.33f, 1, 10))
        // With nothing on its way, from the row in the middle.
        assertEquals(2, Fit.aim(null, 2.6f, -1, 10))
        // and never past either end.
        assertEquals(10, Fit.aim(10, 9.9f, 1, 10))
        assertEquals(0, Fit.aim(0, 0.1f, -1, 10))
        assertEquals(0, Fit.aim(null, 0f, 1, 0))
    }

    /** WCAG contrast against black. */
    private fun contrast(colour: Int): Double {
        fun channel(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val l = 0.2126 * channel((colour shr 16) and 0xFF) + 0.7152 * channel((colour shr 8) and 0xFF) + 0.0722 * channel(colour and 0xFF)
        return (l + 0.05) / 0.05
    }
}
