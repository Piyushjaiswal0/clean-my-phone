# Changelog

All notable changes to **Clean My Phone** are documented here.

## [1.0.1] - 2026-12-28

### Added
- **Switched off screen**: search box to filter by app name or package name (with clear button).
- **Per-device switched-off filtering**: Switched off screen and Home screen count now show only the apps switched off on the currently active device.

### Changed
- **Review screen card layout**: moved non-zero Size and RAM pills to the left of the action pill in the header row, hid `0 MB` pills, ellipsized long titles cleanly, and removed the duplicate badge row from expanded cards.

## [1.0.0] - 2026-12-27

First public release of Clean My Phone (`io.github.piyushjaiswal0.cleanphone`, MIT License).

### Added
- **Landing & Home dashboard**: first-time onboarding (`Your phone, tidied up.`), last connected device card, saved devices list, and `+ Set up another phone`.
- **Three connection modes**:
  - **This phone** (Wireless Debugging auto-connect on Android 11+ with friendly error handling and automatic stale-port fallback).
  - **Another phone (Wi-Fi)** (mDNS discovery, TLS pairing, direct TCP port `5555`).
  - **USB cable (OTG)** (phone-to-phone ADB-over-USB Host transport using `UsbManager`, with Android 14+ explicit `PendingIntent` fix).
- **7-step device scan**: live progress checklist, elapsed timer, log stream, cancel button, device/skin/SDK detection, and before/after storage & RAM snapshots.
- **Generic multi-brand UAD-ng + safety rules engine**: auto-downloads `uad_lists.json` on first scan and caches it locally (also updatable in **App settings**). Classifies all non-essential UAD-ng packages (including preloaded and store-installed extras), with Hard Denylist, manufacturer safety keep lists, partner preload tagging, and dependency checks.
- **Review UX**: plain-word group labels (`Ads & Feeds`, `Recommended`, `Advanced`, `Expert (Caution)`, `Background Limit`, and opt-in `Your apps`), `Recommended to remove` / `Optional — review first` / `Not recommended` / `Your app — not suggested` badges, expandable descriptions (`Show more`), global search across all groups with clear button, sorting (`Default`, `Largest size`, `Highest RAM`), top-8 `High storage and RAM` card, and collapsible `Protected roles` & `Left out for safety` cards.
- **Applying changes sorting stage**: live-streaming app tile (icon + name) routed into **Trash** (uninstall) or **Locked** (disable/hide/mute/restrict) chambers with animated lid/shackle and real-time counts.
- **Adaptive launcher icon**: full-bleed `#000000` black background with white minimalist icon (round and standard adaptive icon support, no white corners).
- **Switched off, Check for leftovers & Restore point**:
  - Per-app `Put back` screen for switched-off apps.
  - `Check for leftovers` with waiting-for-debugging prompt sheet when offline.
  - `Restore point` screen with `Undo everything` and `Save a copy` (`.zip` export via Android Storage Access Framework).
  - Persistent `rollback_history.json` plus `rollback.sh`, `rollback.bat`, `removal_log.csv`, and `report.md` exports.
- **App settings**: `Haptics`, `Keep screen on`, `Version 1.0.0`, `UAD-ng database` downloader/updater, SHA-256 `Phone key`, `Check for updates`, `Licences` sheet, `Privacy` sheet, dedicated `Report a problem` screen (IP-redacted), `Connection details` sheet, `Reset my key`, and `Delete everything`.
- **Windows & Linux CLI port**: `desktop/cleanmyphone.py` using system `adb` and cached UAD-ng rules.

### Known limitations
- CI currently builds and releases the debug-signed `.apk` only (no `.aab`).
- USB OTG mode requires a data-capable cable and host phone with OTG support.
- `Switched off` and `Restore point` currently share one `rollback_history.json` across saved devices.
