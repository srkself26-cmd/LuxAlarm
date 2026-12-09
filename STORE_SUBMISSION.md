# Store Publishing Guide (Google Play Store & Apple App Store)

## Part A: Google Play Store (Android — Ready in This Repo)

### 1. Generate Your Upload Keystore (One-Time)
```bash
keytool -genkeypair -v \
  -keystore ~/luxalarm-release.jks \
  -alias luxalarm \
  -keyalg RSA -keysize 2048 -validity 10000
```
Copy `keystore.properties.example` to `keystore.properties` (gitignored) and fill in your keystore path, alias, and passwords.

### 2. Build the Signed Release App Bundle (`.aab`)
```bash
ANDROID_HOME=~/Android/Sdk ./gradlew bundleRelease
```
Output: `app/build/outputs/bundle/release/app-release.aab`

### 3. Google Play Console Declarations
- **App Access:** All core alarm features work offline without login.
- **Privacy Policy URL:** Host `PRIVACY_POLICY.md` (e.g., via GitHub Pages or raw GitHub URL) and paste the link in Play Console → *App content → Privacy policy*.
- **Exact Alarms (`USE_EXACT_ALARM`):** Declare app category as **Alarm clock / Timer**.
- **Full-Screen Intent (`USE_FULL_SCREEN_INTENT`):** Declare core alarm clock wake-up screen.
- **Foreground Services:**
  - `AlarmService` (`systemExempted`): Plays active alarm audio/vibration and monitors ambient light sensor.
  - `PartnerAlertReceiverService` (`dataSync`): Optional user-enabled SSE listener for encrypted partner alerts.
- **Data Safety Form:**
  - *Does your app collect or share user data?* **No** (for default local use), or declare **Optional encrypted user-configured webhook transmission** if the user enables Partner Push Alerts. No ads, no analytics SDKs.

---

## Part B: Apple App Store (iOS — Platform & Environment Notes)

1. **Build Environment Requirement:**
   - iOS `.ipa` binaries cannot be built or signed on Linux; publishing to the Apple App Store requires **macOS + Xcode** and an **Apple Developer Program** account (\$99/year).
2. **Critical iOS Sensor & Alarm Limitations:**
   - **No Public Ambient Light Sensor API:** Apple does not expose the ambient light sensor (`ALS`) to third-party App Store apps (private IOKit APIs cause automatic App Store rejection). On iOS, light detection must be approximated via **AVFoundation camera frame luminance** while the alarm screen is open.
   - **Background Alarm Audio & Lock Screen:** Unlike Android's `AlarmManager` + `SYSTEM_EXEMPTED` foreground service, iOS restricts background execution. An iOS version must use **Local Notifications (`UNNotificationRequest`)** / **AlarmKit** (iOS 26+) or **Critical Alerts entitlement** (requires special Apple approval).
3. **Recommended Cross-Platform Path:**
   - Share `StatsCalculator`, `EncryptedAlertCrypto`, and `PartnerSharingManager` via **Kotlin Multiplatform (KMP)** or the `rust/luxalarm_core` crate, and build a native **SwiftUI** UI on macOS/Xcode.
   - Note that **Partner Receiver Mode** (receiving decrypted `ntfy.sh` / APNs alerts) works cleanly on iOS without light-sensor restrictions.
