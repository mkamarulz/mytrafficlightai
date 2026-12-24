package com.example.ai

import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.YoloClassLabels
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin YOLO26 output decoder and Non-Maximum Suppression (NMS) processor.
 * Supports both Ultralytics-style transposed output `[1, 4+numClasses, numBoxes]`
 * and row-major output `[1, numBoxes, 4+numClasses]`.
 */
object YoloPostProcessor {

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
     * Decodes a flat float tensor produced by a YOLO26 ONNX model.
     * Supports dynamic class count based on labels list or tensor dimension.
     */
    fun decodeOutput(
        flatOutput: FloatArray,
        shape: LongArray,
        labels: List<String> = YoloClassLabels.LABELS,
        letterbox: LetterboxInfo,
        confidenceThreshold: Float,
        nmsIouThreshold: Float,
        timestampMs: Long = System.currentTimeMillis(),
    ): List<RawDetection> {
        if (shape.size != 3) return emptyList()
        val dim1 = shape[1].toInt()
        val dim2 = shape[2].toInt()
        if (dim1 <= 0 || dim2 <= 0) return emptyList()

        val expectedChannels = 4 + labels.size
        // Prefer exact match with known class count, falling back to Ultralytics [1, 4+C, N] heuristic
        val isChannelsFirst = when {
            dim1 == expectedChannels && dim2 != expectedChannels -> true
            dim2 == expectedChannels && dim1 != expectedChannels -> false
            else -> dim1 < dim2
        }
        val channels = if (isChannelsFirst) dim1 else dim2
        val numBoxes = if (isChannelsFirst) dim2 else dim1
        val numClasses = channels - 4
        if (numClasses <= 0 || flatOutput.size < channels * numBoxes) return emptyList()

        val candidates = ArrayList<RawDetection>(32)
        val invScale = if (letterbox.scale > 0f) 1f / letterbox.scale else 1f
        val srcW = letterbox.srcWidth.toFloat()
        val srcH = letterbox.srcHeight.toFloat()

        for (i in 0 until numBoxes) {
            var bestClass = -1
            var bestScore = confidenceThreshold
            for (c in 0 until numClasses) {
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

            val label = labels.getOrElse(bestClass) { "class_$bestClass" }
            val state = YoloClassLabels.stateForClass(label)
            candidates.add(
                RawDetection(
                    objectClass = label,
                    signalState = state,
                    confidence = bestScore.coerceIn(0f, 1f),
                    box = NormalizedRect(left, top, right, bottom),
                    timestampMs = timestampMs,
                )
            )
        }

        return applyNms(candidates, nmsIouThreshold)
    }

    /**
     * Class-agnostic NMS across overlapping traffic signal detections so one illuminated
     * lamp produces a single clean bounding box.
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
}
