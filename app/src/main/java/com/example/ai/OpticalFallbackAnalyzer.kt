package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight on-device optical signal analyzer used ONLY as a transparent fallback
 * when the user has not yet imported a trained YOLO26 `.onnx` model.
 *
 * Scans the upper road scene (ignoring bottom 28% where brake lights/hood reflections sit),
 * clusters bright saturated red, amber, and green lamp regions using HSV thresholds, and
 * rejects overly wide/flat strips (such as billboards or tail-light bars).
 */
object OpticalFallbackAnalyzer {

    private const val GRID_W = 96
    private const val GRID_H = 72

    fun analyze(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        timestampMs: Long = System.currentTimeMillis(),
    ): List<RawDetection> {
        val scaled = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, true)
        val pixels = IntArray(GRID_W * GRID_H)
        scaled.getPixels(pixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        if (scaled !== bitmap) scaled.recycle()

        // Classify upper 72% of frame to reduce car brake-light false positives
        val maxY = (GRID_H * 0.72f).toInt()
        val labelMap = IntArray(GRID_W * GRID_H) // 0=none, 1=red, 2=amber, 3=green
        val hsv = FloatArray(3)

        for (y in 2 until maxY) {
            for (x in 2 until GRID_W - 2) {
                val p = pixels[y * GRID_W + x]
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                // Require strong emitter luminance
                if (max(r, max(g, b)) < 175) continue
                Color.RGBToHSV(r, g, b, hsv)
                val hue = hsv[0]
                val sat = hsv[1]
                val valB = hsv[2]
                if (valB < 0.70f || sat < 0.52f) continue

                val code = when {
                    (hue <= 16f || hue >= 340f) && r > g + 50 && r > b + 40 -> 1 // RED
                    hue in 26f..56f && r > 180 && g > 140 && b < 120 -> 2 // AMBER
                    hue in 95f..170f && g > r + 20 && g > 150 -> 3 // GREEN
                    else -> 0
                }
                labelMap[y * GRID_W + x] = code
            }
        }

        // Connected-component flood fill for compact glowing lamps
        val visited = BooleanArray(GRID_W * GRID_H)
        val raw = mutableListOf<RawDetection>()
        val queue = IntArray(GRID_W * GRID_H)

        for (y in 2 until maxY) {
            for (x in 2 until GRID_W - 2) {
                val startIdx = y * GRID_W + x
                val code = labelMap[startIdx]
                if (code == 0 || visited[startIdx]) continue

                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                var minX = x
                var maxX = x
                var minY = y
                var maxYBox = y
                var count = 0

                while (head < tail) {
                    val idx = queue[head++]
                    val cx = idx % GRID_W
                    val cy = idx / GRID_W
                    count++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxYBox) maxYBox = cy

                    val neighbors = intArrayOf(idx - 1, idx + 1, idx - GRID_W, idx + GRID_W)
                    for (n in neighbors) {
                        if (n in 0 until labelMap.size && !visited[n] && labelMap[n] == code) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                }

                val bw = (maxX - minX + 1).toFloat()
                val bh = (maxYBox - minY + 1).toFloat()
                val aspect = bw / max(1f, bh)
                val fillRatio = count.toFloat() / max(1f, bw * bh)

                // Reject tiny noise specks, massive bright sky patches, and flat LED strips
                if (count < 4 || count > 260) continue
                if (aspect < 0.42f || aspect > 2.1f) continue
                if (fillRatio < 0.35f) continue

                val state = when (code) {
                    1 -> SignalState.RED
                    2 -> SignalState.AMBER
                    3 -> SignalState.GREEN
                    else -> SignalState.UNKNOWN
                }
                val objectClass = when (state) {
                    SignalState.RED -> "red_light"
                    SignalState.AMBER -> "amber_light"
                    SignalState.GREEN -> "green_light"
                    SignalState.UNKNOWN -> "traffic_light"
                }

                // Estimate confidence conservatively based on circularity & compactness
                val compactness = (1f - kotlin.math.abs(1f - aspect).coerceAtMost(0.8f))
                val areaScore = min(1f, count / 18f)
                val confidence = (0.35f + compactness * 0.30f + fillRatio * 0.20f + areaScore * 0.12f)
                    .coerceIn(0f, 0.89f)

                if (confidence < confidenceThreshold) continue

                // Expand box slightly to resemble a signal lamp housing region
                val padX = bw * 0.45f
                val padY = bh * 0.65f
                val rect = NormalizedRect(
                    left = ((minX - padX) / GRID_W).coerceIn(0f, 1f),
                    top = ((minY - padY) / GRID_H).coerceIn(0f, 1f),
                    right = ((maxX + 1 + padX) / GRID_W).coerceIn(0f, 1f),
                    bottom = ((maxYBox + 1 + padY) / GRID_H).coerceIn(0f, 1f),
                )
                raw.add(RawDetection(objectClass, state, confidence, rect, timestampMs))
            }
        }

        return YoloPostProcessor.applyNms(raw, iouThreshold = 0.40f, maxDetections = 8)
    }
}
