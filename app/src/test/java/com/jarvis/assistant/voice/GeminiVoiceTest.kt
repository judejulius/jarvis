package com.jarvis.assistant.voice

import com.jarvis.assistant.CLOUD_VOICES
import com.jarvis.assistant.ai.GeminiModels
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GeminiVoiceTest {

    @Test
    fun geminiIsOfferedAsAVoice() {
        val gemini = CLOUD_VOICES.first { it.id == "gemini" }
        assertEquals("auto", gemini.defaultModel)
        assertTrue(gemini.defaultBaseUrl.startsWith("https://generativelanguage.googleapis.com/"))
    }

    @Test
    fun audioIsReadFromTheResponse() {
        val pcm = byteArrayOf(1, 2, 3, 4, 5, 6)
        val part = JSONObject().put("inlineData", JSONObject()
            .put("mimeType", "audio/L16;codec=pcm;rate=24000")
            .put("data", android.util.Base64.encodeToString(pcm, android.util.Base64.NO_WRAP)))
        val body = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(part)))))
        val (audio, rate) = CloudVoice.geminiAudio(body.toString())
        assertArrayEquals(pcm, audio)
        assertEquals(24000, rate)
        assertEquals(0, CloudVoice.geminiAudio("{\"error\":{}}").first.size)
    }

    @Test
    fun theNewestStableSpeechModelIsPicked() {
        val ids = listOf("models/gemini-2.5-flash", "models/gemini-2.5-flash-preview-tts", "models/gemini-2.5-pro-preview-tts", "models/gemini-3-flash-tts")
        assertEquals("gemini-3-flash-tts", GeminiModels.pickSpeech(ids))
        assertEquals("gemini-2.5-flash-preview-tts", GeminiModels.pickSpeech(ids.dropLast(1)))
    }
}
