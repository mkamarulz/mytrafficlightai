package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.DetectionSessionEntity
import com.example.data.local.TrafficDetectionEntity
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalUnknown
import com.example.ui.theme.TelemetryCyan

@Composable
fun StatisticsScreen(
    detections: List<TrafficDetectionEntity>,
    sessions: List<DetectionSessionEntity>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = detections.size
    val redCount = detections.count { it.signalState == "RED" }
    val amberCount = detections.count { it.signalState == "AMBER" }
    val greenCount = detections.count { it.signalState == "GREEN" }
    val unknownCount = detections.count { it.signalState == "UNKNOWN" }
    val avgConf = if (total > 0) detections.map { it.confidence }.average().toFloat() else 0f
    val avgFps = sessions.filter { it.avgFps > 0f }.map { it.avgFps }.average().takeIf { !it.isNaN() } ?: 0.0
    val avgLatency = sessions.filter { it.avgLatencyMs > 0f }.map { it.avgLatencyMs }.average().takeIf { !it.isNaN() } ?: 0.0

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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("stats_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text("Detection Statistics", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "$total logs • ${sessions.size} monitoring sessions",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                        )
                    }
                }
            }

            // KPI Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatKpiCard("TOTAL", "$total", TelemetryCyan, Modifier.weight(1f))
                    StatKpiCard("AVG CONF", "${(avgConf * 100).toInt()}%", SignalGreen, Modifier.weight(1f))
                    StatKpiCard("AVG FPS", "${"%.1f".format(avgFps)}", SignalAmber, Modifier.weight(1f))
                    StatKpiCard("LATENCY", "${avgLatency.toInt()}ms", SignalRed, Modifier.weight(1f))
                }
            }

            // Donut Breakdown Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = HudSurfaceElevated,
                    border = BorderStroke(1.dp, HudBorderDark),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("Signal State Distribution", style = MaterialTheme.typography.titleLarge)
                        if (total == 0) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Analytics, contentDescription = null, tint = TelemetryCyan.copy(alpha = 0.6f), modifier = Modifier.size(36.dp))
                                Text(
                                    "No session metrics yet. Monitor live camera or video test to generate analytics.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(136.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val stroke = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Butt)
                                        val slices = listOf(
                                            redCount to SignalRed,
                                            amberCount to SignalAmber,
                                            greenCount to SignalGreen,
                                            unknownCount to SignalUnknown,
                                        )
                                        var startAngle = -90f
                                        for ((count, color) in slices) {
                                            if (count == 0) continue
                                            val sweep = (count.toFloat() / total.toFloat()) * 360f
                                            drawArc(
                                                color = color,
                                                startAngle = startAngle,
                                                sweepAngle = sweep,
                                                useCenter = false,
                                                style = stroke,
                                            )
                                            startAngle += sweep
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("$total", style = MaterialTheme.typography.headlineMedium)
                                        Text("logs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    DistributionBarRow("RED", redCount, total, SignalRed)
                                    DistributionBarRow("AMBER", amberCount, total, SignalAmber)
                                    DistributionBarRow("GREEN", greenCount, total, SignalGreen)
                                    DistributionBarRow("UNKNOWN", unknownCount, total, SignalUnknown)
                                }
                            }
                        }
                    }
                }
            }

            // Recent Sessions
            item {
                Text(
                    "Recorded Sessions",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (sessions.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurfaceDark,
                        border = BorderStroke(1.dp, HudBorderDark),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "No completed sessions yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(sessions.take(10), key = { it.sessionId }) { session ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurfaceElevated,
                        border = BorderStroke(1.dp, HudBorderDark),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Session #${session.sessionId} • ${formatTimestamp(session.startTime, "dd MMM HH:mm")}",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    "R:${session.redCount}  A:${session.amberCount}  G:${session.greenCount}  U:${session.uncertainCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "${"%.1f".format(session.avgFps)} FPS",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TelemetryCyan,
                                )
                                Text(
                                    "${session.avgLatencyMs.toInt()} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Honest Evaluation Disclaimer
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = HudSurfaceDark,
                    border = BorderStroke(1.dp, HudBorderDark),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Model Accuracy Benchmarking", style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
                        Text(
                            "Precision, Recall, mAP50, mAP50-95, and confusion matrices must be computed against a labeled Malaysian validation set inside Google Colab (colab-training/). This app does not fabricate benchmark scores.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun StatKpiCard(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = accent, fontWeight = FontWeight.Bold)
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DistributionBarRow(label: String, count: Int, total: Int, color: Color) {
    val ratio = if (total > 0) count.toFloat() / total.toFloat() else 0f
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
                Text(label, style = MaterialTheme.typography.labelSmall, color = color)
            }
            Text("$count (${(ratio * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
        }
        LinearProgressIndicator(
            progress = { ratio },
            color = color,
            trackColor = Color(0xFF1F2937),
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
        )
    }
}
