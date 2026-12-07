package com.jarvis.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SavedModelKeysTest {

    private fun savedByOlderVersion() = JSONObject()
        .put("id", "g").put("name", "Gemini").put("provider", "gemini")
        .put("base", "https://generativelanguage.googleapis.com/v1beta/openai")
        .put("key", "dummy-key").put("model", "gemini-2.5-flash").put("effort", "medium")

    @Test
    fun aModelSavedBeforeKeysWereBoundKeepsItsKey() {
        // Dropping it made a working Gemini setup answer "Google Gemini has no API key" after the update.
        assertEquals("dummy-key", ModelProfile.fromJson(savedByOlderVersion()).toConfig().apiKey)
    }

    @Test
    fun itsKeyStillNeverGoesToAnotherAddress() {
        val moved = savedByOlderVersion().put("base", "https://other.example/v1beta/openai")
        assertEquals("", ModelProfile.fromJson(moved).toConfig().apiKey)
    }

    @Test
    fun newGeminiModelsPickTheirModelThemselves() {
        assertEquals("auto", PROVIDERS.first { it.id == "gemini" }.defaultModel)
    }
}
