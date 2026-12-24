package com.example.data.repository

import com.example.data.local.ApplicationSettingsDao
import com.example.data.local.ApplicationSettingsEntity
import com.example.data.local.DetectionSessionDao
import com.example.data.local.DetectionSessionEntity
import com.example.data.local.TrafficDetectionDao
import com.example.data.local.TrafficDetectionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TrafficRepository(
    private val detectionDao: TrafficDetectionDao,
    private val sessionDao: DetectionSessionDao,
    private val settingsDao: ApplicationSettingsDao,
) {
    val allDetections: Flow<List<TrafficDetectionEntity>> = detectionDao.observeAllDetections()
    val recentDetections: Flow<List<TrafficDetectionEntity>> = detectionDao.observeRecent(10)
    val geotaggedDetections: Flow<List<TrafficDetectionEntity>> = detectionDao.observeGeotagged()
    val allSessions: Flow<List<DetectionSessionEntity>> = sessionDao.observeAllSessions()
    val settings: Flow<ApplicationSettingsEntity> = settingsDao.observeSettings()
        .map { it ?: ApplicationSettingsEntity() }

    suspend fun getSettings(): ApplicationSettingsEntity =
        settingsDao.getSettings() ?: ApplicationSettingsEntity().also { settingsDao.upsert(it) }

    suspend fun saveSettings(settings: ApplicationSettingsEntity) {
        settingsDao.upsert(settings.copy(id = 1))
    }

    suspend fun recordDetection(entity: TrafficDetectionEntity): Long =
        detectionDao.insert(entity)

    suspend fun deleteDetections(ids: List<Long>) {
        if (ids.isNotEmpty()) detectionDao.deleteByIds(ids)
    }

    suspend fun clearAllHistory() {
        detectionDao.clearAll()
        sessionDao.clearAll()
    }

    suspend fun startSession(startTime: Long = System.currentTimeMillis()): Long =
        sessionDao.insert(
            DetectionSessionEntity(
                startTime = startTime,
                endTime = null,
                totalDetections = 0,
                redCount = 0,
                amberCount = 0,
                greenCount = 0,
                uncertainCount = 0,
                avgFps = 0f,
                avgLatencyMs = 0f,
            )
        )

    suspend fun updateSession(session: DetectionSessionEntity) {
        sessionDao.update(session)
    }

    suspend fun getSessionById(id: Long): DetectionSessionEntity? = sessionDao.getById(id)

    fun exportDetectionsToCsv(detections: List<TrafficDetectionEntity>): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val sb = StringBuilder()
        sb.appendLine(
            "detectionId,timestamp,isoTime,signalState,objectClass,confidence,latitude,longitude,gpsAccuracyMeters,boundingBox,trackingId,modelMode,sessionId"
        )
        for (d in detections) {
            val iso = formatter.format(Date(d.timestamp))
            sb.appendLine(
                listOf(
                    d.detectionId,
                    d.timestamp,
                    "\"$iso\"",
                    d.signalState,
                    "\"${d.objectClass}\"",
                    "%.4f".format(Locale.US, d.confidence),
                    d.latitude?.let { "%.6f".format(Locale.US, it) } ?: "",
                    d.longitude?.let { "%.6f".format(Locale.US, it) } ?: "",
                    d.gpsAccuracy?.let { "%.1f".format(Locale.US, it) } ?: "",
                    "\"${d.boundingBox}\"",
                    d.trackingId,
                    "\"${d.modelMode}\"",
                    d.sessionId ?: "",
                ).joinToString(",")
            )
        }
        return sb.toString()
    }
}
