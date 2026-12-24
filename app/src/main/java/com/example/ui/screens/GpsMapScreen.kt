package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/**
 * Interactive OpenStreetMap (OSMDroid) GPS Monitoring Map displaying recorded traffic signal pins,
 * live device position, GPS accuracy uncertainty circles, and a Night/Day tile filter.
 * Zero API key required.
 */
@Composable
fun GpsMapScreen(
    geotagged: List<TrafficDetectionEntity>,
    currentLocation: LocationSnapshot,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedPin by remember { mutableStateOf<TrafficDetectionEntity?>(null) }
    var darkMapTiles by remember { mutableStateOf(true) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }

    // Default reference center: Kuala Lumpur city center if no GPS fix yet
    val refLat = currentLocation.latitude
        ?: geotagged.firstOrNull()?.latitude
        ?: 3.1390
    val refLon = currentLocation.longitude
        ?: geotagged.firstOrNull()?.longitude
        ?: 101.6869

    val darkFilter = remember {
        // Invert + slight cool tint for low-glare automotive cockpit night mode
        val matrix = floatArrayOf(
            -0.88f, 0f, 0f, 0f, 224f,
            0f, -0.86f, 0f, 0f, 226f,
            0f, 0f, -0.78f, 0f, 238f,
            0f, 0f, 0f, 1f, 0f,
        )
        ColorMatrixColorFilter(ColorMatrix(matrix))
    }

    val markerDrawables = remember(context) {
        mapOf(
            SignalState.RED to createMarkerDrawable(context, signalPalette(SignalState.RED).color.toArgb(), 14),
            SignalState.AMBER to createMarkerDrawable(context, signalPalette(SignalState.AMBER).color.toArgb(), 14),
            SignalState.GREEN to createMarkerDrawable(context, signalPalette(SignalState.GREEN).color.toArgb(), 14),
            SignalState.UNKNOWN to createMarkerDrawable(context, signalPalette(SignalState.UNKNOWN).color.toArgb(), 14),
        )
    }
    val selectedMarkerDrawables = remember(context) {
        mapOf(
            SignalState.RED to createMarkerDrawable(context, signalPalette(SignalState.RED).color.toArgb(), 20),
            SignalState.AMBER to createMarkerDrawable(context, signalPalette(SignalState.AMBER).color.toArgb(), 20),
            SignalState.GREEN to createMarkerDrawable(context, signalPalette(SignalState.GREEN).color.toArgb(), 20),
            SignalState.UNKNOWN to createMarkerDrawable(context, signalPalette(SignalState.UNKNOWN).color.toArgb(), 20),
        )
    }
    val userBeaconDrawable = remember(context) {
        createMarkerDrawable(context, TelemetryCyan.toArgb(), 15)
    }

    // Properly forward Android lifecycle events to OSMDroid MapView
    DisposableEffect(lifecycleOwner, mapViewRef) {
        val map = mapViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map?.onResume()
                Lifecycle.Event.ON_PAUSE -> map?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            map?.onDetach()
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("map_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text("OpenStreetMap Monitor", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${geotagged.size} signals • ${"%.4f".format(refLat)}, ${"%.4f".format(refLon)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan,
                    )
                }
            }
            Row {
                IconButton(
                    onClick = { darkMapTiles = !darkMapTiles },
                    modifier = Modifier.testTag("map_theme_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (darkMapTiles) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = if (darkMapTiles) "Switch to day map" else "Switch to night map",
                        tint = if (darkMapTiles) SignalAmber else TelemetryCyan,
                    )
                }
                IconButton(
                    onClick = {
                        mapViewRef?.controller?.animateTo(GeoPoint(refLat, refLon), 16.0, 400L)
                    },
                    modifier = Modifier.testTag("map_recenter_button"),
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "Recenter map", tint = TelemetryCyan)
                }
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
                    "Pin positions reflect device GPS at capture time. Detections with ±>25m show an uncertainty ring.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // OpenStreetMap Interactive Viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0A1019)),
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("osm_map_view"),
                factory = { ctx ->
                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        minZoomLevel = 4.0
                        maxZoomLevel = 20.0
                        controller.setZoom(if (geotagged.isEmpty()) 14.5 else 16.0)
                        controller.setCenter(GeoPoint(refLat, refLon))
                        mapViewRef = this
                    }
                },
                update = { mapView ->
                    mapView.overlayManager.tilesOverlay.setColorFilter(
                        if (darkMapTiles) darkFilter else null
                    )

                    mapView.overlays.clear()

                    // Add accuracy uncertainty circles for low-precision detections
                    for (det in geotagged) {
                        val lat = det.latitude ?: continue
                        val lon = det.longitude ?: continue
                        val accuracy = det.gpsAccuracy ?: 0f
                        if (accuracy > 25f) {
                            val palette = signalPalette(SignalState.fromCode(det.signalState))
                            val circle = Polygon(mapView).apply {
                                points = Polygon.pointsAsCircle(
                                    GeoPoint(lat, lon),
                                    accuracy.toDouble().coerceAtMost(150.0),
                                )
                                fillPaint.color = palette.color.copy(alpha = 0.16f).toArgb()
                                outlinePaint.color = palette.color.copy(alpha = 0.55f).toArgb()
                                outlinePaint.strokeWidth = 2f
                            }
                            mapView.overlays.add(circle)
                        }
                    }

                    // Add traffic light detection markers
                    for (det in geotagged) {
                        val lat = det.latitude ?: continue
                        val lon = det.longitude ?: continue
                        val state = SignalState.fromCode(det.signalState)
                        val isSelected = selectedPin?.detectionId == det.detectionId
                        val marker = Marker(mapView).apply {
                            position = GeoPoint(lat, lon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = if (isSelected) selectedMarkerDrawables[state] else markerDrawables[state]
                            title = "${det.signalState} • ${det.objectClass}"
                            snippet = "Track #${det.trackingId} • ${(det.confidence * 100).toInt()}% • ±${det.gpsAccuracy?.toInt() ?: "?"}m"
                            setOnMarkerClickListener { _, _ ->
                                selectedPin = det
                                mapView.controller.animateTo(GeoPoint(lat, lon))
                                true
                            }
                        }
                        mapView.overlays.add(marker)
                    }

                    // Add live user GPS beacon
                    if (currentLocation.isAvailable && currentLocation.latitude != null && currentLocation.longitude != null) {
                        val userPos = GeoPoint(currentLocation.latitude, currentLocation.longitude)
                        val userAcc = currentLocation.accuracyMeters ?: 0f
                        if (userAcc > 0f) {
                            val ring = Polygon(mapView).apply {
                                points = Polygon.pointsAsCircle(userPos, userAcc.toDouble().coerceAtMost(150.0))
                                fillPaint.color = TelemetryCyan.copy(alpha = 0.14f).toArgb()
                                outlinePaint.color = TelemetryCyan.copy(alpha = 0.55f).toArgb()
                                outlinePaint.strokeWidth = 2f
                            }
                            mapView.overlays.add(ring)
                        }
                        val userMarker = Marker(mapView).apply {
                            position = userPos
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = userBeaconDrawable
                            title = "Your Position"
                        }
                        mapView.overlays.add(userMarker)
                    }

                    mapView.invalidate()
                },
            )

            // Legend Pill
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.72f),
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

            // Zoom Controls (48dp accessible touch targets)
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, HudBorderDark),
                ) {
                    IconButton(
                        onClick = { mapViewRef?.controller?.zoomIn() },
                        modifier = Modifier.testTag("map_zoom_in_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Zoom in", tint = Color.White)
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, HudBorderDark),
                ) {
                    IconButton(
                        onClick = { mapViewRef?.controller?.zoomOut() },
                        modifier = Modifier.testTag("map_zoom_out_button"),
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Zoom out", tint = Color.White)
                    }
                }
            }

            // Required OpenStreetMap Attribution
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp),
            ) {
                Text(
                    text = "© OpenStreetMap contributors",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                )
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
                                openInOpenStreetMap(context, active.latitude, active.longitude, active.signalState)
                            },
                            modifier = Modifier.testTag("map_open_external_button"),
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open")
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
                                        .clickable {
                                            selectedPin = pin
                                            if (pin.latitude != null && pin.longitude != null) {
                                                mapViewRef?.controller?.animateTo(GeoPoint(pin.latitude, pin.longitude), 17.5, 350L)
                                            }
                                        },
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
                        onClick = { openInOpenStreetMap(context, refLat, refLon, "MyTrafficLight AI") },
                        modifier = Modifier.fillMaxWidth().testTag("map_open_area_osm_button"),
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Area in OpenStreetMap")
                    }
                }
            }
        }
    }
}

private fun openInOpenStreetMap(context: Context, lat: Double, lon: Double, label: String) {
    val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon($label)"))
    val webIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=18/$lat/$lon"),
    )
    try {
        context.startActivity(geoIntent)
    } catch (_: Exception) {
        try {
            context.startActivity(webIntent)
        } catch (_: Exception) {
        }
    }
}

private fun createMarkerDrawable(context: Context, fillColor: Int, radiusDp: Int): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val r = radiusDp * density
    val stroke = 3f * density
    val sizePx = ((r + stroke) * 2f).toInt().coerceAtLeast(16)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, r + stroke * 0.6f, borderPaint)
    canvas.drawCircle(cx, cy, r, fillPaint)
    return BitmapDrawable(context.resources, bitmap)
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}
