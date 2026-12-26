#!/usr/bin/env python3
"""
CleanPhone Desktop CLI (Windows & Linux)
Zero-dependency Python 3 port using Google SDK Platform-Tools (adb)
and the bundled UAD-ng package database (app/src/main/assets/uad_lists.json).
"""

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.request
from datetime import datetime
from pathlib import Path

UAD_URL = (
    "https://raw.githubusercontent.com/Universal-Debloater-Alliance/"
    "universal-android-debloater-next-generation/main/resources/assets/uad_lists.json"
)
CACHE_DIR = Path.home() / ".cleanphone"
UAD_PATH = CACHE_DIR / "uad_lists.json"
HISTORY_FILE = Path("rollback_history.json")
ROLLBACK_SH = Path("rollback.sh")
ROLLBACK_BAT = Path("rollback.bat")

HARD_DENY_EXACT = {
    "android",
    "com.android.systemui",
    "com.android.settings",
    "com.android.shell",
    "com.android.phone",
    "com.android.server.telecom",
    "com.android.vending",
    "com.google.android.gms",
    "com.google.android.gsf",
    "com.google.android.webview",
    "com.android.webview",
    "com.google.android.setupwizard",
    "com.android.packageinstaller",
    "com.google.android.packageinstaller",
    "com.android.permissioncontroller",
    "com.google.android.permissioncontroller",
    "com.android.externalstorage",
    "com.android.documentsui",
    "com.google.android.documentsui",
    "com.android.bluetooth",
    "com.android.nfc",
    "com.android.se",
    "com.android.stk",
    "com.android.mms",
    "com.android.mms.service",
}

HARD_DENY_WORDS = {
    "ims", "telephony", "volte", "vowifi", "wfc", "wfo", "cellbroadcast",
    "emergency", "sos", "overlay", "rro", "framework", "setupwizard",
    "provision", "updater", "ota", "fota", "systemupdate", "biometric",
    "fingerprint", "faceunlock", "facerecognition", "camera", "snapcam",
    "gallery", "album", "keyguard", "lockscreen", "mediaprovider",
    "securitycenter", "knox", "findmy",
}

GLANCE_AND_AD_PREFIXES = (
    "com.glance.", "com.inmobi.", "com.taboola.",
    "com.aura.oobe.", "com.ironsource.appcloud.", "com.dti.", "com.digitalturbine.",
)

GLANCE_EXACT = {
    "com.miui.android.fashiongallery",
    "com.mfashiongallery.emag",
    "com.heytap.pictorial",
    "com.haokan.pictorial",
    "com.vivo.magazine",
    "com.transsion.magazineservice.hios",
    "com.transsion.magazineservice.xos",
    "com.huawei.magazine",
    "com.hihonor.magazine",
    "com.samsung.android.dynamiclock",
    "com.miui.msa.global",
    "com.miui.systemAdSolution",
    "com.miui.hybrid",
    "com.motorola.smartfeed",
    "com.motorola.brapps",
    "com.samsung.android.mapsagent",
    "com.samsung.android.app.omcagent",
    "com.samsung.discover",
    "com.samsung.discover.sep",
}

GLANCE_EXCEPTIONS = {
    "com.lge.faceglance.trustagent",
    "com.samsung.android.service.pentastic",
    "com.google.android.apps.magazines",
    "com.oplus.keyguard.clock.magazine",
}


def find_adb() -> str:
    found = shutil.which("adb")
    if found:
        return found
    candidates = [
        Path(r"C:\platform-tools\adb.exe"),
        Path.home() / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"),
        Path.home() / "Downloads" / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"),
    ]
    for c in candidates:
        if c.exists():
            return str(c)
    print("ERROR: adb not found. Install Google SDK Platform-Tools:")
    print("https://developer.android.com/tools/releases/platform-tools")
    sys.exit(1)


def adb_run(adb: str, *args: str, serial: str | None = None) -> str:
    cmd = [adb]
    if serial:
        cmd += ["-s", serial]
    cmd += list(args)
    res = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    lines = [
        ln for ln in (res.stdout + "\n" + res.stderr).splitlines()
        if not ln.startswith("* daemon ")
    ]
    return "\n".join(lines).strip()


def pick_device(adb: str, serial: str | None) -> str:
    if serial:
        return serial
    out = adb_run(adb, "devices")
    devs = []
    for ln in out.splitlines()[1:]:
        parts = ln.split()
        if len(parts) >= 2 and parts[1] == "device":
            devs.append(parts[0])
    if len(devs) == 0:
        print("ERROR: No authorized device found. Turn on USB debugging and tap Allow.")
        sys.exit(1)
    if len(devs) > 1:
        print(f"ERROR: Multiple devices connected ({len(devs)}). Pass --serial <id>.")
        sys.exit(1)
    return devs[0]


def load_uad() -> dict:
    if not UAD_PATH.exists():
        try:
            CACHE_DIR.mkdir(parents=True, exist_ok=True)
            print(f"Downloading UAD-ng database to {UAD_PATH}...")
            urllib.request.urlretrieve(UAD_URL, UAD_PATH)
        except Exception as e:
            print(f"WARNING: Could not download UAD-ng database ({e}); using built-in Glance/ad rules only.")
            return {}
    try:
        raw = json.loads(UAD_PATH.read_text(encoding="utf-8"))
        return {k.lower(): v for k, v in raw.items()}
    except Exception as e:
        print(f"WARNING: Failed to read {UAD_PATH} ({e}); using built-in rules only.")
        return {}


def is_hard_denied(pkg: str) -> bool:
    low = pkg.lower()
    if low in HARD_DENY_EXACT or low.startswith("com.android.providers."):
        return True
    parts = [p for p in re.split(r"[._]", low) if p]
    return any(p.startswith(w) or p.endswith(w) for p in parts for w in HARD_DENY_WORDS)


def is_group_a(pkg: str, uad: dict) -> bool:
    if pkg in GLANCE_EXCEPTIONS:
        return False
    if pkg in GLANCE_EXACT or pkg.startswith(GLANCE_AND_AD_PREFIXES):
        return True
    low = pkg.lower()
    if any(k in low for k in ("glance", "pictorial", "fashiongallery", "magazineservice")):
        return True
    entry = uad.get(low)
    if entry:
        desc = (entry.get("description") or "").lower()
        removal = entry.get("removal") or ""
        if removal in ("Recommended", "Advanced") and any(
            w in desc for w in ("lock screen stories", "lock screen magazine", "wallpaper carousel", "shows ads", "adware")
        ):
            return True
    return False


def get_packages(adb: str, serial: str) -> set[str]:
    out = adb_run(adb, "shell", "pm", "list", "packages", "--user", "0", serial=serial)
    return {ln.replace("package:", "").strip() for ln in out.splitlines() if ln.startswith("package:")}


def classify(packages: set[str], uad: dict) -> dict[str, list[tuple[str, str, str]]]:
    groups = {"a": [], "recommended": [], "advanced": [], "expert": []}
    for pkg in sorted(packages):
        if is_group_a(pkg, uad):
            desc = (uad.get(pkg.lower(), {}).get("description") or "Glance / lock-screen feed / ad service").replace("\n", " ")[:90]
            groups["a"].append((pkg, "uninstall", desc))
            continue
        if is_hard_denied(pkg):
            continue
        entry = uad.get(pkg.lower())
        if not entry:
            continue
        rem = entry.get("removal")
        desc = (entry.get("description") or "").replace("\n", " ")[:90]
        if rem == "Recommended":
            groups["recommended"].append((pkg, "uninstall", desc))
        elif rem == "Advanced":
            groups["advanced"].append((pkg, "uninstall", desc))
        elif rem == "Expert":
            groups["expert"].append((pkg, "disable", desc))
    return groups


def get_sdk(adb: str, serial: str) -> int:
    raw = adb_run(adb, "shell", "getprop", "ro.build.version.sdk", serial=serial)
    return int(raw) if raw.isdigit() else 0


def write_rollbacks(history: list[dict]) -> None:
    HISTORY_FILE.write_text(json.dumps(history, indent=2), encoding="utf-8")
    sh_lines = ["#!/usr/bin/env bash", "# CleanPhone rollback script (newest first)"]
    bat_lines = ["@echo off", "REM CleanPhone rollback script (newest first)"]
    for rec in history:
        cmd = rec["restore_cmd"]
        sh_lines.append(f"adb shell {cmd}")
        bat_lines.append(f"adb shell {cmd}")
    ROLLBACK_SH.write_bytes(("\n".join(sh_lines) + "\n").encode("utf-8"))
    ROLLBACK_BAT.write_bytes(("\r\n".join(bat_lines) + "\r\n").encode("utf-8"))


def cmd_scan(args) -> None:
    adb = find_adb()
    serial = pick_device(adb, args.serial)
    sdk = get_sdk(adb, serial)
    brand = adb_run(adb, "shell", "getprop", "ro.product.brand", serial=serial)
    model = adb_run(adb, "shell", "getprop", "ro.product.model", serial=serial)
    print(f"Device: {brand} {model} (SDK {sdk})")
    pkgs = get_packages(adb, serial)
    uad = load_uad()
    groups = classify(pkgs, uad)
    print(f"Total packages (user 0): {len(pkgs)}")
    for key, title in (
        ("a", "Group A (Glance / Ads / Feeds)"),
        ("recommended", "Recommended"),
        ("advanced", "Advanced"),
        ("expert", "Expert (disable only)"),
    ):
        print(f"\n--- {title}: {len(groups[key])} ---")
        for pkg, act, desc in groups[key][:40]:
            print(f"  [{act}] {pkg} - {desc}")
        if len(groups[key]) > 40:
            print(f"  ... and {len(groups[key]) - 40} more")


def cmd_debloat(args) -> None:
    adb = find_adb()
    serial = pick_device(adb, args.serial)
    sdk = get_sdk(adb, serial)
    if sdk < 21:
        print("ERROR: Android 4.4 or older is not supported without root.")
        sys.exit(1)
    pkgs = get_packages(adb, serial)
    uad = load_uad()
    groups = classify(pkgs, uad)
    chosen = groups[args.group]
    if not chosen:
        print(f"Nothing matched in group '{args.group}'.")
        return

    print(f"Target group '{args.group}': {len(chosen)} package(s)")
    if args.dry_run:
        for pkg, act, desc in chosen:
            print(f"  DRY RUN [{act}] {pkg}")
        return

    history = json.loads(HISTORY_FILE.read_text(encoding="utf-8")) if HISTORY_FILE.exists() else []
    new_records = []
    for pkg, act, _ in chosen:
        # On Android 5-7 (SDK < 26) avoid uninstalling system packages without install-existing
        if sdk < 26 and act == "uninstall":
            act = "disable" if sdk >= 23 else "hide"
        if act == "uninstall":
            out = adb_run(adb, "shell", "pm", "uninstall", "--user", "0", pkg, serial=serial)
            restore = f"cmd package install-existing --user 0 {pkg}"
        elif act == "hide":
            out = adb_run(adb, "shell", "pm", "hide", "--user", "0", pkg, serial=serial)
            restore = f"pm unhide --user 0 {pkg}"
        else:
            out = adb_run(adb, "shell", "pm", "disable-user", "--user", "0", pkg, serial=serial)
            restore = f"pm enable --user 0 {pkg}"
        ok = ("success" in out.lower()) or ("new state: disabled" in out.lower()) or ("new hidden state: true" in out.lower())
        print(f"  {'OK' if ok else 'FAIL'} [{act}] {pkg}: {out}")
        if ok:
            new_records.append({
                "package": pkg,
                "action": act,
                "restore_cmd": restore,
                "timestamp": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            })

    if new_records:
        write_rollbacks(list(reversed(new_records)) + history)
        print(f"\nSaved {len(new_records)} action(s) to {HISTORY_FILE}, {ROLLBACK_SH}, {ROLLBACK_BAT}.")
        print("Reboot the phone once, then turn off USB/Wireless debugging.")


def cmd_revert(args) -> None:
    if not HISTORY_FILE.exists():
        print(f"No {HISTORY_FILE} found in current directory.")
        return
    adb = find_adb()
    serial = pick_device(adb, args.serial)
    history = json.loads(HISTORY_FILE.read_text(encoding="utf-8"))
    remaining = []
    for rec in history:
        out = adb_run(adb, "shell", *rec["restore_cmd"].split(), serial=serial)
        ok = "error" not in out.lower() and "exception" not in out.lower() and "failure" not in out.lower()
        print(f"  {'OK' if ok else 'FAIL'} restore {rec['package']}: {out}")
        if not ok:
            remaining.append(rec)
    write_rollbacks(remaining)
    print(f"\nDone. {len(history) - len(remaining)} restored, {len(remaining)} remaining.")


def main() -> None:
    parser = argparse.ArgumentParser(description="CleanPhone Desktop CLI (Windows & Linux)")
    parser.add_argument("--serial", help="ADB device serial (optional if only one device connected)")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("scan", help="Inspect connected phone and list safe bloatware candidates")

    p_deb = sub.add_parser("debloat", help="Remove/disable a candidate group and save rollback scripts")
    p_deb.add_argument("--group", choices=["a", "recommended", "advanced", "expert"], default="a")
    p_deb.add_argument("--dry-run", action="store_true", help="Print actions without changing the phone")

    sub.add_parser("revert", help="Undo saved changes from rollback_history.json")

    args = parser.parse_args()
    if args.cmd == "scan":
        cmd_scan(args)
    elif args.cmd == "debloat":
        cmd_debloat(args)
    elif args.cmd == "revert":
        cmd_revert(args)


if __name__ == "__main__":
    main()
