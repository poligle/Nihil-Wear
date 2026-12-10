package com.nihilshell.wear.probe

import org.junit.Assert.assertEquals
import org.junit.Test

class AirwayTest {
    @Test
    fun countsKilobitsASecond() {
        assertEquals(2097L, Airway.kbps(Airway.BYTES, 0L, 1_000_000_000L))
        assertEquals(524L, Airway.kbps(Airway.BYTES, 0L, 4_000_000_000L))
        assertEquals(Airway.BYTES * 8L * 1_000_000, Airway.kbps(Airway.BYTES, 5L, 5L))
    }
}
