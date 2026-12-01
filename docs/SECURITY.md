# Security

- Permissions: RECORD_AUDIO to hear the instrument, only while the tuner is on screen (the microphone is released when the app goes to the background); INTERNET and REQUEST_INSTALL_PACKAGES only for the optional in-app update check (GitHub releases, checksum-verified). No location, no contacts, no storage access, no accounts.
- Audio is analysed in memory and discarded. Nothing is recorded, stored or sent anywhere. Tuning never uses the network.
- Settings are stored in private SharedPreferences on the phone and never uploaded.
- The update check asks GitHub for the newest release tag (a few hundred bytes), downloads the APK only when a newer version exists, and verifies size, SHA-256 (when published) and package identity before offering to install. Android additionally refuses an update signed with a different key.
- Update files are served to the package installer through a private, read-only content provider (no broad storage access).
- No third-party libraries: platform APIs only, no analytics, no ads, no crash reporters.
- Found a vulnerability? Please open a private security advisory on the GitHub repository.
