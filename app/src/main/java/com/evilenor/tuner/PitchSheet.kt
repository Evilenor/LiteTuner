// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * The top of the tuner: a sheet of graph paper on which a pencil draws the pitch as it happens, like the pen of a
 * strip-chart recorder. The paper slides to the left, the pencil stays at the right: sharp is up, flat is down, the
 * green band in the middle is "in tune". Squares of ten cents, a heavier line every five.
 *
 * Nothing is allocated while drawing: every path, paint and array is created once, the gradient at layout time.
 */
class PitchSheet(private val trace: PitchTrace, private val face: Typeface) {

    val rect = RectF()
    private var d = 1f
    private var radius = 0f
    private var penX = 0f
    private var midY = 0f
    private var halfY = 0f
    private var cell = 1f
    private var pxPerSec = 1f
    private var gridDt = 1f
    private val clip = Path()
    private val line = Path()
    private val rr = RectF()
    private val fm = Paint.FontMetrics()
    private var traceShader: Shader? = null

    private val hMinor = FloatArray(160)
    private val hMajor = FloatArray(40)
    private var hMinorN = 0
    private var hMajorN = 0
    private val vMinor = FloatArray(240)
    private val vMajor = FloatArray(64)

    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    // The pencil, in dp, tip at the origin and the body running along +x (rotated when drawn).
    private val pencilAll = Path().apply {
        moveTo(0f, 0f); lineTo(12f, -5f); lineTo(47f, -5f); lineTo(52f, -4f); lineTo(52f, 4f); lineTo(47f, 5f); lineTo(12f, 5f); close()
    }
    private val pencilWood = Path().apply { moveTo(0f, 0f); lineTo(12f, -5f); lineTo(12f, 5f); close() }
    private val pencilLead = Path().apply { moveTo(0f, 0f); lineTo(5.2f, -2.2f); lineTo(5.2f, 2.2f); close() }

    fun layout(l: Float, t: Float, r: Float, b: Float, density: Float) {
        d = density
        rect.set(l, t, r, b)
        radius = 18f * d
        val pad = 17f * d
        midY = (t + b) / 2f
        halfY = max(8f * d, (b - t) / 2f - pad)
        cell = halfY / 5f                                   // ten cents
        penX = r - 66f * d
        pxPerSec = (penX - l) / PitchTrace.SPAN_S
        gridDt = cell / pxPerSec                            // square cells
        clip.rewind()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)

        hMinorN = 0; hMajorN = 0
        var k = 0
        while (midY - k * cell >= t - 1f && k < 40) {
            val major = k == 0 || k % 5 == 0
            val y1 = midY - k * cell
            val y2 = midY + k * cell
            if (major) {
                hMajorN = addH(hMajor, hMajorN, l, r, y1)
                if (k > 0) hMajorN = addH(hMajor, hMajorN, l, r, y2)
            } else {
                hMinorN = addH(hMinor, hMinorN, l, r, y1)
                hMinorN = addH(hMinor, hMinorN, l, r, y2)
            }
            k++
        }
        traceShader = LinearGradient(
            l, 0f, penX, 0f,
            intArrayOf(Palette.withAlpha(Palette.pencil, 0), Palette.withAlpha(Palette.pencil, 255)),
            floatArrayOf(0.02f, 0.72f), Shader.TileMode.CLAMP
        )
    }

    private fun addH(a: FloatArray, n: Int, l: Float, r: Float, y: Float): Int {
        if (n + 4 > a.size) return n
        a[n] = l; a[n + 1] = y; a[n + 2] = r; a[n + 3] = y
        return n + 4
    }

    private fun centerY(): Float {
        pText.getFontMetrics(fm)
        return -(fm.ascent + fm.descent) / 2f
    }

    /**
     * [frac] pencil height (-1 flat .. 1 sharp), [goodMix] 0..1 how in tune, [ra] 0..1 how much of a reading there is,
     * [dev] colour of the current deviation, [tolCents] half-width of the green band, [flatLit]/[sharpLit] 0..1.
     */
    fun draw(c: Canvas, frac: Float, goodMix: Float, ra: Float, dev: Int, tolCents: Float, flatLit: Float, sharpLit: Float) {
        val l = rect.left; val t = rect.top; val r = rect.right; val b = rect.bottom

        // hard shadow, paper
        rr.set(l + 3f * d, t + 3f * d, r + 3f * d, b + 3f * d)
        pFill.color = Palette.hardShadow
        c.drawRoundRect(rr, radius, radius, pFill)
        pFill.color = Palette.paper
        c.drawRoundRect(rect, radius, radius, pFill)

        c.save()
        c.clipPath(clip)

        // graph paper: squares of ten cents, the paper slides under the pencil
        pStroke.shader = null
        pStroke.strokeWidth = 1f * d
        val tp = trace.paperT
        val jMin = ceil((tp - (penX - l) / pxPerSec) / gridDt).toInt()
        val jMax = floor((tp + (r - penX) / pxPerSec) / gridDt).toInt()
        var nMin = 0; var nMaj = 0
        for (j in jMin..jMax) {
            val x = penX - (tp - j * gridDt) * pxPerSec
            if (Math.floorMod(j, 5) == 0) {
                if (nMaj + 4 <= vMajor.size) { vMajor[nMaj] = x; vMajor[nMaj + 1] = t; vMajor[nMaj + 2] = x; vMajor[nMaj + 3] = b; nMaj += 4 }
            } else if (nMin + 4 <= vMinor.size) { vMinor[nMin] = x; vMinor[nMin + 1] = t; vMinor[nMin + 2] = x; vMinor[nMin + 3] = b; nMin += 4 }
        }
        pStroke.color = Palette.gridMinor
        c.drawLines(hMinor, 0, hMinorN, pStroke)
        c.drawLines(vMinor, 0, nMin, pStroke)
        pStroke.strokeWidth = 1.4f * d
        pStroke.color = Palette.gridMajor
        c.drawLines(hMajor, 0, hMajorN, pStroke)
        c.drawLines(vMajor, 0, nMaj, pStroke)

        // the in-tune band
        val bh = max(2.5f * d, tolCents / 50f * halfY)
        pFill.color = Palette.withAlpha(Palette.good, ((if (Palette.dark) 44 else 50) + goodMix * 70f).toInt())
        c.drawRect(l, midY - bh, r, midY + bh, pFill)
        pStroke.strokeWidth = 1.1f * d
        pStroke.color = Palette.withAlpha(Palette.good, 120)
        c.drawLine(l, midY - bh, r, midY - bh, pStroke)
        c.drawLine(l, midY + bh, r, midY + bh, pStroke)
        pStroke.strokeWidth = 1.8f * d
        pStroke.color = Palette.withAlpha(Palette.good, (150 + goodMix * 105f).toInt())
        c.drawLine(l, midY, r, midY, pStroke)

        // labels written on the paper: the string that was played, a check when it came in tune
        pText.typeface = face
        pText.textSize = 11.5f * d
        val ty = centerY()
        for (i in 0 until trace.eventCount) {
            val e = trace.eventAt(i)
            val x = penX - (tp - trace.eventT[e]) * pxPerSec
            val fade = ((x - l) / (46f * d)).coerceIn(0f, 1f)
            if (fade <= 0f || x > r) continue
            val good = trace.eventGood[e]
            val txt = trace.eventText[e] ?: continue
            pStroke.strokeWidth = 1f * d
            pStroke.color = Palette.withAlpha(if (good) Palette.good else Palette.textDim, (70f * fade).toInt())
            c.drawLine(x, t + 24f * d, x, b, pStroke)
            val tw = pText.measureText(txt) + 12f * d
            rr.set(x - tw / 2f, t + 7f * d, x + tw / 2f, t + 24f * d)
            pFill.color = Palette.withAlpha(if (good) Palette.good else Palette.surface, (255f * fade).toInt())
            c.drawRoundRect(rr, 8.5f * d, 8.5f * d, pFill)
            pStroke.strokeWidth = 1.3f * d
            pStroke.color = Palette.withAlpha(Palette.ink, (255f * fade).toInt())
            c.drawRoundRect(rr, 8.5f * d, 8.5f * d, pStroke)
            pText.color = Palette.withAlpha(if (good) 0xFF08281C.toInt() else Palette.text, (255f * fade).toInt())
            c.drawText(txt, x, t + 15.5f * d + ty, pText)
        }

        // the line the pencil has drawn
        line.rewind()
        var started = false
        var px = 0f; var py = 0f
        var gap = 0
        val reach = halfY
        for (i in 0 until trace.count) {
            val idx = trace.at(i)
            val v = trace.sampleV[idx]
            if (v.isNaN()) { gap++; continue }
            val x = penX - (tp - trace.sampleT[idx]) * pxPerSec
            if (x < l - 12f * d) { gap = 0; started = false; continue }
            val y = midY - v * reach
            if (!started || gap > PitchTrace.BRIDGE) {
                line.moveTo(x, y); started = true
            } else {
                line.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
            }
            px = x; py = y; gap = 0
        }
        if (started) {
            line.lineTo(px, py)
            pStroke.shader = traceShader
            pStroke.strokeWidth = 4.2f * d
            pStroke.alpha = 70
            c.drawPath(line, pStroke)
            pStroke.strokeWidth = 2.1f * d
            pStroke.alpha = 255
            c.drawPath(line, pStroke)
            pStroke.shader = null
            // the part inside the band turns green
            c.save()
            c.clipRect(l, midY - bh, r, midY + bh)
            pStroke.color = Palette.good
            pStroke.strokeWidth = 2.6f * d
            c.drawPath(line, pStroke)
            c.restore()
        }

        // sharp / flat marks
        pText.typeface = face
        pText.textSize = 21f * d
        val my = centerY()
        pText.color = Palette.mix(Palette.textDim, dev, sharpLit)
        c.drawText("\u266F", l + 18f * d, t + 38f * d + my, pText)
        pText.color = Palette.mix(Palette.textDim, dev, flatLit)
        c.drawText("\u266D", l + 18f * d, b - 22f * d + my, pText)

        drawPencil(c, midY - frac.coerceIn(-1f, 1f) * halfY, goodMix, ra)
        c.restore()

        pStroke.shader = null
        pStroke.strokeWidth = 2f * d
        pStroke.color = Palette.ink
        c.drawRoundRect(rect, radius, radius, pStroke)
    }

    private fun drawPencil(c: Canvas, tipY: Float, goodMix: Float, ra: Float) {
        val a = (150f + 105f * ra).toInt()
        val body = Palette.withAlpha(Palette.mix(Palette.accent, Palette.good, goodMix), a)
        c.save()
        c.translate(penX, tipY)
        c.rotate(-26f)
        c.scale(d, d)
        // shadow
        c.save()
        c.translate(2.4f, 2.4f)
        pFill.color = Palette.withAlpha(Palette.hardShadow, (120f * a / 255f).toInt())
        c.drawPath(pencilAll, pFill)
        c.restore()
        // wood, lead, body, ferrule, eraser
        pFill.color = Palette.withAlpha(Palette.wood0, a)
        c.drawPath(pencilWood, pFill)
        pFill.color = Palette.withAlpha(Palette.ink, a)
        c.drawPath(pencilLead, pFill)
        pFill.color = body
        c.drawRect(12f, -5f, 40f, 5f, pFill)
        pFill.color = Palette.withAlpha(Palette.metal, a)
        c.drawRect(40f, -5f, 46f, 5f, pFill)
        pFill.color = Palette.withAlpha(Palette.accentHi, a)
        c.drawRect(46f, -5f, 52f, 5f, pFill)
        pStroke.shader = null
        pStroke.strokeWidth = 1.3f
        pStroke.color = Palette.withAlpha(0xFFFFFFFF.toInt(), (70f * a / 255f).toInt())
        c.drawLine(13f, -2.2f, 39f, -2.2f, pStroke)
        pStroke.strokeWidth = 1.5f
        pStroke.color = Palette.withAlpha(Palette.ink, a)
        c.drawPath(pencilAll, pStroke)
        pStroke.strokeWidth = 1.1f
        c.drawLine(12f, -5f, 12f, 5f, pStroke)
        c.drawLine(40f, -5f, 40f, 5f, pStroke)
        c.drawLine(46f, -5f, 46f, 5f, pStroke)
        c.restore()
    }
}
