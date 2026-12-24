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
import com.example.domain.model.AppLanguage
import com.example.domain.model.SignalState
import com.example.domain.model.TrackedDetection
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceElevated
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
    modifier: Modifier = Modifier,
) {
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

            // Draw bounding boxes with crisp automotive corner reticles
            for (det in detections) {
                val left = det.box.left * w
                val top = det.box.top * h
                val boxW = (det.box.right - det.box.left) * w
                val boxH = (det.box.bottom - det.box.top) * h
                val color = signalPalette(det.signalState).color
                val strokeWidth = if (det.isPrimary) 5f else 3f

                drawRoundRect(
                    color = color.copy(alpha = if (det.isPrimary) 0.16f else 0.08f),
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
        }

        // Responsive label positioning driven by container size rather than hardcoded screen dims
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            val maxW = maxWidth
            val maxH = maxHeight
            for (det in detections.take(6)) {
                val color = signalPalette(det.signalState).color
                val text = if (compactLabels) {
                    "#${det.trackingId} ${det.signalState.code} ${(det.confidence * 100).toInt()}%"
                } else {
                    "#${det.trackingId} ${det.objectClass} • ${(det.confidence * 100).toInt()}%"
                }
                val xDp = (maxW * det.box.left).coerceIn(4.dp, (maxW - 140.dp).coerceAtLeast(4.dp))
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
        }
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
