package com.example.domain.i18n

import com.example.domain.model.AppLanguage
import com.example.domain.model.SignalState

data class LocalizedCopy(
    val appTitle: String,
    val subtitle: String,
    val safetyBannerTitle: String,
    val safetyBannerBody: String,
    val navDashboard: String,
    val navDetect: String,
    val navHistory: String,
    val navSettings: String,
    val startMonitoring: String,
    val stopMonitoring: String,
    val signalRedTitle: String,
    val signalRedSub: String,
    val signalAmberTitle: String,
    val signalAmberSub: String,
    val signalGreenTitle: String,
    val signalGreenSub: String,
    val signalUnknownTitle: String,
    val signalUnknownSub: String,
    val voiceRed: String,
    val voiceAmber: String,
    val voiceGreen: String,
    val voiceUncertain: String,
    val gpsActive: String,
    val gpsLowAccuracy: String,
    val gpsUnavailable: String,
    val cameraReady: String,
    val cameraOff: String,
    val voiceOn: String,
    val voiceOff: String,
    val noModelHint: String,
    val uncertaintyAlert: String,
)

object AppStrings {
    private val english = LocalizedCopy(
        appTitle = "MyTrafficLight AI",
        subtitle = "Malaysian Signal Assist",
        safetyBannerTitle = "EXPERIMENTAL DRIVER ASSISTANCE",
        safetyBannerBody = "Never controls the vehicle. Always observe road signs, traffic lights, lane markings, and police directions.",
        navDashboard = "Dashboard",
        navDetect = "Detect",
        navHistory = "History",
        navSettings = "Settings",
        startMonitoring = "Start Monitoring",
        stopMonitoring = "Stop Monitoring",
        signalRedTitle = "RED – STOP",
        signalRedSub = "Stop safely behind the stop line",
        signalAmberTitle = "AMBER – CAUTION",
        signalAmberSub = "Prepare to stop if safe to do so",
        signalGreenTitle = "GREEN – PROCEED WHEN SAFE",
        signalGreenSub = "Check intersection & lane markings first",
        signalUnknownTitle = "UNKNOWN – OBSERVE SIGNAL",
        signalUnknownSub = "Traffic signal uncertain — please observe road signals",
        voiceRed = "Red traffic light detected. Stop safely.",
        voiceAmber = "Amber traffic light detected. Prepare to stop if safe.",
        voiceGreen = "Green traffic light detected. Proceed when safe.",
        voiceUncertain = "Traffic signal unclear. Please observe the road.",
        gpsActive = "GPS Locked",
        gpsLowAccuracy = "Low GPS Accuracy",
        gpsUnavailable = "GPS Unavailable",
        cameraReady = "Camera Active",
        cameraOff = "Camera Standby",
        voiceOn = "Voice Ready",
        voiceOff = "Voice Muted",
        noModelHint = "No YOLO26 .onnx model loaded — Optical fallback active",
        uncertaintyAlert = "TRAFFIC SIGNAL UNCERTAIN – PLEASE OBSERVE ROAD SIGNALS",
    )

    private val malay = LocalizedCopy(
        appTitle = "MyTrafficLight AI",
        subtitle = "Bantuan Isyarat Jalan Raya",
        safetyBannerTitle = "BANTUAN PEMANDU EKSPERIMENTAL",
        safetyBannerBody = "Tidak mengawal kenderaan. Sentiasa patuhi lampu isyarat, papan tanda, garisan jalan, dan arahan polis.",
        navDashboard = "Utama",
        navDetect = "Kesan",
        navHistory = "Sejarah",
        navSettings = "Tetapan",
        startMonitoring = "Mula Pemantauan",
        stopMonitoring = "Henti Pemantauan",
        signalRedTitle = "MERAH – BERHENTI",
        signalRedSub = "Berhenti dengan selamat di belakang garisan",
        signalAmberTitle = "KUNING – BERHATI-HATI",
        signalAmberSub = "Bersedia untuk berhenti jika selamat",
        signalGreenTitle = "HIJAU – TERUSKAN JIKA SELAMAT",
        signalGreenSub = "Periksa simpang & lorong sebelum bergerak",
        signalUnknownTitle = "TIDAK JELAS – PERHATIKAN",
        signalUnknownSub = "Keadaan lampu isyarat tidak jelas — perhatikan jalan",
        voiceRed = "Lampu isyarat merah dikesan. Berhenti dengan selamat.",
        voiceAmber = "Lampu isyarat kuning dikesan. Bersedia untuk berhenti jika selamat.",
        voiceGreen = "Lampu isyarat hijau dikesan. Teruskan perjalanan apabila selamat.",
        voiceUncertain = "Keadaan lampu isyarat tidak jelas. Sila perhatikan lampu isyarat di hadapan.",
        gpsActive = "GPS Aktif",
        gpsLowAccuracy = "Ketepatan GPS Rendah",
        gpsUnavailable = "GPS Tiada",
        cameraReady = "Kamera Aktif",
        cameraOff = "Kamera Siaga",
        voiceOn = "Suara Aktif",
        voiceOff = "Suara Senyap",
        noModelHint = "Tiada model YOLO26 .onnx dimuat — Mod optik aktif",
        uncertaintyAlert = "LAMPU ISYARAT TIDAK JELAS – SILA PERHATIKAN JALAN",
    )

    fun forLanguage(language: AppLanguage): LocalizedCopy =
        if (language == AppLanguage.BAHASA_MELAYU) malay else english

    fun voicePhrase(language: AppLanguage, state: SignalState): String {
        val copy = forLanguage(language)
        return when (state) {
            SignalState.RED -> copy.voiceRed
            SignalState.AMBER -> copy.voiceAmber
            SignalState.GREEN -> copy.voiceGreen
            SignalState.UNKNOWN -> copy.voiceUncertain
        }
    }

    fun signalTitle(language: AppLanguage, state: SignalState): String {
        val copy = forLanguage(language)
        return when (state) {
            SignalState.RED -> copy.signalRedTitle
            SignalState.AMBER -> copy.signalAmberTitle
            SignalState.GREEN -> copy.signalGreenTitle
            SignalState.UNKNOWN -> copy.signalUnknownTitle
        }
    }

    fun signalSubtitle(language: AppLanguage, state: SignalState): String {
        val copy = forLanguage(language)
        return when (state) {
            SignalState.RED -> copy.signalRedSub
            SignalState.AMBER -> copy.signalAmberSub
            SignalState.GREEN -> copy.signalGreenSub
            SignalState.UNKNOWN -> copy.signalUnknownSub
        }
    }
}
