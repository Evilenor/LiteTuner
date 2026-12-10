// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The signature is one unbroken pencil line: no jumps, the heart is in the right place, and time runs forward. */
class SignatureTest {
    private val sig = Signature()

    @Test fun parsesEveryKnotOfTheData() {
        val k = Signature.parse(SignatureData.KNOTS)
        assertEquals(0, k.size % 2)
        assertTrue("about 600 knots expected, got ${k.size / 2}", k.size / 2 in 400..900)
        // the data is 1/1000 of a font unit: nothing may be bigger than the sheet
        for (v in k) assertTrue(v in -0.5f..(sig.width + 0.5f).coerceAtLeast(sig.height + 0.5f))
    }

    @Test fun theLineStartsAtTheFirstKnotAndEndsAtTheLast() {
        val k = Signature.parse(SignatureData.KNOTS)
        val kn = k.size / 2
        assertEquals(k[0], sig.xs[0], 1e-4f)
        assertEquals(sig.height - k[1], sig.ys[0], 1e-4f)
        assertEquals(k[(kn - 1) * 2], sig.xs[sig.n - 1], 1e-4f)
        assertEquals(sig.height - k[(kn - 1) * 2 + 1], sig.ys[sig.n - 1], 1e-4f)
    }

    @Test fun thePencilNeverLeavesThePaper() {
        // a lifted pencil would show as one big jump between two neighbouring samples
        var worst = 0f
        for (i in 1 until sig.n) {
            val d = hypot((sig.xs[i] - sig.xs[i - 1]).toDouble(), (sig.ys[i] - sig.ys[i - 1]).toDouble()).toFloat()
            if (d > worst) worst = d
        }
        assertTrue("largest step $worst font units", worst < 0.12f)
    }

    @Test fun theWholeLineStaysInsideItsBox() {
        for (i in 0 until sig.n) {
            assertTrue("x ${sig.xs[i]} at $i", sig.xs[i] in -0.4f..(sig.width + 0.4f))
            assertTrue("y ${sig.ys[i]} at $i", sig.ys[i] in -0.4f..(sig.height + 0.4f))
        }
    }

    @Test fun enoughSamplesForASmoothLineButNotAWaste() {
        assertTrue("samples ${sig.n}", sig.n in 1500..9000)
    }

    @Test fun theHeartSitsAtTheEndOfTheFirstLine() {
        assertTrue(sig.heartFrom in 1 until sig.heartTo)
        assertTrue(sig.heartTo < sig.n - 1)
        var minX = Float.MAX_VALUE; var maxX = 0f; var minY = Float.MAX_VALUE; var maxY = 0f
        for (i in sig.heartFrom..sig.heartTo) {
            minX = minOf(minX, sig.xs[i]); maxX = maxOf(maxX, sig.xs[i])
            minY = minOf(minY, sig.ys[i]); maxY = maxOf(maxY, sig.ys[i])
        }
        val w = maxX - minX
        val h = maxY - minY
        assertTrue("heart ${w}x$h", w in 0.3f..1.2f && h in 0.3f..1.2f)
        // it follows "Made with", so it is in the right half of the line and in the upper half of the box
        assertTrue(minX > sig.width * 0.55f)
        assertTrue(maxY < sig.height * 0.6f)
    }

    @Test fun writingTimeOnlyMovesForward() {
        assertEquals(0f, sig.cost[0], 0f)
        for (i in 1 until sig.n) assertTrue("cost at $i", sig.cost[i] >= sig.cost[i - 1])
        assertEquals(sig.total, sig.cost[sig.n - 1], 1e-3f)
        assertTrue(sig.heartDone > 0f && sig.heartDone < sig.total)
    }

    @Test fun theFlourishBetweenTheTwoLinesIsWrittenFaster() {
        // the same distance takes less time on the flourish than on the letters
        val from = sig.heartTo
        var j = from
        var dist = 0f
        while (j < sig.n - 1 && dist < 2f) {
            dist += hypot((sig.xs[j + 1] - sig.xs[j]).toDouble(), (sig.ys[j + 1] - sig.ys[j]).toDouble()).toFloat()
            j++
        }
        val flourishTime = sig.cost[j] - sig.cost[from]
        assertTrue("flourish took $flourishTime for $dist units", flourishTime < dist * 0.8f)
    }

    @Test fun theTipFollowsTheLineFromStartToEnd() {
        val tip = FloatArray(2)
        sig.tipAt(0f, tip)
        assertEquals(sig.xs[0], tip[0], 1e-4f)
        assertEquals(sig.ys[0], tip[1], 1e-4f)
        sig.tipAt(sig.total, tip)
        assertEquals(sig.xs[sig.n - 1], tip[0], 1e-4f)
        assertEquals(sig.ys[sig.n - 1], tip[1], 1e-4f)
        sig.tipAt(sig.total * 10f, tip)
        assertEquals(sig.xs[sig.n - 1], tip[0], 1e-4f)
        // 400 steps through the writing: the tip never jumps
        var px = 0f; var py = 0f
        for (s in 0..400) {
            sig.tipAt(sig.total * s / 400f, tip)
            if (s > 0) {
                val d = hypot((tip[0] - px).toDouble(), (tip[1] - py).toDouble()).toFloat()
                assertTrue("tip jumped $d at step $s", d < 0.9f)
            }
            px = tip[0]; py = tip[1]
        }
    }

    @Test fun countAtMatchesTheCostTable() {
        assertEquals(1, sig.countAt(0f))
        assertEquals(sig.n, sig.countAt(sig.total))
        val mid = sig.n / 2
        val c = sig.cost[mid] + 1e-4f
        val cnt = sig.countAt(c)
        assertTrue(cnt - 1 >= mid)
        assertTrue(sig.cost[cnt - 1] <= c)
        if (cnt < sig.n) assertTrue(sig.cost[cnt] > c)
    }
}
