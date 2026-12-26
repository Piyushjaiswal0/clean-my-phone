# CleanPhone

[![Build APK](https://github.com/Piyushjaiswal0/clean-my-phone/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Piyushjaiswal0/clean-my-phone/actions/workflows/build-apk.yml)
[![Release](https://img.shields.io/github/v/release/Piyushjaiswal0/clean-my-phone)](https://github.com/Piyushjaiswal0/clean-my-phone/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

Safely remove preinstalled bloatware, lock-screen ads, and noisy app stores from any Android phone over ADB — **on the same phone**, **over Wi-Fi**, or **via a USB-C / OTG cable**. Everything stays local, offline, and reversible.

Built from the `android-debloat-prompt` (`2026-12-18.2`, [beebom-team/android-debloat-prompt](https://github.com/beebom-team/android-debloat-prompt)) and inspired by the calm craft of [CleanYourTV](https://github.com/Gathin23/cleanyourtv).

## Download

Grab **`clean-my-phone-1.0.0-debug.apk`** from the [Releases page](https://github.com/Piyushjaiswal0/clean-my-phone/releases/latest), install it on Android 8.0+ (`SDK 26+`), and turn off debugging when you finish.

> Debug-signed APK (`com.cleanphone.debloat.debug`) · Version `1.0.0` (`versionCode = 1`) · `minSdk 26` / `targetSdk 35`.

## Features

- **Three connection modes**
  - **This phone** — Wireless Debugging pairing + auto-connect on Android 11+ (no PC needed).
  - **Another phone (Wi-Fi)** — mDNS discovery (`_adb-tls-connect._tcp`, `_adb-tls-pairing._tcp`), TLS pairing, or direct TCP `5555`.
  - **USB cable (OTG)** — phone-to-phone ADB-over-USB Host transport using `UsbManager` (data cable + OTG support required).
- **Safe, offline classification**
  - Bundles `uad_lists.json` (~1.64 MB from [Universal Android Debloater NG](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)).
  - **Hard Denylist** for core Android, Play Store/Services, WebView, camera, gallery, telephony, VoLTE/VoWiFi, biometrics, lock screen, and emergency alerts.
  - Brand keep lists for Samsung, vivo/iQOO, OPPO/realme/OnePlus, Xiaomi/Redmi/POCO, and Motorola.
  - Dependency checks against staying packages before anything runs.
- **Clear review & live sorting**
  - 7-step scan with live progress, elapsed timer, and log stream.
  - Plain-word badges (`Recommended to remove`, `Optional — review first`, `Not recommended`), expandable descriptions, search, sorting by size/RAM, and top-8 **High storage and RAM** card.
  - Animated **Trash** vs **Locked** sorting stage while applying changes.
- **Reversible by design**
  - **Switched off** screen to put individual apps back.
  - **Check for leftovers** after OS updates (with waiting-for-debugging prompt when offline).
  - **Restore point** with `Undo everything` and `Save a copy` (`.zip` backup of `rollback_history.json`, `rollback.sh`, `rollback.bat`, `removal_log.csv`).
- **App settings & privacy**
  - Haptics, Keep screen on, SHA-256 ADB key fingerprint, Check for updates, Licences, Privacy, IP-redacted **Report a problem**, **Connection details**, **Reset my key**, and **Delete everything**.

## Repository Structure

```text
app/src/main/java/com/cleanphone/debloat/
├── AdbClient.kt          # Wi-Fi/TLS ADB client, mDNS discovery, auto-reconnect
├── UsbAdbTransport.kt    # Phone-to-phone ADB-over-USB Host transport
├── DebloatEngine.kt      # 7-step scan, execution, fallbacks, report & rollback writer
├── RulesEngine.kt        # UAD-ng loader, Hard Denylist, brand safety & dependency checks
├── Models.kt             # Data models and wizard step enums
├── Theme.kt              # Matte graphite Material 3 tokens & shared components
├── MainViewModel.kt      # App state, saved devices, zip backup, key reset/delete-all
└── MainActivity.kt       # Compose screens (Landing, Home, Connect, Scan, Review, Apply, Report, Switched off, Restore point, Settings, Problem report)
app/src/main/assets/
└── uad_lists.json        # Bundled offline UAD-ng package database
app/src/main/res/xml/
└── device_filter.xml     # ADB USB interface filter (255/66/1)
.github/workflows/
└── build-apk.yml         # CI build + automated GitHub Release on v* tags
```

## Permissions

- `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` — local Wi-Fi ADB and mDNS discovery.
- `WAKE_LOCK` — keep operation awake during scan/apply.
- `android.hardware.usb.host` (`required="false"`) — optional USB OTG phone-to-phone debugging.
- Merged from `libadb-android`: `READ_PHONE_STATE`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`.

## Build & Release

### Build locally
```bash
gradle assembleDebug --no-daemon
# Output: app/build/outputs/apk/debug/app-debug.apk
```

### Automated releases (GitHub Actions)
- Push / PR to `main` builds and uploads artifact **`clean-my-phone-debug-apk`** (30-day retention).
- Push a version tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) to build and automatically publish a GitHub Release with `clean-my-phone-1.0.0-debug.apk` attached.

## Open-Source Licences

| Component | Licence |
|---|---|
| [libadb-android 3.1.1](https://github.com/MuntashirAkon/libadb-android) | GPL-3.0-or-later / Apache-2.0 (includes LGPL dep `spake2`) |
| [Universal Android Debloater NG](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) (`uad_lists.json`) | GPL-3.0 |
| BouncyCastle `1.81` | Bouncy Castle Licence (MIT-style) |
| Conscrypt `2.5.3` | Apache-2.0 |
| `kotlinx-coroutines-android 1.9.0` | Apache-2.0 |
| Jetpack Compose & AndroidX | Apache-2.0 |

See [LICENSE](LICENSE), [CHANGELOG.md](CHANGELOG.md), [CONTRIBUTING.md](CONTRIBUTING.md), and [SECURITY.md](SECURITY.md).

## Disclaimer

Use at your own risk. Always verify apps in the **Review** screen before applying, keep your restore point, and turn off USB/Wireless debugging when done.
