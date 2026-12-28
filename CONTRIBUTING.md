# Contributing

Thanks for helping improve **Clean My Phone**. Keep changes small, safe, and reversible.

## Ground Rules

- Never weaken the **Hard Denylist** or remove safety checks for core Android, telephony, VoLTE/VoWiFi, camera, gallery, keyboard, WebView, or Play Store packages.
- Keep all ADB actions reversible (`pm uninstall --user 0`, `pm disable-user --user 0`, `pm hide --user 0`, or app-ops) and always write matching rollback commands.
- Keep the UI calm and offline-first: no telemetry, no remote tracking, no unrequested background network polling.

## Reporting Bugs

1. In the app, open **App settings → Report a problem**.
2. Review the redacted report (IP addresses are stripped automatically).
3. Tap **Open GitHub** and paste it into a new issue along with what you expected to happen and what happened instead.

## Pull Requests & Branch Rules

- **No direct pushes to `main`**: `main` is protected for everyone, including collaborators.
- **External contributors**: fork this repository, commit to a feature branch on your fork, and open a Pull Request against `main`.
- **Collaborators**: create a feature branch in this repository and open a Pull Request (do not push directly to `main` or modify release tags).
- **Release tags (`v*`)**: protected against overwrite or deletion.

### Checklist
1. Fork or branch from `main`.
2. Make focused commits with clear messages.
3. Confirm the **Build APK** GitHub Actions workflow (`build` job) passes (`gradle assembleDebug --no-daemon`).
4. Request and obtain at least **1 approval** from the repository owner (`@Piyushjaiswal0` via `.github/CODEOWNERS`).
5. Never commit secrets, keystores, tokens, or unredacted device logs/IPs.
6. Note whether you tested on a physical device (Android version, skin) or build-only.
