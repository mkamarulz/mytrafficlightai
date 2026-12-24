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
 * Supported YOLO26 custom classes aligned with Malaysian traffic light datasets.
 */
object YoloClassLabels {
    val LABELS: List<String> = listOf(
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
    )

    fun stateForClass(label: String): SignalState = when (label.lowercase()) {
        "red_light", "red_arrow", "pedestrian_red" -> SignalState.RED
        "amber_light", "yellow_light", "amber_arrow", "yellow_arrow" -> SignalState.AMBER
        "green_light", "green_arrow", "pedestrian_green" -> SignalState.GREEN
        else -> SignalState.UNKNOWN
    }

    fun isVehicleControllingSignal(label: String): Boolean {
        val lower = label.lowercase()
        return !lower.startsWith("pedestrian_") && lower != "traffic_light_pole" && lower != "countdown_timer"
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
)

/**
 * Aggregated result from the Traffic Light Intelligence Engine for a frame.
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
