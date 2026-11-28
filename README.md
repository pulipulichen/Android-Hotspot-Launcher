# Android Hotspot Launcher

<img src="assets/icon.png" alt="Hotspot Launcher icon" width="120">

Open Hotspot Launcher to turn on Android's internet-sharing Wi-Fi hotspot on supported devices. Use the power button to switch it off, or let the timer turn it off automatically.

[Signed APK downloads](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) · [正體中文](#正體中文) · [Issues](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues)

## Install and use

1. Download `Hotspot-Launcher.apk` from [GitHub Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases). Android 11 or later is required.
2. Install and start [Shizuku](https://shizuku.rikka.app/guide/setup/). Its Android 11+ wireless-debugging setup supports rootless use.
3. Open Hotspot Launcher and approve Shizuku access. The app attempts to enable the hotspot. If Android rejects the request, use **Retry** or **System hotspot settings**.
4. Choose a shutoff time. The initial duration is four hours. A custom time can be 1 minute to 24 hours, and Unlimited keeps the hotspot on. The app retains an active countdown across launches and uses the last saved duration for new sessions.
5. Allow **Alarms & reminders** on Android 12+ for precise background shutoff. Without this special access Android may deliver the alarm late.

The main screen follows Android's hotspot state and displays its SSID when Shizuku can read it. The app uses Android's saved network settings. Availability depends on the device, Android version, Shizuku authorization and carrier. Force-stopping the app, rebooting, or stopping Shizuku can prevent an existing countdown from closing the hotspot. Android may apply its own hotspot timeouts. The app adds no persistent notification.

Settings include language, theme, and About. English, Traditional Chinese, Simplified Chinese and Japanese are available. Android 12+ can provide Material You colors. A device's side-button shortcut or NFC automation can launch the app if that device supports mapping those triggers to apps.

## Build

Use Java 17, Python 3 and Android SDK Platform 36. Use `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:checkTranslations` for local validation. The **Build Android** workflow publishes a signed APK after a source push to `main`. Run it manually with `output=aab` for a signed bundle. Both formats use the existing repository signing secrets. See [Google Play preparation](GOOGLE_PLAY.md).

## 正體中文

熱點啟動器讓你在相容的 Android 裝置上，開啟 App 就啟用 Wi-Fi 網路共享。

1. 到 [GitHub Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) 下載並安裝 `Hotspot-Launcher.apk`。需要 Android 11 以上。
2. 依照 [Shizuku 設定指南](https://shizuku.rikka.app/guide/setup/) 安裝並啟動 Shizuku。可使用無線偵錯免 Root 啟動。
3. 打開熱點啟動器並授權。熱點使用 Android 系統已設定的名稱、密碼與頻段。若自動啟動失敗，可以重試或到系統熱點設定手動操作。
4. 預設 **4 小時**後自動關閉。可選快捷時間、自訂 1 分鐘到 24 小時，或選擇不限時間。重開 App 會保留進行中的倒數，下一次啟動沿用上次選擇。
5. Android 12 以上可授予「鬧鐘和提醒」權限，讓背景自動關閉更準時。強制停止 App、重開機或停止 Shizuku，可能讓原本的倒數無法關閉熱點。

主畫面會同步系統熱點狀態，並在能讀取時顯示 SSID。App 提供四種語言、淺色／深色／跟隨系統，以及關於頁。側鍵或 NFC 能否啟動 App 取決於裝置和自動化工具。

## Author and license

布丁布丁吃布丁 (pulipulichen) · [Blog](https://blog.pulipuli.info/) · [MIT license](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Privacy policy](https://pulipulichen.github.io/Android-APP-Privacy-Policies/info.pulipuli.app.hotspotlauncher/)
