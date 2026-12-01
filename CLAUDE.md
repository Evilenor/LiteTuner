# LiteTuner - working rules

## Machine rules (owner's standing instructions)
- Do NOT download emulators, system images, SDKs or other large tooling onto the owner's PC. Do not fill the disk.
- Do not run an Android emulator locally. Build, test, sign and release on GitHub Actions (CI) instead.
- Owner's phone: Samsung Galaxy A20 (SM-A205F), Android 11. Keep minSdk/behaviour compatible with it.
- Do not bypass the phone's lock screen. Ask the owner to wake/unlock it if a device check is needed.
- Giving a path or naming the project means permission is granted: add it to Desktop Commander's allowed directories and continue.

## Project rules
- App language is English only (strings.xml has no other locale).
- Goal: extremely light and fast GuitarTuna alternative. No runtime dependencies, tiny APK, no bundled audio.
- Releases: tag v*.* -> GitHub Actions builds, signs, verifies and publishes. Auto-update reads GitHub Releases.
- Donate link: https://the-evilenor.vercel.app/support
