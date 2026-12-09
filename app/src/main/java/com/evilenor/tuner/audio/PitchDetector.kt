// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.audio

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * One pitch reading. [freq] is 0 when there is no usable pitch (silence / noise / unclear tone),
 * but [level] (RMS 0..1) is always valid so the UI can show that it is listening.
 */
class PitchResult(
    val freq: Float, val clarity: Float, val level: Float,
    /** Tuner-aware extras (only when the detector knows the tuning): string heard, its fundamental, plucked just now. */
    val spot: Int = -1, val spotHz: Float = 0f, val spotFresh: Boolean = false,
    /** Fundamental of the string currently being tuned (the detector's hint), measured on its own; 0 = not heard. */
    val hintHz: Float = 0f,
    /** Bit mask of the strings the spotter really hears (bit i = string i). */
    val heard: Int = 0
)

/**
 * Two-stage YIN pitch detector, written for tiny CPU cost and sub-cent accuracy. Pure Kotlin (no Android classes).
 *
 *  1. The 44.1 kHz input is low-passed and decimated by 4 (11 025 Hz). YIN (difference function,
 *     cumulative mean normalisation, absolute threshold, sub-octave guard, parabolic interpolation)
 *     finds the period cheaply and robustly, even for a 31 Hz bass B string.
 *  2. The coarse period is then refined on the original 44.1 kHz signal by searching a few lags around it
 *     over a long window and interpolating the minimum. This gives a fraction-of-a-cent resolution.
 */
class PitchDetector {

    companion object {
        const val SR = 44100
        const val DECIM = 4
        const val CSR = SR / DECIM
        const val FULL_N = 8192
        const val COARSE_N = 2048
        private const val W = 1024          // YIN integration window (coarse samples)
        private const val THRESH = 0.15f
        private const val REFINE_HALF = 8   // refine search: +/- this many 44.1 kHz samples
        private const val GN = 4096         // Goertzel window (44.1 kHz samples)
        private val hann = FloatArray(GN) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / (GN - 1))).toFloat() }
        private val FIR = floatArrayOf(1f / 20, 2f / 20, 3f / 20, 4f / 20, 4f / 20, 3f / 20, 2f / 20, 1f / 20)
    }

    /** Frequencies of the strings being tuned (Hz), or null for chromatic mode. Enables the polyphony-proof string spotter. */
    @Volatile var targets: FloatArray? = null
    /** String index to analyse alone (manual mode), or -1 to consider every string (auto mode). */
    @Volatile var focus = -1
    /** String the user is tuning right now (-1 none): its pitch is measured on its own, whatever else still rings. */
    @Volatile var hint = -1
    private val spotter = StringSpotter()

    /** RMS (of the low-passed signal) below which nothing is analysed. */
    @Volatile var gate = 0.0008f

    private val full = FloatArray(FULL_N)
    private val lp = FloatArray(FULL_N)
    private val coarse = FloatArray(COARSE_N)
    private val tmp = FloatArray(FULL_N / DECIM + 2)
    private val diff = FloatArray(COARSE_N)
    private val cm = FloatArray(COARSE_N)
    private val diff2 = FloatArray(2 * REFINE_HALF + 3)
    private var total = 0L

    /** Appends [n] new 16-bit samples (44.1 kHz mono). */
    fun push(src: ShortArray, n: Int) {
        var cnt = n
        var off = 0
        if (cnt > FULL_N) { off = cnt - FULL_N; cnt = FULL_N }
        if (cnt <= 0) return
        System.arraycopy(full, cnt, full, 0, FULL_N - cnt)
        val base = FULL_N - cnt
        val k = 1f / 32768f
        for (i in 0 until cnt) full[base + i] = src[off + i] * k
        pushFloat(base, cnt)
    }

    /** Same as [push] for float samples in -1..1 (used by tests). */
    fun pushFloats(src: FloatArray, n: Int) {
        var cnt = n
        var off = 0
        if (cnt > FULL_N) { off = cnt - FULL_N; cnt = FULL_N }
        if (cnt <= 0) return
        System.arraycopy(full, cnt, full, 0, FULL_N - cnt)
        val base = FULL_N - cnt
        System.arraycopy(src, off, full, base, cnt)
        pushFloat(base, cnt)
    }

    private fun pushFloat(base: Int, cnt: Int) {
        var m = 0
        for (i in 0 until cnt) {
            if (((total + i) and 3L) == 0L) {
                val p = base + i
                var y = 0f
                for (j in 0 until 8) y += FIR[j] * full[p - j]
                tmp[m++] = y
            }
        }
        total += cnt
        if (m > 0) {
            System.arraycopy(coarse, m, coarse, 0, COARSE_N - m)
            System.arraycopy(tmp, 0, coarse, COARSE_N - m, m)
        }
    }

    fun reset() {
        spotter.reset()
        full.fill(0f)
        coarse.fill(0f)
        total = 0
    }

    /** Analyses the newest audio. [minHz]/[maxHz] bound the search (smaller range = faster and fewer octave errors). */
    fun detect(minHz: Float, maxHz: Float): PitchResult {
        val y = yin(minHz, maxHz)
        val tg = targets
        if (tg == null || tg.isEmpty()) return y
        if (y.level < gate) { spotter.reset(); return y }
        val sp = spotter.analyze(coarse, full, tg, focus, hint)
        return if (sp.idx < 0) y else PitchResult(y.freq, y.clarity, y.level, sp.idx, sp.hz, sp.fresh, sp.hintHz, sp.heard)
    }

    private fun yin(minHz: Float, maxHz: Float): PitchResult {
        var e = 0.0
        for (i in COARSE_N - W until COARSE_N) e += (coarse[i] * coarse[i]).toDouble()
        val rms = sqrt(e / W).toFloat()
        if (rms < gate) return PitchResult(0f, 0f, rms)

        val tauMin = max(2, (CSR / maxHz).toInt())
        val tauMax = min(COARSE_N - W - 2, ceil(CSR / minHz).toInt() + 2)
        if (tauMax <= tauMin + 2) return PitchResult(0f, 0f, rms)
        val base = COARSE_N - W - tauMax - 1

        // 1. Difference function and cumulative mean normalised difference.
        cm[0] = 1f
        var running = 0f
        for (tau in 1..tauMax) {
            var s = 0f
            for (j in 0 until W) {
                val d = coarse[base + j] - coarse[base + j + tau]
                s += d * d
            }
            diff[tau] = s
            running += s
            cm[tau] = if (running > 0f) s * tau / running else 1f
        }

        // 2. First dip below the threshold, followed down to its local minimum.
        var tau = -1
        var t = tauMin
        while (t <= tauMax - 1) {
            if (cm[t] < THRESH) {
                while (t + 1 <= tauMax - 1 && cm[t + 1] < cm[t]) t++
                tau = t
                break
            }
            t++
        }
        if (tau < 0) {
            var mt = tauMin
            for (i in tauMin..tauMax - 1) if (cm[i] < cm[mt]) mt = i
            if (cm[mt] > 0.32f) return PitchResult(0f, 1f - cm[mt], rms)
            tau = mt
        }

        // 3. Octave-error guard: if a 2nd..6th of this period is also strongly periodic, the real period is the shorter one.
        for (k in 2..6) {
            val c = (tau + k / 2) / k
            if (c < tauMin) break
            var m = c
            for (i in max(tauMin, c - 2)..min(tauMax - 1, c + 2)) if (cm[i] < cm[m]) m = i
            if (cm[m] < 0.22f && cm[m] < cm[tau] + 0.12f) tau = m
        }
        // 3b. Missing-fundamental guard: phone microphones barely pick up a low E or A, so the 2nd harmonic can look like
        //     the whole note and the reading lands an octave high. Real energy half-way down (a sub-octave Goertzel bin
        //     that is a decent share of the candidate's own) plus a periodic signal at twice the lag means the real note is lower.
        tau = subOctaveGuard(tau, tauMax)
        if (tau < 1 || tau >= tauMax) return PitchResult(0f, 0f, rms)

        // 4. Parabolic interpolation on the coarse curve.
        val tauF = tau.toFloat() + parabola(cm[tau - 1], cm[tau], cm[tau + 1])
        val clarity = 1f - cm[tau]

        // 5. Refine on the full-rate signal, low-passed just above the third harmonic. A real string's overtones are
        //    slightly sharp (inharmonicity); left in, they pull the period a few cents high. Filtered, the reading
        //    follows the fundamental like a pro tuner, and most of the room noise is gone too.
        val l0 = Math.round(tauF * DECIM)
        val lo = l0 - REFINE_HALF
        val hi = l0 + REFINE_HALF
        if (lo >= 2) {
            val w2 = min(4096, FULL_N - hi - 8)
            if (w2 >= 1024) {
                val b2 = FULL_N - w2 - hi - 1
                val warm = max(0, b2 - 1600)
                lowPass(warm, 3.2f * SR / l0)
                // Mains hum (50/60 Hz) and handling rumble sit just below the lowest guitar strings; a steep high-pass
                // under the fundamental removes them. Not used for bass strings, which are themselves that low.
                if (SR.toFloat() / l0 >= 65f) highPass(warm, 0.85f * SR / l0)
                val x = lp
                var best = lo
                for (l in lo..hi) {
                    var s = 0f
                    for (j in 0 until w2) {
                        val d = x[b2 + j] - x[b2 + j + l]
                        s += d * d
                    }
                    diff2[l - lo] = s
                    if (s < diff2[best - lo]) best = l
                }
                if (best > lo && best < hi) {
                    val lf = best + parabola(diff2[best - 1 - lo], diff2[best - lo], diff2[best + 1 - lo])
                    val f = SR / lf
                    // Only trust the refinement when it agrees with the coarse estimate (within ~1.5 semitone).
                    if (abs(lf - tauF * DECIM) < 0.09f * tauF * DECIM) return PitchResult(f, clarity, rms)
                }
            }
        }
        return PitchResult(CSR / tauF, clarity, rms)
    }

    /**
     * 4th-order Butterworth low-pass (two identical biquads) of [full] from [from] to the end, into [lp].
     * The first few hundred samples only warm the filter up; the caller starts reading well after them.
     */
    private fun lowPass(from: Int, cutoff: Float) {
        val fc = cutoff.coerceIn(60f, 0.42f * SR)
        val w = (2.0 * Math.PI * fc / SR)
        val cw = Math.cos(w)
        val alpha = Math.sin(w) / (2.0 * 0.70710678)
        val a0 = 1.0 + alpha
        val b0 = ((1.0 - cw) / 2.0 / a0).toFloat()
        val b1 = ((1.0 - cw) / a0).toFloat()
        val a1 = (-2.0 * cw / a0).toFloat()
        val a2 = ((1.0 - alpha) / a0).toFloat()
        // Both stages start settled at the first sample's value (unity DC gain), so there is no step transient.
        val s = full[from]
        var x1 = s; var x2 = s; var y1 = s; var y2 = s   // stage 1: input x, output y
        var z1 = s; var z2 = s                           // stage 2: input y (history y1/y2 before update), output z
        for (i in from until FULL_N) {
            val x0 = full[i]
            val y0 = b0 * x0 + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2
            val z0 = b0 * y0 + b1 * y1 + b0 * y2 - a1 * z1 - a2 * z2
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
            z2 = z1; z1 = z0
            lp[i] = z0
        }
    }

    /** 4th-order Butterworth high-pass (two identical biquads) applied in place to [lp] from [from] to the end. */
    private fun highPass(from: Int, cutoff: Float) {
        val fc = cutoff.coerceIn(15f, 0.2f * SR)
        val w = (2.0 * Math.PI * fc / SR)
        val cw = Math.cos(w)
        val alpha = Math.sin(w) / (2.0 * 0.70710678)
        val a0 = 1.0 + alpha
        val b0 = ((1.0 + cw) / 2.0 / a0).toFloat()
        val b1 = (-(1.0 + cw) / a0).toFloat()
        val a1 = (-2.0 * cw / a0).toFloat()
        val a2 = ((1.0 - alpha) / a0).toFloat()
        // The input is settled at its first value; a high-pass of a constant is zero, so the output states start at zero.
        val s = lp[from]
        var x1 = s; var x2 = s; var y1 = 0f; var y2 = 0f
        var z1 = 0f; var z2 = 0f
        for (i in from until FULL_N) {
            val x0 = lp[i]
            val y0 = b0 * x0 + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2
            val z0 = b0 * y0 + b1 * y1 + b0 * y2 - a1 * z1 - a2 * z2
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
            z2 = z1; z1 = z0
            lp[i] = z0
        }
    }

    /**
     * Returns the lag of the note one octave below [tau] when the signal really contains it, otherwise [tau].
     * Only runs for candidates of 60 Hz and up whose half-frequency is clear of mains hum (50/60 Hz).
     */
    private fun subOctaveGuard(tau: Int, tauMax: Int): Int {
        val f = CSR.toFloat() / tau
        val half = f * 0.5f
        val t2 = 2 * tau
        if (f < 60f || t2 + 3 > tauMax - 1) return tau
        if (abs(half - 50f) < 12f || abs(half - 60f) < 12f) return tau
        var m = t2
        for (i in t2 - 3..t2 + 3) if (cm[i] < cm[m]) m = i
        if (cm[m] > 0.25f) return tau
        val aHalf = goertzel(half)
        val aFull = goertzel(f)
        if (aFull <= 0f || aHalf <= 0.10f * aFull) return tau
        // Hum and rumble can put a bin of energy at f/2 too. A genuine note an octave lower also owns the harmonic
        // half-way between f and 2f (its 3rd), which a stray hum line never accompanies.
        return if (goertzel(f * 1.5f) > 0.25f * aFull) m else tau
    }

    /** Hann-windowed Goertzel amplitude (arbitrary scale) of [freq] over the newest [GN] full-rate samples. */
    private fun goertzel(freq: Float): Float {
        val w = 2.0 * Math.PI * freq / SR
        val coeff = 2.0 * Math.cos(w)
        var s1 = 0.0
        var s2 = 0.0
        val start = FULL_N - GN
        for (i in 0 until GN) {
            val s = full[start + i] * hann[i] + coeff * s1 - s2
            s2 = s1
            s1 = s
        }
        val p = s1 * s1 + s2 * s2 - coeff * s1 * s2
        return sqrt(max(0.0, p)).toFloat()
    }

    /** Offset (-1..1) of the vertex of the parabola through three equally spaced points. */
    private fun parabola(a: Float, b: Float, c: Float): Float {
        val den = a - 2f * b + c
        if (abs(den) < 1e-12f) return 0f
        return (0.5f * (a - c) / den).coerceIn(-1f, 1f)
    }
}




