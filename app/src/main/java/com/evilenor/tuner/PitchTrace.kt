// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

/**
 * What the pencil on the drafting sheet has drawn: the last few seconds of pitch, one sample every 1/30 s of "paper
 * time", plus short labels (the string that was played, a check mark when it came in tune). Pure Kotlin (no Android
 * classes), so it is unit-tested; [PitchSheet] only draws it.
 *
 * The paper only moves while there is something on it: while a pitch is heard, and for [SPAN_S] seconds afterwards
 * so the line can run off the left edge. After that the sheet is cleared and nothing moves, so an idle tuner redraws
 * nothing and costs no battery.
 */
class PitchTrace(private val label: (Int) -> String) {

    companion object {
        /** Seconds of history the sheet shows, from the left edge to the pencil. */
        const val SPAN_S = 6f
        const val SAMPLE_DT = 1f / 30f
        const val N = 256
        const val EVENTS = 8
        /** A silence shorter than this many samples (about 0.23 s) does not break the line. */
        const val BRIDGE = 7
        /** A new label is written when sound starts again after at least this long a silence. */
        private const val NEW_RUN_S = 0.6f
    }

    /** Paper time of each sample, and its deviation from -1 (50 cents flat or more) to 1; NaN = no pitch. */
    val sampleT = FloatArray(N)
    val sampleV = FloatArray(N)
    var count = 0
        private set
    private var head = 0

    /** Seconds the paper has moved since the first sample on it. */
    var paperT = 0f
        private set

    val eventT = FloatArray(EVENTS)
    val eventText = arrayOfNulls<String>(EVENTS)
    val eventGood = BooleanArray(EVENTS)
    var eventCount = 0
        private set
    private var eventHead = 0

    private var lastPush = -1f
    private var lastValid = -1000f
    private var lastKey = Int.MIN_VALUE

    /** Index into [sampleT]/[sampleV] of the [i]-th oldest sample (0 until [count]). */
    fun at(i: Int): Int = (head - count + i + N * 2) % N

    /** Index into the event arrays of the [i]-th oldest event (0 until [eventCount]). */
    fun eventAt(i: Int): Int = (eventHead - eventCount + i + EVENTS * 2) % EVENTS

    /**
     * Moves the paper by [dtS] and records the pencil. [live] = a pitch is heard now, [value] its deviation
     * (-1..1), [key] identifies the note being drawn (string, or note in chromatic mode): a new key starts a new
     * line with a new label. Returns true while the paper moves (the sheet must be redrawn).
     */
    fun step(dtS: Float, live: Boolean, value: Float, key: Int): Boolean {
        if (count == 0 && !live) return false
        if (count == 0) reset()
        if (!live && paperT - lastValid > SPAN_S + 0.25f) { clear(); return false }
        paperT += dtS
        // half a frame of slack: with 16.6 ms frames two frames are a hair short of 1/30 s, and without the slack the
        // pencil would sample every third frame (20 per second) instead of every second
        if (paperT - lastPush >= SAMPLE_DT - dtS * 0.5f) {
            lastPush = paperT
            if (live) {
                val newKey = key != lastKey
                if (newKey || paperT - lastValid > NEW_RUN_S) {
                    if (newKey && count > 0) push(paperT, Float.NaN)
                    addEvent(label(key), false)
                }
                lastKey = key
                lastValid = paperT
                push(paperT, value.coerceIn(-1f, 1f))
            } else {
                push(paperT, Float.NaN)
            }
        }
        return true
    }

    /** A label on the paper at the pencil, e.g. the check mark when a string comes in tune. */
    fun mark(text: String, good: Boolean) {
        if (count > 0) addEvent(text, good)
    }

    fun clear() {
        count = 0; head = 0; eventCount = 0; eventHead = 0
        paperT = 0f; lastPush = -1f; lastValid = -1000f; lastKey = Int.MIN_VALUE
    }

    private fun reset() = clear()

    private fun push(t: Float, v: Float) {
        sampleT[head] = t; sampleV[head] = v
        head = (head + 1) % N
        if (count < N) count++
    }

    private fun addEvent(text: String, good: Boolean) {
        eventT[eventHead] = paperT; eventText[eventHead] = text; eventGood[eventHead] = good
        eventHead = (eventHead + 1) % EVENTS
        if (eventCount < EVENTS) eventCount++
    }
}
