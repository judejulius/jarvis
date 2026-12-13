package com.jarvis.assistant.router

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.Settings
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.persona.Persona
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArabicConfirmationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var settings: Settings
    private lateinit var exec: FastActionExecutor

    @Before
    fun setUp() {
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit().clear().commit()
        settings = Settings(ctx).apply { speechLanguage = "ar" }
        exec = FastActionExecutor(ctx, settings) { null }
    }

    @Test
    fun instantQueriesAndSwitchesReplyInEgyptianArabic() {
        val time = exec.execute(FastCommand.Ask(QueryKind.TIME))
        assertTrue(time.success)
        assertTrue(time.message, time.message.contains("الساعة دلوقتي"))

        val date = exec.execute(FastCommand.Ask(QueryKind.DATE))
        assertTrue(date.success)
        assertTrue(date.message, date.message.contains("النهارده"))

        val mode = exec.execute(FastCommand.SetMode(AiMode.AUTO))
        assertTrue(mode.success)
        assertTrue(mode.message, Lexicon.hasArabic(mode.message))

        val lang = exec.execute(FastCommand.SetLanguage("ar"))
        assertTrue(lang.success)
        assertTrue(lang.message, lang.message.contains("بالمصري"))
    }

    @Test
    fun accessibilityActionReportsLocalizedFailureWhenServiceNotRunning() {
        val res = exec.execute(FastCommand.Press("back"))
        assertFalse(res.success)
        assertTrue(res.message, res.message.contains("التحكم في الموبايل"))
    }

    @Test
    fun personaGreetingsAndAcknowledgementsUseArabicWhenSelected() {
        assertTrue(Lexicon.hasArabic(Persona.greeting(hour = 9, speechLanguage = "ar")))
        assertTrue(Lexicon.hasArabic(Persona.AckPicker().next("ar")))
    }
}
