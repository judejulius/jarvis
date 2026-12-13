package com.jarvis.assistant.ui

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.PersistableBundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.ai.AiRouter
import com.jarvis.assistant.ai.LocalServerManager
import com.jarvis.assistant.databinding.ActivityShareTextBinding
import com.jarvis.assistant.runtime.EmbeddedRuntime
import com.jarvis.assistant.share.MessagePlan
import com.jarvis.assistant.share.SharedTextRequest
import com.jarvis.assistant.share.TextAction
import com.jarvis.assistant.share.sharedText
import com.jarvis.assistant.voice.Speaker
import com.jarvis.assistant.voice.SpeechChunks
import java.time.LocalDate
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Only the reviewed text and output survive rotation. Opening the screen never starts work. */
internal class ShareDraft : ViewModel() {
    var plan: MessagePlan? = null
    var passage: String? = null
    var output = ""
    var action: TextAction? = null
}

class ShareTextActivity : AppCompatActivity() {
    private lateinit var ui: ActivityShareTextBinding
    private val draft by lazy { ViewModelProvider(this)[ShareDraft::class.java] }
    private val settings by lazy { Settings(this) }
    private val runtime by lazy { EmbeddedRuntime.get(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private var request: SharedTextRequest? = null
    private var work: Future<*>? = null
    private var speaker: Speaker? = null
    private val busy get() = request != null || speaker != null
    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val prefs by lazy { getSharedPreferences("jarvis", Context.MODE_PRIVATE) }
    private val modeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "ai_mode" && busy) stopWork()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivityShareTextBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()
        ui.toolbar.setNavigationOnClickListener { finish() }
        if (draft.passage == null) draft.passage = intent.sharedText()
        val passage = draft.passage
        if (passage == null || passage.length > MAX_CHARS) {
            ui.status.setText(if (passage == null) R.string.share_empty else R.string.share_too_long)
            ui.passage.isEnabled = false
            buttons()
            return
        }
        ui.passage.setText(passage)
        ui.result.setText(draft.output)
        showResult()
        ui.passage.doAfterTextChanged {
            draft.passage = it.toString()
            draft.plan = null
            draft.action = null
            draft.output = ""
            ui.result.text?.clear()
            ui.status.text = ""
            showResult()
            buttons()
        }
        ui.result.doAfterTextChanged { draft.output = it.toString(); ui.copy.isEnabled = !it.isNullOrBlank() }
        ui.read.setOnClickListener { if (canStart()) readAloud() }
        ui.summarize.setOnClickListener { if (canStart()) generate(TextAction.SUMMARY) }
        ui.reply.setOnClickListener { if (canStart()) generate(TextAction.REPLY) }
        ui.createEvent.setOnClickListener {
            if (canStart() && supportFragmentManager.findFragmentByTag("plan") == null) {
                if (draft.plan == null) draft.plan = MessagePlan.extract(ui.passage.text.toString(), LocalDate.now())
                PlanDialog().show(supportFragmentManager, "plan")
            }
        }
        ui.stop.setOnClickListener { stopWork() }
        ui.copy.setOnClickListener {
            if (locked || draft.output.isBlank()) return@setOnClickListener
            val clip = ClipData.newPlainText(getString(R.string.share_to_jarvis), draft.output)
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            ui.status.setText(R.string.share_copied)
        }
        buttons()
        prefs.registerOnSharedPreferenceChangeListener(modeListener)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        stopWork()
        setIntent(intent)
        (supportFragmentManager.findFragmentByTag("plan") as? PlanDialog)?.dismissAllowingStateLoss()
        draft.passage = null
        draft.plan = null
        draft.action = null
        draft.output = ""
        recreate()
    }

    private fun canStart(): Boolean {
        if (locked) { ui.status.setText(R.string.share_unlock); return false }
        if (ui.passage.length() > MAX_CHARS) { ui.status.setText(R.string.share_too_long); return false }
        return !busy && !ui.passage.text.isNullOrBlank()
    }

    private fun buttons() {
        val enabled = !busy && !ui.passage.text.isNullOrBlank()
        ui.createEvent.isEnabled = enabled
        ui.read.isEnabled = enabled
        ui.summarize.isEnabled = enabled
        ui.reply.isEnabled = enabled
        ui.stop.isVisible = busy
    }

    private fun showResult() {
        ui.resultField.isVisible = draft.action != null
        ui.copy.isVisible = draft.action != null
        ui.copy.isEnabled = draft.output.isNotBlank()
        ui.resultField.hint = getString(if (draft.action == TextAction.REPLY) R.string.share_draft else R.string.share_summary)
    }

    private fun readAloud() {
        val passage = ui.passage.text.toString().trim()
        val mode = settings.aiMode
        val voice = Speaker(this, offlineOnly = mode == AiMode.OFFLINE)
        if (mode == AiMode.OFFLINE && !voice.canSpeakOffline && !com.jarvis.assistant.router.Lexicon.hasArabic(passage)) {
            ui.status.setText(R.string.share_need_voice)
            return
        }
        speaker = voice
        ui.passage.isEnabled = false
        ui.status.setText(R.string.share_reading)
        buttons()
        fun readNext(remaining: String) {
            if (speaker !== voice) return
            if (settings.aiMode != mode || locked || remaining.isEmpty() || voice.playbackFailed) {
                val failed = voice.playbackFailed
                stopWork()
                ui.status.text = if (failed) getString(R.string.share_voice_failed) else ""
                return
            }
            val (piece, rest) = SpeechChunks.take(remaining, 1500)
            voice.speak(piece) { readNext(rest) }
        }
        readNext(passage)
    }

    private fun generate(action: TextAction) {
        val text = ui.passage.text.toString().trim()
        val mode = settings.aiMode
        val modelRuntime = runtime.takeIf { settings.embeddedRuntimeEnabled && it.hasModel() }
        val router = AiRouter(this, settings, LocalServerManager(this, settings), { null }, modelRuntime)
        val job = SharedTextRequest(router, { profile ->
            !locked && settings.aiMode == mode && (mode != AiMode.OFFLINE || profile.runtimeClient != null)
        })
        request = job
        modelRuntime?.attach(job)
        ui.passage.isEnabled = false
        draft.action = null
        ui.result.text?.clear()
        showResult()
        ui.status.setText(if (action == TextAction.SUMMARY) R.string.share_summarizing else R.string.share_drafting)
        buttons()
        work = worker.submit {
            val result = try {
                job.generate(action, text) { message -> runOnUiThread { if (request === job && !locked) ui.status.text = message } }
            } catch (_: CancellationException) { null } catch (_: Exception) { null }
            runOnUiThread {
                if (request !== job) return@runOnUiThread
                endModelWork()
                ui.passage.isEnabled = true
                buttons()
                when {
                    locked -> ui.status.setText(R.string.share_unlock)
                    result == null -> ui.status.setText(if (settings.aiMode == AiMode.OFFLINE) R.string.share_need_model else R.string.share_model_failed)
                    else -> {
                        draft.action = action
                        ui.result.setText(result)
                        ui.status.text = ""
                        showResult()
                    }
                }
            }
        }
    }

    private fun endModelWork() {
        val job = request ?: return
        request = null
        job.cancel()
        work?.cancel(true)
        work = null
        runtime.detach(job)
    }

    private fun stopWork() {
        if (!busy) return
        endModelWork()
        val voice = speaker
        speaker = null
        voice?.shutdown()
        ui.passage.isEnabled = true
        ui.status.setText(R.string.share_stopped)
        buttons()
    }

    override fun onStop() {
        stopWork()
        super.onStop()
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(modeListener)
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object { private const val MAX_CHARS = 64_000 }
}
