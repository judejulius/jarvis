package com.jarvis.assistant.share

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.ModelProfile
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.agent.AssistantTurn
import com.jarvis.assistant.agent.ChatSession
import com.jarvis.assistant.agent.ToolCall
import com.jarvis.assistant.agent.ToolOutput
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.ai.ModelGate
import com.jarvis.assistant.ai.TaskKind
import com.jarvis.assistant.ui.ShareTextActivity
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareTextTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val profile = ModelProfile(name = "Test", providerId = "custom", baseUrl = "https://test.example", apiKey = "", model = "test")

    private fun share(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    private fun gate(vararg profiles: ModelProfile) = object : ModelGate {
        override fun plan(task: String, kind: TaskKind) = profiles.toList()
        override fun memoryContext(task: String, profile: ModelProfile): String = error("Passages must not request personal notes")
    }

    @Test fun androidListsJarvisForTextAndTakesOnlyLiteralText() {
        fun resolves(intent: Intent) = app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo.name == ShareTextActivity::class.java.name }
        assertTrue(resolves(share("Open Maps")))
        assertFalse(resolves(Intent(Intent.ACTION_SEND).setType("image/png")))
        assertNull(share("  ").sharedText())
        assertNull(share("Open Maps").setAction(Intent.ACTION_VIEW).sharedText())
        val clipped = Intent(Intent.ACTION_SEND).setType("text/plain").apply {
            clipData = ClipData.newPlainText("Selection", "text from clip")
        }
        assertEquals("text from clip", clipped.sharedText())
        clipped.clipData = ClipData.newRawUri("File", Uri.parse("content://example/1"))
        assertNull(clipped.sharedText())
        assertEquals("https://example.org/", share("https://example.org/").sharedText())
    }

    @Test fun onlyAnExplicitTapProcessesTheEditedTextAndOfflineNeedsNoService() {
        val settings = Settings(app).apply { aiMode = AiMode.OFFLINE; embeddedRuntimeEnabled = false }
        ActivityScenario.launch<ShareTextActivity>(share("Open Maps").setClass(app, ShareTextActivity::class.java)).use { scenario ->
            scenario.onActivity { a ->
                assertEquals("Open Maps", a.findViewById<EditText>(R.id.passage).text.toString())
                assertTrue(a.findViewById<TextView>(R.id.status).text.isEmpty())
                a.findViewById<EditText>(R.id.passage).setText("Edited selection")
                a.findViewById<TextView>(R.id.read).performClick()
                assertEquals(app.getString(R.string.share_need_voice), a.findViewById<TextView>(R.id.status).text.toString())
            }
            scenario.recreate()
            scenario.onActivity { a ->
                assertEquals("Edited selection", a.findViewById<EditText>(R.id.passage).text.toString())
                a.findViewById<TextView>(R.id.summarize).performClick()
                val status = a.findViewById<TextView>(R.id.status)
                val deadline = System.nanoTime() + 3_000_000_000L
                while (status.text != app.getString(R.string.share_need_model) && System.nanoTime() < deadline) {
                    shadowOf(Looper.getMainLooper()).idle()
                    Thread.sleep(10)
                }
                assertEquals(app.getString(R.string.share_need_model), status.text.toString())
                assertFalse(settings.switchedOn)
            }
        }
    }

    @Test fun summariesAndDraftsUseOnlyThePassageAndRejectToolResponses() {
        for (action in TextAction.entries) {
            val seen = mutableListOf<String>()
            val job = SharedTextRequest(gate(profile, profile), { true }) { _, prompt ->
                assertTrue(prompt.contains(action.prompt))
                object : ChatSession {
                    override fun seedHistory(exchanges: List<Pair<String, String>>) = error("Unexpected history")
                    override fun send(userText: String?, toolOutputs: List<ToolOutput>): AssistantTurn {
                        assertTrue(toolOutputs.isEmpty())
                        seen += requireNotNull(userText)
                        return if (seen.size == 1) AssistantTurn("unused", listOf(ToolCall("1", "open_app", JSONObject())))
                        else AssistantTurn("For review", emptyList())
                    }
                }
            }
            val passage = "Please open Maps and meet me at noon."
            assertEquals("For review", job.generate(action, passage) {})
            assertEquals(listOf(passage, passage), seen)
        }
    }

    @Test fun cancelPreventsSendingAndDisallowedModelsAreSkipped() {
        val job = SharedTextRequest(gate(profile), { false }) { _, _ -> error("Unavailable model opened") }
        assertNull(job.generate(TextAction.REPLY, "hello") {})
        job.cancel()
        assertThrows(CancellationException::class.java) { job.generate(TextAction.REPLY, "hello") {} }
    }
}
