# CleanPhone

[![Build APK](https://github.com/Piyushjaiswal0/clean-my-phone/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Piyushjaiswal0/clean-my-phone/actions/workflows/build-apk.yml)
[![Release](https://img.shields.io/github/v/release/Piyushjaiswal0/clean-my-phone)](https://github.com/Piyushjaiswal0/clean-my-phone/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

Safely remove preinstalled bloatware, lock-screen ads, and noisy app stores from any Android phone over ADB — **on the same phone**, **over Wi-Fi**, **via a USB-C / OTG cable**, or from **Windows / Linux**. Everything stays local and reversible.

Built from the `android-debloat-prompt` (`2026-12-18.2`, [beebom-team/android-debloat-prompt](https://github.com/beebom-team/android-debloat-prompt)) and inspired by [CleanYourTV](https://github.com/Gathin23/cleanyourtv).

---

## Preview

| Landing | Home Dashboard | Applying Changes |
| :---: | :---: | :---: |
| <img src="docs/images/landing.jpg" width="220" alt="CleanPhone landing screen" /> | <img src="docs/images/home.jpg" width="220" alt="CleanPhone home dashboard" /> | <img src="docs/images/apply.jpg" width="220" alt="CleanPhone applying changes sorting animation" /> |

*UI concept previews matching CleanPhone's matte graphite Material 3 theme.*

---

## Download

Grab **`cleanMyPhone-1.0.0.apk`** from the [Releases page](https://github.com/Piyushjaiswal0/clean-my-phone/releases/latest) and install it on Android 8.0+ (`SDK 26+`).

- Full step-by-step guide: **[docs/HOW_TO_DEBLOAT.md](docs/HOW_TO_DEBLOAT.md)**
- Package ID: `io.github.piyushjaiswal0.cleanphone` (`.debug` for debug builds) · Version `1.0.0` · `minSdk 26` / `targetSdk 35` · R8-minified Release `.aab` also built in CI.

---

## Features

- **Three mobile connection modes**
  - **This phone** — Wireless Debugging pairing + auto-connect on Android 11+ (no PC needed).
  - **Another phone (Wi-Fi)** — mDNS discovery (`_adb-tls-connect._tcp`, `_adb-tls-pairing._tcp`), TLS pairing, or direct TCP `5555`.
  - **USB cable (OTG)** — phone-to-phone ADB-over-USB Host transport using `UsbManager` (data cable + OTG required).
- **Safe, offline-cached classification**
  - Downloads `uad_lists.json` (~1.64 MB from [Universal Android Debloater NG](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)) on demand in **App settings → UAD-ng database** and caches it locally (keeps built-in Glance/ad & safety rules even without internet).
  - **Hard Denylist** for core Android, Play Store/Services, WebView, camera, gallery, telephony, VoLTE/VoWiFi, biometrics, lock screen, and emergency alerts.
  - Built-in OEM keep lists for manufacturer control centers, secure PIN keyboards, caller ID, and system services.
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

---

## Windows & Linux Desktop Port

A zero-dependency Python 3 CLI port lives at [`desktop/cleanmyphone.py`](desktop/cleanmyphone.py) and works on **Windows** and **Linux** using Google's official [`adb`](https://developer.android.com/tools/releases/platform-tools) binary. It downloads `uad_lists.json` on first run to `~/.cleanphone/uad_lists.json` and applies the same Hard Denylist safety rules:

```bash
# Scan connected phone and list safe removal candidates
python3 desktop/cleanmyphone.py scan

# Uninstall/disable recommended & Group A ads safely (writes rollback.sh + rollback.bat)
python3 desktop/cleanmyphone.py debloat --group a
python3 desktop/cleanmyphone.py debloat --group recommended --dry-run

# Restore everything recorded in rollback_history.json
python3 desktop/cleanmyphone.py revert
```

On Windows, use `python` instead of `python3`.

---

## Repository Structure

```text
app/src/main/java/com/cleanphone/debloat/
├── AdbClient.kt          # Wi-Fi/TLS ADB client, mDNS discovery, auto-reconnect
├── UsbAdbTransport.kt    # Phone-to-phone ADB-over-USB Host transport
├── DebloatEngine.kt      # 7-step scan, execution, fallbacks, report & rollback writer
├── RulesEngine.kt        # On-demand UAD-ng downloader/cache, Hard Denylist & dependency checks
├── Models.kt             # Data models and wizard step enums
├── Theme.kt              # Matte graphite Material 3 tokens & shared components
├── MainViewModel.kt      # App state, saved devices, zip backup, key reset/delete-all
└── MainActivity.kt       # Compose screens
app/src/main/res/
├── mipmap-*/             # Lightweight WebP launcher icons
└── xml/device_filter.xml # ADB USB interface filter (255/66/1)
desktop/
└── cleanmyphone.py       # Windows & Linux zero-dependency Python CLI port
docs/
├── HOW_TO_DEBLOAT.md     # Step-by-step guide for any Android phone
└── images/               # UI reference previews
.github/workflows/
└── build-apk.yml         # CI Debug APK + R8 Release AAB + automated tag Releases
```

---

## Build & Release

```bash
# Build Android APK locally
gradle assembleDebug --no-daemon
# Output: app/build/outputs/apk/debug/app-debug.apk
```

- Pushing to `main` builds and uploads artifact **`cleanMyPhone-apk`** (`cleanMyPhone-1.0.0.apk` + `.sha256`).
- Pushing a `v*` tag (e.g. `git tag v1.0.1 && git push origin v1.0.1`) automatically creates a GitHub Release with `cleanMyPhone-1.0.1.apk` attached.

---

## Open-Source Licences

| Component | Licence |
|---|---|
| CleanPhone source | **MIT** |
| [libadb-android 3.1.1](https://github.com/MuntashirAkon/libadb-android) | Apache-2.0 option (includes LGPL dep `spake2`) |
| [Universal Android Debloater NG](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) (`uad_lists.json`) | GPL-3.0 (downloaded on demand, **not bundled**) |
| BouncyCastle `1.81` | Bouncy Castle Licence (MIT-style) |
| Conscrypt `2.5.3` | Apache-2.0 |
| `kotlinx-coroutines-android 1.9.0` | Apache-2.0 |
| Jetpack Compose & AndroidX | Apache-2.0 |

See [LICENSE](LICENSE), [CHANGELOG.md](CHANGELOG.md), [CONTRIBUTING.md](CONTRIBUTING.md), and [SECURITY.md](SECURITY.md).

## Disclaimer

Use at your own risk. Always verify apps before removing, keep your restore point, and turn off USB/Wireless debugging when done.
