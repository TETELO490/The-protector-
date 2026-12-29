# The Protector 🔥 (Native Android Kotlin + Jetpack Compose)

A real native Android app built with **Kotlin**, **Jetpack Compose**, **AccessibilityService**, **WindowManager overlays**, **Room Database**, **DataStore**, **Foreground Service**, **UsageStatsManager**, and **Device Admin** to enforce trading discipline on **MetaTrader 5 (`net.metaquotes.metatrader5`)**.

- Zero websites / zero WebView / zero mock or simulated trading data.
- If real MT5 screen text cannot be read, the app strictly displays **`UNKNOWN - Open MT5 Trade tab`**.

## Project Structure

- `app/build.gradle.kts` — App module configuration (`compileSdk 35`, `minSdk 26`, Jetpack Compose, Room + KSP, DataStore)
- `app/src/main/AndroidManifest.xml` — All real permissions, services, and receivers
- `app/src/main/res/xml/accessibility_service_config.xml` — Targets `net.metaquotes.metatrader5`
- `app/src/main/res/xml/device_admin.xml` — Device Admin policy
- `app/src/main/java/com/theprotector/mt5/` — Kotlin source code
  - `accessibility/Mt5ScreenParser.kt` — Parses real Balance, Equity, Margin, Free Margin, Floating PnL, Positions, Symbol, Side, Lots, S/L, T/P, and New Order screen
  - `accessibility/ProtectorAccessibilityService.kt` — Watches MT5 live
  - `overlay/OverlayController.kt` — Real `TYPE_APPLICATION_OVERLAY` full locks, mode selector, non-blocking `⚠️` countdown banner, and `🔒 MONITOR LOCK` banner
  - `domain/SessionClock.kt` — `Africa/Johannesburg` (SAST) sessions + monotonic time-tamper resistance
  - `domain/DisciplineEngine.kt` — Session locks, Prop Firm rules, Live Account deposit/blown rules, non-cancellable -$20 countdown -> Monitor Lock / Full Lock
  - `data/db/` — Room database (`ACTIVE` rules, `PENDING` tomorrow rules, persisted `session_state`, real `event_logs`)
  - `data/store/ProtectorDataStore.kt` — Fast anti-cheat clock anchor & 24-hour disable countdown state
  - `service/ProtectorForegroundService.kt` — Persistent watchdog & UsageStats backup MT5 detector
  - `admin/ProtectorDeviceAdminReceiver.kt` — Uninstall hardening
  - `receiver/BootReceiver.kt` & `receiver/TimeChangeReceiver.kt`
  - `ui/screens/` — Setup Checklist, Home, Live MT5 Reader, Settings (Active vs Pending Tomorrow), Protection & Anti-Cheat (24h countdown + Event Log)
- `codemagic.yaml` — Ready-to-run CI workflow to build an APK from GitHub

## How to Build APK via GitHub + Codemagic

1. Push this repository to GitHub.
2. Log into **Codemagic** and add your GitHub repository.
3. Codemagic will detect `codemagic.yaml`.
4. Select the **`Build The Protector Debug APK`** workflow (`android-debug-apk`) and click **Start new build**.
   - It automatically sets `sdk.dir`, ensures Gradle 8.9 wrapper is generated, and runs `./gradlew assembleDebug`.
   - Download the resulting `.apk` from **Artifacts** (`app/build/outputs/apk/debug/app-debug.apk`).
5. Transfer and install the APK on your Android phone (enable *Install unknown apps* if prompted).
   - For a signed release APK, upload your Android keystore in Codemagic Code Signing Identities and run `android-release-apk`.

## First-Time Phone Setup (Android 13/14/15)

1. Open **The Protector 🔥**.
2. On the **Permission Setup Checklist**, turn ON:
   - **Accessibility Service** (Note: for sideloaded APKs on Android 13+, first go to *App info → ⋮ → Allow restricted settings*, then enable Accessibility).
   - **Display Over Other Apps** (required to start protection).
   - **Usage Access** (backup foreground MT5 detector).
   - **Notifications** (keeps foreground service & Accessibility-OFF alerts visible).
   - **Device Admin** (hardens against accidental uninstall).
   - **Ignore Battery Optimization** (prevents Android from killing background monitoring).
3. Tap **START PROTECTION**.
4. Open MetaTrader 5 and switch to the **Trade** tab so The Protector can read your real screen text.
