package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Signpost
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.ApplicationSettingsEntity
import com.example.data.local.TrafficDetectionEntity
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AppLanguage
import com.example.domain.model.LocationSnapshot
import com.example.domain.model.SignalState
import com.example.ui.LiveUiState
import com.example.ui.components.PrimarySignalBanner
import com.example.ui.components.SafetyDisclaimerBanner
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryMiniChip
import com.example.ui.components.formatTimestamp
import com.example.ui.components.signalPalette
import com.example.ui.theme.FaceChildAccent
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.PedestrianAccent
import com.example.ui.theme.RoadSignOrange
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.VehicleBlue

@Composable
fun DashboardScreen(
    liveState: LiveUiState,
    settings: ApplicationSettingsEntity,
    location: LocationSnapshot,
    recentDetections: List<TrafficDetectionEntity>,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onOpenLiveCamera: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenModelConfig: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = AppLanguage.fromCode(settings.language)
    val copy = AppStrings.forLanguage(language)
    val frame = liveState.lastFrame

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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top Brand Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_launcher_icon),
                            contentDescription = "MyTrafficLight AI logo",
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop,
                        )
                        Column {
                            Text(
                                text = copy.appTitle,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = copy.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("dashboard_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Hero Road Telemetry Visual Card
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .clickable { onOpenLiveCamera() }
                        .testTag("dashboard_hero_card"),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, HudBorderDark),
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_road_hud),
                            contentDescription = "Malaysian road intersection monitoring preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0x660B0F17),
                                            Color(0xAA0B0F17),
                                            Color(0xEB0B0F17),
                                        )
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TelemetryMiniChip(
                                label = if (liveState.isMonitoring) "LIVE" else "STANDBY",
                                tint = if (liveState.isMonitoring) SignalGreen else SignalAmber,
                            )
                            TelemetryMiniChip(
                                label = when {
                                    liveState.modelInfo.isLoaded && liveState.modelInfo.isCoco80 -> "YOLO26N • COCO-80"
                                    liveState.modelInfo.isLoaded -> "YOLO26 ONNX"
                                    else -> "OPTICAL FALLBACK"
                                },
                                tint = TelemetryCyan,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column {
                                Text(
                                    text = if (liveState.isMonitoring) {
                                        "${"%.1f".format(frame.fps)} FPS  •  ${frame.latencyMs} ms"
                                    } else {
                                        "Ready for Camera / Video Input"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                )
                                Text(
                                    text = if (liveState.modelInfo.isLoaded) {
                                        liveState.modelInfo.modelName
                                    } else {
                                        copy.noModelHint
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = TelemetryCyan,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = "Open live camera",
                                    tint = Color(0xFF0B0F17),
                                    modifier = Modifier.padding(8.dp).size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Primary High-Contrast Signal Indicator
            item {
                PrimarySignalBanner(
                    state = frame.primaryState,
                    confidence = frame.primaryConfidence,
                    stability = frame.primaryStability,
                    trackingId = frame.primaryTrackingId,
                    isUncertainScene = frame.isUncertainScene,
                    uncertaintyReason = frame.uncertaintyReason,
                    language = language,
                )
            }

            // Primary Monitoring CTA Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = {
                            onStartMonitoring()
                            onOpenLiveCamera()
                        },
                        enabled = !liveState.isMonitoring,
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("start_monitoring_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalGreen,
                            contentColor = Color(0xFF062115),
                            disabledContainerColor = HudSurfaceElevated,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(copy.startMonitoring, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onStopMonitoring,
                        enabled = liveState.isMonitoring,
                        modifier = Modifier
                            .weight(0.75f)
                            .height(54.dp)
                            .testTag("stop_monitoring_button"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.5.dp,
                            if (liveState.isMonitoring) SignalRed else HudBorderDark,
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = SignalRed,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        ),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // System Status Telemetry Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(
                            label = "CAMERA",
                            value = if (liveState.isMonitoring) copy.cameraReady else copy.cameraOff,
                            accent = if (liveState.isMonitoring) SignalGreen else TelemetryCyan,
                            icon = Icons.Rounded.CameraAlt,
                            modifier = Modifier.weight(1f),
                        )
                        StatusPill(
                            label = "VOICE",
                            value = if (settings.voiceEnabled) copy.voiceOn else copy.voiceOff,
                            accent = if (settings.voiceEnabled) TelemetryCyan else SignalAmber,
                            icon = if (settings.voiceEnabled) Icons.Rounded.RecordVoiceOver else Icons.Rounded.VoiceOverOff,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val gpsLabel = when {
                            location.isReliableFix -> "${copy.gpsActive} (±${location.accuracyMeters?.toInt()}m)"
                            location.isAvailable -> "${copy.gpsLowAccuracy} (±${location.accuracyMeters?.toInt() ?: "?"}m)"
                            else -> copy.gpsUnavailable
                        }
                        val gpsAccent = when {
                            location.isReliableFix -> SignalGreen
                            location.isAvailable -> SignalAmber
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        StatusPill(
                            label = "GPS",
                            value = gpsLabel,
                            accent = gpsAccent,
                            icon = if (location.isAvailable) Icons.Rounded.GpsFixed else Icons.Rounded.GpsOff,
                            modifier = Modifier.weight(1f),
                        )
                        StatusPill(
                            label = "SPEED / FPS",
                            value = "${"%.1f".format(frame.fps)} fps • ${frame.latencyMs}ms",
                            accent = TelemetryCyan,
                            icon = Icons.Rounded.Memory,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val vehValue = when {
                            !settings.vehicleDetectionEnabled -> "Off"
                            frame.leadVehicleClose && settings.showVehicleProximity -> "${frame.vehicleCount} (Close ahead)"
                            frame.vehicleCount > 0 -> "${frame.vehicleCount} detected"
                            liveState.modelInfo.isLoaded -> "Active (YOLO26)"
                            else -> "Rear-lamp fallback"
                        }
                        StatusPill(
                            label = "VEHICLES",
                            value = vehValue,
                            accent = if (frame.leadVehicleClose && settings.showVehicleProximity) SignalAmber else VehicleBlue,
                            icon = Icons.Rounded.DirectionsCar,
                            modifier = Modifier.weight(1f),
                        )
                        val pedValue = when {
                            !settings.pedestrianDetectionEnabled -> "Off"
                            !liveState.modelInfo.isLoaded -> "ONNX required"
                            frame.pedestrianCloseAhead && settings.showVehicleProximity -> "${frame.pedestrianCount} (Ahead!)"
                            frame.pedestrianCount > 0 -> "${frame.pedestrianCount} detected"
                            else -> "Active (YOLO26)"
                        }
                        StatusPill(
                            label = "PEDESTRIANS",
                            value = pedValue,
                            accent = if (frame.pedestrianCloseAhead && settings.showVehicleProximity) SignalAmber else PedestrianAccent,
                            icon = Icons.Rounded.DirectionsWalk,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val signValue = when {
                            !settings.roadSignDetectionEnabled -> "Off"
                            !liveState.modelInfo.isLoaded -> "ONNX required"
                            frame.roadSignCount > 0 -> "${frame.roadSignCount} detected"
                            else -> "Active (stop/signs)"
                        }
                        StatusPill(
                            label = "ROAD SIGNS",
                            value = signValue,
                            accent = RoadSignOrange,
                            icon = Icons.Rounded.Signpost,
                            modifier = Modifier.weight(1f),
                        )
                        val faceValue = when {
                            !settings.faceDetectionEnabled -> "Off"
                            frame.faces.isNotEmpty() -> "${frame.childFaceCount}C / ${frame.adultFaceCount}A (est.)"
                            else -> "On-device ready"
                        }
                        StatusPill(
                            label = "FACES (AGE)",
                            value = faceValue,
                            accent = FaceChildAccent,
                            icon = Icons.Rounded.Face,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Quick Cockpit Modules Grid
            item {
                Text(
                    text = "Quick Modules",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuickModuleTile(
                            title = "Live AI Camera",
                            subtitle = "YOLO26 & Video Test",
                            icon = Icons.Rounded.VideoFile,
                            accent = TelemetryCyan,
                            onClick = onOpenLiveCamera,
                            modifier = Modifier.weight(1f).testTag("tile_live_camera"),
                        )
                        QuickModuleTile(
                            title = "GPS Map",
                            subtitle = "Recorded junctions",
                            icon = Icons.Rounded.Map,
                            accent = SignalGreen,
                            onClick = onOpenMap,
                            modifier = Modifier.weight(1f).testTag("tile_gps_map"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuickModuleTile(
                            title = "Statistics",
                            subtitle = "Signal breakdown",
                            icon = Icons.Rounded.Analytics,
                            accent = SignalAmber,
                            onClick = onOpenStatistics,
                            modifier = Modifier.weight(1f).testTag("tile_statistics"),
                        )
                        QuickModuleTile(
                            title = "AI Model Config",
                            subtitle = "Import .onnx weights",
                            icon = Icons.Rounded.Memory,
                            accent = SignalRed,
                            onClick = onOpenModelConfig,
                            modifier = Modifier.weight(1f).testTag("tile_model_config"),
                        )
                    }
                }
            }

            // Recent Activity Preview
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Recent Detections",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenHistory,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("View All", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (recentDetections.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = HudSurfaceDark,
                        border = BorderStroke(1.dp, HudBorderDark),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = TelemetryCyan.copy(alpha = 0.7f),
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = "No detections logged yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Tap Start Monitoring or run a prerecorded video test to begin logging signals.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(recentDetections.take(4), key = { it.detectionId }) { det ->
                    val state = SignalState.fromCode(det.signalState)
                    val palette = signalPalette(state)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurfaceElevated,
                        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.6f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(palette.color)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${det.signalState} • ${det.objectClass}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                                    color = palette.color,
                                )
                                Text(
                                    text = "Track #${det.trackingId}  •  ${formatTimestamp(det.timestamp)}  •  ${det.modelMode}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${(det.confidence * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // Mandatory Safety Disclaimer
            item {
                SafetyDisclaimerBanner(language = language)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun QuickModuleTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, HudBorderDark),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
