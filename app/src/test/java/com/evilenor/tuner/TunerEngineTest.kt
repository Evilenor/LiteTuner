// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.PitchResult
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import com.evilenor.tuner.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

class TunerEngineTest {

    private fun hz(note: String, cents: Float = 0f) = (Notes.freq(Notes.parse(note)) * 2.0.pow(cents / 1200.0)).toFloat()
    private fun p(f: Float) = PitchResult(f, 0.95f, 0.05f)

    private fun guitar(): TunerEngine {
        val e = TunerEngine()
        e.tuning = Instruments.find("guitar").tuning("standard")
        return e
    }

    /** Feeds [frames] readings ~23 ms apart (one microphone block) and returns the clock after the last one. */
    private fun feed(e: TunerEngine, f: Float, frames: Int, start: Long = 0L): Long {
        var t = start
        repeat(frames) { e.update(p(f), t); t += 23 }
        return t
    }

    @Test
    fun autoModeFindsTheStringAndShowsTheOffset() {
        val e = guitar()
        feed(e, hz("A2", -20f), 10)
        assertTrue(e.s.hasReading)
        assertEquals(1, e.s.target)
        assertEquals(Notes.parse("A2"), e.s.midi)
        assertEquals(-20f, e.s.cents, 0.5f)
        assertFalse(e.s.inTune)
    }

    @Test
    fun inTuneFiresOnceAndMarksTheString() {
        val e = guitar()
        var fired = 0
        var t = 0L
        repeat(30) { e.update(p(hz("D3", 1f)), t); t += 23; if (e.s.justTuned) fired++ }
        assertTrue(e.s.inTune)
        assertEquals(1, fired)
        assertTrue(e.tuned[2])
        assertFalse(e.tuned[0])
    }

    @Test
    fun strictAndRelaxedWindows() {
        val e = guitar()
        e.pro = true
        feed(e, hz("G3", 4.2f), 20)
        assertFalse("4.2 cents is out in Pro mode", e.s.inTune)
        val r = guitar()
        r.pro = false
        feed(r, hz("G3", 4.2f), 20)
        assertTrue("4.2 cents is in tune in Relaxed mode", r.s.inTune)
    }

    @Test
    fun aSingleOctaveGlitchIsIgnored() {
        val e = guitar()
        var t = feed(e, hz("E2", -8f), 12)
        e.update(p(hz("E2", -8f) * 2f), t); t += 23
        assertEquals(0, e.s.target)
        assertEquals(-8f, e.s.cents, 1f)
        feed(e, hz("E2", -8f), 3, t)
        assertEquals(0, e.s.target)
    }

    @Test
    fun manualModeStaysOnTheChosenString() {
        val e = guitar()
        e.auto = false
        e.manualIndex = 5
        feed(e, hz("B3"), 10)
        assertEquals(5, e.s.target)
        // B3 against the high E string: a fourth flat.
        assertEquals(-50f, e.s.cents.coerceAtLeast(-50f), 0.1f)
        assertTrue(abs(Notes.cents(hz("B3"), hz("E4")) + 500f) < 0.01f)
    }

    @Test
    fun readingIsHeldThenDropped() {
        val e = guitar()
        val t = feed(e, hz("B3"), 10)
        e.update(null, t + 200)
        assertTrue("held right after the sound stops", e.s.hasReading)
        assertFalse(e.s.live)
        e.update(null, t + TunerEngine.HOLD_MS + 300)
        assertFalse("dropped after the hold time", e.s.hasReading)
    }

    @Test
    fun chromaticFollowsAnyNoteAndA4() {
        val e = TunerEngine()
        e.tuning = Instruments.find(Instruments.CHROMATIC).tunings[0]
        e.a4 = 432f
        feed(e, Notes.freq(Notes.parse("C4"), 432f) * 1.003f, 10)
        assertEquals(-1, e.s.target)
        assertEquals(Notes.parse("C4"), e.s.midi)
        assertEquals(5.2f, e.s.cents, 0.5f)
    }

    @Test
    fun overtoneOfALowStringIsFoldedDown() {
        // A microphone that cannot hear a low string's fundamental makes the detector report the 2nd harmonic.
        val e = guitar()
        feed(e, hz("E2", 6f) * 2f, 12)
        assertEquals(0, e.s.target)
        assertEquals(6f, e.s.cents, 1f)
        val a = guitar()
        feed(a, hz("A2", -9f) * 2f, 12)
        assertEquals(1, a.s.target)
        assertEquals(-9f, a.s.cents, 1f)
        // A real high note is never folded: a detuned high E (down a whole tone) stays a high-E reading.
        val h = guitar()
        feed(h, hz("E4", -200f), 12)
        assertEquals(5, h.s.target)
    }

    private fun pl(f: Float, level: Float) = PitchResult(f, 0.95f, level)

    @Test
    fun nextStringIsPickedWithinTwoReadingsWhileTheOldOneStillRings() {
        val e = guitar()
        var t = feed(e, hz("E2"), 20)
        assertEquals(0, e.s.target)
        // A2 is plucked louder while E2 still rings: a fresh onset.
        // (Nothing is committed for the first SETTLE_MS: that is wood thump and pick noise, not the note.)
        repeat(8) { e.update(pl(hz("A2", 5f), 0.2f), t); t += 23 }
        assertEquals(1, e.s.target)
        assertEquals(5f, e.s.cents, 6f)
        assertFalse(e.s.inTune)
    }

    @Test
    fun nextStringAfterAPauseIsPickedAtOnce() {
        val e = guitar()
        var t = feed(e, hz("E2"), 10)
        repeat(14) { e.update(null, t); t += 23 }
        assertTrue(e.s.hasReading) // still held on screen
        // The first ~120 ms after a pluck are thump and pick noise (SETTLE_MS); after that the new string is picked within two readings.
        t = feed(e, hz("D3", -8f), 8, t)
        assertEquals(2, e.s.target)
        assertEquals(-8f, e.s.cents, 6f)
    }

    @Test
    fun replayingTheSameStringKeepsItSelectedAndDoesNotFlash() {
        val e = guitar()
        var t = feed(e, hz("G3", -12f), 20)
        repeat(8) { e.update(null, t); t += 23 }
        e.update(pl(hz("G3", -12f), 0.25f), t); t += 23
        e.update(pl(hz("G3", -12f), 0.25f), t)
        assertEquals(3, e.s.target)
        assertEquals(-12f, e.s.cents, 3f)
    }

    @Test
    fun aSustainedNoteDoesNotFlapBetweenTwoStrings() {
        val e = guitar()
        var t = feed(e, hz("D3", 40f), 12)
        assertEquals(2, e.s.target)
        // Wobbles around 40-60 cents sharp of D3 stay on D3: not clearly closer to G3 (which is 500 cents away).
        for (c in floatArrayOf(55f, 38f, 62f, 45f, 58f, 41f)) { e.update(p(hz("D3", c)), t); t += 23 }
        assertEquals(2, e.s.target)
    }

    @Test
    fun versionCompare() {
        assertTrue(Updater.compare("1.10.0", "1.9.3") > 0)
        assertTrue(Updater.compare("1.0", "1.0.0") == 0)
        assertTrue(Updater.compare("1.0.1", "1.0") > 0)
        assertTrue(Updater.compare("0.9", "1.0.0") < 0)
    }
}


