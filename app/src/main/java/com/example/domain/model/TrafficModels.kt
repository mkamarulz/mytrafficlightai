package com.example.domain.model

/**
 * Core traffic signal states recognized on Malaysian roads.
 */
enum class SignalState(val code: String) {
    RED("RED"),
    AMBER("AMBER"),
    GREEN("GREEN"),
    UNKNOWN("UNKNOWN");

    companion object {
        fun fromCode(code: String): SignalState =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * High-level object category separating road vehicles from traffic signal logic.
 */
enum class DetectionCategory {
    TRAFFIC_SIGNAL,
    PEDESTRIAN_SIGNAL,
    VEHICLE,
    PEDESTRIAN,
    ROAD_SIGN,
    INFRASTRUCTURE,
}

/**
 * Estimated age group from on-device face age estimation model (not biometric identification).
 */
enum class AgeGroup(val label: String) {
    CHILD("CHILD"),
    ADULT("ADULT"),
    UNKNOWN("UNKNOWN"),
}

/**
 * Pure Kotlin helper for mapping numeric estimated age to Child vs Adult group.
 */
fun classifyAgeGroup(estimatedAge: Float): AgeGroup {
    if (estimatedAge.isNaN() || estimatedAge.isInfinite() || estimatedAge < 0f || estimatedAge > 120f) {
        return AgeGroup.UNKNOWN
    }
    return if (estimatedAge < 18f) AgeGroup.CHILD else AgeGroup.ADULT
}

/**
 * Relative visual proximity estimate derived from bounding-box geometry.
 * Not a calibrated LiDAR/radar metric distance.
 */
enum class VehicleProximity(val label: String) {
    CLOSE("CLOSE"),
    MEDIUM("MID"),
    FAR("FAR"),
}

/**
 * Supported YOLO26 custom classes aligned with Malaysian traffic light and vehicle datasets.
 * Indices 0..11 remain unchanged for backward compatibility with 12-class signal-only models.
 */
object YoloClassLabels {
    val LABELS: List<String> = listOf(
        // 0..11: Traffic signals & infrastructure
        "traffic_light",
        "red_light",
        "amber_light",
        "green_light",
        "red_arrow",
        "amber_arrow",
        "green_arrow",
        "pedestrian_red",
        "pedestrian_green",
        "countdown_timer",
        "traffic_light_pole",
        "traffic_light_off",
        // 12..19: Malaysian road vehicles
        "car",
        "motorcycle",
        "bus",
        "truck",
        "van",
        "lorry",
        "bicycle",
        "ambulance",
        // 20: Vulnerable road users
        "pedestrian",
        // 21..26: Malaysian road signs
        "stop_sign",
        "speed_limit_sign",
        "warning_sign",
        "give_way_sign",
        "no_entry_sign",
        "crosswalk_sign",
    )

    val VEHICLE_CLASSES: Set<String> = setOf(
        "car",
        "motorcycle",
        "motorbike",
        "bus",
        "truck",
        "van",
        "lorry",
        "bicycle",
        "ambulance",
        "vehicle_rear_lamps",
    )

    val PEDESTRIAN_CLASSES: Set<String> = setOf(
        "pedestrian",
        "person",
    )

    val ROAD_SIGN_CLASSES: Set<String> = setOf(
        "stop_sign",
        "stop sign",
        "speed_limit_sign",
        "warning_sign",
        "give_way_sign",
        "no_entry_sign",
        "crosswalk_sign",
    )

    /**
     * Standard 80-class COCO label subset mapped directly when a user imports
     * a stock pretrained YOLO/ONNX model (e.g. yolo11n.onnx / yolo26n.onnx).
     */
    val COCO_80_RELEVANT_LABELS: Map<Int, String> = mapOf(
        0 to "pedestrian",
        1 to "bicycle",
        2 to "car",
        3 to "motorcycle",
        5 to "bus",
        7 to "truck",
        9 to "traffic_light",
        11 to "stop_sign",
    )

    fun stateForClass(label: String): SignalState = when (label.lowercase()) {
        "red_light", "red_arrow", "pedestrian_red" -> SignalState.RED
        "amber_light", "yellow_light", "amber_arrow", "yellow_arrow" -> SignalState.AMBER
        "green_light", "green_arrow", "pedestrian_green" -> SignalState.GREEN
        else -> SignalState.UNKNOWN
    }

    fun categoryForClass(label: String): DetectionCategory {
        val lower = label.lowercase()
        return when {
            lower in PEDESTRIAN_CLASSES -> DetectionCategory.PEDESTRIAN
            lower in ROAD_SIGN_CLASSES -> DetectionCategory.ROAD_SIGN
            lower in VEHICLE_CLASSES -> DetectionCategory.VEHICLE
            lower.startsWith("pedestrian_") -> DetectionCategory.PEDESTRIAN_SIGNAL
            lower == "traffic_light_pole" || lower == "countdown_timer" -> DetectionCategory.INFRASTRUCTURE
            else -> DetectionCategory.TRAFFIC_SIGNAL
        }
    }

    fun isVehicle(label: String): Boolean = categoryForClass(label) == DetectionCategory.VEHICLE

    fun isPedestrian(label: String): Boolean = categoryForClass(label) == DetectionCategory.PEDESTRIAN

    fun isRoadSign(label: String): Boolean = categoryForClass(label) == DetectionCategory.ROAD_SIGN

    fun isRoadUser(label: String): Boolean {
        val cat = categoryForClass(label)
        return cat == DetectionCategory.VEHICLE || cat == DetectionCategory.PEDESTRIAN
    }

    fun isVehicleControllingSignal(label: String): Boolean =
        categoryForClass(label) == DetectionCategory.TRAFFIC_SIGNAL

    fun displayLabel(objectClass: String): String = when (objectClass.lowercase()) {
        "vehicle_rear_lamps" -> "vehicle (lamps)"
        "motorbike" -> "motorcycle"
        "person" -> "pedestrian"
        "stop sign" -> "stop sign"
        else -> objectClass.replace("_", " ")
    }
}

/**
 * Normalized bounding box coordinates in [0f..1f] image space.
 */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val area: Float get() = width * height

    fun toStorageString(): String = "%.4f,%.4f,%.4f,%.4f".format(left, top, right, bottom)

    fun iou(other: NormalizedRect): Float {
        val interLeft = maxOf(left, other.left)
        val interTop = maxOf(top, other.top)
        val interRight = minOf(right, other.right)
        val interBottom = minOf(bottom, other.bottom)
        val interW = (interRight - interLeft).coerceAtLeast(0f)
        val interH = (interBottom - interTop).coerceAtLeast(0f)
        val interArea = interW * interH
        val union = area + other.area - interArea
        return if (union <= 0f) 0f else interArea / union
    }
}

enum class InferenceMode(val displayName: String) {
    YOLO26_ONNX("YOLO26 ONNX"),
    OPTICAL_HEURISTIC("Optical Fallback"),
}

/**
 * Raw single-frame detection prior to multi-frame tracking.
 */
data class RawDetection(
    val objectClass: String,
    val signalState: SignalState,
    val confidence: Float,
    val box: NormalizedRect,
    val timestampMs: Long,
    val category: DetectionCategory = YoloClassLabels.categoryForClass(objectClass),
)

/**
 * Temporally tracked detection displayed on the live HUD overlay.
 */
data class TrackedDetection(
    val trackingId: Int,
    val objectClass: String,
    val signalState: SignalState,
    val rawState: SignalState,
    val confidence: Float,
    val stability: Float,
    val frameHits: Int,
    val box: NormalizedRect,
    val timestampMs: Long,
    val isPrimary: Boolean = false,
    val category: DetectionCategory = YoloClassLabels.categoryForClass(objectClass),
    val proximity: VehicleProximity? = null,
    val isInPath: Boolean = false,
)

/**
 * On-device face detection + estimated child/adult classification result.
 * Processed strictly in memory without saving or uploading face crops.
 */
data class FaceDetectionResult(
    val trackingId: Int,
    val box: NormalizedRect,
    val estimatedAge: Float,
    val ageGroup: AgeGroup,
    val confidence: Float,
)

/**
 * Aggregated result from the Traffic Light, Vehicle, Pedestrian, Road Sign & Face Intelligence Engine.
 */
data class IntelligenceFrameResult(
    val detections: List<TrackedDetection>,
    val primaryState: SignalState,
    val primaryConfidence: Float,
    val primaryStability: Float,
    val primaryTrackingId: Int?,
    val isUncertainScene: Boolean,
    val uncertaintyReason: String?,
    val fps: Float,
    val latencyMs: Long,
    val inferenceMode: InferenceMode,
    val runtimeBackend: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val vehicleCount: Int = 0,
    val vehicleCountsByClass: Map<String, Int> = emptyMap(),
    val leadVehicleClose: Boolean = false,
    val pedestrianCount: Int = 0,
    val pedestrianCloseAhead: Boolean = false,
    val roadSignCount: Int = 0,
    val roadSignCountsByClass: Map<String, Int> = emptyMap(),
    val faces: List<FaceDetectionResult> = emptyList(),
    val childFaceCount: Int = 0,
    val adultFaceCount: Int = 0,
)

/**
 * GPS fix snapshot. Honest accuracy indicator avoids overclaiming lane-level geolocation.
 */
data class LocationSnapshot(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val timestampMs: Long = 0L,
    val isAvailable: Boolean = false,
) {
    val isReliableFix: Boolean get() = isAvailable && accuracyMeters != null && accuracyMeters <= 25f
}

enum class AppLanguage(val code: String, val displayName: String, val nativeName: String) {
    ENGLISH("en", "English", "English"),
    BAHASA_MELAYU("ms", "Bahasa Melayu", "Bahasa Melayu");

    companion object {
        fun fromCode(code: String): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

enum class CameraResolutionPreset(val code: String, val width: Int, val height: Int, val label: String) {
    SD_480P("480p", 640, 480, "480p (Low Heat)"),
    HD_720P("720p", 1280, 720, "720p (Balanced)"),
    FHD_1080P("1080p", 1920, 1080, "1080p (High Detail)");

    companion object {
        fun fromCode(code: String): CameraResolutionPreset =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: HD_720P
    }
}
