# MyTrafficLight AI

**Malaysian Traffic Light Detection & Voice-First Driver Assistance System** built with Kotlin, Jetpack Compose, Material 3, CameraX, Room Database, ONNX Runtime Mobile, ML Kit Face Detection, Fused Location Services, and Android Text-to-Speech (English & Bahasa Melayu).

> **Safety Notice:** Experimental driver-assistance & educational project. It **never** controls braking, acceleration, or steering, and never replaces driver observation of traffic lights, road signs, lane markings, or police directions.

## Features Implemented
- **Real-Time CameraX Detection** with rear/front switching, resolution presets (`480p`/`720p`/`1080p`), torch toggle, frame skipping, and responsive bounding-box HUD overlay.
- **YOLO26 ONNX Runtime Engine** supporting bundled `yolo26n.onnx` and custom `.onnx` model import via zero-permission SAF picker, letterbox `640x640` NCHW preprocessing, NMS, NNAPI hardware acceleration, and automatic CPU fallback. Includes a transparent **HSV Optical Fallback Analyzer** when no `.onnx` model is loaded.
- **Road-User & Sign Intelligence** detecting traffic signals, vehicles, pedestrians, road signs, and on-device face age group estimation (Child/Adult estimate in RAM only; no images stored).
- **Temporal Tracking & Intelligence Engine** assigning persistent tracking IDs, majority-voting signal stability, filtering pedestrian signals, and warning `"TRAFFIC SIGNAL UNCERTAIN – PLEASE OBSERVE ROAD SIGNALS"` when multi-lane signals conflict.
- **Voice-First Bilingual Alerts** via Android TTS in **English** and **Bahasa Melayu** with cooldown gating and optional alert chimes.
- **Prerecorded Video Test Mode** via zero-permission Android Photo Picker so you can validate safely without driving.
- **Local Room Database** storing `traffic_detections`, `detection_sessions`, and `application_settings` with GPS capture coordinates, search, filter, multi-select delete, CSV export, and statistics donut charts.

## Project Structure
- `app/` — Kotlin + Jetpack Compose Android application (`MainActivity`, `ui/`, `ai/`, `audio/`, `location/`, `data/`, `domain/`)
- `ai-model/` — Class labels (`labels_my_traffic_light.txt`) & ONNX conversion guide
- `colab-training/` — Google Colab YOLO26 training & ONNX export notebook
- `documentation/` — Testing/validation protocol
- `release/` — Packaged APK build output & SHA-256 checksum
- `.github/workflows/android-ci.yml` — GitHub Actions CI/CD workflow for tests, lint, APK builds & GitHub Releases

## Build & Run
Requires **JDK 21** and **Gradle 9.9.4** (configured via the Gradle wrapper).

Using **Android CLI** (recommended for CI & local workflows):
```bash
# Run unit & Robolectric tests
android build :app:testDebugUnitTest

# Build debug APK
android build :app@debug

# Analyze APK metadata, permissions & DEX metrics
android analyze release/MyTrafficLightAI-debug.apk
```

Or using Gradle directly:
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk` (packaged to `release/MyTrafficLightAI-debug.apk`).

## GitHub Actions CI/CD & Releases
- Uses Google's official **Android CLI** (`android sdk install`, `android build`, `android analyze`) with **JDK 21**, **Gradle 9.9.4**, and the latest GitHub Actions (`checkout@v7`, `setup-java@v6`, `setup-gradle@v6`, `upload-artifact@v7`, `download-artifact@v8`, `action-gh-release@v3`).
- Every push and pull request runs unit tests, Android Lint, builds and analyzes the APK, and uploads `release/*.apk`, `.sha256`, and analysis JSON as workflow artifacts.
- Push a version tag (e.g., `git tag v1.0.0 && git push origin v1.0.0`) or manually trigger the workflow with `publish_release: true` to attach the APK directly to a GitHub Release (recommended because the ~142 MB APK exceeds GitHub's 100 MB per-file normal git push limit).
