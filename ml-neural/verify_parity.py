"""Verifies asset/test parity for pretrained weights and mock dataset."""

import json
import math
import os
from pattern_hourly_mirror import (
    PatternHourlyEngineMirror,
    UrgeNeuralNetworkMirror,
    encode_features,
    infer_context_state,
)


def main() -> None:
    base_dir = os.path.dirname(os.path.abspath(__file__))
    repo_dir = os.path.dirname(base_dir)

    asset_path = os.path.join(repo_dir, "app", "src", "main", "assets", "urge_neural_pretrained.json")
    test_weights_path = os.path.join(repo_dir, "app", "src", "test", "resources", "urge_neural_pretrained.json")
    test_telemetry_path = os.path.join(repo_dir, "app", "src", "test", "resources", "mock_urge_telemetry.json")
    test_gt_path = os.path.join(repo_dir, "app", "src", "test", "resources", "mock_hourly_ground_truth.json")

    with open(asset_path, encoding="utf-8") as f:
        asset_raw = f.read()
    with open(test_weights_path, encoding="utf-8") as f:
        test_raw = f.read()
    assert asset_raw == test_raw, "Asset and test resource weights must match byte-for-byte"

    weights = json.loads(asset_raw)
    assert len(weights["wIH"]) == 24 and all(len(r) == 16 for r in weights["wIH"])
    assert len(weights["bH1"]) == 16
    assert len(weights["wH1H2"]) == 16 and all(len(r) == 8 for r in weights["wH1H2"])
    assert len(weights["bH2"]) == 8
    assert len(weights["wHO"]) == 8 and all(len(r) == 1 for r in weights["wHO"])
    assert len(weights["bO"]) == 1

    net = UrgeNeuralNetworkMirror()
    net.adam_step = weights["adamStep"]
    net.wIH = weights["wIH"]
    net.bH1 = weights["bH1"]
    net.wH1H2 = weights["wH1H2"]
    net.bH2 = weights["bH2"]
    net.wHO = weights["wHO"]
    net.bO = weights["bO"]

    with open(test_telemetry_path, encoding="utf-8") as f:
        tele = json.load(f)
    with open(test_gt_path, encoding="utf-8") as f:
        gt = json.load(f)

    engine = PatternHourlyEngineMirror()
    ingest = engine.rebuild_from_chronological_events(tele["events"], tele["evalNowMs"])
    curve = engine.get_24h_curve(tele["evalNowMs"])
    assert curve == gt["curve24h"], "PatternHourlyEngine 24h curve mismatch with ground truth"

    # Evaluate pretrained MLP directly on the 435-event mock telemetry stream
    seven_days_ms = 7 * 24 * 3600 * 1000
    win = []
    tp = fp = tn = fn = 0
    thresh = weights["optimalThreshold"]
    for ev, res in zip(sorted(tele["events"], key=lambda e: e["timestampMs"]), ingest):
        ts = ev["timestampMs"]
        win = [(t, p) for (t, p) in win if (ts - t) <= seven_days_ms]
        rolling = sum(1 for _, p in win if p) / len(win) if win else 0.5
        is_pos = (ev["outcome"] in ("SCROLLED", "BLOCKED")) and not res["filteredAsUtility"]
        win.append((ts, is_pos))
        prob = net.forward(encode_features(ev, rolling))
        pred = prob >= thresh
        if pred and is_pos:
            tp += 1
        elif pred and not is_pos:
            fp += 1
        elif not pred and not is_pos:
            tn += 1
        else:
            fn += 1

    acc = (tp + tn) / len(tele["events"])
    prec = tp / (tp + fp) if (tp + fp) else 0.0
    rec = tp / (tp + fn) if (tp + fn) else 0.0
    f05 = (1.25 * prec * rec) / (0.25 * prec + rec) if (0.25 * prec + rec) else 0.0
    print(f"Mock Telemetry 435-event Eval @ threshold={thresh}: acc={acc:.4f}, prec={prec:.4f}, rec={rec:.4f}, f05={f05:.4f} (tp={tp}, fp={fp}, tn={tn}, fn={fn})")
    assert acc >= 0.85 and f05 >= 0.85

    # Verify representative 24h curve parity
    mlp_vals = []
    gt_vals = [c["baselinePercent"] for c in curve]
    for c in curve:
        h = c["hour"]
        act = c["isPatternActive"]
        ctx = c["dominantContext"] or infer_context_state(h, 4, h == 23, 4 if act else 0, 15.0 if act else 240.0)
        ev = {
            "hourOfDay": h, "dayOfWeek": 4, "gapMinutes": 15.0 if act else 240.0,
            "burst60m": 3 if act else 0, "sessionDurationSeconds": 0,
            "contextState": ctx, "isCharging": h == 23, "appSwitchCount5m": 4 if act else 0,
            "trigger": "AUTO_SIGNAL",
            "strictModeActive": False, "urgeIntensity": 3,
            "targetPackage": "com.instagram.android" if act else "",
        }
        mlp_vals.append(net.forward(encode_features(ev, 0.65 if act else 0.20)) * 100.0)

    assert min(mlp_vals[h] for h in [7, 13, 21, 23]) > max(mlp_vals[h] for h in range(24) if h not in [7, 13, 21, 23]) + 30.0
    assert mlp_vals[23] > mlp_vals[21] > mlp_vals[13] > mlp_vals[7]
    print("All parity & asset integrity checks PASSED.")


if __name__ == "__main__":
    main()
