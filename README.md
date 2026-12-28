<div align="center">

# CleanPhone

**Android Phone Debloater & Optimizer — No Root, Offline-Cached, Reversible**

[![Build APK](https://github.com/Piyushjaiswal0/clean-my-phone/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Piyushjaiswal0/clean-my-phone/actions/workflows/build-apk.yml)
[![Release](https://img.shields.io/badge/Release-v1.0.0-blue.svg)](https://github.com/Piyushjaiswal0/clean-my-phone/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

[Download](#download) · [Compatibility](#tested-phones--compatibility) · [Guide](docs/HOW_TO_DEBLOAT.md) · [Desktop CLI](#windows--linux-desktop-port) · [Contributing](CONTRIBUTING.md)

</div>

**Debloat any Android phone, enhance performance, and speed up an old phone without root.** CleanPhone safely removes preinstalled bloatware, stops lock-screen ads, silences noisy preinstalled app stores, and frees up RAM and storage over ADB — **on the same phone**, **over Wi-Fi**, **via a USB-C / OTG cable**, or from **Windows / Linux**.

<table align="center">
  <tr>
    <td align="center"><img src="docs/images/landing.jpg" width="230" alt="CleanPhone landing screen" /></td>
    <td align="center"><img src="docs/images/home.jpg" width="230" alt="CleanPhone home dashboard" /></td>
    <td align="center"><img src="docs/images/apply.jpg" width="230" alt="CleanPhone applying changes sorting animation" /></td>
  </tr>
  <tr>
    <td align="center"><sub>Landing</sub></td>
    <td align="center"><sub>Home dashboard</sub></td>
    <td align="center"><sub>Live Trash vs Locked sorting stage</sub></td>
  </tr>
</table>

---

## Download

Grab **`cleanMyPhone-1.0.0.apk`** from the [Releases page](https://github.com/Piyushjaiswal0/clean-my-phone/releases/latest) and install it on Android 8.0+ (`SDK 26+`).

- Package ID: `io.github.piyushjaiswal0.cleanphone` (`.debug` for debug builds) · Version `1.0.0` · `minSdk 26` / `targetSdk 35` · APK-only CI build.
- Step-by-step walkthrough: **[docs/HOW_TO_DEBLOAT.md](docs/HOW_TO_DEBLOAT.md)**

---

## Tested Phones & Compatibility

| Brand / Skin | Status | Notes |
|---|---|---|
| **vivo** | Tested | Works over Wireless Debugging / Wi-Fi ADB; UAD-ng + preload rules remove bloatware safely. |
| **Motorola** | Tested | Works over Wireless Debugging / Wi-Fi ADB; reverts cleanly via restore point. |
| **realme** (ColorOS-based) | Tested | Requires enabling **one OEM setting** in Developer options (e.g. *Disable permission monitoring*) before removing/restricting certain system apps. |
| **Other Android 8+ phones** | Supported | Generic multi-brand rules + on-demand UAD-ng database cover most skins without root. |

> Found a package that works well or gets blocked on your phone? [Open an issue](https://github.com/Piyushjaiswal0/clean-my-phone/issues) to help grow this list.

---

## Features

- **Three mobile connection modes**
  - **This phone** — Wireless Debugging pairing + auto-connect on Android 11+ (no PC needed).
  - **Another phone (Wi-Fi)** — mDNS discovery (`_adb-tls-connect._tcp`, `_adb-tls-pairing._tcp`), TLS pairing, or direct TCP `5555`.
  - **USB cable (OTG)** — phone-to-phone ADB-over-USB Host transport using `UsbManager` (data cable + OTG required).
- **Safe, offline-cached classification**
  - Auto-downloads `uad_lists.json` (~1.64 MB from [Universal Android Debloater NG](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)) on first scan and caches it locally (also updatable in **App settings → UAD-ng database**), with built-in ad/preload and safety rules offline.
  - **Hard Denylist** for core Android, Play Store/Services, WebView, camera, gallery, telephony, VoLTE/VoWiFi, biometrics, lock screen, and emergency alerts.
  - Dependency checks against staying packages before anything runs.
- **Clear review & live sorting**
  - 7-step scan with live progress, elapsed timer, and log stream.
  - Plain-word badges (`Recommended to remove`, `Optional — review first`, `Not recommended`, `Your app — not suggested`), expandable descriptions, global search across all groups, sorting by size/RAM, top-8 **High storage and RAM** card, and collapsible **Protected roles** & **Left out for safety** cards.
  - Live-streaming **Trash** vs **Locked** sorting stage with animated lid/shackle while applying changes.
- **Reversible by design**
  - **Switched off** screen to put individual apps back.
  - **Check for leftovers** after OS updates (with waiting-for-debugging prompt when offline).
  - **Restore point** with `Undo everything` and `Save a copy` (`.zip` backup of `rollback_history.json`, `rollback.sh`, `rollback.bat`, `removal_log.csv`).
- **Privacy & app settings**
  - No account, no telemetry, no remote server. Includes Haptics, Keep screen on, SHA-256 ADB key fingerprint, Check for updates, Licences, Privacy, IP-redacted **Report a problem**, **Connection details**, **Reset my key**, and **Delete everything**.

---

## Windows & Linux Desktop Port

A zero-dependency Python 3 CLI port lives at [`desktop/cleanmyphone.py`](desktop/cleanmyphone.py) and works on **Windows** and **Linux** using Google's official [`adb`](https://developer.android.com/tools/releases/platform-tools) binary.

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

## Known Limits

- **No root**: protected system apps that return `DELETE_FAILED_INTERNAL_ERROR` or `MANAGE_APP_OPS_MODES` are restricted by the phone firmware (on ColorOS-based phones, check **Developer options → Disable permission monitoring**).
- **USB OTG mode** requires a data-capable cable and host phone with OTG support.
- **CI artifacts**: currently builds and releases the debug-signed `.apk` only (no `.aab`).
- **Multi-device history**: `Switched off` and `Restore point` share one `rollback_history.json` across saved devices.

---

## More

| You want to | Look here |
|---|---|
| debloat a phone step by step | [docs/HOW_TO_DEBLOAT.md](docs/HOW_TO_DEBLOAT.md) |
| see what changed in each version | [CHANGELOG.md](CHANGELOG.md) |
| contribute or open a PR | [CONTRIBUTING.md](CONTRIBUTING.md) |
| report a security issue | [SECURITY.md](SECURITY.md) |
| read the licence | [LICENSE](LICENSE) |

---

## Build Locally

```bash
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

## Disclaimer

Use at your own risk. Always verify apps before removing, keep your restore point, and turn off USB/Wireless debugging when done.
