package com.example.ai

import com.example.domain.model.DetectionCategory
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import com.example.domain.model.YoloClassLabels
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin YOLO26 output decoder and Non-Maximum Suppression (NMS) processor.
 * Supports:
 * - Custom 12-class Malaysian traffic light models
 * - Custom 20-class Malaysian traffic light + vehicle models
 * - Custom 21-class Malaysian traffic light + vehicle + pedestrian models
 * - Custom 27-class Malaysian traffic light + vehicle + pedestrian + road sign models (`YoloClassLabels.LABELS`)
 * - Standard 80-class COCO pretrained models (raw `[1, 84, N]` and YOLO26 end-to-end `[1, 300, 6]`)
 */
object YoloPostProcessor {

    private const val COCO_80_CLASSES = 80

    data class LetterboxInfo(
        val inputSize: Int,
        val scale: Float,
        val padX: Float,
        val padY: Float,
        val srcWidth: Int,
        val srcHeight: Int,
    )

    fun computeLetterbox(srcWidth: Int, srcHeight: Int, inputSize: Int): LetterboxInfo {
        val safeW = max(1, srcWidth)
        val safeH = max(1, srcHeight)
        val scale = min(inputSize.toFloat() / safeW, inputSize.toFloat() / safeH)
        val newW = safeW * scale
        val newH = safeH * scale
        val padX = (inputSize - newW) / 2f
        val padY = (inputSize - newH) / 2f
        return LetterboxInfo(inputSize, scale, padX, padY, safeW, safeH)
    }

    /**
     * Detects whether Ultralytics embedded ONNX `names` metadata represents standard COCO-80.
     */
    fun isCoco80Metadata(namesMetadata: String?): Boolean {
        if (namesMetadata.isNullOrBlank()) return false
        val lower = namesMetadata.lowercase()
        return lower.contains("'person'") &&
            lower.contains("'traffic light'") &&
            (lower.contains("79:") || lower.contains("'toothbrush'"))
    }

    /**
     * Decodes a flat float tensor produced by a YOLO26 / YOLOv8 / YOLO11 ONNX model.
     * Supports:
     * - YOLO26 NMS-free End-to-End `[1, N, 6]` / `[1, 6, N]` (`[x1, y1, x2, y2, score, class_id]`)
     * - Standard raw anchor heads `[1, 4+C, N]` / `[1, N, 4+C]` for 12, 20, 21, and 80 classes.
     */
    fun decodeOutput(
        flatOutput: FloatArray,
        shape: LongArray,
        labels: List<String> = YoloClassLabels.LABELS,
        letterbox: LetterboxInfo,
        confidenceThreshold: Float,
        nmsIouThreshold: Float,
        includeVehicles: Boolean = true,
        includePedestrians: Boolean = true,
        includeRoadSigns: Boolean = true,
        preferCoco80Labels: Boolean = false,
        timestampMs: Long = System.currentTimeMillis(),
    ): List<RawDetection> {
        if (shape.size != 3) return emptyList()
        val dim1 = shape[1].toInt()
        val dim2 = shape[2].toInt()
        if (dim1 <= 0 || dim2 <= 0) return emptyList()

        // YOLO26 end-to-end NMS-free detection head: [1, 300, 6] -> (x1, y1, x2, y2, conf, class_id)
        if ((dim2 == 6 && dim1 != 6) || (dim1 == 6 && dim2 != 6)) {
            return decodeEndToEnd(
                flatOutput = flatOutput,
                dim1 = dim1,
                dim2 = dim2,
                labels = labels,
                letterbox = letterbox,
                confidenceThreshold = confidenceThreshold,
                nmsIouThreshold = nmsIouThreshold,
                includeVehicles = includeVehicles,
                includePedestrians = includePedestrians,
                includeRoadSigns = includeRoadSigns,
                preferCoco80Labels = preferCoco80Labels,
                timestampMs = timestampMs,
            )
        }

        val knownChannelCounts = setOf(4 + labels.size, 4 + 21, 4 + 20, 4 + 12, 4 + COCO_80_CLASSES)
        val isChannelsFirst = when {
            dim1 in knownChannelCounts && dim2 !in knownChannelCounts -> true
            dim2 in knownChannelCounts && dim1 !in knownChannelCounts -> false
            else -> dim1 < dim2
        }
        val channels = if (isChannelsFirst) dim1 else dim2
        val numBoxes = if (isChannelsFirst) dim2 else dim1
        val numClasses = channels - 4
        if (numClasses <= 0 || flatOutput.size < channels * numBoxes) return emptyList()

        val isCoco80 = numClasses == COCO_80_CLASSES || preferCoco80Labels
        val candidates = ArrayList<RawDetection>(48)
        val invScale = if (letterbox.scale > 0f) 1f / letterbox.scale else 1f
        val srcW = letterbox.srcWidth.toFloat()
        val srcH = letterbox.srcHeight.toFloat()

        for (i in 0 until numBoxes) {
            var bestClass = -1
            var bestScore = confidenceThreshold
            for (c in 0 until numClasses) {
                // Skip irrelevant COCO classes immediately for faster CPU decoding
                if (isCoco80 && c !in YoloClassLabels.COCO_80_RELEVANT_LABELS) continue
                val score = if (isChannelsFirst) {
                    flatOutput[(4 + c) * numBoxes + i]
                } else {
                    flatOutput[i * channels + 4 + c]
                }
                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }
            if (bestClass < 0) continue

            val label = if (isCoco80) {
                YoloClassLabels.COCO_80_RELEVANT_LABELS[bestClass] ?: continue
            } else {
                labels.getOrElse(bestClass) { "class_$bestClass" }
            }
            val category = YoloClassLabels.categoryForClass(label)
            if (!includeVehicles && category == DetectionCategory.VEHICLE) continue
            if (!includePedestrians && category == DetectionCategory.PEDESTRIAN) continue
            if (!includeRoadSigns && category == DetectionCategory.ROAD_SIGN) continue

            val cx = if (isChannelsFirst) flatOutput[i] else flatOutput[i * channels]
            val cy = if (isChannelsFirst) flatOutput[numBoxes + i] else flatOutput[i * channels + 1]
            val w = if (isChannelsFirst) flatOutput[2 * numBoxes + i] else flatOutput[i * channels + 2]
            val h = if (isChannelsFirst) flatOutput[3 * numBoxes + i] else flatOutput[i * channels + 3]

            // Handle both normalized [0..1] and pixel-space [0..inputSize] model outputs
            val scaleFactor = if (cx <= 2f && cy <= 2f && w <= 2f && h <= 2f) {
                letterbox.inputSize.toFloat()
            } else {
                1f
            }

            val bx1 = (cx * scaleFactor - (w * scaleFactor) / 2f - letterbox.padX) * invScale
            val by1 = (cy * scaleFactor - (h * scaleFactor) / 2f - letterbox.padY) * invScale
            val bx2 = (cx * scaleFactor + (w * scaleFactor) / 2f - letterbox.padX) * invScale
            val by2 = (cy * scaleFactor + (h * scaleFactor) / 2f - letterbox.padY) * invScale

            val left = (bx1 / srcW).coerceIn(0f, 1f)
            val top = (by1 / srcH).coerceIn(0f, 1f)
            val right = (bx2 / srcW).coerceIn(0f, 1f)
            val bottom = (by2 / srcH).coerceIn(0f, 1f)
            if (right - left < 0.008f || bottom - top < 0.008f) continue

            val state = YoloClassLabels.stateForClass(label)
            candidates.add(
                RawDetection(
                    objectClass = label,
                    signalState = state,
                    confidence = bestScore.coerceIn(0f, 1f),
                    box = NormalizedRect(left, top, right, bottom),
                    timestampMs = timestampMs,
                    category = category,
                )
            )
        }

        return applyCategoryNms(candidates, nmsIouThreshold)
    }

    private fun decodeEndToEnd(
        flatOutput: FloatArray,
        dim1: Int,
        dim2: Int,
        labels: List<String>,
        letterbox: LetterboxInfo,
        confidenceThreshold: Float,
        nmsIouThreshold: Float,
        includeVehicles: Boolean,
        includePedestrians: Boolean,
        includeRoadSigns: Boolean,
        preferCoco80Labels: Boolean,
        timestampMs: Long,
    ): List<RawDetection> {
        val isRowMajor = dim2 == 6
        val numBoxes = if (isRowMajor) dim1 else dim2
        if (flatOutput.size < numBoxes * 6) return emptyList()

        val invScale = if (letterbox.scale > 0f) 1f / letterbox.scale else 1f
        val srcW = letterbox.srcWidth.toFloat()
        val srcH = letterbox.srcHeight.toFloat()

        // Infer COCO-80 automatically if metadata says so OR any valid class_id exceeds custom label count
        var useCoco80 = preferCoco80Labels
        if (!useCoco80) {
            for (i in 0 until numBoxes) {
                val conf = if (isRowMajor) flatOutput[i * 6 + 4] else flatOutput[4 * numBoxes + i]
                val cid = (if (isRowMajor) flatOutput[i * 6 + 5] else flatOutput[5 * numBoxes + i]).toInt()
                if (conf > 0.05f && cid >= labels.size) {
                    useCoco80 = true
                    break
                }
            }
        }

        val candidates = ArrayList<RawDetection>(32)
        for (i in 0 until numBoxes) {
            val score = if (isRowMajor) flatOutput[i * 6 + 4] else flatOutput[4 * numBoxes + i]
            if (score < confidenceThreshold) continue

            val classId = (if (isRowMajor) flatOutput[i * 6 + 5] else flatOutput[5 * numBoxes + i]).toInt()
            if (classId < 0) continue

            val label = if (useCoco80) {
                YoloClassLabels.COCO_80_RELEVANT_LABELS[classId] ?: continue
            } else {
                labels.getOrElse(classId) { continue }
            }

            val category = YoloClassLabels.categoryForClass(label)
            if (!includeVehicles && category == DetectionCategory.VEHICLE) continue
            if (!includePedestrians && category == DetectionCategory.PEDESTRIAN) continue
            if (!includeRoadSigns && category == DetectionCategory.ROAD_SIGN) continue

            val rx1 = if (isRowMajor) flatOutput[i * 6] else flatOutput[i]
            val ry1 = if (isRowMajor) flatOutput[i * 6 + 1] else flatOutput[numBoxes + i]
            val rx2 = if (isRowMajor) flatOutput[i * 6 + 2] else flatOutput[2 * numBoxes + i]
            val ry2 = if (isRowMajor) flatOutput[i * 6 + 3] else flatOutput[3 * numBoxes + i]

            val scaleFactor = if (rx1 <= 2f && ry1 <= 2f && rx2 <= 2f && ry2 <= 2f) {
                letterbox.inputSize.toFloat()
            } else {
                1f
            }

            val bx1 = (rx1 * scaleFactor - letterbox.padX) * invScale
            val by1 = (ry1 * scaleFactor - letterbox.padY) * invScale
            val bx2 = (rx2 * scaleFactor - letterbox.padX) * invScale
            val by2 = (ry2 * scaleFactor - letterbox.padY) * invScale

            val left = (bx1 / srcW).coerceIn(0f, 1f)
            val top = (by1 / srcH).coerceIn(0f, 1f)
            val right = (bx2 / srcW).coerceIn(0f, 1f)
            val bottom = (by2 / srcH).coerceIn(0f, 1f)
            if (right - left < 0.008f || bottom - top < 0.008f) continue

            candidates.add(
                RawDetection(
                    objectClass = label,
                    signalState = YoloClassLabels.stateForClass(label),
                    confidence = score.coerceIn(0f, 1f),
                    box = NormalizedRect(left, top, right, bottom),
                    timestampMs = timestampMs,
                    category = category,
                )
            )
        }

        // E2E models are already NMS-free, so apply only light category deduplication if overlaps occur
        return applyCategoryNms(candidates, nmsIouThreshold.coerceAtLeast(0.50f))
    }

    /**
     * Class-agnostic NMS across overlapping detections so one illuminated lamp
     * produces a single clean bounding box, while keeping vehicles and signals separate
     * so a foreground vehicle does not suppress a distant traffic light behind it.
     */
    fun applyNms(
        detections: List<RawDetection>,
        iouThreshold: Float,
        maxDetections: Int = 20,
    ): List<RawDetection> {
        if (detections.size <= 1) return detections
        val sorted = detections.sortedByDescending { it.confidence }
        val kept = ArrayList<RawDetection>(min(sorted.size, maxDetections))

        for (candidate in sorted) {
            if (kept.size >= maxDetections) break
            val overlaps = kept.any { existing ->
                candidate.box.iou(existing.box) > iouThreshold
            }
            if (!overlaps) {
                kept.add(candidate)
            }
        }
        return kept
    }

    fun applyCategoryNms(
        detections: List<RawDetection>,
        iouThreshold: Float,
        maxPerCategory: Int = 16,
    ): List<RawDetection> {
        if (detections.size <= 1) return detections
        val signals = detections.filter {
            it.category != DetectionCategory.VEHICLE &&
                it.category != DetectionCategory.PEDESTRIAN &&
                it.category != DetectionCategory.ROAD_SIGN
        }
        val vehicles = detections.filter { it.category == DetectionCategory.VEHICLE }
        val pedestrians = detections.filter { it.category == DetectionCategory.PEDESTRIAN }
        val roadSigns = detections.filter { it.category == DetectionCategory.ROAD_SIGN }
        return applyNms(signals, iouThreshold, maxPerCategory) +
            applyNms(vehicles, iouThreshold, maxPerCategory) +
            applyNms(pedestrians, iouThreshold, maxPerCategory) +
            applyNms(roadSigns, iouThreshold, maxPerCategory)
    }
}
