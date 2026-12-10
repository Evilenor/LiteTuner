// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.audio.PitchDetector
import com.evilenor.tuner.music.Instruments
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * Room noise with no guitar in it must never put a reading on the screen. The string spotter alone can still
 * claim a string on some frames (brown rumble: about two thirds of them, on the low strings), so this guards the
 * whole chain: detector, then engine. Pink, brown (traffic, air conditioning) and white noise at three levels.
 */
class NoiseRejectionTest {
    private val sr = PitchDetector.SR
    private val targets = floatArrayOf(82.41f, 110f, 146.83f, 196f, 246.94f, 329.63f)

    private fun pink(n: Int, seed: Long, peakTo: Float): FloatArray {
        val rnd = Random(seed); val g = DoubleArray(12); val out = FloatArray(n)
        var c = 0; var peak = 0.0
        for (i in 0 until n) {
            c++; var tz = 0; var cc = c
            while ((cc and 1) == 0 && tz < 11) { tz++; cc = cc shr 1 }
            g[tz] = rnd.nextGaussian(); val v = g.sum(); out[i] = v.toFloat(); peak = maxOf(peak, abs(v))
        }
        for (i in 0 until n) out[i] = (out[i] / peak * peakTo).toFloat()
        return out
    }

    private fun brown(n: Int, seed: Long, peakTo: Float): FloatArray {
        val rnd = Random(seed); val out = FloatArray(n); var v = 0.0; var peak = 0.0
        for (i in 0 until n) { v = (v + rnd.nextGaussian() * 0.02) * 0.9995; out[i] = v.toFloat(); peak = maxOf(peak, abs(v)) }
        for (i in 0 until n) out[i] = (out[i] / peak * peakTo).toFloat()
        return out
    }

    private fun white(n: Int, seed: Long, peakTo: Float): FloatArray {
        val rnd = Random(seed); val out = FloatArray(n)
        for (i in 0 until n) out[i] = (rnd.nextGaussian() * peakTo / 4.0).toFloat()
        return out
    }

    /** Frames (after the first half second) on which the engine shows a reading, for auto or manual mode. */
    private fun shownFrames(x: FloatArray, auto: Boolean): Int {
        val d = PitchDetector(); d.targets = targets
        val e = TunerEngine(); e.tuning = Instruments.find("guitar").tuning("standard"); e.auto = auto
        var i = 0; var shown = 0; var t = 0L
        while (i < x.size) {
            val n = minOf(1024, x.size - i)
            d.pushFloats(x.copyOfRange(i, i + n), n); i += n
            e.update(d.detect(24f, 1400f), t)
            if (i > sr / 2 && e.s.hasReading) shown++
            t += 23
        }
        return shown
    }

    @Test
    fun noiseNeverShowsAReading() {
        for (peak in floatArrayOf(0.5f, 0.05f, 0.005f)) for (seed in 1L..3L) {
            val kinds = listOf("pink" to pink(sr * 5, seed, peak), "brown" to brown(sr * 5, seed, peak), "white" to white(sr * 5, seed, peak))
            for ((name, x) in kinds) for (auto in listOf(true, false)) {
                assertEquals("$name noise peak=$peak seed=$seed auto=$auto must not show a reading", 0, shownFrames(x, auto))
            }
        }
    }
}
