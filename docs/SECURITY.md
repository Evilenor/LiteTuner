# Security

- Permissions: RECORD_AUDIO to hear the instrument, only while the tuner is on screen (the microphone is released when the app goes to the background); INTERNET and REQUEST_INSTALL_PACKAGES only for the optional in-app update check (GitHub releases, checksum-verified). No location, no contacts, no storage access, no accounts.
- Audio is analysed in memory and discarded. Nothing is recorded, stored or sent anywhere. Tuning never uses the network.
- Settings are stored in private SharedPreferences on the phone and never uploaded.
- The update check asks GitHub for the newest release tag (a few hundred bytes) and downloads the APK only when a newer version exists. An update is offered for install only when its size and SHA-256 are both published and both match the downloaded bytes (an update without a verifiable checksum is refused, never installed), the package is this app, the version is newer, and it is signed with the same certificate as the installed app. Update URLs and every redirect are limited to https GitHub hosts, the download has a size cap and a time limit. Android additionally refuses an update signed with a different key.
- Update files are served to the package installer through a private, read-only content provider (no broad storage access).
- No third-party libraries: platform APIs only, no analytics, no ads, no crash reporters.
- Found a vulnerability? Please open a private security advisory on the GitHub repository.
