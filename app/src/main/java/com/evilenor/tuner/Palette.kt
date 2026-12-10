// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.content.Context
import android.content.res.Configuration

/**
 * The colours of the app, in code (no resource lookups while drawing). They come from The Evilenor's own site:
 * warm cream (#FBF3EB), peach (#E3C2B4), a coral-to-orange accent (#FF5E7E / #FF9F43) and chunky ink outlines with
 * hard offset shadows. Night is the same palette on a warm ink background; green means "in tune" in both.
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

    /** Outline colour of the chunky shapes, and the hard offset shadow behind them. */
    var ink = 0
    var hardShadow = 0
    /** Peach glow behind the note. */
    var glow = 0

    // the drafting sheet at the top: paper, the graph-paper lines (fine, and every fifth) and the pencil line
    var paper = 0
    var gridMinor = 0
    var gridMajor = 0
    var pencil = 0

    // the instrument: headstock, fretboard, frets, nut, strings and the rim of the tuning keys
    var wood0 = 0
    var wood1 = 0
    var woodEdge = 0
    var board0 = 0
    var board1 = 0
    var fret = 0
    var nut = 0
    var stringWound = 0
    var stringPlain = 0
    var metal = 0

    init { apply(true) }

    fun apply(dark: Boolean) {
        this.dark = dark
        if (dark) {
            bg0 = 0xFF1C1519.toInt(); bg1 = 0xFF100B0F.toInt()
            surface = 0xFF2A2128.toInt(); surfaceHi = 0xFF3A2E37.toInt(); outline = 0xFF4E3F49.toInt()
            text = 0xFFFBF3EB.toInt(); textDim = 0xFFB5A4AC.toInt()
            accent = 0xFFFF5E7E.toInt(); accentHi = 0xFFFF9F43.toInt()
            good = 0xFF3FE0A0.toInt(); warm = 0xFFFFB26B.toInt(); bad = 0xFFFF6B7A.toInt()
            onAccent = 0xFF24101A.toInt(); scrim = 0xB3000000.toInt()
            ink = 0xFFF3E6DC.toInt(); hardShadow = 0xFF000000.toInt(); glow = 0xFFE3C2B4.toInt()
            wood0 = 0xFFEACBB9.toInt(); wood1 = 0xFFD9AE9D.toInt(); woodEdge = 0xFF24101A.toInt()
            board0 = 0xFF2E2430.toInt(); board1 = 0xFF1A1219.toInt(); fret = 0xFF8B7A87.toInt()
            nut = 0xFFFBF3EB.toInt(); stringWound = 0xFFFFC38A.toInt(); stringPlain = 0xFFF0E7E1.toInt()
            metal = 0xFFE3C2B4.toInt()
            paper = 0xFF2F252D.toInt(); gridMinor = 0x1AFBF3EB; gridMajor = 0x33FBF3EB; pencil = 0xFFFBF3EB.toInt()
        } else {
            bg0 = 0xFFFBF3EB.toInt(); bg1 = 0xFFF3E4D5.toInt()
            surface = 0xFFFFFAF4.toInt(); surfaceHi = 0xFFF5E4D3.toInt(); outline = 0xFFDFCDBB.toInt()
            text = 0xFF2B2233.toInt(); textDim = 0xFF7D6F84.toInt()
            accent = 0xFFFF5E7E.toInt(); accentHi = 0xFFE5601A.toInt()
            good = 0xFF0E9E68.toInt(); warm = 0xFFE07A22.toInt(); bad = 0xFFD63F4B.toInt()
            onAccent = 0xFF2B1620.toInt(); scrim = 0x66000000
            ink = 0xFF2B2233.toInt(); hardShadow = 0xFF2B2233.toInt(); glow = 0xFFE3C2B4.toInt()
            wood0 = 0xFFF3CFBB.toInt(); wood1 = 0xFFE8B49C.toInt(); woodEdge = 0xFF2B2233.toInt()
            board0 = 0xFF3A2C36.toInt(); board1 = 0xFF2B2233.toInt(); fret = 0xFF9A8896.toInt()
            nut = 0xFFFFF6E8.toInt(); stringWound = 0xFFE3BE88.toInt(); stringPlain = 0xFFF3EADA.toInt()
            metal = 0xFFE3C2B4.toInt()
            paper = 0xFFFFFAF4.toInt(); gridMinor = 0x66E3C2B4; gridMajor = 0xB3D9AE9D.toInt(); pencil = 0xFF2B2233.toInt()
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
