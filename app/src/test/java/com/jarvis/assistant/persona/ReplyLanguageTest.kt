package com.jarvis.assistant.persona

import com.jarvis.assistant.service.JarvisService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ReplyLanguageTest {

    @Test
    fun englishIsAskedForByNameWhateverThePhoneLanguage() {
        assertEquals("en-IN", ReplyLanguage.recognizerTag("en", Locale("hi", "IN")))
        assertEquals("en-GB", ReplyLanguage.recognizerTag("en", Locale.UK))
        assertEquals("en-US", ReplyLanguage.recognizerTag("en", Locale("de", "DE")))
        assertEquals("en-US", ReplyLanguage.recognizerTag("en", Locale("en")))
    }

    @Test
    fun hindiModeListensInHindi() {
        assertEquals("hi-IN", ReplyLanguage.recognizerTag("hi", Locale.US))
    }

    @Test
    fun arabicModeListensInEgyptianArabicWithSaudiFallback() {
        assertEquals("ar-EG", ReplyLanguage.recognizerTag("ar", Locale.US))
        assertEquals("ar-SA", ReplyLanguage.recognizerFallbackTag("ar"))
        assertEquals(null, ReplyLanguage.recognizerFallbackTag("hi"))
        assertEquals(listOf(Locale("ar", "EG"), Locale("ar", "SA"), Locale("ar")), ReplyLanguage.ttsLocales("ar"))
    }

    @Test
    fun chatPromptAsksForEnglishInBothModes() {
        val en = JarvisService.chatPrompt("en")
        val hi = JarvisService.chatPrompt("hi")
        assertTrue(en.contains("Always answer in English"))
        assertTrue(hi.contains("always answer in English"))
        assertFalse(en.contains("Hindi or Hinglish."))
    }

    @Test
    fun chatPromptAsksForUserArabicDialectAndShortSpeakableReplies() {
        val ar = JarvisService.chatPrompt("ar")
        assertTrue(ar.contains("Egyptian Arabic"))
        assertTrue(ar.contains("Arabic script"))
        assertTrue(ar.contains("never mix"))
        assertTrue(ar.contains("no markdown"))
    }
}
