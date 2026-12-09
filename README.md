# Lux Alarm

**Lux Alarm** is an open-source, light-sensitive Android alarm clock built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Room**. It ensures you actually get out of bed by requiring ambient light, monitoring your room after the alarm silences, tracking wake-up analytics, and optionally alerting accountability partners with end-to-end encryption.

---

## Visual Workflow

![Lux Alarm Workflow](docs/images/luxalarm_workflow.jpg)

```mermaid
flowchart TD
    A[Alarm Fires] --> B[Ringtone Fade-In + Large Custom Text]
    B --> C{Light >= Threshold for 3s?}
    C -- No --> D{Still Asleep > 10m?}
    D -- Yes --> E[Send Encrypted Escalation Alert to Partners]
    D -- No --> C
    C -- Yes --> F[Auto-Silence & Start 30m Monitoring]
    F --> G{Darkness > 2m?}
    G -- Yes --> H[Re-Trigger Alarm + Send Dark Relapse Alert]
    H --> C
    G -- No --> I[30m Complete: Stop Service & Record Stats]
    I --> J[Update Home Widget & Analytics]
```

---

## Key Features

| Feature | Description |
|---|---|
| **3-Second Auto-Silence** | Automatically silences the alarm once ambient light stays above your lux threshold for 3s (configurable `1–15s`). |
| **30-Minute Light Monitoring** | Continues monitoring after silencing; if darkness returns for > 2 min (configurable `1–15m`), the alarm re-triggers. |
| **Large Ringing Text** | Custom ringing messages displayed in large bold text, with separate text support for repeating alarms. |
| **Wake-up Analytics & Timeline** | Pro-level KPIs (Efficiency Score, Streaks, Avg Reaction, Relapses), filters, and a dual-metric Canvas timeline chart. |
| **Excel (`.xlsx`) Export with Graph** | Exports filtered wake-up sessions to `.xlsx` with an embedded column chart. |
| **Home Screen Widget** | Glanceable Android widget showing Efficiency Score, Total Alarms, Avg Reaction, Streak, and Last Lux. |
| **Sleep & Wake Consistency Insights** | Toggleable bedtime reminder notifications and a weekly **Best Wake Window** chart. |
| **E2E Encrypted Partner Alerts** | Serverless **AES-256-GCM** + **ECDH** alerts over `ntfy.sh` for up to 3 partners, with **QR Code** pairing and 10-min escalation. |
| **Encrypted Backup & Restore** | Password-encrypted `.luxbackup` export/import of all alarms, settings, partners, and stats. |
| **Deep Customization** | Lux presets (`30 / 100 / 300 lx`), gradual volume fade-in (`0–60s`), App Theme (`System / Light / Dark`), and 4 Ringing Screen gradients. |

---

## Accountability Partner Pairing (Zero-Server E2E)

```mermaid
sequenceDiagram
    participant A as User A (Alarm Owner)
    participant N as ntfy.sh (Zero-Knowledge Relay)
    participant B as User B (Partner)
    A->>B: Show Pairing QR (Relay URL + ECDH Public Key)
    B->>B: Scan QR & Derive Shared AES-256-GCM Key
    A->>N: POST AES-256-GCM Ciphertext (Wake / Relapse / Escalation)
    N->>B: SSE Stream Delivers Ciphertext
    B->>B: Decrypt Locally & Show Native Notification
```

---

## Documentation & Guides
- **Workflow & Feature Guide (Excel):** [docs/LuxAlarm_Workflow_Guide.xlsx](docs/LuxAlarm_Workflow_Guide.xlsx)
- **Privacy Policy:** [PRIVACY_POLICY.md](PRIVACY_POLICY.md)
- **Play Store & App Store Publishing Guide:** [STORE_SUBMISSION.md](STORE_SUBMISSION.md)

---

## Build & Test

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build Play Store release App Bundle (.aab)
./gradlew bundleRelease
```
