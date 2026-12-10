// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

/**
 * Which strings a finger crosses while it slides over the neck, so even a fast strum sounds every string it passed
 * and in the order it met them. Pure maths (no Android), covered by a unit test.
 */
object Strum {

    /**
     * [xs] holds the horizontal position of each of the [n] strings at the finger's height (NaN = not reachable
     * there). The finger moved sideways from [from] to [to]. The indices of the strings it crossed are written to
     * [out], nearest to [from] first, and their count is returned. A string exactly under [from] is not counted
     * (it already sounded when the finger landed); one exactly under [to] is.
     */
    fun crossed(from: Float, to: Float, xs: FloatArray, n: Int, out: IntArray): Int {
        if (from == to) return 0
        val right = to > from
        var count = 0
        for (i in 0 until n) {
            val x = xs[i]
            val hit = if (right) x > from && x <= to else x < from && x >= to
            if (hit && count < out.size) out[count++] = i
        }
        // insertion sort by distance from the start: strings are few (at most 16)
        for (a in 1 until count) {
            val v = out[a]
            val dv = kotlin.math.abs(xs[v] - from)
            var b = a - 1
            while (b >= 0 && kotlin.math.abs(xs[out[b]] - from) > dv) { out[b + 1] = out[b]; b-- }
            out[b + 1] = v
        }
        return count
    }
}
