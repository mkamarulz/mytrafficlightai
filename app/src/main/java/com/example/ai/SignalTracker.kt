package com.example.ai

import com.example.domain.model.DetectionCategory
import com.example.domain.model.InferenceMode
import com.example.domain.model.IntelligenceFrameResult
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import com.example.domain.model.TrackedDetection
import com.example.domain.model.VehicleProximity
import com.example.domain.model.YoloClassLabels

/**
 * Multi-frame temporal tracker and Traffic Light + Vehicle Intelligence Engine.
 *
 * Key safety design choices:
 * - Assigns persistent tracking IDs across frames using category-aware IoU matching.
 * - Uses majority voting over a rolling state buffer to prevent flickering from glare or blur.
 * - Strictly isolates vehicle and pedestrian detections from traffic light state voting and uncertainty alerts.
 * - Computes visual relative proximity (CLOSE / MID / FAR) for vehicles and pedestrians ahead without claiming radar precision.
 */
class SignalTracker(
    private val iouMatchThreshold: Float = 0.25f,
    private val historyWindow: Int = 7,
    private val maxMissedFrames: Int = 4,
    private val minStabilityForCertainty: Float = 0.55f,
) {
    private data class TrackState(
        val id: Int,
        var objectClass: String,
        var category: DetectionCategory,
        var lastBox: NormalizedRect,
        var lastConfidence: Float,
        var lastTimestampMs: Long,
        var missedFrames: Int = 0,
        var totalHits: Int = 1,
        val stateHistory: ArrayDeque<SignalState> = ArrayDeque(),
    )

    private val tracks = mutableListOf<TrackState>()
    private var nextTrackId = 1

    fun reset() {
        tracks.clear()
        nextTrackId = 1
    }

    fun update(
        rawDetections: List<RawDetection>,
        fps: Float,
        latencyMs: Long,
        inferenceMode: InferenceMode,
        runtimeBackend: String,
        timestampMs: Long = System.currentTimeMillis(),
        vehicleDetectionEnabled: Boolean = true,
        pedestrianDetectionEnabled: Boolean = true,
        roadSignDetectionEnabled: Boolean = true,
    ): IntelligenceFrameResult {
        val filteredInput = rawDetections.filter { raw ->
            when (raw.category) {
                DetectionCategory.VEHICLE -> vehicleDetectionEnabled
                DetectionCategory.PEDESTRIAN -> pedestrianDetectionEnabled
                DetectionCategory.ROAD_SIGN -> roadSignDetectionEnabled
                else -> true
            }
        }
        val matchedTrackIds = mutableSetOf<Int>()

        // Match raw detections to existing tracks in the same high-level bucket (signal / vehicle / pedestrian)
        for (raw in filteredInput) {
            val rawBucket = trackBucket(raw.category)
            val bestTrack = tracks
                .filter { it.id !in matchedTrackIds && trackBucket(it.category) == rawBucket }
                .maxByOrNull { it.lastBox.iou(raw.box) }

            val bestIou = bestTrack?.lastBox?.iou(raw.box) ?: 0f
            if (bestTrack != null && bestIou >= iouMatchThreshold) {
                matchedTrackIds.add(bestTrack.id)
                bestTrack.lastBox = smoothBox(bestTrack.lastBox, raw.box)
                bestTrack.objectClass = raw.objectClass
                bestTrack.category = raw.category
                bestTrack.lastConfidence = (bestTrack.lastConfidence * 0.35f) + (raw.confidence * 0.65f)
                bestTrack.lastTimestampMs = timestampMs
                bestTrack.missedFrames = 0
                bestTrack.totalHits += 1
                pushState(bestTrack.stateHistory, raw.signalState)
            } else {
                val created = TrackState(
                    id = nextTrackId++,
                    objectClass = raw.objectClass,
                    category = raw.category,
                    lastBox = raw.box,
                    lastConfidence = raw.confidence,
                    lastTimestampMs = timestampMs,
                )
                pushState(created.stateHistory, raw.signalState)
                tracks.add(created)
                matchedTrackIds.add(created.id)
            }
        }

        // Age unmatched tracks (also drop vehicle/pedestrian tracks immediately if disabled)
        val iterator = tracks.iterator()
        while (iterator.hasNext()) {
            val track = iterator.next()
            if (!vehicleDetectionEnabled && track.category == DetectionCategory.VEHICLE) {
                iterator.remove()
                continue
            }
            if (!pedestrianDetectionEnabled && track.category == DetectionCategory.PEDESTRIAN) {
                iterator.remove()
                continue
            }
            if (!roadSignDetectionEnabled && track.category == DetectionCategory.ROAD_SIGN) {
                iterator.remove()
                continue
            }
            if (track.id !in matchedTrackIds) {
                track.missedFrames += 1
                if (track.missedFrames > maxMissedFrames) {
                    iterator.remove()
                }
            }
        }

        // Convert active tracks into output objects with proximity metadata for vehicles & pedestrians
        val trackedList = tracks
            .filter { it.missedFrames <= 1 }
            .map { track ->
                val isVehicle = track.category == DetectionCategory.VEHICLE
                val isPedestrian = track.category == DetectionCategory.PEDESTRIAN
                val isRoadSign = track.category == DetectionCategory.ROAD_SIGN
                val isNonSignal = isVehicle || isPedestrian || isRoadSign
                val (votedState, stability) = if (isNonSignal) {
                    SignalState.UNKNOWN to 1f
                } else {
                    majorityVote(track.stateHistory)
                }
                val rawState = track.stateHistory.lastOrNull() ?: SignalState.UNKNOWN
                val proximity = when {
                    isVehicle -> estimateRelativeProximity(track.lastBox)
                    isPedestrian -> estimatePedestrianProximity(track.lastBox)
                    else -> null
                }
                val inPath = when {
                    isVehicle -> track.lastBox.centerX in 0.28f..0.72f && track.lastBox.bottom >= 0.45f
                    isPedestrian -> track.lastBox.centerX in 0.20f..0.80f && track.lastBox.bottom >= 0.48f
                    else -> false
                }

                TrackedDetection(
                    trackingId = track.id,
                    objectClass = track.objectClass,
                    signalState = votedState,
                    rawState = rawState,
                    confidence = track.lastConfidence,
                    stability = stability,
                    frameHits = track.totalHits,
                    box = track.lastBox,
                    timestampMs = track.lastTimestampMs,
                    isPrimary = false,
                    category = track.category,
                    proximity = proximity,
                    isInPath = inPath,
                )
            }

        return evaluateScene(
            tracked = trackedList,
            fps = fps,
            latencyMs = latencyMs,
            inferenceMode = inferenceMode,
            runtimeBackend = runtimeBackend,
            timestampMs = timestampMs,
        )
    }

    private fun evaluateScene(
        tracked: List<TrackedDetection>,
        fps: Float,
        latencyMs: Long,
        inferenceMode: InferenceMode,
        runtimeBackend: String,
        timestampMs: Long,
    ): IntelligenceFrameResult {
        val signalTracks = tracked.filter {
            it.category != DetectionCategory.VEHICLE &&
                it.category != DetectionCategory.PEDESTRIAN &&
                it.category != DetectionCategory.ROAD_SIGN
        }
        val vehicleTracks = tracked.filter { it.category == DetectionCategory.VEHICLE }
        val pedestrianTracks = tracked.filter { it.category == DetectionCategory.PEDESTRIAN }
        val roadSignTracks = tracked.filter { it.category == DetectionCategory.ROAD_SIGN }

        val countsByClass = vehicleTracks.groupingBy { YoloClassLabels.displayLabel(it.objectClass) }.eachCount()
        val roadSignCountsByClass = roadSignTracks.groupingBy { YoloClassLabels.displayLabel(it.objectClass) }.eachCount()
        val leadVehicleClose = vehicleTracks.any { it.isInPath && it.proximity == VehicleProximity.CLOSE }
        val pedestrianCloseAhead = pedestrianTracks.any { it.isInPath && it.proximity == VehicleProximity.CLOSE }

        // Filter out pedestrian signals, infrastructure, vehicles, pedestrians, and road signs when choosing controlling signal
        val vehicleControllingSignals = signalTracks.filter {
            YoloClassLabels.isVehicleControllingSignal(it.objectClass) &&
                it.signalState != SignalState.UNKNOWN
        }

        if (vehicleControllingSignals.isEmpty()) {
            val housingOnly = signalTracks.isNotEmpty()
            return IntelligenceFrameResult(
                detections = tracked,
                primaryState = SignalState.UNKNOWN,
                primaryConfidence = signalTracks.maxOfOrNull { it.confidence } ?: 0f,
                primaryStability = 0f,
                primaryTrackingId = null,
                isUncertainScene = housingOnly,
                uncertaintyReason = if (housingOnly) "Signal housing detected without clear illuminated state" else null,
                fps = fps,
                latencyMs = latencyMs,
                inferenceMode = inferenceMode,
                runtimeBackend = runtimeBackend,
                timestampMs = timestampMs,
                vehicleCount = vehicleTracks.size,
                vehicleCountsByClass = countsByClass,
                leadVehicleClose = leadVehicleClose,
                pedestrianCount = pedestrianTracks.size,
                pedestrianCloseAhead = pedestrianCloseAhead,
                roadSignCount = roadSignTracks.size,
                roadSignCountsByClass = roadSignCountsByClass,
            )
        }

        // Score relevance using horizontal center proximity (lane context), upper ROI position,
        // temporal history stability, and confidence — intentionally NOT box size alone!
        val scored = vehicleControllingSignals.map { det ->
            val centerOffset = kotlin.math.abs(det.box.centerX - 0.5f)
            val laneScore = (1f - (centerOffset * 2f)).coerceIn(0f, 1f)
            val verticalScore = if (det.box.centerY in 0.08f..0.68f) 1f else 0.45f
            val persistenceScore = (det.frameHits / 5f).coerceIn(0.2f, 1f)
            val relevance =
                (laneScore * 0.35f) +
                    (verticalScore * 0.15f) +
                    (det.stability * 0.25f) +
                    (det.confidence * 0.15f) +
                    (persistenceScore * 0.10f)
            det to relevance
        }.sortedByDescending { it.second }

        val best = scored.first().first
        val distinctStates = vehicleControllingSignals
            .filter { it.box.centerY in 0.05f..0.70f && it.confidence >= 0.45f }
            .map { it.signalState }
            .toSet()

        val hasStrongConflict = if (distinctStates.size >= 2 && scored.size >= 2) {
            val topScore = scored[0].second
            val runnerUpScore = scored[1].second
            val runnerUpState = scored[1].first.signalState
            runnerUpState != best.signalState && (topScore - runnerUpScore) < 0.14f
        } else {
            false
        }

        val lowStability = best.stability < minStabilityForCertainty || best.frameHits < 2
        val uncertain = hasStrongConflict || lowStability
        val reason = when {
            hasStrongConflict -> "Multiple conflicting signals detected across lanes"
            lowStability -> "Verifying signal stability across frames"
            else -> null
        }

        val annotated = tracked.map {
            it.copy(isPrimary = !uncertain && it.trackingId == best.trackingId)
        }

        return IntelligenceFrameResult(
            detections = annotated,
            primaryState = if (uncertain) SignalState.UNKNOWN else best.signalState,
            primaryConfidence = best.confidence,
            primaryStability = best.stability,
            primaryTrackingId = if (uncertain) null else best.trackingId,
            isUncertainScene = uncertain,
            uncertaintyReason = reason,
            fps = fps,
            latencyMs = latencyMs,
            inferenceMode = inferenceMode,
            runtimeBackend = runtimeBackend,
            timestampMs = timestampMs,
            vehicleCount = vehicleTracks.size,
            vehicleCountsByClass = countsByClass,
            leadVehicleClose = leadVehicleClose,
            pedestrianCount = pedestrianTracks.size,
            pedestrianCloseAhead = pedestrianCloseAhead,
            roadSignCount = roadSignTracks.size,
            roadSignCountsByClass = roadSignCountsByClass,
        )
    }

    /**
     * Heuristic visual proximity from normalized bounding-box footprint in a forward dashcam frame.
     */
    fun estimateRelativeProximity(box: NormalizedRect): VehicleProximity {
        return when {
            box.height >= 0.24f || (box.bottom >= 0.80f && box.width >= 0.22f) -> VehicleProximity.CLOSE
            box.height >= 0.12f || box.width >= 0.14f -> VehicleProximity.MEDIUM
            else -> VehicleProximity.FAR
        }
    }

    /**
     * Heuristic visual proximity for upright pedestrian bounding boxes (taller aspect ratio).
     */
    fun estimatePedestrianProximity(box: NormalizedRect): VehicleProximity {
        return when {
            box.height >= 0.26f || (box.bottom >= 0.82f && box.width >= 0.14f) -> VehicleProximity.CLOSE
            box.height >= 0.14f || box.bottom >= 0.68f -> VehicleProximity.MEDIUM
            else -> VehicleProximity.FAR
        }
    }

    private fun trackBucket(category: DetectionCategory): Int = when (category) {
        DetectionCategory.VEHICLE -> 1
        DetectionCategory.PEDESTRIAN -> 2
        DetectionCategory.ROAD_SIGN -> 3
        else -> 0
    }

    private fun pushState(queue: ArrayDeque<SignalState>, state: SignalState) {
        if (queue.size >= historyWindow) queue.removeFirst()
        queue.addLast(state)
    }

    private fun majorityVote(history: ArrayDeque<SignalState>): Pair<SignalState, Float> {
        if (history.isEmpty()) return SignalState.UNKNOWN to 0f
        val counts = history.groupingBy { it }.eachCount()
        val winner = counts.maxByOrNull { it.value } ?: return SignalState.UNKNOWN to 0f
        return winner.key to (winner.value.toFloat() / history.size.toFloat())
    }

    private fun smoothBox(old: NormalizedRect, current: NormalizedRect, alpha: Float = 0.65f): NormalizedRect {
        val inv = 1f - alpha
        return NormalizedRect(
            left = old.left * inv + current.left * alpha,
            top = old.top * inv + current.top * alpha,
            right = old.right * inv + current.right * alpha,
            bottom = old.bottom * inv + current.bottom * alpha,
        )
    }
}
