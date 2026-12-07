package com.nihilshell.wear.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TurnsTest {
    @Test
    fun aClickIsAStep() {
        val turns = Turns()
        assertEquals(1, turns.add(1f))
        assertEquals(-1, turns.add(-1f))
        assertEquals(0, turns.add(0f))
    }

    @Test
    fun fractionsGatherIntoAStepAndKeepTheRest() {
        val turns = Turns()
        assertEquals(listOf(0, 0, 0, 1), List(4) { turns.add(0.3f) })
        assertEquals(0, turns.add(0.5f))
        assertEquals(1, turns.add(0.4f))
    }

    @Test
    fun aBigTurnIsSeveralSteps() {
        val turns = Turns()
        assertEquals(3, turns.add(3.2f))
        assertEquals(1, turns.add(0.9f))
        assertEquals(-2, turns.add(-2.5f))
    }

    @Test
    fun turningBackUndoesWhatWasGathered() {
        val turns = Turns()
        assertEquals(0, turns.add(0.6f))
        assertEquals(0, turns.add(-1.2f))
        assertEquals(-1, turns.add(-0.5f))
        assertEquals(0, turns.add(0.8f))
    }

    @Test
    fun stepsOfAnotherSize() {
        val turns = Turns(0.25f)
        assertEquals(0, turns.add(0.1f))
        assertEquals(1, turns.add(0.2f))
        assertEquals(4, turns.add(1.05f))
    }

    @Test
    fun resetForgetsWhatWasGathered() {
        val turns = Turns()
        assertEquals(0, turns.add(0.9f))
        turns.reset()
        assertEquals(0, turns.add(0.2f))
    }
}
