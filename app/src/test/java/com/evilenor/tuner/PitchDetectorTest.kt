// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.PitchDetector
import com.evilenor.tuner.audio.PitchResult
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * The detector is fed synthetic plucked strings (many harmonics, inharmonicity, decay, noise) at 44.1 kHz in the
 * same 1024-sample blocks the microphone delivers, and must land within a fraction of a cent.
 */
class PitchDetectorTest {

    private val sr = PitchDetector.SR

    /** A plucked string: harmonics with 1/k^1.2 amplitudes, a slightly stretched overtone series and per-harmonic decay. */
    private fun pluck(
        f: Float, secs: Float, fundamental: Float = 1f, noise: Float = 0f, seed: Long = 1, inharm: Double = 0.00012
    ): FloatArray {
        val n = (sr * secs).toInt()
        val out = FloatArray(n)
        val rnd = Random(seed)
        val phases = DoubleArray(12) { rnd.nextDouble() * 2 * PI }
        for (k in 1..12) {
            val fk = f * k * Math.sqrt(1.0 + inharm * k * k)
            if (fk > sr / 2.2) break
            var a = 1.0 / Math.pow(k.toDouble(), 1.2)
            if (k == 1) a *= fundamental
            val dec = 0.6 + 0.35 * k
            val w = 2 * PI * fk / sr
            for (i in 0 until n) out[i] += (a * exp(-dec * i / sr) * sin(w * i + phases[k - 1])).toFloat()
        }
        var peak = 0f
        for (v in out) peak = maxOf(peak, abs(v))
        for (i in 0 until n) out[i] = out[i] / peak * 0.5f + (if (noise > 0f) (rnd.nextGaussian() * noise).toFloat() else 0f)
        return out
    }

    /** Feeds [x] block by block and returns the readings after [skip] seconds (the attack). */
    private fun run(x: FloatArray, minHz: Float, maxHz: Float, skip: Float = 0.25f): List<PitchResult> {
        val d = PitchDetector()
        val res = ArrayList<PitchResult>()
        var i = 0
        while (i < x.size) {
            val n = minOf(1024, x.size - i)
            d.pushFloats(x.copyOfRange(i, i + n), n)
            i += n
            val r = d.detect(minHz, maxHz)
            if (i > sr * skip) res.add(r)
        }
        return res
    }

    /** Median cents error of the voiced readings against [ref], and the share of voiced readings. */
    private fun score(res: List<PitchResult>, ref: Float): Pair<Float, Float> {
        val voiced = res.filter { it.freq > 0f && it.clarity >= 0.72f }
        if (voiced.isEmpty()) return Pair(Float.MAX_VALUE, 0f)
        val errs = voiced.map { abs(Notes.cents(it.freq, ref)) }.sorted()
        return Pair(errs[errs.size / 2], voiced.size.toFloat() / res.size)
    }

    @Test
    fun everyStringOfEveryTuning() {
        for (inst in Instruments.all) for (t in inst.tunings) {
            if (t.isChromatic) continue
            val range = Notes.searchRange(t.notes, 440f)
            for (m in t.notes) {
                // The real string's partials are slightly sharp; the "true" pitch a tuner should report is the fundamental.
                val f = Notes.freq(m, 440f)
                val (err, share) = score(run(pluck(f, 1.2f), range[0], range[1]), f)
                val label = "${inst.id}/${t.id} ${Notes.name(m, false, false).let { it.letter + it.accidental + it.octave }}"
                assertTrue("$label voiced only ${share * 100}%", share > 0.9f)
                assertTrue("$label off by $err cents", err < 0.6f)
            }
        }
    }

    @Test
    fun detunedStringsAreMeasuredNotSnapped() {
        val e2 = Notes.freq(Notes.parse("E2"))
        for (c in floatArrayOf(-45f, -12.5f, -3f, 2f, 7.3f, 30f)) {
            val f = (e2 * Math.pow(2.0, c / 1200.0)).toFloat()
            val res = run(pluck(f, 1.2f), 60f, 700f)
            val (err, _) = score(res, f)
            assertTrue("E2 $c cents: error $err", err < 0.6f)
        }
    }

    @Test
    fun weakFundamentalIsNotReadAnOctaveUp() {
        // Phone microphones barely pick up a low E or a bass string: the fundamental is much quieter than the overtones.
        for (note in arrayOf("E2", "A2", "E1", "B0")) {
            val f = Notes.freq(Notes.parse(note))
            val res = run(pluck(f, 1.6f, fundamental = 0.15f), 24f, 400f, skip = 0.4f)
            val (err, share) = score(res, f)
            assertTrue("$note weak fundamental: error $err cents", err < 1f)
            assertTrue("$note weak fundamental: voiced ${share * 100}%", share > 0.8f)
        }
    }

    @Test
    fun veryWeakFundamentalOfLowStringsStillReadsTheRealNote() {
        // Cheaper phone microphones: the low E / A fundamental is about 15 dB below its own 2nd harmonic.
        for (note in arrayOf("E2", "A2", "D3")) {
            val f = Notes.freq(Notes.parse(note))
            val res = run(pluck(f, 1.6f, fundamental = 0.08f, noise = 0.003f, seed = 5), 60f, 700f, skip = 0.4f)
            val (err, share) = score(res, f)
            assertTrue("$note very weak fundamental: error $err cents", err < 1f)
            assertTrue("$note very weak fundamental: voiced ${share * 100}%", share > 0.7f)
        }
    }

    @Test
    fun noisyRoomStillReadsWithinACent() {
        for (note in arrayOf("E2", "D3", "B3", "E4", "A4", "E5")) {
            val f = Notes.freq(Notes.parse(note))
            val (err, share) = score(run(pluck(f, 1.2f, noise = 0.02f, seed = 7), 60f, 1400f), f)
            assertTrue("$note noisy: error $err", err < 1f)
            assertTrue("$note noisy: voiced ${share * 100}%", share > 0.8f)
        }
    }

    @Test
    fun mainsHumAndPhoneMicRolloffDoNotFoolIt() {
        // A phone on a charger picks up 50/60 Hz hum, and its microphone rolls off everything below ~100 Hz.
        val bad = ArrayList<String>()
        for (hum in doubleArrayOf(50.0, 60.0)) for (note in arrayOf("E2", "A2", "D3", "G3", "B3", "E4")) {
            val f = Notes.freq(Notes.parse(note))
            // Only the first ~0.9 s: later the plucked note has decayed below the hum itself, and a steady 60 Hz tone
            // inside the search range is, correctly, a pitch like any other. Hum must not fool it while the note is audible.
            val x = pluck(f, 0.9f, fundamental = 0.35f, noise = 0.004f, seed = 11)
            for (i in x.indices) {
                val t = i.toDouble() / sr
                x[i] += (0.03 * sin(2 * PI * hum * t) + 0.015 * sin(2 * PI * hum * 2 * t) + 0.008 * sin(2 * PI * hum * 3 * t)).toFloat()
            }
            val res = run(x, 60f, 1400f, skip = 0.4f)
            val (err, share) = score(res, f)
            val med = res.filter { it.freq > 0f }.map { it.freq }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
            if (err >= 2f || share <= 0.6f) bad.add("$note/${hum}Hz err=$err share=${share * 100}% medianHz=$med (true $f)")
        }
        assertTrue("hum failures: $bad", bad.isEmpty())
    }

    @Test
    fun silenceAndNoiseGiveNoPitch() {
        val quiet = FloatArray(sr) { 0f }
        assertTrue(run(quiet, 60f, 1400f).all { it.freq == 0f })
        val rnd = Random(3)
        val noise = FloatArray(sr) { (rnd.nextGaussian() * 0.1).toFloat() }
        val voiced = run(noise, 60f, 1400f).count { it.freq > 0f && it.clarity >= 0.72f }
        assertEquals("white noise must not look like a note", 0, voiced)
    }
}
