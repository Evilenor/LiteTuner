// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.evilenor.tuner.update.UpdateController
import com.evilenor.tuner.update.Updater

/** A small pill switch drawn by hand (same look in both themes, no widget theming needed). */
class PillSwitch(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pos = 0f
    var onChange: ((Boolean) -> Unit)? = null
    var checked = false
        set(v) { field = v; pos = if (v) 1f else 0f; invalidate() }

    init {
        setOnClickListener { toggle() }
    }

    fun toggle() {
        checked = !checked
        pos = if (checked) 0f else 1f
        val to = if (checked) 1f else 0f
        val a = ValueAnimator.ofFloat(pos, to)
        a.duration = 140
        a.addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        a.start()
        onChange?.invoke(checked)
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((52 * d).toInt(), (32 * d).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.color = Palette.mix(Palette.outline, Palette.accent, pos)
        c.drawRoundRect(2 * d, 2 * d, w - 2 * d, h - 2 * d, h, h, p)
        val r = h / 2f - 6 * d
        val x = (h / 2f) + (w - h) * pos
        p.color = Palette.mix(Palette.textDim, 0xFFFFFFFF.toInt(), pos)
        c.drawCircle(x, h / 2f, r + 1.5f * d, p)
    }
}

/** A back chevron that points the right way in left-to-right and right-to-left languages. */
private class Chevron(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 2.4f * d
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        p.color = Palette.text
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val s = if (rtl) -1f else 1f
        c.drawLine(cx + 3f * d * s, cy - 8f * d, cx - 4f * d * s, cy, p)
        c.drawLine(cx - 4f * d * s, cy, cx + 3f * d * s, cy + 8f * d, p)
    }
}

/** Settings, built in code like the rest of the app (no layout files, nothing inflated). */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var upd: UpdateController
    private lateinit var list: LinearLayout
    private var insetBottom = 0

    private lateinit var updTitle: TextView
    private lateinit var updSub: TextView
    private lateinit var updBtn: TextView

    private fun dp(v: Float) = Ui.dp(this, v)

    private class ValueRow(val view: View, val value: TextView)

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        Palette.apply(Palette.isDark(this, prefs.theme))
        super.onCreate(savedInstanceState)
        Ui.window(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(12f), dp(6f), dp(20f), dp(6f))
        val back = Chevron(this)
        back.background = Ui.tap(this, Palette.surface, 22f)
        back.setOnClickListener { finish() }
        top.addView(back, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        val title = Ui.label(this, getString(R.string.settings_title), 22f, Palette.text, true)
        val tp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        tp.marginStart = dp(14f)
        top.addView(title, tp)
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56f)))

        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(16f), dp(8f), dp(16f), dp(24f))
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(FrameLayout(this).also { it.addView(root) })

        Ui.insets(root) { l, t, r, b ->
            insetBottom = b
            root.setPadding(l, t, r, b)
        }

        upd = UpdateController(this) { renderUpdate() }
        build()
        upd.restore()
        renderUpdate()
    }

    override fun onResume() {
        super.onResume()
        upd.onResume()
    }

    override fun onPause() {
        upd.stop()
        super.onPause()
    }

    // ------------------------------------------------------------------------------------------------------------
    // content
    // ------------------------------------------------------------------------------------------------------------

    private fun build() {
        // ---- tuning ----
        section(getString(R.string.sec_tuning))
        var c = card()
        val a4 = valueRow(getString(R.string.set_a4), null, getString(R.string.a4_value, prefs.a4))
        a4.view.setOnClickListener {
            Sheet.a4Picker(this, insetBottom, prefs) { a4.value.text = getString(R.string.a4_value, prefs.a4) }
        }
        add(c, a4.view)
        val head = valueRow(getString(R.string.set_headstock), getString(R.string.set_headstock_sub), headstockLabel())
        head.view.setOnClickListener {
            Sheet.choice(
                this, insetBottom, getString(R.string.set_headstock),
                listOf(getString(R.string.headstock_split), getString(R.string.headstock_inline)), if (prefs.split) 0 else 1
            ) { prefs.split = it == 0; head.value.text = headstockLabel() }
        }
        add(c, head.view)
        val notation = valueRow(getString(R.string.set_notation), null, notationLabel())
        notation.view.setOnClickListener {
            Sheet.choice(
                this, insetBottom, getString(R.string.set_notation),
                listOf(getString(R.string.notation_letters), getString(R.string.notation_solfege)), if (prefs.solfege) 1 else 0
            ) { prefs.solfege = it == 1; notation.value.text = notationLabel() }
        }
        add(c, notation.view)
        val acc = valueRow(getString(R.string.set_accidentals), null, accLabel())
        acc.view.setOnClickListener {
            Sheet.choice(
                this, insetBottom, getString(R.string.set_accidentals),
                listOf(getString(R.string.acc_sharps), getString(R.string.acc_flats)), if (prefs.flats) 1 else 0
            ) { prefs.flats = it == 1; acc.value.text = accLabel() }
        }
        add(c, acc.view)
        val prec = valueRow(getString(R.string.set_precision), getString(R.string.set_precision_sub), precLabel())
        prec.view.setOnClickListener {
            Sheet.choice(
                this, insetBottom, getString(R.string.set_precision),
                listOf(getString(R.string.prec_strict), getString(R.string.prec_relaxed)), if (prefs.strict) 0 else 1
            ) { prefs.strict = it == 0; prec.value.text = precLabel() }
        }
        add(c, prec.view, last = true)

        // ---- sound and feel ----
        section(getString(R.string.sec_feedback))
        c = card()
        add(c, switchRow(getString(R.string.set_tapsound), getString(R.string.set_tapsound_sub), prefs.tapSound) { prefs.tapSound = it })
        add(c, switchRow(getString(R.string.set_ding), null, prefs.ding) { prefs.ding = it })
        add(c, switchRow(getString(R.string.set_haptics), null, prefs.haptics) { prefs.haptics = it }, last = true)

        // ---- display ----
        section(getString(R.string.sec_display))
        c = card()
        val theme = valueRow(getString(R.string.set_theme), null, themeLabel())
        theme.view.setOnClickListener {
            Sheet.choice(
                this, insetBottom, getString(R.string.set_theme),
                listOf(getString(R.string.theme_system), getString(R.string.theme_dark), getString(R.string.theme_light)), prefs.theme
            ) { prefs.theme = it; recreate() }
        }
        add(c, theme.view)
        add(c, switchRow(getString(R.string.set_keepon), null, prefs.keepOn) { prefs.keepOn = it }, last = true)

        // ---- updates ----
        section(getString(R.string.sec_updates))
        c = card()
        add(c, switchRow(getString(R.string.set_autoupdate), getString(R.string.set_autoupdate_sub), prefs.autoUpdate) { prefs.autoUpdate = it })
        add(c, updateRow(), last = true)

        // ---- support ----
        section(getString(R.string.sec_support))
        c = card()
        val donate = actionRow(getString(R.string.donate_button), getString(R.string.donate_sub), if (Palette.dark) 0xFFFF6B8A.toInt() else 0xFFE04570.toInt())
        donate.setOnClickListener { open(MainActivity.DONATE_URL) }
        add(c, donate)
        val src = actionRow(getString(R.string.set_source), "github.com/Evilenor/PencilTune", Palette.accentHi)
        src.setOnClickListener { open("https://github.com/Evilenor/PencilTune") }
        add(c, src)
        val diag = actionRow(getString(R.string.set_diag), getString(R.string.set_diag_sub), Palette.accentHi)
        diag.setOnClickListener { startActivity(Intent(this, DiagActivity::class.java)) }
        add(c, diag, last = true)

        // ---- about ----
        section(getString(R.string.sec_about))
        c = card()
        val about = valueRow(getString(R.string.about), null, Updater.installedVersion(this))
        about.view.setOnClickListener {
            Sheet.message(
                this, insetBottom, getString(R.string.about),
                getString(R.string.about_message, Updater.installedVersion(this)), getString(R.string.ok)
            )
        }
        add(c, about.view, last = true)

        val foot = Ui.label(this, getString(R.string.footer), 14f, Palette.textDim)
        foot.typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        foot.gravity = Gravity.CENTER
        foot.setPadding(0, dp(28f), 0, dp(8f))
        list.addView(foot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun headstockLabel() = getString(if (prefs.split) R.string.headstock_split else R.string.headstock_inline)
    private fun notationLabel() = getString(if (prefs.solfege) R.string.notation_solfege_short else R.string.notation_letters_short)
    private fun accLabel() = getString(if (prefs.flats) R.string.acc_flats else R.string.acc_sharps)
    private fun precLabel() = getString(if (prefs.strict) R.string.prec_strict else R.string.prec_relaxed)
    private fun themeLabel() = getString(
        when (prefs.theme) { 1 -> R.string.theme_dark; 2 -> R.string.theme_light; else -> R.string.theme_system }
    )

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { Ui.toast(this, url) }
    }

    // ------------------------------------------------------------------------------------------------------------
    // update row
    // ------------------------------------------------------------------------------------------------------------

    private fun updateRow(): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(18f), dp(12f), dp(12f), dp(12f))
        r.minimumHeight = dp(64f)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        updTitle = Ui.label(this, "", 16f, Palette.text)
        updSub = Ui.label(this, "", 13f, Palette.textDim)
        updSub.setPadding(0, dp(3f), 0, 0)
        col.addView(updTitle)
        col.addView(updSub)
        r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        updBtn = Ui.label(this, "", 14f, Palette.onAccent, true)
        updBtn.gravity = Gravity.CENTER
        updBtn.minHeight = dp(40f)
        updBtn.setPadding(dp(18f), 0, dp(18f), 0)
        updBtn.background = Ui.tap(this, Palette.accent, 20f)
        r.addView(updBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        updBtn.setOnClickListener {
            if (upd.phase == UpdateController.Phase.NONE) upd.check(true) else upd.primary()
        }
        col.setOnClickListener {
            val i = upd.info
            if (i != null && i.notes.isNotEmpty()) {
                val text = i.notes.replace(Regex("(?m)^#+\\s*"), "").replace("**", "").replace("`", "")
                    .replace(Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)"), "$1")
                Sheet.message(this, insetBottom, getString(R.string.whats_new, i.version), text, getString(R.string.ok))
            }
        }
        return r
    }

    private fun renderUpdate() {
        if (!::updTitle.isInitialized) return
        val v = upd.info?.version ?: ""
        updBtn.isEnabled = true
        updBtn.alpha = 1f
        when (upd.phase) {
            UpdateController.Phase.NONE -> {
                updTitle.text = getString(R.string.check_update)
                updSub.text = if (upd.isChecking) getString(R.string.update_checking) else getString(R.string.set_version, Updater.installedVersion(this))
                updBtn.text = getString(R.string.check_now)
                if (upd.isChecking) { updBtn.isEnabled = false; updBtn.alpha = 0.5f }
            }
            UpdateController.Phase.AVAILABLE -> {
                updTitle.text = getString(R.string.update_available, v)
                updSub.text = getString(R.string.update_tap_notes)
                updBtn.text = getString(R.string.update)
            }
            UpdateController.Phase.DOWNLOADING -> {
                updTitle.text = getString(R.string.update_downloading, upd.percent)
                updSub.text = getString(R.string.set_version, Updater.installedVersion(this))
                updBtn.text = getString(R.string.update_cancel)
                if (upd.cancelling) { updBtn.isEnabled = false; updBtn.alpha = 0.5f }
            }
            UpdateController.Phase.READY -> {
                updTitle.text = getString(R.string.update_ready, v)
                updSub.text = getString(R.string.update_tap_notes)
                updBtn.text = getString(R.string.update_install)
            }
            UpdateController.Phase.FAILED -> {
                updTitle.text = getString(R.string.update_failed)
                updSub.text = getString(R.string.set_version, Updater.installedVersion(this))
                updBtn.text = getString(R.string.update)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // row builders
    // ------------------------------------------------------------------------------------------------------------

    private fun section(text: String) {
        val t = Ui.label(this, text, 13f, Palette.accentHi, true)
        t.letterSpacing = 0.04f
        t.setPadding(dp(8f), dp(22f), dp(8f), dp(8f))
        list.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = Ui.rounded(Palette.surface, dp(22f).toFloat(), Palette.outline, 1)
        list.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return c
    }

    private fun add(card: LinearLayout, row: View, last: Boolean = false) {
        card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!last) {
            val line = View(this)
            line.setBackgroundColor(Palette.withAlpha(Palette.outline, 150))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            lp.marginStart = dp(18f)
            card.addView(line, lp)
        }
    }

    private fun titleCol(title: String, sub: String?): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(Ui.label(this, title, 16f, Palette.text))
        if (!sub.isNullOrEmpty()) {
            val s = Ui.label(this, sub, 13f, Palette.textDim)
            s.setPadding(0, dp(3f), 0, 0)
            col.addView(s)
        }
        return col
    }

    private fun baseRow(): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.minimumHeight = dp(60f)
        r.setPadding(dp(18f), dp(10f), dp(16f), dp(10f))
        r.background = Ui.tap(this, 0, 22f)
        return r
    }

    private fun valueRow(title: String, sub: String?, value: String): ValueRow {
        val r = baseRow()
        r.addView(titleCol(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val v = Ui.label(this, value, 15f, Palette.accentHi, true)
        v.gravity = Gravity.END
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginStart = dp(12f)
        r.addView(v, lp)
        return ValueRow(r, v)
    }

    private fun switchRow(title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit): View {
        val r = baseRow()
        r.addView(titleCol(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val s = PillSwitch(this)
        s.checked = on
        s.onChange = change
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginStart = dp(12f)
        r.addView(s, lp)
        r.setOnClickListener { s.toggle() }
        return r
    }

    private fun actionRow(title: String, sub: String?, dot: Int): View {
        val r = baseRow()
        val d = View(this)
        d.background = Ui.rounded(dot, dp(5f).toFloat())
        val dl = LinearLayout.LayoutParams(dp(10f), dp(10f))
        dl.marginEnd = dp(14f)
        r.addView(d, dl)
        r.addView(titleCol(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }
}
