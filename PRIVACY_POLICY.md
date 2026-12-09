# Lux Alarm Privacy Policy

**Effective Date:** December 10, 2026

Lux Alarm is an open-source, privacy-first alarm clock application.

## 1. Data Stored Locally on Your Device
- **Alarms, Settings, and Wake-up Analytics:** Stored locally in your device's private Room/SQLite database and `SharedPreferences`. No account or cloud sync is required.
- **Ambient Light Sensor:** Read locally in real time to verify room brightness when dismissing or monitoring an alarm. Sensor readings are never uploaded to any analytics or ad network.

## 2. Optional Features & Permissions
- **Camera (`CAMERA`):** Used *only* when you tap **Scan QR** to scan an accountability partner's pairing QR code. No photos or videos are captured, stored, or transmitted.
- **Internet (`INTERNET`):** Used *only* if you explicitly enable **Accountability Partner Alerts** or **Partner Receiver Mode**. Outgoing payloads are encrypted end-to-end on your device using **AES-256-GCM** (with your shared or ECDH-derived 256-bit key) before transmission to the relay URL you configure (e.g., `ntfy.sh`).
- **Notifications, Exact Alarms, & Full-Screen Intent:** Used solely to fire alarms reliably, show bedtime reminders (if enabled), and display decrypted partner alerts (if enabled).

## 3. Exports & Backups
- Excel (`.xlsx`) reports and encrypted backups (`.luxbackup`) are created locally and shared only when you explicitly initiate an export.

## 4. Third-Party Tracking
Lux Alarm contains **no ads, no third-party analytics SDKs, and no tracking**.

## 5. Contact
For questions or data deletion requests (which you can also perform anytime via **Clear Statistics** or **Revoke All Partners** in the app), contact the repository maintainer via GitHub: `https://github.com/srkself26-cmd/LuxAlarm`.
