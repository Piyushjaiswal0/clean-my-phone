# How to Debloat Any Android Phone

A safe, reversible step-by-step guide using **CleanPhone** (`cleanMyPhone-1.0.0.apk`) or the **Windows / Linux CLI** (`desktop/cleanmyphone.py`). No root required.

Based on the safety rules from [`beebom-team/android-debloat-prompt`](https://github.com/beebom-team/android-debloat-prompt) (`2026-12-18.2`) and the [Universal Android Debloater Next Generation (UAD-ng)](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) package database.

---

## Before You Start

1. **Charge above 50%** and back up important photos/files.
2. **Work/school phones**: stop if your phone is managed by an IT department (Device Owner or Profile Owner). CleanPhone checks this automatically and stops for safety.
3. **Android version limits**:
   - **Android 8–16 (`SDK 26–36`)**: full support — uninstall, disable, mute, restrict, and restore (`cmd package install-existing`).
   - **Android 17+ (`SDK 37+`)**: phones may refuse `pm uninstall --user 0` on preinstalled system apps; CleanPhone automatically offers **Disable** instead.
   - **Android 5–7 (`SDK 21–25`)**: desktop CLI only (app `minSdk` is `26`). Preinstalled system apps are disabled/hidden instead of uninstalled so you can undo them without a factory reset.

---

## Step 1: Turn On Debugging

1. Open **Settings → About phone** (on Xiaomi: **About phone → OS version / MIUI version**).
2. Tap **Build number** 7 times until you see *"You are now a developer"*.
3. Go back to **Settings → System → Developer options** (or **Additional settings → Developer options**).
4. Turn on:
   - **Wireless debugging** (for **This phone** or **Another phone over Wi-Fi**), **OR**
   - **USB debugging** (for **USB cable (OTG)** or the **Windows / Linux CLI**).

---

## Step 2: Connect CleanPhone

Choose one of three modes:

### Option A — This phone (no PC, Android 11+)
1. Open CleanPhone → **Start** → **This phone**.
2. Put Settings and CleanPhone in **split-screen**.
3. Tap **Wireless debugging → Pair device with pairing code**.
4. Enter the IP, pairing port, and 6-digit code in CleanPhone, then tap **Pair device**.
5. Once paired, you can tap **Auto-connect** next time.

### Option B — Another phone (same Wi-Fi)
1. Keep both phones on the same Wi-Fi network.
2. In CleanPhone, choose **Another phone** → **Discover Wi-Fi ADB**.
3. Pair once with the 6-digit code, enter the **Connect port** shown on the target phone's main Wireless debugging screen, and tap **Connect and scan**.

### Option C — USB cable (OTG)
1. Connect both phones with a **data-capable** USB-C cable (or OTG adapter).
2. Turn on **USB debugging** on the target phone.
3. Choose **USB cable** → **Refresh USB** → **Connect USB**.
4. Tap **Allow** on the USB permission dialog on the controller phone, then **Allow** on *"Allow USB debugging?"* on the target phone.

### Option D — Windows or Linux PC
Use [`desktop/cleanmyphone.py`](../desktop/cleanmyphone.py) with Google's official [SDK Platform-Tools (`adb`)](https://developer.android.com/tools/releases/platform-tools). See its section in [README.md](../README.md#windows--linux-desktop-port).

---

## Step 3: Review Safely Before Removing

CleanPhone runs a 7-step scan and sorts apps into clear groups:

| Group | What it contains | Default |
|---|---|---|
| **Ads & Feeds (Group A)** | Glance, lock-screen magazines/carousels, promo installers, pop-up overlays, non-Google app stores | Pre-selected |
| **Recommended (Group B)** | UAD-ng `Recommended` bloatware and partner preloads (`†`) | Opt-in |
| **Advanced (Group B)** | Duplicate/optional OEM or Google apps | Opt-in |
| **Expert (Group B)** | Disabled only — never uninstalled | Opt-in |
| **Background Limit (Group C)** | Stops apps waking in the background without uninstalling | Opt-in |

### Always kept safe (Hard Denylist)
- Core Android, SystemUI, Settings, Play Store (`com.android.vending`), Play Services, WebView.
- Your default Home screen, keyboard, dialer, SMS, browser, caller ID, assistant, accessibility services, camera, and gallery.
- Telephony, SIM, VoLTE/VoWiFi (`volte`, `vowifi`, `wfc`, `wfo`), emergency alerts, biometrics, lock screen, and updater packages.
- Everyday apps (**Probably yours**): WhatsApp, YouTube, Maps, Gmail, Drive, Photos, Calendar, Messages, Files by Google, UPI/banking apps, government apps, and operator self-care apps.

---

## Step 4: Apply, Reboot & Check

1. Tap **Approve and apply**. Watch each app get sorted into **Trash** (uninstalled for user 0) or **Locked** (disabled/muted/restricted).
2. If an OEM blocks uninstalling an app store or system package, CleanPhone logs the error and offers a safe fallback (**Mute**, **Disable**, or **Restrict bg**).
3. Tap **Reboot phone** once after finishing.
4. Reconnect and tap **Measure report** to see before/after app counts, storage freed, and RAM saved.
5. After future Android updates, tap **Check for leftovers** on the Home screen to catch anything re-enabled by the update.

---

## Brand-Specific Notes

- **Samsung (One UI)**: Glance is inside *Wallpaper services* (`com.samsung.android.dynamiclock`). Keep Knox, `smartcallprovider`, `fmm`, `authfw`, `samsungpass*`, and `rampart`.
- **Xiaomi / Redmi / POCO (MIUI / HyperOS)**: Watch for `com.miui.android.fashiongallery` (Wallpaper Carousel), `com.miui.msa.global`, and `com.xiaomi.mipicks` (GetApps). HyperOS may refuse uninstalling some Xiaomi user-facing apps (`Failure [-1000]`).
- **OPPO / realme / OnePlus (ColorOS / OxygenOS)**: Keep `com.coloros.pictorial` (restrict/disable instead of uninstalling if lock-screen settings break), `com.oplus.securepay`, and `com.oplus.phonemanager`. Some ColorOS 16/17 builds block `cmd appops set` over ADB.
- **vivo / iQOO (Funtouch / OriginOS / vOS)**: Always keep `com.vivo.upslide` (Control Center/Recents), `com.vivo.secime.service` (secure PIN keyboard), `com.vivo.daemonService`, `com.volte.config`, and `com.mediatek.wfo.impl`.
- **Motorola**: Check `com.glance.lockscreenM`, `com.motorola.smartfeed`, `com.motorola.brapps`, `com.aura.oobe.motorola`, and `com.dti.motorola`. Keep `com.motorola.ccc.ota` (system updates).

---

## How to Restore / Undo Anything

- **Single app**: Home → **Switched off (N)** → tap **Put back**.
- **Everything**: Home → **Restore point** → **Undo everything**.
- **Backup copy**: Home → **Restore point** → **Save a copy** saves a `.zip` containing `rollback_history.json`, `rollback.sh`, `rollback.bat`, and `removal_log.csv`.
- **Downloaded-type (`†`) apps**: cannot be restored via `install-existing` on single-user phones — reinstall them from Google Play.

---

## Step 5: Turn Off Debugging (Important!)

When you are done:
1. Open **Settings → Developer options**.
2. Turn off **Wireless debugging** and **USB debugging**.
3. Tap **Revoke USB debugging authorisations**.

Leaving network ADB open lets devices on the same Wi-Fi connect to your phone's shell.
