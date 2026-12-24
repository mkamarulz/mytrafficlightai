# MyTrafficLight AI

**Malaysian Traffic Light Detection & Voice-First Driver Assistance System** built with Kotlin, Jetpack Compose, Material 3, CameraX, Room Database, ONNX Runtime Mobile, Fused Location Services, and Android Text-to-Speech (English & Bahasa Melayu).

> **Safety Notice:** Experimental driver-assistance & educational project. It **never** controls braking, acceleration, or steering, and never replaces driver observation of traffic lights, road signs, lane markings, or police directions.

## Features Implemented
- **Real-Time CameraX Detection** with rear/front switching, resolution presets (`480p`/`720p`/`1080p`), torch toggle, frame skipping, and responsive bounding-box HUD overlay.
- **YOLO26 ONNX Runtime Engine** supporting custom `.onnx` model import via zero-permission SAF picker, letterbox `640x640` NCHW preprocessing, NMS, NNAPI hardware acceleration, and automatic CPU fallback. Includes a transparent **HSV Optical Fallback Analyzer** when no `.onnx` model is loaded yet.
- **Temporal Tracking & Intelligence Engine** assigning persistent tracking IDs, majority-voting signal stability, filtering pedestrian signals, and warning `"TRAFFIC SIGNAL UNCERTAIN – PLEASE OBSERVE ROAD SIGNALS"` when multi-lane signals conflict.
- **Voice-First Bilingual Alerts** via Android TTS in **English** and **Bahasa Melayu** with cooldown gating and optional alert chimes.
- **Prerecorded Video Test Mode** via zero-permission Android Photo Picker so you can validate safely without driving.
- **Local Room Database** storing `traffic_detections`, `detection_sessions`, and `application_settings` with search, filter, multi-select delete, CSV export, and statistics donut charts.
- **GPS Recording & OpenStreetMap (OSMDroid)** with dark/day map tiles, colored signal pins, accuracy rings (`±>25m` flagged), zero API key required, and external OpenStreetMap/`geo:` launch.

## Project Structure
- `app/` — Kotlin + Jetpack Compose Android application (`MainActivity`, `ui/`, `ai/`, `audio/`, `location/`, `data/`, `domain/`)
- `ai-model/` — Class labels (`labels_my_traffic_light.txt`) & ONNX conversion guide
- `colab-training/` — Google Colab YOLO26 training & ONNX export notebook
- `documentation/` — Testing/validation protocol & OpenStreetMap setup guide
- `.github/workflows/` — GitHub Actions CI/CD workflow for tests, lint, APK builds & releases

## Build & Run
```bash
# Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`.
