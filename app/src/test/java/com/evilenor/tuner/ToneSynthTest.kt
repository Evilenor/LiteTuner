// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.ToneSynth
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The reference tone is what people tune their ear to, so it has to be exactly the note: every partial of the
 * synthesised string must sit on a whole multiple of the target frequency. The pitch is measured on the sound itself
 * (a Hann-windowed spectrum peak, refined by a golden-section search), not recomputed from the synthesis formula.
 */
class ToneSynthTest {
    private val sr = ToneSynth.SR.toDouble()

    /** Frequency of the spectral peak near [near] Hz in the first 0.3 s of [pcm], after the 20 ms attack. */
    private fun peakHz(pcm: ShortArray, near: Double): Double {
        val i0 = (0.02 * sr).toInt()
        val n = (0.30 * sr).toInt()
        val x = DoubleArray(n) { pcm[i0 + it] / 32768.0 * (0.5 - 0.5 * cos(2.0 * PI * it / (n - 1))) }
        fun power(f: Double): Double {
            val w = 2.0 * PI * f / sr
            var re = 0.0
            var im = 0.0
            for (i in 0 until n) { re += x[i] * cos(w * i); im += x[i] * sin(w * i) }
            return re * re + im * im
        }
        var lo = near * 0.97
        var hi = near * 1.03
        val g = (sqrt(5.0) - 1.0) / 2.0
        var a = hi - g * (hi - lo)
        var b = lo + g * (hi - lo)
        var pa = power(a)
        var pb = power(b)
        repeat(50) {
            if (pa > pb) { hi = b; b = a; pb = pa; a = hi - g * (hi - lo); pa = power(a) }
            else { lo = a; a = b; pa = pb; b = lo + g * (hi - lo); pb = power(b) }
        }
        return (lo + hi) / 2.0
    }

    private fun cents(measured: Double, target: Double) = 1200.0 * ln(measured / target) / ln(2.0)

    @Test
    fun everyStandardGuitarStringSoundsExactlyOnPitch() {
        // E2 A2 D3 G3 B3 E4 at four reference pitches, the first two partials of each
        for (a4 in floatArrayOf(440f, 432f, 415.3f, 466f)) {
            for (midi in intArrayOf(40, 45, 50, 55, 59, 64)) {
                val f = Notes.freq(midi, a4).toDouble()
                val pcm = ToneSynth.render(f.toFloat())
                for (k in 1..2) {
                    val off = cents(peakHz(pcm, f * k), f * k)
                    assertTrue("midi $midi, A4 $a4, partial $k is ${"%.3f".format(off)} cents off", abs(off) < 0.5)
                }
            }
        }
    }

    @Test
    fun lowBassAndHighStringsAreOnPitchToo() {
        // bass B0 E1 A1, ukulele / violin A4 E5, and A5, by their second partial
        for (midi in intArrayOf(23, 28, 33, 69, 76, 81)) {
            val f = Notes.freq(midi, 440f).toDouble()
            val pcm = ToneSynth.render(f.toFloat())
            val off = cents(peakHz(pcm, f * 2), f * 2)
            assertTrue("midi $midi is ${"%.3f".format(off)} cents off", abs(off) < 0.5)
        }
    }

    @Test
    fun everyStringOfEveryInstrumentSoundsOnPitchInItsOwnVoice() {
        val done = HashSet<String>()
        for (inst in Instruments.all) {
            val voice = ToneSynth.Voice.of(inst.id)
            for (tuning in inst.tunings) for (midi in tuning.notes) {
                if (!done.add("$voice $midi")) continue
                val f = Notes.freq(midi, 440f).toDouble()
                val pcm = ToneSynth.render(f.toFloat(), voice)
                val off = cents(peakHz(pcm, f * 2), f * 2)
                assertTrue("${inst.id} midi $midi ($voice) is ${"%.3f".format(off)} cents off", abs(off) < 0.5)
                val peak = pcm.maxOf { abs(it.toInt()) }
                assertTrue("${inst.id} midi $midi ($voice) peaks at $peak", peak in 20000..32767)
            }
        }
    }

    @Test
    fun theSoundIsLoudButNeverClips() {
        for (midi in intArrayOf(23, 40, 64, 81)) {
            val pcm = ToneSynth.render(Notes.freq(midi, 440f))
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("midi $midi peaks at $peak", peak in 20000..32767)
            assertTrue("midi $midi is ${pcm.size} samples long", pcm.size in 57000..58000)
        }
    }
}
