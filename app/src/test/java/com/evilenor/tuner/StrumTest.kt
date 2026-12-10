// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** A finger sliding over the neck must sound every string it crosses, once, in the order it meets them. */
class StrumTest {
    private val xs = floatArrayOf(100f, 140f, 180f, 220f, 260f, 300f)

    private fun run(from: Float, to: Float, strings: FloatArray = xs): List<Int> {
        val out = IntArray(16)
        val n = Strum.crossed(from, to, strings, strings.size, out)
        return out.take(n)
    }

    @Test fun slidingRightMeetsStringsLeftToRight() {
        assertEquals(listOf(1, 2, 3), run(120f, 230f))
    }

    @Test fun slidingLeftMeetsStringsRightToLeft() {
        assertEquals(listOf(4, 3, 2), run(280f, 170f))
    }

    @Test fun aFullStrumSoundsAllSixInOrder() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), run(50f, 350f))
        assertEquals(listOf(5, 4, 3, 2, 1, 0), run(350f, 50f))
    }

    @Test fun noMovementCrossesNothing() {
        assertEquals(emptyList<Int>(), run(180f, 180f))
    }

    @Test fun theStringUnderTheStartIsSkippedAndTheOneUnderTheEndCounts() {
        // landing exactly on a string already sounded it; moving off it must not sound it again
        assertEquals(listOf(3), run(180f, 220f))
        assertEquals(false, run(180f, 220f).contains(2))
        assertEquals(true, run(180f, 220f).contains(3))
    }

    @Test fun stringsOutsideTheSlideAreLeftAlone() {
        assertEquals(emptyList<Int>(), run(101f, 139f))
        assertEquals(emptyList<Int>(), run(310f, 400f))
    }

    @Test fun stringsNotReachableAtThisHeightAreIgnored() {
        val partial = floatArrayOf(100f, Float.NaN, 180f, Float.NaN, 260f, 300f)
        assertEquals(listOf(2, 4), run(150f, 270f, partial))
    }

    @Test fun unevenSpacingStillComesOutNearestFirst() {
        val flared = floatArrayOf(300f, 100f, 200f, 150f)
        // given out of index order: the result follows the finger, not the array
        assertArrayEquals(intArrayOf(1, 3, 2, 0), run(50f, 350f, flared).toIntArray())
    }
}
