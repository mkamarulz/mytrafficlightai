package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.AppLanguage
import com.example.domain.model.YoloClassLabels
import com.example.ui.components.SafetyDisclaimerBanner
import com.example.ui.theme.HudBorderDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.TelemetryCyan

@Composable
fun AboutHelpScreen(
    language: AppLanguage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("about_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text("About & Help", style = MaterialTheme.typography.headlineMedium)
                        Text("MyTrafficLight AI • v1.0", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    }
                }
            }

            item { SafetyDisclaimerBanner(language = language) }

            item {
                Image(
                    painter = painterResource(id = R.drawable.img_malaysia_junction_guide),
                    contentDescription = "Malaysian multi-lane traffic signal layout diagram",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(18.dp)),
                )
            }

            item {
                InfoSectionCard(
                    title = "Supported Malaysian Road Scenarios",
                    body = "• Urban intersections & overhead gantries\n• Horizontal & vertical traffic light housings\n• Circular signals & directional arrow signals\n• Pedestrian crossing signals (excluded from vehicle lane voting)\n• Day, night, heavy rain & partial tree/vehicle occlusion\n• Multi-lane junctions (flags uncertainty when signals conflict)",
                )
            }

            item {
                InfoSectionCard(
                    title = "YOLO26 Signal, Vehicle, Pedestrian & Road Sign Classes (27)",
                    body = YoloClassLabels.LABELS.joinToString("\n") { "• $it" },
                )
            }

            item {
                InfoSectionCard(
                    title = "On-Device Face Age Group Estimation (Privacy Notice)",
                    body = "Face detection (Google ML Kit) and Child/Adult age estimation (bundled FastFace INT8 ONNX, Apache 2.0) run strictly on-device in RAM. No face images are ever stored, logged, or uploaded. Age groups (Child < 18 / Adult >= 18) are approximate estimates — not exact age or biometric identification.",
                )
            }

            item {
                InfoSectionCard(
                    title = "Safe Testing Without Driving",
                    body = "Use the Video Test icon on the Live AI Detection screen to select any prerecorded Malaysian dashcam MP4 via the Android Photo Picker. The full tracking, signal intelligence, voice alert, and Room logging pipeline runs on every sampled frame.",
                )
            }

            item {
                InfoSectionCard(
                    title = "Project Deliverables Included",
                    body = "• colab-training/yolo26_malaysia_traffic_light_training.ipynb\n• ai-model/MODEL_INTEGRATION_GUIDE.md & labels\n• .github/workflows/android-ci.yml\n• documentation/TESTING_VALIDATION.md\n• documentation/OPENSTREETMAP_SETUP.md\n• README.md installation & APK build guide",
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun InfoSectionCard(title: String, body: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HudSurfaceElevated,
        border = BorderStroke(1.dp, HudBorderDark),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
