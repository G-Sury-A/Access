# Access Neural ML Training Workspace (`ml-neural`)

This folder mirrors the on-device neural engine in **Access** so both you (using free web GPUs like Google Colab / Kaggle) and your local assistant can train, evaluate, and deploy calibrated weights directly into the Android app.

## Files
- `pattern_hourly_mirror.py` — 1-to-1 Python mirror of:
  - `DeviceContextClassifier` (`app/src/main/java/com/example/neural/DeviceContextClassifier.kt`)
  - `FeatureEncoder` & `UrgeNeuralNetwork` (`app/src/main/java/com/example/neural/UrgeNeuralEngine.kt`)
  - `PatternHourlyEngine` (`app/src/main/java/com/example/neural/PatternHourlyEngine.kt`)
- `generate_mock_dataset.py` — Generates a 21-day synthetic `UrgeTelemetryEvent` dataset (`data/mock_urge_telemetry.json`), runs `PatternHourlyEngineMirror` to compute exact 24h ground truth (`data/mock_hourly_ground_truth.json`), and encodes 24-dim training samples (`data/mock_feature_dataset.json` / `.csv`).
- `train_urge_mlp.py` — Dual-backend trainer (PyTorch CUDA/MPS/CPU on Colab/Kaggle, pure-Python mirror locally) with F0.5 threshold calibration in `[0.50, 0.85]` and 24-hour curve parity checks against `PatternHourlyEngine`.
- `Access_Urge_Neural_Colab.ipynb` — Ready-to-run Colab/Kaggle GPU notebook.
- `artifacts/urge_neural_pretrained.json` & `artifacts/urge_neural_metrics.json` — Exported production weights and evaluation report (mirrored to `app/src/main/assets/urge_neural_pretrained.json` and `app/src/test/resources/urge_neural_pretrained.json`).

## Workflow (Cloud Telemetry + Free Web GPU -> Access Production)
1. Signed-in users automatically stream sanitized `UrgeTelemetryEvent` samples to Firestore `/users/{uid}/neuralEvents/{eventId}` and model snapshots to `/users/{uid}/neuralModels/active` (also included in manual `Sync Now`).
2. Export `neuralEvents` from Firestore as JSON/NDJSON and convert them with:
   `python3 ml-neural/ingest_cloud_telemetry.py --input cloud_events.json`
3. Upload `Access_Urge_Neural_Colab.ipynb` (or clone `G-Sury-A/Access`) into Google Colab with **T4 GPU** and run `train_urge_mlp.py --backend torch --epochs 150`.
4. Copy `urge_neural_pretrained.json` into `app/src/main/assets/urge_neural_pretrained.json` and `app/src/test/resources/urge_neural_pretrained.json`.
5. `NeuralRepository` automatically loads the pretrained MLP on first boot, pairs it with `PatternHourlyEngine`, and continues online personalization on-device.
