package com.example

import android.app.Application
import com.example.ai.FaceAgeEngine
import com.example.ai.YoloOnnxEngine
import com.example.audio.VoiceWarningController
import com.example.data.local.AppDatabase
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
        // Configure OSMDroid with app-private storage (no external storage permissions needed)
        Configuration.getInstance().apply {
            userAgentValue = "$packageName/${BuildConfig.VERSION_NAME}"
            osmdroidBasePath = File(filesDir, "osmdroid").apply { mkdirs() }
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles").apply { mkdirs() }
        }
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
