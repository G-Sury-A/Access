"""
Generates a realistic 21-day mock behavioral dataset for Access (`UrgeTelemetryEvent`)
plus exact `PatternHourlyEngine` ground truth and encoded 24-feature training samples.

Outputs:
  - ml-neural/data/mock_urge_telemetry.json       (raw UrgeTelemetryEvent list, also mirrored for Kotlin tests)
  - ml-neural/data/mock_hourly_ground_truth.json  (24h PatternHourlyEngine slot baselines & curve)
  - ml-neural/data/mock_feature_dataset.json      (24-dim FeatureEncoder vectors + targets + weights)
  - ml-neural/data/mock_feature_dataset.csv       (CSV export for Colab/Kaggle inspection)
"""

from __future__ import annotations

import csv
import json
import math
import os
import random
from datetime import datetime, timedelta, timezone
from typing import Dict, List, Tuple

from pattern_hourly_mirror import (
    FEATURE_NAMES,
    PatternHourlyEngineMirror,
    encode_features,
    infer_context_state,
    python_weekday_to_java_cal,
)


SHORT_FORM_APPS = [
    ("com.instagram.android", "Instagram Reels"),
    ("com.google.android.youtube", "YouTube Shorts"),
    ("com.zhiliaoapp.musically", "TikTok"),
]

FEED_APPS = [
    ("com.reddit.frontpage", "Reddit"),
    ("com.twitter.android", "X"),
]

UTILITY_APPS = [
    ("com.android.settings", "Settings"),
    ("com.whatsapp", "WhatsApp"),
]


def build_21_day_telemetry(seed: int = 20261207) -> Tuple[List[dict], int]:
    rng = random.Random(seed)
    start_dt = datetime(2026, 11, 16, 0, 0, tzinfo=timezone.utc)
    events: List[dict] = []
    last_urge_ts_ms: int | None = None
    event_counter = 0

    for day_idx in range(21):
        day_dt = start_dt + timedelta(days=day_idx)
        dow = python_weekday_to_java_cal(day_dt)
        is_weekend = dow in (1, 7)

        for hour in range(24):
            # Determine expected urge episodes for this hour based on realistic habit profile
            urge_count = 0
            calm_count = 0
            include_utility = False
            include_dedup_journal = False

            if hour == 7:
                # Morning wakeup habit (most days, slightly lower on weekends)
                urge_count = rng.choice([2, 2, 3]) if not is_weekend else rng.choice([1, 2])
            elif hour == 13:
                # Post-lunch rebound / midday break
                urge_count = rng.choice([3, 3, 4])
            elif hour == 21:
                # Evening wind-down peak
                urge_count = rng.choice([3, 4, 4])
                if day_idx % 4 == 0:
                    include_dedup_journal = True
            elif hour == 23:
                # Strongest peak: late-night charging scroll binge
                urge_count = rng.choice([4, 5, 5]) if not is_weekend else rng.choice([5, 5, 6])
                if day_idx % 3 == 0:
                    include_dedup_journal = True
            elif hour == 15 and day_idx == 10:
                # One-off afternoon anomaly (must stay quarantined by PatternHourlyEngine!)
                urge_count = 2
            elif hour in (9, 10, 11, 14, 16):
                # Focus hours: clean calm windows + occasional resisted attempt
                calm_count = 1
                if hour == 10 and day_idx % 2 == 0:
                    include_utility = True
            elif hour in (17, 19):
                # Occasional resisted urge
                if day_idx % 2 == 1:
                    calm_count = 1

            # Generate urge events inside this hour
            burst_in_hour = 0
            for k in range(urge_count):
                minute = min(57, 4 + k * 9 + rng.randint(0, 3))
                ts_ms = int((day_dt + timedelta(hours=hour, minutes=minute)).timestamp() * 1000)
                gap_min = (ts_ms - last_urge_ts_ms) / 60_000.0 if last_urge_ts_ms is not None else 180.0
                gap_min = max(1.0, min(1440.0, gap_min))

                is_charging = hour == 23 or (hour == 7 and rng.random() < 0.6)
                switches_5m = rng.randint(4, 7) if hour in (13, 23) and rng.random() < 0.65 else rng.randint(1, 3)
                ctx = infer_context_state(hour, dow, is_charging, switches_5m, gap_min)

                pkg, disp = rng.choice(SHORT_FORM_APPS if hour in (7, 21, 23) or rng.random() < 0.75 else FEED_APPS)
                outcome = "BLOCKED" if (hour in (21, 23) and rng.random() < 0.6) or rng.random() < 0.45 else "SCROLLED"
                dur_sec = rng.randint(25, 110) if outcome == "BLOCKED" else rng.randint(180, 1500)
                intensity = 5 if hour == 23 else (4 if hour in (13, 21) else 3)
                trig = rng.choice(["BOREDOM", "HABIT_LOOP", "FATIGUE"]) if hour in (21, 23) else "AUTO_SIGNAL"
                source = "MANUAL_JOURNAL" if (trig != "AUTO_SIGNAL" and rng.random() < 0.25) else "AUTO_BACKGROUND"

                event_counter += 1
                ev = {
                    "id": f"mock_{event_counter:04d}",
                    "timestampMs": ts_ms,
                    "hourOfDay": hour,
                    "dayOfWeek": dow,
                    "targetPackage": pkg,
                    "targetDisplayName": disp,
                    "placeTag": "BED" if hour in (7, 23) else ("WORK" if 9 <= hour <= 17 else "HOME"),
                    "coarseAreaLabel": "",
                    "trigger": trig,
                    "sessionDurationSeconds": dur_sec,
                    "gapMinutes": round(gap_min, 2),
                    "burst60m": burst_in_hour,
                    "urgeIntensity": intensity,
                    "outcome": outcome,
                    "strictModeActive": hour == 23,
                    "source": source,
                    "note": "",
                    "contextState": ctx,
                    "isCharging": is_charging,
                    "appSwitchCount5m": switches_5m,
                }
                events.append(ev)
                last_urge_ts_ms = ts_ms
                burst_in_hour += 1

                # Add a 5-min cross-source manual journal duplicate right after first shield block
                if include_dedup_journal and k == 0 and source == "AUTO_BACKGROUND":
                    dup_ts = ts_ms + 120_000  # +2 minutes
                    event_counter += 1
                    events.append(
                        {
                            "id": f"mock_{event_counter:04d}_dedup",
                            "timestampMs": dup_ts,
                            "hourOfDay": hour,
                            "dayOfWeek": dow,
                            "targetPackage": pkg,
                            "targetDisplayName": disp,
                            "placeTag": "HOME",
                            "coarseAreaLabel": "",
                            "trigger": "HABIT_LOOP",
                            "sessionDurationSeconds": 60,
                            "gapMinutes": 2.0,
                            "burst60m": burst_in_hour,
                            "urgeIntensity": intensity,
                            "outcome": "SCROLLED",
                            "strictModeActive": hour == 23,
                            "source": "MANUAL_JOURNAL",
                            "note": "",
                            "contextState": ctx,
                            "isCharging": is_charging,
                            "appSwitchCount5m": switches_5m,
                        }
                    )

            # Utility open in daytime focus hour (filtered by PatternHourlyEngine)
            if include_utility:
                ts_ms = int((day_dt + timedelta(hours=hour, minutes=22)).timestamp() * 1000)
                pkg, disp = rng.choice(UTILITY_APPS)
                event_counter += 1
                events.append(
                    {
                        "id": f"mock_{event_counter:04d}_util",
                        "timestampMs": ts_ms,
                        "hourOfDay": hour,
                        "dayOfWeek": dow,
                        "targetPackage": pkg,
                        "targetDisplayName": disp,
                        "placeTag": "WORK",
                        "coarseAreaLabel": "",
                        "trigger": "AUTO_SIGNAL",
                        "sessionDurationSeconds": 35,
                        "gapMinutes": 160.0,
                        "burst60m": 0,
                        "urgeIntensity": 1,
                        "outcome": "SCROLLED",
                        "strictModeActive": False,
                        "source": "AUTO_BACKGROUND",
                        "note": "",
                        "contextState": "WORK_FOCUS",
                        "isCharging": False,
                        "appSwitchCount5m": 1,
                    }
                )

            # Calm focus / resisted events
            for c in range(calm_count):
                minute = 40 + c * 10
                ts_ms = int((day_dt + timedelta(hours=hour, minutes=minute)).timestamp() * 1000)
                gap_min = (ts_ms - last_urge_ts_ms) / 60_000.0 if last_urge_ts_ms is not None else 240.0
                gap_min = max(15.0, min(1440.0, gap_min))
                is_calm = hour in (9, 10, 11, 14, 16)
                ctx = infer_context_state(hour, dow, False, 0 if is_calm else 2, gap_min, is_dnd_active=is_calm)
                event_counter += 1
                events.append(
                    {
                        "id": f"mock_{event_counter:04d}_calm",
                        "timestampMs": ts_ms,
                        "hourOfDay": hour,
                        "dayOfWeek": dow,
                        "targetPackage": "" if is_calm else "com.instagram.android",
                        "targetDisplayName": "Clean Focus Hour" if is_calm else "Instagram Reels",
                        "placeTag": "WORK" if 9 <= hour <= 17 else "HOME",
                        "coarseAreaLabel": "",
                        "trigger": "AUTO_SIGNAL",
                        "sessionDurationSeconds": 3600 if is_calm else 12,
                        "gapMinutes": round(gap_min, 2),
                        "burst60m": 0,
                        "urgeIntensity": 1,
                        "outcome": "CALM_CHECKIN" if is_calm else "RESISTED",
                        "strictModeActive": False,
                        "source": "AUTO_BACKGROUND",
                        "note": "",
                        "contextState": ctx,
                        "isCharging": False,
                        "appSwitchCount5m": 0 if is_calm else 1,
                    }
                )

    events.sort(key=lambda e: e["timestampMs"])
    eval_now_ms = int((start_dt + timedelta(days=21, hours=0, minutes=10)).timestamp() * 1000)
    return events, eval_now_ms


def build_feature_dataset(events: List[dict], engine: PatternHourlyEngineMirror, eval_now_ms: int, seed: int = 99) -> List[dict]:
    """
    Combines:
      1) Causal feature vectors from the 21-day telemetry stream (with PatternHourlyEngine filtering respected)
      2) Pattern-aligned hourly context counterfactuals across all 24 hours so the MLP mirrors
         PatternHourlyEngine's 24h baseline shape while staying responsive to live context signals.
    """
    rng = random.Random(seed)
    curve = engine.get_24h_curve(eval_now_ms)
    samples: List[dict] = []

    # 1) Telemetry-derived samples with rolling 7d urge rate
    seven_days_ms = 7 * 24 * 3600 * 1000
    recent_window: List[Tuple[int, bool]] = []
    for ev in events:
        ts = ev["timestampMs"]
        recent_window = [(t, p) for (t, p) in recent_window if (ts - t) <= seven_days_ms]
        rolling_rate = (
            sum(1 for _, p in recent_window if p) / len(recent_window) if recent_window else 0.5
        )
        is_util = PatternHourlyEngineMirror.is_non_compulsive_utility_open(ev, {
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.facebook.katana",
            "com.snapchat.android",
            "com.twitter.android",
            "com.reddit.frontpage",
        })
        is_pos = (ev["outcome"] in ("SCROLLED", "BLOCKED")) and not is_util
        recent_window.append((ts, is_pos))

        if is_util:
            # Utility opens are non-compulsive -> target 0 with moderate weight
            label = 0.0
            soft_target = 0.06
            weight = 1.0
            ev_for_enc = ev
        else:
            slot_pct = curve[ev["hourOfDay"]]["baselinePercent"] / 100.0
            label = 1.0 if is_pos else 0.0
            soft_target = min(0.95, max(0.06, 0.70 * label + 0.30 * slot_pct))
            weight = 1.25 if ev["source"] == "MANUAL_JOURNAL" else 1.0
            ev_for_enc = ev

        day_key, local_hour, _ = engine._resolve_local_slot(ts)
        samples.append(
            {
                "features": encode_features(ev_for_enc, rolling_7d_urge_rate=rolling_rate),
                "label": label,
                "softTarget": round(soft_target, 5),
                "weight": weight,
                "hour": local_hour,
                "splitGroup": "telemetry",
                "timestampMs": ts,
                "eventId": ev["id"],
                "dayKey": day_key,
            }
        )

        # Also emit a pre-session masked version (sessionDuration=0, intensity=3, AUTO_SIGNAL, strict=False)
        # matching NeuralRepository.buildLiveFeaturesLocked() at real-time interception time!
        if not is_util:
            ev_live = dict(ev)
            ev_live["sessionDurationSeconds"] = 0
            ev_live["urgeIntensity"] = 3
            ev_live["trigger"] = "AUTO_SIGNAL"
            ev_live["strictModeActive"] = False
            samples.append(
                {
                    "features": encode_features(ev_live, rolling_7d_urge_rate=rolling_rate),
                    "label": label,
                    "softTarget": round(soft_target, 5),
                    "weight": 1.15,
                    "hour": local_hour,
                    "splitGroup": "telemetry_presession",
                    "timestampMs": ts,
                    "eventId": ev["id"],
                    "dayKey": day_key,
                }
            )

    # 2) Pattern-aligned 24-hour counterfactual grid (mirrors PatternHourlyEngine across all hours)
    # Uses realistic pre-session live feature distributions so the MLP never relies on post-session leakage.
    for hour in range(24):
        slot_info = curve[hour]
        is_active_hour = slot_info["isPatternActive"]
        base_prob = slot_info["baselinePercent"] / 100.0

        for rep in range(24):
            dow = rng.randint(1, 7)
            use_presession_mask = (rep % 3 != 0)
            if is_active_hour:
                # Active pattern hours: pre-session opens & urge episodes vs calm/non-urge checks
                is_pos = rep < 18
                is_charging = (hour == 23) or (hour == 7 and rep % 2 == 0)
                if is_pos:
                    switches = rng.randint(1, 7) if hour != 23 else rng.randint(0, 7)
                    gap = rng.uniform(3.0, 210.0) if hour in (7, 23) else rng.uniform(3.0, 35.0)
                    burst = rng.randint(0, 4) if hour in (7, 23) else rng.randint(1, 5)
                    pkg = rng.choice(["com.instagram.android", "com.google.android.youtube", "com.zhiliaoapp.musically", "com.reddit.frontpage"])
                    ctx = slot_info["dominantContext"] or infer_context_state(hour, dow, is_charging, switches, gap)
                    surge_boost = 0.16 if (switches >= 4 or gap <= 15.0 or hour == 23) else 0.08
                    soft_t = min(0.92, max(0.58, base_prob + surge_boost))
                else:
                    switches = rng.randint(0, 1)
                    gap = rng.uniform(120.0, 420.0)
                    burst = 0
                    pkg = "" if rep % 2 == 0 else "com.instagram.android"
                    ctx = "WORK_FOCUS" if 9 <= hour <= 17 else infer_context_state(hour, dow, False, switches, gap)
                    soft_t = max(0.08, base_prob * 0.22)
                label = 1.0 if is_pos else 0.0
            else:
                # Quiet hours: mostly low-risk baseline (6%), even when opening Instagram briefly in focus hours,
                # plus genuine surge contexts (rapid app-hopping >=4 or short rebound <=15m + high burst).
                is_surge_ctx = rep >= 20
                is_charging = (hour >= 22 or hour <= 4) and (rep % 2 == 0)
                if is_surge_ctx:
                    switches = rng.randint(4, 8)
                    gap = rng.uniform(2.0, 14.0)
                    burst = rng.randint(2, 5)
                    pkg = "com.instagram.android"
                    ctx = infer_context_state(hour, dow, is_charging, switches, gap, is_dnd_active=False)
                    label = 1.0
                    soft_t = 0.72
                else:
                    switches = rng.randint(0, 2)
                    gap = rng.uniform(60.0, 480.0)
                    burst = 0
                    # Include harmless brief Instagram/YouTube opens during quiet hours as hard negatives!
                    pkg = "com.instagram.android" if rep % 3 == 0 else ""
                    ctx = infer_context_state(hour, dow, False, switches, gap, is_dnd_active=(9 <= hour <= 17))
                    label = 0.0
                    soft_t = 0.06

            dur = 0 if use_presession_mask else (rng.randint(120, 1200) if label >= 0.5 else rng.choice([0, 20, 3600]))
            intensity = 3 if use_presession_mask else (rng.randint(3, 5) if label >= 0.5 else 1)
            trig = "AUTO_SIGNAL" if use_presession_mask else (rng.choice(["BOREDOM", "HABIT_LOOP"]) if label >= 0.5 else "AUTO_SIGNAL")
            strict = False if use_presession_mask else (hour >= 23 and label >= 0.5)

            ev_synth = {
                "hourOfDay": hour,
                "dayOfWeek": dow,
                "gapMinutes": gap,
                "burst60m": burst,
                "sessionDurationSeconds": dur,
                "contextState": ctx,
                "isCharging": is_charging,
                "appSwitchCount5m": switches,
                "trigger": trig,
                "strictModeActive": strict,
                "urgeIntensity": intensity,
                "targetPackage": pkg,
            }
            samples.append(
                {
                    "features": encode_features(ev_synth, rolling_7d_urge_rate=0.62 if (is_active_hour and label >= 0.5) else (0.48 if label >= 0.5 else 0.25)),
                    "label": label,
                    "softTarget": round(soft_t, 5),
                    "weight": 1.2 if use_presession_mask else 0.9,
                    "hour": hour,
                    "splitGroup": "pattern_grid",
                }
            )

    return samples


def main() -> None:
    base_dir = os.path.dirname(os.path.abspath(__file__))
    data_dir = os.path.join(base_dir, "data")
    os.makedirs(data_dir, exist_ok=True)

    events, eval_now_ms = build_21_day_telemetry()
    engine = PatternHourlyEngineMirror()
    ingest_results = engine.rebuild_from_chronological_events(events, eval_now_ms)
    curve = engine.get_24h_curve(eval_now_ms)

    ground_truth = {
        "evalNowMs": eval_now_ms,
        "activeDaysObserved": len(engine.active_day_keys),
        "activePatternHours": [c["hour"] for c in curve if c["isPatternActive"]],
        "dedupCount": sum(1 for r in ingest_results if r["deduplicatedWithRecent"]),
        "utilityFilteredCount": sum(1 for r in ingest_results if r["filteredAsUtility"]),
        "curve24h": curve,
    }

    telemetry_path = os.path.join(data_dir, "mock_urge_telemetry.json")
    with open(telemetry_path, "w", encoding="utf-8") as f:
        json.dump({"evalNowMs": eval_now_ms, "events": events}, f, indent=2)

    gt_path = os.path.join(data_dir, "mock_hourly_ground_truth.json")
    with open(gt_path, "w", encoding="utf-8") as f:
        json.dump(ground_truth, f, indent=2)

    samples = build_feature_dataset(events, engine, eval_now_ms)
    dataset_path = os.path.join(data_dir, "mock_feature_dataset.json")
    with open(dataset_path, "w", encoding="utf-8") as f:
        json.dump({"featureNames": FEATURE_NAMES, "samples": samples}, f)

    csv_path = os.path.join(data_dir, "mock_feature_dataset.csv")
    with open(csv_path, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow([f"f{i}_{name}" for i, name in enumerate(FEATURE_NAMES)] + ["label", "softTarget", "weight", "hour", "splitGroup"])
        for s in samples:
            writer.writerow([round(x, 6) for x in s["features"]] + [s["label"], s["softTarget"], s["weight"], s["hour"], s["splitGroup"]])

    pos = sum(1 for s in samples if s["label"] >= 0.5)
    neg = len(samples) - pos
    print(f"Generated {len(events)} telemetry events across {ground_truth['activeDaysObserved']} days.")
    print(f"PatternHourlyEngine active peak hours: {ground_truth['activePatternHours']}")
    print(f"Dedup merged: {ground_truth['dedupCount']}, Utility filtered: {ground_truth['utilityFilteredCount']}")
    print(f"Encoded feature dataset: {len(samples)} samples (pos={pos}, neg={neg})")
    for h in [0, 7, 10, 13, 15, 21, 23]:
        c = curve[h]
        print(f"  Hour {h:02d}: active={c['isPatternActive']} base={c['baseCount']:.2f} baseline={c['baselinePercent']}% ctx={c['dominantContext']}")


if __name__ == "__main__":
    main()
