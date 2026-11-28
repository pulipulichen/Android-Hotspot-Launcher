# Hotspot Launcher Play metadata

| Field | Value |
| --- | --- |
| Application ID and Gradle namespace | `info.pulipuli.app.hotspotlauncher` |
| Version | 0.2.1, version code 3 |
| Android SDK | Minimum 30, compile and target 36 |
| Category and default language | Tools, English (United States) |
| Locales | en-US, zh-TW, zh-CN, ja-JP |
| Developer website | https://blog.pulipuli.info/ |
| Support | pulipuli.chen@gmail.com |
| Privacy policy | https://pages.pulipuli.info/info.pulipuli.app.hotspotlauncher/ |
| Distributable | Signed APK on main; signed AAB via workflow dispatch |
| Play Console choices | Pricing, countries, enrollment, audience and store submission pending owner review |

The manifest uses Wi-Fi and network state access and Alarms & reminders special access. The hotspot Quick Settings service is protected by the system-only binding permission and declares `isAccessibilityTool=false`. The Accessibility API declaration and device validation are pending. The Shizuku dependency declares its API permission and the app's Shizuku provider is protected by Android's signature-level cross-user permission. App backup is disabled. Play publishing is separate from APK distribution.
