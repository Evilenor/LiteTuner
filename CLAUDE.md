# PencilTune - working rules

## Machine rules (owner's standing instructions)
- Do NOT download emulators, system images, SDKs or other large tooling onto the owner's PC. Do not fill the disk.
- Do not run an Android emulator locally. Build, test, sign and release on GitHub Actions (CI) instead.
- Owner's phone: Samsung Galaxy A20 (SM-A205F), Android 11. Keep minSdk/behaviour compatible with it.
- Do not bypass the phone's lock screen. Ask the owner to wake/unlock it if a device check is needed.
- Giving a path or naming the project means permission is granted: add it to Desktop Commander's allowed directories and continue.

## Build & release rule (MANDATORY)
- The app is ALWAYS built on GitHub (GitHub Actions) and released on GitHub. Never build, sign or publish the release APK on the owner's PC.
- Every change goes: commit -> push to main -> CI (`Build & Release`: unit tests, release build, signature/package/checksum verification) must be green.
- A release is only made by pushing a `v*` tag that matches `versionName` in app/build.gradle.kts (bump versionCode and versionName, update CHANGELOG.md and release-notes/vX.Y.Z.md first). GitHub Actions then builds, signs and publishes `PencilTune.apk` + `PencilTune.apk.sha256`.
- After tagging, verify on GitHub: release is public and Latest, both assets present, SHA-256 of the downloaded APK matches the checksum file.
- Never upload a locally built APK to a release. Never commit keystores or secrets (signing secrets live only in GitHub repo secrets).

## Project rules
- Name: **PencilTune** (LiteTuner up to 1.6.1). Package stays `com.evilenor.tuner`; the preferences file stays `litetuner` (renaming it would reset users' settings).
- Every release publishes `PencilTune.apk` and a `LiteTuner.apk` copy (+ `.sha256`): installs up to 1.6.1 look for the old name.
- Never create a new repository called `Evilenor/LiteTuner`: it would break GitHub's redirect that old installs update through.
- The icon and repository art come from `scripts/icon_gen.py`; edit the script, not the generated files.
- App language is English only (strings.xml has no other locale).
- Goal: extremely light and fast GuitarTuna alternative. No runtime dependencies, tiny APK, no bundled audio.
- Releases: tag v*.* -> GitHub Actions builds, signs, verifies and publishes. Auto-update reads GitHub Releases.
- Donate link: https://the-evilenor.vercel.app/support
