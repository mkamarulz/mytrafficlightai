# YOLO26 ONNX Model Integration Guide

## Why a Pretrained COCO Model Is Not Enough
Standard pretrained object detectors include a single `traffic light` class that only locates the physical **signal housing**. They do **not** reliably distinguish:
- Red, amber/yellow, or green illuminated lamps
- Malaysian directional arrow heads (`red_arrow`, `amber_arrow`, `green_arrow`)
- Pedestrian crossing signals (`pedestrian_red`, `pedestrian_green`)
- Unilluminated or glare-washed housings (`traffic_light_off`)

MyTrafficLight AI separates **housing localization** from **illuminated signal state classification**. Until a trained `.onnx` model is imported, the app transparently runs an **Optical Fallback Analyzer** (`OpticalFallbackAnalyzer.kt`) so live camera and video testing remain functional while clearly labeling the active runtime mode.

## Expected ONNX Tensor Contract
- **Input tensor**: `images` (or first declared input), shape `[1, 3, H, W]` (`Float32`, RGB, normalized `[0.0, 1.0]`, grey `114/255` letterbox padding). Default `H = W = 640`.
- **Output tensor**: `[1, 4 + num_classes, num_boxes]` (Ultralytics default) or `[1, num_boxes, 4 + num_classes]` containing `[cx, cy, w, h, class_0_score, ...]`.
- **Class order**: See `ai-model/labels_my_traffic_light.txt`.

## Exporting from Ultralytics YOLO
```bash
yolo export model=best.pt format=onnx imgsz=640 opset=17 simplify=True dynamic=False
```

## Optional INT8 / FP16 Quantization
```python
from onnxruntime.quantization import quantize_dynamic, QuantType
quantize_dynamic("best.onnx", "best_int8.onnx", weight_type=QuantType.QUInt8)
```

## Importing into the Android App
1. Copy your `.onnx` file to your Android device (Downloads / Google Drive).
2. Open **MyTrafficLight AI → Settings → AI Model Configuration**.
3. Tap **Import .onnx Model** (uses zero-permission Android SAF picker).
4. The app copies the weights into internal app storage, attempts **NNAPI hardware acceleration**, and automatically falls back to **CPU** if unsupported.
5. Verify FPS, latency (ms), and confidence threshold on a prerecorded Malaysian dashcam video before field testing.
