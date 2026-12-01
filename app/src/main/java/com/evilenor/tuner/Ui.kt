// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast

/** Small UI helpers shared by the screens. */
object Ui {

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()

    fun toast(ctx: Context, res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_SHORT).show()

    /** Draws behind the status and navigation bars on every Android version, in the colours of the current theme. */
    @Suppress("DEPRECATION")
    fun window(activity: Activity) {
        val w = activity.window
        // Touching decorView installs the decor. insetsController / setDecorFitsSystemWindows crash (NPE on API 35)
        // when they are used before setContentView has created it.
        w.decorView
        w.setBackgroundDrawable(ColorDrawable(Palette.bg0))
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
        } else {
            var f = w.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!Palette.dark && Build.VERSION.SDK_INT >= 23) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (!Palette.dark && Build.VERSION.SDK_INT >= 26) f = f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            w.decorView.systemUiVisibility = f
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val c = w.insetsController
            if (c != null) {
                val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                c.setSystemBarsAppearance(if (Palette.dark) 0 else mask, mask)
            }
        }
        if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 28) {
            w.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /** Reports the system bar sizes (left, top, right, bottom in pixels) whenever they change. */
    @Suppress("DEPRECATION")
    fun insets(root: View, onInsets: (Int, Int, Int, Int) -> Unit) {
        root.setOnApplyWindowInsetsListener { _, ins ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                onInsets(i.left, i.top, i.right, i.bottom)
            } else {
                onInsets(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            }
            ins
        }
        root.requestApplyInsets()
    }

    fun rounded(color: Int, radius: Float, stroke: Int = 0, strokePx: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.cornerRadius = radius
        g.setColor(color)
        if (strokePx > 0) g.setStroke(strokePx, stroke)
        return g
    }

    fun ripple(base: Drawable?, color: Int): Drawable = RippleDrawable(ColorStateList.valueOf(color), base, null)

    /** A pill / card background with a ripple that works in both themes. */
    fun tap(ctx: Context, fill: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): Drawable {
        val r = radiusDp * ctx.resources.displayMetrics.density
        val s = (strokeDp * ctx.resources.displayMetrics.density).toInt()
        return ripple(rounded(fill, r, strokeColor, s), Palette.withAlpha(Palette.accent, 60))
    }

    fun label(ctx: Context, text: CharSequence, sp: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(color)
        t.typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
        t.includeFontPadding = false
        return t
    }
}
