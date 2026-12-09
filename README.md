<div align="center">

# LiteTuner

**A featherweight, precise instrument tuner for Android.**
Opens listening. Under 100 KB. Private.

[![Release](https://img.shields.io/github/v/release/Evilenor/LiteTuner?style=flat-square&color=4F8EF7)](https://github.com/Evilenor/LiteTuner/releases/latest)
[![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#requirements)
[![APK size](https://img.shields.io/badge/APK-~80%20KB-informational?style=flat-square)](#why-litetuner)
[![Build](https://img.shields.io/github/actions/workflow/status/Evilenor/LiteTuner/build-apk.yml?style=flat-square&label=build)](https://github.com/Evilenor/LiteTuner/actions/workflows/build-apk.yml)
[![Emulator tests](https://img.shields.io/github/actions/workflow/status/Evilenor/LiteTuner/emulator-test.yml?style=flat-square&label=android%205%E2%80%9315)](https://github.com/Evilenor/LiteTuner/actions/workflows/emulator-test.yml)
[![License](https://img.shields.io/badge/license-proprietary-lightgrey?style=flat-square)](LICENSE)

[**Download the latest APK**](https://github.com/Evilenor/LiteTuner/releases/latest) · [Changelog](CHANGELOG.md) · [Security](docs/SECURITY.md)

</div>

<div align="center">
<img src="docs/screenshots/flat.png" width="23%" alt="Tuning a flat low E">
<img src="docs/screenshots/in-tune.png" width="23%" alt="Low E in tune">
<img src="docs/screenshots/chromatic.png" width="23%" alt="Chromatic mode">
<img src="docs/screenshots/settings.png" width="23%" alt="Settings">
<br><sub>Screens captured on an Android emulator by CI (a generated test tone stands in for the microphone).</sub>
</div>

---

## Features

- **Opens already listening.** No splash, no account, no menus in the way: launch, play, tune.
- **Auto, Manual and Chromatic.** Auto finds the string you play, even while other strings still ring (a spectral string spotter measures each string on its own); Manual locks one string; Chromatic shows the nearest note. In the 12-string tuning, pick the second string of the B and high E pairs in Manual.
- **Headstock screen.** Pegs laid out like the real instrument (3 + 3 or in line). Tap a peg to hear its reference note; each string you tune gets a green check.
- **Precise.** Two-stage YIN pitch detection (coarse on a decimated signal, refined at 44.1 kHz) reads to a fraction of a cent. Low strings whose fundamental a phone microphone barely hears, such as a low E or a 5-string bass B, are not read an octave up (a sub-octave spectral check plus a string-aware fallback), and mains hum from a charger does not shift the reading. Unit-tested on every string of every tuning, including weak fundamentals, noisy rooms and hum.
- **Instruments.** Guitar (standard, half and full step down, Drop D / C / B, double drop D, baritone, DADGAD, open D / G / E / A / C, Nashville, 7-string, 12-string), bass (4, 5 and 6 string, drop D, down tunings), ukulele (standard, low G, baritone), violin, viola, cello, banjo, mandolin, oud and chromatic.
- **Settings.** Reference pitch A4 400-480 Hz, sharps or flats, letters or solfege, Pro (±3 cents) or Relaxed (±5 cents) in-tune window, chime and vibration when in tune, night / day / system theme, keep screen on.
- **Quick access.** Quick Settings tile (Android 7+) and launcher shortcut.
- **Built-in updater.** Checks GitHub Releases when the app opens (a tiny request), downloads in the background and only offers **Install** for an update whose size and SHA-256 both verify and whose package is this app, newer, and signed with the same key — an update that cannot be verified is refused, never installed.
- **Support button.** Free, no ads, no tracking; a heart button opens the support page.

## Why LiteTuner

| | |
|---|---|
| **Tiny** | About 80 KB release APK. Zero dependencies: platform APIs only, R8-shrunk. |
| **Fast** | Pitch detection runs on one background thread with preallocated buffers, and the microphone is released when the app leaves the screen. Reference tones are synthesised on the fly, no audio files in the APK. |
| **Private** | The microphone is used only while the tuner is on screen. Nothing is recorded, stored or sent. No analytics, no ads. |
| **Honest readings** | Raw (unprocessed) microphone source when the phone offers it, so AGC and noise suppression do not smear the pitch. Median filter and held reading keep the needle calm. |

## Install

1. Open the [latest release](https://github.com/Evilenor/LiteTuner/releases/latest) on your phone.
2. Download **`LiteTuner.apk`** and open it. Android asks once to allow installs from your browser or file manager.
3. Allow the microphone when asked, then play a string.

**Verify the download (optional).** Every release also contains `LiteTuner.apk.sha256`:

```bash
sha256sum -c LiteTuner.apk.sha256
```

On Windows PowerShell: `(Get-FileHash LiteTuner.apk -Algorithm SHA256).Hash` and compare with the file.

### Requirements

Android 5.0 (API 21) or newer, with a microphone.

## Permissions

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Hear the instrument. Active only while the tuner is on screen. |
| `INTERNET` | Optional update check against GitHub Releases. |
| `REQUEST_INSTALL_PACKAGES` | Hand a downloaded update to the Android installer. |

## Build from source

Requires JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest      # detector accuracy + engine tests
./gradlew assembleRelease        # app/build/outputs/apk/release/
```

Releases are built, tested, signed and published by GitHub Actions when a `v*` tag is pushed (the tag must match `versionName`).

## Support

LiteTuner is free. If it saves you time, you can support its development at
[the-evilenor.vercel.app/support](https://the-evilenor.vercel.app/support).

## License

Proprietary. The source is published for review only; see [LICENSE](LICENSE). The official app is free to use.

Made by [The Evilenor](https://the-evilenor.vercel.app/).
