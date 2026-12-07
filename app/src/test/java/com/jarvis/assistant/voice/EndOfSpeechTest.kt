package com.jarvis.assistant.voice

import com.jarvis.assistant.router.FastCommandRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndOfSpeechTest {

    private fun needed(text: String) = VoiceInput.silenceNeededMs(text, FastCommandRouter.earlyAcceptDelayMs(text))

    @Test
    fun aBreathAfterOpenYouTubeDoesNotEndTheRequest() {
        // Was 800 ms: "Open YouTube, search for a CCNA course..." was cut off after the first two words.
        assertEquals(VoiceInput.END_OF_SPEECH_MS, needed("open youtube"))
        assertTrue(needed("open youtube") >= 2000L)
    }

    @Test
    fun aSentenceEndingMidWayWaitsLonger() {
        assertTrue(VoiceInput.endsMidSentence("open youtube and"))
        assertTrue(VoiceInput.endsMidSentence("search for"))
        assertTrue(VoiceInput.endsMidSentence("youtube kholo aur"))
        assertFalse(VoiceInput.endsMidSentence("open the first video"))
        assertEquals(VoiceInput.CONTINUATION_MS, needed("open youtube and"))
        assertEquals(VoiceInput.CONTINUATION_MS, needed("volume up and"))
    }

    @Test
    fun shortCompleteCommandsStillFinishSooner() {
        assertEquals(1000L, needed("volume up"))
        assertEquals(1000L, needed("go back"))
        assertEquals(VoiceInput.END_OF_SPEECH_MS, needed("what is the capital of france"))
    }

    @Test
    fun longRequestsFit() {
        assertTrue(VoiceInput.MAX_COMMAND_MS >= 30_000L)
    }
}
