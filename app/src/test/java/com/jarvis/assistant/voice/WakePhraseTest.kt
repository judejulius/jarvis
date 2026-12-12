package com.jarvis.assistant.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WakePhraseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun defaultBrandWakePhraseHasModelTokens() {
        assertEquals("Hey Marcos", WakePhrase.DEFAULT)
        assertEquals(
            "▁HE Y ▁MAR CO S :2.0 #0.1 @CUSTOM",
            WakePhrase.keyword(context, WakePhrase.DEFAULT),
        )
        assertTrue(WakeModel.KEYWORDS.contains("@HEY_MARCOS"))
        assertTrue(WakeModel.KEYWORDS.contains("@MARCOS"))
    }
}
