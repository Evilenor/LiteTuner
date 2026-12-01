// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesTest {

    @Test
    fun frequencies() {
        assertEquals(440f, Notes.freq(69), 1e-3f)
        assertEquals(82.4069f, Notes.freq(Notes.parse("E2")), 1e-3f)
        assertEquals(329.6276f, Notes.freq(Notes.parse("E4")), 1e-3f)
        assertEquals(30.8677f, Notes.freq(Notes.parse("B0")), 1e-3f)
        assertEquals(432f, Notes.freq(69, 432f), 1e-3f)
        assertEquals(442f * 2f, Notes.freq(81, 442f), 1e-2f)
    }

    @Test
    fun parsing() {
        assertEquals(40, Notes.parse("E2"))
        assertEquals(39, Notes.parse("Eb2"))
        assertEquals(42, Notes.parse("F#2"))
        assertEquals(23, Notes.parse("B0"))
        assertArrayEquals(intArrayOf(40, 45, 50, 55, 59, 64), Notes.parseAll("E2 A2 D3 G3 B3 E4"))
    }

    @Test
    fun centsAndNearest() {
        assertEquals(0f, Notes.cents(440f, 440f), 1e-4f)
        assertEquals(1200f, Notes.cents(880f, 440f), 1e-3f)
        assertEquals(-100f, Notes.cents(Notes.freq(68), 440f), 1e-3f)
        assertEquals(69, Notes.nearestMidi(452f))
        assertEquals(70, Notes.nearestMidi(455f))
        assertEquals(69, Notes.nearestMidi(445f, 442f))
    }

    @Test
    fun names() {
        val sharp = Notes.name(61, flats = false, solfege = false)
        assertEquals("C", sharp.letter); assertEquals("\u266F", sharp.accidental); assertEquals(4, sharp.octave)
        val flat = Notes.name(61, flats = true, solfege = false)
        assertEquals("D", flat.letter); assertEquals("\u266D", flat.accidental)
        val sol = Notes.name(67, flats = false, solfege = true)
        assertEquals("Sol", sol.letter); assertEquals("", sol.accidental)
        assertEquals(-1, Notes.name(0, false, false).octave)
        assertEquals(0, Notes.name(23, false, false).octave) // B0
    }

    @Test
    fun nearestTargetPicksTheString() {
        val t = Instruments.find("guitar").tuning("standard")
        val hz = FloatArray(t.notes.size) { Notes.freq(t.notes[it]) }
        assertEquals(0, Notes.nearestTarget(80f, hz))   // low E, a bit flat
        assertEquals(1, Notes.nearestTarget(112f, hz))  // A
        assertEquals(4, Notes.nearestTarget(250f, hz))  // B
        assertEquals(5, Notes.nearestTarget(340f, hz))  // high E
        assertEquals(-1, Notes.nearestTarget(100f, FloatArray(0)))
    }

    @Test
    fun searchRangeCoversEveryString() {
        for (inst in Instruments.all) for (t in inst.tunings) {
            val r = Notes.searchRange(t.notes, 440f)
            for (m in t.notes) {
                val f = Notes.freq(m)
                assertTrue("${inst.id}/${t.id}", f > r[0] && f < r[1])
            }
        }
    }

    @Test
    fun tuningsAreWellFormed() {
        val ids = HashSet<String>()
        for (inst in Instruments.all) {
            assertTrue("duplicate instrument ${inst.id}", ids.add(inst.id))
            val tids = HashSet<String>()
            for (t in inst.tunings) {
                assertTrue("duplicate tuning ${inst.id}/${t.id}", tids.add(t.id))
                assertTrue(t.notes.size <= 16)
                for (m in t.notes) assertTrue(m in 20..90)
            }
        }
        assertTrue(Instruments.find(Instruments.CHROMATIC).tunings[0].isChromatic)
        assertEquals("guitar", Instruments.find("nope").id)
        assertArrayEquals(Notes.parseAll("D2 A2 D3 G3 B3 E4"), Instruments.find("guitar").tuning("dropd").notes)
    }
}
