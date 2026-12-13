package com.jarvis.assistant.persona

import java.util.Locale

/**
 * The language Jarvis answers in. In Hindi mode listening uses Google's Hindi recognizer while replies stay in
 * English. In Arabic mode listening uses Google's Egyptian Arabic recognizer (falling back to Standard Arabic)
 * and replies are given in the user's Arabic dialect.
 */
object ReplyLanguage {

    /** One line for the model, given with every request. [speechLanguage] is "en", "hi", or "ar" (see Settings). */
    fun instruction(speechLanguage: String): String = when (speechLanguage) {
        "hi" ->
            "The user may speak Hindi or Hinglish. Understand it, but always answer in English, in Latin letters, " +
                "because your voice speaks English only."
        "ar" ->
            "The user speaks Arabic (prefer Egyptian Arabic, falling back to Modern Standard Arabic only if needed). " +
                "Always reply in the user's Arabic dialect in Arabic script, never mix in English or another language. " +
                "Keep your replies short, natural, and easy to speak aloud, with no markdown, bullet points, or emojis."
        else ->
            "Always answer in English, even when the request, the screen or earlier messages contain Hindi, Arabic or another language."
    }

    /**
     * The language Google's recognizer listens for. English is asked for by name: left unset, the recognizer uses the
     * phone's language, so a phone set to Hindi or Arabic heard English commands in that language.
     */
    fun recognizerTag(speechLanguage: String, phone: Locale = Locale.getDefault()): String = when (speechLanguage) {
        "hi" -> "hi-IN"
        "ar" -> "ar-EG"
        else -> englishTag(phone)
    }

    /** Secondary ASR locale when the primary regional recognizer is unavailable on the device. */
    fun recognizerFallbackTag(speechLanguage: String): String? =
        if (speechLanguage == "ar") "ar-SA" else null

    /** Preferred TTS locales for [SystemVoice], ordered from most specific to general. */
    fun ttsLocales(speechLanguage: String, phone: Locale = Locale.getDefault()): List<Locale> =
        if (speechLanguage == "ar") listOf(Locale("ar", "EG"), Locale("ar", "SA"), Locale("ar"))
        else listOf(Locale.forLanguageTag(englishTag(phone)))

    /** English for the phone's region where that is a common variant (India, UK...), otherwise US English. */
    fun englishTag(phone: Locale = Locale.getDefault()): String = when {
        phone.language == "en" && phone.country.isNotEmpty() -> "en-${phone.country}"
        phone.country == "IN" -> "en-IN"
        else -> "en-US"
    }
}
