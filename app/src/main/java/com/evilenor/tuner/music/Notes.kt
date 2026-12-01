// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.music

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** A note split into the parts the UI draws separately: big letter, small accidental, small octave. */
class NoteName(val letter: String, val accidental: String, val octave: Int)

/** Pure note maths (equal temperament). No Android classes, so it is unit-tested on the JVM. */
object Notes {
    const val A4_MIDI = 69
    const val A4_DEFAULT = 440f
    const val A4_MIN = 400
    const val A4_MAX = 480

    private val SOLFEGE = arrayOf("Do", "Re", "Mi", "Fa", "Sol", "La", "Si")
    private val LETTERS = arrayOf("C", "D", "E", "F", "G", "A", "B")

    // For each pitch class: index into the 7 letters, and whether it is raised (sharp) / lowered (flat) form.
    private val SHARP_LETTER = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
    private val SHARP_ACC = booleanArrayOf(false, true, false, true, false, false, true, false, true, false, true, false)
    private val FLAT_LETTER = intArrayOf(0, 1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6)
    private val FLAT_ACC = booleanArrayOf(false, true, false, true, false, false, true, false, true, false, true, false)

    fun freq(midi: Int, a4: Float = A4_DEFAULT): Float =
        (a4 * 2.0.pow((midi - A4_MIDI) / 12.0)).toFloat()

    /** Signed distance from [ref] to [f] in cents (positive = [f] is higher / sharp). */
    fun cents(f: Float, ref: Float): Float = (1200.0 * ln((f / ref).toDouble()) / LN2).toFloat()

    /** Nearest equal-tempered MIDI note number to [f]. */
    fun nearestMidi(f: Float, a4: Float = A4_DEFAULT): Int =
        (A4_MIDI + 12.0 * ln((f / a4).toDouble()) / LN2).roundToInt()

    fun name(midi: Int, flats: Boolean, solfege: Boolean): NoteName {
        val pc = ((midi % 12) + 12) % 12
        val oct = Math.floorDiv(midi, 12) - 1
        val idx = if (flats) FLAT_LETTER[pc] else SHARP_LETTER[pc]
        val acc = if (if (flats) FLAT_ACC[pc] else SHARP_ACC[pc]) (if (flats) "\u266D" else "\u266F") else ""
        return NoteName(if (solfege) SOLFEGE[idx] else LETTERS[idx], acc, oct)
    }

    /** "E2", "Bb1", "F#3" to a MIDI number. Throws on malformed input (tunings are compile-time constants). */
    fun parse(s: String): Int {
        val letter = "C D EF G A B".indexOf(s[0].uppercaseChar())
        require(letter >= 0) { "bad note $s" }
        val semis = intArrayOf(0, 0, 2, 0, 4, 5, 0, 7, 0, 9, 0, 11)[letter]
        var i = 1
        var acc = 0
        if (i < s.length && (s[i] == '#' || s[i] == 'b')) { acc = if (s[i] == '#') 1 else -1; i++ }
        val oct = s.substring(i).toInt()
        return 12 * (oct + 1) + semis + acc
    }

    fun parseAll(s: String): IntArray = s.trim().split(' ').filter { it.isNotEmpty() }.map { parse(it) }.toIntArray()

    /** Frequency window the pitch detector should search for a tuning: a fifth below its lowest string to an octave above its highest. */
    fun searchRange(notes: IntArray, a4: Float): FloatArray {
        if (notes.isEmpty()) return floatArrayOf(27f, 2100f)
        var lo = notes[0]
        var hi = notes[0]
        for (n in notes) { if (n < lo) lo = n; if (n > hi) hi = n }
        val minHz = freq(lo - 7, a4).coerceAtLeast(24f)
        val maxHz = freq(hi + 12, a4).coerceAtMost(2200f)
        return floatArrayOf(minHz, maxHz)
    }

    /** Index of the target closest to [f] in pitch (cents), or -1 for an empty list. */
    fun nearestTarget(f: Float, targets: FloatArray): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in targets.indices) {
            val d = abs(cents(f, targets[i]))
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    private val LN2 = ln(2.0)
}
