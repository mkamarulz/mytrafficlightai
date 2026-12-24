package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.DetectionCategory
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight optical rear tail-lamp / brake-lamp pair analyzer used ONLY as a transparent
 * fallback when no trained YOLO26/COCO `.onnx` model is imported yet.
 *
 * Scans the lower road corridor (y = 42%..88%) for horizontally aligned pairs of bright red
 * emitters matching typical vehicle rear lamp spacing — never fabricating phantom vehicle boxes.
 */
object VehicleFallbackAnalyzer {

    private const val GRID_W = 96
    private const val GRID_H = 72

    private data class LampBlob(
        val cx: Float,
        val cy: Float,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val area: Int,
    )

    fun analyze(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        timestampMs: Long = System.currentTimeMillis(),
    ): List<RawDetection> {
        val scaled = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, true)
        val pixels = IntArray(GRID_W * GRID_H)
        scaled.getPixels(pixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        if (scaled !== bitmap) scaled.recycle()

        val minY = (GRID_H * 0.42f).toInt()
        val maxY = (GRID_H * 0.88f).toInt()
        val isRed = BooleanArray(GRID_W * GRID_H)
        val hsv = FloatArray(3)

        for (y in minY until maxY) {
            for (x in 2 until GRID_W - 2) {
                val p = pixels[y * GRID_W + x]
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                if (r < 170 || r < g + 55 || r < b + 55) continue
                Color.RGBToHSV(r, g, b, hsv)
                val hue = hsv[0]
                if ((hue <= 14f || hue >= 344f) && hsv[1] >= 0.55f && hsv[2] >= 0.65f) {
                    isRed[y * GRID_W + x] = true
                }
            }
        }

        val visited = BooleanArray(GRID_W * GRID_H)
        val queue = IntArray(GRID_W * GRID_H)
        val blobs = mutableListOf<LampBlob>()

        for (y in minY until maxY) {
            for (x in 2 until GRID_W - 2) {
                val start = y * GRID_W + x
                if (!isRed[start] || visited[start]) continue
                var head = 0
                var tail = 0
                queue[tail++] = start
                visited[start] = true

                var bx1 = x
                var bx2 = x
                var by1 = y
                var by2 = y
                var count = 0

                while (head < tail) {
                    val idx = queue[head++]
                    val cx = idx % GRID_W
                    val cy = idx / GRID_W
                    count++
                    if (cx < bx1) bx1 = cx
                    if (cx > bx2) bx2 = cx
                    if (cy < by1) by1 = cy
                    if (cy > by2) by2 = cy

                    val neighbors = intArrayOf(idx - 1, idx + 1, idx - GRID_W, idx + GRID_W)
                    for (n in neighbors) {
                        if (n in 0 until isRed.size && !visited[n] && isRed[n]) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                }

                if (count < 2 || count > 90) continue
                blobs.add(
                    LampBlob(
                        cx = ((bx1 + bx2) / 2f) / GRID_W,
                        cy = ((by1 + by2) / 2f) / GRID_H,
                        left = bx1.toFloat() / GRID_W,
                        top = by1.toFloat() / GRID_H,
                        right = (bx2 + 1).toFloat() / GRID_W,
                        bottom = (by2 + 1).toFloat() / GRID_H,
                        area = count,
                    )
                )
            }
        }

        val detections = mutableListOf<RawDetection>()
        val used = BooleanArray(blobs.size)
        val sorted = blobs.sortedBy { it.left }

        for (i in sorted.indices) {
            if (used[i]) continue
            val a = sorted[i]
            var bestPartner = -1
            var bestScore = Float.MAX_VALUE
            for (j in i + 1 until sorted.size) {
                if (used[j]) continue
                val b = sorted[j]
                val dx = b.cx - a.cx
                val dy = abs(b.cy - a.cy)
                if (dx !in 0.08f..0.46f || dy > 0.045f) continue
                val ratio = min(a.area, b.area).toFloat() / max(1, max(a.area, b.area))
                if (ratio < 0.30f) continue
                val score = dy * 4f + abs(1f - ratio)
                if (score < bestScore) {
                    bestScore = score
                    bestPartner = j
                }
            }
            if (bestPartner >= 0) {
                val b = sorted[bestPartner]
                used[i] = true
                used[bestPartner] = true
                val span = b.cx - a.cx
                val left = (min(a.left, b.left) - span * 0.16f).coerceIn(0f, 1f)
                val right = (max(a.right, b.right) + span * 0.16f).coerceIn(0f, 1f)
                val top = (min(a.top, b.top) - span * 0.48f).coerceIn(0f, 1f)
                val bottom = (max(a.bottom, b.bottom) + span * 0.25f).coerceIn(0f, 1f)
                val alignScore = (1f - (abs(a.cy - b.cy) / 0.05f)).coerceIn(0f, 1f)
                val conf = (0.42f + alignScore * 0.26f).coerceIn(0f, 0.72f)
                if (conf >= confidenceThreshold) {
                    detections.add(
                        RawDetection(
                            objectClass = "vehicle_rear_lamps",
                            signalState = SignalState.UNKNOWN,
                            confidence = conf,
                            box = NormalizedRect(left, top, right, bottom),
                            timestampMs = timestampMs,
                            category = DetectionCategory.VEHICLE,
                        )
                    )
                }
            }
        }

        return YoloPostProcessor.applyNms(detections, iouThreshold = 0.40f, maxDetections = 6)
    }
}
