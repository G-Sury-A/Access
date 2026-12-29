"""
Trainer for Access UrgeNeuralNetwork (24 -> 16 -> 8 -> 1 MLP).

Automatically uses PyTorch (CUDA/MPS/CPU) when available (e.g. Google Colab / Kaggle T4 GPU),
and falls back to the exact pure-Python UrgeNeuralNetworkMirror when running with stdlib Python.

Trains the MLP to both:
  1. Classify urge risk accurately (precision-weighted F0.5 calibration in [0.50, 0.85])
  2. Mirror PatternHourlyEngine's 24-hour baseline curve & active/quiet hour separation
     (calibrated probability output via hybrid BCE + softTarget distillation).
"""

from __future__ import annotations

import argparse
import json
import math
import os
import random
from typing import Dict, List, Tuple

from pattern_hourly_mirror import (
    PatternHourlyEngineMirror,
    UrgeNeuralNetworkMirror,
    encode_features,
    infer_context_state,
)

try:
    import torch
    import torch.nn as nn
    HAS_TORCH = True
except ImportError:
    HAS_TORCH = False


def stratified_split(
    samples: List[dict],
    seed: int = 42,
    train_frac: float = 0.70,
    val_frac: float = 0.15,
) -> Tuple[List[dict], List[dict], List[dict]]:
    rng = random.Random(seed)
    pos = [s for s in samples if s["label"] >= 0.5]
    neg = [s for s in samples if s["label"] < 0.5]
    rng.shuffle(pos)
    rng.shuffle(neg)

    def split_bucket(bucket: List[dict]) -> Tuple[List[dict], List[dict], List[dict]]:
        n = len(bucket)
        n_tr = int(n * train_frac)
        n_va = int(n * val_frac)
        return bucket[:n_tr], bucket[n_tr:n_tr + n_va], bucket[n_tr + n_va:]

    p_tr, p_va, p_te = split_bucket(pos)
    n_tr, n_va, n_te = split_bucket(neg)
    train_s = p_tr + n_tr
    val_s = p_va + n_va
    test_s = p_te + n_te
    rng.shuffle(train_s)
    rng.shuffle(val_s)
    rng.shuffle(test_s)
    return train_s, val_s, test_s


def evaluate_predictions(preds: List[Tuple[float, float]], threshold: float) -> Dict[str, float]:
    tp = fp = tn = fn = 0
    brier = 0.0
    bce = 0.0
    for p, y in preds:
        actual = y >= 0.5
        pred = p >= threshold
        if pred and actual:
            tp += 1
        elif pred and not actual:
            fp += 1
        elif not pred and not actual:
            tn += 1
        else:
            fn += 1
        brier += (p - y) ** 2
        pc = max(1e-6, min(1.0 - 1e-6, p))
        bce += -(y * math.log(pc) + (1.0 - y) * math.log(1.0 - pc))

    n = max(1, len(preds))
    acc = (tp + tn) / n
    prec = tp / (tp + fp) if (tp + fp) > 0 else 0.0
    rec = tp / (tp + fn) if (tp + fn) > 0 else 0.0
    beta_sq = 0.25
    denom = beta_sq * prec + rec
    f05 = ((1.0 + beta_sq) * prec * rec) / denom if denom > 0 else 0.0
    return {
        "threshold": round(threshold, 4),
        "accuracy": round(acc, 4),
        "precision": round(prec, 4),
        "recall": round(rec, 4),
        "f05": round(f05, 4),
        "brier": round(brier / n, 5),
        "bce": round(bce / n, 5),
        "tp": tp,
        "fp": fp,
        "tn": tn,
        "fn": fn,
    }


def calibrate_threshold(preds: List[Tuple[float, float]]) -> Dict[str, float]:
    best = evaluate_predictions(preds, 0.65)
    best_score = -1.0
    for step in range(13):
        cand = min(0.78, max(0.54, 0.54 + step * 0.02))
        m = evaluate_predictions(preds, cand)
        score = (m["f05"] + 0.15 * m["accuracy"]) if m["f05"] > 0 else (0.15 * m["accuracy"] - abs(cand - 0.65) * 0.05)
        if score > best_score:
            best_score = score
            best = m
    return best


def chronological_split(
    samples: List[dict],
    train_frac: float = 0.70,
    val_frac: float = 0.15,
) -> Tuple[List[dict], List[dict], List[dict], List[dict], dict]:
    """
    Leak-free chronological split by local calendar day on real telemetry events.
    Synthetic `pattern_grid` rows and `telemetry_presession` mirrors of training events
    stay strictly in `train_s`. `val_s` and `test_s` contain ONLY unseen real `telemetry`
    events (plus `test_presession_s` for live pre-session interception evaluation).
    """
    real_telem = [s for s in samples if s.get("splitGroup") == "telemetry" and "dayKey" in s]
    days = sorted({s["dayKey"] for s in real_telem})
    if len(days) < 4:
        tr, va, te = stratified_split(samples)
        return tr, va, te, [], {"mode": "stratified_fallback", "days": days}

    n_days = len(days)
    n_tr_days = max(1, int(round(n_days * train_frac)))
    n_va_days = max(1, int(round(n_days * val_frac)))
    if n_tr_days + n_va_days >= n_days:
        n_va_days = 1
        n_tr_days = max(1, n_days - 2)

    train_days = set(days[:n_tr_days])
    val_days = set(days[n_tr_days:n_tr_days + n_va_days])
    test_days = set(days[n_tr_days + n_va_days:])

    train_s = []
    val_s = []
    test_s = []
    test_presession_s = []
    for s in samples:
        grp = s.get("splitGroup")
        dk = s.get("dayKey")
        if grp == "pattern_grid":
            train_s.append(s)
        elif grp == "telemetry":
            if dk in train_days:
                train_s.append(s)
            elif dk in val_days:
                val_s.append(s)
            elif dk in test_days:
                test_s.append(s)
        elif grp == "telemetry_presession":
            if dk in train_days:
                train_s.append(s)
            elif dk in test_days:
                test_presession_s.append(s)

    summary = {
        "mode": "chronological_by_day",
        "trainDays": sorted(train_days),
        "valDays": sorted(val_days),
        "testDays": sorted(test_days),
        "trainSamplesTotal": len(train_s),
        "trainRealTelemetry": sum(1 for s in train_s if s.get("splitGroup") == "telemetry"),
        "trainPatternGrid": sum(1 for s in train_s if s.get("splitGroup") == "pattern_grid"),
        "valRealTelemetry": len(val_s),
        "testRealTelemetry": len(test_s),
        "testPresessionTelemetry": len(test_presession_s),
    }
    return train_s, val_s, test_s, test_presession_s, summary


def compute_24h_curve_parity(net_forward_fn, ground_truth: dict) -> dict:
    """Evaluates how closely the trained MLP mirrors PatternHourlyEngine's 24h baseline curve."""
    gt_curve = ground_truth["curve24h"]
    mlp_curve = []
    for point in gt_curve:
        h = point["hour"]
        is_active = point["isPatternActive"]
        ctx = point["dominantContext"] or infer_context_state(
            hour_of_day=h,
            day_of_week=4,  # Wednesday representative baseline
            is_charging=(h == 23),
            app_switch_count_5m=4 if is_active else 0,
            gap_minutes=15.0 if is_active else 240.0,
        )
        ev = {
            "hourOfDay": h,
            "dayOfWeek": 4,
            "gapMinutes": 15.0 if is_active else 240.0,
            "burst60m": 3 if is_active else 0,
            "sessionDurationSeconds": 0,
            "contextState": ctx,
            "isCharging": h == 23,
            "appSwitchCount5m": 4 if is_active else 0,
            "trigger": "AUTO_SIGNAL",
            "strictModeActive": False,
            "urgeIntensity": 3,
            "targetPackage": "com.instagram.android" if is_active else "",
        }
        feats = encode_features(ev, rolling_7d_urge_rate=0.65 if is_active else 0.20)
        mlp_prob = net_forward_fn(feats)
        mlp_curve.append({"hour": h, "mlpPercent": round(mlp_prob * 100.0, 2), "gtPercent": point["baselinePercent"], "isActive": is_active})

    xs = [c["mlpPercent"] for c in mlp_curve]
    ys = [float(c["gtPercent"]) for c in mlp_curve]
    mx = sum(xs) / 24.0
    my = sum(ys) / 24.0
    num = sum((x - mx) * (y - my) for x, y in zip(xs, ys))
    den = math.sqrt(sum((x - mx) ** 2 for x in xs) * sum((y - my) ** 2 for y in ys))
    corr = num / den if den > 1e-9 else 0.0

    active_vals = [c["mlpPercent"] for c in mlp_curve if c["isActive"]]
    active_gt = [float(c["gtPercent"]) for c in mlp_curve if c["isActive"]]
    quiet_vals = [c["mlpPercent"] for c in mlp_curve if not c["isActive"]]
    min_active = min(active_vals) if active_vals else 0.0
    max_quiet = max(quiet_vals) if quiet_vals else 0.0
    mae = sum(abs(x - y) for x, y in zip(xs, ys)) / 24.0
    active_mae = (sum(abs(x - y) for x, y in zip(active_vals, active_gt)) / len(active_vals)) if active_vals else 0.0
    active_bias = (sum(x - y for x, y in zip(active_vals, active_gt)) / len(active_vals)) if active_vals else 0.0

    return {
        "pearsonR": round(corr, 4),
        "maePercent": round(mae, 2),
        "activeMaePercent": round(active_mae, 2),
        "activeBiasPercent": round(active_bias, 2),
        "minActiveHourPercent": round(min_active, 2),
        "maxQuietHourPercent": round(max_quiet, 2),
        "perfectPeakQuietSeparation": min_active > max_quiet,
        "curve": mlp_curve,
    }


def train_pure_python(
    train_s: List[dict],
    val_s: List[dict],
    test_s: List[dict],
    ground_truth: dict,
    epochs: int = 80,
    test_presession_s: List[dict] | None = None,
) -> Tuple[dict, dict]:
    configs = [
        {"seed": 42, "lr": 0.0040, "l2": 0.0004, "soft_mix": 0.85, "batch_size": 16},
        {"seed": 1337, "lr": 0.0036, "l2": 0.0005, "soft_mix": 0.92, "batch_size": 16},
        {"seed": 7, "lr": 0.0045, "l2": 0.00035, "soft_mix": 0.78, "batch_size": 12},
        {"seed": 2026, "lr": 0.0032, "l2": 0.0006, "soft_mix": 1.00, "batch_size": 16},
    ]

    best_bundle = None
    best_score = -1e9

    for cfg in configs:
        net = UrgeNeuralNetworkMirror(seed=cfg["seed"])
        rng = random.Random(cfg["seed"])

        train_pos = max(1, sum(1 for s in train_s if s["label"] >= 0.5))
        train_neg = max(1, len(train_s) - train_pos)
        tot = float(train_pos + train_neg)
        pos_w = min(2.5, max(0.45, tot / (2.0 * train_pos)))
        neg_w = min(2.5, max(0.45, tot / (2.0 * train_neg)))

        prepared = []
        for s in train_s:
            cls_w = pos_w if s["label"] >= 0.5 else neg_w
            w = min(3.5, max(0.15, float(s["weight"]) * cls_w))
            target = (1.0 - cfg["soft_mix"]) * s["label"] + cfg["soft_mix"] * s["softTarget"]
            prepared.append((s["features"], target, w))

        best_val_snapshot = None
        best_epoch_score = -1e9
        best_val_metrics = None

        for ep in range(epochs):
            # Cosine annealing LR schedule
            lr_now = cfg["lr"] * (0.20 + 0.80 * 0.5 * (1.0 + math.cos(math.pi * ep / max(1, epochs))))
            rng.shuffle(prepared)
            bs = cfg["batch_size"]
            for i in range(0, len(prepared), bs):
                net.train_batch(prepared[i:i + bs], lr_now, cfg["l2"])

            val_preds = [(net.forward(s["features"]), s["label"]) for s in val_s]
            val_cal = calibrate_threshold(val_preds)
            parity = compute_24h_curve_parity(net.forward, ground_truth)

            score = (
                val_cal["f05"] * 1.2
                + val_cal["accuracy"] * 0.6
                + parity["pearsonR"] * 0.8
                - val_cal["brier"] * 0.7
                - (parity["maePercent"] / 100.0) * 1.6
                - (parity["activeMaePercent"] / 100.0) * 1.2
                + (0.25 if parity["perfectPeakQuietSeparation"] else -0.25)
            )
            if score > best_epoch_score:
                best_epoch_score = score
                best_val_snapshot = net.to_weights_dict()
                best_val_metrics = {
                    "epoch": ep + 1,
                    "val": val_cal,
                    "parity": parity,
                    "score": round(score, 4),
                }

        if best_epoch_score > best_score and best_val_snapshot is not None:
            best_score = best_epoch_score
            # Restore best snapshot to evaluate on held-out test set
            eval_net = UrgeNeuralNetworkMirror()
            _load_dict_into_mirror(eval_net, best_val_snapshot)
            thresh = best_val_metrics["val"]["threshold"]
            test_preds = [(eval_net.forward(s["features"]), s["label"]) for s in test_s]
            test_metrics = evaluate_predictions(test_preds, thresh)
            pre_metrics = None
            if test_presession_s:
                pre_preds = [(eval_net.forward(s["features"]), s["label"]) for s in test_presession_s]
                pre_metrics = evaluate_predictions(pre_preds, thresh)
            best_bundle = (
                best_val_snapshot,
                {
                    "backend": "pure_python_mirror",
                    "config": cfg,
                    "bestEpoch": best_val_metrics["epoch"],
                    "optimalThreshold": thresh,
                    "valMetrics": best_val_metrics["val"],
                    "testMetrics": test_metrics,
                    "testPresessionMetrics": pre_metrics,
                    "curve24hParity": best_val_metrics["parity"],
                },
            )

    assert best_bundle is not None
    return best_bundle


def _load_dict_into_mirror(net: UrgeNeuralNetworkMirror, d: dict) -> None:
    net.adam_step = int(d["adamStep"])
    net.wIH = [list(row) for row in d["wIH"]]
    net.bH1 = list(d["bH1"])
    net.wH1H2 = [list(row) for row in d["wH1H2"]]
    net.bH2 = list(d["bH2"])
    net.wHO = [list(row) for row in d["wHO"]]
    net.bO = list(d["bO"])


def train_pytorch(
    train_s: List[dict],
    val_s: List[dict],
    test_s: List[dict],
    ground_truth: dict,
    epochs: int = 120,
) -> Tuple[dict, dict]:
    device = torch.device("cuda" if torch.cuda.is_available() else ("mps" if torch.backends.mps.is_available() else "cpu"))
    torch.manual_seed(42)

    class UrgeMLP(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.fc1 = nn.Linear(24, 16)
            self.fc2 = nn.Linear(16, 8)
            self.out = nn.Linear(8, 1)
            self.act = nn.LeakyReLU(0.01)

        def forward(self, x: torch.Tensor) -> torch.Tensor:
            h1 = self.act(self.fc1(x))
            h2 = self.act(self.fc2(h1))
            return torch.sigmoid(self.out(h2))

    model = UrgeMLP().to(device)
    opt = torch.optim.AdamW(model.parameters(), lr=4e-3, weight_decay=2.5e-4)
    sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, T_max=epochs, eta_min=5e-4)

    x_tr = torch.tensor([s["features"] for s in train_s], dtype=torch.float32, device=device)
    y_tr = torch.tensor(
        [[0.60 * s["label"] + 0.40 * s["softTarget"]] for s in train_s],
        dtype=torch.float32,
        device=device,
    )
    w_tr = torch.tensor([[s["weight"]] for s in train_s], dtype=torch.float32, device=device)

    best_score = -1e9
    best_state = None
    best_val_metrics = None
    best_parity = None
    best_ep = 0

    for ep in range(epochs):
        model.train()
        perm = torch.randperm(x_tr.size(0), device=device)
        for i in range(0, x_tr.size(0), 32):
            idx = perm[i:i + 32]
            opt.zero_grad()
            pred = model(x_tr[idx]).clamp(1e-6, 1.0 - 1e-6)
            loss = (-(y_tr[idx] * torch.log(pred) + (1.0 - y_tr[idx]) * torch.log(1.0 - pred)) * w_tr[idx]).mean()
            loss.backward()
            opt.step()
        sched.step()

        model.eval()
        with torch.no_grad():
            def fwd_fn(feats: List[float]) -> float:
                t = torch.tensor([feats], dtype=torch.float32, device=device)
                return float(model(t).item())

            x_va = torch.tensor([s["features"] for s in val_s], dtype=torch.float32, device=device)
            p_va = model(x_va).squeeze(-1).cpu().tolist()
            val_cal = calibrate_threshold(list(zip(p_va, [s["label"] for s in val_s])))
            parity = compute_24h_curve_parity(fwd_fn, ground_truth)
            score = (
                val_cal["f05"] * 1.2
                + val_cal["accuracy"] * 0.6
                + parity["pearsonR"] * 0.8
                - val_cal["brier"] * 0.7
                - (parity["maePercent"] / 100.0) * 1.6
                - (parity["activeMaePercent"] / 100.0) * 1.2
                + (0.25 if parity["perfectPeakQuietSeparation"] else -0.25)
            )
            if score > best_score:
                best_score = score
                best_ep = ep + 1
                best_val_metrics = val_cal
                best_parity = parity
                best_state = {k: v.detach().cpu().clone() for k, v in model.state_dict().items()}

    assert best_state is not None
    model.load_state_dict({k: v.to(device) for k, v in best_state.items()})
    model.eval()
    with torch.no_grad():
        x_te = torch.tensor([s["features"] for s in test_s], dtype=torch.float32, device=device)
        p_te = model(x_te).squeeze(-1).cpu().tolist()
        test_metrics = evaluate_predictions(list(zip(p_te, [s["label"] for s in test_s])), best_val_metrics["threshold"])

    # Convert PyTorch Linear(in, out) weights [out, in] -> Kotlin UrgeNeuralNetwork [in][out]
    weights_dict = {
        "adamStep": best_ep,
        "wIH": [[round(float(v), 7) for v in row] for row in best_state["fc1.weight"].t().tolist()],
        "bH1": [round(float(v), 7) for v in best_state["fc1.bias"].tolist()],
        "wH1H2": [[round(float(v), 7) for v in row] for row in best_state["fc2.weight"].t().tolist()],
        "bH2": [round(float(v), 7) for v in best_state["fc2.bias"].tolist()],
        "wHO": [[round(float(v), 7) for v in row] for row in best_state["out.weight"].t().tolist()],
        "bO": [round(float(v), 7) for v in best_state["out.bias"].tolist()],
    }
    return weights_dict, {
        "backend": f"pytorch_{device.type}",
        "bestEpoch": best_ep,
        "optimalThreshold": best_val_metrics["threshold"],
        "valMetrics": best_val_metrics,
        "testMetrics": test_metrics,
        "curve24hParity": best_parity,
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--backend", choices=["auto", "python", "torch"], default="auto")
    parser.add_argument("--epochs", type=int, default=80)
    args = parser.parse_args()

    base_dir = os.path.dirname(os.path.abspath(__file__))
    repo_dir = os.path.dirname(base_dir)
    data_dir = os.path.join(base_dir, "data")
    art_dir = os.path.join(base_dir, "artifacts")
    assets_dir = os.path.join(repo_dir, "app", "src", "main", "assets")
    os.makedirs(art_dir, exist_ok=True)
    os.makedirs(assets_dir, exist_ok=True)

    with open(os.path.join(data_dir, "mock_feature_dataset.json"), encoding="utf-8") as f:
        samples = json.load(f)["samples"]
    with open(os.path.join(data_dir, "mock_hourly_ground_truth.json"), encoding="utf-8") as f:
        ground_truth = json.load(f)

    train_s, val_s, test_s, test_presession_s, split_summary = chronological_split(samples)
    use_torch = (args.backend == "torch") or (args.backend == "auto" and HAS_TORCH)

    if use_torch:
        weights_dict, metrics = train_pytorch(train_s, val_s, test_s, ground_truth, epochs=max(args.epochs, 100))
    else:
        weights_dict, metrics = train_pure_python(
            train_s, val_s, test_s, ground_truth, epochs=args.epochs, test_presession_s=test_presession_s
        )
    metrics["splitSummary"] = split_summary
    metrics["tzOffsetMinutes"] = ground_truth.get("tzOffsetMinutes", 0)

    # Embed calibrated threshold metadata cleanly (UrgeNeuralNetwork.deserializeWeights reads exact matrix/array keys)
    export_payload = {
        "optimalThreshold": metrics["optimalThreshold"],
        **weights_dict,
    }

    art_weights_path = os.path.join(art_dir, "urge_neural_pretrained.json")
    asset_weights_path = os.path.join(assets_dir, "urge_neural_pretrained.json")
    metrics_path = os.path.join(art_dir, "urge_neural_metrics.json")

    for p in (art_weights_path, asset_weights_path):
        with open(p, "w", encoding="utf-8") as f:
            json.dump(export_payload, f)

    with open(metrics_path, "w", encoding="utf-8") as f:
        json.dump(metrics, f, indent=2)

    print(f"Split: {split_summary['mode']} | train={split_summary.get('trainRealTelemetry')} real (+{split_summary.get('trainPatternGrid')} grid) | val={split_summary.get('valRealTelemetry')} real | test={split_summary.get('testRealTelemetry')} real | tzOffsetMin={metrics['tzOffsetMinutes']}")
    print(f"Backend: {metrics['backend']} | Best epoch: {metrics['bestEpoch']} | Optimal threshold: {metrics['optimalThreshold']}")
    print(f"Validation (unseen real days): {metrics['valMetrics']}")
    print(f"Held-out Test (unseen real days): {metrics['testMetrics']}")
    if metrics.get("testPresessionMetrics"):
        print(f"Held-out Test Pre-Session (live interception): {metrics['testPresessionMetrics']}")
    p = metrics["curve24hParity"]
    print(
        f"24h Parity vs PatternHourlyEngine: r={p['pearsonR']} | MAE={p['maePercent']}% | activeMAE={p.get('activeMaePercent')}% | activeBias={p.get('activeBiasPercent')}% | "
        f"minActive={p['minActiveHourPercent']}% > maxQuiet={p['maxQuietHourPercent']}% ({p['perfectPeakQuietSeparation']})"
    )
    print(f"Saved weights to:\n  - {art_weights_path}\n  - {asset_weights_path}")


if __name__ == "__main__":
    main()
