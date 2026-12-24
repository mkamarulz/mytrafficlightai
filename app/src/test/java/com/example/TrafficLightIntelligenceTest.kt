package com.example

import com.example.ai.SignalTracker
import com.example.ai.YoloPostProcessor
import com.example.audio.AnnouncementGate
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AppLanguage
import com.example.domain.model.InferenceMode
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficLightIntelligenceTest {

    @Test
    fun `nms suppresses lower confidence overlapping boxes`() {
        val boxA = NormalizedRect(0.40f, 0.20f, 0.50f, 0.40f)
        val boxB = NormalizedRect(0.41f, 0.21f, 0.51f, 0.41f)
        val boxC = NormalizedRect(0.75f, 0.20f, 0.85f, 0.40f)

        val kept = YoloPostProcessor.applyNms(
            detections = listOf(
                RawDetection("red_light", SignalState.RED, 0.91f, boxA, 100L),
                RawDetection("amber_light", SignalState.AMBER, 0.74f, boxB, 100L),
                RawDetection("green_light", SignalState.GREEN, 0.82f, boxC, 100L),
            ),
            iouThreshold = 0.45f,
        )

        assertEquals(2, kept.size)
        assertEquals(SignalState.RED, kept[0].signalState)
        assertEquals(SignalState.GREEN, kept[1].signalState)
    }

    @Test
    fun `decodeOutput parses channels-first yolo tensor accurately`() {
        val numClasses = 12
        val numBoxes = 2
        val channels = 4 + numClasses
        val flat = FloatArray(channels * numBoxes)

        // Box 0: centered red_light (class index 1)
        flat[0 * numBoxes + 0] = 320f // cx
        flat[1 * numBoxes + 0] = 240f // cy
        flat[2 * numBoxes + 0] = 64f  // w
        flat[3 * numBoxes + 0] = 128f // h
        flat[(4 + 1) * numBoxes + 0] = 0.88f

        // Box 1: low confidence noise
        flat[(4 + 3) * numBoxes + 1] = 0.12f

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val decoded = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
        )

        assertEquals(1, decoded.size)
        assertEquals("red_light", decoded[0].objectClass)
        assertEquals(SignalState.RED, decoded[0].signalState)
        assertTrue(decoded[0].confidence > 0.85f)
    }

    @Test
    fun `tracker assigns persistent id and stabilizes signal across frames`() {
        val tracker = SignalTracker()
        val rect = NormalizedRect(0.45f, 0.22f, 0.55f, 0.36f)

        val r1 = tracker.update(
            listOf(RawDetection("red_light", SignalState.RED, 0.85f, rect, 100L)),
            fps = 15f, latencyMs = 20L, InferenceMode.YOLO26_ONNX, "CPU", 100L,
        )
        val r2 = tracker.update(
            listOf(RawDetection("red_light", SignalState.RED, 0.87f, rect, 200L)),
            fps = 15f, latencyMs = 20L, InferenceMode.YOLO26_ONNX, "CPU", 200L,
        )
        val r3 = tracker.update(
            listOf(RawDetection("amber_light", SignalState.AMBER, 0.52f, rect, 300L)),
            fps = 15f, latencyMs = 20L, InferenceMode.YOLO26_ONNX, "CPU", 300L,
        )

        assertEquals(r1.detections.first().trackingId, r2.detections.first().trackingId)
        assertEquals(r2.detections.first().trackingId, r3.detections.first().trackingId)
        assertEquals(SignalState.RED, r3.primaryState)
        assertFalse(r3.isUncertainScene)
    }

    @Test
    fun `tracker flags uncertainty on conflicting multi-lane signals`() {
        val tracker = SignalTracker()
        val leftLane = NormalizedRect(0.35f, 0.20f, 0.43f, 0.34f)
        val rightLane = NormalizedRect(0.57f, 0.20f, 0.65f, 0.34f)

        repeat(3) { i ->
            val t = (i + 1) * 100L
            tracker.update(
                listOf(
                    RawDetection("red_light", SignalState.RED, 0.86f, leftLane, t),
                    RawDetection("green_light", SignalState.GREEN, 0.86f, rightLane, t),
                ),
                fps = 12f, latencyMs = 30L, InferenceMode.YOLO26_ONNX, "CPU", t,
            )
        }
        val result = tracker.update(
            listOf(
                RawDetection("red_light", SignalState.RED, 0.86f, leftLane, 400L),
                RawDetection("green_light", SignalState.GREEN, 0.86f, rightLane, 400L),
            ),
            fps = 12f, latencyMs = 30L, InferenceMode.YOLO26_ONNX, "CPU", 400L,
        )

        assertTrue(result.isUncertainScene)
        assertEquals(SignalState.UNKNOWN, result.primaryState)
    }

    @Test
    fun `tracker ignores pedestrian crossing signals for primary vehicle state`() {
        val tracker = SignalTracker()
        val pedBox = NormalizedRect(0.46f, 0.30f, 0.54f, 0.42f)

        repeat(3) { i ->
            tracker.update(
                listOf(RawDetection("pedestrian_green", SignalState.GREEN, 0.90f, pedBox, i * 100L)),
                fps = 15f, latencyMs = 15L, InferenceMode.YOLO26_ONNX, "CPU", i * 100L,
            )
        }
        val result = tracker.update(
            listOf(RawDetection("pedestrian_green", SignalState.GREEN, 0.90f, pedBox, 400L)),
            fps = 15f, latencyMs = 15L, InferenceMode.YOLO26_ONNX, "CPU", 400L,
        )
        assertEquals(SignalState.UNKNOWN, result.primaryState)
    }

    @Test
    fun `announcement gate enforces cooldown and permits state change`() {
        val gate = AnnouncementGate()
        assertTrue(gate.shouldAnnounce(SignalState.RED, nowMs = 10_000L, cooldownMs = 6000L, voiceEnabled = true))
        assertFalse(gate.shouldAnnounce(SignalState.RED, nowMs = 12_000L, cooldownMs = 6000L, voiceEnabled = true))
        assertTrue(gate.shouldAnnounce(SignalState.RED, nowMs = 16_500L, cooldownMs = 6000L, voiceEnabled = true))
        assertTrue(gate.shouldAnnounce(SignalState.GREEN, nowMs = 19_000L, cooldownMs = 6000L, voiceEnabled = true))
        assertFalse(gate.shouldAnnounce(SignalState.RED, nowMs = 25_000L, cooldownMs = 6000L, voiceEnabled = false))
    }

    @Test
    fun `bilingual voice strings return exact English and Bahasa Melayu alerts`() {
        assertEquals(
            "Red traffic light detected. Stop safely.",
            AppStrings.voicePhrase(AppLanguage.ENGLISH, SignalState.RED),
        )
        assertEquals(
            "Lampu isyarat merah dikesan. Berhenti dengan selamat.",
            AppStrings.voicePhrase(AppLanguage.BAHASA_MELAYU, SignalState.RED),
        )
        assertEquals(
            "Lampu isyarat hijau dikesan. Teruskan perjalanan apabila selamat.",
            AppStrings.voicePhrase(AppLanguage.BAHASA_MELAYU, SignalState.GREEN),
        )
    }
}
