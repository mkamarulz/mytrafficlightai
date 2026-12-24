package com.example.ai

import com.example.domain.model.InferenceMode
import com.example.domain.model.IntelligenceFrameResult
import com.example.domain.model.NormalizedRect
import com.example.domain.model.RawDetection
import com.example.domain.model.SignalState
import com.example.domain.model.TrackedDetection
import com.example.domain.model.YoloClassLabels

/**
 * Multi-frame temporal tracker and Traffic Light Intelligence Engine.
 *
 * Key safety design choices:
 * - Assigns persistent tracking IDs across frames using IoU matching.
 * - Uses majority voting over a rolling state buffer to prevent flickering from glare or blur.
 * - Rejects conflicting multi-signal intersections rather than blindly picking the biggest box.
 * - Emits explicit uncertainty flags when confidence or signal stability is insufficient.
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
    ): IntelligenceFrameResult {
        val matchedTrackIds = mutableSetOf<Int>()

        // Match raw detections to existing tracks by highest IoU
        for (raw in rawDetections) {
            val bestTrack = tracks
                .filter { it.id !in matchedTrackIds }
                .maxByOrNull { it.lastBox.iou(raw.box) }

            val bestIou = bestTrack?.lastBox?.iou(raw.box) ?: 0f
            if (bestTrack != null && bestIou >= iouMatchThreshold) {
                matchedTrackIds.add(bestTrack.id)
                bestTrack.lastBox = smoothBox(bestTrack.lastBox, raw.box)
                bestTrack.objectClass = raw.objectClass
                bestTrack.lastConfidence = (bestTrack.lastConfidence * 0.35f) + (raw.confidence * 0.65f)
                bestTrack.lastTimestampMs = timestampMs
                bestTrack.missedFrames = 0
                bestTrack.totalHits += 1
                pushState(bestTrack.stateHistory, raw.signalState)
            } else {
                val created = TrackState(
                    id = nextTrackId++,
                    objectClass = raw.objectClass,
                    lastBox = raw.box,
                    lastConfidence = raw.confidence,
                    lastTimestampMs = timestampMs,
                )
                pushState(created.stateHistory, raw.signalState)
                tracks.add(created)
                matchedTrackIds.add(created.id)
            }
        }

        // Age unmatched tracks
        val iterator = tracks.iterator()
        while (iterator.hasNext()) {
            val track = iterator.next()
            if (track.id !in matchedTrackIds) {
                track.missedFrames += 1
                if (track.missedFrames > maxMissedFrames) {
                    iterator.remove()
                }
            }
        }

        // Convert active tracks into output objects
        val trackedList = tracks
            .filter { it.missedFrames <= 1 }
            .map { track ->
                val (votedState, stability) = majorityVote(track.stateHistory)
                val rawState = track.stateHistory.lastOrNull() ?: SignalState.UNKNOWN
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
        // Filter out pedestrian signals and poles when choosing the driver's controlling signal
        val vehicleSignals = tracked.filter {
            YoloClassLabels.isVehicleControllingSignal(it.objectClass) &&
                it.signalState != SignalState.UNKNOWN
        }

        if (vehicleSignals.isEmpty()) {
            val housingOnly = tracked.isNotEmpty()
            return IntelligenceFrameResult(
                detections = tracked,
                primaryState = SignalState.UNKNOWN,
                primaryConfidence = tracked.maxOfOrNull { it.confidence } ?: 0f,
                primaryStability = 0f,
                primaryTrackingId = null,
                isUncertainScene = housingOnly,
                uncertaintyReason = if (housingOnly) "Signal housing detected without clear illuminated state" else null,
                fps = fps,
                latencyMs = latencyMs,
                inferenceMode = inferenceMode,
                runtimeBackend = runtimeBackend,
                timestampMs = timestampMs,
            )
        }

        // Score relevance using horizontal center proximity (lane context), upper ROI position,
        // temporal history stability, and confidence — intentionally NOT box size alone!
        val scored = vehicleSignals.map { det ->
            val centerOffset = kotlin.math.abs(det.box.centerX - 0.5f) // 0 is center ahead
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
        val distinctStates = vehicleSignals
            .filter { it.box.centerY in 0.05f..0.70f && it.confidence >= 0.45f }
            .map { it.signalState }
            .toSet()

        // If two similarly strong signals disagree (e.g., side-lane arrow vs main lane), flag uncertainty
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
        )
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
