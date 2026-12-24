package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrafficDetectionDao {
    @Query("SELECT * FROM traffic_detections ORDER BY timestamp DESC")
    fun observeAllDetections(): Flow<List<TrafficDetectionEntity>>

    @Query("SELECT * FROM traffic_detections WHERE signalState = :state ORDER BY timestamp DESC")
    fun observeByState(state: String): Flow<List<TrafficDetectionEntity>>

    @Query("SELECT * FROM traffic_detections ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TrafficDetectionEntity>>

    @Query("SELECT * FROM traffic_detections WHERE latitude IS NOT NULL AND longitude IS NOT NULL ORDER BY timestamp DESC")
    fun observeGeotagged(): Flow<List<TrafficDetectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(detection: TrafficDetectionEntity): Long

    @Query("DELETE FROM traffic_detections WHERE detectionId IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM traffic_detections")
    suspend fun clearAll()
}

@Dao
interface DetectionSessionDao {
    @Query("SELECT * FROM detection_sessions ORDER BY startTime DESC")
    fun observeAllSessions(): Flow<List<DetectionSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: DetectionSessionEntity): Long

    @Update
    suspend fun update(session: DetectionSessionEntity)

    @Query("SELECT * FROM detection_sessions WHERE sessionId = :id LIMIT 1")
    suspend fun getById(id: Long): DetectionSessionEntity?

    @Query("DELETE FROM detection_sessions")
    suspend fun clearAll()
}

@Dao
interface ApplicationSettingsDao {
    @Query("SELECT * FROM application_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<ApplicationSettingsEntity?>

    @Query("SELECT * FROM application_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): ApplicationSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: ApplicationSettingsEntity)
}
