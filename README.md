<div align="center">

<img src="docs/social-preview.svg" width="100%" alt="PencilTune, a free guitar tuner app for Android by The Evilenor">

# 🎸 PencilTune: Free Guitar Tuner App for Android

### A precise, good-looking chromatic tuner in about 105 KB. No ads, ever.

<sub>PencilTune was called LiteTuner up to version 1.6.1. Same app, new name.</sub>

**English** · [简体中文](docs/i18n/README.zh-CN.md) · [繁體中文](docs/i18n/README.zh-TW.md) · [Español](docs/i18n/README.es.md) · [Português](docs/i18n/README.pt-BR.md) · [Français](docs/i18n/README.fr.md) · [Deutsch](docs/i18n/README.de.md) · [Italiano](docs/i18n/README.it.md) · [Русский](docs/i18n/README.ru.md) · [Українська](docs/i18n/README.uk.md) · [Polski](docs/i18n/README.pl.md) · [Türkçe](docs/i18n/README.tr.md) · [العربية](docs/i18n/README.ar.md) · [فارسی](docs/i18n/README.fa.md) · [हिन्दी](docs/i18n/README.hi.md) · [日本語](docs/i18n/README.ja.md) · [한국어](docs/i18n/README.ko.md) · [Bahasa Indonesia](docs/i18n/README.id.md) · [Tiếng Việt](docs/i18n/README.vi.md)

[![Release](https://img.shields.io/github/v/release/Evilenor/PencilTune?style=for-the-badge&color=FF5C7A&label=release)](https://github.com/Evilenor/PencilTune/releases/latest)
[![APK size](https://img.shields.io/badge/APK-~105%20KB-2B2233?style=for-the-badge)](#-light-by-design)
[![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![No ads](https://img.shields.io/badge/ads-none-1FA971?style=for-the-badge)](#-private-by-design)

[![Build](https://img.shields.io/github/actions/workflow/status/Evilenor/PencilTune/build-apk.yml?style=flat-square&label=build)](https://github.com/Evilenor/PencilTune/actions/workflows/build-apk.yml)
[![Emulator tests](https://img.shields.io/github/actions/workflow/status/Evilenor/PencilTune/emulator-test.yml?style=flat-square&label=android%205%E2%80%9315)](https://github.com/Evilenor/PencilTune/actions/workflows/emulator-test.yml)
[![License](https://img.shields.io/badge/license-proprietary-lightgrey?style=flat-square)](LICENSE)

<a href="https://github.com/Evilenor/PencilTune/releases/latest"><img src="https://img.shields.io/badge/⬇%20Download%20PencilTune.apk-FF5C7A?style=for-the-badge" alt="Download the latest APK" height="44"></a>
&nbsp;
<a href="https://the-evilenor.vercel.app/support"><img src="https://img.shields.io/badge/♥%20Donate-2B2233?style=for-the-badge" alt="Donate" height="44"></a>

<br><br>

<img src="docs/screenshots/signature.png" width="31%" alt="The pencil writes: Made with love by The Evilenor">
&nbsp;
<img src="docs/screenshots/tuning.png" width="31%" alt="Tuning the low E: the pencil draws the pitch">
&nbsp;
<img src="docs/screenshots/strum.png" width="31%" alt="Strings strummed on the headstock, sounding">

**[Download](#-install) · [Features](#-features) · [Screenshots](#-screenshots) · [Instruments](#-instruments-and-tunings) · [FAQ](#-faq) · [Support](#-support-the-project)**

</div>

**PencilTune** is a free **guitar tuner app for Android** with no ads, no account and no tracking. It is an accurate **chromatic tuner** that also tunes **bass, ukulele, violin, viola, cello, banjo, mandolin and oud**, with standard, **Drop D, DADGAD, open and 7-string tunings**. It listens through the microphone, shows how many cents sharp or flat each string is, and can play every string's reference note so you can **tune by ear**. The whole app is about 105 KB, starts instantly and runs on Android 5.0 and newer, so it is a light **alternative to heavy tuner apps such as GuitarTuna**.

---

## 💡 Why PencilTune exists

Every tuner I tried got in the way of tuning:

- **Not accurate.** The needle jumps around, or a low E reads an octave up, so you never know if the string is really in tune.
- **Not pleasant to look at.** Cluttered screens, tiny needles, menus before you can play a note.
- **Too heavy.** Tens of megabytes, slow to start on an ordinary phone, and sometimes they just do not load.
- **Ads.** A full-screen ad right when you want to tune is the last thing anyone needs.

So I built the tuner I wanted, with one goal: **the best tuner you can fit in under one megabyte**, with a design that is a joy to use and settings anyone can understand.

— **The Evilenor**

## ✨ What's new in 1.7.0

| | |
|---|---|
| ✏️ **New name** | LiteTuner is now **PencilTune**, after the pencil that draws your pitch. It updates over the installed app and keeps your settings. |
| 🎨 **New icon** | A guitar pick on graph paper, with the pencil bringing a note onto the in-tune line. |

<details>
<summary><b>What came in 1.6.1</b></summary>

| | |
|---|---|
| 🔊 **Sound works** | Up to 1.6.0 the reference notes, the strummed strings and the in-tune chime were silent because of an audio bug. Every sound plays now. |
| 🎻 **A voice per instrument** | Guitar, bass, ukulele, bowed strings, banjo, mandolin and oud each sound like themselves, exactly on pitch for your A4. |
| 🎵 **Note button above Auto** | The ♪ Note button now sits right on top of Auto. |
| 🎸 **Better strumming** | Turning your finger back sounds the last string again, and the volume keys set the note loudness. |

</details>

<details>
<summary><b>What came in 1.6.0</b></summary>

| | |
|---|---|
| ✏️ **A pencil that signs** | When nothing is playing, the pencil writes *Made with ♥ by The Evilenor* in one unbroken stroke. The first launch gets a slow welcome; tap the paper to see it again. Pluck a string and it steps aside at once. |
| 🎸 **Strum the headstock** | With ♪ Note on, touch a string on the neck and it sounds. Slide your finger across and every string you cross rings together, so you can hear what an in-tune instrument sounds like. |
| 🎵 **Round Note button** | A clear on / off button with a drawn music note for tuning by ear. |
| ⬇️ **Update badge** | A new version shows up on the tuner screen. Tap it to read the release notes and update with one button. |

</details>

## 🎯 Features

**Tuning**
- **Opens already listening.** No account, no menus in the way: launch, play, tune.
- **A pencil on graph paper.** Your pitch is drawn live like a strip-chart recorder: up is sharp, down is flat, the green band is in tune. Each string is written on the paper by name, with a check where it came in tune.
- **Auto, Manual and Chromatic.** Auto finds the string you play, even while others still ring, and moves on by itself after the chime. Manual locks one string. Chromatic shows the nearest note.
- **Two-stage YIN pitch detection.** Reads test signals to a fraction of a cent, guards against octave errors on low strings and rejects mains hum. Unit-tested on every string of every tuning.

**Tune by ear**
- **♪ Note.** Tap a peg and hear that string's exact reference pitch, synthesised live for your A4. Guitar, bass, ukulele, bowed strings, banjo, mandolin and oud each have their own sound. (Sound was broken before 1.6.1: please update.)
- **Strum.** With ♪ Note on, slide across the neck to hear the whole tuning.

**Comfort**
- Remembers your instrument, tuning and settings.
- A4 from 400 to 480 Hz, sharps or flats, letters or solfège, Pro (±3 cents) or Relaxed (±5 cents).
- Chime and vibration when in tune, day / night / system theme, keep screen on, microphone check.
- 3 + 3 or 6-in-line headstock for guitar and bass.
- Quick Settings tile (Android 7+) and launcher shortcut.
- Built-in updater that only installs a download whose size and SHA-256 verify and whose signing key matches.

## 📸 Screenshots

<div align="center">

| Flat: tune up | In tune | Tune by ear |
|:---:|:---:|:---:|
| <img src="docs/screenshots/flat.png" width="250" alt="Low E flat"> | <img src="docs/screenshots/in-tune.png" width="250" alt="Low E in tune"> | <img src="docs/screenshots/tune-by-ear.png" width="250" alt="Reference tone sounding"> |
| **Ready** | **Bass** | **Violin** |
| <img src="docs/screenshots/headstock.png" width="250" alt="Headstock with The Evilenor mark"> | <img src="docs/screenshots/bass.png" width="250" alt="Bass tuning"> | <img src="docs/screenshots/violin.png" width="250" alt="Violin tuning"> |
| **Chromatic** | **New version** | **Settings** |
| <img src="docs/screenshots/chromatic.png" width="250" alt="Chromatic mode"> | <img src="docs/screenshots/update.png" width="250" alt="Update sheet with release notes"> | <img src="docs/screenshots/settings.png" width="250" alt="Settings"> |
| **Night: signature** | **Night: in tune** | |
| <img src="docs/screenshots/signature-night.png" width="250" alt="Night theme signature"> | <img src="docs/screenshots/night.png" width="250" alt="Night theme in tune"> | |

<sub>Captured on an Android 14 emulator by CI. A generated test signal stands in for the instrument, and the update notes are sample text.</sub>

</div>

## 🎼 Instruments and tunings

| Instrument | Tunings |
|---|---|
| **Guitar** | Standard · Half step down · Full step down · Drop D · Drop C · Double drop D · Drop B · Baritone · DADGAD · Open D, G, E, A, C · Nashville · 7-string standard · 7-string drop A · 12-string |
| **Bass** | 4-string standard, drop D, half and full step down · 5-string · 6-string |
| **Ukulele** | Standard (high G) · Low G · Baritone |
| **Violin · Viola · Cello** | Standard |
| **Banjo** | Open G (5-string) |
| **Mandolin** | Standard |
| **Oud** | Arabic (C F A D G C) |
| **Chromatic** | Any note |

On the 12-string, the second string of the B and high E pairs has the same pitch as the first, so pick it by hand on the headstock.

## 🪶 Light by design

| | |
|---|---|
| **Tiny** | About 105 KB. Zero libraries, no bundled fonts or sound files: the headstock, the pencil and every tone are drawn or synthesised live. |
| **Runs on old phones** | Android 5.0 and up. CI runs it on emulators from Android 5 to 15. |
| **Easy on the battery** | The microphone is released when you leave the app, and an idle screen stops redrawing. |

## 🔒 Private by design

The microphone is used only while the tuner is on screen. Nothing is recorded, stored or sent. No analytics, no ads, no account.

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Hear the instrument. |
| `INTERNET` | Check GitHub Releases for updates (can be turned off). |
| `REQUEST_INSTALL_PACKAGES` | Hand a verified update to the Android installer. |

## 📲 Install

1. Open the [latest release](https://github.com/Evilenor/PencilTune/releases/latest) on your phone.
2. Download **`PencilTune.apk`** and open it. Android asks once to allow installs from your browser or file manager.
3. Allow the microphone, then play a string.

**Verify the download (optional).** Every release also contains `PencilTune.apk.sha256`:

```bash
sha256sum -c PencilTune.apk.sha256
```

On Windows PowerShell, compare `(Get-FileHash PencilTune.apk -Algorithm SHA256).Hash` with the file.

### Requirements

Android 5.0 (API 21) or newer, with a microphone.

## 🛠 Build from source

Requires JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest      # detector accuracy + engine tests
./gradlew assembleRelease        # app/build/outputs/apk/release/
```

GitHub Actions builds, tests, signs and publishes each release when a `v*` tag matching `versionName` is pushed. See the [Changelog](CHANGELOG.md), [Security](docs/SECURITY.md) and [Notice](NOTICE).

## ❓ FAQ

**Is PencilTune really free and without ads?**
Yes. No ads, no in-app purchases, no account, no analytics. The microphone is used only while the tuner is on screen and nothing is recorded or sent.

**How do I tune a guitar with PencilTune?**
Open the app, allow the microphone and pluck a string. In Auto mode the tuner finds the string by itself. If the pencil line is below the green band the string is flat, so tighten it; above the band it is sharp, so loosen it. When the string is in tune it turns green and you hear a short chime.

**What are the notes of standard guitar tuning?**
From the thickest string to the thinnest: **E2 (82.41 Hz), A2 (110.00 Hz), D3 (146.83 Hz), G3 (196.00 Hz), B3 (246.94 Hz), E4 (329.63 Hz)**, at A4 = 440 Hz. Drop D lowers the sixth string to D2 (73.42 Hz).

**Can it tune a bass, ukulele, violin or other instruments?**
Yes: 4, 5 and 6-string bass (standard E1 A1 D2 G2), ukulele (G4 C4 E4 A4, high or low G, baritone), violin (G3 D4 A4 E5), viola, cello, 5-string banjo, mandolin and oud. Chromatic mode shows the nearest note of whatever you play, so it works for other instruments too.

**Can I tune by ear?**
Yes. Turn on ♪ Note and tap a peg to hear that string's exact pitch, or slide a finger across the strings on the neck to hear the whole tuning.

**How accurate is it?**
The two-stage YIN pitch detector reads test signals to a fraction of a cent and is unit-tested on every string of every tuning. Pro mode calls a string in tune within ±3 cents, Relaxed within ±5 cents.

**Does it work offline? Is it on Google Play?**
Tuning works fully offline; the internet is used only to check GitHub for updates, and that can be turned off. The app is distributed as a signed APK on [GitHub Releases](https://github.com/Evilenor/PencilTune/releases/latest) and updates itself from there.

**Which phones does it support? What language is the app in?**
Any Android phone or tablet with Android 5.0 or newer and a microphone. The app's interface is in English.

**Is it a good GuitarTuna alternative?**
If you want a fast, tiny and ad-free tuner rather than lessons and games, yes: PencilTune is about 105 KB instead of tens of megabytes and opens straight into tuning. PencilTune is an independent project and is not affiliated with GuitarTuna or Yousician.

## ♥ Support the project

<div align="center">

**PencilTune is free and will stay free: no ads, no tracking, no locked features.**<br>
If it saved your ears, your time or a string, you can keep it going.

<br>

<a href="https://the-evilenor.vercel.app/support"><img src="https://img.shields.io/badge/♥%20Donate%20to%20The%20Evilenor-FF5C7A?style=for-the-badge" alt="Donate to The Evilenor" height="52"></a>

<sub><a href="https://the-evilenor.vercel.app/support">the-evilenor.vercel.app/support</a> · or tap the pick on the headstock inside the app</sub>

⭐ A star on this repository helps too.

</div>

## 🌍 In your language

This README is translated into 18 languages (see the links at the top of the page). The app itself is in English and needs no setup, whatever language you search in.

<sub>**Guitar tuner, in other words:** afinador de guitarra · afinador de violão · accordeur de guitare · Gitarrenstimmgerät · accordatore per chitarra · гитарный тюнер · гітарний тюнер · stroik gitarowy · gitar akort aleti · موالف جيتار · تیونر گیتار · गिटार ट्यूनर · 吉他调音器 · 吉他調音器 · ギターチューナー · 기타 튜너 · tuner gitar · ứng dụng lên dây đàn guitar</sub>

## License

Proprietary. The source is published for review only; see [LICENSE](LICENSE). The official app is free to use.

<div align="center">

Made with ♥ by **[The Evilenor](https://the-evilenor.vercel.app/)**

</div>
