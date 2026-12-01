// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import com.evilenor.tuner.music.NoteName
import com.evilenor.tuner.music.Notes
import com.evilenor.tuner.music.Tuning
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The whole tuner screen in ONE view, drawn straight on the Canvas: a glowing arc meter with the big note in
 * the middle, the guitar headstock (or a row of pegs) with a button per string, and a few chips.
 * No layouts to inflate, no bitmaps, nothing allocated while drawing, which is what keeps LiteTuner light and quick.
 */
class TunerView(ctx: Context) : View(ctx) {

    interface Host {
        fun onSettings()
        fun onDonate()
        fun onPickTuning()
        fun onPickA4()
        fun onToggleAuto()
        fun onString(index: Int)
        fun onMicTap()
    }

    var host: Host? = null
    var engine: TunerEngine = TunerEngine()

    // ---- what to show (set by the activity, any change re-lays-out) ----
    var tuning: Tuning? = null
        set(v) { field = v; dirty() }
    var tuningLabel = ""
        set(v) { field = v; dirty() }
    var a4 = 440
        set(v) { field = v; dirty() }
    var flats = false
        set(v) { field = v; dirty() }
    var solfege = false
        set(v) { field = v; dirty() }
    var split = true
        set(v) { field = v; dirty() }
    var auto = true
        set(v) { field = v; dirty() }
    /** 0 ok, 1 microphone permission needed, 2 permission blocked, 3 microphone unavailable. */
    var micState = 0
        set(v) { field = v; invalidate() }
    var bottomReserve = 0
        set(v) { field = v; dirty() }

    private var insetTop = 0
    private var insetBottom = 0
    private var layoutDirty = true

    fun setInsets(top: Int, bottom: Int) { insetTop = top; insetBottom = bottom; dirty() }
    fun dirty() { layoutDirty = true; invalidate() }

    /** Re-reads colours (after a theme change). */
    fun applyPalette() { layoutDirty = true; invalidate() }

    // ---- scale ----
    private val d = resources.displayMetrics.density
    private val sp = d * min(resources.configuration.fontScale, 1.25f)

    // ---- strings ----
    private val sPlay = context.getString(R.string.hint_play)
    private val sPlayAny = context.getString(R.string.hint_play_any)
    private val sUp = context.getString(R.string.hint_tune_up)
    private val sDown = context.getString(R.string.hint_tune_down)
    private val sIn = context.getString(R.string.hint_in_tune)
    private val sMic = context.getString(R.string.hint_mic)
    private val sMicBlocked = context.getString(R.string.hint_mic_blocked)
    private val sMicError = context.getString(R.string.hint_mic_error)
    private val sAuto = context.getString(R.string.chip_auto)
    private val sManual = context.getString(R.string.chip_manual)

    // ---- paints (created once) ----
    private val pBg = Paint()
    private val pGlowA = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pGlowG = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pBody = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fm = Paint.FontMetrics()
    private val tfLight: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val tfMed: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val tfReg: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val arc = RectF()
    private val rr = RectF()
    private val path = Path()
    private val heart = Path().apply {
        moveTo(0.5f, 0.92f)
        cubicTo(0.05f, 0.58f, 0.00f, 0.30f, 0.22f, 0.15f)
        cubicTo(0.36f, 0.06f, 0.46f, 0.14f, 0.50f, 0.26f)
        cubicTo(0.54f, 0.14f, 0.64f, 0.06f, 0.78f, 0.15f)
        cubicTo(1.00f, 0.30f, 0.95f, 0.58f, 0.50f, 0.92f)
        close()
    }

    // ---- animated values ----
    private var needle = 0f
    private var readAlpha = 0f
    private var goodMix = 0f
    private var lvl = 0f
    private var pulse = 2f
    private var lastTick = 0L
    private var dirtyFrame = true

    // ---- geometry (pixels) ----
    private var cx = 0f
    private var cy = 0f
    private var meterR = 0f
    private var noteBase = 0f
    private var hzY = 0f
    private var hintY = 0f
    private var chipTop = 0f
    private var chipH = 0f
    private var hsTop = 0f
    private var hsBottom = 0f
    private val gearR = RectF()
    private val heartR = RectF()
    private val pillR = RectF()
    private val a4R = RectF()
    private val autoR = RectF()
    private var a4Text = ""
    private var pillLabel = ""
    private var tickN = 0
    private val tx1 = FloatArray(TICKS)
    private val ty1 = FloatArray(TICKS)
    private val tx2 = FloatArray(TICKS)
    private val ty2 = FloatArray(TICKS)

    // strings
    private var sn = 0
    private val kx = FloatArray(MAXS)
    private val ky = FloatArray(MAXS)
    private val side = IntArray(MAXS)
    private val rowOf = IntArray(MAXS)
    private val kLabel = arrayOfNulls<String>(MAXS)
    private val kOct = arrayOfNulls<String>(MAXS)
    private var kr = 0f
    private var rows = 0
    private var bodyL = 0f
    private var bodyR = 0f
    private var bodyT = 0f
    private var inline = false
    private var neck = false
    private val pcLabel = arrayOfNulls<String>(12)
    private val pcX = FloatArray(12)
    private val pcY = FloatArray(12)
    private var pcR = 0f

    // cached text
    private var hzStr = ""
    private var hzKey = -1
    private var noteKey = -1
    private var note: NoteName? = null

    private var pressed = T_NONE
    private var downTarget = T_NONE
    private var downX = 0f
    private var downY = 0f

    init {
        contentDescription = context.getString(R.string.app_name)
        isClickable = true
    }

    // ------------------------------------------------------------------------------------------------------------
    // animation
    // ------------------------------------------------------------------------------------------------------------

    /** Advances the animations to [nowMs]. Cheap; redraws only when something moved. */
    fun tick(nowMs: Long) {
        val dt = if (lastTick == 0L) 16f else (nowMs - lastTick).coerceIn(1L, 64L).toFloat()
        lastTick = nowMs
        val s = engine.s
        val tc = if (s.hasReading) s.cents.coerceIn(-50f, 50f) else 0f
        val target = tc / 50f * SWEEP
        needle += (target - needle) * (1f - exp(-dt / 65f))
        val gm = if (s.hasReading && s.inTune) 1f else 0f
        goodMix += (gm - goodMix) * (1f - exp(-dt / 110f))
        val ra = if (s.hasReading) 1f else 0f
        readAlpha += (ra - readAlpha) * (1f - exp(-dt / 140f))
        lvl += (s.level - lvl) * (1f - exp(-dt / 90f))
        if (s.justTuned) pulse = 0f
        if (pulse <= 1f) pulse += dt / 750f
        if (pulse > 1f && pulse < 2f) pulse = 2f
        val moving = abs(target - needle) > 0.02f || abs(gm - goodMix) > 0.01f || abs(ra - readAlpha) > 0.01f ||
            pulse <= 1f || lvl > 0.012f || s.live
        if (moving || dirtyFrame) {
            dirtyFrame = false
            invalidate()
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // layout
    // ------------------------------------------------------------------------------------------------------------

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        layoutDirty = true
    }

    private fun layoutAll() {
        layoutDirty = false
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        cx = w / 2f
        val top = insetTop.toFloat()

        // top bar
        gearR.set(12 * d, top + 6 * d, 56 * d, top + 50 * d)
        heartR.set(w - 56 * d, top + 6 * d, w - 12 * d, top + 50 * d)
        val pw = min(w - 2f * 66f * d, 300f * d)
        pillR.set(cx - pw / 2f, top + 8 * d, cx + pw / 2f, top + 48 * d)
        pText.typeface = tfMed
        pText.textSize = 14.5f * sp
        pillLabel = TextUtils.ellipsize(tuningLabel, android.text.TextPaint(pText), pw - 52f * d, TextUtils.TruncateAt.END).toString()

        // meter
        val avail = h - top - insetBottom - bottomReserve - 78f * d
        val hsMin = max(0.40f * avail, 200f * d)
        meterR = min(min(w * 0.40f, 160f * d), (avail - hsMin - 144f * d) / 1.34f).coerceAtLeast(84f * d)
        val gaugeTop = top + 60f * d
        cy = gaugeTop + meterR + 10f * d
        noteBase = cy + 0.34f * meterR
        hzY = noteBase + 34f * d
        hintY = hzY + 30f * d
        chipTop = hintY + 22f * d
        chipH = 34f * d
        hsTop = chipTop + chipH + 14f * d
        hsBottom = max(h - insetBottom - bottomReserve - 18f * d, hsTop + 120f * d)

        // ticks: every 5 cents
        tickN = 21
        val trackR = meterR
        for (k in 0 until tickN) {
            val c = (k - 10) * 5
            val a = (c / 50f * SWEEP) * DEG
            val len = if (c == 0) 20f * d else if (c % 10 == 0) 14f * d else 8f * d
            val ro = trackR - 18f * d
            val ri = ro - len
            tx1[k] = cx + ro * sin(a); ty1[k] = cy - ro * cos(a)
            tx2[k] = cx + ri * sin(a); ty2[k] = cy - ri * cos(a)
        }

        // chips
        pText.typeface = tfMed
        pText.textSize = 13f * sp
        a4Text = context.getString(R.string.chip_a4, a4)
        val a4w = pText.measureText(a4Text) + 28f * d
        a4R.set(16f * d, chipTop, 16f * d + a4w, chipTop + chipH)
        val t = tuning
        if (t != null && !t.isChromatic) {
            val aw = max(pText.measureText(sAuto), pText.measureText(sManual)) + 28f * d
            autoR.set(w - 16f * d - aw, chipTop, w - 16f * d, chipTop + chipH)
        } else autoR.setEmpty()

        layoutStrings(w)

        // backgrounds
        pBg.shader = LinearGradient(0f, 0f, 0f, h, Palette.bg0, Palette.bg1, Shader.TileMode.CLAMP)
        val gr = meterR * 2.3f
        pGlowA.shader = RadialGradient(cx, cy, gr, Palette.withAlpha(Palette.accent, if (Palette.dark) 80 else 50), 0, Shader.TileMode.CLAMP)
        pGlowG.shader = RadialGradient(cx, cy, gr, Palette.withAlpha(Palette.good, if (Palette.dark) 95 else 70), 0, Shader.TileMode.CLAMP)
        pBody.shader = LinearGradient(0f, bodyT, 0f, hsBottom, Palette.surface, Palette.withAlpha(Palette.surface, 0), Shader.TileMode.CLAMP)
        noteKey = -1
    }

    private fun layoutStrings(w: Float) {
        val t = tuning
        sn = 0
        neck = false
        inline = false
        if (t == null || t.isChromatic) {
            // 12 pitch-class pegs, 6 + 6
            pcR = min(26f * d, (w - 56f * d) / 12.8f)
            val names = Array(12) { Notes.name(60 + it, flats, solfege) }
            val gap = pcR * 2.5f
            val x0 = cx - gap * 2.5f
            for (i in 0 until 12) {
                val r = i / 6
                val c = i % 6
                pcX[i] = x0 + c * gap
                pcY[i] = hsTop + 28f * d + pcR + r * pcR * 2.7f
                pcLabel[i] = names[i].letter + names[i].accidental
            }
            return
        }
        val n = min(t.notes.size, MAXS)
        sn = n
        for (i in 0 until n) {
            val nm = Notes.name(t.notes[i], flats, solfege)
            kLabel[i] = nm.letter + nm.accidental
            kOct[i] = nm.octave.toString()
        }
        val hsH = hsBottom - hsTop
        if (split) {
            val nl = (n + 1) / 2
            val nr = n - nl
            rows = max(nl, nr)
            kr = min(min(30f * d, w * 0.095f), hsH / (rows * 2.5f + 0.6f))
            val pitch = if (rows > 1) min((hsH - 2f * kr) / (rows - 1), 88f * d) else 0f
            val groupH = 2f * kr + pitch * (rows - 1)
            val y0 = hsTop + (hsH - groupH) / 2f + kr
            val lx = max(w * 0.19f, kr + 14f * d)
            val rx = w - lx
            for (i in 0 until nl) {
                val idx = nl - 1 - i
                kx[idx] = lx; ky[idx] = y0 + i * pitch; side[idx] = -1; rowOf[idx] = i
            }
            for (i in 0 until nr) {
                val idx = nl + i
                kx[idx] = rx; ky[idx] = y0 + i * pitch; side[idx] = 1; rowOf[idx] = i
            }
            bodyL = cx - w * 0.165f
            bodyR = cx + w * 0.165f
            bodyT = y0 - kr * 1.35f
        } else {
            inline = true
            val lines = (n + 5) / 6
            val per = (n + lines - 1) / lines
            rows = lines
            kr = min(min(30f * d, (w - 32f * d) / (per * 2.35f)), hsH / (lines * 2.7f + 1f))
            val step = (w - 32f * d - 2f * kr) / max(per - 1, 1)
            val gapX = min(step, kr * 2.6f)
            val rowGap = kr * 2.7f
            val firstY = hsTop + kr + 10f * d
            for (i in 0 until n) {
                val r = i / per
                val c = i % per
                val inRow = min(per, n - r * per)
                val startX = cx - gapX * (inRow - 1) / 2f
                kx[i] = startX + c * gapX
                ky[i] = firstY + r * rowGap
                side[i] = 0; rowOf[i] = r
            }
            neck = lines == 1
            bodyT = firstY
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // drawing
    // ------------------------------------------------------------------------------------------------------------

    private fun devColor(a: Float): Int {
        val tol = if (engine.pro) 3f else 5f
        val c1 = Palette.mix(Palette.good, Palette.warm, (a - tol) / 12f)
        return if (a <= tol) Palette.good else if (a < 20f) c1 else Palette.mix(Palette.warm, Palette.bad, (a - 20f) / 25f)
    }

    private fun centerText(c: Canvas, s: String, x: Float, yMid: Float) {
        pText.getFontMetrics(fm)
        c.drawText(s, x, yMid - (fm.ascent + fm.descent) / 2f, pText)
    }

    override fun onDraw(c: Canvas) {
        if (layoutDirty) layoutAll()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val s = engine.s

        // background + soft glows
        c.drawRect(0f, 0f, w, h, pBg)
        c.drawCircle(cx, cy, meterR * 2.3f, pGlowA)
        if (goodMix > 0.01f) {
            pGlowG.alpha = (goodMix * 255f).toInt()
            c.drawCircle(cx, cy, meterR * 2.3f, pGlowG)
        }
        // vinyl grooves
        pLine.strokeWidth = 1f * d
        pLine.color = Palette.withAlpha(Palette.text, if (Palette.dark) 14 else 18)
        c.drawCircle(cx, cy, meterR * 1.14f, pLine)
        c.drawCircle(cx, cy, meterR * 1.32f, pLine)
        c.drawCircle(cx, cy, meterR * 1.54f, pLine)

        drawTopBar(c)
        drawMeter(c, s)
        drawChips(c)
        if (sn > 0) drawStrings(c, s) else drawPitchClasses(c, s)

        // in-tune pulse
        if (pulse <= 1f) {
            val e = 1f - (1f - pulse) * (1f - pulse)
            pLine.strokeWidth = 3f * d
            pLine.color = Palette.withAlpha(Palette.good, ((1f - pulse) * 150f).toInt())
            c.drawCircle(cx, cy, meterR * (0.45f + 0.75f * e), pLine)
        }
    }

    private fun drawTopBar(c: Canvas) {
        // settings
        val gx = gearR.centerX(); val gy = gearR.centerY()
        pFill.color = if (pressed == T_GEAR) Palette.surfaceHi else Palette.surface
        c.drawCircle(gx, gy, 20f * d, pFill)
        pLine.strokeWidth = 2f * d
        pLine.color = Palette.text
        c.drawLine(gx - 8f * d, gy - 4.5f * d, gx + 8f * d, gy - 4.5f * d, pLine)
        c.drawLine(gx - 8f * d, gy + 4.5f * d, gx + 8f * d, gy + 4.5f * d, pLine)
        pFill.color = Palette.accentHi
        c.drawCircle(gx + 2.5f * d, gy - 4.5f * d, 3f * d, pFill)
        c.drawCircle(gx - 2.5f * d, gy + 4.5f * d, 3f * d, pFill)

        // support heart
        val hx = heartR.centerX(); val hy = heartR.centerY()
        pFill.color = if (pressed == T_HEART) Palette.surfaceHi else Palette.surface
        c.drawCircle(hx, hy, 20f * d, pFill)
        pFill.color = if (Palette.dark) 0xFFFF6B8A.toInt() else 0xFFE04570.toInt()
        c.save()
        c.translate(hx - 10f * d, hy - 10.5f * d)
        c.scale(20f * d, 20f * d)
        c.drawPath(heart, pFill)
        c.restore()

        // instrument + tuning pill
        rr.set(pillR)
        pFill.color = if (pressed == T_PILL) Palette.surfaceHi else Palette.surface
        c.drawRoundRect(rr, 20f * d, 20f * d, pFill)
        pLine.strokeWidth = 1f * d
        pLine.color = Palette.outline
        c.drawRoundRect(rr, 20f * d, 20f * d, pLine)
        pText.typeface = tfMed
        pText.textSize = 14.5f * sp
        pText.color = Palette.text
        pText.textAlign = Paint.Align.CENTER
        centerText(c, pillLabel, pillR.centerX() - 8f * d, pillR.centerY())
        val chx = pillR.right - 18f * d
        val chy = pillR.centerY() - 1f * d
        pLine.strokeWidth = 2f * d
        pLine.color = Palette.textDim
        c.drawLine(chx - 4f * d, chy - 1.5f * d, chx, chy + 2.5f * d, pLine)
        c.drawLine(chx, chy + 2.5f * d, chx + 4f * d, chy - 1.5f * d, pLine)
    }

    private fun drawMeter(c: Canvas, s: TunerState) {
        val ra = readAlpha
        val cents = needle / SWEEP * 50f
        val a = abs(cents)
        val col = devColor(a)

        // soft disc behind the note, breathes with the loudness
        pFill.color = Palette.withAlpha(Palette.mix(Palette.accent, Palette.good, goodMix), (18f + 55f * lvl).toInt())
        c.drawCircle(cx, cy, meterR * (0.60f + 0.05f * lvl), pFill)

        // track and active arc
        arc.set(cx - meterR, cy - meterR, cx + meterR, cy + meterR)
        pLine.strokeWidth = 5f * d
        pLine.color = Palette.withAlpha(Palette.outline, 200)
        c.drawArc(arc, -90f - SWEEP, 2f * SWEEP, false, pLine)
        if (ra > 0.02f && abs(needle) > 0.2f) {
            pLine.color = Palette.withAlpha(col, (230f * ra).toInt())
            c.drawArc(arc, -90f, needle, false, pLine)
        }

        // ticks (lit when the needle has passed them)
        pLine.strokeWidth = 2.2f * d
        for (k in 0 until tickN) {
            val tc = (k - 10) * 5f
            val lit = ra > 0.05f && (if (cents >= 0f) tc in 0f..cents else tc in cents..0f)
            pLine.color = when {
                tc == 0f -> Palette.good
                lit -> Palette.withAlpha(col, 255)
                abs(tc) <= (if (engine.pro) 3f else 5f) -> Palette.withAlpha(Palette.good, 170)
                else -> Palette.withAlpha(Palette.textDim, 120)
            }
            if (tc == 0f) pLine.strokeWidth = 3.2f * d
            c.drawLine(tx1[k], ty1[k], tx2[k], ty2[k], pLine)
            if (tc == 0f) pLine.strokeWidth = 2.2f * d
        }

        // marker
        val ang = needle * DEG
        val mx = cx + meterR * sin(ang)
        val my = cy - meterR * cos(ang)
        val ma = 0.30f + 0.70f * ra
        pFill.color = Palette.withAlpha(col, (70f * ma).toInt())
        c.drawCircle(mx, my, 14f * d, pFill)
        pFill.color = Palette.withAlpha(if (ra > 0.05f) col else Palette.textDim, (255f * ma).toInt())
        c.drawCircle(mx, my, 8.5f * d, pFill)
        pFill.color = Palette.bg0
        c.drawCircle(mx, my, 3.2f * d, pFill)

        // flat / sharp markers at the ends of the arc
        val ea = (SWEEP + 12f) * DEG
        val fl = if (ra > 0.05f) (-cents / 22f).coerceIn(0f, 1f) else 0f
        val sh = if (ra > 0.05f) (cents / 22f).coerceIn(0f, 1f) else 0f
        pText.typeface = tfReg
        pText.textSize = 24f * sp
        pText.textAlign = Paint.Align.CENTER
        pText.color = Palette.mix(Palette.textDim, devColor(a), fl)
        centerText(c, "\u266D", cx - meterR * sin(ea) * 1.0f, cy - meterR * cos(ea))
        pText.color = Palette.mix(Palette.textDim, devColor(a), sh)
        centerText(c, "\u266F", cx + meterR * sin(ea) * 1.0f, cy - meterR * cos(ea))

        drawNote(c, s)

        // frequency and cents
        val hz = if (s.hasReading) s.hz else 0f
        val key = (hz * 10f).toInt()
        val ck = if (s.hasReading) Math.round(cents) else 0
        val k2 = key * 131 + ck + (if (s.hasReading) 1 else 0)
        if (k2 != hzKey) {
            hzKey = k2
            hzStr = if (!s.hasReading) "" else buildString {
                append(key / 10).append('.').append(key % 10).append(" Hz   ")
                if (ck > 0) append('+')
                append(ck).append('\u00A2')
            }
        }
        if (hzStr.isNotEmpty()) {
            pText.typeface = tfReg
            pText.textSize = 14f * sp
            pText.color = Palette.withAlpha(Palette.textDim, (255f * ra).toInt())
            pText.textAlign = Paint.Align.CENTER
            centerText(c, hzStr, cx, hzY)
        }

        // hint line
        val hint: String
        val hc: Int
        if (micState != 0) {
            hint = when (micState) { 1 -> sMic; 2 -> sMicBlocked; else -> sMicError }
            hc = Palette.warm
        } else if (!s.hasReading) {
            val t = tuning
            hint = if (t == null || t.isChromatic) sPlayAny else sPlay
            hc = Palette.textDim
        } else if (s.inTune) {
            hint = sIn; hc = Palette.good
        } else if (s.cents < 0f) {
            hint = sUp; hc = Palette.warm
        } else {
            hint = sDown; hc = Palette.warm
        }
        pText.typeface = tfMed
        pText.textSize = 15f * sp
        pText.color = hc
        pText.textAlign = Paint.Align.CENTER
        val inTune = micState == 0 && s.hasReading && s.inTune
        val tw = pText.measureText(hint)
        val off = if (inTune) 11f * d else 0f
        centerText(c, hint, cx + off, hintY)
        if (inTune) {
            val bx = cx - tw / 2f - 2f * d
            pLine.strokeWidth = 2.4f * d
            pLine.color = Palette.good
            c.drawLine(bx - 8f * d, hintY + 0.5f * d, bx - 4f * d, hintY + 5f * d, pLine)
            c.drawLine(bx - 4f * d, hintY + 5f * d, bx + 4f * d, hintY - 5f * d, pLine)
        }
    }

    private fun drawNote(c: Canvas, s: TunerState) {
        val t = tuning
        val midi: Int
        var dim = false
        if (s.hasReading) midi = s.midi
        else if (t != null && !t.isChromatic && !engine.auto && t.notes.isNotEmpty()) {
            midi = t.notes[engine.manualIndex.coerceIn(0, t.notes.size - 1)]; dim = true
        } else midi = -1

        val ra = if (dim) 0.55f else readAlpha
        val color = Palette.mix(Palette.withAlpha(Palette.textDim, 150), Palette.mix(Palette.text, Palette.good, goodMix), ra)
        if (midi < 0) {
            pText.typeface = tfLight
            pText.textSize = meterR * 0.9f
            pText.color = color
            pText.textAlign = Paint.Align.CENTER
            centerText(c, "\u2013", cx, noteBase - meterR * 0.31f)
            return
        }
        val key = midi * 4 + (if (flats) 1 else 0) + (if (solfege) 2 else 0)
        if (key != noteKey) { noteKey = key; note = Notes.name(midi, flats, solfege) }
        val nn = note ?: return
        var size = meterR * 0.95f
        val oct = nn.octave.toString()
        pText.textAlign = Paint.Align.LEFT
        pText.typeface = tfLight
        pText.textSize = size
        val wl0 = pText.measureText(nn.letter)
        val side0 = max(size * 0.42f * 0.62f * nn.accidental.length, size * 0.30f * 0.58f * oct.length)
        val maxW = meterR * 1.18f
        if (wl0 + side0 > maxW) size *= maxW / (wl0 + side0)
        pText.textSize = size
        val wl = pText.measureText(nn.letter)
        pText.typeface = tfReg
        pText.textSize = size * 0.42f
        val wa = if (nn.accidental.isEmpty()) 0f else pText.measureText(nn.accidental)
        pText.textSize = size * 0.30f
        val wo = pText.measureText(oct)
        val total = wl + max(wa, wo) + 4f * d
        val x0 = cx - total / 2f

        pText.color = color
        pText.typeface = tfLight
        pText.textSize = size
        c.drawText(nn.letter, x0, noteBase, pText)
        pText.typeface = tfReg
        if (wa > 0f) {
            pText.textSize = size * 0.42f
            c.drawText(nn.accidental, x0 + wl + 3f * d, noteBase - size * 0.46f, pText)
        }
        pText.textSize = size * 0.30f
        pText.color = Palette.withAlpha(color, (200f * (0.3f + 0.7f * ra)).toInt())
        c.drawText(oct, x0 + wl + 3f * d, noteBase, pText)
    }

    private fun drawChips(c: Canvas) {
        pText.typeface = tfMed
        pText.textSize = 13f * sp
        pText.textAlign = Paint.Align.CENTER
        // reference pitch
        rr.set(a4R)
        pFill.color = if (pressed == T_A4) Palette.surfaceHi else Palette.surface
        c.drawRoundRect(rr, chipH / 2f, chipH / 2f, pFill)
        pLine.strokeWidth = 1f * d
        pLine.color = Palette.outline
        c.drawRoundRect(rr, chipH / 2f, chipH / 2f, pLine)
        pText.color = Palette.text
        centerText(c, a4Text, a4R.centerX(), a4R.centerY())
        // auto / manual
        if (!autoR.isEmpty) {
            rr.set(autoR)
            if (auto) {
                pFill.color = if (pressed == T_AUTO) Palette.accentHi else Palette.accent
                c.drawRoundRect(rr, chipH / 2f, chipH / 2f, pFill)
                pText.color = Palette.onAccent
            } else {
                pFill.color = if (pressed == T_AUTO) Palette.surfaceHi else Palette.surface
                c.drawRoundRect(rr, chipH / 2f, chipH / 2f, pFill)
                pLine.color = Palette.accentHi
                c.drawRoundRect(rr, chipH / 2f, chipH / 2f, pLine)
                pText.color = Palette.text
            }
            centerText(c, if (auto) sAuto else sManual, autoR.centerX(), autoR.centerY())
        }
    }

    private fun drawStrings(c: Canvas, s: TunerState) {
        val tuned = engine.tuned
        val active = if (s.hasReading) s.target else if (!engine.auto) engine.manualIndex else -1
        val goodNow = s.hasReading && s.inTune

        // headstock body / neck
        if (!inline) {
            rr.set(bodyL, bodyT, bodyR, hsBottom + 60f * d)
            c.drawRoundRect(rr, 42f * d, 42f * d, pBody)
            pLine.strokeWidth = 1f * d
            pLine.color = Palette.withAlpha(Palette.outline, 140)
            c.drawLine(bodyL + 1f, bodyT + 42f * d, bodyL + 1f, hsBottom, pLine)
            c.drawLine(bodyR - 1f, bodyT + 42f * d, bodyR - 1f, hsBottom, pLine)
        } else if (neck) {
            val f = kx[0] - kr * 0.9f
            val l = kx[sn - 1] + kr * 0.9f
            path.rewind()
            path.moveTo(f, bodyT)
            path.lineTo(l, bodyT)
            path.lineTo(cx + (l - cx) * 0.62f, hsBottom)
            path.lineTo(cx - (cx - f) * 0.62f, hsBottom)
            path.close()
            c.drawPath(path, pBody)
        }

        // strings
        for (i in 0 until sn) {
            val hot = i == active
            pLine.strokeWidth = (if (hot) 2.6f else 1.6f) * d
            pLine.color = if (hot) Palette.mix(Palette.accentHi, Palette.good, if (goodNow) 1f else 0f)
            else Palette.withAlpha(Palette.textDim, 110)
            if (inline) {
                if (neck) {
                    val ex = cx + (kx[i] - cx) * 0.62f
                    c.drawLine(kx[i], ky[i] + kr, ex, hsBottom, pLine)
                }
            } else {
                // Peg -> body edge -> nut. The top peg's string lands nearest the middle of the nut (as on a real
                // 3+3 headstock: E A D | G B E), so the strings fan out without crossing.
                val dir = side[i].toFloat()
                val edge = cx + dir * w6()
                val nutX = cx + dir * (width * 0.016f + width * 0.021f * rowOf[i])
                c.drawLine(kx[i] - dir * kr, ky[i], edge, ky[i], pLine)
                c.drawLine(edge, ky[i], nutX, hsBottom, pLine)
            }
        }

        // pegs
        for (i in 0 until sn) {
            val hot = i == active
            val done = i < tuned.size && tuned[i]
            val sc = if (pressed == i) 0.93f else 1f
            val r = kr * sc
            pFill.color = when {
                hot && goodNow -> Palette.good
                hot -> Palette.accent
                done -> Palette.withAlpha(Palette.good, 38)
                else -> Palette.surface
            }
            c.drawCircle(kx[i], ky[i], r, pFill)
            pLine.strokeWidth = (if (hot) 0f else 2f) * d
            if (!hot) {
                pLine.color = if (done) Palette.good else Palette.outline
                c.drawCircle(kx[i], ky[i], r - d, pLine)
            }
            val onFill = hot
            pText.textAlign = Paint.Align.CENTER
            pText.typeface = tfMed
            pText.textSize = kr * 0.74f
            pText.color = if (onFill) (if (goodNow) 0xFF08281C.toInt() else Palette.onAccent) else Palette.text
            val lb = kLabel[i] ?: ""
            if (pText.measureText(lb) > kr * 1.55f) pText.textSize = kr * 0.74f * (kr * 1.55f / pText.measureText(lb))
            centerText(c, lb, kx[i], ky[i] - kr * 0.10f)
            pText.typeface = tfReg
            pText.textSize = kr * 0.30f
            pText.color = if (onFill) Palette.withAlpha(pText.color, 200) else Palette.textDim
            centerText(c, kOct[i] ?: "", kx[i], ky[i] + kr * 0.60f)
            if (done && !hot) {
                val bx = kx[i] + kr * 0.72f
                val by = ky[i] - kr * 0.72f
                pFill.color = Palette.good
                c.drawCircle(bx, by, kr * 0.28f, pFill)
                pLine.strokeWidth = 1.8f * d
                pLine.color = 0xFF08281C.toInt()
                c.drawLine(bx - kr * 0.13f, by + kr * 0.01f, bx - kr * 0.03f, by + kr * 0.11f, pLine)
                c.drawLine(bx - kr * 0.03f, by + kr * 0.11f, bx + kr * 0.14f, by - kr * 0.09f, pLine)
            }
        }
    }

    private fun w6() = width * 0.165f

    private fun drawPitchClasses(c: Canvas, s: TunerState) {
        val pc = if (s.hasReading) ((s.midi % 12) + 12) % 12 else -1
        for (i in 0 until 12) {
            val on = i == pc
            pFill.color = if (on) (if (s.inTune) Palette.good else Palette.accent) else Palette.surface
            c.drawCircle(pcX[i], pcY[i], pcR, pFill)
            if (!on) {
                pLine.strokeWidth = 1.6f * d
                pLine.color = Palette.outline
                c.drawCircle(pcX[i], pcY[i], pcR - d, pLine)
            }
            pText.textAlign = Paint.Align.CENTER
            pText.typeface = tfMed
            pText.textSize = pcR * 0.72f
            pText.color = if (on) (if (s.inTune) 0xFF08281C.toInt() else Palette.onAccent) else Palette.text
            centerText(c, pcLabel[i] ?: "", pcX[i], pcY[i])
        }
        // loudness bar
        val bw = min(width * 0.6f, 260f * d)
        val by = pcY[11] + pcR + 26f * d
        rr.set(cx - bw / 2f, by, cx + bw / 2f, by + 6f * d)
        pFill.color = Palette.withAlpha(Palette.outline, 200)
        c.drawRoundRect(rr, 3f * d, 3f * d, pFill)
        rr.set(cx - bw / 2f, by, cx - bw / 2f + bw * lvl.coerceIn(0f, 1f), by + 6f * d)
        pFill.color = Palette.mix(Palette.accent, Palette.good, goodMix)
        c.drawRoundRect(rr, 3f * d, 3f * d, pFill)
    }

    // ------------------------------------------------------------------------------------------------------------
    // touch
    // ------------------------------------------------------------------------------------------------------------

    private fun hit(x: Float, y: Float): Int {
        if (gearR.contains(x, y)) return T_GEAR
        if (heartR.contains(x, y)) return T_HEART
        if (pillR.contains(x, y)) return T_PILL
        if (a4R.contains(x, y)) return T_A4
        if (!autoR.isEmpty && autoR.contains(x, y)) return T_AUTO
        val lim = kr * 1.3f
        for (i in 0 until sn) {
            val dx = x - kx[i]
            val dy = y - ky[i]
            if (dx * dx + dy * dy <= lim * lim) return i
        }
        if (micState != 0 && y < chipTop) return T_MIC
        return T_NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                downTarget = hit(e.x, e.y)
                pressed = downTarget
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed != T_NONE && (abs(e.x - downX) > 24f * d || abs(e.y - downY) > 24f * d)) {
                    pressed = T_NONE
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val t = hit(e.x, e.y)
                val fire = pressed != T_NONE && t == downTarget
                pressed = T_NONE
                invalidate()
                if (fire) dispatch(t)
            }
            MotionEvent.ACTION_CANCEL -> { pressed = T_NONE; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun dispatch(t: Int) {
        val h = host ?: return
        when {
            t == T_GEAR -> h.onSettings()
            t == T_HEART -> h.onDonate()
            t == T_PILL -> h.onPickTuning()
            t == T_A4 -> h.onPickA4()
            t == T_AUTO -> h.onToggleAuto()
            t == T_MIC -> h.onMicTap()
            t >= 0 -> h.onString(t)
        }
    }

    companion object {
        private const val SWEEP = 62f
        private const val DEG = 0.017453292f
        private const val TICKS = 21
        private const val MAXS = 16
        private const val T_NONE = -1
        private const val T_GEAR = 100
        private const val T_HEART = 101
        private const val T_PILL = 102
        private const val T_A4 = 103
        private const val T_AUTO = 104
        private const val T_MIC = 105
    }
}
