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
 *
 * Mains hum (50/60 Hz and harmonics) is removed by two stateful notch cascades, one on each stream, kept in
 * separate buffers (`clean`, `fullNotched`) so the shared signal stays raw for the spotter and the level meter.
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
        // 64-tap windowed-sinc (Hamming) low-pass, cutoff 4.2 kHz, unity DC gain (coefficients sum to 1.0).
        // The old 8-tap triangular FIR let through only about -10 dB at the 5512 Hz decimated Nyquist, so harmonics
        // above it folded back onto the note; this one is flat to 3 kHz, about -3.7 dB at 4 kHz, about -54 dB at
        // 5512 Hz and about -64 dB at 6 kHz. Cost is 16 multiply-adds per input sample, negligible next to YIN.
        private val FIR = floatArrayOf(
            0f, -0.000484816f, -0.000897106f, -0.001096013f, -0.000916207f, -0.000244038f, 0.000868081f, 0.002115627f,
            0.002961978f, 0.002806608f, 0.001270162f, -0.001514281f, -0.004757202f, -0.007143141f, -0.007263768f, -0.004241445f,
            0.001691588f, 0.008936474f, 0.014798358f, 0.016308736f, 0.011394515f, 0f, -0.015293964f, -0.029498778f,
            -0.036375446f, -0.030266131f, -0.008061179f, 0.029356794f, 0.076743382f, 0.125434935f, 0.165417467f, 0.187948808f,
            0.187948808f, 0.165417467f, 0.125434935f, 0.076743382f, 0.029356794f, -0.008061179f, -0.030266131f, -0.036375446f,
            -0.029498778f, -0.015293964f, 0f, 0.011394515f, 0.016308736f, 0.014798358f, 0.008936474f, 0.001691588f,
            -0.004241445f, -0.007263768f, -0.007143141f, -0.004757202f, -0.001514281f, 0.001270162f, 0.002806608f, 0.002961978f,
            0.002115627f, 0.000868081f, -0.000244038f, -0.000916207f, -0.001096013f, -0.000897106f, -0.000484816f, 0f
        )
        /** Mains-hum lines removed by the notch cascades (Hz). */
        private val HUM_HZ = floatArrayOf(50f, 60f, 100f, 120f, 150f, 180f)
        /** Notch Q per hum line. Coarse stream: low Q so the notch settles fast and pure hum is silent from 0.25 s.
         *  Full-rate stream: higher Q, sparing the partials of the note for the refine and the guard. */
        private val NOTCH_Q_COARSE = floatArrayOf(8f, 8f, 15f, 15f, 15f, 15f)
        private val NOTCH_Q_FULL = floatArrayOf(15f, 15f, 30f, 30f, 30f, 30f)
        /** Measured Hann-window (4096-point) response at [df] Hz from a spectral line: 1.0 on the line, 0.64 at 8.8 Hz,
         *  0.06 at 19 Hz, about 0.01 past 30 Hz. Interpolated linearly by [hannLeak]. */
        private val HANN_LEAK_DF = floatArrayOf(0f, 4f, 8f, 8.8f, 10f, 12f, 14f, 16f, 19f, 22f, 25f, 30f, 40f, 60f, 100f)
        private val HANN_LEAK_V = floatArrayOf(1f, 0.9141f, 0.6911f, 0.637f, 0.5537f, 0.4154f, 0.2871f, 0.1773f, 0.0576f, 0.0066f, 0.0265f, 0.0105f, 0.0052f, 0.0019f, 0.0003f)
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
    // Hum handling: two stateful 6-notch biquad cascades (one per hum line) run on the two streams in pushFloat.
    // `clean` is the hum-notched decimated signal YIN reads; `fullNotched` is the hum-notched full-rate signal the
    // refine and the sub-octave guard read. The shared `coarse` and `full` buffers are untouched (the spotter and
    // the level meter read them raw). A notch only attenuates near its line, unlike a least-squares fit, which would
    // strip the partials of the note that happen to sit near a hum line and bias the period by ~10 cents on bass B.
    private val clean = FloatArray(COARSE_N)
    private val fullNotched = FloatArray(FULL_N)
    private val coarseNotches = Array(HUM_HZ.size) { i -> notchStage(HUM_HZ[i], NOTCH_Q_COARSE[i], CSR) }
    private val fullNotches = Array(HUM_HZ.size) { i -> notchStage(HUM_HZ[i], NOTCH_Q_FULL[i], SR) }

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
                // 64-tap anti-alias FIR. Samples before the start of the buffer have no history and count as 0:
                // a push longer than the buffer would otherwise read full[-j] and crash (first sample, 64-tap reads).
                for (j in FIR.indices) if (p - j >= 0) y += FIR[j] * full[p - j]
                tmp[m++] = y
            }
        }
        total += cnt
        if (m > 0) {
            System.arraycopy(coarse, m, coarse, 0, COARSE_N - m)
            System.arraycopy(tmp, 0, coarse, COARSE_N - m, m)
            // Hum-notch the new decimated samples into the separate `clean` buffer YIN reads (tmp is reused as scratch).
            for (k in 0 until m) tmp[k] = notchCoarse(tmp[k])
            System.arraycopy(clean, m, clean, 0, COARSE_N - m)
            System.arraycopy(tmp, 0, clean, COARSE_N - m, m)
        }
        // Hum-notch the new full-rate samples into the separate `fullNotched` buffer the refine and the guard read.
        System.arraycopy(fullNotched, cnt, fullNotched, 0, FULL_N - cnt)
        for (i in 0 until cnt) fullNotched[FULL_N - cnt + i] = notchFull(full[base + i])
    }

    fun reset() {
        spotter.reset()
        full.fill(0f)
        coarse.fill(0f)
        total = 0
        clean.fill(0f)
        fullNotched.fill(0f)
        for (s in coarseNotches) s.reset()
        for (s in fullNotches) s.reset()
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
        // Level is the RAW coarse signal: the microphone really does hear mains hum, and the level meter must show it.
        var e = 0.0
        for (i in COARSE_N - W until COARSE_N) e += (coarse[i] * coarse[i]).toDouble()
        val rms = sqrt(e / W).toFloat()
        if (rms < gate) return PitchResult(0f, 0f, rms)

        val tauMin = max(2, (CSR / maxHz).toInt())
        val tauMax = min(COARSE_N - W - 2, ceil(CSR / minHz).toInt() + 2)
        if (tauMax <= tauMin + 2) return PitchResult(0f, 0f, rms)
        val base = COARSE_N - W - tauMax - 1

        // The YIN window comes from the hum-notched copy `clean`. Pure hum leaves only notch residue there; when its
        // RMS is below the gate there is no pitch to find, even though the raw level above is clearly audible.
        var e2 = 0.0
        for (i in base + tauMax until base + tauMax + W) e2 += (clean[i] * clean[i]).toDouble()
        if (sqrt(e2 / W).toFloat() < gate) return PitchResult(0f, 0f, rms)

        // 1. Difference function and cumulative mean normalised difference.
        cm[0] = 1f
        var running = 0f
        for (tau in 1..tauMax) {
            var s = 0f
            for (j in 0 until W) {
                val d = clean[base + j] - clean[base + j + tau]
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
            // Fallback clarity 0.72, exactly the engine bar (was 0.68): a note the first dip missed still reads.
            if (cm[mt] > 0.28f) return PitchResult(0f, 1f - cm[mt], rms)
            tau = mt
        }

        // 3. Octave-error guard: if a 2nd..6th of this period is also strongly periodic, the real period is the shorter one.
        // Every candidate is derived from the tau YIN found (tau0), never from a tau an earlier shrink already moved:
        // mutating tau inside the loop let a later k re-derive from the shrunken value and walk the period down wrongly.
        // A shrink now also needs the shorter period to be STRICTLY better, and the first accepted shrink wins.
        val tau0 = tau
        for (k in 2..6) {
            val c = (tau0 + k / 2) / k
            if (c < tauMin) break
            var m = c
            for (i in max(tauMin, c - 2)..min(tauMax - 1, c + 2)) if (cm[i] < cm[m]) m = i
            if (cm[m] < 0.22f && cm[m] < cm[tau0] - 0.03f) { tau = m; break }
        }
        // 3b. Missing-fundamental guard: phone microphones barely pick up a low E or A, so the 2nd harmonic can look like
        //     the whole note and the reading lands an octave high. Real energy half-way down (a sub-octave Goertzel bin
        //     that is a decent share of the candidate's own) plus a periodic signal at twice the lag means the real note is lower.
        tau = subOctaveGuard(tau, tauMax)
        if (tau < 1 || tau >= tauMax) return PitchResult(0f, 0f, rms)

        // 4. Parabolic interpolation on the coarse curve.
        val tauF = tau.toFloat() + parabola(cm[tau - 1], cm[tau], cm[tau + 1])
        val clarity = 1f - cm[tau]

        // 5. Refine on the full-rate signal, low-passed just above the third harmonic. The overtones of a real string
        //    are slightly sharp (inharmonicity); left in, they pull the period a few cents high. Filtered, the reading
        //    follows the fundamental like a pro tuner, and most of the room noise is gone too.
        // The raw signal is tried first: it is exact for clean notes (the notches bias clean bass by about 2 cents).
        // Only when its difference curve is flat (hum has swamped the note) is the hum-notched signal tried instead.
        val l0 = Math.round(tauF * DECIM)
        val lo = l0 - REFINE_HALF
        val hi = l0 + REFINE_HALF
        if (lo >= 2) {
            val f = refinePass(full, l0, lo, hi, tauF) ?: refinePass(fullNotched, l0, lo, hi, tauF)
            if (f != null) return PitchResult(f, clarity, rms)
        }
        return PitchResult(CSR / tauF, clarity, rms)
    }

    /**
     * One refine attempt on full-rate source [src]. Returns the refined frequency, or null when the difference
     * curve is flat, the best lag sits at an edge, or it disagrees with the coarse estimate (within ~1.5 semitone).
     * A flat curve (max/min below 1.5) carries no lag information: the best lag is a coin flip, so the caller falls
     * back to the coarse value or retries on the hum-notched signal.
     */
    private fun refinePass(src: FloatArray, l0: Int, lo: Int, hi: Int, tauF: Float): Float? {
        val w2 = min(4096, FULL_N - hi - 8)
        if (w2 < 1024) return null
        val b2 = FULL_N - w2 - hi - 1
        val warm = max(0, b2 - 1600)
        lowPass(warm, 3.2f * SR / l0, src)
        // Mains hum (50/60 Hz) and handling rumble sit just below the lowest guitar strings; a steep high-pass
        // under the fundamental removes them. Not used for bass strings, which are themselves that low: a 25 Hz
        // high-pass would phase-shift the bass fundamental itself and bias clean bass by about 1 cent.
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
        if (best <= lo || best >= hi) return null
        var cmin = Float.MAX_VALUE
        var cmax = 0f
        for (k in 0..hi - lo) {
            val v = diff2[k]
            if (v < cmin) cmin = v
            if (v > cmax) cmax = v
        }
        val contrast = if (cmin > 0f) cmax / cmin else Float.POSITIVE_INFINITY
        if (contrast < 1.5f) return null
        val lf = best + parabola(diff2[best - 1 - lo], diff2[best - lo], diff2[best + 1 - lo])
        if (abs(lf - tauF * DECIM) >= 0.09f * tauF * DECIM) return null
        return SR / lf
    }

    /**
     * 4th-order Butterworth low-pass (two identical biquads) of [src] from [from] to the end, into [lp].
     * The first few hundred samples only warm the filter up; the caller starts reading well after them.
     */
    private fun lowPass(from: Int, cutoff: Float, src: FloatArray = full) {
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
        val s = src[from]
        var x1 = s; var x2 = s; var y1 = s; var y2 = s   // stage 1: input x, output y
        var z1 = s; var z2 = s                           // stage 2: input y (history y1/y2 before update), output z
        for (i in from until FULL_N) {
            val x0 = src[i]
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
     * Only runs for candidates of 60 Hz and up.
     *
     * The old blanket veto (skip when the half frequency is within 12 Hz of 50/60 Hz) exempted candidates 76-144 Hz,
     * exactly the octave-up images of bass E1 (82.4 Hz) and A1 (110 Hz). Instead the hum is measured: the Goertzel bins
     * at the hum lines bound how much mains leakage can sit in the half-frequency bin (Hann-window response), and the
     * guard only fires on energy clearly past that bound. Note the 3rd harmonic is NOT far from every hum line (the
     * 3rd of E1 is 123.6 Hz, 3.6 Hz from the 120 Hz line; of B0 it is 92.6 Hz, 7.4 Hz from 100 Hz), so the second path
     * demands a strong 3rd harmonic AND reads all bins on the hum-notched signal, where the leakage is already gone.
     */
    private fun subOctaveGuard(tau: Int, tauMax: Int): Int {
        val f = CSR.toFloat() / tau
        val half = f * 0.5f
        val t2 = 2 * tau
        if (f < 60f || t2 + 3 > tauMax - 1) return tau
        var m = t2
        for (i in t2 - 3..t2 + 3) if (cm[i] < cm[m]) m = i
        if (cm[m] > 0.25f) return tau
        val aHalf = goertzel(half)
        val aFull = goertzel(f)
        if (aFull <= 0f) return tau
        // Bound the mains leakage into the half bin from the measured hum-line amplitudes times the Hann response
        // at each line distance from the half bin. Only energy past that bound counts as a real lower note.
        var leak = 0f
        for (h in HUM_HZ) leak += goertzel(h) * hannLeak(half - h)
        val a15 = goertzel(f * 1.5f)
        if (aHalf > leak + 0.10f * aFull && a15 > 0.25f * aFull) return m
        // When hum makes the half bin unreadable, a strong 3rd harmonic must speak for the lower note on its own:
        // a real lower note owns it (a3/a2 about 0.47-1.0), hum leakage alone gives only about 0.15.
        if (aHalf + leak > 0.10f * aFull && a15 > 0.45f * aFull) return m
        return tau
    }

    /** Hann-window response (linear interpolation of the measured table) at [df] Hz from a spectral line. */
    private fun hannLeak(df: Float): Float {
        val d = abs(df)
        if (d <= HANN_LEAK_DF[0]) return HANN_LEAK_V[0]
        val last = HANN_LEAK_DF.size - 1
        if (d >= HANN_LEAK_DF[last]) return HANN_LEAK_V[last]
        for (i in 0 until last) {
            if (d >= HANN_LEAK_DF[i] && d <= HANN_LEAK_DF[i + 1]) {
                val t = (d - HANN_LEAK_DF[i]) / (HANN_LEAK_DF[i + 1] - HANN_LEAK_DF[i])
                return HANN_LEAK_V[i] * (1f - t) + HANN_LEAK_V[i + 1] * t
            }
        }
        return HANN_LEAK_V[last]
    }

    /**
     * Hann-windowed Goertzel amplitude (arbitrary scale) of [freq] over the newest [GN] full-rate samples.
     * Reads the hum-notched signal: the guard must judge the partials of the note, not mains-hum leakage.
     */
    private fun goertzel(freq: Float): Float {
        val w = 2.0 * Math.PI * freq / SR
        val coeff = 2.0 * Math.cos(w)
        var s1 = 0.0
        var s2 = 0.0
        val start = FULL_N - GN
        for (i in 0 until GN) {
            val s = fullNotched[start + i] * hann[i] + coeff * s1 - s2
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

    /** One RBJ biquad notch (stateful): a deep, narrow cut at exactly one hum line, unity gain elsewhere. */
    private class NotchStage(val b0: Float, val b1: Float, val b2: Float, val a1: Float, val a2: Float) {
        var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
        fun run(x0: Float): Float {
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x0; y2 = y1; y1 = y0
            return y0
        }
        fun reset() { x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f }
    }

    /** RBJ biquad notch at [freq] Hz with quality [q] on a stream at [sr] Hz. */
    private fun notchStage(freq: Float, q: Float, sr: Int): NotchStage {
        val w = 2.0 * Math.PI * freq / sr
        val cw = Math.cos(w)
        val alpha = Math.sin(w) / (2.0 * q)
        val a0 = 1.0 + alpha
        return NotchStage(
            (1.0 / a0).toFloat(), (-2.0 * cw / a0).toFloat(), (1.0 / a0).toFloat(),
            (-2.0 * cw / a0).toFloat(), ((1.0 - alpha) / a0).toFloat()
        )
    }

    /** One sample through the coarse-stream notch cascade (50/60/100/120/150/180 Hz). */
    private fun notchCoarse(x: Float): Float {
        var y = x
        for (s in coarseNotches) y = s.run(y)
        return y
    }

    /** One sample through the full-rate notch cascade (50/60/100/120/150/180 Hz). */
    private fun notchFull(x: Float): Float {
        var y = x
        for (s in fullNotches) y = s.run(y)
        return y
    }
}




