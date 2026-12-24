package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.TrafficDetectionEntity
import com.example.domain.model.LocationSnapshot
import com.example.domain.model.SignalState
import com.example.ui.components.formatTimestamp
import com.example.ui.components.signalPalette
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TelemetryCyan
import kotlin.math.cos
import kotlin.math.max

/**
 * Interactive GPS Monitoring Map displaying recorded traffic signal locations.
 * Works immediately offline with zero API key crashes using a pan/zoom telemetry grid,
 * and allows opening any detection directly in Google Maps.
 * Full Google Maps Compose integration instructions live in documentation/GOOGLE_MAPS_SETUP.md.
 */
@Composable
fun GpsMapScreen(
    geotagged: List<TrafficDetectionEntity>,
    currentLocation: LocationSnapshot,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var selectedPin by remember { mutableStateOf<TrafficDetectionEntity?>(null) }

    // Default reference center: Kuala Lumpur city center if no GPS fix yet
    val refLat = currentLocation.latitude
        ?: geotagged.firstOrNull()?.latitude
        ?: 3.1390
    val refLon = currentLocation.longitude
        ?: geotagged.firstOrNull()?.longitude
        ?: 101.6869

    val cosLat = cos(Math.toRadians(refLat)).coerceAtLeast(0.1)

    // Compute dynamic span covering recorded pins nicely
    val spanDeg = remember(geotagged, refLat, refLon) {
        if (geotagged.isEmpty()) 0.015
        else {
            val maxLatD = geotagged.maxOf { kotlin.math.abs((it.latitude ?: refLat) - refLat) }
            val maxLonD = geotagged.maxOf { kotlin.math.abs((it.longitude ?: refLon) - refLon) }
            max(0.008, max(maxLatD, maxLonD) * 2.4)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("map_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text("GPS Monitoring Map", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${geotagged.size} geotagged signals • ${"%.4f".format(refLat)}, ${"%.4f".format(refLon)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan,
                    )
                }
            }
            IconButton(
                onClick = {
                    scale = 1f
                    offsetX = 0f
                    offsetY = 0f
                },
                modifier = Modifier.testTag("map_recenter_button"),
            ) {
                Icon(Icons.Rounded.MyLocation, contentDescription = "Recenter", tint = TelemetryCyan)
            }
        }

        // Accuracy Honesty Notice
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            shape = RoundedCornerShape(10.dp),
            color = HudSurfaceElevated,
            border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Warning, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                Text(
                    "Pin positions reflect device GPS at capture time. Detections with ±>25m accuracy are flagged low-confidence.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Interactive Coordinate Grid Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0A1019))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(0.6f, 6f)
                        offsetX += pan.x
                        offsetY += pan.y
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w / 2f + offsetX
                val cy = h / 2f + offsetY
                val half = (minOf(w, h) / 2f) * scale

                // Radar / grid lines
                val gridStep = 48.dp.toPx()
                var gx = (cx % gridStep)
                while (gx < w) {
                    drawLine(Color(0xFF1A2639), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                    gx += gridStep
                }
                var gy = (cy % gridStep)
                while (gy < h) {
                    drawLine(Color(0xFF1A2639), Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                    gy += gridStep
                }

                // Concentric range rings
                for (r in listOf(0.35f, 0.7f, 1.0f)) {
                    drawCircle(
                        color = TelemetryCyan.copy(alpha = 0.16f),
                        radius = half * r,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.5f),
                    )
                }

                // Geotagged signal pins
                for (det in geotagged) {
                    val lat = det.latitude ?: continue
                    val lon = det.longitude ?: continue
                    val dx = (((lon - refLon) * cosLat) / (spanDeg / 2.0)).toFloat() * half
                    val dy = -((lat - refLat) / (spanDeg / 2.0)).toFloat() * half
                    val px = cx + dx
                    val py = cy + dy
                    val palette = signalPalette(SignalState.fromCode(det.signalState))
                    val reliable = det.gpsAccuracy != null && det.gpsAccuracy <= 25f

                    if (!reliable) {
                        drawCircle(
                            color = palette.color.copy(alpha = 0.16f),
                            radius = 18.dp.toPx(),
                            center = Offset(px, py),
                        )
                    }
                    drawCircle(
                        color = palette.color,
                        radius = if (selectedPin?.detectionId == det.detectionId) 10.dp.toPx() else 7.dp.toPx(),
                        center = Offset(px, py),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.dp.toPx(),
                        center = Offset(px, py),
                    )
                }

                // Live user beacon
                if (currentLocation.isAvailable) {
                    drawCircle(
                        color = TelemetryCyan.copy(alpha = 0.22f),
                        radius = 16.dp.toPx(),
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = TelemetryCyan,
                        radius = 6.dp.toPx(),
                        center = Offset(cx, cy),
                    )
                }
            }

            // Legend Overlay
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, HudBorderDark),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot("R", signalPalette(SignalState.RED).color)
                    LegendDot("A", signalPalette(SignalState.AMBER).color)
                    LegendDot("G", signalPalette(SignalState.GREEN).color)
                    LegendDot("You", TelemetryCyan)
                }
            }

            if (geotagged.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = HudSurfaceDark.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, HudBorderDark),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.GpsFixed, contentDescription = null, tint = TelemetryCyan)
                        Text("No geotagged signals yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Enable GPS and monitor traffic lights to plot signal positions on this map.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Bottom Pin Selector / Inspector
        Surface(
            color = HudSurfaceDark,
            border = BorderStroke(1.dp, HudBorderDark),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val active = selectedPin ?: geotagged.firstOrNull()
                if (active != null && active.latitude != null && active.longitude != null) {
                    val palette = signalPalette(SignalState.fromCode(active.signalState))
                    val reliable = active.gpsAccuracy != null && active.gpsAccuracy <= 25f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${active.signalState} • ${active.objectClass}",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.color,
                            )
                            Text(
                                "${"%.5f".format(active.latitude)}, ${"%.5f".format(active.longitude)} • ${formatTimestamp(active.timestamp, "dd MMM HH:mm")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                if (reliable) "Accuracy ±${active.gpsAccuracy?.toInt()}m (Good)"
                                else "Accuracy ±${active.gpsAccuracy?.toInt() ?: "?"}m (Insufficient for lane geolocation)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (reliable) SignalGreen else SignalAmber,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val uri = Uri.parse("geo:${active.latitude},${active.longitude}?q=${active.latitude},${active.longitude}(${active.signalState})")
                                val intent = Intent(Intent.ACTION_VIEW, uri)
                                try {
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                }
                            },
                            modifier = Modifier.testTag("map_open_external_button"),
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Maps")
                        }
                    }

                    if (geotagged.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            geotagged.take(4).forEach { pin ->
                                val pinColor = signalPalette(SignalState.fromCode(pin.signalState)).color
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active.detectionId == pin.detectionId) pinColor.copy(alpha = 0.2f) else HudSurfaceElevated,
                                    border = BorderStroke(1.dp, pinColor.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { selectedPin = pin },
                                ) {
                                    Text(
                                        text = "#${pin.trackingId} ${pin.signalState.take(1)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pinColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            val uri = Uri.parse("geo:$refLat,$refLon?q=$refLat,$refLon")
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: Exception) {
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Current Area in Google Maps")
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}
