# LiteTuner Changelog

## 1.2.0 - 2026-12-02
- New: Settings > Microphone check. Shows live what your phone's microphone delivers while you play (source in use, level in dB, detected pitch, clarity, speed) and copies a report, so tuning problems can be diagnosed on the real phone instead of guessed.

## 1.1.1 - 2026-12-01
- Pitch engine: while a note sustains, jumps to a simple ratio of the current pitch (octave, fifth, ...) are treated as detector glitches and ignored, so the needle never flashes a wrong octave or a false in-tune.
- Pitch engine: nothing is committed during the first 120 ms after a pluck (wood thump / pick noise), which removes the brief wrong-string flash.
- Detector: octave guard now covers the 2nd to 6th sub-multiple (was 2nd to 4th).
- Tests: new end-to-end regression with simulated guitars in 13 tunings (median error 0.34 cents, P95 1.6 cents).

## 1.1.0 - 2026-12-01
- New dial: an arc meter like a real tuner (GuitarTuna style) in The Evilenor's chunky ink-outline look. The knob rides the arc, the ticks sit inside it, the note letter sits inside the dial.
- In tune: the note keeps its cream colour on a green shadow (it was an unreadable green blob), the screen floods green and the knob turns green.
- Fixed the octave number overlapping the note's shadow.

## 1.0.1 - 2026-12-01
- Redesigned tuner screen: real headstock with metal keys, nut and frets, glowing vibrating active string, live listening bars, green in-tune state. Night theme is now the default.
- Pitch engine: hum/rumble high-pass in the refinement stage, lower silence gate (quiet phone microphones are picked up). New detector tests for mains hum.
- Pitch engine: missing-fundamental guard. When a phone microphone barely hears a low E or A, the detector no longer reads the 2nd harmonic as the note; a sub-octave spectral check (hum-proof) and a string-aware fallback in Auto / Manual mode bring the reading back to the real string.
- Microphone: if the raw microphone source delivers only silence for about two seconds, the app switches to the next source (voice recognition, then plain mic) by itself.
- CI: the app is now launched and exercised on Android 5, 8, 11, 14 and 15 emulators on every push; 24 unit tests.

## 1.0.0 - 2026-12-01
- First release: two-stage YIN tuner (sub-cent accuracy), auto / manual / chromatic modes, 10 instruments and 30+ tunings, headstock UI with reference tones, adjustable A4 (400-480 Hz), Pro / Relaxed in-tune window, chime and haptics, night / day theme, Quick Settings tile, GitHub self-updater and Support button. 20 unit tests, release APK under 100 KB.

