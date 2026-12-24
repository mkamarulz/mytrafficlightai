# Testing & Validation Protocol — MyTrafficLight AI

## Safety-First Evaluation Principle
Always evaluate new models and app changes using **prerecorded dashcam videos** via **Live AI Detection → Video Test** before performing passenger-side road trials. Never interact with the smartphone while driving.

## Automated Unit Tests (JVM / Robolectric)
Run locally via:
```bash
./gradlew :app:testDebugUnitTest
```
Covered components:
- `YoloPostProcessor`: `[1, 4+C, N]` tensor decoding, letterbox coordinate remapping, NMS overlap suppression.
- `SignalTracker`: IoU tracking ID stability, multi-frame majority vote, conflicting multi-lane uncertainty alert, pedestrian signal exclusion.
- `AnnouncementGate`: Bilingual voice cooldown gating & state-change override without alert spam.
- `TrafficRepository`: CSV report generation format & Room persistence integration.

## Field Validation Matrix
Evaluate each scenario and record real measurements (do not estimate or fabricate):

| Scenario | Weather / Light | Target Focus |
|---|---|---|
| Single Red / Amber / Green circular signal | Day, clear | State accuracy & voice timing |
| Overhead Malaysian gantry (multi-lane) | Day, urban | Correct lane relevance or uncertainty alert |
| Directional arrow signals | Day & dusk | Distinguish arrow vs circular lamp |
| Distant traffic lights (>40m) | Highway / arterial | Small-object recall |
| Nighttime glare & brake lights | Night, wet asphalt | False-positive rejection |
| Heavy rain & wiper blur | Monsoon rain | Temporal stability voting |
| Partial tree/truck occlusion | Urban junction | Missed-frame track persistence |

## Metrics to Compute (Colab Validation + Device Profiling)
- Precision, Recall, mAP50, mAP50-95 (from `colab-training/`)
- Signal-state classification accuracy & confusion matrix
- False positive rate (brake lights, signage, reflections)
- On-device inference latency (ms) & FPS (`Live AI Detection` HUD & exported CSV)
- GPS accuracy distribution (`gpsAccuracyMeters` column in CSV export)

## Obtaining Suitable Test Videos
Record your own stationary or passenger-mounted 720p/1080p MP4 clips at Malaysian junctions, or use publicly licensed road-driving datasets (e.g., BDD100K, LISA Traffic Light Dataset, Mapillary Vistas) converted to MP4. Import any video using the zero-permission **Video Test** picker inside the app.
