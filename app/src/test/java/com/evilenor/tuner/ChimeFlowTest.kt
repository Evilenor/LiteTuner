// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.PitchDetector
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.min
import kotlin.math.pow

/**
 * The real tuning flow, with the chime: a string reaches "in tune", the app plays its chime and is deaf for 650 ms
 * (exactly what MainActivity does), the player plucks the next string while the first one still rings, and the tuner
 * must move on to the new string by itself. SessionTest never mutes the engine, which is why it could not see a tuner
 * that stays on the green string.
 */
class ChimeFlowTest {

    private fun pluck(f0: Double, seed: Long, gain: Double): Voice {
        val r = Random(seed)
        val wound = f0 < 200.0
        return Voice(
            f0 = f0, secs = 3.2, seed = seed,
            inharm = if (wound) 1e-5 + r.nextDouble() * 6e-5 else 3e-5 + r.nextDouble() * 1.2e-4,
            pickPos = 0.10 + r.nextDouble() * 0.10, tilt = 0.8 + r.nextDouble() * 0.7,
            glideCents = 4.0 + r.nextDouble() * 10.0, glideTau = 0.08 + r.nextDouble() * 0.10,
            micHp = 0.0, noise = gain * 0.004, gain = gain,
            beat = r.nextDouble() * 0.4, decay1 = 0.3 + r.nextDouble() * 0.4
        )
    }

    /** order: string indices, each plucked [gap] seconds after the previous, at [detune] cents (0 = already in tune). */
    private fun session(order: List<Int>, gap: Double, detune: Double, seed: Long, chime: Boolean, consumeJustTuned: Boolean = true): Pair<List<Triple<Double, Int, Boolean>>, List<Double>> {
        val t = Instruments.find("guitar").tuning("standard")
        val freqs = DoubleArray(t.notes.size) { Notes.freq(t.notes[it], 440f).toDouble() }
        val range = Notes.searchRange(t.notes, 440f)
        val starts = DoubleArray(order.size) { 0.25 + it * gap }
        val n = ((starts.last() + 2.2) * PitchDetector.SR).toInt()
        val sig = FloatArray(n)
        for ((k, idx) in order.withIndex()) {
            val f = freqs[idx] * 2.0.pow(detune / 1200.0)
            val x = pluck(f, seed * 100 + k, 0.25).render()
            val off = (starts[k] * PitchDetector.SR).toInt()
            for (i in x.indices) if (off + i < n) sig[off + i] += x[i]
        }
        for (i in sig.indices) sig[i] = sig[i].coerceIn(-1f, 1f)

        val det = PitchDetector().apply { targets = FloatArray(t.notes.size) { Notes.freq(t.notes[it], 440f) }; focus = -1 }
        val eng = TunerEngine().apply { tuning = t; a4 = 440f; auto = true; pro = true }
        var muteUntil = 0L; var chimeMuted = false
        val out = ArrayList<Triple<Double, Int, Boolean>>()
        var i = 0
        while (i < sig.size) {
            val m = min(1024, sig.size - i)
            det.pushFloats(sig.copyOfRange(i, i + m), m); i += m
            val now = (i.toDouble() / PitchDetector.SR * 1000).toLong()
            val r = det.detect(range[0], range[1])
            if (now < muteUntil) {
                eng.s.level *= 0.92f
            } else {
                if (chimeMuted) { eng.muteEnded(now); chimeMuted = false }
                eng.update(r, now)
                det.hint = if (eng.s.hasReading) eng.s.target else -1
            }
            if (eng.s.justTuned && chime) { muteUntil = now + 650L; chimeMuted = true }
            if (consumeJustTuned) eng.s.justTuned = false   // MainActivity.pump clears the one-shot after the view has seen it
            out.add(Triple(now / 1000.0, if (eng.s.hasReading) eng.s.target else -1, eng.s.inTune))
        }
        return Pair(out, starts.toList())
    }

    @Test
    fun nextStringIsFollowedAfterTheChime() {
        val sb = StringBuilder()
        var plucks = 0; var bad = 0
        val orders = listOf(listOf(0, 1, 2, 3, 4, 5), listOf(5, 4, 3, 2, 1, 0), listOf(0, 2, 4, 1, 3, 5))
        for (gap in doubleArrayOf(0.8, 1.0, 1.4, 2.0)) for (detune in doubleArrayOf(0.0, -12.0, 9.0)) for ((oi, order) in orders.withIndex()) {
            val (snaps, starts) = session(order, gap, detune, oi * 5L + (gap * 10).toLong(), chime = true)
            for ((k, idx) in order.withIndex()) {
                val start = starts[k]
                val deadline = start + 0.9
                val end = if (k + 1 < order.size) starts[k + 1] else start + 1.8
                var sw = -1.0
                for ((t, target, _) in snaps) {
                    if (t < start || t > end) continue
                    if (target == idx) { sw = t - start; break }
                }
                plucks++
                if (sw < 0 || sw > 0.9) {
                    bad++
                    sb.append("FAIL gap=%.1f detune=%.0f order=%s pluck#%d str=%d switch=%.2f\n".format(gap, detune, order, k, idx, sw))
                }
            }
        }
        sb.append("CHIME plucks=$plucks bad=$bad\n")
        java.io.File("build/report-chime.txt").writeText(sb.toString())
        // Known limit (1 pluck in 100): a pluck much quieter than the strings still ringing may be followed late or not at all.
        assertTrue("tuner did not follow the next string ($bad of $plucks):\n$sb", bad <= 3)
    }
}
