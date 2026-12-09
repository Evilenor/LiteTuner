// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Which string, and how far off? One frame of the string spotter.
 * [idx] is the index of the string heard (-1 = none), [hz] the estimated fundamental of that string in Hz
 * (0 = none), [fresh] true while that string has just been plucked (its energy is rising), [score] 0..1 how much
 * of the heard string energy belongs to it. [hintHz] is the fundamental of the string being tuned (the hint), measured
 * on its own even when another string was chosen (0 = that string is not heard).
 */
class SpotResult(val idx: Int, val hz: Float, val fresh: Boolean, val score: Float, val hintHz: Float = 0f, val heard: Int = 0) {
    companion object { val NONE = SpotResult(-1, 0f, false, 0f) }
}

/**
 * Polyphony-proof string identification for a tuner that knows the tuning.
 *
 * A single-pitch detector (YIN) assumes one note. When a guitarist plucks string after string while the previous ones
 * still ring, the mix has no single period and YIN returns junk. The spotter instead looks at the spectrum: for every
 * string of the tuning it scores a comb of that string's first partials (searching +-100 cents of detune), notices which
 * string's energy is rising (the one just plucked), and then measures the exact frequency of that string alone with a
 * fine periodogram search on the full-rate signal. Strings that merely ring on do not disturb it.
 *
 * Pure Kotlin. Cost is one 2048-point FFT plus a ~16-step periodogram search per frame.
 */
class StringSpotter {

    companion object {
        private const val N = 2048                 // FFT size on the 11 025 Hz decimated signal
        private const val LOG2N = 11
        private const val CSR = PitchDetector.CSR
        private const val BIN_HZ = CSR.toFloat() / N
        private const val PARTIALS = 5
        private val WP = floatArrayOf(1.0f, 0.9f, 0.7f, 0.5f, 0.35f)
        private const val DMAX = 100             // cents searched either side of the nominal pitch (a string further off is left to YIN)
        private const val DSTEP = 5
        private const val HIST = 10
        private const val MAX_STRINGS = 16
        private const val PRESENCE = 7f          // strongest partial must stand this many times above the median spectrum level
        private val HUM_HZ = floatArrayOf(50f, 60f, 100f, 120f, 150f, 180f)   // mains lines, same as PitchDetector.HUM_HZ
    }

    private val win = FloatArray(N) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / (N - 1))).toFloat() }
    private val cosT = FloatArray(N / 2) { Math.cos(2.0 * Math.PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { Math.sin(2.0 * Math.PI * it / N).toFloat() }
    private val rev = IntArray(N).also { r ->
        for (i in 0 until N) { var x = i; var y = 0; for (b in 0 until LOG2N) { y = (y shl 1) or (x and 1); x = x shr 1 }; r[i] = y }
    }
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val mag = FloatArray(N / 2 + 2)
    private val sortTmp = FloatArray(300)
    private val sd = FloatArray(2 * (DMAX / DSTEP) + 1)
    private val sBest = FloatArray(MAX_STRINGS)
    private val sRaw = FloatArray(MAX_STRINGS)   // comb score before the presence / ghost tests (steady history, no flicker)
    private val dBest = FloatArray(MAX_STRINGS)
    private val partBest = IntArray(MAX_STRINGS)
    private val presMask = IntArray(MAX_STRINGS)
    private val cntArr = IntArray(MAX_STRINGS)
    private val freshRun = IntArray(MAX_STRINGS)
    private val posHz = Array(MAX_STRINGS) { FloatArray(PARTIALS) }
    private val ghost = BooleanArray(MAX_STRINGS)
    private val hist = Array(HIST) { FloatArray(MAX_STRINGS) }
    private var histPos = 0
    private var histFill = 0
    private val xw = FloatArray(8192)
    private val hann4k = FloatArray(4096) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / 4095)).toFloat() }
    private val hann8k = FloatArray(8192) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / 8191)).toFloat() }

    /** Forget the energy history (call on silence, so the next pluck counts as fresh). */
    fun reset() {
        for (h in hist) h.fill(0f)
        freshRun.fill(0)
        histPos = 0; histFill = 0
    }

    /**
     * [coarse] is the newest 2048 samples at 11 025 Hz, [full] the newest 8192 at 44.1 kHz. [targets] are the string
     * frequencies in Hz. [focus] >= 0 analyses only that string (manual mode); -1 considers every string (auto).
     */
    fun analyze(coarse: FloatArray, full: FloatArray, targets: FloatArray, focus: Int, hint: Int = -1): SpotResult {
        val ns = min(targets.size, MAX_STRINGS)
        if (ns == 0) return SpotResult.NONE
        spectrum(coarse)
        val floor = medianMag()
        if (floor <= 0f) return SpotResult.NONE

        val grid = 2 * (DMAX / DSTEP) + 1
        for (i in 0 until ns) {
            if (focus >= 0 && i != focus) { sBest[i] = 0f; sRaw[i] = 0f; continue }
            var best = 0f; var bd = 0; var bestPartMax = 0f
            val f0 = targets[i]
            for (g in 0 until grid) {
                val d = (g - grid / 2) * DSTEP
                val r = 2.0.pow(d / 1200.0).toFloat()
                var sum = 0f
                for (p in 1..PARTIALS) {
                    val f = p * f0 * r
                    if (f > 0.45f * CSR) break
                    sum += WP[p - 1] * magAt(f)
                }
                sd[g] = sum
                if (sum > best) { best = sum; bd = g }
            }
            // sub-grid detune by a parabola through the winning point
            var dOff = (bd - grid / 2) * DSTEP.toFloat()
            if (bd in 1 until grid - 1) {
                val a = sd[bd - 1]; val b = sd[bd]; val c = sd[bd + 1]
                val den = a - 2f * b + c
                if (abs(den) > 1e-9f) dOff += (0.5f * (a - c) / den).coerceIn(-1f, 1f) * DSTEP
            }
            dBest[i] = dOff
            sBest[i] = best
            sRaw[i] = best
            // strongest weighted partial at that detune (presence test and the partial used for the fine measurement)
            val r = 2.0.pow(dOff / 1200.0).toFloat()
            var pm = 1; var mx = 0f; var mask = 0; var cnt = 0; var strongest = 0f
            java.util.Arrays.fill(posHz[i], 0f)
            for (p in 1..PARTIALS) {
                val f = p * f0 * r
                if (f > 0.45f * CSR) break
                posHz[i][p - 1] = f
                val raw = magAt(f)
                val m = WP[p - 1] * raw
                if (m > mx) { mx = m; pm = p }
                if (raw >= 5f * floor) { mask = mask or (1 shl (p - 1)); cnt++ }
                if (raw > strongest) strongest = raw
            }
            partBest[i] = pm
            presMask[i] = mask
            cntArr[i] = cnt
            bestPartMax = mx
            // A string is only "heard" when at least two of its partials stand clear of the noise (or one very strongly).
            if (bestPartMax < PRESENCE * floor || !(cnt >= 2 || strongest >= 12f * floor)) sBest[i] = 0f
            // A real partial is a local spectral peak at the partial's TRUE frequency, the detune-shifted posHz, not
            // the nominal (partBest * f0): a string detuned +12 cents has its strongest partial ~0.65 bins off nominal,
            // so isPeak at nominal rejects a real string and a ghost whose partial sits on the real fundamental survives
            // (CI: 5 earlyWrongString failures). The shifted check is only unsafe when the detune search has snapped onto
            // a mains-hum line (D3 at 146.8 Hz pulled +37 cents onto the 150 Hz line, where isPeak is trivially true
            // because it IS the hum line): when the shifted peak sits within one FFT bin of a hum line (50/60/100/120/
            // 150/180 Hz, the lines the detector notches), fall back to the nominal check, where the hum line is a slope,
            // not a peak. A 1/f slope is not a peak either, so a hum-only signal still claims no string.
            if (sBest[i] > 0f) {
                val peakHz = posHz[i][partBest[i] - 1]
                val nearHum = HUM_HZ.any { abs(peakHz - it) < BIN_HZ }
                if (!isPeak(if (nearHum) partBest[i] * f0 else peakHz)) sBest[i] = 0f
            }
        }

        // Ghosts: a string whose audible partials are all explained by a louder string's partials (E2's 3rd and 4th partial
        // sit exactly on B3 and E4) is not really ringing.
        for (i in 0 until ns) {
            ghost[i] = false
            if (sBest[i] <= 0f) continue
            var any = false
            var allExplained = true
            for (p in 0 until PARTIALS) {
                if (presMask[i] and (1 shl p) == 0) continue
                any = true
                val fi = posHz[i][p]
                var expl = false
                for (j in 0 until ns) {
                    if (j == i || sBest[j] <= sBest[i]) continue
                    for (q in 0 until PARTIALS) {
                        val fj = posHz[j][q]
                        if (fj > 0f && abs(1731.234f * ln(fi / fj)) < 35f) { expl = true; break }
                    }
                    if (expl) break
                }
                if (!expl) { allExplained = false; break }
            }
            if (any && allExplained) ghost[i] = true
        }
        for (i in 0 until ns) if (ghost[i]) sBest[i] = 0f

        var smax = 0f
        var heardMask = 0
        for (i in 0 until ns) { if (sBest[i] > smax) smax = sBest[i]; if (sBest[i] > 0f) heardMask = heardMask or (1 shl i) }
        var chosen = -1
        var fresh = false
        if (smax > 0f) {
            var ssum = 0f
            for (i in 0 until ns) ssum += sBest[i]
            if (focus >= 0) {
                if (sBest[focus] > 0f) chosen = focus
            } else {
                // freshness: energy now compared with the quietest moment of the last ~190 ms
                // A new pluck: a string with a real comb (3+ partials) and a good share of the energy whose energy has at
                // least doubled and stays up for 3 frames. A thump or a coincidental partial does not last or qualify.
                var bestFresh = -1
                for (i in 0 until ns) {
                    var cand = false
                    if (sBest[i] >= 0.35f * smax && cntArr[i] >= 3) {
                        var minPrev = Float.MAX_VALUE
                        val cnt = min(histFill, HIST)
                        for (k in 0 until cnt) { val v = hist[k][i]; if (v < minPrev) minPrev = v }
                        if (cnt == 0) minPrev = 0f
                        cand = sRaw[i] >= 2.0f * minPrev + 1e-6f
                    }
                    freshRun[i] = if (cand) freshRun[i] + 1 else 0
                    if (freshRun[i] >= 3 && (bestFresh < 0 || sBest[i] > sBest[bestFresh])) bestFresh = i
                }
                if (bestFresh >= 0) { chosen = bestFresh; fresh = true }
                else { var bi = 0; for (i in 1 until ns) if (sBest[i] > sBest[bi]) bi = i; chosen = bi }
            }
            // remember this frame
            System.arraycopy(sRaw, 0, hist[histPos], 0, ns)
            for (i in ns until MAX_STRINGS) hist[histPos][i] = 0f
            histPos = (histPos + 1) % HIST
            if (histFill < HIST) histFill++
            if (chosen >= 0) {
                val hz = measure(full, targets[chosen], partBest[chosen], dBest[chosen])
                var hintHz = 0f
                if (hint in 0 until ns) {
                    hintHz = if (hint == chosen) hz else if (sBest[hint] > 0f) measure(full, targets[hint], partBest[hint], dBest[hint]) else 0f
                }
                if (hz > 0f) return SpotResult(chosen, hz, fresh, sBest[chosen] / ssum, hintHz, heardMask)
            }
        } else {
            freshRun.fill(0)
            System.arraycopy(sRaw, 0, hist[histPos], 0, ns)
            histPos = (histPos + 1) % HIST
            if (histFill < HIST) histFill++
        }
        return SpotResult.NONE
    }

    // ---------------------------------------------------------------------------------------------------------------

    private fun spectrum(coarse: FloatArray) {
        val base = coarse.size - N
        for (i in 0 until N) { re[rev[i]] = coarse[base + i] * win[i]; im[rev[i]] = 0f }
        var len = 2
        while (len <= N) {
            val half = len / 2
            val step = N / len
            var i = 0
            while (i < N) {
                var k = 0
                for (j in i until i + half) {
                    val wr = cosT[k]; val wi = -sinT[k]
                    val xr = re[j + half] * wr - im[j + half] * wi
                    val xi = re[j + half] * wi + im[j + half] * wr
                    re[j + half] = re[j] - xr; im[j + half] = im[j] - xi
                    re[j] += xr; im[j] += xi
                    k += step
                }
                i += len
            }
            len *= 2
        }
        for (k in 0..N / 2) mag[k] = sqrt(re[k] * re[k] + im[k] * im[k])
        mag[N / 2 + 1] = 0f
    }

    private fun medianMag(): Float {
        val lo = 8                              // ~43 Hz
        val hi = min(lo + sortTmp.size - 1, N / 2)
        val n = hi - lo + 1
        for (k in 0 until n) sortTmp[k] = mag[lo + k]
        java.util.Arrays.sort(sortTmp, 0, n)
        return sortTmp[n / 2]
    }

    private fun magAt(f: Float): Float {
        val pos = f / BIN_HZ
        val i0 = pos.toInt()
        if (i0 < 1 || i0 >= N / 2) return 0f
        val fr = pos - i0
        return mag[i0] * (1f - fr) + mag[i0 + 1] * fr
    }

    /** True when the spectrum has a local peak at [f] (magnitude there at least as large as one bin either side). */
    private fun isPeak(f: Float): Boolean {
        return magAt(f) >= magAt(f - BIN_HZ) && magAt(f) >= magAt(f + BIN_HZ)
    }

    /** Fine periodogram peak of partial [p] of the string, divided back down to the fundamental. 0 when unusable. */
    private fun measure(full: FloatArray, f0: Float, p: Int, detCents: Float): Float {
        val fp = p * f0 * 2.0.pow(detCents / 1200.0).toFloat()
        if (fp > 0.45f * PitchDetector.SR) return 0f
        val n = if (fp < 220f) 8192 else 4096
        val w = if (n == 8192) hann8k else hann4k
        val start = full.size - n
        for (i in 0 until n) xw[i] = full[start + i] * w[i]
        var a = fp * 2.0.pow(-40.0 / 1200.0)
        var b = fp * 2.0.pow(40.0 / 1200.0)
        val gr = 0.61803398875
        var c = b - gr * (b - a)
        var d = a + gr * (b - a)
        var fc = power(c, n)
        var fd = power(d, n)
        for (iter in 0 until 14) {
            if (fc > fd) { b = d; d = c; fd = fc; c = b - gr * (b - a); fc = power(c, n) }
            else { a = c; c = d; fc = fd; d = a + gr * (b - a); fd = power(d, n) }
        }
        val fm = 0.5 * (a + b)
        // fundamental from partial p: overtones of a stiff string run slightly sharp
        val bCoef = if (f0 < 190f) 4e-5 else 1e-4
        return (fm / (p * sqrt(1.0 + bCoef * p * p))).toFloat()
    }

    /** |DFT|^2 of the windowed samples [xw] at [freq] (Hz). */
    private fun power(freq: Double, n: Int): Double {
        val wd = 2.0 * Math.PI * freq / PitchDetector.SR
        val cd = Math.cos(wd); val sdl = Math.sin(wd)
        var c = 1.0; var s = 0.0
        var sr = 0.0; var si = 0.0
        for (i in 0 until n) {
            val x = xw[i].toDouble()
            sr += x * c; si += x * s
            val nc = c * cd - s * sdl
            s = s * cd + c * sdl
            c = nc
        }
        return sr * sr + si * si
    }
}








