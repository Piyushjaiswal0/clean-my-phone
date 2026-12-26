# Contributing

Thanks for helping improve **CleanPhone**. Keep changes small, safe, and reversible.

## Ground Rules

- Never weaken the **Hard Denylist** or remove safety checks for core Android, telephony, VoLTE/VoWiFi, camera, gallery, keyboard, WebView, or Play Store packages.
- Keep all ADB actions reversible (`pm uninstall --user 0`, `pm disable-user --user 0`, `pm hide --user 0`, or app-ops) and always write matching rollback commands.
- Keep the UI calm and offline-first: no telemetry, no remote tracking, no unrequested background network polling.

## Reporting Bugs

1. In the app, open **App settings → Report a problem**.
2. Review the redacted report (IP addresses are stripped automatically).
3. Tap **Open GitHub** and paste it into a new issue along with what you expected to happen and what happened instead.

## Pull Requests

1. Fork or branch from `main`.
2. Make focused commits with clear messages.
3. Confirm the **Build APK** GitHub Actions workflow passes (`gradle assembleDebug --no-daemon`).
4. Note whether you tested on a physical device (brand, Android version, skin) or build-only.
