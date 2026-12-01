// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.content.Context
import android.content.res.Configuration

/**
 * The colours of the app, in code (no resource lookups while drawing). Two moods built from the two sites that inspired
 * LiteTuner: a deep violet night (Sosu-style, seed #8E4DFF) and a warm cream day (The Evilenor, #FBF3EB).
 */
object Palette {
    var dark = true
        private set

    var bg0 = 0
    var bg1 = 0
    var surface = 0
    var surfaceHi = 0
    var outline = 0
    var text = 0
    var textDim = 0
    var accent = 0
    var accentHi = 0
    var good = 0
    var warm = 0
    var bad = 0
    var onAccent = 0
    var scrim = 0

    init { apply(true) }

    fun apply(dark: Boolean) {
        this.dark = dark
        if (dark) {
            bg0 = 0xFF1B1827.toInt(); bg1 = 0xFF100E19.toInt()
            surface = 0xFF262235.toInt(); surfaceHi = 0xFF322D47.toInt(); outline = 0xFF433C5E.toInt()
            text = 0xFFF5F1FF.toInt(); textDim = 0xFF9E97B8.toInt()
            accent = 0xFF8E4DFF.toInt(); accentHi = 0xFFB890FF.toInt()
            good = 0xFF3FE0A0.toInt(); warm = 0xFFFFB26B.toInt(); bad = 0xFFFF6B7A.toInt()
            onAccent = 0xFFFFFFFF.toInt(); scrim = 0xB3000000.toInt()
        } else {
            bg0 = 0xFFFBF3EB.toInt(); bg1 = 0xFFF3E4D5.toInt()
            surface = 0xFFFFFAF4.toInt(); surfaceHi = 0xFFF0E0D0.toInt(); outline = 0xFFDFCDBB.toInt()
            text = 0xFF2B2233.toInt(); textDim = 0xFF7D6F84.toInt()
            accent = 0xFF7A35E8.toInt(); accentHi = 0xFF5B1FC2.toInt()
            good = 0xFF0E9E68.toInt(); warm = 0xFFE07A22.toInt(); bad = 0xFFD63F4B.toInt()
            onAccent = 0xFFFFFFFF.toInt(); scrim = 0x66000000
        }
    }

    /** [theme]: 0 = follow the system, 1 = dark, 2 = light. */
    fun isDark(ctx: Context, theme: Int): Boolean = when (theme) {
        1 -> true
        2 -> false
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val ia = 1f - k
        val al = ((a ushr 24) * ia + (b ushr 24) * k).toInt()
        val r = (((a shr 16) and 255) * ia + ((b shr 16) and 255) * k).toInt()
        val g = (((a shr 8) and 255) * ia + ((b shr 8) and 255) * k).toInt()
        val bl = ((a and 255) * ia + (b and 255) * k).toInt()
        return (al shl 24) or (r shl 16) or (g shl 8) or bl
    }
}
