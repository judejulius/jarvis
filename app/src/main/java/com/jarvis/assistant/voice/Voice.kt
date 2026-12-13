package com.jarvis.assistant.voice

import android.content.Context
import com.jarvis.assistant.CLOUD_VOICES
import com.jarvis.assistant.CloudVoiceConfig
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.ai.Connectivity
import com.jarvis.assistant.ai.Endpoints
import com.jarvis.assistant.persona.ReplyLanguage
import com.jarvis.assistant.router.Lexicon

interface VoiceEngine {
    /** Speak [text], replacing anything currently being said. [onDone] runs on the main thread. */
    fun speak(text: String, onDone: () -> Unit)
    fun shutdown()
}

/**
 * The voice Jarvis talks with: a cloud voice or Kokoro when one is selected and available,
 * otherwise Android's built-in voice. In Arabic mode (or when speaking Arabic text), Kokoro is
 * never used: Jarvis prefers Fish Audio or the selected external TTS, falling back to Android's
 * Arabic SystemVoice when no external key is configured or the network is unavailable.
 */
class Speaker(
    context: Context,
    private val offlineOnly: Boolean = false,
    private val online: () -> Boolean = { Connectivity.isOnline(context) },
    cloudVoice: CloudVoice? = null,
) {
    private val app = context.applicationContext
    private val settings = Settings(app)
    private val system by lazy { SystemVoice(app) }
    private val cloud by lazy { cloudVoice ?: CloudVoice() }
    private var usedSystem = false
    private var speakingWithSystem = false
    private var speakingWithKokoro = false
    private var lastWasArabic = false
    val playbackFailed get() = (speakingWithSystem && system.playbackFailed) || (speakingWithKokoro && Kokoro.lastError != null)
    val canSpeakOffline get() = kokoroReady || settings.speechLanguage == "ar"
    private var usedCloud = false
    private var configurationError: String? = null
    /** Whether the current speech can report its loudness (everything except Android's voice). */
    @Volatile private var measurable = false

    val usingKokoro get() = settings.voiceEngine == "kokoro" && kokoroReady && settings.speechLanguage != "ar"

    private val kokoroReady get() = Kokoro.isInstalled(app) && !Kokoro.failed

    private fun isArabicSpeech(text: String) = settings.speechLanguage == "ar" || Lexicon.hasArabic(text)

    /**
     * The cloud voice's settings, or null if none is usable. In Arabic mode when Kokoro is selected
     * (Kokoro is English-only), Fish Audio is automatically used if its API key is configured.
     */
    private fun cloudConfig(arabic: Boolean = settings.speechLanguage == "ar"): CloudVoiceConfig? {
        val selected = CLOUD_VOICES.firstOrNull { it.id == settings.voiceEngine }?.let { preset ->
            settings.cloudVoice(preset.id).takeIf { !preset.needsKey || it.apiKey.isNotBlank() }
        }
        if (selected != null) return selected
        if (arabic && settings.voiceEngine == "kokoro") {
            return settings.cloudVoice("fish").takeIf { it.apiKey.isNotBlank() }
        }
        return null
    }

    /** The last problem with the chosen voice, for Settings. */
    val lastError: String?
        get() = configurationError
            ?: if (speakingWithSystem && lastWasArabic && system.unsupportedLocale) app.getString(R.string.arabic_voice_unavailable_error)
            else if (usedCloud || cloudConfig() != null || settings.voiceEngine in CLOUD_VOICES.map { it.id }) cloud.lastError
            else Kokoro.lastError

    fun speak(text: String, onDone: () -> Unit = {}) {
        val arabic = isArabicSpeech(text)
        lastWasArabic = arabic
        val config = cloudConfig(arabic)
        configurationError = null
        speakingWithSystem = false
        speakingWithKokoro = false
        if (offlineOnly) {
            if (arabic) {
                speakWithSystem(text, arabic = true, onDone = onDone)
            } else if (kokoroReady) {
                speakingWithKokoro = true
                Kokoro.speak(app, text, settings.kokoroSpeaker, settings.voiceSpeed, onDone)
            } else {
                android.os.Handler(android.os.Looper.getMainLooper()).post(onDone)
            }
        } else if (settings.aiMode == AiMode.OFFLINE) {
            // No cloud voice offline, but never silence either: Kokoro (English) or Android's voice.
            speakLocally(text, arabic, onDone)
        } else if (config != null) {
            if (!Endpoints.secure(config.baseUrl)) {
                configurationError = "Update the voice server address to use HTTPS."
                speakLocally(text, arabic, onDone)
            } else if (!online()) {
                speakLocally(text, arabic, onDone)
            } else {
                usedCloud = true
                measurable = true
                cloud.speak(config, text, settings.voiceSpeed, onDone) { speakLocally(text, arabic, onDone) }
            }
        } else {
            speakLocally(text, arabic, onDone)
        }
    }

    private fun speakLocally(text: String, arabic: Boolean, onDone: () -> Unit) {
        if (offlineOnly) { speak(text, onDone); return }
        // Kokoro only speaks English: never send Arabic text to Kokoro.
        if (!arabic && kokoroReady && settings.voiceEngine != "system") {
            measurable = true
            speakingWithKokoro = true
            // If Kokoro fails on this sentence (it could not load, or ran out of memory), Android's voice says it instead.
            Kokoro.speak(app, text, settings.kokoroSpeaker, settings.voiceSpeed, onDone) { speakWithSystem(text, arabic = false, onDone = onDone) }
        } else {
            speakWithSystem(text, arabic, onDone)
        }
    }

    private fun speakWithSystem(text: String, arabic: Boolean, onDone: () -> Unit) {
        usedSystem = true
        speakingWithKokoro = false
        speakingWithSystem = true
        measurable = false
        system.locales = ReplyLanguage.ttsLocales(if (arabic) "ar" else "en")
        system.speak(text) {
            if (arabic && system.unsupportedLocale && configurationError == null) {
                configurationError = app.getString(R.string.arabic_voice_unavailable_error)
            }
            onDone()
        }
    }

    /**
     * Says that [text] will be spoken straight after the current speech, so the voice can make it
     * meanwhile. Only Kokoro uses this; the other voices start quickly enough without it.
     */
    fun prepare(text: String) {
        if (!isArabicSpeech(text) && cloudConfig(arabic = false) == null && kokoroReady && settings.voiceEngine != "system") {
            Kokoro.prepare(app, text, settings.kokoroSpeaker, settings.voiceSpeed)
        }
    }

    /** Load the voice now so the next reply starts without delay. */
    fun warmUp() { if (usingKokoro) Kokoro.warmUp(app) }

    fun stop() {
        Kokoro.stop() // stops the shared speaker output, whichever voice is using it
        if (usedCloud) cloud.stop()
        if (usedSystem) system.stop()
    }

    /** Loudness of the speech playing now (0..1), or null if this voice can't tell. */
    fun level(): Float? = if (measurable) AudioOut.level() else null

    fun shutdown() {
        stop()
        if (usedSystem) system.shutdown()
    }
}
