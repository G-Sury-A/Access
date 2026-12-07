"""Stress-test & foolproofing audit of urge_neural_pretrained.json."""

import json
import os
from pattern_hourly_mirror import UrgeNeuralNetworkMirror, encode_features


def load_net():
    base_dir = os.path.dirname(os.path.abspath(__file__))
    with open(os.path.join(base_dir, "artifacts", "urge_neural_pretrained.json")) as f:
        w = json.load(f)
    net = UrgeNeuralNetworkMirror()
    net.adam_step = w["adamStep"]
    net.wIH = w["wIH"]
    net.bH1 = w["bH1"]
    net.wH1H2 = w["wH1H2"]
    net.bH2 = w["bH2"]
    net.wHO = w["wHO"]
    net.bO = w["bO"]
    return net, w["optimalThreshold"]


def main():
    net, thresh = load_net()
    print(f"Loaded pretrained network (optimalThreshold={thresh})")

    print("\n[1] Live Pre-Session Inference (sessionDuration=0, intensity=3, AUTO_SIGNAL, Instagram):")
    for h, ctx, charging, switches, gap, burst, rate, desc in [
        (10, "WORK_FOCUS", False, 0, 240.0, 0, 0.20, "10 AM Work Focus (quiet hour)"),
        (10, "WORK_FOCUS", False, 1, 180.0, 0, 0.35, "10 AM Work Focus + 1 switch (quiet hour)"),
        (15, "MIDDAY_BREAK", False, 2, 90.0, 0, 0.30, "3 PM Midday Break (quiet hour)"),
        (15, "RAPID_APP_HOPPING", False, 6, 10.0, 3, 0.50, "3 PM Quiet Hour + Rapid Hopping Surge"),
        (7, "MORNING_WAKEUP", True, 2, 420.0, 1, 0.55, "7 AM Morning Wakeup (peak hour)"),
        (13, "RAPID_APP_HOPPING", False, 5, 12.0, 3, 0.60, "1 PM Post-Lunch Hopping (peak hour)"),
        (21, "POST_SESSION_REBOUND", False, 2, 8.0, 3, 0.65, "9 PM Rebound (peak hour)"),
        (23, "LATE_NIGHT_CHARGING", True, 5, 6.0, 4, 0.70, "11 PM Late-Night Charging (peak hour)"),
        (23, "LATE_NIGHT_CHARGING", True, 0, 180.0, 0, 0.45, "11 PM Late-Night Charging, first open (burst=0)"),
    ]:
        ev = {
            "hourOfDay": h, "dayOfWeek": 4, "gapMinutes": gap, "burst60m": burst,
            "sessionDurationSeconds": 0, "contextState": ctx, "isCharging": charging,
            "appSwitchCount5m": switches, "trigger": "AUTO_SIGNAL",
            "strictModeActive": False, "urgeIntensity": 3, "targetPackage": "com.instagram.android",
        }
        p = net.forward(encode_features(ev, rate))
        print(f"  {desc:50s} -> {p*100:5.1f}% (alert@{thresh:.2f}? {p >= thresh})")

    print("\n[2] Gentle Online Fine-Tuning Stability Check (lr=0.0008, l2=0.0005, 4 epochs on 16 mixed samples):")
    calm_ev = {
        "hourOfDay": 14, "dayOfWeek": 3, "gapMinutes": 180.0, "burst60m": 0,
        "sessionDurationSeconds": 0, "contextState": "WORK_FOCUS", "isCharging": False,
        "appSwitchCount5m": 0, "trigger": "AUTO_SIGNAL", "strictModeActive": False,
        "urgeIntensity": 3, "targetPackage": "com.instagram.android",
    }
    peak_ev = {
        "hourOfDay": 23, "dayOfWeek": 4, "gapMinutes": 6.0, "burst60m": 4,
        "sessionDurationSeconds": 0, "contextState": "LATE_NIGHT_CHARGING", "isCharging": True,
        "appSwitchCount5m": 5, "trigger": "AUTO_SIGNAL", "strictModeActive": False,
        "urgeIntensity": 3, "targetPackage": "com.instagram.android",
    }
    before_peak = net.forward(encode_features(peak_ev, 0.70))
    before_calm = net.forward(encode_features(calm_ev, 0.25))
    batch = [(encode_features(calm_ev, 0.25), 0.0, 1.0)] * 8 + [(encode_features(peak_ev, 0.70), 1.0, 1.0)] * 8
    for _ in range(4):
        net.train_batch(batch, lr=0.0008, l2_lambda=0.0005)
    after_peak = net.forward(encode_features(peak_ev, 0.70))
    after_calm = net.forward(encode_features(calm_ev, 0.25))
    print(f"  11 PM peak: before={before_peak*100:.1f}% -> after={after_peak*100:.1f}%")
    print(f"  2 PM calm : before={before_calm*100:.1f}% -> after={after_calm*100:.1f}%")


if __name__ == "__main__":
    main()
