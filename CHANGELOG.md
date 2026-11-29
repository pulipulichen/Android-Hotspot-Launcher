# Changelog

## 2026-11-29 · 0.2.3

- Recognize Samsung's Wi-Fi confirmation in System UI or Settings. With per-attempt permission, confirm using the button label and its accessible action or a tap within the verified button bounds.

## 2026-11-28 · 0.2.2

- Detect the Samsung Wi-Fi confirmation in its System UI window. Confirm it automatically only after the user grants permission for that attempt, or wait for manual confirmation.
- Expand compact Quick Settings when needed, verify the hotspot state after a single toggle, and dismiss the panel the operation opened. Report panel, tile, confirmation and state failures separately.

## 2026-11-28 · 0.2.1

- Split signed APK and AAB into independent GitHub Actions workflows. Each publishes a versioned file to GitHub Releases. APK builds run on source changes to main and on demand. AAB builds run on demand.
- Wait for manual confirmation when Samsung asks to turn off Wi-Fi, then verify hotspot status. Show separate messages for a missing tile, cancellation, and confirmation or status timeouts. Samsung hardware verification is pending.
- Added the control method selector to the home screen. Default to Accessibility when no method was saved and preserve the current countdown when switching methods.

## 2026-11-28 · 0.2.0

- Added a left navigation drawer, a persistent sidebar on wide screens, and a responsive grid of equal-sized timer options.
- Added guided setup for Android Accessibility hotspot control, the default on new installations. Upgrades retain Shizuku as their control method.
- Verify the target hotspot state before and after tapping Quick Settings. An expired countdown with unconfirmed shutoff remains visible.

## 2026-11-28 · 0.1.0

- Implemented the initial Material 3 hotspot launcher, with Shizuku-backed control, system state and SSID, and a persisted four-hour auto-off timer.
- Added duration presets, a custom time up to 24 hours, and a system hotspot settings fallback.
- Added English, Traditional Chinese, Simplified Chinese and Japanese, theme and language settings, and an About page.
- Used the supplied teal-to-blue icon for the app and added a monochrome themed icon.
- Added translation verification, timer unit tests, Android lint, and GitHub Releases for signed APKs and manually built AABs. The workflow uses GitHub-hosted runners because this repository has no assigned self-hosted runner.
- Build run [46107084299](https://github.com/pulipulichen/Android-Hotspot-Launcher/actions/runs/46107084299) stopped at Install Android SDK on commit `29a1486`: `sdkmanager: command not found` (exit 127). CI now provisions the command-line tools and matching build tools before Gradle starts.
- Runner build [46107188946](https://github.com/pulipulichen/Android-Hotspot-Launcher/actions/runs/46107188946) installed the SDK, then stopped during Gradle Wrapper verification on commit `7061906`. The expected checksum had extra digits. The wrapper now pins the verified SHA-256 of the official Gradle 8.13 binary release.
