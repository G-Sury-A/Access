<p align="center">
  <img src="app/src/main/res/drawable/img_access_launcher_pro.png" alt="Access App Icon" width="112" />
</p>

<h1 align="center">Access</h1>

<p align="center">
  <strong>A scroll guard that works.</strong><br />
  Offline-first Android companion that shields Reels, Shorts, and infinite feeds — powered by a deterministic hourly pattern engine and an on-device multi-head neural model.
</p>

<p align="center">
  <a href="https://github.com/G-Sury-A/Access/releases/latest">
    <img src="https://img.shields.io/github/v/release/G-Sury-A/Access?style=flat-square&color=AC5F4F&label=Latest%20Release" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-758F7E?style=flat-square" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-2B1B16?style=flat-square" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Neural%20Engine-V3%20Multi--Head-A199AD?style=flat-square" alt="Neural Engine V3" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-6B5B53?style=flat-square" alt="MIT License" />
  </a>
</p>

---

## Features

- **Precision Short-Form Shield:** Uses Android's Accessibility Service to pause **only** short-form video surfaces (Instagram Reels, YouTube Shorts, TikTok, Facebook Reels, Snapchat Spotlight) and selected feeds — while keeping DMs, normal videos, search, and profiles open.
- **Time Vault & 2× Impulse Borrow:** Unused allowance banks into your Time Vault. Want to scroll outside your window? Borrow from the Vault at **2× interest** so every impulse carries real intention.
- **Strict Lock-In Mode:** Lock in focus blocks or full-day Strict periods with two-way Google Calendar sync (`#AccessScroll` / `#AccessStrict`).
- **Neural Engine V3 (`MULTI_HEAD_V3_COLAB`):**
  - **24-Bucket Pattern Hourly Engine (`PATTERN_HOURLY_V2`):** Learns each clock hour independently with zero mid-hour mutation, zero cross-hour bleed, 14-day surge quarantine, and 3-day promotion hysteresis.
  - **Urge Risk Head (`24 → 16 → 8 → 1`):** Predicts live pre-session urge risk offline using zero-GPS signals (`BatteryManager`, `PowerManager`, DND state, app-switch tempo, cadence, circadian rhythm, and optional mood check-ins).
  - **Earned Break Head (`8 → 6 → 1`):** Recognizes when you sustained deep focus (≥ 45m, zero active bursts, calm switching, not late-night bed charging) and **allows a mindful break during a high-urge window** — without counting it as an urge — paired with a calm sage pop-up.
  - **Proactive Pre-Spike Alerts:** Sends a rate-limited heads-up notification **15–35 minutes before** an upcoming predicted urge spike hour, adjusted for your day-of-week rhythm.
  - **Day-Aware Insights:** Surfaces peak vs. calm days, weekend vs. weekday pressure, earned breaks unlocked, rebound-loop %, and next predicted spike window.
- **Glanceable Home-Screen Widgets:** Resizable Master Hub, Focus Ring, Neural Pulse, and Time Vault widgets.
- **Automatic Update Checker:** Checks GitHub Releases once every 6 hours (and manually in **Settings → App Updates**), prompting users when a newer version is available with **Update Now**, **Later**, and **Skip Version**.
- **Privacy-First & Offline-First:** Local Room SQLite is always primary. Google Sign-In & Firestore cloud backup are completely optional.

---

## Neural Engine V3 Benchmarks

Trained via Google Colab MCP (PyTorch `2.14.1`, AdamW, CosineAnnealingLR, label smoothing, and Stochastic Weight Averaging) on **160,000 samples** across diverse day-aware chronotypes grounded in anonymized empirical priors, strictly evaluated on **unseen out-of-distribution schedules**:

| Metric | Value |
| :--- | :--- |
| **Urge Head — Unseen OOD (`n = 12,000`)** | `AUC = 0.9150` · `Precision = 95.85%` · `F0.5 = 0.8756` |
| **Calibration (ECE / Soft Brier)** | `ECE = 0.0251` · `Soft Brier = 0.00380` |
| **Hard-Negative Brief Opens (`n = 2,593`)** | **`0.000%` false-positive rate** (`9.48%` mean risk) |
| **Earned-Break Head (`n = 8,000`)** | `AUC = 0.9702` · `Accuracy = 92.13%` · `Precision = 91.42%` |
| **Behavioral Monotonicity Invariants** | **`10 / 10 PASS`** |
| **Model Footprint** | `~7 KB` JSON (`app/src/main/assets/urge_neural_pretrained.json`) |

> **Note:** Access's neural engine is a compact, deterministic tabular model — not a generative LLM or chatbot. All notifications, Earned Break messages, and insights run 100% locally on-device with zero cloud inference costs.

---

## Download & Install

1. Grab the latest APK from **[Releases](https://github.com/G-Sury-A/Access/releases/latest)**.
2. Open the `.apk` on your Android 7.0+ device to install.
3. Inside Access, open **Settings** to enable:
   - **Scroll Shield Service** (Accessibility)
   - **Usage Access** (for accurate daily scroll telemetry)
   - **Notifications** (for calm shield and pre-spike alerts)
   - *(Optional)* **Calendar Sync** and **Google Cloud Backup**

Future releases will trigger an in-app **Update Available** prompt automatically on launch.

---

## Build from Source

```bash
git clone https://github.com/G-Sury-A/Access.git
cd Access

# Ensure Android SDK (API 36.1) is installed and ANDROID_HOME / local.properties is set
./gradlew testDebugUnitTest --tests "com.example.update.*" --tests "com.example.neural.*" --tests "com.example.domain.*" --tests "com.example.ExampleUnitTest"
./gradlew assembleDebug
```

*(Firebase `app/google-services.json` is intentionally gitignored. The app builds and runs fully offline without it; add your own `app/google-services.json` to enable optional Google Sign-In & Firestore sync.)*

### Retraining the Neural Model (`ml-neural/`)

```bash
# Convert exported Firestore neuralEvents into a leak-free dataset (auto-detects device timezone)
python3 ml-neural/ingest_cloud_telemetry.py --input ml-neural/data/cloud_events.json

# Train generalizable multi-persona pretrained weights
python3 ml-neural/train_general_model.py

# Run pre-session & fine-tuning stability audit
python3 ml-neural/stress_test.py
```

---

## Repository Structure

```text
Access/
├── app/
│   └── src/main/java/com/example/
│       ├── data/          # Room DB, DataStore prefs, optional Firebase Cloud sync
│       ├── domain/        # AccessRepository & NeuralRepository
│       ├── neural/        # PatternHourlyEngine, UrgeNeuralEngine, EarnedBreakAndSpikeAdvisor, DeviceContextClassifier
│       ├── service/       # ScrollShieldAccessibilityService, ShieldOverlayRenderer, Calendar/Usage helpers
│       ├── ui/            # Jetpack Compose screens (Today, Shield, Neural, Vault, Insights, Settings)
│       ├── update/        # GitHub Releases AppUpdateChecker
│       └── widget/        # Glance home-screen widgets
├── ml-neural/             # Python mirror, cloud ingest, multi-persona trainer, Colab notebook, metrics
├── firestore.rules        # Strict owner-scoped Firestore security rules (+ emulator tests)
├── .github/workflows/     # Automated tag-based APK build & GitHub Release pipeline
├── PRIVACY_POLICY.md
└── LICENSE
```

---

## Privacy & License

- Read our full **[Privacy Policy](PRIVACY_POLICY.md)** — zero background GPS, zero ad SDKs, zero third-party trackers.
- Released under the **[MIT License](LICENSE)**.

<p align="center">Built by <a href="https://github.com/G-Sury-A">Surya Dutt S (G-Sury-A)</a></p>
