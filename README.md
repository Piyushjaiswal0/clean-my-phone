# CleanPhone (`clean-my-phone`)

Android app built from the `android-debloat-prompt` (`2026-12-18.2`, `github.com/beebom-team/android-debloat-prompt`).  
Removes preinstalled bloatware safely and reversibly over ADB — either on **the same phone** (Wireless Debugging) or on **another phone on the same Wi-Fi**.

## APK Summary

| Field | Value |
|---|---|
| App Name | CleanPhone |
| Package (debug) | `com.cleanphone.debloat.debug` |
| Version | `1.0.0` (`versionCode = 1`) |
| `minSdk` / `targetSdk` / `compileSdk` | `26` (Android 8.0) / `35` (Android 15) / `35` |
| UI Stack | Kotlin 2.0.21 + Jetpack Compose Material 3 |
| ADB Engine | `com.github.MuntashirAkon:libadb-android:3.1.1` + BouncyCastle `1.81` |
| Native Libs | `libspake2.so` (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) for Wireless Debugging TLS pairing |
| Bundled Assets | `app/src/main/assets/uad_lists.json` (~1.64 MB, UAD-ng package database) |

## What's Inside the APK

### 1. Dual-Mode ADB Connection (`AdbClient.kt`)
- **This Phone (Wireless Debugging)**: Android 11+ (`SDK 30+`), no PC required. Pair with 6-digit code + port, then use **Auto-Connect**.
- **Another Phone (Same Wi-Fi)**: mDNS discovery (`_adb-tls-connect._tcp`, `_adb-tls-pairing._tcp`), TLS pairing, or direct TCP port `5555`.
- Generates and stores a persistent RSA-2048 key and self-signed X.509 cert in app internal storage (`filesDir`).

### 2. Device Detection & Safety Net (`DebloatEngine.kt`)
- **Phase 1**: Reads `getprop` brand/model/SDK/skin (One UI, HyperOS, MIUI, ColorOS, realme UI, OxygenOS, Funtouch/OriginOS/vOS, EMUI, MagicOS), carrier, `ro.config.low_ram`, Play Store presence, user count, and `dumpsys device_policy` (stops on Device/Profile Owner or SDK < 21; warns on SDK 37+).
- **Phase 2**: Reads `pm list packages --user 0` (`-f -u`, `-s`, `-3`, `-d`), detects protected roles (`HOME`, keyboard, dialer, SMS, browser, caller ID, assistant, accessibility, WebView, camera, gallery), checks `SYSTEM_ALERT_WINDOW` overlays, and records before snapshots (`df /data`, `dumpsys meminfo`, `dumpsys diskstats`, `/proc/uptime`).

### 3. Classification & Safety Rules (`RulesEngine.kt`)
Uses the bundled UAD-ng JSON list plus built-in prompt rules:
- **Hard Denylist**: core Android, Google core, WebView, camera/gallery, and word-boundary protection (`ims`, `telephony`, `volte`, `vowifi`, `wfc`, `cellbroadcast`, `emergency`, `sos`, `overlay`, `rro`, `framework`, `setupwizard`, `provision`, `updater`, `ota`, `fota`, `systemupdate`, `biometric`, `fingerprint`, `faceunlock`, `facerecognition`, `camera`, `snapcam`, `gallery`, `album`, `keyguard`, `lockscreen`, `mediaprovider`, `securitycenter`, `knox`, `findmy`).
- **Keep for safety**: Samsung (`knox`, `smartcallprovider`, `fmm`, `authfw`, `samsungpass*`, `rampart`), vivo (`upslide`, `secime.service`, `daemonService`, `volte.config`, `mediatek.wfo.impl`), ColorOS (`securepay`, `phonemanager`), SIM/modem/emergency/mainline helpers.
- **Probably yours**: everyday Google apps, UPI/banking/wallets, gov apps, operator self-care apps, messaging.
- **Partner preloads (`†`)**: preinstalled games/shopping/social/loan apps (reinstallable from Play Store).
- **Groups**:
  - **Group A (pre-selected)**: Glance & lock-screen feeds (`A1`), ads/promo installers (`A2`), pop-up overlay restrictions (`A3`), non-Google preinstalled app stores (`A4` — uninstall if Recommended & Play Store exists, otherwise Mute).
  - **Group B (opt-in)**: UAD-ng `Recommended`, `Advanced`, and `Expert` (disable only).
  - **Group C (opt-in)**: Background restrict (`RUN_ANY_IN_BACKGROUND`, `RUN_IN_BACKGROUND`, standby bucket `restricted`).
- **Dependency check**: Re-checks `neededBy` and reverse `dependencies` against staying packages before execution.

### 4. UI, Execution, Fallbacks, Revert & Exports (`Theme.kt`, `MainViewModel.kt`, `MainActivity.kt`)
- Matte graphite Material 3 design system with **Home dashboard** (live status pill, device frame card, grouped action rows), **App settings** (Haptics toggle, Keep screen on toggle, bundled database & SHA-256 ADB key fingerprint, repository link, open-source licences), and full tool screens (**Connect → Scan → Review → Apply → Report → Revert**).
- One command per package with refusal handling: ColorOS `MANAGE_APP_OPS_MODES`, HyperOS `Failure [-1000]`, `DELETE_FAILED_*`, Android 17+ `only root can delete system app`, auto-mute fallback for refused A4 stores.
- Configurable refusal policy (`Ask at end`, `Disable`, `Restrict bg`, `Leave`).
- **In-app Revert tab**: saves successful rollback commands to `filesDir/rollback_history.json` (newest-first, persists across restarts) so you can **Revert** single apps or **Revert All** directly over ADB without a PC, plus immediately writes `rollback.sh`/`rollback.bat`.
- One-tap **Reboot Phone** + re-enabled-after-boot check.
- Before / After / Change table (`apps`, `system`, `downloaded`, `disabled`, `/data` used/free, removed PSS RAM, whole-phone RAM).
- Share-sheet export via `FileProvider`:
  - `rollback.sh` (Linux/macOS undo script, newest-first)
  - `rollback.bat` (Windows undo script, newest-first)
  - `removal_log.csv` (timestamped execution log)
  - `report.md` (Markdown report)

## Permissions

Declared by the app:
- `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` — Wi-Fi ADB and mDNS discovery.
- `WAKE_LOCK` — keep operation awake during execution.

Merged from `libadb-android` transitive manifest:
- `READ_PHONE_STATE`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`.

## Known Limitations / Not Included
- No `uiautomator` auto-tapping for OPPO App Market / vivo V-Appstore settings switches.
- No Optimize step (`cmd package bg-dexopt-job` / `compile -m speed`).
- Debug-signed APK (not R8-shrunk or release-signed).

## Build Workflow (GitHub Actions)

Every push or pull request to `main` (or manual **Run workflow**) runs [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml):
1. Checks out the repo on `ubuntu-latest`.
2. Installs JDK 21 (Temurin), Android SDK platform `35` + build-tools `35.0.0`, and Gradle `8.8`.
3. Runs `gradle assembleDebug --no-daemon`.
4. Uploads the built APK as artifact **`clean-my-phone-debug-apk`** (retained 30 days).

### Download the APK from GitHub
1. Open the **Actions** tab in this repository.
2. Click the latest green **Build APK** run.
3. Download **`clean-my-phone-debug-apk`** under **Artifacts**, unzip it, and install `app-debug.apk` on your Android phone.

### Build Locally
```bash
gradle assembleDebug --no-daemon
# Output: app/build/outputs/apk/debug/app-debug.apk
```
