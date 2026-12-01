// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.content.Context
import android.content.SharedPreferences
import com.evilenor.tuner.music.Notes

/** Every user setting, in one small SharedPreferences file. */
class Prefs(ctx: Context) {

    val sp: SharedPreferences = ctx.applicationContext.getSharedPreferences("litetuner", Context.MODE_PRIVATE)

    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    var instrument: String
        get() = sp.getString("inst", "guitar") ?: "guitar"
        set(v) = sp.edit().putString("inst", v).apply()

    /** The last tuning used on [inst] (each instrument remembers its own). */
    fun tuningId(inst: String): String? = sp.getString("tun_$inst", null)
    fun setTuningId(inst: String, id: String) = sp.edit().putString("tun_$inst", id).apply()

    var a4: Int
        get() = sp.getInt("a4", 440).coerceIn(Notes.A4_MIN, Notes.A4_MAX)
        set(v) = sp.edit().putInt("a4", v.coerceIn(Notes.A4_MIN, Notes.A4_MAX)).apply()

    /** Auto: the tuner finds the string for you. Manual: you pick the string. */
    var auto: Boolean
        get() = bool("auto", true)
        set(v) = put("auto", v)

    /** Strict in-tune window (+/- 3 cents) when true, relaxed (+/- 5 cents) when false. */
    var strict: Boolean
        get() = bool("strict", true)
        set(v) = put("strict", v)

    var flats: Boolean
        get() = bool("flats", false)
        set(v) = put("flats", v)

    var solfege: Boolean
        get() = bool("solfege", false)
        set(v) = put("solfege", v)

    /** Guitar and bass headstock: 3 + 3 on both sides (true) or all pegs in a line (false). */
    var split: Boolean
        get() = bool("split", true)
        set(v) = put("split", v)

    var tapSound: Boolean
        get() = bool("tap_sound", true)
        set(v) = put("tap_sound", v)

    var ding: Boolean
        get() = bool("ding", true)
        set(v) = put("ding", v)

    var haptics: Boolean
        get() = bool("haptics", true)
        set(v) = put("haptics", v)

    var keepOn: Boolean
        get() = bool("keep_on", true)
        set(v) = put("keep_on", v)

    /** 0 = system, 1 = dark (the default: it is the look of the app), 2 = light. */
    var theme: Int
        get() = sp.getInt("theme", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("theme", v).apply()

    var autoUpdate: Boolean
        get() = bool("auto_update", true)
        set(v) = put("auto_update", v)
}
