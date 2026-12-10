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
        /** Green checks older than this when the app returns to the front are cleared (see [comeBack]). */
        const val TUNED_STALE_MS = 10 * 60 * 1000L
        /** After a pluck the first moments are wood-thump and pick noise, not the note: nothing is committed during them. */
        const val SETTLE_MS = 120L
        private const val JUMP_CENTS = 220f
        private val LEAP_CENTS = FloatArray(36) { (1200.0 * Math.log((it / 6 + 1).toDouble() / (it % 6 + 1)) / Math.log(2.0)).toFloat() }
    }

    val s = TunerState()

    var a4 = Notes.A4_DEFAULT
        set(v) {
            if (v == field) return
            field = v
            recompute()
            clearTuned()
            resetReading()
        }
    var tuning: Tuning? = null
        set(v) { field = v; recompute(); resetReading() }
    var auto = true
    var manualIndex = 0
        set(v) { field = v; resetReading() }
    var pro = true
        set(v) {
            if (v == field) return
            field = v
            clearTuned()
            resetReading()
        }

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
    private var lastFreshSwitch = -1_000_000L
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

    /** Every string of the tuning has been found in tune this session (never true for chromatic). */
    val allTuned: Boolean get() = tuned.isNotEmpty() && tuned.all { it }

    /**
     * The app comes back to the front after [idleMs]. A guitar drifts out of tune within minutes (temperature,
     * a knock, string stretch), so green checks from a session that long ago would be a false promise: they are
     * cleared. A short break (look at a chart, answer a message) keeps them.
     */
    fun comeBack(idleMs: Long) {
        if (idleMs > TUNED_STALE_MS) clearTuned()
    }

    fun resetReading() {
        s.hasReading = false; s.live = false; s.inTune = false; s.justTuned = false
        s.target = -1; s.cents = 0f; s.hz = 0f
        medN = 0; medPos = 0; shown = 0f; candidate = -1; candidateFrames = 0
        unlocked = true; unlockCand = -1; unlockCnt = 0
        jumpFrames = 0; lastHz = 0f; okFrames = 0; badFrames = 0; armed = true; lastFreshSwitch = -1_000_000L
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
        val t0 = tuning
        val stringMode = t0 != null && !t0.isChromatic && targetHz.isNotEmpty()
        val yinOk = p != null && p.freq > 0f && p.clarity >= 0.72f
        val spotOk = stringMode && p != null && p.spot >= 0 && p.spot < targetHz.size && p.spotHz > 0f
        val hintOk = stringMode && p != null && p.hintHz > 0f
        if (!yinOk && !spotOk && !hintOk) { quiet(now); return }
        // A spotter-only frame (YIN below the clarity gate) is trusted only when the spotter claim is backed up
        // (see spotTrusted): anything else is treated as no pitch, so its lastVoiced ages like silence.
        if (!yinOk && (spotOk || hintOk) && !spotTrusted(p!!)) { quiet(now); return }
        val yinF = if (yinOk) fold(p!!.freq) else 0f

        // Which pitch, and (with the string spotter) which string, is this frame about? The spotter is polyphony-proof:
        // strings still ringing from before do not hide the one just plucked, and do not disturb the one being tuned.
        // YIN is finer for a single clean note, so it is used whenever it agrees with the spotter.
        var f = yinF
        var spotIdx = -1
        var fresh = false
        if (stringMode && p != null && (spotOk || hintOk)) {
            if (!auto) {
                // Manual: only the chosen string counts, whatever else rings.
                val m = manualIndex.coerceIn(0, targetHz.size - 1)
                if (spotOk && p.spot != m && !hintOk) {
                    // Another string rings and the chosen one is not heard at all: do not show the other
                    // string pitch against the chosen string. Plain quiet (not held): the manual string is
                    // genuinely not heard, so its stale reading ages toward clearing. YIN fallback survives
                    // only when YIN names no heard string at all - a genuinely slack chosen string, far from
                    // every target. (In production the detector focus already limits the spotter to the
                    // manual string; this is defence-in-depth for the focus-lag race window.)
                    if (yinF <= 0f || yinHeard(p, yinF)) { quiet(now); return }
                    // else: fall through with f = yinF (the slack string)
                } else {
                    val ref = if (spotOk && p.spot == m) p.spotHz else if (hintOk) p.hintHz else 0f
                    if (ref > 0f) f = pick(yinF, ref)
                    // else: a far-off reading (a slack string) falls back to YIN as before
                }
            } else {
                val cur = s.target
                val sustaining = !unlocked && s.hasReading && cur >= 0 && now - lastVoiced <= 150
                val newPluck = spotOk && p.spotFresh && p.spot != cur
                if (sustaining && !newPluck) {
                    // The string being tuned keeps the stage: measure it alone, whatever else rings.
                    if (hintOk) { f = pick(yinF, p.hintHz); spotIdx = cur }
                    else if (yinF > 0f && abs(Notes.cents(yinF, targetHz[cur])) < 80f) { f = yinF; spotIdx = cur }
                    else { quiet(now); return }   // no longer heard: let lastVoiced age so the pause rule can unlock and a new pluck can take over (held() here trapped the engine on the old string)
                } else if (spotOk) {
                    val sIdx = p.spot
                    val yinNear = if (yinF > 0f) Notes.nearestTarget(yinF, targetHz) else -1
                    val yinDist = if (yinNear >= 0) abs(Notes.cents(yinF, targetHz[yinNear])) else 9999f
                    if (yinNear == sIdx && yinDist < 80f) { f = pick(yinF, p.spotHz); spotIdx = sIdx; fresh = p.spotFresh }
                                        else if (yinF <= 0f || yinDist > 80f || p.spotFresh || ((p.heard shr yinNear) and 1) == 0) { f = p.spotHz; spotIdx = sIdx; fresh = p.spotFresh }
                    // otherwise YIN names a string the spotter also hears and no other string was just plucked: trust YIN
                } else if (!yinOk) { held(now); return }
            }
        } else if (!yinOk) { quiet(now); return }
        // A string that just started to ring louder is a new pluck even when the loudness jump was too small to notice.
        if (spotIdx >= 0 && fresh && s.hasReading && spotIdx != s.target && now - lastFreshSwitch > 400) {
            lastFreshSwitch = now; lastOnset = now; onsetAt = now; unlocked = true; unlockCand = -1; unlockCnt = 0
        }

        // Sound after a pause is a new note: unlock the string choice.
        if (now - lastVoiced > 150) { unlocked = true; unlockCand = -1; unlockCnt = 0; if (now - onsetAt > SETTLE_MS) onsetAt = now }
        if (now - onsetAt < SETTLE_MS) { s.live = false; lastVoiced = now; return }

        // The spotter hears a different string, but it is not a new pluck: the string being tuned keeps the stage.
        // quiet(), not held(): held() refreshed lastVoiced on every such frame, so the pause rule (now - lastVoiced > 150)
        // could never fire and the engine could never switch to the ringing string (SessionTest: 21 neverSwitched).
        // The display still keeps the old string (quiet holds the reading); only the unlock clock is allowed to age.
        if (spotIdx >= 0 && !unlocked && s.hasReading && s.target >= 0 && spotIdx != s.target && !fresh) { quiet(now); return }

        if (spotIdx < 0) {
            // While one note sustains (no fresh pluck) the pitch cannot suddenly leap by an octave, a fifth or any other
            // simple ratio of itself: that is the detector latching onto a sub-multiple or overtone as the note decays
            // or the room gets noisy. Such frames are dropped (as if silent), so the needle never flashes a wrong octave.
            // A reading that lands on a string of the tuning is a real string change and is never dropped.
            if (!unlocked && s.hasReading && lastHz > 0f && isHarmonicLeap(f, lastHz) && !(stringMode && onTarget(f))) { held(now); return }
            // Any other jump of more than ~2 semitones is accepted only when it persists.
            if (!unlocked && s.hasReading && lastHz > 0f && abs(Notes.cents(f, lastHz)) > JUMP_CENTS) {
                if (++jumpFrames < 4) { lastVoiced = now; return }
                medN = 0; medPos = 0; okFrames = 0; badFrames = 0
            }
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
                val near = if (spotIdx >= 0) spotIdx else Notes.nearestTarget(f, targetHz)
                val cur = s.target
                if (unlocked || !s.hasReading || cur < 0) {
                    // A fresh pluck (or the first sound): wait for two agreeing readings, so the transient of the
                    // attack cannot pick the wrong string, then switch at once without fighting the previous one.
                    if (near == unlockCand) unlockCnt++ else { unlockCand = near; unlockCnt = 1 }
                    if (unlockCnt < 2) { lastVoiced = now; return }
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
            if (s.target >= 0 && s.target < tuned.size) tuned[s.target] = false
        }
        if (a > 14f) {
            armed = true
            if (s.target >= 0 && s.target < tuned.size && a > 25f) tuned[s.target] = false
        }
    }

    /**
     * A voiced frame that is rejected for display (another string rings, an octave glitch): the string
     * is still sounding, so the pause and hold clocks must not age - but nothing new is shown.
     */
    private fun held(now: Long) {
        lastVoiced = now
        quiet(now)
    }

    /**
     * The chime mute just ended and the string is still ringing: exempt the mute interval from the pause
     * rule, so the next frame resumes without re-settle / re-lock. Called once from the activity when its
     * chime mute ends; a reference tone never calls it (its lock stays reset).
     */
    fun muteEnded(now: Long) {
        lastVoiced = now
        // The chime means this string is finished: the player's next move is another string, which may be plucked
        // while the finished one still rings. The string choice is free again, so the next string heard is followed
        // at once instead of the tuner staying on the green one.
        unlocked = true; unlockCand = -1; unlockCnt = 0
    }

    /**
     * A spotter-only frame (YIN clarity below the gate) is trusted only when the spotter claim is backed
     * up: (a) a real fresh pluck, (b) YIN still reporting (if unclearly) a frequency within 80 cents of
     * the spotter pitch, or (c) the string already on screen continuing - the spotter names it and the
     * hint agrees, or the hint sits within 80 cents of the on-screen target. Anything else is treated as
     * no pitch. SpotResult.score is not wired through PitchResult, so no minimum-margin gate is possible here yet.
     */
    private fun spotTrusted(p: PitchResult): Boolean {
        if (p.spotFresh) return true
        if (p.spotHz > 0f && p.freq > 0f && abs(Notes.cents(p.freq, p.spotHz)) < 80f) return true
        val cur = s.target
        if (s.hasReading && cur >= 0 && cur < targetHz.size) {
            if (p.spot == cur && p.spotHz > 0f && p.hintHz > 0f && abs(Notes.cents(p.hintHz, p.spotHz)) < 80f) return true
            if (p.hintHz > 0f && abs(Notes.cents(p.hintHz, targetHz[cur])) < 80f) return true
        }
        return false
    }

    /** True when YIN names a string the spotter really hears: nearest target within 80 cents, bit set in [p.heard]. */
    private fun yinHeard(p: PitchResult, f: Float): Boolean {
        if (f <= 0f) return false
        val near = Notes.nearestTarget(f, targetHz)
        return near >= 0 && abs(Notes.cents(f, targetHz[near])) < 80f && ((p.heard shr near) and 1) == 1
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

    /**
     * The finer YIN reading when it agrees with the spotter's (within 8 cents), otherwise the spotter's: with several
     * strings ringing, YIN sees one mixed waveform and can sit ten cents off, the spotter measures the string alone.
     */
    private fun pick(yinF: Float, ref: Float): Float =
        if (yinF > 0f && abs(Notes.cents(yinF, ref)) <= 8f) yinF else ref

    /** True when [f] is within 60 cents of one of the strings. */
    private fun onTarget(f: Float): Boolean {
        if (targetHz.isEmpty()) return false
        return abs(Notes.cents(f, targetHz[Notes.nearestTarget(f, targetHz)])) <= 60f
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










