// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.PitchResult
import com.evilenor.tuner.music.Notes
import com.evilenor.tuner.music.Tuning
import kotlin.math.abs
import kotlin.math.log10

/** What the screen shows right now. Written only by [TunerEngine], read by the UI (same thread). */
class TunerState {
    /** A reading is on screen (live, or still held for a moment after the sound faded). */
    var hasReading = false
    /** The microphone is hearing a pitch right now. */
    var live = false
    /** Index of the string being tuned, -1 in chromatic mode. */
    var target = -1
    /** MIDI note shown (the string's note, or the nearest note in chromatic mode). */
    var midi = 0
    var hz = 0f
    var targetHz = 0f
    /** Smoothed offset from the target in cents. Positive = sharp. */
    var cents = 0f
    var inTune = false
    /** Pulses true for exactly one [TunerEngine.update] when a string becomes in tune. */
    var justTuned = false
    /** 0..1 loudness for the "listening" glow. */
    var level = 0f
}

/**
 * Turns raw pitch readings into a calm, trustworthy display: picks the string (auto) or uses the chosen one
 * (manual) or the nearest note (chromatic), rejects octave glitches, smooths, holds the last reading for a
 * moment and decides when a string counts as "in tune". Pure Kotlin, unit-tested.
 */
class TunerEngine {

    companion object {
        const val HOLD_MS = 1300L
        /** After a pluck the first moments are wood-thump and pick noise, not the note: nothing is committed during them. */
        const val SETTLE_MS = 120L
        private const val JUMP_CENTS = 220f
        private val LEAP_CENTS = FloatArray(36) { (1200.0 * Math.log((it / 6 + 1).toDouble() / (it % 6 + 1)) / Math.log(2.0)).toFloat() }
    }

    val s = TunerState()

    var a4 = Notes.A4_DEFAULT
        set(v) { field = v; recompute() }
    var tuning: Tuning? = null
        set(v) { field = v; recompute(); resetReading() }
    var auto = true
    var manualIndex = 0
        set(v) { field = v; resetReading() }
    var pro = true

    /** Strings found in tune during this session (shown with a green check). */
    var tuned = BooleanArray(0)
        private set

    private var targetHz = FloatArray(0)
    private val median = FloatArray(5)
    private var medN = 0
    private var medPos = 0
    private var shown = 0f
    private var lastVoiced = -1_000_000L
    // A fresh pluck (loudness jump, or sound after a pause) unlocks the string choice, so the next string you play is
    // picked within two readings instead of fighting the string that was shown before.
    private val dbRing = FloatArray(6) { -120f }
    private var dbPos = 0
    private var lastOnset = -1_000_000L
    private var onsetAt = -1_000_000L
    private var unlocked = true
    private var unlockCand = -1
    private var unlockCnt = 0
    private var candidate = -1
    private var candidateFrames = 0
    private var jumpFrames = 0
    private var lastHz = 0f
    private var okFrames = 0
    private var badFrames = 0
    private var armed = true

    private fun recompute() {
        val t = tuning
        targetHz = if (t == null) FloatArray(0) else FloatArray(t.notes.size) { Notes.freq(t.notes[it], a4) }
        if (tuned.size != targetHz.size) tuned = BooleanArray(targetHz.size)
    }

    fun clearTuned() { tuned = BooleanArray(targetHz.size) }

    fun resetReading() {
        s.hasReading = false; s.live = false; s.inTune = false; s.justTuned = false
        s.target = -1; s.cents = 0f; s.hz = 0f
        medN = 0; medPos = 0; shown = 0f; candidate = -1; candidateFrames = 0
        unlocked = true; unlockCand = -1; unlockCnt = 0
        jumpFrames = 0; lastHz = 0f; okFrames = 0; badFrames = 0; armed = true
    }

    private val tolIn get() = if (pro) 3f else 5f
    private val tolOut get() = if (pro) 6f else 9f

    /** Feed one detector result (or null when muted). [now] is a monotonic millisecond clock. */
    fun update(p: PitchResult?, now: Long) {
        s.justTuned = false
        if (p != null) {
            val db = 20f * log10(p.level.coerceAtLeast(1e-5f))
            s.level = ((db + 62f) / 40f).coerceIn(0f, 1f)
            var low = db
            for (v in dbRing) if (v < low) low = v
            if (db - low >= 9f && db > -52f && now - lastOnset > 250) {
                lastOnset = now; onsetAt = now; unlocked = true; unlockCand = -1; unlockCnt = 0
            }
            dbRing[dbPos] = db
            dbPos = (dbPos + 1) % dbRing.size
        } else {
            s.level *= 0.9f
        }
        val voiced = p != null && p.freq > 0f && p.clarity >= 0.72f
        if (!voiced) { quiet(now); return }
        val f = fold(p!!.freq)

        // Sound after a pause is a new note: unlock the string choice.
        if (now - lastVoiced > 150) { unlocked = true; unlockCand = -1; unlockCnt = 0; if (now - onsetAt > SETTLE_MS) onsetAt = now }
        if (now - onsetAt < SETTLE_MS) { s.live = false; lastVoiced = now; return }

        // While one note sustains (no fresh pluck) the pitch cannot suddenly leap by an octave, a fifth or any other simple
        // ratio of itself: that is the detector latching onto a sub-multiple or overtone as the note decays or the room
        // gets noisy. Such frames are dropped (as if silent), so the needle never flashes a wrong octave.
        if (!unlocked && s.hasReading && lastHz > 0f && isHarmonicLeap(f, lastHz)) { quiet(now); return }
        // Any other jump of more than ~2 semitones is accepted only when it persists.
        // (Not right after a fresh pluck: that is a real string change, handled below.)
        if (!unlocked && s.hasReading && lastHz > 0f && abs(Notes.cents(f, lastHz)) > JUMP_CENTS) {
            if (++jumpFrames < 4) return
            medN = 0; medPos = 0; okFrames = 0; badFrames = 0
        }
        jumpFrames = 0
        lastHz = f
        lastVoiced = now
        s.live = true

        val chromatic = tuning?.isChromatic != false
        if (chromatic) {
            var m = Notes.nearestMidi(f, a4)
            if (s.hasReading && s.target == -1 && s.midi != 0 &&
                abs(Notes.cents(f, Notes.freq(s.midi, a4))) < 56f
            ) m = s.midi
            if (!s.hasReading || m != s.midi) { medN = 0; medPos = 0; okFrames = 0; badFrames = 0; armed = true; s.inTune = false }
            unlocked = false
            s.target = -1
            s.midi = m
            s.targetHz = Notes.freq(m, a4)
        } else {
            val t = tuning!!
            val idx: Int
            if (!auto) {
                unlocked = false
                idx = manualIndex.coerceIn(0, t.notes.size - 1)
            } else {
                val near = Notes.nearestTarget(f, targetHz)
                val cur = s.target
                if (unlocked || !s.hasReading || cur < 0) {
                    // A fresh pluck (or the first sound): wait for two agreeing readings, so the transient of the
                    // attack cannot pick the wrong string, then switch at once without fighting the previous one.
                    if (near == unlockCand) unlockCnt++ else { unlockCand = near; unlockCnt = 1 }
                    if (unlockCnt < 2) return
                    idx = near; unlocked = false; unlockCand = -1; unlockCnt = 0
                    candidate = -1; candidateFrames = 0
                } else if (near == cur) {
                    idx = cur; candidate = -1; candidateFrames = 0
                } else {
                    // While a note sustains, only leave the string when the pitch is clearly closer to another one.
                    val clearlyCloser = abs(Notes.cents(f, targetHz[near])) + 25f < abs(Notes.cents(f, targetHz[cur]))
                    if (clearlyCloser) {
                        if (near == candidate) candidateFrames++ else { candidate = near; candidateFrames = 1 }
                    } else { candidate = -1; candidateFrames = 0 }
                    if (candidateFrames >= 4) { idx = near; candidate = -1; candidateFrames = 0 } else idx = cur
                }
            }
            if (idx != s.target) { medN = 0; medPos = 0; okFrames = 0; badFrames = 0; armed = true; s.inTune = false }
            s.target = idx
            s.midi = t.notes[idx]
            s.targetHz = targetHz[idx]
        }

        s.hz = f
        val raw = Notes.cents(f, s.targetHz)

        // Median of the last 5 readings, then a light low-pass: steady needle, still reacts at once to a turn of the peg.
        median[medPos] = raw
        medPos = (medPos + 1) % median.size
        if (medN < median.size) medN++
        val med = medianOf()
        if (!s.hasReading || medN <= 1) shown = med else shown += (med - shown) * (if (abs(med - shown) > 10f) 0.7f else 0.45f)
        s.cents = shown
        s.hasReading = true

        val a = abs(shown)
        if (a <= tolIn) { okFrames++; badFrames = 0 } else if (a > tolOut) { badFrames++; okFrames = 0 }
        if (!s.inTune && okFrames >= 4) {
            s.inTune = true
            if (armed) { s.justTuned = true; armed = false }
            if (s.target >= 0 && s.target < tuned.size) tuned[s.target] = true
        } else if (s.inTune && badFrames >= 3) {
            s.inTune = false
        }
        if (a > 14f) {
            armed = true
            if (s.target >= 0 && s.target < tuned.size && a > 25f) tuned[s.target] = false
        }
    }

    /** A frame without a usable pitch: not live, and after [HOLD_MS] without one the reading is cleared. */
    private fun quiet(now: Long) {
        s.live = false
        if (s.hasReading && now - lastVoiced > HOLD_MS) {
            s.hasReading = false; s.inTune = false
            medN = 0; medPos = 0; candidate = -1; candidateFrames = 0; jumpFrames = 0
            lastHz = 0f; okFrames = 0; badFrames = 0; armed = true
        }
    }

    /** True when [f] is [ref] times a simple ratio p/q (p, q up to 6) within 35 cents, and more than [JUMP_CENTS] away. */
    private fun isHarmonicLeap(f: Float, ref: Float): Boolean {
        val c = Notes.cents(f, ref)
        if (abs(c) <= JUMP_CENTS) return false
        for (q in 1..6) for (p in 1..6) {
            if (p == q) continue
            if (abs(c - LEAP_CENTS[(p - 1) * 6 + (q - 1)]) < 35f) return true
        }
        return false
    }
    /**
     * Safety net for a microphone that cannot hear a low string's fundamental: the detector then reports an overtone
     * (2x, 3x or 4x). When the reading is far from every string (> 120 cents) but dividing it lands on a low string
     * (below 130 Hz, the range phone microphones roll off), the lower note is the real one. In manual mode only the
     * chosen string counts. Chromatic mode and higher strings are never folded.
     */
    private fun fold(f0: Float): Float {
        val t = tuning
        if (t == null || t.isChromatic || targetHz.isEmpty()) return f0
        val from = if (auto) 0 else manualIndex.coerceIn(0, targetHz.size - 1)
        val to = if (auto) targetHz.size - 1 else from
        var nearest = Float.MAX_VALUE
        for (i in from..to) nearest = minOf(nearest, abs(Notes.cents(f0, targetHz[i])))
        if (nearest <= 120f) return f0
        for (d in 2..4) {
            val g = f0 / d
            for (i in from..to) {
                if (targetHz[i] < 130f && abs(Notes.cents(g, targetHz[i])) <= 35f) return g
            }
        }
        return f0
    }

    private fun medianOf(): Float {
        val n = medN
        if (n == 0) return 0f
        val tmp = FloatArray(n) { median[it] }
        java.util.Arrays.sort(tmp)
        return tmp[n / 2]
    }
}



