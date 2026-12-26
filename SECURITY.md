# Security Policy

## Reporting a Vulnerability

Please report security issues privately using GitHub Security Advisories on this repository, or open an issue without posting keys, IPs, serial numbers, or personal data.

## ADB Safety Notes

- CleanPhone generates a unique RSA-2048 ADB key pair stored only in app-private storage (`filesDir`). It never leaves your phone.
- Always **turn off Wireless debugging / USB debugging** on the target phone after you finish debloating. Plaintext network ADB (`5555`) exposes a shell to anyone on the same LAN.
- In **App settings**, you can **Reset my key** (forces every phone to re-pair) or **Delete everything** (wipes saved devices, restore points, exports, and key from this phone).
- Problem reports and connection details are shared only when you tap **Copy**, **Share**, or **Open GitHub**, and IP addresses are redacted automatically.
- Nothing in this app sends data to any server automatically.
