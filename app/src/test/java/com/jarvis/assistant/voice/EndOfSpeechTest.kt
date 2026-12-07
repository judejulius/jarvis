package com.jarvis.assistant.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndOfSpeechTest {

    @Test
    fun aBreathBetweenStepsDoesNotEndTheRequest() {
        // Was 0.8 s for "open YouTube": "Open YouTube, search for a CCNA course..." was cut off after two words.
        assertEquals(VoiceInput.END_OF_SPEECH_MS, VoiceInput.silenceNeededMs("open youtube"))
        assertEquals(VoiceInput.END_OF_SPEECH_MS, VoiceInput.silenceNeededMs("turn on the flashlight"))
        assertTrue(VoiceInput.END_OF_SPEECH_MS >= 2000L)
    }

    @Test
    fun aSentenceEndingMidWayWaitsLonger() {
        assertTrue(VoiceInput.endsMidSentence("open youtube and"))
        assertTrue(VoiceInput.endsMidSentence("search for"))
        assertTrue(VoiceInput.endsMidSentence("youtube kholo aur"))
        assertFalse(VoiceInput.endsMidSentence("open the first video"))
        assertEquals(VoiceInput.CONTINUATION_MS, VoiceInput.silenceNeededMs("open youtube and"))
    }

    @Test
    fun longRequestsFit() {
        assertTrue(VoiceInput.MAX_COMMAND_MS >= 30_000L)
    }
}
