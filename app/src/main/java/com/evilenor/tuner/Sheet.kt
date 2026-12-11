// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.evilenor.tuner.music.Instrument
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes

/** A scroll view that never grows taller than [maxPx]. */
class MaxHeightScroll(ctx: Context, private val maxPx: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST))
    }
}

/** A bottom sheet built in code, in the colours of the current theme. Used for every picker and message. */
class Sheet(private val ctx: Context, bottomInset: Int) {

    private val dlg = Dialog(ctx, R.style.Theme_PencilTune_Sheet)
    val body = LinearLayout(ctx)
    private val root = LinearLayout(ctx)

    private fun dp(v: Float) = Ui.dp(ctx, v)

    init {
        root.orientation = LinearLayout.VERTICAL
        val r = dp(26f).toFloat()
        val bg = GradientDrawable()
        bg.setColor(Palette.surface)
        bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        root.background = bg
        root.setPadding(dp(20f), dp(10f), dp(20f), dp(16f) + bottomInset)
        val handle = View(ctx)
        handle.background = Ui.rounded(Palette.outline, dp(2f).toFloat())
        val hp = LinearLayout.LayoutParams(dp(40f), dp(4f))
        hp.gravity = Gravity.CENTER_HORIZONTAL
        hp.bottomMargin = dp(14f)
        root.addView(handle, hp)
        body.orientation = LinearLayout.VERTICAL
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dlg.setContentView(root)
        dlg.window?.let {
            it.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            it.setGravity(Gravity.BOTTOM)
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.setCanceledOnTouchOutside(true)
    }

    fun title(text: String): TextView {
        val t = Ui.label(ctx, text, 20f, Palette.text, true)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(14f)
        body.addView(t, lp)
        return t
    }

    fun add(v: View, topMarginDp: Float = 0f): View {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(topMarginDp)
        body.addView(v, lp)
        return v
    }

    fun show() { try { dlg.show() } catch (_: Throwable) { } }
    fun dismiss() { try { dlg.dismiss() } catch (_: Throwable) { } }

    companion object {

        fun row(ctx: Context, title: String, sub: String?, selected: Boolean, click: () -> Unit): View {
            val r = LinearLayout(ctx)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.minimumHeight = Ui.dp(ctx, 56f)
            r.setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 8f), Ui.dp(ctx, 14f), Ui.dp(ctx, 8f))
            r.background = Ui.tap(ctx, if (selected) Palette.withAlpha(Palette.accent, 46) else 0, 14f)
            val col = LinearLayout(ctx)
            col.orientation = LinearLayout.VERTICAL
            col.addView(Ui.label(ctx, title, 16f, Palette.text, selected))
            if (!sub.isNullOrEmpty()) {
                val s = Ui.label(ctx, sub, 13f, Palette.textDim)
                s.setPadding(0, Ui.dp(ctx, 3f), 0, 0)
                col.addView(s)
            }
            r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (selected) r.addView(Ui.label(ctx, "\u2713", 18f, Palette.accentHi, true))
            r.setOnClickListener { click() }
            return r
        }

        fun chip(ctx: Context, text: String, selected: Boolean, click: () -> Unit): TextView {
            val t = Ui.label(ctx, text, 14.5f, if (selected) Palette.onAccent else Palette.text, true)
            t.gravity = Gravity.CENTER
            t.setPadding(Ui.dp(ctx, 16f), 0, Ui.dp(ctx, 16f), 0)
            t.minHeight = Ui.dp(ctx, 40f)
            t.background = Ui.tap(ctx, if (selected) Palette.accent else Palette.surfaceHi, 20f)
            t.setOnClickListener { click() }
            return t
        }

        fun noteList(t: com.evilenor.tuner.music.Tuning, flats: Boolean, solfege: Boolean): String {
            val sb = StringBuilder()
            for (n in t.notes) {
                if (sb.isNotEmpty()) sb.append("  ")
                val nm = Notes.name(n, flats, solfege)
                sb.append(nm.letter).append(nm.accidental)
            }
            return sb.toString()
        }

        /** Instrument chips on top, that instrument's tunings below. */
        fun tuningPicker(act: Activity, bottomInset: Int, prefs: Prefs, onChanged: () -> Unit) {
            val sh = Sheet(act, bottomInset)
            sh.title(act.getString(R.string.sheet_tuning))
            val inst: Instrument = Instruments.find(prefs.instrument)
            val chips = HorizontalScrollView(act)
            chips.isHorizontalScrollBarEnabled = false
            chips.overScrollMode = View.OVER_SCROLL_NEVER
            val chipRow = LinearLayout(act)
            chipRow.orientation = LinearLayout.HORIZONTAL
            chips.addView(chipRow)
            sh.add(chips)
            val list = LinearLayout(act)
            list.orientation = LinearLayout.VERTICAL
            val scroll = MaxHeightScroll(act, (act.resources.displayMetrics.heightPixels * 0.5f).toInt())
            scroll.isVerticalScrollBarEnabled = false
            scroll.overScrollMode = View.OVER_SCROLL_NEVER
            scroll.addView(list)
            sh.add(scroll, 12f)

            refresh(act, prefs, sh, inst, chipRow, list, onChanged)
            sh.show()
        }

        /** Rebuilds the chips and the tuning rows for [inst]. */
        private fun refresh(
            act: Activity, prefs: Prefs, sh: Sheet, inst: Instrument,
            chipRow: LinearLayout, list: LinearLayout, onChanged: () -> Unit
        ) {
            chipRow.removeAllViews()
            for (i in Instruments.all) {
                val c = chip(act, act.getString(i.nameRes), i.id == inst.id) {
                    if (i.tunings.size == 1) {
                        prefs.instrument = i.id
                        prefs.setTuningId(i.id, i.tunings[0].id)
                        onChanged()
                        sh.dismiss()
                    } else {
                        refresh(act, prefs, sh, i, chipRow, list, onChanged)
                    }
                }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = Ui.dp(act, 8f)
                chipRow.addView(c, lp)
            }
            list.removeAllViews()
            val current = if (prefs.instrument == inst.id) inst.tuning(prefs.tuningId(inst.id)).id else null
            for (t in inst.tunings) {
                val sub = if (t.isChromatic) null else noteList(t, prefs.flats, prefs.solfege)
                list.addView(row(act, act.getString(t.nameRes), sub, t.id == current) {
                    prefs.instrument = inst.id
                    prefs.setTuningId(inst.id, t.id)
                    onChanged()
                    sh.dismiss()
                })
            }
        }

        fun a4Picker(act: Activity, bottomInset: Int, prefs: Prefs, onChanged: () -> Unit) {
            val sh = Sheet(act, bottomInset)
            sh.title(act.getString(R.string.sheet_a4))
            var v = prefs.a4
            val big = Ui.label(act, "", 46f, Palette.text, true)
            big.gravity = Gravity.CENTER
            big.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            val seek = SeekBar(act)
            seek.max = Notes.A4_MAX - Notes.A4_MIN
            seek.progressTintList = ColorStateList.valueOf(Palette.accent)
            seek.thumbTintList = ColorStateList.valueOf(Palette.accentHi)
            seek.progressBackgroundTintList = ColorStateList.valueOf(Palette.outline)

            fun set(n: Int, fromSeek: Boolean) {
                v = n.coerceIn(Notes.A4_MIN, Notes.A4_MAX)
                big.text = act.getString(R.string.a4_value, v)
                if (!fromSeek) seek.progress = v - Notes.A4_MIN
                prefs.a4 = v
                onChanged()
            }

            fun stepper(sign: String, delta: Int): TextView {
                val b = Ui.label(act, sign, 26f, Palette.text, true)
                b.gravity = Gravity.CENTER
                b.background = Ui.tap(act, Palette.surfaceHi, 28f)
                b.setOnClickListener { set(v + delta, false) }
                return b
            }

            val line = LinearLayout(act)
            line.orientation = LinearLayout.HORIZONTAL
            line.gravity = Gravity.CENTER_VERTICAL
            val size = Ui.dp(act, 56f)
            line.addView(stepper("\u2212", -1), LinearLayout.LayoutParams(size, size))
            line.addView(big, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(stepper("+", 1), LinearLayout.LayoutParams(size, size))
            sh.add(line)
            big.text = act.getString(R.string.a4_value, v)
            seek.progress = v - Notes.A4_MIN
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) set(Notes.A4_MIN + p, true)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
            sh.add(seek, 14f)
            val reset = Ui.label(act, act.getString(R.string.a4_reset), 15f, Palette.accentHi, true)
            reset.gravity = Gravity.CENTER
            reset.minHeight = Ui.dp(act, 48f)
            reset.background = Ui.tap(act, 0, 14f)
            reset.setOnClickListener { set(Notes.A4_DEFAULT.toInt(), false) }
            sh.add(reset, 8f)
            sh.show()
        }

        fun choice(act: Activity, bottomInset: Int, title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
            val sh = Sheet(act, bottomInset)
            sh.title(title)
            for (i in options.indices) {
                sh.add(row(act, options[i], null, i == selected) {
                    onPick(i)
                    sh.dismiss()
                })
            }
            sh.show()
        }

        fun message(act: Activity, bottomInset: Int, title: String, text: String, button: String) {
            val sh = Sheet(act, bottomInset)
            sh.title(title)
            val sc = MaxHeightScroll(act, (act.resources.displayMetrics.heightPixels * 0.55f).toInt())
            sc.isVerticalScrollBarEnabled = false
            val t = Ui.label(act, text, 15f, Palette.textDim)
            t.setLineSpacing(0f, 1.15f)
            sc.addView(t)
            sh.add(sc)
            val ok = Ui.label(act, button, 16f, Palette.onAccent, true)
            ok.gravity = Gravity.CENTER
            ok.minHeight = Ui.dp(act, 52f)
            ok.background = Ui.tap(act, Palette.accent, 26f)
            ok.setOnClickListener { sh.dismiss() }
            sh.add(ok, 18f)
            sh.show()
        }
    }
}
