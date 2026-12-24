package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AgeGroup
import com.example.domain.model.AppLanguage
import com.example.domain.model.DetectionCategory
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.SignalState
import com.example.domain.model.TrackedDetection
import com.example.domain.model.VehicleProximity
import com.example.domain.model.YoloClassLabels
import com.example.ui.theme.FaceAdultAccent
import com.example.ui.theme.FaceAdultBorder
import com.example.ui.theme.FaceAdultContainer
import com.example.ui.theme.FaceChildAccent
import com.example.ui.theme.FaceChildBorder
import com.example.ui.theme.FaceChildContainer
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.PedestrianAccent
import com.example.ui.theme.PedestrianBorder
import com.example.ui.theme.PedestrianContainer
import com.example.ui.theme.RoadSignBorder
import com.example.ui.theme.RoadSignContainer
import com.example.ui.theme.RoadSignOrange
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberBorder
import com.example.ui.theme.SignalAmberContainer
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenBorder
import com.example.ui.theme.SignalGreenContainer
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalRedBorder
import com.example.ui.theme.SignalRedContainer
import com.example.ui.theme.SignalUnknown
import com.example.ui.theme.SignalUnknownBorder
import com.example.ui.theme.SignalUnknownContainer
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.VehicleBlue
import com.example.ui.theme.VehicleBlueBorder
import com.example.ui.theme.VehicleBlueContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SignalPalette(
    val color: Color,
    val container: Color,
    val border: Color,
)

fun signalPalette(state: SignalState): SignalPalette = when (state) {
    SignalState.RED -> SignalPalette(SignalRed, SignalRedContainer, SignalRedBorder)
    SignalState.AMBER -> SignalPalette(SignalAmber, SignalAmberContainer, SignalAmberBorder)
    SignalState.GREEN -> SignalPalette(SignalGreen, SignalGreenContainer, SignalGreenBorder)
    SignalState.UNKNOWN -> SignalPalette(SignalUnknown, SignalUnknownContainer, SignalUnknownBorder)
}

fun formatTimestamp(ms: Long, pattern: String = "HH:mm:ss"): String =
    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))

/**
 * Miniature illuminated traffic-light beacon showing all 3 lamps clearly.
 */
@Composable
fun TrafficBeaconIndicator(
    state: SignalState,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
) {
    val redOn = state == SignalState.RED
    val amberOn = state == SignalState.AMBER
    val greenOn = state == SignalState.GREEN

    val redColor by animateColorAsState(if (redOn) SignalRed else SignalRed.copy(alpha = 0.16f), spring(), label = "red")
    val amberColor by animateColorAsState(if (amberOn) SignalAmber else SignalAmber.copy(alpha = 0.16f), spring(), label = "amber")
    val greenColor by animateColorAsState(if (greenOn) SignalGreen else SignalGreen.copy(alpha = 0.16f), spring(), label = "green")

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0A0E16),
        border = BorderStroke(1.5.dp, HudBorderDark),
    ) {
        if (horizontal) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LampDot(redColor, redOn)
                LampDot(amberColor, amberOn)
                LampDot(greenColor, greenOn)
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LampDot(redColor, redOn)
                LampDot(amberColor, amberOn)
                LampDot(greenColor, greenOn)
            }
        }
    }
}

@Composable
private fun LampDot(color: Color, lit: Boolean) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(color)
            .then(
                if (lit) Modifier.border(2.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                else Modifier
            )
    )
}

/**
 * Large high-contrast signal status card optimized for instant peripheral legibility.
 */
@Composable
fun PrimarySignalBanner(
    state: SignalState,
    confidence: Float,
    stability: Float,
    trackingId: Int?,
    isUncertainScene: Boolean,
    uncertaintyReason: String?,
    language: AppLanguage,
    modifier: Modifier = Modifier,
) {
    val palette = signalPalette(if (isUncertainScene) SignalState.UNKNOWN else state)
    val title = if (isUncertainScene) {
        AppStrings.signalTitle(language, SignalState.UNKNOWN)
    } else {
        AppStrings.signalTitle(language, state)
    }
    val subtitle = when {
        isUncertainScene && !uncertaintyReason.isNullOrBlank() -> uncertaintyReason
        isUncertainScene -> AppStrings.forLanguage(language).uncertaintyAlert
        else -> AppStrings.signalSubtitle(language, state)
    }

    val borderColor by animateColorAsState(palette.border, spring(), label = "border")
    val bgColor by animateColorAsState(palette.container, spring(), label = "bg")

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = bgColor,
        border = BorderStroke(1.5.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TrafficBeaconIndicator(state = if (isUncertainScene) SignalState.UNKNOWN else state)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TelemetryMiniChip(
                        label = if (confidence > 0f) "${(confidence * 100).toInt()}% CONF" else "-- CONF",
                        tint = palette.color,
                    )
                    if (stability > 0f) {
                        TelemetryMiniChip(
                            label = "${(stability * 100).toInt()}% STAB",
                            tint = TelemetryCyan,
                        )
                    }
                    if (trackingId != null) {
                        TelemetryMiniChip(
                            label = "ID #$trackingId",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TelemetryMiniChip(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = Color.Black.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    value: String,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SafetyDisclaimerBanner(
    language: AppLanguage,
    modifier: Modifier = Modifier,
) {
    val copy = AppStrings.forLanguage(language)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SignalAmberContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, SignalAmberBorder),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "Safety Notice",
                tint = SignalAmber,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = copy.safetyBannerTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalAmber,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = copy.safetyBannerBody,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                )
            }
        }
    }
}

/**
 * Live bounding-box overlay drawn cleanly over CameraX PreviewView or Video Test frame.
 */
@Composable
fun DetectionOverlayCanvas(
    detections: List<TrackedDetection>,
    showLaneGuide: Boolean,
    compactLabels: Boolean,
    showVehicleProximity: Boolean = true,
    faces: List<FaceDetectionResult> = emptyList(),
    modifier: Modifier = Modifier,
) {
    fun colorFor(det: TrackedDetection): Color = when {
        det.category == DetectionCategory.ROAD_SIGN -> RoadSignOrange
        det.category == DetectionCategory.PEDESTRIAN &&
            showVehicleProximity &&
            det.isInPath &&
            det.proximity == VehicleProximity.CLOSE -> SignalAmber
        det.category == DetectionCategory.PEDESTRIAN -> PedestrianAccent
        det.category == DetectionCategory.VEHICLE &&
            showVehicleProximity &&
            det.isInPath &&
            det.proximity == VehicleProximity.CLOSE -> SignalAmber
        det.category == DetectionCategory.VEHICLE -> VehicleBlue
        else -> signalPalette(det.signalState).color
    }

    fun colorForFace(face: FaceDetectionResult): Color = when (face.ageGroup) {
        AgeGroup.CHILD -> FaceChildAccent
        AgeGroup.ADULT -> FaceAdultAccent
        AgeGroup.UNKNOWN -> SignalUnknown
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Optional lane-context guide lines (assists camera alignment on windshield mount)
            if (showLaneGuide) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 12f), 0f)
                drawLine(
                    color = TelemetryCyan.copy(alpha = 0.28f),
                    start = Offset(w * 0.28f, h * 0.08f),
                    end = Offset(w * 0.14f, h * 0.72f),
                    strokeWidth = 2f,
                    pathEffect = dash,
                )
                drawLine(
                    color = TelemetryCyan.copy(alpha = 0.28f),
                    start = Offset(w * 0.72f, h * 0.08f),
                    end = Offset(w * 0.86f, h * 0.72f),
                    strokeWidth = 2f,
                    pathEffect = dash,
                )
                // Upper search zone divider indicating typical gantry ROI
                drawLine(
                    color = TelemetryCyan.copy(alpha = 0.20f),
                    start = Offset(0f, h * 0.72f),
                    end = Offset(w, h * 0.72f),
                    strokeWidth = 1.5f,
                    pathEffect = dash,
                )
            }

            // Draw bounding boxes with crisp automotive corner accents
            for (det in detections) {
                val left = det.box.left * w
                val top = det.box.top * h
                val boxW = (det.box.right - det.box.left) * w
                val boxH = (det.box.bottom - det.box.top) * h
                val color = colorFor(det)
                val isCloseRoadUser = (det.category == DetectionCategory.VEHICLE || det.category == DetectionCategory.PEDESTRIAN) &&
                    det.isInPath && det.proximity == VehicleProximity.CLOSE
                val strokeWidth = if (det.isPrimary || isCloseRoadUser) 5f else 3f

                drawRoundRect(
                    color = color.copy(alpha = if (det.isPrimary || isCloseRoadUser) 0.15f else 0.07f),
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(10f, 10f),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(10f, 10f),
                    style = Stroke(width = strokeWidth),
                )
            }

            // Draw on-device face detection bounding boxes (Child / Adult estimate)
            for (face in faces) {
                val left = face.box.left * w
                val top = face.box.top * h
                val boxW = (face.box.right - face.box.left) * w
                val boxH = (face.box.bottom - face.box.top) * h
                val color = colorForFace(face)
                drawRoundRect(
                    color = color.copy(alpha = 0.12f),
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(12f, 12f),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(12f, 12f),
                    style = Stroke(width = 3.5f),
                )
            }
        }

        // Responsive label positioning driven by container size rather than hardcoded screen dims
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            val maxW = maxWidth
            val maxH = maxHeight
            for (det in detections.take(12)) {
                val color = colorFor(det)
                val text = when {
                    det.category == DetectionCategory.ROAD_SIGN -> {
                        val name = YoloClassLabels.displayLabel(det.objectClass)
                        if (compactLabels) "#${det.trackingId} $name"
                        else "#${det.trackingId} $name ${(det.confidence * 100).toInt()}%"
                    }
                    det.category == DetectionCategory.VEHICLE || det.category == DetectionCategory.PEDESTRIAN -> {
                        val name = YoloClassLabels.displayLabel(det.objectClass)
                        val prox = if (showVehicleProximity && det.proximity != null) " • ${det.proximity.label}" else ""
                        if (compactLabels) "#${det.trackingId} $name$prox"
                        else "#${det.trackingId} $name ${(det.confidence * 100).toInt()}%$prox"
                    }
                    compactLabels -> "#${det.trackingId} ${det.signalState.code} ${(det.confidence * 100).toInt()}%"
                    else -> "#${det.trackingId} ${det.objectClass} • ${(det.confidence * 100).toInt()}%"
                }
                val xDp = (maxW * det.box.left).coerceIn(4.dp, (maxW - 148.dp).coerceAtLeast(4.dp))
                val yDp = (maxH * det.box.top - 22.dp).coerceIn(4.dp, (maxH - 28.dp).coerceAtLeast(4.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.80f),
                    border = BorderStroke(1.dp, color),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = xDp, top = yDp),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            for (face in faces.take(6)) {
                val color = colorForFace(face)
                val ageText = when (face.ageGroup) {
                    AgeGroup.CHILD -> if (compactLabels) "CHILD (est.)" else "CHILD (est.) ~${face.estimatedAge.toInt()}y"
                    AgeGroup.ADULT -> if (compactLabels) "ADULT (est.)" else "ADULT (est.) ~${face.estimatedAge.toInt()}y"
                    AgeGroup.UNKNOWN -> "FACE"
                }
                val xDp = (maxW * face.box.left).coerceIn(4.dp, (maxW - 148.dp).coerceAtLeast(4.dp))
                val yDp = (maxH * face.box.top - 22.dp).coerceIn(4.dp, (maxH - 28.dp).coerceAtLeast(4.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, color),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = xDp, top = yDp),
                ) {
                    Text(
                        text = ageText,
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun VehicleSummaryBadge(
    vehicleCount: Int,
    countsByClass: Map<String, Int>,
    leadVehicleClose: Boolean,
    showProximityWarning: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = if (showProximityWarning && leadVehicleClose) SignalAmber else VehicleBlue
    val container = if (showProximityWarning && leadVehicleClose) SignalAmberContainer else VehicleBlueContainer
    val border = if (showProximityWarning && leadVehicleClose) SignalAmberBorder else VehicleBlueBorder
    val breakdown = countsByClass.entries
        .sortedByDescending { it.value }
        .take(3)
        .joinToString(" • ") { "${it.value} ${it.key}" }
    val headline = when {
        showProximityWarning && leadVehicleClose -> "VEHICLE CLOSE AHEAD ($vehicleCount)"
        vehicleCount > 0 -> "$vehicleCount VEHICLES • $breakdown"
        else -> "No vehicles in frame"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = container.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PedestrianSummaryBadge(
    pedestrianCount: Int,
    pedestrianCloseAhead: Boolean,
    onnxModelLoaded: Boolean,
    showProximityWarning: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = if (showProximityWarning && pedestrianCloseAhead) SignalAmber else PedestrianAccent
    val container = if (showProximityWarning && pedestrianCloseAhead) SignalAmberContainer else PedestrianContainer
    val border = if (showProximityWarning && pedestrianCloseAhead) SignalAmberBorder else PedestrianBorder
    val headline = when {
        !onnxModelLoaded -> "Pedestrians: ONNX req."
        showProximityWarning && pedestrianCloseAhead -> "PEDESTRIAN AHEAD ($pedestrianCount)"
        pedestrianCount == 1 -> "1 PEDESTRIAN"
        pedestrianCount > 1 -> "$pedestrianCount PEDESTRIANS"
        else -> "No pedestrians"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = container.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun RoadSignSummaryBadge(
    roadSignCount: Int,
    countsByClass: Map<String, Int>,
    onnxModelLoaded: Boolean,
    modifier: Modifier = Modifier,
) {
    val breakdown = countsByClass.entries
        .sortedByDescending { it.value }
        .take(2)
        .joinToString(" • ") { "${it.value} ${it.key}" }
    val headline = when {
        !onnxModelLoaded -> "Road signs: ONNX req."
        roadSignCount > 0 -> "$roadSignCount SIGN${if (roadSignCount > 1) "S" else ""} • $breakdown"
        else -> "No road signs"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = RoadSignContainer.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, RoadSignBorder),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.labelSmall,
            color = RoadSignOrange,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FaceSummaryBadge(
    childCount: Int,
    adultCount: Int,
    totalFaces: Int,
    modifier: Modifier = Modifier,
) {
    val accent = if (childCount > 0) FaceChildAccent else FaceAdultAccent
    val container = if (childCount > 0) FaceChildContainer else FaceAdultContainer
    val border = if (childCount > 0) FaceChildBorder else FaceAdultBorder
    val headline = when {
        totalFaces == 0 -> "No faces (on-device est.)"
        childCount > 0 && adultCount > 0 -> "$childCount child • $adultCount adult (est.)"
        childCount > 0 -> "$childCount child (est.)"
        adultCount > 0 -> "$adultCount adult (est.)"
        else -> "$totalFaces face${if (totalFaces > 1) "s" else ""} (est.)"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = container.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun WarningStrip(
    message: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = SignalRedContainer,
        border = BorderStroke(1.dp, SignalRedBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = "Warning",
                tint = SignalRed,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                color = SignalRed,
            )
        }
    }
}
