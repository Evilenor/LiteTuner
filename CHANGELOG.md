# PencilTune Changelog

## 1.7.0 - 2026-12-11
LiteTuner is now **PencilTune**, with a new icon.

- Changed: new name, **PencilTune**. Same app and package (`com.evilenor.tuner`), so it updates in place and keeps your settings.
- New: app icon. A guitar pick on graph paper, where the pencil draws a wavering note that settles onto the green in-tune line. Includes a themed icon (Android 13+) and a version for Android 5 to 7.
- Release files are now `PencilTune.apk`; a `LiteTuner.apk` copy is still published so installed copies keep updating.
- Repository: renamed to `Evilenor/PencilTune`; new logo, banner and screenshots.

## 1.6.1 - 2026-12-11
Sound works now.

- Fixed: **the app played no sound at all** (reference notes, strummed strings and the in-tune chime), in every version up to 1.6.0. The audio track was checked as "ready" before its samples were written, so it was always thrown away.
- New: each instrument family has its own sound (guitar, bass, ukulele, bowed strings, banjo, mandolin, oud). Only whole-number harmonics are used and the pitch is unit-tested on every note of every tuning.
- Changed: the Note button sits on top of the Auto button.
- Fixed: turning the finger back while strumming now sounds the last string again; a slide that starts on the donate pick strums too.
- Fixed: the volume keys control the note loudness while the tuner is open.
- CI: the emulator test now fails if a strum plays no audio.

## 1.6.0 - 2026-12-11
The pencil signs the tuner, the headstock can be strummed, and updates show up on the tuner screen.

- New: when nothing is playing, the pencil writes **Made with ♥ by The Evilenor** in one unbroken stroke and fills the heart. It fades the moment a string sounds and writes again after a couple of quiet seconds. The first launch gets a slower welcome with a silent shimmer across the strings. Tapping the paper writes it again.
- New: **strum the headstock.** A string on the neck sounds as soon as the finger lands on it, and sliding across the neck rings every string crossed, each one still ringing under the next (with Note on). Tones are cached and prepared in the background, so the first touch does not wait.
- New: **update badge** in the top bar, with a sheet showing the release notes and one button. It replaces the bar at the bottom of the screen, so the headstock keeps its full height.
- Changed: the Note switch is a round button with a drawn music note.
- Fixed: the "Tune by ear" line of a sounding note could show a green tick or a tune up / down arrow left over from the tuning hints.
- CI: screenshots of the pencil tuning and signing, the update sheet and a strum; every adb call has a timeout, and a lost emulator is reported as a warning (that run is then partial) instead of hanging the job.
- Notice: credit for the Hershey font data the signature is drawn from.
- README rewritten with new screenshots, the full list of instruments and the support section; a Sponsor button on the repository.
- Known limits: accuracy with real instruments and microphones is still verified on test signals and emulators only.

## 1.5.0 - 2026-12-10
The headstock gets a maker's mark, a donate pick, and a Note button for tuning by ear.

- New: **The Evilenor** maker's mark on the headstock, drawn like a guitar maker's logo: "THE" between two fine rules, EVILENOR in heavy ink letters on a coral shadow, and an underline with a coral diamond. It sizes itself to the room between the pegs, so it fits every instrument and screen; the rules stop short of the pegs.
- New: a **donate pick** in the free space of the headstock, a guitar pick with a heart that beats softly. Tapping it opens the support page. The heart button at the top still works too.
- New: the mark and the pick also fill **single-row headstocks** (ukulele, violin, viola, cello, banjo, mandolin, oud, and guitar or bass in the 6-in-line style). They get their own band above the pegs and the pegs slide down, so no headstock is left empty. A screen too small to spare the room drops the pick first, then the mark; the heart in the top bar always works.
- New: **♪ Note** button. When it is on, tapping a peg (or a string on the neck) plays that string's exact reference pitch, the string lights up and vibrates on the neck, and the hint reads "Tune by ear · 82.4 Hz". The tone is synthesised from whole-number harmonics, so its pitch is exactly the target for the chosen A4. Turning Note on no longer drops Auto: a tap only sounds the string, and Auto keeps following what you play. With Note off, tapping a peg selects that string in Manual as before.
- Changed: the Settings switch that used to read "Play string on tap" is now "♪ Note: tune by ear", the same name as the button on the tuner screen (it is the same setting).
- New: with Note on and the media volume all the way down, tapping a string shows "Media volume is off. Turn it up to hear the note." instead of staying silent.
- Fixed: a reference tone that was still being synthesised could start after you turned Note off or left the app; it is now dropped.
- Fixed: after switching from an instrument with a headstock to Chromatic, the old position of the donate pick lingered and kept waking the screen for a redraw every few seconds; it is now cleared.
- Tests: a new test measures the pitch of the reference tone itself (a spectrum peak on the synthesised sound, not the formula): every guitar string at A4 = 415, 432, 440 and 466 Hz, bass B0 / E1 / A1 and high strings, all within 0.5 cent. Detuning the synthesiser by 0.1 % makes it fail with 1.7 cents, so it does guard the pitch.
- CI: the emulator run now also takes day-theme screenshots (idle, a sounding reference note, flat, in tune, bass, ukulele, violin, in-line guitar, chromatic, settings).
- README rewritten: why LiteTuner exists, day-theme screenshots of every mode, the donate link.
- Known limits: unchanged from 1.4.0. Accuracy with real instruments and real microphones is still verified on simulations and emulators only. Very low reference notes (bass B0, E1) are quiet on phone speakers; their overtones carry the pitch, so they are best heard with headphones.

## 1.4.0 - 2026-12-10
A new top of the screen, and the tuner now moves on to the next string by itself.

- Fixed: after the first string came in tune the tuner could stay stuck on that green string and stop listening. The "string is in tune" signal was never cleared while the chime muted the microphone, so every frame restarted the 650 ms deaf period. It is now consumed once, and when the chime ends the string choice is free again, so the next string you pluck is followed within a fraction of a second, even while the finished string still rings.
- New top: a sheet of graph paper on which a pencil draws your pitch as you play (a strip-chart recorder). The paper slides left, the pencil stays at the right: sharp is up, flat is down, the green band in the middle is in tune. Squares are 10 cents, a heavier line every 50. Each string you play is written on the paper with its name, and a green check is written where it came in tune. The big note sits under the sheet. The old arc dial is gone.
- The sheet only moves while there is sound on it. When nothing is playing it is cleared and stops redrawing, so an idle tuner costs no battery.
- Tests: a new end-to-end test plays strings one after another through the real engine, with the chime and with strings still ringing (216 plucks in 36 sessions, fails without the fix), and unit tests for the pitch trace behind the sheet.
- Known limits: unchanged from 1.3.1. Accuracy with real instruments and real microphones is still verified on simulations and emulators only. A pluck much quieter than the strings still ringing may be followed late (about 1 in 100 in the simulation).

## 1.3.1 - 2026-12-10
A small polish release for everyday tuning. The pitch detector is not touched.

- Tuner: when every string of the tuning has been found in tune and nothing is playing, the hint line now reads "All strings in tune" with a green check, instead of "Play a string". It never appears in Chromatic mode.
- Tuner: the green checks of a previous session are cleared when you come back to the app after more than 10 minutes. A guitar drifts out of tune within minutes, so yesterday's checks were a false promise. A short break keeps them.
- Tests: new end-to-end test that pink, brown (traffic, air-conditioner rumble) and white noise at three levels never put a reading on screen, in Auto and Manual. The spotter alone can claim a low string on many frames of brown noise; the engine rejects every one. Two new tests for the all-strings state and the stale checks.
- Known limits: unchanged from 1.3.0. Accuracy with real instruments and real microphones is still verified on simulations and emulators only.

## 1.3.0 - 2026-12-10
A deep review of the whole tuner. Pitch detection, string recognition, the tuner logic and the updater were reworked for accuracy and safety.

- Pitch detection: the anti-alias filter before the coarse stage is now a 64-tap windowed-sinc low-pass (-54 dB at the decimated Nyquist, was -10 dB), so overtones above 5.5 kHz can no longer fold back onto the note.
- Pitch detection: the sample rate the microphone reports is now verified when it opens instead of being assumed. A mismatch (48 kHz instead of 44.1 kHz would shift every reading by +147 cents) makes the app skip that source and try the next one.
- Pitch detection: mains hum (50/60 Hz and harmonics) is removed by notch filters for weak guitar strings and bass, and the sub-octave guard no longer has a blind spot at 76-144 Hz, where bass E1 and A1 were exposed to an octave-up reading. The octave guard can no longer walk a correct reading up.
- String recognition: a new spotter (FFT comb plus fine periodogram) finds which string you played even while other strings still ring. A string that is a few cents off is now recognised, and the engine switches to a newly plucked string reliably.
- Tuner: the 12-string tuning now has 12 strings (it had 10). The cents readout is no longer capped at ±50 for a very slack string. Changing A4 or the precision mode clears a stale in-tune state. Strings lose their green check when they drift out of tune. The 3 + 3 peg order matches a real headstock. A tuner no longer goes deaf for 650 ms after the chime.
- New tunings: guitar Drop B and Baritone (B E A D F♯ B).
- Updater: an update is installed only when its size and SHA-256 are published and both match, the package is LiteTuner, the version is newer and it is signed with the same key. Downloads and redirects are limited to GitHub hosts, with a size cap and a time limit.
- Audio: stopping the microphone is safe against a late audio thread; a microphone that dies mid-session no longer leaves the last reading frozen on screen.
- Tests: 59 unit tests, including every string of every tuning (error under 0.6 cent), simulated guitars played through the real engine in 13 tunings, polyphony and hum cases, and the updater rules.
- Known limits: the second string of a unison course in the 12-string tuning (B and high E) can only be selected in Manual mode. Accuracy with real instruments and real microphones has been tested on simulations and emulators, not on a bench of guitars.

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

