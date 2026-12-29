package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ai.LoadedModelInfo
import com.example.data.local.ApplicationSettingsEntity
import com.example.data.map.OfflineMapInfo
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AppLanguage
import com.example.domain.model.CameraResolutionPreset
import com.example.domain.model.SignalState
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TelemetryCyan

// -------------------- Settings Hub --------------------

@Composable
fun SettingsHubScreen(
    settings: ApplicationSettingsEntity,
    modelInfo: LoadedModelInfo,
    offlineMapInfo: OfflineMapInfo = OfflineMapInfo(),
    onOpenModelConfig: () -> Unit,
    onOpenOfflineMap: () -> Unit = {},
    onOpenCameraSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onOpenLanguageSettings: () -> Unit,
    onOpenAboutHelp: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = AppLanguage.fromCode(settings.language)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text("Settings", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Configure YOLO26 model, camera, voice alerts & language",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
            }

            item {
                SettingsMenuRow(
                    title = "AI Model Configuration",
                    subtitle = if (modelInfo.isLoaded) modelInfo.modelName else "Optical fallback • Tap to import .onnx",
                    icon = Icons.Rounded.Memory,
                    accent = TelemetryCyan,
                    onClick = onOpenModelConfig,
                    tag = "settings_model_row",
                )
            }
            item {
                SettingsMenuRow(
                    title = "Offline OpenStreetMap",
                    subtitle = when {
                        offlineMapInfo.isLoaded && settings.useOfflineMap -> "Offline active • ${offlineMapInfo.fileName}"
                        offlineMapInfo.isLoaded -> "Uploaded (${offlineMapInfo.fileName}) • Online active"
                        else -> "Upload .mbtiles, .sqlite, .zip or .gemf archive"
                    },
                    icon = Icons.Rounded.Map,
                    accent = if (offlineMapInfo.isLoaded && settings.useOfflineMap) SignalGreen else TelemetryCyan,
                    onClick = onOpenOfflineMap,
                    tag = "settings_offline_map_row",
                )
            }
            item {
                SettingsMenuRow(
                    title = "Camera Settings",
                    subtitle = "${settings.cameraResolution} • ${if (settings.useFrontCamera) "Front" else "Rear"} camera",
                    icon = Icons.Rounded.CameraAlt,
                    accent = SignalGreen,
                    onClick = onOpenCameraSettings,
                    tag = "settings_camera_row",
                )
            }
            item {
                SettingsMenuRow(
                    title = "Voice Assistant Settings",
                    subtitle = "${if (settings.voiceEnabled) "Enabled" else "Muted"} • ${settings.voiceCooldownSeconds}s cooldown",
                    icon = Icons.Rounded.RecordVoiceOver,
                    accent = SignalAmber,
                    onClick = onOpenVoiceSettings,
                    tag = "settings_voice_row",
                )
            }
            item {
                SettingsMenuRow(
                    title = "Language Settings",
                    subtitle = "${language.displayName} (TTS & UI alerts)",
                    icon = Icons.Rounded.Language,
                    accent = TelemetryCyan,
                    onClick = onOpenLanguageSettings,
                    tag = "settings_language_row",
                )
            }
            item {
                SettingsMenuRow(
                    title = "About and Help",
                    subtitle = "Safety notice, YOLO26 training, Malaysian road guide",
                    icon = Icons.Rounded.HelpOutline,
                    accent = SignalGreen,
                    onClick = onOpenAboutHelp,
                    tag = "settings_about_row",
                )
            }
            item {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onClearHistory,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_clear_history_button"),
                    border = BorderStroke(1.dp, SignalRed.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalRed),
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Clear All Detection History")
                }
            }
        }
    }
}

@Composable
private fun SettingsMenuRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, HudBorderDark),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accent)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SubScreenHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("subscreen_back_button")) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
        }
        Column {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
        }
    }
}

// -------------------- 6. AI Model Configuration --------------------

@Composable
fun ModelConfigScreen(
    settings: ApplicationSettingsEntity,
    modelInfo: LoadedModelInfo,
    downloadProgress: Float? = null,
    onImportOnnx: (android.net.Uri) -> Unit,
    onLoadDefaultYolo26n: () -> Unit = {},
    onClearModel: () -> Unit,
    onUpdateSettings: ((ApplicationSettingsEntity) -> ApplicationSettingsEntity) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val onnxPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportOnnx(uri)
    }

    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SubScreenHeader("AI Model Configuration", "YOLO26 ONNX Runtime Mobile", onBack) }

            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = HudSurfaceElevated,
                    border = BorderStroke(1.dp, if (modelInfo.isLoaded) SignalGreen else SignalAmber),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (modelInfo.isLoaded) "Active Model: ${modelInfo.modelName}" else "No YOLO26 Model Loaded",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (modelInfo.isLoaded) SignalGreen else SignalAmber,
                        )
                        Text(modelInfo.statusMessage, style = MaterialTheme.typography.bodyMedium)
                        val sourcePart = if (modelInfo.sourceLabel.isNotBlank()) "  •  ${modelInfo.sourceLabel}" else ""
                        val headPart = if (modelInfo.isEndToEnd) "  •  NMS-free E2E" else ""
                        Text(
                            "Backend: ${modelInfo.backend}  •  ${modelInfo.inputSize}x${modelInfo.inputSize}$headPart$sourcePart",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                        )
                        if (modelInfo.isLoaded && modelInfo.isCoco80) {
                            Text(
                                "Note: Pretrained yolo26n.onnx (COCO-80) detects cars, motorcycles, buses, trucks, bicycles, pedestrians & traffic light housings. Import a fine-tuned 21-class Malaysian .onnx model for red/amber/green lamp states.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber,
                            )
                        }
                        if (downloadProgress != null) {
                            LinearProgressIndicator(
                                progress = { downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().testTag("model_download_progress"),
                            )
                        }
                        if (modelInfo.error != null) {
                            Text("Error: ${modelInfo.error}", style = MaterialTheme.typography.labelSmall, color = SignalRed)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onnxPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.weight(1f).testTag("import_onnx_button"),
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Import .onnx")
                            }
                            if (modelInfo.isLoaded) {
                                OutlinedButton(
                                    onClick = onClearModel,
                                    modifier = Modifier.testTag("clear_onnx_button"),
                                ) {
                                    Text("Unload")
                                }
                            }
                        }
                        if (!modelInfo.isLoaded || !modelInfo.isBundledAsset) {
                            OutlinedButton(
                                onClick = onLoadDefaultYolo26n,
                                enabled = downloadProgress == null,
                                modifier = Modifier.fillMaxWidth().testTag("load_default_yolo26n_button"),
                            ) {
                                Text("Auto-Load Bundled yolo26n.onnx")
                            }
                        }
                    }
                }
            }

            item {
                SettingSliderCard(
                    title = "Confidence Threshold",
                    valueLabel = "${(settings.confidenceThreshold * 100).toInt()}%",
                    value = settings.confidenceThreshold,
                    range = 0.20f..0.90f,
                    onChange = { v -> onUpdateSettings { it.copy(confidenceThreshold = v) } },
                )
            }
            item {
                SettingSliderCard(
                    title = "NMS IoU Threshold",
                    valueLabel = "${"%.2f".format(settings.nmsIouThreshold)}",
                    value = settings.nmsIouThreshold,
                    range = 0.20f..0.75f,
                    onChange = { v -> onUpdateSettings { it.copy(nmsIouThreshold = v) } },
                )
            }
            item {
                SettingSliderCard(
                    title = "Frame Skipping (Battery / Heat Control)",
                    valueLabel = "1 of every ${settings.frameSkip} frames",
                    value = settings.frameSkip.toFloat(),
                    range = 1f..5f,
                    steps = 3,
                    onChange = { v -> onUpdateSettings { it.copy(frameSkip = v.toInt().coerceIn(1, 5)) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Hardware Acceleration (NNAPI / GPU)",
                    subtitle = "Automatically falls back to CPU if unsupported on device",
                    checked = settings.useGpuAcceleration,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(useGpuAcceleration = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Vehicle Detection",
                    subtitle = "Detects car, motorcycle, bus, truck, van, lorry, bicycle & ambulance (COCO-80 or 20/21-class ONNX; rear-lamp fallback otherwise)",
                    checked = settings.vehicleDetectionEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(vehicleDetectionEnabled = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Pedestrian Detection",
                    subtitle = "Detects pedestrians/persons using YOLO26 21-class or COCO-80 ONNX models (no synthetic optical fallback)",
                    checked = settings.pedestrianDetectionEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(pedestrianDetectionEnabled = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Road-User Proximity Warning",
                    subtitle = "Highlights close vehicles and pedestrians in the forward corridor using relative box scale (non-radar estimate)",
                    checked = settings.showVehicleProximity,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(showVehicleProximity = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Road Sign Detection",
                    subtitle = "Detects stop signs on bundled yolo26n.onnx (COCO-80) and all 6 Malaysian road signs on custom 27-class .onnx models",
                    checked = settings.roadSignDetectionEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(roadSignDetectionEnabled = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Face Detection (Child / Adult est.)",
                    subtitle = "Runs strictly on-device in memory using ML Kit + bundled FastFace INT8 ONNX to estimate Child (<18) or Adult age group. No images are saved or uploaded.",
                    checked = settings.faceDetectionEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(faceDetectionEnabled = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Auto-Load Bundled Offline Map",
                    subtitle = "Automatically loads bundled offline map archives from app assets on startup. Bulk downloading from tile.openstreetmap.org is disabled to comply with OpenStreetMap policy.",
                    checked = settings.autoOfflineMapEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(autoOfflineMapEnabled = checked) } },
                )
            }
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = HudSurfaceDark,
                    border = BorderStroke(1.dp, HudBorderDark),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Supported Model Formats", style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
                        Text(
                            "• 27-class custom Malaysian model (signals + vehicles + pedestrian + 6 road signs)\n• 21-class model (signals + vehicles + pedestrian)\n• 20-class model (signals + vehicles)\n• 12-class signal-only model (backward compatible)\n• Standard 80-class COCO YOLO model (auto-maps person→pedestrian, stop sign, car, motorcycle, bus, truck, bicycle & traffic light)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// -------------------- 7. Camera Settings --------------------

@Composable
fun CameraSettingsScreen(
    settings: ApplicationSettingsEntity,
    onUpdateSettings: ((ApplicationSettingsEntity) -> ApplicationSettingsEntity) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SubScreenHeader("Camera Settings", "Resolution, lens & HUD guides", onBack) }
            item {
                SettingToggleCard(
                    title = "Use Front Camera",
                    subtitle = "Switch to front-facing sensor for desk or simulator testing",
                    checked = settings.useFrontCamera,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(useFrontCamera = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Enable Torch (Rear Camera)",
                    subtitle = "Helpful only for close-range dark testing — avoid dazzling traffic",
                    checked = settings.torchEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(torchEnabled = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Show Lane ROI Guide",
                    subtitle = "Draws dashed windshield-alignment & upper gantry ROI lines",
                    checked = settings.showLaneGuide,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(showLaneGuide = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Compact Bounding Labels",
                    subtitle = "Show short '#ID RED 85%' badges on crowded intersections",
                    checked = settings.compactOverlayLabels,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(compactOverlayLabels = checked) } },
                )
            }
            item {
                Text("Target Resolution", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CameraResolutionPreset.entries.forEach { preset ->
                        val selected = settings.cameraResolution.equals(preset.code, ignoreCase = true)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onUpdateSettings { it.copy(cameraResolution = preset.code) } },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) TelemetryCyan.copy(alpha = 0.16f) else HudSurfaceElevated,
                            border = BorderStroke(1.dp, if (selected) TelemetryCyan else HudBorderDark),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (selected) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(preset.label, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

// -------------------- 8. Voice Assistant Settings --------------------

@Composable
fun VoiceSettingsScreen(
    settings: ApplicationSettingsEntity,
    onUpdateSettings: ((ApplicationSettingsEntity) -> ApplicationSettingsEntity) -> Unit,
    onTestVoice: (SignalState) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = AppLanguage.fromCode(settings.language)
    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SubScreenHeader("Voice Assistant Settings", "Hands-free TTS alerts & chimes", onBack) }
            item {
                SettingToggleCard(
                    title = "Enable Voice Announcements",
                    subtitle = "Spoken alerts using Android Text-to-Speech (${language.displayName})",
                    checked = settings.voiceEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(voiceEnabled = checked) } },
                )
            }
            item {
                SettingToggleCard(
                    title = "Enable Audio Alert Chime",
                    subtitle = "Plays a short tone before each spoken traffic signal alert",
                    checked = settings.alertEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(alertEnabled = checked) } },
                )
            }
            item {
                SettingSliderCard(
                    title = "Announcement Cooldown Interval",
                    valueLabel = "${settings.voiceCooldownSeconds} seconds",
                    value = settings.voiceCooldownSeconds.toFloat(),
                    range = 3f..20f,
                    steps = 16,
                    onChange = { v -> onUpdateSettings { it.copy(voiceCooldownSeconds = v.toInt().coerceIn(3, 20)) } },
                )
            }
            item {
                Text("Preview Voice Phrases (${language.displayName})", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        SignalState.RED to SignalRed,
                        SignalState.AMBER to SignalAmber,
                        SignalState.GREEN to SignalGreen,
                        SignalState.UNKNOWN to TelemetryCyan,
                    ).forEach { (state, color) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = HudSurfaceElevated,
                            border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(state.code, style = MaterialTheme.typography.labelLarge, color = color)
                                    Text(
                                        AppStrings.voicePhrase(language, state),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onTestVoice(state) },
                                    modifier = Modifier.testTag("test_voice_${state.code.lowercase()}"),
                                ) {
                                    Text("Speak")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// -------------------- 9. Language Settings --------------------

@Composable
fun LanguageSettingsScreen(
    settings: ApplicationSettingsEntity,
    onUpdateSettings: ((ApplicationSettingsEntity) -> ApplicationSettingsEntity) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = AppLanguage.fromCode(settings.language)
    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SubScreenHeader("Language Settings", "UI labels & TTS voice locale", onBack)
            AppLanguage.entries.forEach { lang ->
                val selected = active == lang
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onUpdateSettings { it.copy(language = lang.code) } }
                        .testTag("language_option_${lang.code}"),
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) TelemetryCyan.copy(alpha = 0.16f) else HudSurfaceElevated,
                    border = BorderStroke(1.5.dp, if (selected) TelemetryCyan else HudBorderDark),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (selected) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column {
                            Text(lang.displayName, style = MaterialTheme.typography.titleLarge)
                            Text(
                                AppStrings.voicePhrase(lang, SignalState.RED),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, HudBorderDark),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SettingSliderCard(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, HudBorderDark),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = TelemetryCyan)
            }
            Slider(
                value = value,
                onValueChange = onChange,
                valueRange = range,
                steps = steps,
            )
        }
    }
}
