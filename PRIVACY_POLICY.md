# Privacy Policy — Access

**Last updated:** December 29, 2026  
**Package name:** `com.aistudio.access.krmvqx`  
**Developer:** Surya Dutt S (G-Sury-A)

Access is designed to be **offline-first and privacy-respecting**. Core shielding, pattern learning, Earned Break detection, pre-spike notifications, and insights all run strictly on your device.

## 1. Data Stored Locally on Your Device (Primary)
- **Usage & shield telemetry:** App-open timestamps, short-form session durations, blocked scroll counts, inter-visit gaps, and optional manual urge check-ins are stored locally in an Android Room SQLite database.
- **Zero-GPS context signals:** Device context classification (`DeviceContextClassifier`) uses only zero-permission system signals — charging state (`BatteryManager`), screen interactivity (`PowerManager`), Do Not Disturb status, clock time, and foreground app-switch cadence. **Access never requests or collects GPS location.**
- **Preferences & model state:** Learned hourly baselines, on-device MLP weights, Time Vault balances, schedules, and update preferences remain local on your device.

## 2. Optional Cloud Sync (Google Sign-In & Firestore)
Cloud backup is **100% optional** and disabled unless you explicitly sign in with Google:
- When enabled, your streaks, schedules, app rules, Vault history, and sanitized neural telemetry events/model snapshots are synced strictly to your own owner-scoped Firestore path (`/users/{uid}/...`), enforced by strict security rules.
- We do **not** sell, rent, advertise against, or share your data with third parties.
- Access contains **no ad SDKs** and **no third-party analytics trackers**.

## 3. Permissions Used
- **Accessibility Service (`BIND_ACCESSIBILITY_SERVICE`):** Monitors only the apps you explicitly enable on the Shield screen to detect short-form video surfaces (Reels, Shorts, Spotlight) and display calm overlays. Access does not read messages, passwords, or payment content.
- **Usage Access (`PACKAGE_USAGE_STATS`):** Optional; improves daily scroll meter accuracy and 7-day history bootstrapping.
- **Notifications (`POST_NOTIFICATIONS`):** Delivers calm shield pause notices, pre-spike heads-up alerts, and payment-pause reminders.
- **Calendar (`READ_CALENDAR` / `WRITE_CALENDAR`):** Optional; enables two-way sync for `#AccessScroll` and `#AccessStrict` schedules.
- **Internet (`INTERNET`):** Used only for optional Google Cloud Sync and checking public GitHub Releases (`G-Sury-A/Access`) for app updates.

## 4. Data Deletion
- Clearing Access's app storage or uninstalling removes all local Room and DataStore data immediately.
- If you enabled optional cloud sync, you can sign out anytime in **Settings → Google Cloud Sync** or request deletion of your cloud records via an issue below.

## 5. Contact
For privacy questions or bug reports, open an issue at:  
https://github.com/G-Sury-A/Access/issues
