// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pencil's memory: what is kept, in which order, what is written on the paper, and when an idle sheet goes to sleep. */
class PitchTraceTest {

    private val dt = 0.016f

    private fun trace() = PitchTrace { "S$it" }

    private fun run(t: PitchTrace, secs: Float, live: Boolean, v: Float = 0.2f, key: Int = 0): Boolean {
        var moving = false
        var x = 0f
        while (x < secs) { moving = t.step(dt, live, v, key); x += dt }
        return moving
    }

    @Test
    fun idleSheetDoesNothing() {
        val t = trace()
        assertFalse(run(t, 2f, live = false))
        assertEquals(0, t.count)
        assertEquals(0, t.eventCount)
    }

    @Test
    fun liveSoundDrawsAndKeepsOrder() {
        val t = trace()
        assertTrue(run(t, 1f, live = true))
        assertTrue(t.count in 25..35)
        for (i in 1 until t.count) assertTrue(t.sampleT[t.at(i)] > t.sampleT[t.at(i - 1)])
    }

    @Test
    fun oldSamplesFallOffTheBuffer() {
        val t = trace()
        run(t, 14f, live = true)
        assertEquals(PitchTrace.N, t.count)
        for (i in 1 until t.count) assertTrue(t.sampleT[t.at(i)] > t.sampleT[t.at(i - 1)])
        assertTrue(t.sampleV[t.at(t.count - 1)] == 0.2f)
    }

    @Test
    fun newStringStartsANewLineWithItsName() {
        val t = trace()
        run(t, 0.5f, live = true, key = 0)
        run(t, 0.1f, live = true, key = 0)
        assertEquals(1, t.eventCount)
        run(t, 0.5f, live = true, key = 3)
        assertEquals(2, t.eventCount)
        assertEquals("S0", t.eventText[t.eventAt(0)])
        assertEquals("S3", t.eventText[t.eventAt(1)])
        assertTrue(t.eventT[t.eventAt(1)] > t.eventT[t.eventAt(0)])
    }

    @Test
    fun checkMarkIsWrittenWhereThePencilIs() {
        val t = trace()
        run(t, 0.5f, live = true)
        t.mark("\u2713", true)
        val e = t.eventAt(t.eventCount - 1)
        assertTrue(t.eventGood[e])
        assertEquals("\u2713", t.eventText[e])
        assertEquals(t.paperT, t.eventT[e], 0.0001f)
    }

    @Test
    fun markOnABlankSheetIsIgnored() {
        val t = trace()
        t.mark("\u2713", true)
        assertEquals(0, t.eventCount)
    }

    @Test
    fun sheetRunsOffThenClearsAndStopsRedrawing() {
        val t = trace()
        run(t, 1f, live = true)
        assertTrue(run(t, 2f, live = false))          // the line is still running off the left edge
        assertTrue(t.count > 0)
        run(t, PitchTrace.SPAN_S + 1f, live = false)
        assertEquals(0, t.count)
        assertEquals(0, t.eventCount)
        assertFalse(t.step(dt, false, 0f, 0))          // nothing to draw: no redraw, no battery
    }

    @Test
    fun aShortSilenceKeepsTheLineButALongOneStartsANewRun() {
        val t = trace()
        run(t, 0.5f, live = true)
        run(t, 0.2f, live = false)
        run(t, 0.3f, live = true)
        assertEquals(1, t.eventCount)                   // same run: no new label
        run(t, 1.0f, live = false)
        run(t, 0.3f, live = true)
        assertEquals(2, t.eventCount)                   // the string was left alone, then played again
    }

    @Test
    fun deviationIsClampedToThePaper() {
        val t = trace()
        run(t, 0.3f, live = true, v = 5f)
        assertEquals(1f, t.sampleV[t.at(t.count - 1)], 0f)
        run(t, 0.3f, live = true, v = -5f)
        assertEquals(-1f, t.sampleV[t.at(t.count - 1)], 0f)
    }
}
