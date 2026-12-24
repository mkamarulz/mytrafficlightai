package com.example.audio

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import com.example.domain.i18n.AppStrings
import com.example.domain.model.AppLanguage
import com.example.domain.model.SignalState
import java.util.Locale

/**
 * Pure gating policy for driver voice announcements — testable without Android TTS.
 */
class AnnouncementGate {
    private var lastAnnouncedState: SignalState? = null
    private var lastAnnouncedAtMs: Long = 0L

    fun shouldAnnounce(
        newState: SignalState,
        nowMs: Long,
        cooldownMs: Long,
        voiceEnabled: Boolean,
        isUncertainScene: Boolean = false,
    ): Boolean {
        if (!voiceEnabled) return false
        val effectiveState = if (isUncertainScene) SignalState.UNKNOWN else newState

        // Always allow announcing a state change faster (2s anti-jitter minimum)
        val elapsed = nowMs - lastAnnouncedAtMs
        val changed = effectiveState != lastAnnouncedState
        val shouldSpeak = when {
            lastAnnouncedState == null -> effectiveState != SignalState.UNKNOWN || isUncertainScene
            changed -> elapsed >= 1800L
            else -> elapsed >= cooldownMs
        }
        if (shouldSpeak) {
            lastAnnouncedState = effectiveState
            lastAnnouncedAtMs = nowMs
        }
        return shouldSpeak
    }

    fun reset() {
        lastAnnouncedState = null
        lastAnnouncedAtMs = 0L
    }
}

/**
 * Bilingual Android Text-to-Speech and optional audio chime controller
 * supporting English (`en-MY`/`en-US`) and Bahasa Melayu (`ms-MY`).
 */
class VoiceWarningController(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var isReady: Boolean = false
    private var currentLanguage: AppLanguage = AppLanguage.ENGLISH
    private val gate = AnnouncementGate()
    private var toneGenerator: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
    } catch (_: Throwable) {
        null
    }

    override fun onInit(status: Int) {
        isReady = (status == TextToSpeech.SUCCESS)
        if (isReady) {
            applyLocale(currentLanguage)
        }
    }

    fun setLanguage(language: AppLanguage) {
        currentLanguage = language
        if (isReady) {
            applyLocale(language)
        }
    }

    private fun applyLocale(language: AppLanguage) {
        val engine = tts ?: return
        val preferred = if (language == AppLanguage.BAHASA_MELAYU) {
            Locale.Builder().setLanguage("ms").setRegion("MY").build()
        } else {
            Locale.Builder().setLanguage("en").setRegion("MY").build()
        }
        val result = engine.setLanguage(preferred)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.language = if (language == AppLanguage.BAHASA_MELAYU) {
                Locale.Builder().setLanguage("id").setRegion("ID").build()
            } else {
                Locale.US
            }
        }
        engine.setSpeechRate(0.95f)
    }

    fun onSignalDetected(
        state: SignalState,
        isUncertainScene: Boolean,
        voiceEnabled: Boolean,
        alertChimeEnabled: Boolean,
        cooldownSeconds: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val cooldownMs = cooldownSeconds.coerceIn(2, 30) * 1000L
        if (!gate.shouldAnnounce(state, nowMs, cooldownMs, voiceEnabled, isUncertainScene)) {
            return
        }
        speakImmediate(if (isUncertainScene) SignalState.UNKNOWN else state, alertChimeEnabled)
    }

    fun speakImmediate(state: SignalState, alertChimeEnabled: Boolean) {
        if (alertChimeEnabled) {
            val tone = when (state) {
                SignalState.RED -> ToneGenerator.TONE_PROP_BEEP2
                SignalState.AMBER -> ToneGenerator.TONE_PROP_BEEP
                SignalState.GREEN -> ToneGenerator.TONE_PROP_ACK
                SignalState.UNKNOWN -> ToneGenerator.TONE_SUP_PIP
            }
            try {
                toneGenerator?.startTone(tone, 180)
            } catch (_: Throwable) {
            }
        }
        if (!isReady) return
        val phrase = AppStrings.voicePhrase(currentLanguage, state)
        tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "signal_${state.code}_${System.nanoTime()}")
    }

    fun resetGate() = gate.reset()

    fun release() {
        try {
            tts?.stop()
            tts?.shutdown()
            toneGenerator?.release()
        } catch (_: Throwable) {
        }
        tts = null
        toneGenerator = null
        isReady = false
    }
}
