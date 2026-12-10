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

    private fun hz(note: String, cents: Float = 0f, a4: Float = Notes.A4_DEFAULT) =
        (Notes.freq(Notes.parse(note), a4) * 2.0.pow(cents / 1200.0)).toFloat()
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

    /** A detector frame with spotter fields: [f] is the YIN frequency (0 = YIN found nothing), [clarity] its clarity. */
    private fun spotted(
        f: Float, spot: Int, spotHz: Float, clarity: Float = 0.95f, fresh: Boolean = false,
        hintHz: Float = 0f, heard: Int = 0
    ) = PitchResult(f, clarity, 0.05f, spot, spotHz, fresh, hintHz, heard)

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

    @Test
    fun a4ChangeClearsGreenChecksAndInTune() {
        val e = guitar()
        val t = feed(e, hz("D3", 1f), 30)
        assertTrue(e.s.inTune)
        assertTrue(e.tuned[2])
        e.a4 = 432f
        assertFalse(e.s.inTune)
        assertFalse(e.tuned[2])
        assertFalse(e.s.hasReading)
        // Retune at 432 Hz re-locks on the same string.
        feed(e, hz("D3", 1f, 432f), 30, t)
        assertTrue(e.s.inTune)
        assertTrue(e.tuned[2])
    }

    @Test
    fun a4UnchangedKeepsTheReading() {
        val e = guitar()
        feed(e, hz("G3", -10f), 12)
        assertTrue(e.s.hasReading)
        assertEquals(3, e.s.target)
        e.a4 = 440f
        assertTrue(e.s.hasReading)
        assertEquals(3, e.s.target)
        assertEquals(-10f, e.s.cents, 1f)
    }

    @Test
    fun strictnessChangeClearsGreenChecks() {
        val e = guitar()
        feed(e, hz("A2", 1f), 30)
        assertTrue(e.s.inTune)
        assertTrue(e.tuned[1])
        e.pro = false
        assertFalse(e.s.inTune)
        assertFalse(e.tuned[1])
        assertFalse(e.s.hasReading)
    }

    @Test
    fun tunedClearsWhenInTuneIsLost() {
        val e = guitar()
        var t = feed(e, hz("E2", 0f), 30)
        assertTrue(e.s.inTune)
        assertTrue(e.tuned[0])
        // Drift 15 cents sharp: past tolOut (6c Pro) for 3 frames, but under the old 25c backstop.
        repeat(8) { e.update(p(hz("E2", 15f)), t); t += 23 }
        assertFalse(e.s.inTune)
        assertFalse(e.tuned[0])
    }

    @Test
    fun sustainedHarmonicLeapDoesNotSwitchStrings() {
        val e = guitar()
        var t = feed(e, hz("G3", -8f), 12)
        assertEquals(3, e.s.target)
        // The detector latches onto the octave (2x) as the note decays: 25 frames over 575 ms.
        // G3 is the discriminating case: fold() folds a low-E octave back, so only the leap guard can catch this one.
        repeat(25) { e.update(p(hz("G3", -8f) * 2f), t); t += 23 }
        assertTrue(e.s.hasReading)
        assertEquals(3, e.s.target)
        assertEquals(-8f, e.s.cents, 1f)
        // And the next real frame is live at once, not swallowed by a re-settle.
        e.update(p(hz("G3", -8f)), t)
        assertTrue(e.s.live)
        assertEquals(3, e.s.target)
    }

    @Test
    fun manualModeIgnoresADifferentRingingString() {
        val e = guitar()
        e.auto = false
        e.manualIndex = 0
        var t = feed(e, hz("E2", -5f), 12)
        assertEquals(0, e.s.target)
        assertEquals(-5f, e.s.cents, 1f)
        // Another string (A2) rings while the low E is chosen: YIN agrees with the spotter, the hint is silent.
        repeat(12) { e.update(spotted(hz("A2"), 1, hz("A2"), heard = 1 shl 1), t); t += 23 }
        assertTrue(e.s.hasReading)
        assertFalse(e.s.live)
        assertEquals(0, e.s.target)
        assertEquals(-5f, e.s.cents, 1f)
    }

    @Test
    fun manualModeStillFallsBackToYinForASlackString() {
        val e = guitar()
        e.auto = false
        e.manualIndex = 0
        // The chosen string is slack, 300 cents flat: YIN hears it, the spotter hears only another string ringing.
        var t = 0L
        repeat(12) { e.update(spotted(hz("E2", -300f), 1, hz("A2"), heard = 1 shl 1), t); t += 23 }
        assertTrue(e.s.hasReading)
        assertEquals(0, e.s.target)
        assertEquals(-300f, e.s.cents, 3f)
    }

    @Test
    fun micFailureClearsTheReadingAfterHold() {
        val e = guitar()
        var t = feed(e, hz("B3"), 10)
        assertTrue(e.s.hasReading)
        // The microphone failed: pump() keeps feeding null, as if the room went silent.
        repeat(60) { e.update(null, t); t += 23 }
        assertFalse(e.s.hasReading)
    }

    @Test
    fun muteEndResumesWithoutReSettle() {
        val e = guitar()
        var t = feed(e, hz("E2", -6f), 12)
        assertEquals(0, e.s.target)
        // A 650 ms chime mute: no frames at all, then the mute ends and the string is still ringing.
        t += 700
        e.muteEnded(t)
        e.update(p(hz("E2", -6f)), t)
        assertTrue(e.s.live)
        assertEquals(0, e.s.target)
        assertEquals(-6f, e.s.cents, 1f)
    }

    @Test
    fun jumpFramesDoNotStarveTheLock() {
        val e = guitar()
        var t = feed(e, hz("E2", -8f), 12)
        assertEquals(0, e.s.target)
        // Three wild readings 130 ms apart: each is dropped, but the lock must not starve.
        repeat(3) { e.update(p(hz("E2", 250f)), t); t += 130 }
        assertTrue(e.s.hasReading)
        assertEquals(0, e.s.target)
        e.update(p(hz("E2", -8f)), t)
        assertTrue(e.s.live)
        assertEquals(0, e.s.target)
    }

    @Test
    fun slowFramesStillLockAfterSettle() {
        val e = guitar()
        // Frames 130 ms apart still lock: the pause rule only bites past 150 ms.
        // Honest limit: frames arriving more than 150 ms apart still reset the lock via the pause
        // branch by design, so on a very slow device the engine can keep re-settling instead of locking.
        e.update(p(hz("A2", -10f)), 0L)
        e.update(p(hz("A2", -10f)), 130L)
        e.update(p(hz("A2", -10f)), 250L)
        assertTrue(e.s.hasReading)
        assertTrue(e.s.live)
        assertEquals(1, e.s.target)
        assertEquals(-10f, e.s.cents, 1f)
    }

    @Test
    fun resetReadingClearsTheLockForModeSwitch() {
        val e = guitar()
        val t = feed(e, hz("E2", -4f), 12)
        assertTrue(e.s.hasReading)
        assertEquals(0, e.s.target)
        e.resetReading()
        assertFalse(e.s.hasReading)
        assertFalse(e.s.inTune)
        assertEquals(-1, e.s.target)
        // And the next string locks fresh afterwards.
        feed(e, hz("A2", 3f), 12, t)
        assertTrue(e.s.hasReading)
        assertEquals(1, e.s.target)
    }

    @Test
    fun spotterNoiseWithoutYinDoesNotDisplay() {
        val e = guitar()
        var t = 0L
        // The spotter claims D3 but YIN hears nothing and it is no fresh pluck: noise, not a note.
        repeat(10) { e.update(spotted(0f, 2, hz("D3", 20f), clarity = 0.5f), t); t += 23 }
        assertFalse(e.s.hasReading)
    }

    @Test
    fun spotterFreshPluckDisplaysWithoutClearYin() {
        val e = guitar()
        var t = 0L
        // A real fresh pluck: the spotter claim is trusted even though YIN clarity is only 0.4.
        repeat(10) { e.update(spotted(0f, 3, hz("G3", -12f), clarity = 0.4f, fresh = true), t); t += 23 }
        assertTrue(e.s.hasReading)
        assertEquals(3, e.s.target)
        assertEquals(-12f, e.s.cents, 2f)
    }

    @Test
    fun spotterAgreesWithYinDisplaysWithoutClearYin() {
        val e = guitar()
        var t = 0L
        // YIN is unclear (clarity 0.4) but its frequency agrees with the spotter to a few cents.
        repeat(10) { e.update(spotted(hz("B3", 5f), 4, hz("B3", 5f), clarity = 0.4f), t); t += 23 }
        assertTrue(e.s.hasReading)
        assertEquals(4, e.s.target)
        assertEquals(5f, e.s.cents, 1f)
    }

    @Test
    fun sustainingStringKeepsDisplayingWhenYinFades() {
        val e = guitar()
        var t = feed(e, hz("D3", -7f), 12)
        assertEquals(2, e.s.target)
        // YIN fades (clarity 0.5) but the spotter still hears D3 and the hint agrees: the display continues.
        repeat(10) { e.update(spotted(0f, 2, hz("D3", -7f), clarity = 0.5f, hintHz = hz("D3", -7f), heard = 1 shl 2), t); t += 23 }
        assertTrue(e.s.hasReading)
        assertTrue(e.s.live)
        assertEquals(2, e.s.target)
        assertEquals(-7f, e.s.cents, 2f)
    }

    /** Tunes the six strings of standard guitar one after another, a short silence between them. */
    private fun tuneEveryString(e: TunerEngine): Long {
        var t = 0L
        for (n in listOf("E2", "A2", "D3", "G3", "B3", "E4")) {
            t = feed(e, hz(n, 1f), 30, t)
            repeat(25) { e.update(null, t); t += 23 }
        }
        return t
    }

    @Test
    fun allTunedOnlyWhenEveryStringIsChecked() {
        val e = guitar()
        assertFalse(e.allTuned)
        var t = 0L
        for (n in listOf("E2", "A2", "D3", "G3", "B3")) {
            t = feed(e, hz(n, 1f), 30, t)
            repeat(25) { e.update(null, t); t += 23 }
            assertFalse("five strings are not all six", e.allTuned)
        }
        t = feed(e, hz("E4", 1f), 30, t)
        assertTrue(e.allTuned)
        // Chromatic mode has no strings: never "all tuned".
        val c = TunerEngine()
        c.tuning = Instruments.find("chromatic").tuning(null)
        feed(c, hz("A4", 0f), 30)
        assertFalse(c.allTuned)
    }

    @Test
    fun staleChecksAreClearedAfterALongBreakButNotAShortOne() {
        val e = guitar()
        tuneEveryString(e)
        assertTrue(e.allTuned)
        e.comeBack(2 * 60 * 1000L)
        assertTrue("a two-minute break keeps the checks", e.allTuned)
        e.comeBack(TunerEngine.TUNED_STALE_MS + 1)
        assertFalse("a long break clears them", e.allTuned)
        assertFalse(e.tuned[0])
    }
}


