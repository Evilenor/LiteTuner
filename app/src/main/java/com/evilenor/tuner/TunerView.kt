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
 * No layouts to inflate, no bitmaps, nothing allocated while drawing, which is what keeps PencilTune light and quick.
 */
class TunerView(ctx: Context) : View(ctx) {

    interface Host {
        fun onSettings()
        fun onDonate()
        fun onPickTuning()
        fun onPickA4()
        fun onToggleAuto()
        fun onString(index: Int)
        /** A string of the neck was tapped (only offered while the Note button is on). */
        fun onNeckString(index: Int)
        fun onToggleNote()
        fun onMicTap()
        /** The update badge in the top bar was tapped. */
        fun onUpdate()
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
    /** The Note button: when on, a tap on a peg or on a string of the neck sounds that string's exact pitch. */
    var refTone = true
        set(v) { field = v; dirty() }
    /** 0 ok, 1 microphone permission needed, 2 permission blocked, 3 microphone unavailable. */
    var micState = 0
        set(v) { field = v; invalidate() }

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
    private val sAllTuned = context.getString(R.string.hint_all_tuned)
    private val sMic = context.getString(R.string.hint_mic)
    private val sMicBlocked = context.getString(R.string.hint_mic_blocked)
    private val sMicError = context.getString(R.string.hint_mic_error)
    private val sAuto = context.getString(R.string.chip_auto)
    private val sManual = context.getString(R.string.chip_manual)

    // ---- the reference note that is sounding (tune by ear) ----
    private var ringing = -1
    private var ringAt = 0L
    private var ringHint = ""
    /** When each string last sounded its reference note (0 = not ringing): a strum leaves several shivering at once. */
    private val ringTs = LongArray(MAXS)
    private var clock = 0L
    // the maker's mark on the headstock (the wordmark) and the room left below it for the donate pick
    private var markTop = 0f
    private var markBottom = 0f
    private var markHalf = 0f
    private var markSize = 0f
    // single-row headstocks (ukulele, violin, 6-in-line guitar) reserve a band above the pegs for the mark, and
    // under it one for the donate pick; each is 0 when the screen cannot spare the room
    private var bandMark = 0f
    private var bandPick = 0f
    /** String [index] is sounding its reference note: it vibrates and is named on screen for [RING_MS]. */
    fun ring(index: Int, hz: Float, nowMs: Long) {
        ringing = index
        ringAt = nowMs
        if (index in 0 until MAXS) ringTs[index] = nowMs
        val tenths = Math.round(hz * 10f)
        ringHint = context.getString(R.string.hint_by_ear, "${tenths / 10}.${tenths % 10}")
        invalidate()
    }

    fun stopRing() {
        java.util.Arrays.fill(ringTs, 0L)
        if (ringing >= 0) { ringing = -1; invalidate() }
    }

    // ---- the update badge in the top bar ----
    private val updateR = RectF()
    private var updState = UPD_NONE
    private var updPercent = 0

    /** Shows the update badge in [state] (one of the UPD_ codes; [UPD_NONE] hides it). */
    fun setUpdate(state: Int, percent: Int) {
        if ((state == UPD_NONE) != (updState == UPD_NONE)) layoutDirty = true
        updState = state
        updPercent = percent.coerceIn(0, 100)
        invalidate()
    }

    // ---- the signature and the first-run welcome ----
    private var introPending = false
    private var introAt = 0L
    private var introNext = 0
    private var wasSigning = false

    /** The pencil signs the sheet again; on the first run it takes its time and the strings shiver one by one. */
    fun sign(firstRun: Boolean) {
        sheet.replay(firstRun)
        introPending = firstRun
        invalidate()
    }

    /** The silent welcome strum. Returns true while any of its strings may still be moving. */
    private fun intro(nowMs: Long, interrupted: Boolean): Boolean {
        if (introPending) { introPending = false; introAt = nowMs; introNext = 0 }
        if (introAt == 0L) return false
        val t = nowMs - introAt
        if (interrupted || t > INTRO_DELAY_MS + sn * INTRO_STEP_MS + RING_MS) {
            introAt = 0L
            if (ringing < 0) java.util.Arrays.fill(ringTs, 0L)
            dirtyFrame = true
            return false
        }
        while (introNext < sn && t >= INTRO_DELAY_MS + introNext * INTRO_STEP_MS) ringTs[introNext++] = nowMs
        return introNext > 0
    }

    // ---- paints (created once) ----
    private val pBg = Paint()
    private val pGlowA = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pGlowG = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fm = Paint.FontMetrics()
    private val tfLight: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val tfMed: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val tfReg: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val tfBlack: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    private val pBlobA = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pBlobB = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pDots = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private var dots = FloatArray(0)
    private var dotsN = 0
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
    // the drafting sheet at the top (a strip chart of the pitch) and what it is drawing
    private val trace = PitchTrace { key -> labelFor(key) }
    private val sheet = PitchSheet(trace, tfBlack)
    private var sheetMoving = false
    private val pick = SupportPick(tfBlack, context.getString(R.string.pick_donate))
    private val noteR = RectF()
    private val iconPath = Path()
    // a finger sliding over the strings of the neck (see strum())
    private var strumX = 0f
    private var strumLast = -1
    private var strumLeft = false
    private val strumXs = FloatArray(MAXS)
    private val strumHit = IntArray(MAXS)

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
    private var inline = false

    // the instrument (headstock, nut, neck, frets)
    private var woodTop = 0f
    private var nutY = 0f
    private var hwTop = 0f
    private var hwNut = 0f
    private var taper = 0.4f
    private val hsPath = Path()
    private val neckPath = Path()
    private val slotX = FloatArray(MAXS)
    private val wound = BooleanArray(MAXS)
    private val fretY = FloatArray(FRETS + 2)
    private var fretN = 0
    private var animT = 0f
    private val pWood = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pNeck = Paint(Paint.ANTI_ALIAS_FLAG)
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
        clock = nowMs
        animT = (nowMs % 1000000L) / 1000f
        val s = engine.s
        val tc = if (s.hasReading) s.cents.coerceIn(-50f, 50f) else 0f
        val target = tc / 50f * SWEEP
        needle += (target - needle) * (1f - exp(-dt / 65f))
        val gm = if (s.hasReading && s.inTune) 1f else 0f
        goodMix += (gm - goodMix) * (1f - exp(-dt / 110f))
        val ra = if (s.hasReading) 1f else 0f
        readAlpha += (ra - readAlpha) * (1f - exp(-dt / 140f))
        lvl += (s.level - lvl) * (1f - exp(-dt / 90f))
        // the pencil: while a pitch is heard the paper slides and the pencil draws it; the string being drawn
        // (or the note, in chromatic mode) names the line
        val key = if (s.target >= 0) s.target else 1000 + s.midi
        sheetMoving = trace.step(dt / 1000f, micState == 0 && s.hasReading && s.live, (needle / SWEEP).coerceIn(-1f, 1f), key)
        if (s.justTuned) { trace.mark("\u2713", true); pulse = 0f }
        if (pulse <= 1f) pulse += dt / 750f
        if (pulse > 1f && pulse < 2f) pulse = 2f
        if (ringing >= 0 && nowMs - ringAt >= RING_MS) { ringing = -1; dirtyFrame = true }
        // while the sheet is empty the pencil signs it; one frame more after it stops, to draw the finished state
        sheet.advance(dt / 1000f, !s.hasReading && !sheetMoving)
        val signing = sheet.signing || wasSigning
        wasSigning = sheet.signing
        val welcoming = intro(nowMs, s.hasReading || ringing >= 0)
        val moving = abs(target - needle) > 0.02f || abs(gm - goodMix) > 0.01f || abs(ra - readAlpha) > 0.01f ||
            pulse <= 1f || lvl > 0.012f || s.live || sheetMoving || ringing >= 0 || pick.beating(animT) ||
            signing || welcoming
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
        val pw: Float
        if (updState == UPD_NONE) {
            updateR.setEmpty()
            pw = min(w - 2f * 66f * d, 300f * d)
            pillR.set(cx - pw / 2f, top + 8 * d, cx + pw / 2f, top + 48 * d)
        } else {
            // the update badge sits left of the heart and the pill takes what is left between it and the gear
            updateR.set(heartR.left - 48 * d, top + 6 * d, heartR.left - 4 * d, top + 50 * d)
            val left = gearR.right + 8 * d
            pw = min(updateR.left - 8 * d - left, 300f * d)
            val mid = (left + updateR.left - 8 * d) / 2f
            pillR.set(mid - pw / 2f, top + 8 * d, mid + pw / 2f, top + 48 * d)
        }
        pText.typeface = tfBlack
        pText.textSize = 14f * sp
        pillLabel = TextUtils.ellipsize(tuningLabel, android.text.TextPaint(pText), pw - 52f * d, TextUtils.TruncateAt.END).toString()

        // top: a drafting sheet where a pencil draws the pitch, and under it the big note
        val avail = h - top - insetBottom - 78f * d
        val hsMin = max(0.40f * avail, 200f * d)
        meterR = min(min(w * 0.40f, 158f * d), (avail - hsMin - 192f * d) / 1.33f).coerceAtLeast(84f * d)
        val gaugeTop = top + 66f * d
        val sheetH = meterR * 0.80f + 28f * d
        sheet.layout(16f * d, gaugeTop, w - 16f * d, gaugeTop + sheetH, d)
        noteBase = gaugeTop + sheetH + 14f * d + meterR * 0.53f
        cy = noteBase - meterR * 0.27f
        hzY = noteBase + 28f * d
        hintY = hzY + 34f * d
        chipTop = hintY + 20f * d
        chipH = 34f * d
        hsTop = chipTop + chipH + 14f * d
        hsBottom = max(h - insetBottom - 18f * d, hsTop + 120f * d)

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
        // the Note button (tap or slide over the strings to hear them) is a round icon sitting on top of Auto
        if (!autoR.isEmpty) {
            val ns = 46f * d
            val mid = autoR.centerX()
            val bottom = autoR.top - 10f * d
            noteR.set(mid - ns / 2f, bottom - ns, mid + ns / 2f, bottom)
        } else noteR.setEmpty()

        layoutStrings(w)

        // backgrounds: warm gradient, a peach glow behind the note, two soft colour blobs and a faint dot grid
        pBg.shader = LinearGradient(0f, 0f, 0f, h, Palette.bg0, Palette.bg1, Shader.TileMode.CLAMP)
        val gr = meterR * 2.2f
        pGlowA.shader = RadialGradient(cx, cy, gr, Palette.withAlpha(Palette.glow, if (Palette.dark) 70 else 120), 0, Shader.TileMode.CLAMP)
        pGlowG.shader = RadialGradient(cx, cy, gr * 1.3f, Palette.withAlpha(Palette.good, if (Palette.dark) 120 else 90), 0, Shader.TileMode.CLAMP)
        val ba = w * 0.75f
        pBlobA.shader = RadialGradient(w * 0.95f, top + 30f * d, ba, Palette.withAlpha(Palette.accent, if (Palette.dark) 56 else 52), 0, Shader.TileMode.CLAMP)
        pBlobB.shader = RadialGradient(0f, hsTop, w * 0.9f, Palette.withAlpha(Palette.accentHi, if (Palette.dark) 40 else 42), 0, Shader.TileMode.CLAMP)
        val gap = 22f * d
        val nx = (w / gap).toInt() + 1
        val ny = (h / gap).toInt() + 1
        if (dots.size < nx * ny * 2) dots = FloatArray(nx * ny * 2)
        dotsN = 0
        for (iy in 0 until ny) for (ix in 0 until nx) {
            dots[dotsN++] = ix * gap + gap / 2f
            dots[dotsN++] = iy * gap + gap / 2f
        }
        pDots.strokeWidth = 2.2f * d
        pDots.color = Palette.withAlpha(Palette.text, if (Palette.dark) 15 else 22)
        noteKey = -1
    }

    private fun layoutStrings(w: Float) {
        val t = tuning
        sn = 0
        inline = false
        // chromatic mode has no headstock: nothing of the mark or the pick may linger from the previous tuning
        pick.clear()
        markHalf = 0f
        bandMark = 0f
        bandPick = 0f
        hsPath.rewind()
        neckPath.rewind()
        fretN = 0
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
            wound[i] = t.notes[i] < 55
        }
        val h = height.toFloat()
        val hsH = hsBottom - hsTop
        if (split) {
            // 3 + 3 (or 2 + 2, 5 + 5 ...): the pegs sit on the two edges of the headstock, as on the real thing.
            val nl = (n + 1) / 2
            val nr = n - nl
            rows = max(nl, nr)
            woodTop = hsTop
            nutY = hsTop + hsH * 0.80f
            val headH = nutY - woodTop
            kr = min(min(30f * d, w * 0.095f), headH / (rows * 2.45f + 0.5f))
            hwTop = w * 0.185f
            hwNut = w * 0.105f
            taper = 0.38f
            val pitch = if (rows > 1) min((headH - 2f * kr - 16f * d) / (rows - 1), 92f * d) else 0f
            val groupH = 2f * kr + pitch * (rows - 1)
            val y0 = woodTop + (headH - groupH) / 2f + kr + 4f * d
            // Pegs run farthest-from-nut at the top, like a real 3+3 / 2+2 / 4+3 headstock (the nut is
            // at the bottom of this view): low E top-left, high e top-right, D/G nearest the nut.
            for (i in 0 until nl) {
                val idx = i
                ky[idx] = y0 + i * pitch; side[idx] = -1; rowOf[idx] = i
            }
            for (i in 0 until nr) {
                val idx = n - 1 - i
                ky[idx] = y0 + i * pitch; side[idx] = 1; rowOf[idx] = i
            }
            for (i in 0 until n) kx[i] = cx + side[i] * (hwAt(ky[i]) + kr * 0.34f)
        } else {
            // all pegs in a row (6-in-line, ukulele, violin ...) on a wide fan-shaped headstock
            inline = true
            val lines = (n + 5) / 6
            val per = (n + lines - 1) / lines
            rows = lines
            kr = min(min(28f * d, (w - 40f * d) / (per * 2.5f)), hsH / (lines * 2.9f + 2.4f))
            val gapX = min((w - 40f * d - 2f * kr) / max(per - 1, 1), kr * 2.7f)
            val rowGap = kr * 2.55f
            // The room the screen can spare above the pegs becomes a logo band, as on a real headstock: the maker's
            // mark first and, if there is still room, the donate pick under it. The pegs and strings slide down.
            val spare = (hsBottom - 30f * d) - (hsTop + 16f * d + 2f * kr + (lines - 1) * rowGap + 44f * d)
            if (spare >= MARK_BAND_DP * d) {
                bandMark = MARK_BAND_DP * d
                val left = spare - bandMark
                if (left >= PICK_BAND_MIN_DP * d) bandPick = min(left, PICK_BAND_MAX_DP * d)
            }
            val bands = bandMark + bandPick
            val firstY = hsTop + bands + kr + 16f * d
            for (i in 0 until n) {
                val r = i / per
                val c = i % per
                val inRow = min(per, n - r * per)
                val startX = cx - gapX * (inRow - 1) / 2f
                kx[i] = startX + c * gapX
                ky[i] = firstY + r * rowGap
                side[i] = 0; rowOf[i] = r
            }
            woodTop = hsTop
            hwTop = min(gapX * (per - 1) / 2f + kr * 1.4f, w * 0.46f)
            hwNut = min(w * 0.115f, hwTop * 0.8f)
            nutY = min(firstY + (lines - 1) * rowGap + kr + 44f * d, hsBottom - 30f * d)
            // the taper starts the same distance below the pegs however tall the band above them is, so the
            // headstock stays wide all the way down the peg rows
            val body = max(1f, nutY - bands - woodTop)
            taper = ((0.45f * body + bands) / (body + bands)).coerceIn(0.45f, 0.95f)
        }

        // nut slots and the neck below them
        val slotGap = if (n > 1) 2f * hwNut * 0.76f / (n - 1) else 0f
        for (i in 0 until n) slotX[i] = cx + (i - (n - 1) / 2f) * slotGap

        val steps = 64
        for (k in 0..steps) {
            val y = woodTop + (nutY - woodTop) * k / steps
            val x = cx - hwAt(y)
            if (k == 0) hsPath.moveTo(x, y) else hsPath.lineTo(x, y)
        }
        for (k in steps downTo 0) {
            val y = woodTop + (nutY - woodTop) * k / steps
            hsPath.lineTo(cx + hwAt(y), y)
        }
        hsPath.close()
        val bw = hwNut * NECK_FLARE
        neckPath.moveTo(cx - hwNut, nutY)
        neckPath.lineTo(cx + hwNut, nutY)
        neckPath.lineTo(cx + bw, h + 4f * d)
        neckPath.lineTo(cx - bw, h + 4f * d)
        neckPath.close()
        val scale = 927f * d   // frets are spaced like a real 25.5" scale
        for (k in 1..FRETS) {
            val fy = nutY + scale * (1f - Math.pow(2.0, -k / 12.0).toFloat())
            if (fy > h) break
            fretY[fretN++] = fy
        }
        pWood.shader = LinearGradient(0f, woodTop, 0f, nutY, Palette.wood0, Palette.wood1, Shader.TileMode.CLAMP)
        pNeck.shader = LinearGradient(0f, nutY, 0f, h, Palette.board0, Palette.board1, Shader.TileMode.CLAMP)
        layoutMark()
    }

    /** Clear half-width around the centre line at height [y] on the headstock: its edge, the pegs and the strings. */
    private fun freeAt(y: Float): Float {
        var f = hwAt(y) - 4f * d
        for (i in 0 until sn) {
            if (abs(y - ky[i]) < kr) f = min(f, abs(kx[i] - cx) - kr - 3f * d)
            if (y >= ky[i] && y <= nutY && nutY > ky[i]) {
                val xi = kx[i] + (slotX[i] - kx[i]) * (y - ky[i]) / (nutY - ky[i])
                f = min(f, abs(xi - cx) - 3f * d)
            }
        }
        return max(f, 0f)
    }

    /**
     * The maker's mark ("The Evilenor", written like a guitar maker's logo) goes at the top of the headstock, as
     * wide as the room between the pegs allows; the donate pick goes in the free space under it.
     */
    private fun layoutMark() {
        pick.clear()
        markHalf = 0f
        if (sn == 0) return
        val top = woodTop + 14f * d
        var avail = Float.MAX_VALUE
        var y = top
        while (y <= top + 46f * d) { avail = min(avail, freeAt(y)); y += 6f * d }
        avail = (avail - 3f * d).coerceAtMost(70f * d)
        if (avail < 26f * d) return
        pText.typeface = tfBlack
        pText.textSize = 100f
        pText.letterSpacing = 0.10f
        val w100 = pText.measureText("EVILENOR")
        pText.letterSpacing = 0f
        markSize = (2f * avail * 0.94f / w100 * 100f).coerceIn(10f * d, 27f * d)
        markHalf = avail
        markTop = top
        markBottom = top + markSize * 0.36f + 5f * d + markSize * 0.78f + 11f * d
        if (!inline) {
            pick.place(cx, markBottom + 8f * d, nutY - 12f * d, d) { yy -> freeAt(yy) }
        } else if (bandPick > 0f) {
            // single-row headstock: the pick sits in its own band, between the mark and the pegs
            pick.place(cx, markBottom + 6f * d, woodTop + bandMark + bandPick - 4f * d, d) { yy -> freeAt(yy) }
        }
    }

    private fun drawMark(c: Canvas) {
        if (markHalf <= 0f) return
        val ms = markSize
        pText.textAlign = Paint.Align.CENTER
        pText.typeface = tfBlack
        // "THE", between two short rules
        val ts = ms * 0.36f
        pText.textSize = ts
        pText.letterSpacing = 0.45f
        pText.color = Palette.withAlpha(Palette.woodEdge, 215)
        val tw = pText.measureText("THE")
        val tBase = markTop + ts
        c.drawText("THE", cx + 2f * d, tBase, pText)
        pText.letterSpacing = 0f
        pLine.strokeWidth = 1.6f * d
        pLine.color = Palette.withAlpha(Palette.woodEdge, 170)
        val ry = tBase - ts * 0.36f
        // the rules stop short of the pegs, so the mark breathes instead of touching them
        val rule = markHalf - 9f * d
        if (rule > tw / 2f + 15f * d) {
            c.drawLine(cx - rule, ry, cx - tw / 2f - 7f * d, ry, pLine)
            c.drawLine(cx + tw / 2f + 9f * d, ry, cx + rule, ry, pLine)
        }
        // EVILENOR: ink letters on a hard coral shadow, the same trick as the big note
        val base = tBase + 5f * d + ms * 0.78f
        pText.textSize = ms
        pText.letterSpacing = 0.10f
        val so = max(1.5f * d, ms * 0.075f)
        pText.color = Palette.accent
        c.drawText("EVILENOR", cx + so, base + so, pText)
        pText.color = Palette.woodEdge
        c.drawText("EVILENOR", cx, base, pText)
        pText.letterSpacing = 0f
        // underline with a diamond in the middle
        val uy = base + so + 5f * d
        pLine.strokeWidth = 2.2f * d
        pLine.color = Palette.woodEdge
        c.drawLine(cx - rule, uy, cx - 7f * d, uy, pLine)
        c.drawLine(cx + 7f * d, uy, cx + rule, uy, pLine)
        path.rewind()
        path.moveTo(cx, uy - 4.5f * d); path.lineTo(cx + 4.5f * d, uy); path.lineTo(cx, uy + 4.5f * d); path.lineTo(cx - 4.5f * d, uy)
        path.close()
        pFill.color = Palette.accent
        c.drawPath(path, pFill)
        pLine.strokeWidth = 1.6f * d
        c.drawPath(path, pLine)
    }

    /** Half-width of the headstock at height [y]: wide at the top with rounded corners, tapering into the neck at the nut. */
    private fun hwAt(y: Float): Float {
        val s = ((y - woodTop) / max(1f, nutY - woodTop)).coerceIn(0f, 1f)
        val u = ((s - taper) / (1f - taper)).coerceIn(0f, 1f)
        var hw = hwTop + (hwNut - hwTop) * (u * u * (3f - 2f * u))
        val r = 26f * d
        val dy = y - woodTop
        if (dy < r) {
            val q = r - dy
            hw -= r - sqrt(max(0f, r * r - q * q))
        }
        return hw
    }

    private fun neckHw(y: Float): Float =
        hwNut + hwNut * (NECK_FLARE - 1f) * ((y - nutY) / max(1f, height - nutY)).coerceIn(0f, 1.2f)

    /** Name written on the sheet for a line: a string of the tuning (key 0..), or a note in chromatic mode (key 1000 + midi). */
    private fun labelFor(key: Int): String {
        val midi = if (key >= 1000) key - 1000 else tuning?.notes?.getOrNull(key) ?: return ""
        val nm = Notes.name(midi, flats, solfege)
        return "${nm.letter}${nm.accidental}${nm.octave}"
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

        // background: warm gradient, soft colour blobs, a faint dot grid and a peach glow behind the note
        c.drawRect(0f, 0f, w, h, pBg)
        c.drawRect(0f, 0f, w, h, pBlobA)
        c.drawRect(0f, 0f, w, h, pBlobB)
        c.drawPoints(dots, 0, dotsN, pDots)
        c.drawCircle(cx, cy, meterR * 2.2f, pGlowA)
        if (goodMix > 0.01f) {
            // in tune: the whole screen flushes green
            pFill.color = Palette.withAlpha(Palette.good, (goodMix * (if (Palette.dark) 38f else 34f)).toInt())
            c.drawRect(0f, 0f, w, h, pFill)
            pGlowG.alpha = (goodMix * 255f).toInt()
            c.drawCircle(cx, cy, meterR * 2.86f, pGlowG)
        }

        drawTopBar(c)
        drawMeter(c, s)
        drawChips(c)
        if (sn > 0) drawStrings(c, s) else drawPitchClasses(c, s)

        // in-tune pulse
        if (pulse <= 1f) {
            val e = 1f - (1f - pulse) * (1f - pulse)
            pLine.strokeWidth = 4f * d
            pLine.color = Palette.withAlpha(Palette.good, ((1f - pulse) * 170f).toInt())
            c.drawCircle(cx, cy, meterR * (0.55f + 1.1f * e), pLine)
        }
    }

    /**
     * A chunky shape in the style of the site: ink outline, hard offset shadow, and it sinks into its shadow when
     * pressed. Returns how far the face moved (for the icon or text on it).
     */
    private fun chunky(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, fill: Int, down: Boolean, shadow: Float): Float {
        val o = shadow * d
        val m = if (down) o - d else 0f
        rr.set(l + o, t + o, r + o, b + o)
        pFill.color = Palette.hardShadow
        c.drawRoundRect(rr, rad, rad, pFill)
        rr.set(l + m, t + m, r + m, b + m)
        pFill.color = fill
        c.drawRoundRect(rr, rad, rad, pFill)
        pLine.strokeWidth = 2f * d
        pLine.color = Palette.ink
        c.drawRoundRect(rr, rad, rad, pLine)
        return m
    }

    private fun drawTopBar(c: Canvas) {
        // settings
        val gx = gearR.centerX(); val gy = gearR.centerY()
        var m = chunky(c, gx - 20f * d, gy - 20f * d, gx + 20f * d, gy + 20f * d, 20f * d,
            if (pressed == T_GEAR) Palette.surfaceHi else Palette.surface, pressed == T_GEAR, 3f)
        pLine.strokeWidth = 2.2f * d
        pLine.color = Palette.text
        c.drawLine(gx - 8f * d + m, gy - 4.5f * d + m, gx + 8f * d + m, gy - 4.5f * d + m, pLine)
        c.drawLine(gx - 8f * d + m, gy + 4.5f * d + m, gx + 8f * d + m, gy + 4.5f * d + m, pLine)
        pFill.color = Palette.accent
        c.drawCircle(gx + 2.5f * d + m, gy - 4.5f * d + m, 3.2f * d, pFill)
        c.drawCircle(gx - 2.5f * d + m, gy + 4.5f * d + m, 3.2f * d, pFill)

        // support heart
        val hx = heartR.centerX(); val hy = heartR.centerY()
        m = chunky(c, hx - 20f * d, hy - 20f * d, hx + 20f * d, hy + 20f * d, 20f * d,
            if (pressed == T_HEART) Palette.surfaceHi else Palette.surface, pressed == T_HEART, 3f)
        pFill.color = Palette.accent
        c.save()
        c.translate(hx - 10f * d + m, hy - 10.5f * d + m)
        c.scale(20f * d, 20f * d)
        c.drawPath(heart, pFill)
        c.restore()

        if (!updateR.isEmpty) drawUpdateBadge(c)
        // instrument + tuning pill
        m = chunky(c, pillR.left, pillR.top, pillR.right, pillR.bottom, 20f * d,
            if (pressed == T_PILL) Palette.surfaceHi else Palette.surface, pressed == T_PILL, 3f)
        pText.typeface = tfBlack
        pText.textSize = 14f * sp
        pText.color = Palette.text
        pText.textAlign = Paint.Align.CENTER
        centerText(c, pillLabel, pillR.centerX() - 8f * d + m, pillR.centerY() + m)
        val chx = pillR.right - 18f * d + m
        val chy = pillR.centerY() - 1f * d + m
        pLine.strokeWidth = 2.4f * d
        pLine.color = Palette.accent
        c.drawLine(chx - 4.5f * d, chy - 2f * d, chx, chy + 2.5f * d, pLine)
        c.drawLine(chx, chy + 2.5f * d, chx + 4.5f * d, chy - 2f * d, pLine)
    }

    /** A new version: a round button with a download arrow, a progress ring while it loads, a tick when ready. */
    private fun drawUpdateBadge(c: Canvas) {
        val x = updateR.centerX(); val y = updateR.centerY()
        val fill = when (updState) {
            UPD_READY -> Palette.good
            UPD_FAILED -> Palette.warm
            UPD_LOADING -> if (pressed == T_UPDATE) Palette.surfaceHi else Palette.surface
            else -> Palette.accent
        }
        val m = chunky(c, x - 20f * d, y - 20f * d, x + 20f * d, y + 20f * d, 20f * d, fill, pressed == T_UPDATE, 3f)
        val ox = x + m; val oy = y + m
        val ink = if (updState == UPD_LOADING) Palette.accent else if (updState == UPD_READY) 0xFF08281C.toInt() else Palette.onAccent
        pLine.color = ink
        pLine.strokeWidth = 2.4f * d
        if (updState == UPD_READY) {
            c.drawLine(ox - 7f * d, oy, ox - 2f * d, oy + 5f * d, pLine)
            c.drawLine(ox - 2f * d, oy + 5f * d, ox + 7f * d, oy - 5f * d, pLine)
            return
        }
        // arrow into a tray
        c.drawLine(ox, oy - 8f * d, ox, oy + 2f * d, pLine)
        c.drawLine(ox - 4.5f * d, oy - 2.5f * d, ox, oy + 2f * d, pLine)
        c.drawLine(ox + 4.5f * d, oy - 2.5f * d, ox, oy + 2f * d, pLine)
        c.drawLine(ox - 6.5f * d, oy + 7.5f * d, ox + 6.5f * d, oy + 7.5f * d, pLine)
        if (updState == UPD_LOADING) {
            rr.set(ox - 16f * d, oy - 16f * d, ox + 16f * d, oy + 16f * d)
            pLine.strokeWidth = 3f * d
            c.drawArc(rr, -90f, max(8f, updPercent * 3.6f), false, pLine)
        }
    }

    private fun drawMeter(c: Canvas, s: TunerState) {
        val ra = readAlpha
        val frac = (needle / SWEEP).coerceIn(-1f, 1f)
        val cents = frac * 50f
        val a = abs(cents)
        val col = devColor(a)
        val tol = if (engine.pro) 3f else 5f

        drawNote(c, s)

        // frequency and cents: the number shows the true engine value, not the needle. The needle (and
        // `cents` above) is clamped to +-50c for the gauge; a string 500c off must read "-500c", not "-50c".
        val hz = if (s.hasReading) s.hz else 0f
        val key = Math.round(hz * 10f)
        val ck = if (s.hasReading) Math.round(s.cents) else 0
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
            pText.typeface = tfMed
            pText.textSize = 15f * sp
            pText.color = Palette.withAlpha(Palette.textDim, (255f * ra).toInt())
            pText.textAlign = Paint.Align.CENTER
            centerText(c, hzStr, cx, hzY)
        }

        // the drafting sheet: graph paper, the in-tune band, and the pencil drawing the pitch as it goes by.
        // The flat / sharp marks follow the true deviation (they saturate past +-22c either way), not the clamped pencil.
        val fl = if (ra > 0.05f) (-s.cents / 22f).coerceIn(0f, 1f) else 0f
        val sh = if (ra > 0.05f) (s.cents / 22f).coerceIn(0f, 1f) else 0f
        sheet.draw(c, frac, goodMix, ra, col, tol, fl, sh)

        // hint line
        val hint: String
        val hc: Int
        if (micState != 0) {
            hint = when (micState) { 1 -> sMic; 2 -> sMicBlocked; else -> sMicError }
            hc = Palette.warm
        } else if (ringing >= 0) {
            hint = ringHint; hc = Palette.accent
        } else if (!s.hasReading) {
            val t = tuning
            if (engine.allTuned) {
                hint = sAllTuned; hc = Palette.good
            } else {
                hint = if (t == null || t.isChromatic) sPlayAny else sPlay
                hc = Palette.textDim
            }
        } else if (s.inTune) {
            hint = sIn; hc = Palette.good
        } else if (s.cents < 0f) {
            hint = sUp; hc = Palette.warm
        } else {
            hint = sDown; hc = Palette.warm
        }
        pText.typeface = tfBlack
        pText.textSize = 17f * sp
        pText.color = hc
        pText.textAlign = Paint.Align.CENTER
        // the tick and the arrows belong to the tuning hints, not to the "tune by ear" line of a sounding note
        val tuningHint = ringing < 0
        val inTune = tuningHint && micState == 0 && ((s.hasReading && s.inTune) || (!s.hasReading && engine.allTuned))
        val off = if (inTune) 13f * d else 0f
        // on a narrow screen the line gets smaller rather than running under the Note button
        var tw = pText.measureText(hint)
        val room = (if (noteR.isEmpty) width - 12f * d else noteR.left - 6f * d) - cx - off
        if (room > 0f && tw / 2f > room) {
            pText.textSize *= room / (tw / 2f)
            tw = pText.measureText(hint)
        }
        centerText(c, hint, cx + off, hintY)
        if (inTune) {
            val bx = cx - tw / 2f - 4f * d
            pLine.strokeWidth = 3f * d
            pLine.color = Palette.good
            c.drawLine(bx - 9f * d, hintY + 0.5f * d, bx - 4f * d, hintY + 6f * d, pLine)
            c.drawLine(bx - 4f * d, hintY + 6f * d, bx + 6f * d, hintY - 6f * d, pLine)
        } else if (tuningHint && micState == 0 && s.hasReading) {
            // an arrow pointing the way the string has to go
            val up = s.cents < 0f
            val ax = cx - tw / 2f - 18f * d
            pFill.color = hc
            path.rewind()
            if (up) {
                path.moveTo(ax, hintY - 8f * d); path.lineTo(ax - 8f * d, hintY + 5f * d); path.lineTo(ax + 8f * d, hintY + 5f * d)
            } else {
                path.moveTo(ax, hintY + 8f * d); path.lineTo(ax - 8f * d, hintY - 5f * d); path.lineTo(ax + 8f * d, hintY - 5f * d)
            }
            path.close()
            c.drawPath(path, pFill)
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
        val color = Palette.mix(Palette.withAlpha(Palette.textDim, 150), Palette.text, ra)
        if (midi < 0) {
            drawListening(c)
            return
        }
        val key = midi * 4 + (if (flats) 1 else 0) + (if (solfege) 2 else 0)
        if (key != noteKey) { noteKey = key; note = Notes.name(midi, flats, solfege) }
        val nn = note ?: return
        var size = meterR * 0.74f
        val oct = nn.octave.toString()
        pText.textAlign = Paint.Align.LEFT
        pText.typeface = tfBlack
        pText.textSize = size
        val wl0 = pText.measureText(nn.letter)
        val side0 = max(size * 0.42f * 0.62f * nn.accidental.length, size * 0.30f * 0.58f * oct.length)
        val maxW = width * 0.60f
        if (wl0 + side0 > maxW) size *= maxW / (wl0 + side0)
        pText.textSize = size
        val wl = pText.measureText(nn.letter)
        pText.textSize = size * 0.42f
        val wa = if (nn.accidental.isEmpty()) 0f else pText.measureText(nn.accidental)
        pText.textSize = size * 0.30f
        val wo = pText.measureText(oct)
        val sd = max(3f * d, size * 0.035f)
        val total = wl + max(wa, wo) + 8f * d + sd
        val x0 = cx - total / 2f

        // the letter sits on a hard coral shadow (green once it is in tune), like the headings on the site
        val shadow = Palette.withAlpha(Palette.mix(Palette.accent, 0xFF0B6B47.toInt(), goodMix), (255f * (0.35f + 0.65f * ra)).toInt())
        for (pass in 0..1) {
            val ox = if (pass == 0) sd else 0f
            pText.color = if (pass == 0) shadow else color
            pText.typeface = tfBlack
            pText.textSize = size
            c.drawText(nn.letter, x0 + ox, noteBase + ox, pText)
            if (wa > 0f) {
                pText.textSize = size * 0.42f
                c.drawText(nn.accidental, x0 + wl + sd + 5f * d + ox * 0.5f, noteBase - size * 0.46f + ox * 0.5f, pText)
            }
            pText.textSize = size * 0.30f
            if (pass == 1) pText.color = Palette.mix(Palette.textDim, color, 0.55f)
            if (pass == 1) c.drawText(oct, x0 + wl + sd + 5f * d, noteBase, pText)
        }
    }

    private fun drawChips(c: Canvas) {
        pText.typeface = tfBlack
        pText.textSize = 13f * sp
        pText.textAlign = Paint.Align.CENTER
        // reference pitch
        var m = chunky(c, a4R.left, a4R.top, a4R.right, a4R.bottom, chipH / 2f,
            if (pressed == T_A4) Palette.surfaceHi else Palette.surface, pressed == T_A4, 3f)
        pText.color = Palette.text
        centerText(c, a4Text, a4R.centerX() + m, a4R.centerY() + m)
        // auto / manual
        if (!autoR.isEmpty) {
            val fill = if (auto) (if (pressed == T_AUTO) Palette.accentHi else Palette.accent)
            else (if (pressed == T_AUTO) Palette.surfaceHi else Palette.surface)
            m = chunky(c, autoR.left, autoR.top, autoR.right, autoR.bottom, chipH / 2f, fill, pressed == T_AUTO, 3f)
            pText.color = if (auto) Palette.onAccent else Palette.text
            centerText(c, if (auto) sAuto else sManual, autoR.centerX() + m, autoR.centerY() + m)
        }
        // Note: a round button with a pair of beamed eighth notes. Lit, it sounds the exact pitch of any string you
        // tap or slide a finger over; dimmed and struck through, the strings stay silent.
        if (!noteR.isEmpty) {
            val on = refTone
            val fill = if (on) (if (pressed == T_NOTE) Palette.accentHi else Palette.accent)
            else (if (pressed == T_NOTE) Palette.surfaceHi else Palette.surface)
            m = chunky(c, noteR.left, noteR.top, noteR.right, noteR.bottom, noteR.width() / 2f, fill, pressed == T_NOTE, 3f)
            drawNoteIcon(c, noteR.centerX() + m, noteR.centerY() + m, noteR.width() * 0.52f,
                if (on) Palette.onAccent else Palette.textDim, !on)
        }
    }

    /** Two beamed eighth notes in a square of side [size] centred on ([x], [y]); [struck] adds a slash through them. */
    private fun drawNoteIcon(c: Canvas, x: Float, y: Float, size: Float, color: Int, struck: Boolean) {
        val l = x - size / 2f
        val t = y - size / 2f
        pFill.color = color
        pLine.color = color
        // heads (tilted ovals)
        for (k in 0..1) {
            val hx = l + size * (if (k == 0) 0.29f else 0.73f)
            val hy = t + size * (if (k == 0) 0.76f else 0.68f)
            c.save()
            c.rotate(-20f, hx, hy)
            rr.set(hx - size * 0.16f, hy - size * 0.115f, hx + size * 0.16f, hy + size * 0.115f)
            c.drawOval(rr, pFill)
            c.restore()
        }
        // stems
        pLine.strokeWidth = size * 0.075f
        pLine.strokeCap = Paint.Cap.BUTT
        c.drawLine(l + size * 0.435f, t + size * 0.70f, l + size * 0.435f, t + size * 0.23f, pLine)
        c.drawLine(l + size * 0.875f, t + size * 0.62f, l + size * 0.875f, t + size * 0.15f, pLine)
        pLine.strokeCap = Paint.Cap.ROUND
        // beam
        iconPath.rewind()
        iconPath.moveTo(l + size * 0.40f, t + size * 0.20f)
        iconPath.lineTo(l + size * 0.91f, t + size * 0.09f)
        iconPath.lineTo(l + size * 0.91f, t + size * 0.25f)
        iconPath.lineTo(l + size * 0.40f, t + size * 0.36f)
        iconPath.close()
        c.drawPath(iconPath, pFill)
        if (struck) {
            // a ring-coloured halo first, so the slash reads on any background
            pLine.strokeWidth = size * 0.17f
            pLine.color = Palette.surface
            c.drawLine(l + size * 0.06f, t + size * 0.94f, l + size * 0.96f, t + size * 0.04f, pLine)
            pLine.strokeWidth = size * 0.085f
            pLine.color = color
            c.drawLine(l + size * 0.06f, t + size * 0.94f, l + size * 0.96f, t + size * 0.04f, pLine)
        }
    }

    private fun drawStrings(c: Canvas, s: TunerState) {
        val tuned = engine.tuned
        val active = if (ringing >= 0) ringing else if (s.hasReading) s.target else if (!engine.auto) engine.manualIndex else -1
        val goodNow = s.hasReading && s.inTune
        val h = height.toFloat()

        // fretboard with frets and two position dots
        c.drawPath(neckPath, pNeck)
        pLine.strokeWidth = 1.2f * d
        pLine.color = Palette.withAlpha(Palette.woodEdge, 150)
        c.drawPath(neckPath, pLine)
        pLine.strokeWidth = 1.5f * d
        pLine.color = Palette.withAlpha(Palette.fret, 140)
        for (k in 0 until fretN) {
            val hw = neckHw(fretY[k])
            c.drawLine(cx - hw, fretY[k], cx + hw, fretY[k], pLine)
        }
        pFill.color = Palette.withAlpha(Palette.fret, 44)
        if (fretN >= 3) c.drawCircle(cx, (fretY[1] + fretY[2]) / 2f, 4.5f * d, pFill)
        if (fretN >= 5) c.drawCircle(cx, (fretY[3] + fretY[4]) / 2f, 4.5f * d, pFill)

        // headstock: hard shadow, flat peach body with a dark outline, engraved name
        c.save()
        c.translate(4f * d, 4f * d)
        pFill.color = Palette.hardShadow
        c.drawPath(hsPath, pFill)
        c.restore()
        c.drawPath(hsPath, pWood)
        pLine.strokeWidth = 2.6f * d
        pLine.color = Palette.woodEdge
        c.drawPath(hsPath, pLine)
        rr.set(cx - hwNut - d, nutY - 3.5f * d, cx + hwNut + d, nutY + 3.5f * d)
        pFill.color = Palette.nut
        c.drawRoundRect(rr, 3f * d, 3f * d, pFill)
        drawMark(c)

        // strings: post -> nut slot -> down the neck. The string being tuned glows and shivers with the sound.
        val liveAmp = if (s.live) min(3.4f * d, lvl * 5f * d) else 0f
        for (i in 0 until sn) {
            val hot = i == active
            // a string that was just plucked shivers and fades on its own clock, so a strum leaves several moving
            val rt = ringTs[i]
            val amp = if (rt > 0L && clock - rt < RING_MS) {
                3.4f * d * (1f - (clock - rt).toFloat() / RING_MS).coerceIn(0f, 1f)
            } else if (ringing < 0 && hot) liveAmp else 0f
            val tw = (2.7f - 1.5f * i / max(1, sn - 1)) * d + (if (hot) 0.9f * d else 0f)
            val col = when {
                hot -> Palette.mix(Palette.accent, Palette.good, if (goodNow) 1f else 0f)
                wound[i] -> Palette.stringWound
                else -> Palette.stringPlain
            }
            val bx = cx + (slotX[i] - cx) * NECK_FLARE
            if (hot) {
                pLine.strokeWidth = tw + 7f * d
                pLine.color = Palette.withAlpha(col, 55)
                c.drawLine(kx[i], ky[i], slotX[i], nutY, pLine)
                c.drawLine(slotX[i], nutY, bx, h, pLine)
            }
            pLine.strokeWidth = tw
            pLine.color = if (hot) col else Palette.withAlpha(Palette.woodEdge, 175)
            c.drawLine(kx[i], ky[i], slotX[i], nutY, pLine)
            pLine.color = if (hot) col else Palette.withAlpha(col, 215)
            if (amp > 0.2f) {
                path.rewind()
                path.moveTo(slotX[i], nutY)
                for (k in 1..16) {
                    val f = k / 16f
                    val dx = amp * sin(f * 2.4f) * sin(animT * 52f + f * 6f + i * 1.3f)
                    path.lineTo(slotX[i] + (bx - slotX[i]) * f + dx, nutY + (h - nutY) * f)
                }
                c.drawPath(path, pLine)
            } else {
                c.drawLine(slotX[i], nutY, bx, h, pLine)
            }
        }

        pick.draw(c, pressed == T_PICK, animT)

        // tuning keys: a note button per string, with a metal rim
        for (i in 0 until sn) {
            val hot = i == active
            val done = i < tuned.size && tuned[i]
            val sc = if (pressed == i) 0.95f else 1f
            val r = kr * sc
            val shOff = if (pressed == i) 1.5f * d else 3.5f * d
            pFill.color = Palette.hardShadow
            c.drawCircle(kx[i] + shOff, ky[i] + shOff, r, pFill)
            pFill.color = when {
                hot && goodNow -> Palette.good
                hot -> Palette.accent
                done -> Palette.mix(Palette.surface, Palette.good, 0.30f)
                else -> Palette.surface
            }
            c.drawCircle(kx[i], ky[i], r, pFill)
            pLine.strokeWidth = 2.6f * d
            pLine.color = Palette.ink
            c.drawCircle(kx[i], ky[i], r - d, pLine)
            pLine.strokeWidth = 1.2f * d
            pLine.color = Palette.withAlpha(if (hot) Palette.onAccent else Palette.metal, if (hot) 70 else 110)
            c.drawCircle(kx[i], ky[i], r * 0.80f, pLine)
            val onFill = hot
            pText.textAlign = Paint.Align.CENTER
            pText.typeface = tfBlack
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

    /** Idle display: a few bars that dance with the sound the microphone hears, so you can see it is listening. */
    private fun drawListening(c: Canvas) {
        val bars = 9
        val gap = meterR * 0.135f
        val bw = meterR * 0.085f
        val maxH = meterR * 0.74f
        val mid = noteBase - meterR * 0.50f
        val l = lvl.coerceIn(0f, 1f)
        for (i in 0 until bars) {
            val k = i - (bars - 1) / 2f
            val env = 1f - abs(k) / (bars / 2f + 0.6f)
            val wob = 0.5f + 0.5f * sin(animT * (2.3f + i * 0.41f) + i * 1.9f)
            val hgt = bw + maxH * env * (0.06f + 0.94f * l) * (0.45f + 0.55f * wob) + bw * 1.4f * env * (1f - l) * (0.3f + 0.7f * wob)
            val x = cx + k * gap
            rr.set(x - bw / 2f, mid - hgt / 2f, x + bw / 2f, mid + hgt / 2f)
            pFill.color = Palette.withAlpha(Palette.mix(Palette.textDim, Palette.accent, 0.35f + 0.65f * l), 235)
            c.drawRoundRect(rr, bw / 2f, bw / 2f, pFill)
        }
    }

    private fun drawPitchClasses(c: Canvas, s: TunerState) {
        val pc = if (s.hasReading) ((s.midi % 12) + 12) % 12 else -1
        for (i in 0 until 12) {
            val on = i == pc
            pFill.color = Palette.hardShadow
            c.drawCircle(pcX[i] + 3.5f * d, pcY[i] + 3.5f * d, pcR, pFill)
            pFill.color = if (on) (if (s.inTune) Palette.good else Palette.accent) else Palette.surface
            c.drawCircle(pcX[i], pcY[i], pcR, pFill)
            pLine.strokeWidth = 2.4f * d
            pLine.color = Palette.ink
            c.drawCircle(pcX[i], pcY[i], pcR - d, pLine)
            pText.textAlign = Paint.Align.CENTER
            pText.typeface = tfBlack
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
        if (!updateR.isEmpty && updateR.contains(x, y)) return T_UPDATE
        if (a4R.contains(x, y)) return T_A4
        if (!autoR.isEmpty && autoR.contains(x, y)) return T_AUTO
        if (!noteR.isEmpty && noteR.contains(x, y)) return T_NOTE
        val lim = kr * 1.3f
        for (i in 0 until sn) {
            val dx = x - kx[i]
            val dy = y - ky[i]
            if (dx * dx + dy * dy <= lim * lim) return i
        }
        if (micState != 0 && y < chipTop) return T_MIC
        if (sheet.rect.contains(x, y)) return T_SHEET
        if (sn > 0 && pick.contains(x, y)) return T_PICK
        val nk = neckAt(x, y)
        if (nk >= 0) return T_NECK + nk
        return T_NONE
    }

    /** Horizontal position of string [i] at height [y]: from its peg, through its nut slot, down the flaring neck. */
    private fun stringX(i: Int, y: Float): Float =
        if (y <= nutY) kx[i] + (slotX[i] - kx[i]) * (y - ky[i]) / max(1f, nutY - ky[i])
        else slotX[i] + (cx + (slotX[i] - cx) * NECK_FLARE - slotX[i]) * (y - nutY) / max(1f, height - nutY)

    /** The string of the headstock / neck under a finger at ([x], [y]) (only while the Note button is on), or -1. */
    private fun neckAt(x: Float, y: Float): Int {
        if (sn <= 0 || !refTone || y < woodTop) return -1
        var best = -1
        var near = 16f * d
        for (i in 0 until sn) {
            if (y < ky[i]) continue
            val dx = abs(x - stringX(i, y))
            if (dx < near) { near = dx; best = i }
        }
        return best
    }

    /** A finger slid sideways over the strings: every string it crossed sounds, in the order it met them. */
    private fun strum(x: Float, y: Float) {
        if (abs(x - strumX) < 2f * d) return
        for (i in 0 until sn) strumXs[i] = if (y >= ky[i]) stringX(i, y) else Float.NaN
        val n = Strum.crossed(strumX, x, strumXs, sn, strumHit)
        strumX = x
        val h = host ?: return
        for (k in 0 until n) {
            val i = strumHit[k]
            // the same string again only after the finger has really left it (turning back, not trembling on it)
            if (i == strumLast && !strumLeft) continue
            strumLast = i
            strumLeft = false
            h.onNeckString(i)
        }
        if (strumLast in 0 until sn && y >= ky[strumLast] && abs(x - stringX(strumLast, y)) >= 8f * d) strumLeft = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                strumX = e.x; strumLast = -1; strumLeft = false
                downTarget = hit(e.x, e.y)
                if (downTarget >= T_NECK) {
                    // a string sounds the moment the finger lands on it, like a real one, and a slide goes on from there
                    pressed = T_NONE
                    strumLast = downTarget - T_NECK
                    host?.onNeckString(strumLast)
                } else pressed = downTarget
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                // a slide that starts on the donate pick is a strum too: the strings run right behind it
                val fromPick = downTarget == T_PICK && abs(e.x - downX) > 14f * d
                if (fromPick && refTone) pressed = T_NONE
                if (refTone && sn > 0 && (downTarget == T_NONE || downTarget >= T_NECK || fromPick) && e.y >= woodTop) strum(e.x, e.y)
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
            t == T_NOTE -> h.onToggleNote()
            t == T_PICK -> h.onDonate()
            t == T_UPDATE -> h.onUpdate()
            t == T_SHEET -> { if (!engine.s.hasReading) sign(false) }
            t >= T_NECK -> h.onNeckString(t - T_NECK)
            t >= 0 -> h.onString(t)
        }
    }

    companion object {
        private const val SWEEP = 62f
        private const val ARC = 68f
        private const val DEG = 0.017453292f
        private const val TICKS = 21
        private const val MAXS = 16
        private const val FRETS = 16
        private const val NECK_FLARE = 1.14f
        private const val T_NONE = -1
        private const val T_GEAR = 100
        private const val T_HEART = 101
        private const val T_PILL = 102
        private const val T_A4 = 103
        private const val T_AUTO = 104
        private const val T_MIC = 105
        private const val T_NOTE = 106
        private const val T_PICK = 107
        private const val T_UPDATE = 108
        private const val T_SHEET = 109
        /** States of the update badge, see [setUpdate]. */
        const val UPD_NONE = 0
        const val UPD_AVAILABLE = 1
        const val UPD_LOADING = 2
        const val UPD_READY = 3
        const val UPD_FAILED = 4
        private const val INTRO_DELAY_MS = 500L
        private const val INTRO_STEP_MS = 190L
        /** Hit codes T_NECK + i: string i of the neck / headstock (only while the Note button is on). */
        private const val T_NECK = 200
        private const val RING_MS = 2600L
        // single-row headstocks: height (dp) of the band for the maker's mark, and the least / most for the pick's
        private const val MARK_BAND_DP = 66f
        private const val PICK_BAND_MIN_DP = 62f
        private const val PICK_BAND_MAX_DP = 80f
    }
}
