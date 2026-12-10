// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.sin

/**
 * The donate button on the headstock: a coral guitar pick with a beating heart. [place] finds the biggest size
 * that fits between the pegs and strings; if none fits, nothing is drawn (the heart in the top bar remains).
 */
class SupportPick(private val face: Typeface, private val label: String) {

    private val bounds = RectF()
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    // unit pick: x in -1..1, y in 0..H
    private val body = Path().apply {
        moveTo(0f, 0f)
        cubicTo(0.62f, 0f, 1f, 0.16f, 1f, 0.55f)
        cubicTo(1f, 1.05f, 0.38f, H, 0f, H)
        cubicTo(-0.38f, H, -1f, 1.05f, -1f, 0.55f)
        cubicTo(-1f, 0.16f, -0.62f, 0f, 0f, 0f)
        close()
    }
    private val heart = Path().apply {
        moveTo(0f, 0.42f)
        cubicTo(-0.45f, 0.08f, -0.50f, -0.20f, -0.28f, -0.35f)
        cubicTo(-0.14f, -0.44f, -0.04f, -0.36f, 0f, -0.24f)
        cubicTo(0.04f, -0.36f, 0.14f, -0.44f, 0.28f, -0.35f)
        cubicTo(0.50f, -0.20f, 0.45f, 0.08f, 0f, 0.42f)
        close()
    }

    private var cx = 0f
    private var top = 0f
    private var a = 0f
    private var d = 1f

    val shown get() = a > 0f

    fun clear() { a = 0f; bounds.setEmpty() }

    /** [free] gives the clear half-width around [centerX] at a height; the pick must stay inside it. */
    fun place(centerX: Float, minY: Float, maxY: Float, density: Float, free: (Float) -> Float) {
        clear()
        d = density
        cx = centerX
        var half = 48f * d
        while (half >= 28f * d) {
            val height = half * H
            val slack = maxY - minY - height
            if (slack >= 0f) {
                // try the middle of the space first, then move outwards
                var step = 0f
                while (step <= slack / 2f) {
                    for (sign in intArrayOf(-1, 1)) {
                        val y = minY + slack / 2f + sign * step
                        if (fits(y, half, free)) {
                            a = half
                            top = y
                            bounds.set(cx - half, y, cx + half, y + height)
                            return
                        }
                    }
                    step += 3f * d
                }
            }
            half -= 2f * d
        }
    }

    private fun fits(y: Float, half: Float, free: (Float) -> Float): Boolean {
        for (i in PROFILE_Y.indices) {
            if (free(y + PROFILE_Y[i] * half) < PROFILE_X[i] * half + 3f * d) return false
        }
        return true
    }

    fun contains(x: Float, y: Float) = shown && bounds.contains(x, y)

    /** True during the short double beat that comes round every few seconds (the only time it needs redrawing). */
    fun beating(timeS: Float) = shown && timeS % PERIOD < BEAT

    fun draw(c: Canvas, pressed: Boolean, timeS: Float) {
        if (!shown) return
        val t = timeS % PERIOD
        val beat = if (t < BEAT) {
            val s = sin(t / BEAT * 2f * Math.PI.toFloat())
            s * s
        } else 0f
        val shadow = if (pressed) 1.5f * d else 4f * d

        c.save()
        c.translate(cx + shadow, top + shadow)
        c.scale(a, a)
        pFill.color = Palette.hardShadow
        c.drawPath(body, pFill)
        c.restore()

        c.save()
        c.translate(cx + (4f * d - shadow), top + (4f * d - shadow))
        c.scale(a, a)
        pFill.color = if (pressed) Palette.accentHi else Palette.accent
        c.drawPath(body, pFill)
        pLine.color = Palette.ink
        pLine.strokeWidth = 2.6f * d / a
        c.drawPath(body, pLine)
        // an inner rim, like the print on a real pick
        c.save()
        c.scale(0.84f, 0.84f, 0f, H * 0.45f)
        pLine.color = Palette.withAlpha(Palette.onAccent, 120)
        pLine.strokeWidth = 1.3f * d / a
        c.drawPath(body, pLine)
        c.restore()
        // the heart
        c.translate(0f, 0.52f)
        val k = 0.78f + 0.12f * beat
        c.scale(k, k)
        pFill.color = Palette.onAccent
        c.drawPath(heart, pFill)
        c.restore()

        pText.typeface = face
        pText.color = Palette.onAccent
        pText.textSize = a * 0.27f
        val w = pText.measureText(label)
        if (w > a * 1.3f) pText.textSize *= a * 1.3f / w
        val m = 4f * d - shadow
        c.drawText(label, cx + m, top + a * 1.40f + m, pText)
    }

    companion object {
        private const val H = 1.95f
        private const val PERIOD = 4f
        private const val BEAT = 0.7f
        // outline samples (height, half-width) in units of the pick's half-width
        private val PROFILE_Y = floatArrayOf(0.08f, 0.30f, 0.60f, 1.00f, 1.35f, 1.70f)
        private val PROFILE_X = floatArrayOf(0.70f, 0.93f, 1.00f, 0.86f, 0.62f, 0.30f)
    }
}
