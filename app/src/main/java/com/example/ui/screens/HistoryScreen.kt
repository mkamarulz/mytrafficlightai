package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TrafficDetectionEntity
import com.example.domain.model.SignalState
import com.example.ui.components.formatTimestamp
import com.example.ui.components.signalPalette
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TelemetryCyan

@Composable
fun HistoryScreen(
    detections: List<TrafficDetectionEntity>,
    onDeleteSelected: (List<Long>) -> Unit,
    onExportCsv: (android.net.Uri, List<TrafficDetectionEntity>, (Boolean, String) -> Unit) -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf<String?>(null) }
    val selectedIds = remember { mutableStateListOf<Long>() }
    var exportMessage by remember { mutableStateOf<String?>(null) }

    val filtered by remember(detections, searchQuery, selectedFilter) {
        derivedStateOf {
            detections.filter { d ->
                val matchesFilter = selectedFilter == null || d.signalState.equals(selectedFilter, ignoreCase = true)
                val q = searchQuery.trim().lowercase()
                val matchesQuery = q.isEmpty() ||
                    d.signalState.lowercase().contains(q) ||
                    d.objectClass.lowercase().contains(q) ||
                    d.modelMode.lowercase().contains(q) ||
                    "#${d.trackingId}".contains(q)
                matchesFilter && matchesQuery
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            onExportCsv(uri, filtered) { _, msg -> exportMessage = msg }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Traffic Signal History",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${filtered.size} recorded detections",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenMap,
                        modifier = Modifier.testTag("history_open_map_button"),
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = "Open GPS map", tint = SignalGreen)
                    }
                    IconButton(
                        onClick = { csvLauncher.launch("mytrafficlight_detections.csv") },
                        enabled = filtered.isNotEmpty(),
                        modifier = Modifier.testTag("history_export_csv_button"),
                    ) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "Export CSV",
                            tint = if (filtered.isNotEmpty()) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (exportMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = HudSurfaceElevated,
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(exportMessage!!, style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                        TextButton(onClick = { exportMessage = null }) {
                            Text("OK", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search class, state, #track ID...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input"),
            )

            // Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(null to "ALL", "RED" to "RED", "AMBER" to "AMBER", "GREEN" to "GREEN", "UNKNOWN" to "UNKNOWN")
                    .forEach { (value, label) ->
                        val active = selectedFilter == value
                        FilterChip(
                            selected = active,
                            onClick = { selectedFilter = value },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyan.copy(alpha = 0.22f),
                                selectedLabelColor = TelemetryCyan,
                            ),
                            modifier = Modifier.testTag("history_filter_${label.lowercase()}"),
                        )
                    }
            }

            // Selection Action Bar
            if (selectedIds.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${selectedIds.size} selected",
                            style = MaterialTheme.typography.labelLarge,
                            color = SignalRed,
                        )
                        Row {
                            TextButton(onClick = { selectedIds.clear() }) {
                                Text("Cancel", color = MaterialTheme.colorScheme.onSurface)
                            }
                            IconButton(
                                onClick = {
                                    onDeleteSelected(selectedIds.toList())
                                    selectedIds.clear()
                                },
                                modifier = Modifier.testTag("history_delete_selected_button"),
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete selected", tint = SignalRed)
                            }
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = HudSurfaceDark,
                    border = BorderStroke(1.dp, HudBorderDark),
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = null,
                            tint = TelemetryCyan.copy(alpha = 0.6f),
                            modifier = Modifier.size(36.dp),
                        )
                        Text("No matching records", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Run Live AI Detection or prerecorded Video Test to save traffic signal logs locally.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(filtered, key = { it.detectionId }) { det ->
                        val isSelected = selectedIds.contains(det.detectionId)
                        val palette = signalPalette(SignalState.fromCode(det.signalState))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (isSelected) selectedIds.remove(det.detectionId)
                                    else selectedIds.add(det.detectionId)
                                }
                                .testTag("history_item_${det.detectionId}"),
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) TelemetryCyan.copy(alpha = 0.12f) else HudSurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) TelemetryCyan else palette.border.copy(alpha = 0.65f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(palette.color)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = det.signalState,
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                                            color = palette.color,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = det.objectClass,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "${formatTimestamp(det.timestamp, "dd MMM HH:mm:ss")} • ID #${det.trackingId} • ${det.modelMode}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (det.latitude != null && det.longitude != null) {
                                        val accReliable = det.gpsAccuracy != null && det.gpsAccuracy <= 25f
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.GpsFixed,
                                                contentDescription = null,
                                                tint = if (accReliable) SignalGreen else SignalAmber,
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Text(
                                                text = "${"%.5f".format(det.latitude)}, ${"%.5f".format(det.longitude)} (±${det.gpsAccuracy?.toInt() ?: "?"}m)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (accReliable) SignalGreen else SignalAmber,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${(det.confidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
