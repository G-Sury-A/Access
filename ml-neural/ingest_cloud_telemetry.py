"""
Ingests real exported Firestore `users/{uid}/neuralEvents` documents (JSON array or NDJSON)
into the exact `mock_feature_dataset.json` + `mock_hourly_ground_truth.json` format used by
`train_urge_mlp.py` and `Access_Urge_Neural_Colab.ipynb`.

Also creates pre-session masked counterparts (`sessionDurationSeconds=0`, `urgeIntensity=3`,
`trigger=AUTO_SIGNAL`, `strictModeActive=False`) so retrained models remain sharp at live
shield interception time without post-session leakage.
"""

from __future__ import annotations

import argparse
import json
import os
import time
from datetime import datetime, timedelta, timezone
from typing import List

from generate_mock_dataset import build_feature_dataset
from pattern_hourly_mirror import FEATURE_NAMES, PatternHourlyEngineMirror


def infer_tz_offset_minutes(events: List[dict]) -> int:
    """Finds the timezone offset (in minutes) matching stored hourOfDay vs UTC timestampMs."""
    if not events:
        return 0
    best_offset = 0
    best_mismatches = len(events) + 1
    # Check standard 30-minute offsets from UTC-12:00 to UTC+14:00 (prefers smallest |offset| on ties)
    for offset in sorted(range(-720, 841, 30), key=lambda m: (abs(m), m)):
        tz = timezone(timedelta(minutes=offset))
        mismatches = sum(
            1
            for e in events
            if datetime.fromtimestamp(e["timestampMs"] / 1000.0, tz=tz).hour != int(e["hourOfDay"])
        )
        if mismatches < best_mismatches:
            best_mismatches = mismatches
            best_offset = offset
            if mismatches == 0:
                break
    return best_offset


def load_cloud_events(input_path: str) -> List[dict]:
    with open(input_path, encoding="utf-8") as f:
        raw = f.read().strip()
    if not raw:
        return []
    if raw.startswith("["):
        docs = json.loads(raw)
    elif raw.startswith("{"):
        parsed = json.loads(raw)
        docs = parsed.get("events", parsed.get("documents", [parsed]))
    else:
        docs = [json.loads(line) for line in raw.splitlines() if line.strip()]

    normalized = []
    for idx, d in enumerate(docs):
        if "fields" in d and isinstance(d["fields"], dict):
            # Support Firestore REST/export document wrapper if present
            flat = {}
            for k, v in d["fields"].items():
                if "integerValue" in v:
                    flat[k] = int(v["integerValue"])
                elif "doubleValue" in v:
                    flat[k] = float(v["doubleValue"])
                elif "booleanValue" in v:
                    flat[k] = bool(v["booleanValue"])
                elif "stringValue" in v:
                    flat[k] = v["stringValue"]
            d = flat

        normalized.append(
            {
                "id": str(d.get("id") or f"cloud_{idx:05d}"),
                "timestampMs": int(d["timestampMs"]),
                "hourOfDay": int(d["hourOfDay"]),
                "dayOfWeek": int(d["dayOfWeek"]),
                "targetPackage": str(d.get("targetPackage", "")),
                "targetDisplayName": str(d.get("targetDisplayName", "Access Signal")),
                "trigger": str(d.get("trigger", "AUTO_SIGNAL")),
                "sessionDurationSeconds": int(d.get("sessionDurationSeconds", 0)),
                "gapMinutes": float(d.get("gapMinutes", 60.0)),
                "burst60m": int(d.get("burst60m", 0)),
                "urgeIntensity": int(d.get("urgeIntensity", 3)),
                "outcome": str(d.get("outcome", "SCROLLED")),
                "strictModeActive": bool(d.get("strictModeActive", False)),
                "source": str(d.get("source", "AUTO_BACKGROUND")),
                "contextState": str(d.get("contextState", "MIDDAY_BREAK")),
                "isCharging": bool(d.get("isCharging", False)),
                "appSwitchCount5m": int(d.get("appSwitchCount5m", 0)),
            }
        )
    normalized.sort(key=lambda e: e["timestampMs"])
    return normalized


def main() -> None:
    parser = argparse.ArgumentParser(description="Convert exported Firestore neuralEvents into training dataset.")
    parser.add_argument("--input", required=True, help="Path to exported Firestore neuralEvents JSON or NDJSON")
    parser.add_argument("--tz-offset-minutes", type=int, default=None, help="Explicit device UTC offset in minutes (default: auto-detect from hourOfDay)")
    args = parser.parse_args()

    events = load_cloud_events(args.input)
    if not events:
        raise SystemExit("No neuralEvents found in input file.")

    tz_offset_minutes = (
        args.tz_offset_minutes
        if args.tz_offset_minutes is not None
        else infer_tz_offset_minutes(events)
    )
    eval_now_ms = max(e["timestampMs"] for e in events) + 60_000
    engine = PatternHourlyEngineMirror(tz_offset_minutes=tz_offset_minutes)
    ingest_results = engine.rebuild_from_chronological_events(events, eval_now_ms)
    curve = engine.get_24h_curve(eval_now_ms)
    samples = build_feature_dataset(events, engine, eval_now_ms)

    base_dir = os.path.dirname(os.path.abspath(__file__))
    data_dir = os.path.join(base_dir, "data")
    os.makedirs(data_dir, exist_ok=True)

    with open(os.path.join(data_dir, "mock_urge_telemetry.json"), "w", encoding="utf-8") as f:
        json.dump({"evalNowMs": eval_now_ms, "tzOffsetMinutes": tz_offset_minutes, "events": events}, f, indent=2)

    gt = {
        "evalNowMs": eval_now_ms,
        "tzOffsetMinutes": tz_offset_minutes,
        "activeDaysObserved": len(engine.active_day_keys),
        "activePatternHours": [c["hour"] for c in curve if c["isPatternActive"]],
        "dedupCount": sum(1 for r in ingest_results if r["deduplicatedWithRecent"]),
        "utilityFilteredCount": sum(1 for r in ingest_results if r["filteredAsUtility"]),
        "curve24h": curve,
    }
    with open(os.path.join(data_dir, "mock_hourly_ground_truth.json"), "w", encoding="utf-8") as f:
        json.dump(gt, f, indent=2)

    with open(os.path.join(data_dir, "mock_feature_dataset.json"), "w", encoding="utf-8") as f:
        json.dump({"featureNames": FEATURE_NAMES, "tzOffsetMinutes": tz_offset_minutes, "samples": samples}, f)

    sign = "+" if tz_offset_minutes >= 0 else "-"
    ah, am = divmod(abs(tz_offset_minutes), 60)
    print(
        f"Ingested {len(events)} cloud events ({gt['activeDaysObserved']} days, tz=UTC{sign}{ah:02d}:{am:02d}) -> "
        f"{len(samples)} training samples ready for train_urge_mlp.py"
    )


if __name__ == "__main__":
    main()
