# Android Hotspot Launcher

**Launch the app. Turn on your Wi-Fi hotspot. Let it turn off automatically.**

A lightweight Android utility designed to enable internet-sharing Wi-Fi tethering when launched, with manual hotspot controls and a customizable auto-off timer. Rootless control through [Shizuku](https://shizuku.rikka.app/) is a planned approach, subject to device compatibility and technical validation.

[English](#features) · [正體中文](#正體中文) · [Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) · [Issues](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues)

> **Development status:** In planning / early development. No installable APK has been released yet. The features and instructions below describe the intended behavior, not an already working release.

## Why Hotspot Launcher?

When you need to share your phone's mobile internet with a laptop or tablet, opening the system settings and repeatedly toggling tethering can be inconvenient. Hotspot Launcher aims to make this a single app-launch action, while helping avoid leaving the hotspot running unnecessarily.

It is designed to be usable from the app icon or an external shortcut that launches the app, such as a compatible side-button mapping or NFC automation. Those triggers depend on your device and automation software; they are not built-in features of the app.

## Features

- **Enable on launch:** opening the app attempts to enable the Wi-Fi hotspot, rather than blindly toggling it. The main screen remains open.
- **Manual control:** turn the hotspot on or off with a prominent power button; manual shutoff does not require confirmation.
- **Automatic shutoff:** the initial default is **4 hours**. Choose a preset, a custom duration up to 24 hours, or unlimited time.
- **Remember your preference:** use the last saved duration for subsequent sessions.
- **Preserve an active countdown:** reopening the app does not reset a valid timer. Changing the duration while the hotspot is on starts a new countdown; changing it while off sets the next session.
- **Synchronize system state:** reflect external hotspot changes, cancel the timer when the hotspot is turned off, and start the saved countdown when launching with an already enabled hotspot and no active timer.
- **Display actual hotspot status and SSID:** hide the SSID if it cannot be retrieved.
- **Error recovery:** show a retry action and a link to Android's hotspot settings when automatic activation fails.
- **Material 3 interface:** system, light and dark themes, Material You dynamic colors where supported, and accessible controls.
- **Languages:** English, Traditional Chinese (zh-TW), Simplified Chinese (zh-CN), and Japanese. Follow the system by default, with manual language selection and English fallback.
- **About:** app version and build number, author, source code, issue reporting, privacy policy, and license information.

## Main screen concept

The following is a text-based design mockup, not an actual screenshot. The preset buttons are proposed and may change during implementation.

```text
Hotspot Launcher                      Settings

                    ⏻
                    ON
              Hotspot enabled
                (Wi-Fi SSID)

             Automatic shutoff
                  04:00:00
          Turns off when time expires

       [30 min] [1 hour] [2 hours]
       [4 hours] [8 hours] [Unlimited]
               [Custom duration]

          [System hotspot settings]
```

The main screen is intended to remain focused on hotspot controls. The settings screen will contain language, theme and About options. No separate background notification feature or expiry reminder is planned; Android's mandatory system indicators or foreground-service requirements must still be respected.

## Installation and usage (planned)

1. Download the signed APK from [GitHub Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) once a release is available.
2. Install the APK on a compatible Android device. If the implementation requires Shizuku, install and start Shizuku following its [official guide](https://shizuku.rikka.app/guide/setup/), then authorize Hotspot Launcher.
3. Open Hotspot Launcher to attempt to enable internet-sharing Wi-Fi tethering.
4. Connect your laptop or other device to the phone's hotspot using the credentials configured in Android settings.
5. Set the desired shutoff duration, or select Unlimited. The initial duration is 4 hours.
6. Turn off the hotspot manually at any time, or allow the timer to expire.

Use the system hotspot settings to manage the network name, password, security and frequency band. If automatic control is unavailable, use the system settings shortcut.

## Android compatibility and limitations

Android restricts programmatic control of internet-sharing tethering. Ordinary Wi-Fi permissions do not guarantee that an application can enable or disable it. Shizuku may provide a rootless route to privileged operations, but available APIs and permissions can vary with Android versions, device manufacturers and carrier restrictions.

- The final minimum Android version, supported devices, permissions and Shizuku requirements will be documented after implementation and real-device testing.
- A local-only hotspot is not a substitute for internet-sharing tethering and is not the intended feature.
- Automatic shutoff must be validated while the screen is locked, the app is in the background, and after process recreation. The design is to store the timer deadline, rather than rely solely on an on-screen countdown.
- Battery optimization, process termination, device reboot, tethering policies and loss of authorization may affect timer reliability. Exact behavior and any required Android background-execution permissions are still to be determined.
- Hotspot status must reflect the actual system state; the app must not report success simply because an activation request was sent.

## Development

The Android project, Gradle build configuration and CI workflows have not yet been implemented.

Planned development and distribution:

- Material 3 UI, adaptive launcher icon, system font scaling and accessibility support.
- Android string resources and translation consistency checks.
- Unit tests, lint, APK/AAB builds and physical-device tethering tests.
- GitHub Actions: automated APK builds and release publication from `main`; manually dispatched signed AAB builds.
- Stable release signing with a securely managed keystore. Signing credentials must never be committed to the repository or printed in build logs.
- App-specific privacy policy and Google Play Data safety documentation based on the implemented app, before store submission.

See the development issues:

- [#1 – Hotspot control, countdown and main UI](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues/1)
- [#2 – Localization, settings, About, privacy and release infrastructure](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues/2)

## 正體中文

**開啟 App 就開啟 Wi-Fi 熱點，並在指定時間後自動關閉。**

Android Hotspot Launcher 是一款輕量的 Android 網路共享工具，目標是讓手機開啟具網際網路共享功能的 Wi-Fi 熱點更加方便。當筆電或平板需要連線時，只需啟動 App，不必反覆進入系統設定操作。

目前仍處於規劃及初期開發階段，尚未提供可安裝的 APK。預計透過 Shizuku 探索免 Root 控制熱點的方式，實際相容性仍待驗證。

### 主要功能（規劃）

- **啟動即開啟熱點：** 啟動 App 時嘗試開啟熱點，並停留在主畫面；不是反轉目前的開關狀態。
- **手動開關：** 主畫面以大型電源按鈕控制熱點，關閉時不再要求確認。
- **定時自動關閉：** 首次安裝預設 **4 小時（240 分鐘）**，支援快捷時間、自訂時間（最長 24 小時）及不限時間。
- **記住設定：** 下次啟動沿用上次儲存的時間。熱點關閉時也能調整下次的設定。
- **保留倒數：** 熱點已開啟且倒數有效時，重新啟動 App 不重置剩餘時間；開啟期間修改時間則立即重新倒數。
- **同步系統狀態：** 由系統快捷設定關閉熱點時取消倒數；若啟動 App 前熱點已開啟且無有效倒數，使用儲存的時間開始倒數。
- **熱點資訊：** 顯示實際開關狀態與 Wi-Fi 名稱（SSID）；無法取得名稱時隱藏該欄位。
- **錯誤處理：** 開啟失敗時顯示錯誤、重試按鈕及系統熱點設定入口。
- **外觀與語系：** Material 3、Material You 動態色彩、跟隨系統／淺色／深色主題，以及英文、正體中文、簡體中文、日文；語言預設跟隨系統，可手動切換。
- **關於 App：** 版本、Build Number、作者資訊、原始碼、問題回報、隱私政策及開源授權。

### 使用方式（規劃）

1. 正式發布後，從 [GitHub Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) 下載並安裝 APK。
2. 若需要 Shizuku，依照[官方設定指南](https://shizuku.rikka.app/guide/setup/) 啟動並授權 App。
3. 啟動 Hotspot Launcher，嘗試開啟 Wi-Fi 熱點。
4. 使用筆電或其他裝置連線至手機的熱點。
5. 設定自動關閉時間，或選擇不限時間。
6. 不需要分享網路時，可手動關閉熱點，或等待倒數結束自動關閉。

也可以搭配支援啟動 App 的外部快捷方式，例如側鍵映射或 NFC 自動化；實際能否使用取決於手機與自動化工具，並非 App 已內建的功能。

### 權限與相容性

Android 的網路共享熱點控制受系統權限、Android 版本、廠商客製化及電信商政策限制。Shizuku 免 Root 方案仍需真機驗證，不保證所有裝置都能自動控制熱點。本專案不以無網際網路共享功能的 LocalOnlyHotspot 取代真正的網路共享。

倒數必須在離開主畫面、鎖屏等情境下進行驗證。若 Android 背景執行限制或強制通知要求影響可靠性，將在實作階段釐清並記錄。系統熱點的名稱、密碼與頻段仍交由 Android 原生設定管理。

目前的開發進度請參考 [Issues](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues)。正式隱私政策、支援裝置清單、建置指令及下載連結將在相關功能完成並驗證後補上。

## Author / 作者

**Pulipuli Chen（布丁布丁吃布丁）**

- [GitHub profile](https://github.com/pulipulichen)
- [Report a bug or request a feature / 問題回報與功能建議](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues)

## License / 授權

[MIT License](LICENSE) — Copyright © 2026 Pulipuli Chen.
