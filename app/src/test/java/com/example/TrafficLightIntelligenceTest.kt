package com.example

import com.example.ai.SignalTracker
import com.example.ai.YoloPostProcessor
import com.example.audio.AnnouncementGate
import com.example.data.map.OfflineMapManager
import com.example.data.map.OnlineMapResolver
import com.example.data.map.OnlineMapSource
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AgeGroup
import com.example.domain.model.AppLanguage
import com.example.domain.model.DetectionCategory
import com.example.domain.model.InferenceMode
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import com.example.domain.model.VehicleProximity
import com.example.domain.model.classifyAgeGroup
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
    fun `decodeOutput decodes YOLO26 end-to-end 1x300x6 COCO tensor accurately`() {
        val numBoxes = 300
        val flat = FloatArray(numBoxes * 6)

        // Row 0: person (COCO 0) in 640x640 pixel coords
        flat[0 * 6 + 0] = 100f // x1
        flat[0 * 6 + 1] = 200f // y1
        flat[0 * 6 + 2] = 180f // x2
        flat[0 * 6 + 3] = 440f // y2
        flat[0 * 6 + 4] = 0.89f // conf
        flat[0 * 6 + 5] = 0f // class_id = person

        // Row 1: car (COCO 2)
        flat[1 * 6 + 0] = 240f
        flat[1 * 6 + 1] = 300f
        flat[1 * 6 + 2] = 420f
        flat[1 * 6 + 3] = 480f
        flat[1 * 6 + 4] = 0.91f
        flat[1 * 6 + 5] = 2f

        // Row 2: traffic light (COCO 9)
        flat[2 * 6 + 0] = 300f
        flat[2 * 6 + 1] = 60f
        flat[2 * 6 + 2] = 340f
        flat[2 * 6 + 3] = 140f
        flat[2 * 6 + 4] = 0.83f
        flat[2 * 6 + 5] = 9f

        // Row 3: chair (COCO 56) -> unrelated, ignored
        flat[3 * 6 + 0] = 10f
        flat[3 * 6 + 1] = 300f
        flat[3 * 6 + 2] = 60f
        flat[3 * 6 + 3] = 390f
        flat[3 * 6 + 4] = 0.95f
        flat[3 * 6 + 5] = 56f

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val decoded = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, numBoxes.toLong(), 6),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = true,
            preferCoco80Labels = true,
        )

        assertEquals(3, decoded.size)
        assertEquals(setOf("pedestrian", "car", "traffic_light"), decoded.map { it.objectClass }.toSet())

        val car = decoded.first { it.objectClass == "car" }
        assertEquals(240f / 640f, car.box.left, 0.005f)
        assertEquals(420f / 640f, car.box.right, 0.005f)
        assertEquals(DetectionCategory.VEHICLE, car.category)

        val pedOnlyOff = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, numBoxes.toLong(), 6),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = false,
            preferCoco80Labels = true,
        )
        assertEquals(2, pedOnlyOff.size)
        assertFalse(pedOnlyOff.any { it.objectClass == "pedestrian" })
    }

    @Test
    fun `isCoco80Metadata distinguishes COCO-80 from custom Malaysian model metadata`() {
        val cocoNames = "{0: 'person', 1: 'bicycle', 2: 'car', 9: 'traffic light', 79: 'toothbrush'}"
        val customNames = "{0: 'traffic_light', 1: 'red_light', 2: 'amber_light', 3: 'green_light'}"
        assertTrue(YoloPostProcessor.isCoco80Metadata(cocoNames))
        assertFalse(YoloPostProcessor.isCoco80Metadata(customNames))
        assertFalse(YoloPostProcessor.isCoco80Metadata(null))
    }

    @Test
    fun `decodeOutput parses 20-class vehicle detections and respects includeVehicles flag`() {
        val numClasses = 20
        val numBoxes = 3
        val channels = 4 + numClasses
        val flat = FloatArray(channels * numBoxes)

        // Box 0: car (class index 12)
        flat[0 * numBoxes + 0] = 320f
        flat[1 * numBoxes + 0] = 420f
        flat[2 * numBoxes + 0] = 160f
        flat[3 * numBoxes + 0] = 140f
        flat[(4 + 12) * numBoxes + 0] = 0.90f

        // Box 1: motorcycle (class index 13)
        flat[0 * numBoxes + 1] = 140f
        flat[1 * numBoxes + 1] = 430f
        flat[2 * numBoxes + 1] = 70f
        flat[3 * numBoxes + 1] = 110f
        flat[(4 + 13) * numBoxes + 1] = 0.81f

        // Box 2: green_light (class index 3)
        flat[0 * numBoxes + 2] = 320f
        flat[1 * numBoxes + 2] = 140f
        flat[2 * numBoxes + 2] = 40f
        flat[3 * numBoxes + 2] = 80f
        flat[(4 + 3) * numBoxes + 2] = 0.86f

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val withVehicles = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
        )
        assertEquals(3, withVehicles.size)
        assertTrue(withVehicles.any { it.objectClass == "car" && it.category == DetectionCategory.VEHICLE })
        assertTrue(withVehicles.any { it.objectClass == "motorcycle" && it.category == DetectionCategory.VEHICLE })
        assertTrue(withVehicles.any { it.objectClass == "green_light" && it.category == DetectionCategory.TRAFFIC_SIGNAL })

        val withoutVehicles = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = false,
        )
        assertEquals(1, withoutVehicles.size)
        assertEquals("green_light", withoutVehicles[0].objectClass)
    }

    @Test
    fun `decodeOutput parses 21-class pedestrian detections and respects includePedestrians flag`() {
        val numClasses = 21
        val numBoxes = 3
        val channels = 4 + numClasses
        val flat = FloatArray(channels * numBoxes)

        // Box 0: pedestrian (class index 20)
        flat[0 * numBoxes + 0] = 300f
        flat[1 * numBoxes + 0] = 410f
        flat[2 * numBoxes + 0] = 70f
        flat[3 * numBoxes + 0] = 190f
        flat[(4 + 20) * numBoxes + 0] = 0.87f

        // Box 1: car (class index 12)
        flat[0 * numBoxes + 1] = 460f
        flat[1 * numBoxes + 1] = 420f
        flat[2 * numBoxes + 1] = 140f
        flat[3 * numBoxes + 1] = 120f
        flat[(4 + 12) * numBoxes + 1] = 0.85f

        // Box 2: red_light (class index 1)
        flat[0 * numBoxes + 2] = 320f
        flat[1 * numBoxes + 2] = 140f
        flat[2 * numBoxes + 2] = 40f
        flat[3 * numBoxes + 2] = 80f
        flat[(4 + 1) * numBoxes + 2] = 0.90f

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val all = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = true,
        )
        assertEquals(3, all.size)
        assertTrue(all.any { it.objectClass == "pedestrian" && it.category == DetectionCategory.PEDESTRIAN })

        val noPed = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = false,
        )
        assertEquals(2, noPed.size)
        assertFalse(noPed.any { it.category == DetectionCategory.PEDESTRIAN })
    }

    @Test
    fun `decodeOutput maps COCO-80 pedestrian vehicle and traffic light classes and ignores unrelated classes`() {
        val numClasses = 80
        val numBoxes = 5
        val channels = 4 + numClasses
        val flat = FloatArray(channels * numBoxes)

        // Box 0: COCO class 2 -> car
        flat[0 * numBoxes + 0] = 320f
        flat[1 * numBoxes + 0] = 420f
        flat[2 * numBoxes + 0] = 160f
        flat[3 * numBoxes + 0] = 130f
        flat[(4 + 2) * numBoxes + 0] = 0.89f

        // Box 1: COCO class 3 -> motorcycle
        flat[0 * numBoxes + 1] = 120f
        flat[1 * numBoxes + 1] = 430f
        flat[2 * numBoxes + 1] = 60f
        flat[3 * numBoxes + 1] = 100f
        flat[(4 + 3) * numBoxes + 1] = 0.78f

        // Box 2: COCO class 9 -> traffic_light
        flat[0 * numBoxes + 2] = 320f
        flat[1 * numBoxes + 2] = 120f
        flat[2 * numBoxes + 2] = 42f
        flat[3 * numBoxes + 2] = 84f
        flat[(4 + 9) * numBoxes + 2] = 0.84f

        // Box 3: COCO class 0 -> pedestrian
        flat[0 * numBoxes + 3] = 520f
        flat[1 * numBoxes + 3] = 380f
        flat[2 * numBoxes + 3] = 54f
        flat[3 * numBoxes + 3] = 140f
        flat[(4 + 0) * numBoxes + 3] = 0.92f

        // Box 4: COCO class 56 -> chair (unrelated, should be skipped)
        flat[0 * numBoxes + 4] = 80f
        flat[1 * numBoxes + 4] = 360f
        flat[2 * numBoxes + 4] = 50f
        flat[3 * numBoxes + 4] = 60f
        flat[(4 + 56) * numBoxes + 4] = 0.95f

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val decoded = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = true,
        )

        assertEquals(4, decoded.size)
        val classes = decoded.map { it.objectClass }.toSet()
        assertEquals(setOf("car", "motorcycle", "traffic_light", "pedestrian"), classes)
    }

    @Test
    fun `applyCategoryNms keeps overlapping signal vehicle and pedestrian boxes`() {
        val sharedBox = NormalizedRect(0.40f, 0.30f, 0.55f, 0.50f)
        val kept = YoloPostProcessor.applyCategoryNms(
            detections = listOf(
                RawDetection("car", SignalState.UNKNOWN, 0.91f, sharedBox, 100L, DetectionCategory.VEHICLE),
                RawDetection("red_light", SignalState.RED, 0.82f, sharedBox, 100L, DetectionCategory.TRAFFIC_SIGNAL),
                RawDetection("pedestrian", SignalState.UNKNOWN, 0.88f, sharedBox, 100L, DetectionCategory.PEDESTRIAN),
                RawDetection("bus", SignalState.UNKNOWN, 0.70f, sharedBox, 100L, DetectionCategory.VEHICLE),
            ),
            iouThreshold = 0.45f,
        )

        assertEquals(3, kept.size)
        assertTrue(kept.any { it.objectClass == "car" })
        assertTrue(kept.any { it.objectClass == "red_light" })
        assertTrue(kept.any { it.objectClass == "pedestrian" })
    }

    @Test
    fun `tracker isolates pedestrians from signal state and drops when disabled`() {
        val tracker = SignalTracker()
        val closePed = NormalizedRect(0.42f, 0.48f, 0.58f, 0.80f) // height 0.32, centered
        val farPed = NormalizedRect(0.05f, 0.45f, 0.11f, 0.56f)   // height 0.11, far left

        val res = tracker.update(
            rawDetections = listOf(
                RawDetection("pedestrian", SignalState.UNKNOWN, 0.89f, closePed, 100L, DetectionCategory.PEDESTRIAN),
                RawDetection("pedestrian", SignalState.UNKNOWN, 0.76f, farPed, 100L, DetectionCategory.PEDESTRIAN),
            ),
            fps = 15f,
            latencyMs = 22L,
            inferenceMode = InferenceMode.YOLO26_ONNX,
            runtimeBackend = "CPU",
            timestampMs = 100L,
            vehicleDetectionEnabled = true,
            pedestrianDetectionEnabled = true,
        )

        assertEquals(SignalState.UNKNOWN, res.primaryState)
        assertFalse(res.isUncertainScene)
        assertEquals(0, res.vehicleCount)
        assertEquals(2, res.pedestrianCount)
        assertTrue(res.pedestrianCloseAhead)

        val disabledRes = tracker.update(
            rawDetections = listOf(
                RawDetection("pedestrian", SignalState.UNKNOWN, 0.89f, closePed, 200L, DetectionCategory.PEDESTRIAN),
            ),
            fps = 15f,
            latencyMs = 20L,
            inferenceMode = InferenceMode.YOLO26_ONNX,
            runtimeBackend = "CPU",
            timestampMs = 200L,
            vehicleDetectionEnabled = true,
            pedestrianDetectionEnabled = false,
        )
        assertEquals(0, disabledRes.pedestrianCount)
        assertFalse(disabledRes.pedestrianCloseAhead)
        assertTrue(disabledRes.detections.isEmpty())
    }

    @Test
    fun `offline map manager validates extensions zip paths and filenames`() {
        assertTrue(OfflineMapManager.isSupportedExtension("kuala_lumpur.mbtiles"))
        assertTrue(OfflineMapManager.isSupportedExtension("penang.SQLITE"))
        assertTrue(OfflineMapManager.isSupportedExtension("johor_osm.zip"))
        assertTrue(OfflineMapManager.isSupportedExtension("malaysia.gemf"))
        assertFalse(OfflineMapManager.isSupportedExtension("notes.pdf"))
        assertFalse(OfflineMapManager.isSupportedExtension("model.onnx"))

        assertTrue(OfflineMapManager.isValidZipEntryPath("Mapnik/14/12800/8050.png"))
        assertFalse(OfflineMapManager.isValidZipEntryPath("../evil/14/0/0.png"))
        assertFalse(OfflineMapManager.isValidZipEntryPath("/etc/passwd"))
        assertEquals("kl_map_v1.mbtiles", OfflineMapManager.sanitizeArchiveName("kl map/v1.mbtiles"))
        assertEquals("1.5 MB", OfflineMapManager.formatFileSize((1.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun `tracker isolates vehicles from signal state and flags close lead vehicle`() {
        val tracker = SignalTracker()
        val closeCar = NormalizedRect(0.36f, 0.48f, 0.64f, 0.78f) // height 0.30, centered
        val farMoto = NormalizedRect(0.12f, 0.50f, 0.18f, 0.58f)  // height 0.08, left side

        val res = tracker.update(
            rawDetections = listOf(
                RawDetection("car", SignalState.UNKNOWN, 0.88f, closeCar, 100L, DetectionCategory.VEHICLE),
                RawDetection("motorcycle", SignalState.UNKNOWN, 0.79f, farMoto, 100L, DetectionCategory.VEHICLE),
            ),
            fps = 15f,
            latencyMs = 24L,
            inferenceMode = InferenceMode.YOLO26_ONNX,
            runtimeBackend = "CPU",
            timestampMs = 100L,
            vehicleDetectionEnabled = true,
        )

        assertEquals(SignalState.UNKNOWN, res.primaryState)
        assertFalse(res.isUncertainScene)
        assertEquals(2, res.vehicleCount)
        assertEquals(1, res.vehicleCountsByClass["car"])
        assertEquals(1, res.vehicleCountsByClass["motorcycle"])
        assertTrue(res.leadVehicleClose)

        val carTrack = res.detections.first { it.objectClass == "car" }
        val motoTrack = res.detections.first { it.objectClass == "motorcycle" }
        assertEquals(VehicleProximity.CLOSE, carTrack.proximity)
        assertTrue(carTrack.isInPath)
        assertEquals(VehicleProximity.FAR, motoTrack.proximity)
        assertFalse(motoTrack.isInPath)

        // Disabling vehicle detection immediately drops existing vehicle tracks
        val disabledRes = tracker.update(
            rawDetections = listOf(
                RawDetection("car", SignalState.UNKNOWN, 0.88f, closeCar, 200L, DetectionCategory.VEHICLE),
            ),
            fps = 15f,
            latencyMs = 20L,
            inferenceMode = InferenceMode.YOLO26_ONNX,
            runtimeBackend = "CPU",
            timestampMs = 200L,
            vehicleDetectionEnabled = false,
        )
        assertEquals(0, disabledRes.vehicleCount)
        assertTrue(disabledRes.detections.isEmpty())
        assertFalse(disabledRes.leadVehicleClose)
    }

    @Test
    fun `estimateRelativeProximity classifies close medium and far footprints`() {
        val tracker = SignalTracker()
        assertEquals(VehicleProximity.CLOSE, tracker.estimateRelativeProximity(NormalizedRect(0.30f, 0.50f, 0.60f, 0.76f)))
        assertEquals(VehicleProximity.MEDIUM, tracker.estimateRelativeProximity(NormalizedRect(0.35f, 0.50f, 0.51f, 0.65f)))
        assertEquals(VehicleProximity.FAR, tracker.estimateRelativeProximity(NormalizedRect(0.45f, 0.50f, 0.51f, 0.57f)))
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

    @Test
    fun `decodeOutput parses 27-class road signs and respects includeRoadSigns flag`() {
        val numClasses = 27
        val numBoxes = 3
        val channels = 4 + numClasses
        val flat = FloatArray(channels * numBoxes)

        // Box 0: stop_sign (class index 21)
        flat[0 * numBoxes + 0] = 500f
        flat[1 * numBoxes + 0] = 260f
        flat[2 * numBoxes + 0] = 60f
        flat[3 * numBoxes + 0] = 60f
        flat[(4 + 21) * numBoxes + 0] = 0.88f

        // Box 1: speed_limit_sign (class index 22)
        flat[0 * numBoxes + 1] = 120f
        flat[1 * numBoxes + 1] = 240f
        flat[2 * numBoxes + 1] = 55f
        flat[3 * numBoxes + 1] = 55f
        flat[(4 + 22) * numBoxes + 1] = 0.82f

        // Box 2: red_light (class index 1)
        flat[0 * numBoxes + 2] = 320f
        flat[1 * numBoxes + 2] = 140f
        flat[2 * numBoxes + 2] = 40f
        flat[3 * numBoxes + 2] = 80f
        flat[(4 + 1) * numBoxes + 2] = 0.91f

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val all = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = true,
            includeRoadSigns = true,
        )
        assertEquals(3, all.size)
        assertTrue(all.any { it.objectClass == "stop_sign" && it.category == DetectionCategory.ROAD_SIGN })
        assertTrue(all.any { it.objectClass == "speed_limit_sign" && it.category == DetectionCategory.ROAD_SIGN })

        val noSigns = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, channels.toLong(), numBoxes.toLong()),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            includeVehicles = true,
            includePedestrians = true,
            includeRoadSigns = false,
        )
        assertEquals(1, noSigns.size)
        assertEquals("red_light", noSigns[0].objectClass)
    }

    @Test
    fun `decodeOutput maps COCO-80 end-to-end class 11 to stop_sign`() {
        val numBoxes = 300
        val flat = FloatArray(numBoxes * 6)
        flat[0 * 6 + 0] = 420f
        flat[0 * 6 + 1] = 180f
        flat[0 * 6 + 2] = 490f
        flat[0 * 6 + 3] = 250f
        flat[0 * 6 + 4] = 0.87f
        flat[0 * 6 + 5] = 11f // COCO stop sign

        val letterbox = YoloPostProcessor.computeLetterbox(640, 640, 640)
        val decoded = YoloPostProcessor.decodeOutput(
            flatOutput = flat,
            shape = longArrayOf(1, numBoxes.toLong(), 6),
            letterbox = letterbox,
            confidenceThreshold = 0.45f,
            nmsIouThreshold = 0.45f,
            preferCoco80Labels = true,
        )
        assertEquals(1, decoded.size)
        assertEquals("stop_sign", decoded[0].objectClass)
        assertEquals(DetectionCategory.ROAD_SIGN, decoded[0].category)
    }

    @Test
    fun `applyCategoryNms keeps overlapping signal vehicle pedestrian and road sign boxes`() {
        val sharedBox = NormalizedRect(0.40f, 0.30f, 0.55f, 0.50f)
        val kept = YoloPostProcessor.applyCategoryNms(
            detections = listOf(
                RawDetection("car", SignalState.UNKNOWN, 0.91f, sharedBox, 100L, DetectionCategory.VEHICLE),
                RawDetection("red_light", SignalState.RED, 0.82f, sharedBox, 100L, DetectionCategory.TRAFFIC_SIGNAL),
                RawDetection("pedestrian", SignalState.UNKNOWN, 0.88f, sharedBox, 100L, DetectionCategory.PEDESTRIAN),
                RawDetection("stop_sign", SignalState.UNKNOWN, 0.85f, sharedBox, 100L, DetectionCategory.ROAD_SIGN),
                RawDetection("give_way_sign", SignalState.UNKNOWN, 0.62f, sharedBox, 100L, DetectionCategory.ROAD_SIGN),
            ),
            iouThreshold = 0.45f,
        )
        assertEquals(4, kept.size)
        assertTrue(kept.any { it.objectClass == "stop_sign" })
        assertFalse(kept.any { it.objectClass == "give_way_sign" })
    }

    @Test
    fun `tracker isolates road signs from primary signal state and uncertainty`() {
        val tracker = SignalTracker()
        val signBox = NormalizedRect(0.75f, 0.25f, 0.85f, 0.38f)

        val res = tracker.update(
            rawDetections = listOf(
                RawDetection("stop_sign", SignalState.UNKNOWN, 0.90f, signBox, 100L, DetectionCategory.ROAD_SIGN),
            ),
            fps = 15f,
            latencyMs = 18L,
            inferenceMode = InferenceMode.YOLO26_ONNX,
            runtimeBackend = "CPU",
            timestampMs = 100L,
            roadSignDetectionEnabled = true,
        )
        assertEquals(SignalState.UNKNOWN, res.primaryState)
        assertFalse(res.isUncertainScene)
        assertEquals(1, res.roadSignCount)
        assertEquals(1, res.roadSignCountsByClass["stop sign"])

        val disabled = tracker.update(
            rawDetections = listOf(
                RawDetection("stop_sign", SignalState.UNKNOWN, 0.90f, signBox, 200L, DetectionCategory.ROAD_SIGN),
            ),
            fps = 15f,
            latencyMs = 18L,
            inferenceMode = InferenceMode.YOLO26_ONNX,
            runtimeBackend = "CPU",
            timestampMs = 200L,
            roadSignDetectionEnabled = false,
        )
        assertEquals(0, disabled.roadSignCount)
        assertTrue(disabled.detections.isEmpty())
    }

    @Test
    fun `classifyAgeGroup maps estimated age cleanly into child adult and unknown`() {
        assertEquals(AgeGroup.CHILD, classifyAgeGroup(5.4f))
        assertEquals(AgeGroup.CHILD, classifyAgeGroup(17.9f))
        assertEquals(AgeGroup.ADULT, classifyAgeGroup(18.0f))
        assertEquals(AgeGroup.ADULT, classifyAgeGroup(42.3f))
        assertEquals(AgeGroup.UNKNOWN, classifyAgeGroup(Float.NaN))
        assertEquals(AgeGroup.UNKNOWN, classifyAgeGroup(-1f))
        assertEquals(AgeGroup.UNKNOWN, classifyAgeGroup(150f))
    }

    @Test
    fun `offline map tile coordinate math round-trips through OSMDroid sqlite keys`() {
        val kl = OfflineMapManager.latLonToTile(3.1390, 101.6869, 14)
        assertEquals(14, kl.zoom)
        assertTrue(kl.x in 12800..12850)
        assertTrue(kl.y in 8030..8060)

        for (zoom in listOf(0, 1, 8, 12, 14, 15, 18)) {
            val orig = OfflineMapManager.latLonToTile(3.1390, 101.6869, zoom)
            val key = OfflineMapManager.sqliteTileKey(orig.zoom, orig.x, orig.y)
            val decoded = OfflineMapManager.decodeSqliteTileKey(key)
            assertEquals(orig, decoded)
        }

        val (lat, lon) = OfflineMapManager.tileCenterLatLon(kl)
        assertEquals(3.1390, lat, 0.05)
        assertEquals(101.6869, lon, 0.05)

        assertTrue(OfflineMapManager.isLegacyAutoArchiveName("malaysia_local_auto.sqlite"))
        assertTrue(OfflineMapManager.isLegacyAutoArchiveName("malaysia_local_auto_v2.sqlite"))
        assertFalse(OfflineMapManager.isLegacyAutoArchiveName("viewed_osm_cache.sqlite"))
    }

    @Test
    fun `sqliteTileKey matches OSMDroid DatabaseFileArchive formula without overflow`() {
        for (zoom in 12..15) {
            val coord = OfflineMapManager.latLonToTile(3.1390, 101.6869, zoom)
            val key = OfflineMapManager.sqliteTileKey(coord.zoom, coord.x, coord.y)
            val z = coord.zoom.toLong()
            val expected = ((z shl coord.zoom) + coord.x.toLong() shl coord.zoom) + coord.y.toLong()
            assertEquals(expected, key)
            assertTrue("Key at zoom $zoom must stay positive and valid", OfflineMapManager.isValidOsmdroidSqliteKey(key))
        }
        // Specific known zero tile at zoom 0 and zoom 1
        assertEquals(0L, OfflineMapManager.sqliteTileKey(0, 0, 0))
        assertEquals(6L, OfflineMapManager.sqliteTileKey(1, 1, 0))
    }

    @Test
    fun `isValidOsmdroidSqliteKey rejects legacy MapTileIndex encoded keys and negatives`() {
        val legacyZoom14Key = (14L shl 58) + (12819L shl 29) + 8047L
        assertFalse(OfflineMapManager.isValidOsmdroidSqliteKey(legacyZoom14Key))
        assertFalse(OfflineMapManager.isValidOsmdroidSqliteKey(-1L))
        assertTrue(OfflineMapManager.isValidOsmdroidSqliteKey(OfflineMapManager.sqliteTileKey(15, 25638, 16094)))
    }

    @Test
    fun `isValidImageTile accepts PNG JPEG WebP headers and rejects HTML error pages`() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        )
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
            0, 1, 1, 0, 0, 1,
        )
        val webp = "RIFF\u0020\u0000\u0000\u0000WEBPVP8 1234".toByteArray(Charsets.US_ASCII)
        val htmlError = "<!DOCTYPE html><html><body>403 Forbidden</body></html>".toByteArray(Charsets.UTF_8)
        val tooShort = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)

        assertTrue(OfflineMapManager.isValidImageTile(png))
        assertTrue(OfflineMapManager.isValidImageTile(jpeg))
        assertTrue(OfflineMapManager.isValidImageTile(webp))
        assertFalse(OfflineMapManager.isValidImageTile(htmlError))
        assertFalse(OfflineMapManager.isValidImageTile(tooShort))
    }

    @Test
    fun `online map sources use HTTPS trailing slashes and valid health status classification`() {
        assertTrue(OnlineMapSource.entries.size >= 6)
        for (source in OnlineMapSource.entries) {
            assertTrue(source.baseUrls.isNotEmpty())
            assertTrue(source.minZoom in 0..source.maxZoom)
            assertTrue(source.attribution.contains("OpenStreetMap"))
            for (url in source.baseUrls) {
                assertTrue("URL must be HTTPS: $url", url.startsWith("https://"))
                assertTrue("URL must end with slash: $url", url.endsWith("/"))
            }
            assertTrue(source.probeUrl().endsWith("/0/0/0${source.tileExtension}"))
        }

        // Verify Esri ArcGIS {z}/{y}/{x} ordering vs OSM {z}/{x}/{y} ordering
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/14/8047/12819",
            OnlineMapSource.ESRI_STREET.tileUrl(zoom = 14, x = 12819, y = 8047),
        )
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/14/8047/12819",
            OnlineMapSource.ESRI_TOPO.tileUrl(zoom = 14, x = 12819, y = 8047),
        )
        assertEquals(
            "https://tile.openstreetmap.org/14/12819/8047.png",
            OnlineMapSource.OSM_STANDARD.tileUrl(zoom = 14, x = 12819, y = 8047),
        )

        assertEquals(OnlineMapSource.ESRI_STREET, OnlineMapSource.byId("esri_street"))
        assertEquals(OnlineMapSource.ESRI_TOPO, OnlineMapSource.byId("esri_topo"))
        assertEquals(OnlineMapSource.OSM_DE, OnlineMapSource.byId("osm_de"))
        assertEquals(OnlineMapSource.ESRI_STREET, OnlineMapSource.byId("nonexistent"))
        assertEquals(OnlineMapSource.ESRI_TOPO, OnlineMapSource.nextAfter(OnlineMapSource.ESRI_STREET))

        assertTrue(OnlineMapResolver.isHttpStatusHealthy(200))
        assertTrue(OnlineMapResolver.isHttpStatusHealthy(304))
        assertTrue(OnlineMapResolver.isHttpStatusHealthy(405))
        assertFalse(OnlineMapResolver.isHttpStatusHealthy(403))
        assertFalse(OnlineMapResolver.isHttpStatusHealthy(429))
        assertFalse(OnlineMapResolver.isHttpStatusHealthy(500))
        assertFalse(OnlineMapResolver.isHttpStatusHealthy(0))
    }

    @Test
    fun `isProbeResponseImage detects HTML error pages and accepts valid image headers`() {
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val htmlHeader = "<!DOCTYPE html>".toByteArray(Charsets.US_ASCII)

        assertTrue(OnlineMapResolver.isProbeResponseImage(200, "image/png", pngHeader))
        assertTrue(OnlineMapResolver.isProbeResponseImage(200, "image/jpeg", jpegHeader))
        assertTrue(OnlineMapResolver.isProbeResponseImage(206, "application/octet-stream", pngHeader))
        assertTrue(OnlineMapResolver.isProbeResponseImage(200, "application/octet-stream", jpegHeader))
        assertTrue(OnlineMapResolver.isProbeResponseImage(304, null, ByteArray(0)))
        assertFalse(OnlineMapResolver.isProbeResponseImage(200, "text/html", htmlHeader))
        assertFalse(OnlineMapResolver.isProbeResponseImage(403, "image/png", pngHeader))

        assertTrue(OnlineMapResolver.retryDelayMs(0) < OnlineMapResolver.retryDelayMs(1))
        assertTrue(OnlineMapResolver.retryDelayMs(1) < OnlineMapResolver.retryDelayMs(2))
        assertTrue(OnlineMapResolver.retryDelayMs(2) < OnlineMapResolver.retryDelayMs(3))
    }

    @Test
    fun `validateArchiveUrl enforces HTTPS supported extensions and blocks OSM scraping`() {
        assertEquals(null, OfflineMapManager.validateArchiveUrl("https://example.org/maps/malaysia.mbtiles"))
        assertEquals(null, OfflineMapManager.validateArchiveUrl("https://example.org/maps/kl.sqlite"))
        assertTrue(OfflineMapManager.validateArchiveUrl("") != null)
        assertTrue(OfflineMapManager.validateArchiveUrl("http://example.org/malaysia.mbtiles") != null)
        assertTrue(OfflineMapManager.validateArchiveUrl("https://tile.openstreetmap.org/14/1/1.png") != null)
        assertTrue(OfflineMapManager.validateArchiveUrl("https://example.org/notes.pdf") != null)
    }
}

