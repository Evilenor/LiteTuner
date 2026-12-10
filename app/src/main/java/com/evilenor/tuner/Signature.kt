// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * The pencil's signature, "Made with (heart) by The Evilenor", written as ONE unbroken stroke: the pencil never leaves
 * the paper, the dot of the i, the bar of the t and the gaps between words are all part of the same line.
 *
 * The knots come from [SignatureData] (made offline by scripts/signature_gen.py); this class turns them into a smooth
 * line with a centripetal Catmull-Rom spline, the same one the generator previews with, and gives each point a
 * writing time so the pencil slows down on letters and hurries along the flourish between the two lines. Pure Kotlin
 * (no Android classes), so it is unit-tested; [PitchSheet] only draws it.
 *
 * Coordinates are in font units with y pointing DOWN, from (0, 0) to ([width], [height]).
 */
class Signature {

    val width: Float
    val height: Float
    /** The smoothed stroke. */
    val xs: FloatArray
    val ys: FloatArray
    val n: Int
    /** Sample indices where the heart starts and ends (the heart is filled once the pencil has passed it). */
    val heartFrom: Int
    val heartTo: Int
    /** Writing time (in cost units) at which the pencil reaches sample i; [total] at the last one. */
    val cost: FloatArray
    val total: Float
    /** Cost at which the heart is finished. */
    val heartDone: Float

    init {
        val knots = parse(SignatureData.KNOTS)
        val k = knots.size / 2
        width = SignatureData.WIDTH.toFloat() / SignatureData.RES
        height = SignatureData.HEIGHT.toFloat() / SignatureData.RES
        // y comes in pointing up
        val kx = FloatArray(k) { knots[it * 2] }
        val ky = FloatArray(k) { height - knots[it * 2 + 1] }

        // pass 1: how many samples each piece of the spline gets
        val pieces = IntArray(k - 1)
        var count = 1
        for (i in 0 until k - 1) {
            val seg = hypot((kx[i + 1] - kx[i]).toDouble(), (ky[i + 1] - ky[i]).toDouble())
            pieces[i] = maxOf(2, ceil(seg / STEP).toInt())
            count += pieces[i]
        }
        n = count
        xs = FloatArray(n)
        ys = FloatArray(n)
        val knotAt = IntArray(k)
        var o = 0
        for (i in 0 until k - 1) {
            knotAt[i] = o
            val m = pieces[i]
            // four points around the piece, the two ends mirrored so the line leaves the first knot and enters the last smoothly
            val p0x = if (i == 0) 2 * kx[0] - kx[1] else kx[i - 1]
            val p0y = if (i == 0) 2 * ky[0] - ky[1] else ky[i - 1]
            val p3x = if (i + 2 >= k) 2 * kx[k - 1] - kx[k - 2] else kx[i + 2]
            val p3y = if (i + 2 >= k) 2 * ky[k - 1] - ky[k - 2] else ky[i + 2]
            val t0 = 0.0
            val t1 = t0 + tj(p0x, p0y, kx[i], ky[i])
            val t2 = t1 + tj(kx[i], ky[i], kx[i + 1], ky[i + 1])
            val t3 = t2 + tj(kx[i + 1], ky[i + 1], p3x, p3y)
            for (s in 0 until m) {
                val t = t1 + (t2 - t1) * s / m
                val a1x = lerp(p0x, kx[i], t0, t1, t); val a1y = lerp(p0y, ky[i], t0, t1, t)
                val a2x = lerp(kx[i], kx[i + 1], t1, t2, t); val a2y = lerp(ky[i], ky[i + 1], t1, t2, t)
                val a3x = lerp(kx[i + 1], p3x, t2, t3, t); val a3y = lerp(ky[i + 1], p3y, t2, t3, t)
                val b1x = lerp(a1x, a2x, t0, t2, t); val b1y = lerp(a1y, a2y, t0, t2, t)
                val b2x = lerp(a2x, a3x, t1, t3, t); val b2y = lerp(a2y, a3y, t1, t3, t)
                xs[o] = lerp(b1x, b2x, t1, t2, t).toFloat()
                ys[o] = lerp(b1y, b2y, t1, t2, t).toFloat()
                o++
            }
        }
        knotAt[k - 1] = o
        xs[o] = kx[k - 1]
        ys[o] = ky[k - 1]
        heartFrom = knotAt[SignatureData.HEART_FROM.coerceIn(0, k - 1)]
        heartTo = knotAt[SignatureData.HEART_TO.coerceIn(0, k - 1)]
        val flourishTo = knotAt[SignatureData.LINE2.coerceIn(0, k - 1)]

        // writing time: slower on letters and the heart, faster along the flourish between the two lines
        cost = FloatArray(n)
        var c = 0f
        for (j in 1 until n) {
            val len = hypot((xs[j] - xs[j - 1]).toDouble(), (ys[j] - ys[j - 1]).toDouble()).toFloat()
            val speed = when {
                j in (heartFrom + 1)..heartTo -> HEART_SPEED
                j in (heartTo + 1)..flourishTo -> FLOURISH_SPEED
                else -> 1f
            }
            c += len / speed
            cost[j] = c
        }
        total = c
        heartDone = cost[heartTo]
    }

    /** Number of samples the pencil has fully passed after [c] cost units (0 at the very start). */
    fun countAt(c: Float): Int {
        if (c <= 0f) return 1
        if (c >= total) return n
        var lo = 0
        var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (cost[mid] <= c) lo = mid else hi = mid - 1
        }
        return lo + 1
    }

    /** Where the pencil tip is after [c] cost units, written to out[0] (x) and out[1] (y). */
    fun tipAt(c: Float, out: FloatArray) {
        val cnt = countAt(c)
        val i = cnt - 1
        if (i >= n - 1 || c <= 0f) { out[0] = xs[i]; out[1] = ys[i]; return }
        val span = cost[i + 1] - cost[i]
        val f = if (span > 1e-9f) ((c - cost[i]) / span).coerceIn(0f, 1f) else 0f
        out[0] = xs[i] + (xs[i + 1] - xs[i]) * f
        out[1] = ys[i] + (ys[i + 1] - ys[i]) * f
    }

    companion object {
        /** Spline sample spacing in font units (about 1.5 px on a phone). */
        private const val STEP = 0.03f
        private const val HEART_SPEED = 0.85f
        private const val FLOURISH_SPEED = 2.4f

        /** "x,y;x,y;..." in 1/RES of a font unit -> x0, y0, x1, y1, ... in font units. */
        fun parse(s: String): FloatArray {
            var pairs = 1
            for (ch in s) if (ch == ';') pairs++
            val out = FloatArray(pairs * 2)
            var o = 0
            var v = 0
            var neg = false
            for (ch in s) {
                when {
                    ch in '0'..'9' -> v = v * 10 + (ch - '0')
                    ch == '-' -> neg = true
                    else -> {   // ',' or ';' ends a number
                        out[o++] = (if (neg) -v else v).toFloat() / SignatureData.RES
                        v = 0; neg = false
                    }
                }
            }
            out[o] = (if (neg) -v else v).toFloat() / SignatureData.RES
            return out
        }

        private fun tj(ax: Float, ay: Float, bx: Float, by: Float): Double =
            maxOf(1e-4, sqrt(hypot((bx - ax).toDouble(), (by - ay).toDouble())))

        private fun lerp(a: Float, b: Float, ta: Double, tb: Double, t: Double): Double {
            if (tb == ta) return a.toDouble()
            val k = (t - ta) / (tb - ta)
            return a + (b - a) * k
        }

        private fun lerp(a: Double, b: Double, ta: Double, tb: Double, t: Double): Double {
            if (tb == ta) return a
            val k = (t - ta) / (tb - ta)
            return a + (b - a) * k
        }
    }
}
