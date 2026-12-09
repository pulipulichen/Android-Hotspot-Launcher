# Android Hotspot Launcher

<img src="assets/icon.png" alt="Hotspot Launcher icon" width="120">

Open Hotspot Launcher to turn on Android's internet-sharing Wi-Fi hotspot on supported devices. Use the power button to switch it off, or let the timer turn it off automatically.

[Signed APK downloads](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) · [正體中文](#正體中文) · [Issues](https://github.com/pulipulichen/Android-Hotspot-Launcher/issues)

## Install and use

1. Download `Hotspot-Launcher-<version>.apk` from [GitHub Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases). Android 11 or later is required.
2. Choose **Accessibility** on the home screen and complete **Accessibility setup**. Review the permission disclosure, enable Hotspot Launcher in Android accessibility settings, and place **Hotspot** or **Mobile Hotspot** on the first page of Quick Settings. If Android restricts a sideloaded install, follow the instructions in the setup screen.
3. Test turning the hotspot on and off with the screen unlocked. On Samsung, starting the hotspot may disconnect Wi-Fi. After Accessibility setup, opening the app or requesting hotspot activation allows it to confirm the recognized Samsung Wi-Fi-off dialog automatically. If the dialog cannot be recognized or operated, confirm it manually. On compatible devices, subsequent launches enable the hotspot. The app keeps an already-on hotspot on. Use **Retry** or **System hotspot settings** if control fails.
4. Choose a shutoff time. The initial duration is four hours. Custom times range from 1 minute to 24 hours. Unlimited keeps the hotspot on. The next session uses the last saved choice.
5. Allow **Alarms & reminders** on Android 12+ for more precise background shutoff. Accessibility mode attempts shutoff only with the screen on and unlocked. If the timer expires without confirmed shutoff, the app displays that outcome and lets you retry.

The home screen defaults to **Accessibility** when there is no saved choice. USB debugging is not required in Accessibility mode; the app does not enable USB or wireless debugging. A direct app launch never requests Shizuku authorization automatically; authorize Shizuku explicitly if you choose that mode. Select **Shizuku** in **Control method** to use the separately installed and authorized service. The app saves your choice without changing the hotspot or countdown. It can support background shutoff on devices that require the display to be unlocked for Quick Settings control. The main screen shows the detected hotspot state and the SSID when available through Shizuku. If the app loses track of an Accessibility-mode hotspot session, it keeps the deadline for display but avoids automatically stopping a session it cannot identify. Restarting the phone clears the previous boot's countdown. Android handles restoring the enabled accessibility service after reboot.

Use the left navigation to access the hotspot, Settings, and About. The UI supports English, Traditional Chinese, Simplified Chinese, and Japanese, plus light, dark and system appearance. Compatible side-button shortcuts and NFC automations can launch the app. Quick Settings support varies by device, language and carrier. Samsung One UI on Android 16 and AOSP device behavior still need hands-on verification.

## Build

Use Java 17, Python 3 and Android SDK Platform 36. Use `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:checkTranslations` for local validation. The **Build APK** workflow runs on source pushes to `main` and can also be run manually. **Build AAB** is manual. Each workflow uses the existing signing secrets, verifies the generated package, and publishes its versioned file to GitHub Releases. See [Google Play preparation](GOOGLE_PLAY.md).

## 正體中文

熱點啟動器讓你在相容的 Android 裝置上，開啟 App 就啟用 Wi-Fi 網路共享。

1. 到 [GitHub Releases](https://github.com/pulipulichen/Android-Hotspot-Launcher/releases) 下載並安裝 `Hotspot-Launcher-<version>.apk`。需要 Android 11 以上。
2. 在首頁選擇「無障礙」，完成「無障礙設定」。閱讀用途說明並同意，在 Android 無障礙設定啟用熱點啟動器，再將「行動無線基地台」或「行動熱點」移到快速設定第一頁。若側載後遇到受限設定，請依照精靈提示操作。
3. 螢幕亮起且已解鎖時，先測試開啟與關閉。Samsung 手機開啟熱點時可能會中斷 Wi-Fi 連線。完成無障礙設定後，直接啟動 App 或要求開啟熱點時，App 會自動確認已辨識的 Samsung Wi-Fi 關閉提示。若無法辨識或操作該提示，請手動確認。相容裝置之後打開 App 即可開啟熱點，已開啟的熱點會保持開啟。若失敗，可以重試或到系統熱點設定手動操作。
4. 倒數預設為 **4 小時**，可選預設、自訂 1 分鐘到 24 小時，或不限時間。下次啟動沿用上次選擇。
5. Android 12 以上可授予「鬧鐘和提醒」權限。無障礙模式僅在螢幕亮起且已解鎖時嘗試關閉熱點。若倒數到期但無法確認熱點已關閉，畫面會明確提示並提供重試。

沒有儲存過控制方式時，首頁預設使用「無障礙」。無障礙模式不需要 USB 偵錯；App 不會開啟 USB 或無線偵錯。直接啟動 App 時不會自動要求 Shizuku 授權；選用該模式時請自行授權。可在首頁直接切換為 Shizuku，App 會記住選擇，切換時會保留熱點狀態和倒數。語言與主題可透過左側導覽進入設定調整。重開機會清除上一輪倒數，已啟用的無障礙服務由 Android 恢復。若 App 無法確認仍是同一個熱點工作階段，會保留倒數顯示，避免到期時關閉新的熱點。若在裝置上無法使用快速設定控制，可切回 [Shizuku](https://shizuku.rikka.app/guide/setup/) 或手動操作。Samsung One UI／Android 16 與 AOSP 的實機驗證仍待完成。

在 GitHub Actions 可分別執行 **Build APK** 和 **Build AAB**。APK 在相關檔案推送到 `main` 時自動建置，也可手動執行。AAB 採手動建置。兩種簽署檔案都可在 GitHub Releases 下載。

## Author and license

布丁布丁吃布丁 (pulipulichen) · [Blog](https://blog.pulipuli.info/) · [MIT license](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Privacy policy](https://pages.pulipuli.info/info.pulipuli.app.hotspotlauncher/)
