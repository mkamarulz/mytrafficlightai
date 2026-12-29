package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MyTrafficLightApp
import com.example.ai.LoadedModelInfo
import com.example.ai.SignalTracker
import com.example.data.local.ApplicationSettingsEntity
import com.example.data.local.DetectionSessionEntity
import com.example.data.local.TrafficDetectionEntity
import com.example.data.map.OfflineMapInfo
import com.example.data.map.OfflineMapManager
import com.example.domain.model.AgeGroup
import com.example.domain.model.AppLanguage
import com.example.domain.model.DetectionCategory
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.InferenceMode
import com.example.domain.model.IntelligenceFrameResult
import com.example.domain.model.LocationSnapshot
import com.example.domain.model.SignalState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter

data class VideoTestState(
    val isActive: Boolean = false,
    val videoUri: Uri? = null,
    val currentFrameBitmap: Bitmap? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val statusText: String = "",
)

data class LiveUiState(
    val isMonitoring: Boolean = false,
    val activeSessionId: Long? = null,
    val lastFrame: IntelligenceFrameResult = IntelligenceFrameResult(
        detections = emptyList(),
        primaryState = SignalState.UNKNOWN,
        primaryConfidence = 0f,
        primaryStability = 0f,
        primaryTrackingId = null,
        isUncertainScene = false,
        uncertaintyReason = null,
        fps = 0f,
        latencyMs = 0L,
        inferenceMode = InferenceMode.OPTICAL_HEURISTIC,
        runtimeBackend = "Optical CPU",
    ),
    val modelInfo: LoadedModelInfo = LoadedModelInfo(),
    val modelDownloadProgress: Float? = null,
    val offlineMapInfo: OfflineMapInfo = OfflineMapInfo(),
    val offlineMapDownloadProgress: Float? = null,
    val offlineMapDownloadText: String = "",
    val statusBanner: String? = null,
    val videoTest: VideoTestState = VideoTestState(),
    val sessionDetectionsCount: Int = 0,
)

class TrafficViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyTrafficLightApp
    private val repository = app.repository
    private val yoloEngine = app.yoloEngine
    private val faceAgeEngine = app.faceAgeEngine
    private val voiceController = app.voiceController
    private val gpsTracker = app.gpsTracker
    private val signalTracker = SignalTracker()

    val settings: StateFlow<ApplicationSettingsEntity> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ApplicationSettingsEntity())

    val allDetections: StateFlow<List<TrafficDetectionEntity>> = repository.allDetections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentDetections: StateFlow<List<TrafficDetectionEntity>> = repository.recentDetections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val geotaggedDetections: StateFlow<List<TrafficDetectionEntity>> = repository.geotaggedDetections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allSessions: StateFlow<List<DetectionSessionEntity>> = repository.allSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val location: StateFlow<LocationSnapshot> = gpsTracker.location

    private val _liveState = MutableStateFlow(LiveUiState(modelInfo = yoloEngine.getModelInfo()))
    val liveState: StateFlow<LiveUiState> = _liveState.asStateFlow()

    private var frameCounter = 0L
    private var lastFpsWindowMs = System.currentTimeMillis()
    private var framesInWindow = 0
    private var currentFps = 0f
    private var lastDbPersistMs = 0L
    private var lastPersistedState: SignalState? = null
    private var sessionRed = 0
    private var sessionAmber = 0
    private var sessionGreen = 0
    private var sessionUnknown = 0
    private var fpsAccum = 0.0
    private var latencyAccum = 0.0
    private var sampleCount = 0
    private var processedFrameCounter = 0L
    private var lastFaceResults: List<FaceDetectionResult> = emptyList()
    private var videoTestJob: Job? = null
    private var offlineMapDownloadJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = repository.getSettings()
            voiceController.setLanguage(AppLanguage.fromCode(saved.language))
            val loadedInfo = withContext(Dispatchers.IO) {
                if (saved.modelPath.isNotBlank() && java.io.File(saved.modelPath).exists()) {
                    val isBundled = saved.modelName.equals("yolo26n.onnx", ignoreCase = true)
                    yoloEngine.loadModel(
                        path = saved.modelPath,
                        displayName = saved.modelName,
                        useGpu = saved.useGpuAcceleration,
                        sourceLabel = if (isBundled) "Bundled asset (auto-loaded)" else "Custom imported",
                        isBundled = isBundled,
                    )
                } else {
                    yoloEngine.loadBundledYolo26n(saved.useGpuAcceleration)
                }
            }
            if (loadedInfo != null) {
                _liveState.update { it.copy(modelInfo = loadedInfo) }
                if (loadedInfo.isLoaded && saved.modelPath != loadedInfo.modelPath) {
                    repository.saveSettings(
                        saved.copy(modelPath = loadedInfo.modelPath, modelName = loadedInfo.modelName)
                    )
                }
            }
            if (saved.offlineMapPath.isNotBlank()) {
                val isLegacyAuto = OfflineMapManager.isLegacyAutoArchiveName(saved.offlineMapName) ||
                    OfflineMapManager.isLegacyAutoArchiveName(java.io.File(saved.offlineMapPath).name)
                if (isLegacyAuto) {
                    // Remove legacy auto-scraped cache that violated OSM Tile Usage Policy
                    withContext(Dispatchers.IO) {
                        OfflineMapManager.deleteArchive(saved.offlineMapPath)
                    }
                    val latest = repository.getSettings()
                    repository.saveSettings(
                        latest.copy(
                            offlineMapPath = "",
                            offlineMapName = "",
                            offlineMapSizeBytes = 0L,
                            useOfflineMap = false,
                        )
                    )
                } else {
                    val mapInfo = withContext(Dispatchers.IO) {
                        OfflineMapManager.inspectArchive(
                            file = java.io.File(saved.offlineMapPath),
                            displayName = saved.offlineMapName,
                        )
                    }
                    if (!mapInfo.isLoaded) {
                        withContext(Dispatchers.IO) {
                            OfflineMapManager.deleteArchive(saved.offlineMapPath)
                        }
                        val latest = repository.getSettings()
                        repository.saveSettings(
                            latest.copy(
                                offlineMapPath = "",
                                offlineMapName = "",
                                offlineMapSizeBytes = 0L,
                                useOfflineMap = false,
                            )
                        )
                    }
                    _liveState.update { it.copy(offlineMapInfo = mapInfo) }
                }
            } else if (saved.autoOfflineMapEnabled) {
                // Only auto-load bundled offline archives from app assets — never bulk-download OSM tiles.
                val bundledMap = withContext(Dispatchers.IO) {
                    OfflineMapManager.loadBundledOfflineMapIfAvailable(app)
                }
                if (bundledMap != null && bundledMap.isLoaded) {
                    val latest = repository.getSettings()
                    repository.saveSettings(
                        latest.copy(
                            offlineMapPath = bundledMap.filePath,
                            offlineMapName = bundledMap.fileName,
                            offlineMapSizeBytes = bundledMap.sizeBytes,
                            useOfflineMap = true,
                        )
                    )
                    _liveState.update { it.copy(offlineMapInfo = bundledMap) }
                }
            }
        }
    }

    fun startMonitoring() {
        if (_liveState.value.isMonitoring) return
        signalTracker.reset()
        voiceController.resetGate()
        sessionRed = 0
        sessionAmber = 0
        sessionGreen = 0
        sessionUnknown = 0
        fpsAccum = 0.0
        latencyAccum = 0.0
        sampleCount = 0
        lastPersistedState = null
        if (gpsTracker.hasLocationPermission()) {
            gpsTracker.start()
        }
        viewModelScope.launch {
            val sessionId = repository.startSession()
            _liveState.update {
                it.copy(
                    isMonitoring = true,
                    activeSessionId = sessionId,
                    sessionDetectionsCount = 0,
                    statusBanner = null,
                )
            }
        }
    }

    fun stopMonitoring() {
        stopVideoTest()
        val sessionId = _liveState.value.activeSessionId
        _liveState.update { it.copy(isMonitoring = false, activeSessionId = null) }
        gpsTracker.stop()
        if (sessionId != null) {
            viewModelScope.launch {
                val existing = repository.getSessionById(sessionId) ?: return@launch
                repository.updateSession(
                    existing.copy(
                        endTime = System.currentTimeMillis(),
                        totalDetections = sessionRed + sessionAmber + sessionGreen + sessionUnknown,
                        redCount = sessionRed,
                        amberCount = sessionAmber,
                        greenCount = sessionGreen,
                        uncertainCount = sessionUnknown,
                        avgFps = if (sampleCount > 0) (fpsAccum / sampleCount).toFloat() else 0f,
                        avgLatencyMs = if (sampleCount > 0) (latencyAccum / sampleCount).toFloat() else 0f,
                    )
                )
            }
        }
    }

    fun refreshGpsIfPermitted() {
        if (gpsTracker.hasLocationPermission()) {
            gpsTracker.start()
        }
    }

    /**
     * Entry point called by CameraX ImageAnalysis or Prerecorded Video Test runner.
     * Respects frame skipping to reduce battery drain and thermal throttling.
     */
    fun processFrame(bitmap: Bitmap) {
        val currentSettings = settings.value
        frameCounter++
        val skip = currentSettings.frameSkip.coerceIn(1, 5)
        if (frameCounter % skip != 0L) return

        val batch = yoloEngine.detect(
            bitmap = bitmap,
            confidenceThreshold = currentSettings.confidenceThreshold,
            nmsIouThreshold = currentSettings.nmsIouThreshold,
            includeVehicles = currentSettings.vehicleDetectionEnabled,
            includePedestrians = currentSettings.pedestrianDetectionEnabled,
            includeRoadSigns = currentSettings.roadSignDetectionEnabled,
        )

        val now = System.currentTimeMillis()
        framesInWindow++
        val elapsed = now - lastFpsWindowMs
        if (elapsed >= 1000L) {
            currentFps = framesInWindow * 1000f / elapsed
            framesInWindow = 0
            lastFpsWindowMs = now
        }

        processedFrameCounter++
        val faces = if (currentSettings.faceDetectionEnabled) {
            if (processedFrameCounter == 1L || processedFrameCounter % 2L == 0L) {
                lastFaceResults = faceAgeEngine.detectFaces(bitmap)
            }
            lastFaceResults
        } else {
            lastFaceResults = emptyList()
            emptyList()
        }
        val childCount = faces.count { it.ageGroup == AgeGroup.CHILD }
        val adultCount = faces.count { it.ageGroup == AgeGroup.ADULT }

        val frameResult = signalTracker.update(
            rawDetections = batch.detections,
            fps = currentFps,
            latencyMs = batch.latencyMs,
            inferenceMode = batch.mode,
            runtimeBackend = batch.backend,
            timestampMs = now,
            vehicleDetectionEnabled = currentSettings.vehicleDetectionEnabled,
            pedestrianDetectionEnabled = currentSettings.pedestrianDetectionEnabled,
            roadSignDetectionEnabled = currentSettings.roadSignDetectionEnabled,
        ).copy(
            faces = faces,
            childFaceCount = childCount,
            adultFaceCount = adultCount,
        )

        fpsAccum += currentFps
        latencyAccum += batch.latencyMs
        sampleCount++

        _liveState.update { it.copy(lastFrame = frameResult) }

        if (_liveState.value.isMonitoring || _liveState.value.videoTest.isActive) {
            val hasSignals = frameResult.detections.any {
                it.category != DetectionCategory.VEHICLE &&
                    it.category != DetectionCategory.PEDESTRIAN &&
                    it.category != DetectionCategory.ROAD_SIGN
            }
            if (hasSignals || frameResult.isUncertainScene) {
                voiceController.onSignalDetected(
                    state = frameResult.primaryState,
                    isUncertainScene = frameResult.isUncertainScene,
                    voiceEnabled = currentSettings.voiceEnabled,
                    alertChimeEnabled = currentSettings.alertEnabled,
                    cooldownSeconds = currentSettings.voiceCooldownSeconds,
                    nowMs = now,
                )
                maybePersistDetection(frameResult, now)
            }
        }
    }

    private fun maybePersistDetection(result: IntelligenceFrameResult, nowMs: Long) {
        val state = result.primaryState
        val stateChanged = state != lastPersistedState
        val cooldownElapsed = nowMs - lastDbPersistMs >= 4000L
        if (!stateChanged && !cooldownElapsed) return

        val primaryDet = result.detections.firstOrNull { it.isPrimary }
            ?: result.detections.firstOrNull {
                it.category != DetectionCategory.VEHICLE &&
                    it.category != DetectionCategory.PEDESTRIAN &&
                    it.category != DetectionCategory.ROAD_SIGN
            }
            ?: return

        lastPersistedState = state
        lastDbPersistMs = nowMs

        when (state) {
            SignalState.RED -> sessionRed++
            SignalState.AMBER -> sessionAmber++
            SignalState.GREEN -> sessionGreen++
            SignalState.UNKNOWN -> sessionUnknown++
        }
        val total = sessionRed + sessionAmber + sessionGreen + sessionUnknown
        _liveState.update { it.copy(sessionDetectionsCount = total) }

        val loc = gpsTracker.location.value
        val sessionId = _liveState.value.activeSessionId
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordDetection(
                TrafficDetectionEntity(
                    timestamp = nowMs,
                    signalState = state.code,
                    objectClass = primaryDet.objectClass,
                    confidence = primaryDet.confidence,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    gpsAccuracy = loc.accuracyMeters,
                    boundingBox = primaryDet.box.toStorageString(),
                    trackingId = primaryDet.trackingId,
                    imagePath = null,
                    modelMode = result.inferenceMode.displayName,
                    sessionId = sessionId,
                )
            )
        }
    }

    // ---- Prerecorded Video Test Mode (Zero-permission Photo Picker URI) ----

    fun startVideoTest(uri: Uri) {
        stopVideoTest()
        signalTracker.reset()
        voiceController.resetGate()
        if (!_liveState.value.isMonitoring) {
            startMonitoring()
        }
        videoTestJob = viewModelScope.launch(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(app, uri)
                val durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull() ?: 0L

                _liveState.update {
                    it.copy(
                        videoTest = VideoTestState(
                            isActive = true,
                            videoUri = uri,
                            durationMs = durationMs,
                            statusText = "Analyzing prerecorded video frames...",
                        )
                    )
                }

                var positionMs = 0L
                val stepMs = 400L
                while (isActive && positionMs <= durationMs) {
                    val rawBmp = retriever.getFrameAtTime(
                        positionMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    )
                    if (rawBmp != null) {
                        val copy = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                        _liveState.update {
                            it.copy(
                                videoTest = it.videoTest.copy(
                                    currentFrameBitmap = copy,
                                    positionMs = positionMs,
                                    durationMs = durationMs,
                                    statusText = "Video Test ${(positionMs / 1000)}s / ${(durationMs / 1000)}s",
                                )
                            )
                        }
                        processFrame(rawBmp)
                        if (rawBmp !== copy) rawBmp.recycle()
                    }
                    positionMs += stepMs
                    delay(180L)
                }
                _liveState.update {
                    it.copy(
                        videoTest = it.videoTest.copy(
                            isActive = false,
                            statusText = "Video evaluation complete",
                        )
                    )
                }
            } catch (e: Exception) {
                _liveState.update {
                    it.copy(
                        videoTest = VideoTestState(
                            isActive = false,
                            statusText = "Could not decode video: ${e.message ?: "error"}",
                        )
                    )
                }
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun stopVideoTest() {
        videoTestJob?.cancel()
        videoTestJob = null
        _liveState.update { it.copy(videoTest = VideoTestState()) }
    }

    // ---- Model Import & Settings ----

    fun importOnnxModel(uri: Uri) {
        viewModelScope.launch {
            val name = queryDisplayName(uri) ?: "yolo26_malaysia.onnx"
            val current = settings.value
            val info = withContext(Dispatchers.IO) {
                yoloEngine.importModelFromUri(uri, name, current.useGpuAcceleration)
            }
            if (info.isLoaded) {
                repository.saveSettings(current.copy(modelPath = info.modelPath, modelName = info.modelName))
            }
            _liveState.update { it.copy(modelInfo = info, statusBanner = info.statusMessage) }
        }
    }

    fun loadDefaultYolo26n(forceRemoteDownload: Boolean = false) {
        viewModelScope.launch {
            val current = settings.value
            val info = if (!forceRemoteDownload && yoloEngine.hasBundledYolo26n()) {
                _liveState.update { it.copy(statusBanner = "Loading bundled yolo26n.onnx...") }
                withContext(Dispatchers.IO) {
                    yoloEngine.loadBundledYolo26n(current.useGpuAcceleration)
                        ?: yoloEngine.downloadYolo26n(current.useGpuAcceleration) { progress ->
                            _liveState.update { it.copy(modelDownloadProgress = progress) }
                        }
                }
            } else {
                _liveState.update {
                    it.copy(
                        modelDownloadProgress = 0f,
                        statusBanner = "Downloading yolo26n.onnx...",
                    )
                }
                withContext(Dispatchers.IO) {
                    yoloEngine.downloadYolo26n(current.useGpuAcceleration) { progress ->
                        _liveState.update { it.copy(modelDownloadProgress = progress) }
                    }
                }
            }
            if (info.isLoaded) {
                repository.saveSettings(current.copy(modelPath = info.modelPath, modelName = info.modelName))
            }
            _liveState.update {
                it.copy(
                    modelInfo = info,
                    modelDownloadProgress = null,
                    statusBanner = info.statusMessage,
                )
            }
        }
    }

    fun clearOnnxModel() {
        viewModelScope.launch {
            yoloEngine.clearModel()
            val current = settings.value
            repository.saveSettings(current.copy(modelPath = "", modelName = ""))
            _liveState.update {
                it.copy(
                    modelInfo = yoloEngine.getModelInfo(),
                    statusBanner = "Reverted to optical fallback analyzer",
                )
            }
        }
    }

    // ---- Offline OpenStreetMap Archive Upload ----

    fun importOfflineMap(uri: Uri) {
        viewModelScope.launch {
            val displayName = queryDisplayName(uri) ?: "offline_osm.mbtiles"
            _liveState.update { it.copy(statusBanner = "Importing offline map $displayName...") }
            val info = withContext(Dispatchers.IO) {
                OfflineMapManager.importFromUri(app, uri, displayName)
            }
            if (info.isLoaded) {
                val current = settings.value
                // Remove old archive if user replaced it with a different filename
                if (current.offlineMapPath.isNotBlank() && current.offlineMapPath != info.filePath) {
                    withContext(Dispatchers.IO) {
                        OfflineMapManager.deleteArchive(current.offlineMapPath)
                    }
                }
                repository.saveSettings(
                    current.copy(
                        offlineMapPath = info.filePath,
                        offlineMapName = info.fileName,
                        offlineMapSizeBytes = info.sizeBytes,
                        useOfflineMap = true,
                    )
                )
                _liveState.update {
                    it.copy(
                        offlineMapInfo = info,
                        statusBanner = info.statusMessage,
                    )
                }
            } else {
                val banner = info.error?.let { "${info.statusMessage}: $it" } ?: info.statusMessage
                _liveState.update { it.copy(statusBanner = banner) }
            }
        }
    }

    fun setOfflineMapEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val info = _liveState.value.offlineMapInfo
            if (enabled && !info.isLoaded) {
                _liveState.update {
                    it.copy(statusBanner = "Upload a .mbtiles, .sqlite, .zip, or .gemf map first")
                }
                return@launch
            }
            repository.saveSettings(settings.value.copy(useOfflineMap = enabled))
            _liveState.update {
                it.copy(
                    statusBanner = if (enabled) "Switched to Offline OpenStreetMap (${info.fileName})"
                    else "Switched to Online OpenStreetMap tiles"
                )
            }
        }
    }

    fun saveViewedOfflineMap() {
        if (offlineMapDownloadJob?.isActive == true) return

        offlineMapDownloadJob = viewModelScope.launch {
            _liveState.update {
                it.copy(
                    offlineMapDownloadProgress = 0f,
                    offlineMapDownloadText = "Saving viewed map tiles offline...",
                )
            }
            val info = withContext(Dispatchers.IO) {
                OfflineMapManager.saveViewedTilesOffline(
                    context = app,
                    onProgress = { progress, label ->
                        _liveState.update {
                            it.copy(
                                offlineMapDownloadProgress = progress,
                                offlineMapDownloadText = label,
                            )
                        }
                    },
                )
            }
            if (info.isLoaded) {
                val current = repository.getSettings()
                repository.saveSettings(
                    current.copy(
                        offlineMapPath = info.filePath,
                        offlineMapName = info.fileName,
                        offlineMapSizeBytes = info.sizeBytes,
                        useOfflineMap = true,
                    )
                )
                _liveState.update {
                    it.copy(
                        offlineMapInfo = info,
                        offlineMapDownloadProgress = null,
                        offlineMapDownloadText = "",
                        statusBanner = info.statusMessage,
                    )
                }
            } else {
                val errorBanner = info.error?.let { "${info.statusMessage}: $it" } ?: info.statusMessage
                _liveState.update {
                    it.copy(
                        offlineMapInfo = if (it.offlineMapInfo.isLoaded) it.offlineMapInfo else info,
                        offlineMapDownloadProgress = null,
                        offlineMapDownloadText = "",
                        statusBanner = errorBanner,
                    )
                }
            }
        }
    }

    /**
     * Automatically snapshots tiles the user viewed online into `viewed_osm_cache.sqlite`
     * without making extra server requests and without overwriting a custom uploaded archive.
     */
    fun autoSaveViewedTilesSilently() {
        if (offlineMapDownloadJob?.isActive == true) return
        val currentSettings = settings.value
        val hasCustomArchive = currentSettings.offlineMapName.isNotBlank() &&
            !currentSettings.offlineMapName.equals(OfflineMapManager.VIEWED_CACHE_FILE_NAME, ignoreCase = true)
        if (hasCustomArchive) return

        viewModelScope.launch(Dispatchers.IO) {
            val info = OfflineMapManager.saveViewedTilesOffline(app)
            if (info.isLoaded) {
                val latest = repository.getSettings()
                repository.saveSettings(
                    latest.copy(
                        offlineMapPath = info.filePath,
                        offlineMapName = info.fileName,
                        offlineMapSizeBytes = info.sizeBytes,
                    )
                )
                _liveState.update { it.copy(offlineMapInfo = info) }
            }
        }
    }

    fun downloadOfflineMapFromUrl(rawUrl: String) {
        if (offlineMapDownloadJob?.isActive == true) return
        offlineMapDownloadJob = viewModelScope.launch {
            _liveState.update {
                it.copy(
                    offlineMapDownloadProgress = 0f,
                    offlineMapDownloadText = "Connecting to archive URL...",
                )
            }
            val info = withContext(Dispatchers.IO) {
                OfflineMapManager.downloadArchiveFromUrl(
                    context = app,
                    rawUrl = rawUrl,
                    onProgress = { progress, label ->
                        _liveState.update {
                            it.copy(
                                offlineMapDownloadProgress = progress,
                                offlineMapDownloadText = label,
                            )
                        }
                    },
                )
            }
            if (info.isLoaded) {
                val current = repository.getSettings()
                if (current.offlineMapPath.isNotBlank() && current.offlineMapPath != info.filePath) {
                    withContext(Dispatchers.IO) {
                        OfflineMapManager.deleteArchive(current.offlineMapPath)
                    }
                }
                repository.saveSettings(
                    current.copy(
                        offlineMapPath = info.filePath,
                        offlineMapName = info.fileName,
                        offlineMapSizeBytes = info.sizeBytes,
                        useOfflineMap = true,
                    )
                )
                _liveState.update {
                    it.copy(
                        offlineMapInfo = info,
                        offlineMapDownloadProgress = null,
                        offlineMapDownloadText = "",
                        statusBanner = info.statusMessage,
                    )
                }
            } else {
                val errorBanner = info.error?.let { "${info.statusMessage}: $it" } ?: info.statusMessage
                _liveState.update {
                    it.copy(
                        offlineMapInfo = if (it.offlineMapInfo.isLoaded) it.offlineMapInfo else info,
                        offlineMapDownloadProgress = null,
                        offlineMapDownloadText = "",
                        statusBanner = errorBanner,
                    )
                }
            }
        }
    }

    fun clearOfflineMap() {
        viewModelScope.launch {
            val current = settings.value
            withContext(Dispatchers.IO) {
                OfflineMapManager.deleteArchive(current.offlineMapPath)
            }
            repository.saveSettings(
                current.copy(
                    offlineMapPath = "",
                    offlineMapName = "",
                    offlineMapSizeBytes = 0L,
                    useOfflineMap = false,
                )
            )
            _liveState.update {
                it.copy(
                    offlineMapInfo = OfflineMapInfo(),
                    statusBanner = "Offline map removed — using Online OpenStreetMap",
                )
            }
        }
    }

    fun updateSettings(transform: (ApplicationSettingsEntity) -> ApplicationSettingsEntity) {
        viewModelScope.launch {
            val updated = transform(settings.value)
            repository.saveSettings(updated)
            voiceController.setLanguage(AppLanguage.fromCode(updated.language))
            if (updated.modelPath.isNotBlank() &&
                updated.useGpuAcceleration != settings.value.useGpuAcceleration
            ) {
                val info = withContext(Dispatchers.IO) {
                    yoloEngine.loadModel(updated.modelPath, updated.modelName, updated.useGpuAcceleration)
                }
                _liveState.update { it.copy(modelInfo = info) }
            }
        }
    }

    fun testVoice(state: SignalState) {
        voiceController.speakImmediate(state, settings.value.alertEnabled)
    }

    fun deleteDetections(ids: List<Long>) {
        viewModelScope.launch {
            repository.deleteDetections(ids)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            repository.clearAllHistory()
        }
    }

    fun writeCsvReport(uri: Uri, records: List<TrafficDetectionEntity>, onComplete: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val csv = repository.exportDetectionsToCsv(records)
                app.contentResolver.openOutputStream(uri)?.use { stream ->
                    OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                        writer.write(csv)
                    }
                } ?: throw IllegalStateException("Cannot open output stream")
                withContext(Dispatchers.Main) {
                    onComplete(true, "Exported ${records.size} detections to CSV")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onComplete(false, "CSV export failed: ${e.message}")
                }
            }
        }
    }

    fun clearStatusBanner() {
        _liveState.update { it.copy(statusBanner = null) }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopVideoTest()
        offlineMapDownloadJob?.cancel()
        gpsTracker.stop()
    }
}
