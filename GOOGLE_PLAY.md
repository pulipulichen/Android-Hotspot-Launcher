# Google Play preparation

- Use the package, locales, contacts and policy URL in [App metadata](google_play/APP_METADATA.md).
- Use [store listing drafts](google_play/STORE_LISTINGS.md) and the supplied launcher artwork. Add real-device screenshots and the feature graphic when available before submitting.
- Run the **Build AAB** workflow manually on `main` and download the signed `Hotspot-Launcher-<version>.aab` from GitHub Releases. Confirm the upload certificate in Play App Signing. Increment the version code before uploading an update.
- Review [Google Play User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311) and verify the public privacy URL in an anonymous browser before submitting.
- **Data safety draft:** the implementation has no account, ad, telemetry, or developer upload features. The hotspot's SSID is used in memory and duration, deadline, theme and locale are local. Android and the carrier route tethered traffic independently. Links open outside the app. Review the exact submitted build and its dependencies when completing the Console form.
- Confirm real-device tethering and alarm behavior, and review store eligibility for the Shizuku integration before submitting.

- Hotspot Launcher uses the Accessibility API to operate the selected Quick Settings hotspot tile when the user launches the app, explicitly requests a change, or a timer expires. The app shows an in-app disclosure and obtains affirmative consent before using it. The store listing describes this use. Follow [Google Play’s AccessibilityService API policy](https://support.google.com/googleplay/android-developer/answer/10964491), complete the Permission Declaration Form and provide the requested demonstration video for review. The service declares `isAccessibilityTool=false`.
- Record real-device setup, consent, Quick Settings behavior, reboot behavior, and smartphone screenshots before submission. GitHub APK builds do not submit an app to Google Play.
