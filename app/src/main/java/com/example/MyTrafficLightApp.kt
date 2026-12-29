package com.example

import android.app.Application
import com.example.ai.FaceAgeEngine
import com.example.ai.YoloOnnxEngine
import com.example.audio.VoiceWarningController
import com.example.data.local.AppDatabase
import com.example.data.map.OfflineMapManager
import com.example.data.repository.TrafficRepository
import com.example.location.GpsLocationTracker
import org.osmdroid.config.Configuration
import java.io.File

class MyTrafficLightApp : Application() {
    lateinit var database: AppDatabase
        private set
    lateinit var repository: TrafficRepository
        private set
    lateinit var yoloEngine: YoloOnnxEngine
        private set
    lateinit var faceAgeEngine: FaceAgeEngine
        private set
    lateinit var voiceController: VoiceWarningController
        private set
    lateinit var gpsTracker: GpsLocationTracker
        private set

    override fun onCreate() {
        super.onCreate()
        // Configure OSMDroid per OpenStreetMap Foundation Tile Usage Policy:
        // unique User-Agent, app-private persistent cache, and >= 7-day retention of viewed tiles.
        val osmConfig = Configuration.getInstance()
        osmConfig.load(this, getSharedPreferences("osmdroid_prefs", MODE_PRIVATE))
        osmConfig.userAgentValue = "MyTrafficLightAI/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})"
        osmConfig.osmdroidBasePath = File(filesDir, "osmdroid").apply { mkdirs() }
        osmConfig.osmdroidTileCache = File(cacheDir, "osmdroid/tiles").apply { mkdirs() }
        osmConfig.expirationOverrideDuration = 7L * 24L * 60L * 60L * 1000L
        osmConfig.tileDownloadThreads = 2.toShort()
        osmConfig.tileDownloadMaxQueueSize = 40.toShort()
        osmConfig.tileFileSystemCacheMaxBytes = 100L * 1024L * 1024L
        osmConfig.tileFileSystemCacheTrimBytes = 80L * 1024L * 1024L
        OfflineMapManager.runOneTimeOsmPolicyCleanup(this)
        database = AppDatabase.getInstance(this)
        repository = TrafficRepository(
            detectionDao = database.trafficDetectionDao(),
            sessionDao = database.detectionSessionDao(),
            settingsDao = database.applicationSettingsDao(),
        )
        yoloEngine = YoloOnnxEngine(this)
        faceAgeEngine = FaceAgeEngine(this)
        voiceController = VoiceWarningController(this)
        gpsTracker = GpsLocationTracker(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        voiceController.release()
        yoloEngine.closeSession()
        faceAgeEngine.close()
        gpsTracker.stop()
    }
}
