package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "traffic_detections")
data class TrafficDetectionEntity(
    @PrimaryKey(autoGenerate = true) val detectionId: Long = 0,
    val timestamp: Long,
    val signalState: String,
    val objectClass: String,
    val confidence: Float,
    val latitude: Double?,
    val longitude: Double?,
    val gpsAccuracy: Float?,
    val boundingBox: String,
    val trackingId: Int,
    val imagePath: String?,
    val modelMode: String,
    val sessionId: Long?,
)

@Entity(tableName = "detection_sessions")
data class DetectionSessionEntity(
    @PrimaryKey(autoGenerate = true) val sessionId: Long = 0,
    val startTime: Long,
    val endTime: Long?,
    val totalDetections: Int,
    val redCount: Int,
    val amberCount: Int,
    val greenCount: Int,
    val uncertainCount: Int,
    val avgFps: Float,
    val avgLatencyMs: Float,
)

@Entity(tableName = "application_settings")
data class ApplicationSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val language: String = "en",
    val confidenceThreshold: Float = 0.45f,
    val nmsIouThreshold: Float = 0.45f,
    val voiceEnabled: Boolean = true,
    val alertEnabled: Boolean = true,
    val voiceCooldownSeconds: Int = 6,
    val cameraResolution: String = "720p",
    val useFrontCamera: Boolean = false,
    val torchEnabled: Boolean = false,
    val modelPath: String = "",
    val modelName: String = "",
    val frameSkip: Int = 1,
    val useGpuAcceleration: Boolean = true,
    val showLaneGuide: Boolean = true,
    val compactOverlayLabels: Boolean = false,
    val vehicleDetectionEnabled: Boolean = true,
    val showVehicleProximity: Boolean = true,
    val pedestrianDetectionEnabled: Boolean = true,
    val offlineMapPath: String = "",
    val offlineMapName: String = "",
    val offlineMapSizeBytes: Long = 0L,
    val useOfflineMap: Boolean = false,
    val roadSignDetectionEnabled: Boolean = true,
    val faceDetectionEnabled: Boolean = true,
    val autoOfflineMapEnabled: Boolean = true,
)
