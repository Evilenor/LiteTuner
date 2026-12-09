// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.music

import com.evilenor.tuner.R

/** One tuning: notes as MIDI numbers in physical string order (the order of the pegs, low strings first). Empty = chromatic. */
class Tuning(val id: String, val nameRes: Int, val notes: IntArray) {
    val isChromatic: Boolean get() = notes.isEmpty()
}

/** An instrument family with its tunings. [styleSelectable] instruments follow the "headstock" setting (split / in-line). */
class Instrument(val id: String, val nameRes: Int, val tunings: List<Tuning>, val styleSelectable: Boolean = false) {
    fun tuning(id: String?): Tuning = tunings.firstOrNull { it.id == id } ?: tunings[0]
}

object Instruments {
    const val CHROMATIC = "chromatic"

    private fun t(id: String, nameRes: Int, notes: String) = Tuning(id, nameRes, Notes.parseAll(notes))

    val all: List<Instrument> = listOf(
        Instrument(
            "guitar", R.string.inst_guitar, styleSelectable = true, tunings = listOf(
                t("standard", R.string.t_standard, "E2 A2 D3 G3 B3 E4"),
                t("halfdown", R.string.t_halfdown, "Eb2 Ab2 Db3 Gb3 Bb3 Eb4"),
                t("fulldown", R.string.t_fulldown, "D2 G2 C3 F3 A3 D4"),
                t("dropd", R.string.t_dropd, "D2 A2 D3 G3 B3 E4"),
                t("dropc", R.string.t_dropc, "C2 G2 C3 F3 A3 D4"),
                t("doubledropd", R.string.t_doubledropd, "D2 A2 D3 G3 B3 D4"),
                t("dropb", R.string.t_dropb, "B1 F#2 B2 E3 G#3 C#4"),
                t("baritone", R.string.t_baritone, "B1 E2 A2 D3 F#3 B3"),
                t("dadgad", R.string.t_dadgad, "D2 A2 D3 G3 A3 D4"),
                t("opend", R.string.t_opend, "D2 A2 D3 F#3 A3 D4"),
                t("openg", R.string.t_openg, "D2 G2 D3 G3 B3 D4"),
                t("opene", R.string.t_opene, "E2 B2 E3 G#3 B3 E4"),
                t("opena", R.string.t_opena, "E2 A2 E3 A3 C#4 E4"),
                t("openc", R.string.t_openc, "C2 G2 C3 G3 C4 E4"),
                t("nashville", R.string.t_nashville, "E3 A3 D4 G4 B3 E4"),
                t("g7", R.string.t_g7, "B1 E2 A2 D3 G3 B3 E4"),
                t("g7drop", R.string.t_g7drop, "A1 E2 A2 D3 G3 B3 E4"),
                // 12-string: 6 courses x 2. The octave courses (E, A, D, G) pair a low string with its octave;
                // the B and high-E courses are unisons, so both strings share one frequency. Auto can never
                // tell the two strings of a unison course apart (nearestTarget is first-of-ties), so the
                // second string of a unison course (B3, E4) is Manual-only: pick it on the headstock.
                // Octave courses are the same in Auto when the lower string rings louder: the ghost test
                // may suppress the octave string, so tune it in Manual if Auto will not pick it.
                t("g12", R.string.t_g12, "E2 E3 A2 A3 D3 D4 G3 G4 B3 B3 E4 E4")
            )
        ),
        Instrument(
            "bass", R.string.inst_bass, styleSelectable = true, tunings = listOf(
                t("b4", R.string.t_b4, "E1 A1 D2 G2"),
                t("b4dropd", R.string.t_b4dropd, "D1 A1 D2 G2"),
                t("b4half", R.string.t_b4half, "Eb1 Ab1 Db2 Gb2"),
                t("b4full", R.string.t_b4full, "D1 G1 C2 F2"),
                t("b5", R.string.t_b5, "B0 E1 A1 D2 G2"),
                t("b6", R.string.t_b6, "B0 E1 A1 D2 G2 C3")
            )
        ),
        Instrument(
            "ukulele", R.string.inst_ukulele, tunings = listOf(
                t("uke", R.string.t_uke, "G4 C4 E4 A4"),
                t("ukelowg", R.string.t_ukelowg, "G3 C4 E4 A4"),
                t("ukebari", R.string.t_ukebari, "D3 G3 B3 E4")
            )
        ),
        Instrument("violin", R.string.inst_violin, tunings = listOf(t("standard", R.string.t_standard, "G3 D4 A4 E5"))),
        Instrument("viola", R.string.inst_viola, tunings = listOf(t("standard", R.string.t_standard, "C3 G3 D4 A4"))),
        Instrument("cello", R.string.inst_cello, tunings = listOf(t("standard", R.string.t_standard, "C2 G2 D3 A3"))),
        Instrument("banjo", R.string.inst_banjo, tunings = listOf(t("standard", R.string.t_banjo, "D3 G3 B3 D4 G4"))),
        Instrument("mandolin", R.string.inst_mandolin, tunings = listOf(t("standard", R.string.t_standard, "G3 D4 A4 E5"))),
        Instrument("oud", R.string.inst_oud, tunings = listOf(t("standard", R.string.t_oud, "C2 F2 A2 D3 G3 C4"))),
        Instrument(CHROMATIC, R.string.inst_chromatic, tunings = listOf(Tuning(CHROMATIC, R.string.t_chromatic, IntArray(0))))
    )

    fun find(id: String?): Instrument = all.firstOrNull { it.id == id } ?: all[0]
}
