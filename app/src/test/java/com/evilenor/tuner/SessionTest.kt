// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.PitchDetector
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Plays whole sessions through the real detector + engine: strings plucked one after another while the previous
 * ones still ring (as a guitarist does when tuning), manual mode, and a peg being turned slowly.
 */
class SessionTest {

    private class Snap(val t: Double, val has: Boolean, val live: Boolean, val target: Int, val cents: Float, val inTune: Boolean)

    private fun pluck(f0: Double, seed: Long, gain: Double, hp: Double, noiseRel: Double): Voice {
        val r = Random(seed)
        val wound = f0 < 200.0
        return Voice(
            f0 = f0, secs = 3.2, seed = seed,
            inharm = if (wound) 1e-5 + r.nextDouble() * 6e-5 else 3e-5 + r.nextDouble() * 1.2e-4,
            pickPos = 0.10 + r.nextDouble() * 0.10, tilt = 0.8 + r.nextDouble() * 0.7,
            glideCents = 4.0 + r.nextDouble() * 10.0, glideTau = 0.08 + r.nextDouble() * 0.10,
            micHp = hp, noise = gain * noiseRel, gain = gain,
            beat = r.nextDouble() * 0.4, decay1 = 0.3 + r.nextDouble() * 0.4
        )
    }

    /** Mixes plucks (string index, detune cents, start seconds, gain) into one signal. */
    private fun mix(freqs: DoubleArray, plucks: List<DoubleArray>, hp: Double, seed: Long): Pair<FloatArray, List<Double>> {
        val end = (plucks.last()[2] + 2.0)
        val n = (end * PitchDetector.SR).toInt()
        val out = FloatArray(n)
        val truths = ArrayList<Double>()
        for ((k, p) in plucks.withIndex()) {
            val f = freqs[p[0].toInt()] * 2.0.pow(p[1] / 1200.0)
            val v = pluck(f, seed * 100 + k, p[3], hp, 0.004)
            val x = v.render()
            truths.add(v.truthHz)
            val off = (p[2] * PitchDetector.SR).toInt()
            for (i in x.indices) if (off + i < n) out[off + i] += x[i]
        }
        for (i in out.indices) out[i] = out[i].coerceIn(-1f, 1f)
        return Pair(out, truths)
    }

    private fun run(sig: FloatArray, eng: TunerEngine, lo: Float, hi: Float, targets: FloatArray? = null, focus: Int = -1): List<Snap> {
        val det = PitchDetector().apply { this.targets = targets; this.focus = focus }
        val res = ArrayList<Snap>()
        var i = 0
        while (i < sig.size) {
            val n = min(1024, sig.size - i)
            det.pushFloats(sig.copyOfRange(i, i + n), n)
            i += n
            val t = i.toDouble() / PitchDetector.SR
            eng.update(det.detect(lo, hi), (t * 1000).toLong())
            det.hint = if (eng.s.hasReading) eng.s.target else -1
            val s = eng.s
            res.add(Snap(t, s.hasReading, s.live, s.target, s.cents, s.inTune))
        }
        return res
    }

    @Test
    fun sessionReport() {
        val sb = StringBuilder()
        val t = Instruments.find("guitar").tuning("standard")
        val freqs = DoubleArray(t.notes.size) { Notes.freq(t.notes[it], 440f).toDouble() }
        val range = Notes.searchRange(t.notes, 440f)
        val orders = listOf(listOf(0, 1, 2, 3, 4, 5), listOf(5, 4, 3, 2, 1, 0), listOf(0, 2, 4, 1, 3, 5), listOf(0, 0, 1, 1, 2, 2), listOf(3, 3, 3))
        var plucksTotal = 0; var bad = 0
        val slow = ArrayList<Double>()
        for (gap in doubleArrayOf(0.45, 0.7, 1.1)) for (hp in doubleArrayOf(0.0, 150.0)) for ((oi, order) in orders.withIndex()) {
            val rnd = Random((oi * 31 + (gap * 100).toInt() + hp.toInt()).toLong())
            var tt = 0.25
            val plucks = ArrayList<DoubleArray>()
            val dets = HashMap<Int, Double>()   // one string, one pitch
            for (idx in order) {
                plucks.add(doubleArrayOf(idx.toDouble(), dets.getOrPut(idx) { (rnd.nextDouble() * 2 - 1) * 18.0 }, tt, 0.25 * 10.0.pow((rnd.nextDouble() * 10 - 6) / 20.0)))
                tt += gap
            }
            val (sig, truths) = mix(freqs, plucks, hp, oi * 7L + 3)
            val eng = TunerEngine().apply { tuning = t; a4 = 440f; auto = true; pro = true }
            val snaps = run(sig, eng, range[0], range[1], FloatArray(t.notes.size) { Notes.freq(t.notes[it], 440f) })
            for ((k, p) in plucks.withIndex()) {
                val exp = p[0].toInt()
                val start = p[2]
                val nextStart = if (k + 1 < plucks.size) plucks[k + 1][2] else start + 1.5
                val trueC = Notes.cents(truths[k].toFloat(), freqs[exp].toFloat())
                var sw = -1.0
                var wrongAfter = 0; var frames = 0
                val errs = ArrayList<Double>()
                for (s in snaps) {
                    if (s.t < start || s.t > nextStart) continue
                    val good = s.has && s.target == exp
                    if (good && sw < 0) sw = s.t - start
                    if (sw >= 0 && s.t - start > sw + 0.1) { frames++; if (!good) wrongAfter++ }
                    if (good && s.t - start in 0.45..(nextStart - start)) errs.add(abs(s.cents - trueC).toDouble())
                }
                plucksTotal++
                val err = if (errs.isEmpty()) -1.0 else errs.average()
                val problems = ArrayList<String>()
                if (sw < 0) problems.add("neverSwitched") else if (sw > 0.40) problems.add("slowSwitch%.2f".format(sw))
                if (sw >= 0) slow.add(sw)
                if (wrongAfter > 1) problems.add("flicker($wrongAfter/$frames)")
                if (err > 3.0) problems.add("err%.1f".format(err))
                if (problems.isNotEmpty()) {
                    bad++
                    sb.append("SFAIL gap=%.2f hp=%.0f order=%s pluck#%d str=%d true=%.1f gain=%.2f sw=%.2f err=%.2f %s\n".format(gap, hp, order, k, exp, trueC, p[3], sw, err, problems))
                }
            }
        }
        slow.sort()
        sb.append("SESSION plucks=$plucksTotal bad=$bad switchP50=%.2f switchP95=%.2f\n".format(slow[slow.size / 2], slow[(slow.size * 0.95).toInt().coerceAtMost(slow.size - 1)]))
        java.io.File("build/report-session.txt").writeText(sb.toString())
        // Known limits: a pluck 8 dB quieter than the strings still ringing, with the microphone cutting the bass.
        org.junit.Assert.assertTrue("too many bad plucks ($bad of $plucksTotal):\n$sb", bad <= 10)
        org.junit.Assert.assertTrue("new string shown too slowly", slow[(slow.size * 0.95).toInt().coerceAtMost(slow.size - 1)] <= 0.40)
    }
}

