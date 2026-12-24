package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Signpost
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.ApplicationSettingsEntity
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AppLanguage
import com.example.domain.model.CameraResolutionPreset
import com.example.domain.model.LocationSnapshot
import com.example.ui.LiveUiState
import com.example.ui.components.DetectionOverlayCanvas
import com.example.ui.components.FaceSummaryBadge
import com.example.ui.components.PedestrianSummaryBadge
import com.example.ui.components.PrimarySignalBanner
import com.example.ui.components.RoadSignSummaryBadge
import com.example.ui.components.TelemetryMiniChip
import com.example.ui.components.VehicleSummaryBadge
import com.example.ui.components.WarningStrip
import com.example.ui.theme.FaceChildAccent
import com.example.ui.theme.FaceChildContainer
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.PedestrianAccent
import com.example.ui.theme.PedestrianContainer
import com.example.ui.theme.RoadSignContainer
import com.example.ui.theme.RoadSignOrange
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.VehicleBlue
import com.example.ui.theme.VehicleBlueContainer
import java.util.concurrent.Executors

@Composable
fun LiveDetectionScreen(
    liveState: LiveUiState,
    settings: ApplicationSettingsEntity,
    location: LocationSnapshot,
    onProcessFrame: (Bitmap) -> Unit,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onToggleCameraFacing: () -> Unit,
    onToggleTorch: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleVehicles: () -> Unit,
    onTogglePedestrians: () -> Unit,
    onToggleRoadSigns: () -> Unit = {},
    onToggleFaces: () -> Unit = {},
    onPickVideoTest: (android.net.Uri) -> Unit,
    onStopVideoTest: () -> Unit,
    onLocationPermissionGranted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val language = AppLanguage.fromCode(settings.language)
    val copy = AppStrings.forLanguage(language)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA] == true || hasCameraPermission
        val locGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locGranted) {
            hasLocationPermission = true
            onLocationPermissionGranted()
        }
    }

    // Zero-permission Android Photo Picker for prerecorded road test videos
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickVideoTest(uri)
        }
    }

    LaunchedEffect(Unit) {
        val missing = mutableListOf<String>()
        if (!hasCameraPermission) missing.add(Manifest.permission.CAMERA)
        if (!hasLocationPermission) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION)
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (missing.isNotEmpty()) {
            permissionsLauncher.launch(missing.toTypedArray())
        } else {
            onLocationPermissionGranted()
        }
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            analyzerExecutor.shutdown()
        }
    }

    // Apply torch state whenever bound camera or setting changes
    LaunchedEffect(boundCamera, settings.torchEnabled, settings.useFrontCamera) {
        try {
            val cam = boundCamera
            if (cam != null && cam.cameraInfo.hasFlashUnit() && !settings.useFrontCamera) {
                cam.cameraControl.enableTorch(settings.torchEnabled)
            }
        } catch (_: Exception) {
        }
    }

    val frame = liveState.lastFrame
    val resPreset = CameraResolutionPreset.fromCode(settings.cameraResolution)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070A0F)),
    ) {
        // Camera / Video Viewport with live Bounding Box Overlay
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                liveState.videoTest.isActive && liveState.videoTest.currentFrameBitmap != null -> {
                    Image(
                        bitmap = liveState.videoTest.currentFrameBitmap.asImageBitmap(),
                        contentDescription = "Prerecorded test video frame",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    )
                }
                hasCameraPermission -> {
                    val previewView = remember {
                        PreviewView(context).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }
                    }

                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize(),
                    )

                    DisposableEffect(settings.useFrontCamera, resPreset, lifecycleOwner) {
                        val providerFuture = ProcessCameraProvider.getInstance(context)
                        val listener = Runnable {
                            try {
                                val provider = providerFuture.get()
                                provider.unbindAll()

                                val resolutionSelector = ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(resPreset.width, resPreset.height),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                        )
                                    )
                                    .build()

                                val preview = Preview.Builder()
                                    .setResolutionSelector(resolutionSelector)
                                    .build()
                                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                                val analysis = ImageAnalysis.Builder()
                                    .setResolutionSelector(resolutionSelector)
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                                    .build()

                                analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                    try {
                                        val rawBitmap = imageProxy.toBitmap()
                                        val rotation = imageProxy.imageInfo.rotationDegrees
                                        val oriented = if (rotation != 0) {
                                            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                                            Bitmap.createBitmap(
                                                rawBitmap,
                                                0,
                                                0,
                                                rawBitmap.width,
                                                rawBitmap.height,
                                                matrix,
                                                true,
                                            ).also { if (it !== rawBitmap) rawBitmap.recycle() }
                                        } else {
                                            rawBitmap
                                        }
                                        onProcessFrame(oriented)
                                        oriented.recycle()
                                    } catch (_: Throwable) {
                                    } finally {
                                        imageProxy.close()
                                    }
                                }

                                val selector = if (settings.useFrontCamera) {
                                    CameraSelector.DEFAULT_FRONT_CAMERA
                                } else {
                                    CameraSelector.DEFAULT_BACK_CAMERA
                                }
                                boundCamera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    preview,
                                    analysis,
                                )
                            } catch (_: Exception) {
                            }
                        }
                        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

                        onDispose {
                            try {
                                providerFuture.get().unbindAll()
                            } catch (_: Exception) {
                            }
                            boundCamera = null
                        }
                    }
                }
                else -> {
                    // Graceful permission denied state with video test alternative
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(HudSurfaceDark)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = TelemetryCyan,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = "Camera permission required",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Allow camera access for live Malaysian road detection, or pick a prerecorded video below to evaluate safely.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    permissionsLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.CAMERA,
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        )
                                    )
                                },
                                modifier = Modifier.testTag("grant_camera_button"),
                            ) {
                                Text("Grant Camera Permission")
                            }
                            OutlinedButton(
                                onClick = {
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier.testTag("pick_video_permission_fallback"),
                            ) {
                                Icon(Icons.Rounded.VideoFile, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Load Test Video")
                            }
                        }
                    }
                }
            }

            // Live Detection Bounding Box Overlay
            DetectionOverlayCanvas(
                detections = frame.detections,
                showLaneGuide = settings.showLaneGuide,
                compactLabels = settings.compactOverlayLabels,
                showVehicleProximity = settings.showVehicleProximity,
                faces = if (settings.faceDetectionEnabled) frame.faces else emptyList(),
                modifier = Modifier.fillMaxSize(),
            )

            // Top HUD Telemetry Strip
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TelemetryMiniChip(
                        label = "${"%.1f".format(frame.fps)} FPS",
                        tint = TelemetryCyan,
                    )
                    TelemetryMiniChip(
                        label = "${frame.latencyMs} ms",
                        tint = if (frame.latencyMs < 90) SignalGreen else SignalAmber,
                    )
                    TelemetryMiniChip(
                        label = frame.inferenceMode.displayName,
                        tint = if (liveState.modelInfo.isLoaded) SignalGreen else SignalAmber,
                    )
                }
                if (location.isAvailable) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, if (location.isReliableFix) SignalGreen else SignalAmber),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.GpsFixed,
                                contentDescription = "GPS",
                                tint = if (location.isReliableFix) SignalGreen else SignalAmber,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "±${location.accuracyMeters?.toInt() ?: "?"}m",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // Video Test Active Pill
            if (liveState.videoTest.statusText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, TelemetryCyan),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.VideoFile,
                            contentDescription = null,
                            tint = TelemetryCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = liveState.videoTest.statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                        if (liveState.videoTest.isActive) {
                            IconButton(
                                onClick = onStopVideoTest,
                                modifier = Modifier.testTag("stop_video_test_button"),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Stop video test", tint = SignalRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Uncertainty Warning Strip
            if (frame.isUncertainScene && frame.detections.isNotEmpty()) {
                WarningStrip(
                    message = copy.uncertaintyAlert,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 48.dp, start = 12.dp, end = 12.dp),
                )
            }

            // Live Vehicle, Pedestrian, Road Sign & Face Age Badges
            if (settings.vehicleDetectionEnabled || settings.pedestrianDetectionEnabled ||
                settings.roadSignDetectionEnabled || settings.faceDetectionEnabled
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            bottom = if (liveState.videoTest.statusText.isNotBlank()) 56.dp else 12.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (settings.faceDetectionEnabled) {
                        FaceSummaryBadge(
                            childCount = frame.childFaceCount,
                            adultCount = frame.adultFaceCount,
                            totalFaces = frame.faces.size,
                            modifier = Modifier.testTag("live_face_summary_badge"),
                        )
                    }
                    if (settings.roadSignDetectionEnabled) {
                        RoadSignSummaryBadge(
                            roadSignCount = frame.roadSignCount,
                            countsByClass = frame.roadSignCountsByClass,
                            onnxModelLoaded = liveState.modelInfo.isLoaded,
                            modifier = Modifier.testTag("live_road_sign_summary_badge"),
                        )
                    }
                    if (settings.pedestrianDetectionEnabled) {
                        PedestrianSummaryBadge(
                            pedestrianCount = frame.pedestrianCount,
                            pedestrianCloseAhead = frame.pedestrianCloseAhead,
                            onnxModelLoaded = liveState.modelInfo.isLoaded,
                            showProximityWarning = settings.showVehicleProximity,
                            modifier = Modifier.testTag("live_pedestrian_summary_badge"),
                        )
                    }
                    if (settings.vehicleDetectionEnabled) {
                        VehicleSummaryBadge(
                            vehicleCount = frame.vehicleCount,
                            countsByClass = frame.vehicleCountsByClass,
                            leadVehicleClose = frame.leadVehicleClose,
                            showProximityWarning = settings.showVehicleProximity,
                            modifier = Modifier.testTag("live_vehicle_summary_badge"),
                        )
                    }
                }
            }
        }

        // Bottom Cockpit Control Deck
        Surface(
            color = HudSurfaceDark,
            border = BorderStroke(1.dp, HudBorderDark),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimarySignalBanner(
                    state = frame.primaryState,
                    confidence = frame.primaryConfidence,
                    stability = frame.primaryStability,
                    trackingId = frame.primaryTrackingId,
                    isUncertainScene = frame.isUncertainScene,
                    uncertaintyReason = frame.uncertaintyReason,
                    language = language,
                )

                // 2x2 Detection quick toggles (keeps every touch target >= 48dp on compact phones)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = settings.vehicleDetectionEnabled,
                            onClick = onToggleVehicles,
                            label = { Text("Vehicles", maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DirectionsCar,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VehicleBlueContainer,
                                selectedLabelColor = VehicleBlue,
                                selectedLeadingIconColor = VehicleBlue,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_vehicles_toggle_button"),
                        )
                        FilterChip(
                            selected = settings.pedestrianDetectionEnabled,
                            onClick = onTogglePedestrians,
                            label = { Text("Pedestrians", maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DirectionsWalk,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PedestrianContainer,
                                selectedLabelColor = PedestrianAccent,
                                selectedLeadingIconColor = PedestrianAccent,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_pedestrians_toggle_button"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = settings.roadSignDetectionEnabled,
                            onClick = onToggleRoadSigns,
                            label = { Text("Road Signs", maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Signpost,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RoadSignContainer,
                                selectedLabelColor = RoadSignOrange,
                                selectedLeadingIconColor = RoadSignOrange,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_road_signs_toggle_button"),
                        )
                        FilterChip(
                            selected = settings.faceDetectionEnabled,
                            onClick = onToggleFaces,
                            label = { Text("Faces (Age)", maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Face,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = FaceChildContainer,
                                selectedLabelColor = FaceChildAccent,
                                selectedLeadingIconColor = FaceChildAccent,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_faces_toggle_button"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (liveState.isMonitoring) onStopMonitoring() else onStartMonitoring()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (liveState.isMonitoring) SignalRed else SignalGreen,
                            contentColor = if (liveState.isMonitoring) Color.White else Color(0xFF062115),
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("live_toggle_monitoring_button"),
                    ) {
                        Icon(
                            if (liveState.isMonitoring) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (liveState.isMonitoring) "Stop" else "Monitor",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            IconButton(
                                onClick = {
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier.testTag("live_video_test_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.VideoFile,
                                    contentDescription = "Test prerecorded video",
                                    tint = TelemetryCyan,
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            IconButton(
                                onClick = onToggleVoice,
                                modifier = Modifier.testTag("live_voice_toggle_button"),
                            ) {
                                Icon(
                                    if (settings.voiceEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                    contentDescription = "Toggle voice alerts",
                                    tint = if (settings.voiceEnabled) SignalGreen else SignalAmber,
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            IconButton(
                                onClick = onToggleTorch,
                                modifier = Modifier.testTag("live_torch_toggle_button"),
                            ) {
                                Icon(
                                    if (settings.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                    contentDescription = "Toggle torch",
                                    tint = if (settings.torchEnabled) SignalAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            IconButton(
                                onClick = onToggleCameraFacing,
                                modifier = Modifier.testTag("live_switch_camera_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.Cameraswitch,
                                    contentDescription = "Switch front or rear camera",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
