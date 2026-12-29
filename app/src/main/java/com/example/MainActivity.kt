package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AppLanguage
import com.example.ui.TrafficViewModel
import com.example.ui.navigation.Routes
import com.example.ui.screens.AboutHelpScreen
import com.example.ui.screens.CameraSettingsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GpsMapScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.LanguageSettingsScreen
import com.example.ui.screens.LiveDetectionScreen
import com.example.ui.screens.ModelConfigScreen
import com.example.ui.screens.SettingsHubScreen
import com.example.ui.screens.StatisticsScreen
import com.example.ui.screens.VoiceSettingsScreen
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.MyTrafficLightTheme
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanContainer

class MainActivity : ComponentActivity() {
    private val viewModel: TrafficViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the display awake while the driver-assistance app is running in the foreground
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            MyTrafficLightTheme(darkTheme = true) {
                MyTrafficLightRoot(viewModel = viewModel)
            }
        }
    }
}

private data class NavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Composable
private fun MyTrafficLightRoot(viewModel: TrafficViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.DASHBOARD

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val allDetections by viewModel.allDetections.collectAsStateWithLifecycle()
    val recentDetections by viewModel.recentDetections.collectAsStateWithLifecycle()
    val geotaggedDetections by viewModel.geotaggedDetections.collectAsStateWithLifecycle()
    val allSessions by viewModel.allSessions.collectAsStateWithLifecycle()
    val location by viewModel.location.collectAsStateWithLifecycle()

    val language = AppLanguage.fromCode(settings.language)
    val copy = AppStrings.forLanguage(language)
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(liveState.statusBanner) {
        val msg = liveState.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    val tabs = remember(copy) {
        listOf(
            NavTab(Routes.DASHBOARD, copy.navDashboard, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
            NavTab(Routes.LIVE_DETECTION, copy.navDetect, Icons.Rounded.CameraAlt, Icons.Outlined.CameraAlt, "nav_detect"),
            NavTab(Routes.HISTORY, copy.navHistory, Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
            NavTab(Routes.SETTINGS_HUB, copy.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"),
        )
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = HudSurfaceDark,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route ||
                                (tab.route == Routes.SETTINGS_HUB && currentRoute in listOf(
                                    Routes.MODEL_CONFIG,
                                    Routes.CAMERA_SETTINGS,
                                    Routes.VOICE_SETTINGS,
                                    Routes.LANGUAGE_SETTINGS,
                                    Routes.ABOUT_HELP,
                                ))
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = TelemetryCyan,
                                    selectedTextColor = TelemetryCyan,
                                    indicatorColor = TelemetryCyanContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(containerColor = HudSurfaceDark) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("${tab.testTag}_rail"),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = Routes.DASHBOARD,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(Routes.DASHBOARD) {
                        DashboardScreen(
                            liveState = liveState,
                            settings = settings,
                            location = location,
                            recentDetections = recentDetections,
                            onStartMonitoring = viewModel::startMonitoring,
                            onStopMonitoring = viewModel::stopMonitoring,
                            onOpenLiveCamera = { navigateToTab(Routes.LIVE_DETECTION) },
                            onOpenMap = { navController.navigate(Routes.GPS_MAP) },
                            onOpenStatistics = { navController.navigate(Routes.STATISTICS) },
                            onOpenModelConfig = { navController.navigate(Routes.MODEL_CONFIG) },
                            onOpenSettings = { navigateToTab(Routes.SETTINGS_HUB) },
                            onOpenHistory = { navigateToTab(Routes.HISTORY) },
                        )
                    }
                    composable(Routes.LIVE_DETECTION) {
                        LiveDetectionScreen(
                            liveState = liveState,
                            settings = settings,
                            location = location,
                            onProcessFrame = viewModel::processFrame,
                            onStartMonitoring = viewModel::startMonitoring,
                            onStopMonitoring = viewModel::stopMonitoring,
                            onToggleCameraFacing = {
                                viewModel.updateSettings { it.copy(useFrontCamera = !it.useFrontCamera) }
                            },
                            onToggleTorch = {
                                viewModel.updateSettings { it.copy(torchEnabled = !it.torchEnabled) }
                            },
                            onToggleVoice = {
                                viewModel.updateSettings { it.copy(voiceEnabled = !it.voiceEnabled) }
                            },
                            onToggleVehicles = {
                                viewModel.updateSettings {
                                    it.copy(vehicleDetectionEnabled = !it.vehicleDetectionEnabled)
                                }
                            },
                            onTogglePedestrians = {
                                viewModel.updateSettings {
                                    it.copy(pedestrianDetectionEnabled = !it.pedestrianDetectionEnabled)
                                }
                            },
                            onToggleRoadSigns = {
                                viewModel.updateSettings {
                                    it.copy(roadSignDetectionEnabled = !it.roadSignDetectionEnabled)
                                }
                            },
                            onToggleFaces = {
                                viewModel.updateSettings {
                                    it.copy(faceDetectionEnabled = !it.faceDetectionEnabled)
                                }
                            },
                            onPickVideoTest = viewModel::startVideoTest,
                            onStopVideoTest = viewModel::stopVideoTest,
                            onLocationPermissionGranted = viewModel::refreshGpsIfPermitted,
                        )
                    }
                    composable(Routes.HISTORY) {
                        HistoryScreen(
                            detections = allDetections,
                            onDeleteSelected = viewModel::deleteDetections,
                            onExportCsv = viewModel::writeCsvReport,
                            onOpenMap = { navController.navigate(Routes.GPS_MAP) },
                        )
                    }
                    composable(Routes.GPS_MAP) {
                        GpsMapScreen(
                            geotagged = geotaggedDetections,
                            currentLocation = location,
                            offlineMapInfo = liveState.offlineMapInfo,
                            useOfflineMap = settings.useOfflineMap,
                            offlineMapDownloadProgress = liveState.offlineMapDownloadProgress,
                            offlineMapDownloadText = liveState.offlineMapDownloadText,
                            onUploadOfflineMap = viewModel::importOfflineMap,
                            onSaveViewedOfflineMap = viewModel::saveViewedOfflineMap,
                            onDownloadOfflineMapUrl = viewModel::downloadOfflineMapFromUrl,
                            onAutoSaveViewedOfflineMap = viewModel::autoSaveViewedTilesSilently,
                            onToggleOfflineMap = viewModel::setOfflineMapEnabled,
                            onClearOfflineMap = viewModel::clearOfflineMap,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.STATISTICS) {
                        StatisticsScreen(
                            detections = allDetections,
                            sessions = allSessions,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.SETTINGS_HUB) {
                        SettingsHubScreen(
                            settings = settings,
                            modelInfo = liveState.modelInfo,
                            offlineMapInfo = liveState.offlineMapInfo,
                            onOpenModelConfig = { navController.navigate(Routes.MODEL_CONFIG) },
                            onOpenOfflineMap = { navController.navigate(Routes.GPS_MAP) },
                            onOpenCameraSettings = { navController.navigate(Routes.CAMERA_SETTINGS) },
                            onOpenVoiceSettings = { navController.navigate(Routes.VOICE_SETTINGS) },
                            onOpenLanguageSettings = { navController.navigate(Routes.LANGUAGE_SETTINGS) },
                            onOpenAboutHelp = { navController.navigate(Routes.ABOUT_HELP) },
                            onClearHistory = viewModel::clearAllHistory,
                        )
                    }
                    composable(Routes.MODEL_CONFIG) {
                        ModelConfigScreen(
                            settings = settings,
                            modelInfo = liveState.modelInfo,
                            downloadProgress = liveState.modelDownloadProgress,
                            onImportOnnx = viewModel::importOnnxModel,
                            onLoadDefaultYolo26n = { viewModel.loadDefaultYolo26n(false) },
                            onClearModel = viewModel::clearOnnxModel,
                            onUpdateSettings = viewModel::updateSettings,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.CAMERA_SETTINGS) {
                        CameraSettingsScreen(
                            settings = settings,
                            onUpdateSettings = viewModel::updateSettings,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.VOICE_SETTINGS) {
                        VoiceSettingsScreen(
                            settings = settings,
                            onUpdateSettings = viewModel::updateSettings,
                            onTestVoice = viewModel::testVoice,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.LANGUAGE_SETTINGS) {
                        LanguageSettingsScreen(
                            settings = settings,
                            onUpdateSettings = viewModel::updateSettings,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.ABOUT_HELP) {
                        AboutHelpScreen(
                            language = language,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}
