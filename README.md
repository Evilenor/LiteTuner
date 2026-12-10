<div align="center">

# 🎸 LiteTuner

### The tuner that just works. Precise to a fraction of a cent, about 100 KB, no ads, ever.

[![Release](https://img.shields.io/github/v/release/Evilenor/LiteTuner?style=for-the-badge&color=FF5C7A&label=release)](https://github.com/Evilenor/LiteTuner/releases/latest)
[![APK size](https://img.shields.io/badge/APK-~100%20KB-2B2233?style=for-the-badge)](#-why-litetuner-exists)
[![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![No ads](https://img.shields.io/badge/ads-none-1FA971?style=for-the-badge)](#-private-by-design)

[![Build](https://img.shields.io/github/actions/workflow/status/Evilenor/LiteTuner/build-apk.yml?style=flat-square&label=build)](https://github.com/Evilenor/LiteTuner/actions/workflows/build-apk.yml)
[![Emulator tests](https://img.shields.io/github/actions/workflow/status/Evilenor/LiteTuner/emulator-test.yml?style=flat-square&label=android%205%E2%80%9315)](https://github.com/Evilenor/LiteTuner/actions/workflows/emulator-test.yml)
[![License](https://img.shields.io/badge/license-proprietary-lightgrey?style=flat-square)](LICENSE)

<a href="https://github.com/Evilenor/LiteTuner/releases/latest"><img src="https://img.shields.io/badge/⬇%20Download%20LiteTuner.apk-FF5C7A?style=for-the-badge" alt="Download the latest APK" height="44"></a>
&nbsp;
<a href="https://the-evilenor.vercel.app/support"><img src="https://img.shields.io/badge/♥%20Support%20the%20project-2B2233?style=for-the-badge" alt="Donate" height="44"></a>

<br><br>

<img src="docs/screenshots/headstock.png" width="31%" alt="Headstock with The Evilenor mark and the donate pick">
&nbsp;
<img src="docs/screenshots/in-tune.png" width="31%" alt="Low E in tune, drawn by the pencil on graph paper">
&nbsp;
<img src="docs/screenshots/tune-by-ear.png" width="31%" alt="Note on: the low E reference tone is sounding">

</div>

---

## 💡 Why LiteTuner exists

Every tuner I tried got in the way of tuning:

- **Not accurate.** Many free tuners jump around, or read a low E an octave up, so you never know if the string is really in tune.
- **Not pleasant to look at.** Cluttered screens, tiny needles, menus before you can play a note.
- **Too heavy.** Tens of megabytes, slow to start on an ordinary phone, and sometimes they just do not load.
- **Ads.** A full-screen ad right when you want to tune before a gig is the last thing you need.

So I built the tuner I wanted: **the best tuner in the world in under one megabyte**, with a design that is a pleasure to use and settings anyone can understand. It opens already listening, it is precise, it is about 100 KB, and it will never show an ad.

— **The Evilenor**


## ✨ What's new in 1.5.0

| | |
|---|---|
| **The Evilenor mark** | The headstock is signed like a real guitar: "THE" between fine rules, **EVILENOR** in heavy ink on a coral shadow, an underline with a coral diamond. On a 3 + 3 headstock it sizes itself to the room between the pegs; on single-row headstocks (ukulele, violin, mandolin, banjo, oud, guitar in 6-in-line style) it gets a band of its own above the pegs. |
| **Donate pick** | A guitar pick with a softly beating heart on the headstock, for every instrument that has one. One tap opens the support page. |
| **♪ Note: tune by ear** | Turn Note on and tap any peg or string: you hear that string's exact reference pitch, the string vibrates on the neck, and the screen shows the target frequency. Auto keeps listening while you tune. |

## 📸 Every mode, in daylight

<div align="center">

| Play a string | Flat: tune up | In tune |
|:---:|:---:|:---:|
| <img src="docs/screenshots/headstock.png" width="250" alt="Idle, ready to listen"> | <img src="docs/screenshots/flat.png" width="250" alt="Low E 18 cents flat"> | <img src="docs/screenshots/in-tune.png" width="250" alt="Low E in tune"> |
| **Tune by ear (♪ Note)** | **Bass** | **Chromatic** |
| <img src="docs/screenshots/tune-by-ear.png" width="250" alt="Reference tone sounding"> | <img src="docs/screenshots/bass.png" width="250" alt="Bass tuning"> | <img src="docs/screenshots/chromatic.png" width="250" alt="Chromatic mode"> |
| **Violin (single-row headstock)** | **Settings** | **Night theme** |
| <img src="docs/screenshots/violin.png" width="250" alt="Violin tuning, with the mark and the donate pick above the pegs"> | <img src="docs/screenshots/settings.png" width="250" alt="Settings"> | <img src="docs/screenshots/night.png" width="250" alt="Night theme, in tune"> |

<sub>Captured on an Android 14 emulator by CI; a generated test tone stands in for the guitar.</sub>

</div>

## 🎯 Features

- **Opens already listening.** No splash, no account, no menus in the way: launch, play, tune.
- **A pencil on graph paper.** Your pitch is drawn live like a strip-chart recorder: up is sharp, down is flat, the green band is in tune. Each string is written on the paper with its name and a check where it came in tune.
- **Auto, Manual and Chromatic.** Auto finds the string you play, even while other strings still ring, and moves on to the next string by itself after the chime. Manual locks one string. Chromatic shows the nearest note.
- **Tune by ear.** The ♪ Note button turns every peg into a reference tone, synthesised on the fly from pure harmonics, so it is exactly on pitch for your A4.
- **Precise.** Two-stage YIN pitch detection reads to a fraction of a cent. Low strings a phone microphone barely hears (low E, bass B) are not read an octave up, and mains hum from a charger does not shift the reading. Unit-tested on every string of every tuning, with weak fundamentals, noisy rooms and hum.
- **Instruments.** Guitar (standard, half and full step down, Drop D / C / B, double drop D, baritone, DADGAD, open D / G / E / A / C, Nashville, 7-string, 12-string), bass (4, 5 and 6 string, drop D, down tunings), ukulele (standard, low G, baritone), violin, viola, cello, banjo, mandolin, oud and chromatic.
- **Simple settings.** A4 from 400 to 480 Hz, sharps or flats, letters or solfege, Pro (±3 cents) or Relaxed (±5 cents), chime and vibration when in tune, night / day / system theme, keep screen on, and a microphone check.
- **Quick access.** Quick Settings tile (Android 7+) and launcher shortcut.
- **Safe built-in updater.** Checks GitHub Releases when the app opens and only offers **Install** for an update whose size and SHA-256 both verify, signed with the same key. Anything that cannot be verified is refused.

## 🪶 Light by design

| | |
|---|---|
| **Tiny** | About 100 KB release APK. Zero dependencies: platform APIs only, R8-shrunk. No fonts or sound files bundled: the headstock, the pencil and every tone are drawn or synthesised live. |
| **Fast on any phone** | Pitch detection runs on one background thread with preallocated buffers. Tested by CI on Android 5, 8, 11, 14 and 15. |
| **Easy on the battery** | The microphone is released when the app leaves the screen, and an idle screen stops redrawing. |

## 🔒 Private by design

The microphone is used only while the tuner is on screen. Nothing is recorded, stored or sent. No analytics, no ads, no account.

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Hear the instrument. Active only while the tuner is on screen. |
| `INTERNET` | Optional update check against GitHub Releases. |
| `REQUEST_INSTALL_PACKAGES` | Hand a verified update to the Android installer. |

## 📲 Install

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

## 🛠 Build from source

Requires JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest      # detector accuracy + engine tests
./gradlew assembleRelease        # app/build/outputs/apk/release/
```

Releases are built, tested, signed and published by GitHub Actions when a `v*` tag is pushed (the tag must match `versionName`). See the [Changelog](CHANGELOG.md) and [Security](docs/SECURITY.md).

## ♥ Support

LiteTuner is free and will stay free, with no ads and no tracking. If it saves you time or a string, you can support its development:

<div align="center">

<a href="https://the-evilenor.vercel.app/support"><img src="https://img.shields.io/badge/♥%20Donate%20to%20The%20Evilenor-FF5C7A?style=for-the-badge" alt="Donate" height="48"></a>

<sub>Or tap the pick on the headstock inside the app.</sub>

</div>

## License

Proprietary. The source is published for review only; see [LICENSE](LICENSE). The official app is free to use.

<div align="center">

Made with ♥ by **[The Evilenor](https://the-evilenor.vercel.app/)**

</div>
