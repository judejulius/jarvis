package com.jarvis.assistant.router

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.agent.SensitiveActions
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.apps.AppAction
import com.jarvis.assistant.apps.ScreenItem
import com.jarvis.assistant.apps.YouTubeAction
import com.jarvis.assistant.contacts.ContactEntry
import com.jarvis.assistant.contacts.ContactMatcher
import com.jarvis.assistant.contacts.ContactResolver
import com.jarvis.assistant.contacts.PermissionActivity
import com.jarvis.assistant.contacts.PhoneNumber
import com.jarvis.assistant.memory.MemoryStore
import com.jarvis.assistant.memory.SensitiveFilter
import com.jarvis.assistant.runtime.EmbeddedRuntime
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import android.provider.Settings as AndroidSettings

/**
 * Runs [FastCommand]s with direct Android APIs: intents, AudioManager, the camera flash, media keys and the
 * accessibility service. No language model is involved. Each action reports what actually happened, and checks the
 * result where Android lets it (app in front, volume level, torch state, music playing) before saying it worked.
 *
 * Call [execute] from a worker thread: some actions wait briefly to verify the outcome.
 */
class FastActionExecutor(
    context: Context,
    private val settings: Settings,
    private val memory: () -> MemoryStore?,
) {
    /**
     * [handled] false means "not something I can do directly": the caller should hand the request to the model.
     * [app] and [how] tell which app was opened and how it was matched.
     */
    data class Result(
        val handled: Boolean,
        val success: Boolean,
        val message: String,
        val app: AppEntry? = null,
        val how: String = "",
        /** True when the action cannot be taken back (a call was placed). */
        val irreversible: Boolean = false,
    )

    private val app = context.applicationContext
    private val a11y get() = JarvisAccessibilityService.instance
    private val ar get() = settings.speechLanguage == "ar"

    private fun str(id: Int, vararg args: Any): String {
        val ctx = if (!ar) app else {
            val cfg = android.content.res.Configuration(app.resources.configuration).apply { setLocale(Locale("ar")) }
            app.createConfigurationContext(cfg)
        }
        return ctx.getString(id, *args)
    }

    @Volatile private var appCache: Pair<Long, List<AppEntry>>? = null

    @Volatile private var torchOn = false
    @Volatile private var torchWatching = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchOn = enabled
        }
    }

    private val resolver by lazy { ContactResolver(app) }

    /**
     * [asker] speaks a question and returns what the user answers (null if nothing). It is used for "which one?" and
     * "call her?" questions. Without it, actions that need an answer do nothing risky.
     */
    fun execute(cmd: FastCommand, asker: ((String) -> String?)? = null): Result = execute(cmd, {}, { true }, asker)

    fun execute(cmd: FastCommand, recordStep: (String) -> Unit, canAct: () -> Boolean = { true }, asker: ((String) -> String?)?): Result = try {
        if (!canAct()) Result(true, false, if (ar) "المهمة اتوقفت." else "Task stopped.") else run(cmd, recordStep, canAct, asker)
    } catch (e: SecurityException) {
        Log.w(TAG, "${cmd.javaClass.simpleName} not permitted", e)
        Result(true, false, if (ar) "أندرويد ما سمحش بكده." else "Android didn't allow that.")
    } catch (e: Exception) {
        Log.w(TAG, "${cmd.javaClass.simpleName} failed", e)
        Result(true, false, if (ar) "معلش، ده ما اشتغلش." else "Sorry, that didn't work.")
    }

    private fun run(cmd: FastCommand, recordStep: (String) -> Unit, canAct: () -> Boolean, asker: ((String) -> String?)?): Result = when (cmd) {
        is FastCommand.OpenApp -> openApp(cmd.query, canAct, asker)
        is FastCommand.OpenInstalledApp -> {
            val entry = installedApps().firstOrNull { it.packageName == cmd.packageName }
            if (entry == null) Result(true, false, str(R.string.routine_app_missing))
            else launchApp(entry, "package", canAct, requireForeground = true)
        }
        is FastCommand.Press -> press(cmd.key)
        is FastCommand.Scroll -> withPhoneControl { svc ->
            val msg = svc.scroll(null, cmd.direction)
            val ok = !msg.contains("failed")
            val text = if (!ar) {
                if (ok) "Scrolled ${cmd.direction}." else "I couldn't scroll."
            } else {
                val dirAr = when (cmd.direction) {
                    "up" -> "لفوق"
                    "left" -> "شمال"
                    "right" -> "يمين"
                    else -> "لتحت"
                }
                if (ok) "عملت اسكرول $dirAr." else "ما قدرتش أعمل اسكرول."
            }
            Result(true, ok, text)
        }
        is FastCommand.Volume -> volume(cmd)
        is FastCommand.Flashlight -> flashlight(cmd)
        is FastCommand.Media -> media(cmd.action)
        is FastCommand.WebSearch -> webSearch(cmd)
        is FastCommand.Guide -> {
            if (cmd.topic == null) Result(true, true, str(R.string.guide_topics))
            else withPhoneControl { svc ->
                val target = if (cmd.topic != GuideTopic.NOTIFICATIONS) null else {
                    val apps = installedApps()
                    if (cmd.appName == "this app") {
                        val foreground = svc.rootInActiveWindow?.packageName?.toString()
                        val home = app.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                        apps.singleOrNull { it.packageName == foreground && it.packageName != home }
                    }
                    else apps.singleOrNull { Lexicon.normalize(it.label) == cmd.appName }
                }
                if (cmd.topic == GuideTopic.NOTIFICATIONS && target == null) Result(true, false, str(R.string.guide_name_app))
                else {
                    val outcome = com.jarvis.assistant.accessibility.SettingsGuide(svc).run(cmd.topic, target?.packageName, canAct)
                    Result(true, outcome == R.string.guide_changed, str(outcome))
                }
            }
        }
        is FastCommand.OpenSettings -> openSettings(cmd)
        FastCommand.OpenCamera -> {
            val ok = startIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            val msg = if (ar) {
                if (ok) "بفتح الكاميرا." else "ما قدرتش أفتح الكاميرا."
            } else {
                if (ok) "Opening the camera." else "I couldn't open the camera."
            }
            Result(true, ok, msg)
        }
        is FastCommand.SetAlarm -> setAlarm(cmd)
        is FastCommand.SetTimer -> setTimer(cmd)
        is FastCommand.Dial -> {
            val ok = startIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(cmd.number))))
            val msg = if (ar) {
                if (ok) "فتحت شاشة الاتصال بالرقم ده. دوس اتصال عشان تتصل." else "ما قدرتش أفتح شاشة الاتصال."
            } else {
                if (ok) "The dialer is open with that number. Tap call to place it." else "I couldn't open the dialer."
            }
            Result(true, ok, msg)
        }
        is FastCommand.CallContact -> callContact(cmd.name, canAct, asker)
        is FastCommand.PlayYouTube -> if (settings.aiMode == AiMode.OFFLINE) {
            Result(true, false, if (ar) "البحث في يوتيوب محتاج وضع الأونلاين." else "YouTube search requires an online mode.")
        } else {
            playYouTube(cmd.query, recordStep, canAct)
        }
        is FastCommand.TapText -> withPhoneControl { svc ->
            val msg = svc.tapByText(cmd.text, canAct)
            val ok = msg.startsWith("Tapped")
            val text = if (!ar) msg else if (ok) "دوست على ${cmd.text}." else "ما لقتش ${cmd.text} على الشاشة."
            Result(true, ok, text, irreversible = msg == "Tapped by you.")
        }
        is FastCommand.TypeText -> withPhoneControl { svc ->
            val msg = try { svc.typeText(null, cmd.text, false) } catch (e: IllegalStateException) { e.message ?: "No text field is focused." }
            val ok = msg.startsWith("Typed")
            val text = if (ok) {
                if (ar) "كتبتها." else "Typed it."
            } else {
                if (ar) "مفيش خانة كتابة متفعلة دلوقتي." else msg
            }
            Result(true, ok, text)
        }
        FastCommand.Screenshot -> withPhoneControl { svc ->
            val msg = svc.pressKey("screenshot")
            val ok = msg.startsWith("Pressed")
            Result(true, ok, if (ar) {
                if (ok) "باخد لقطة شاشة." else "ما قدرتش آخد لقطة شاشة."
            } else {
                if (ok) "Taking a screenshot." else "I couldn't take a screenshot."
            })
        }
        FastCommand.LockScreen -> withPhoneControl { svc ->
            val msg = svc.pressKey("lock")
            val ok = msg.startsWith("Pressed")
            Result(true, ok, if (ar) {
                if (ok) "بقفل الشاشة." else "ما قدرتش أقفل الشاشة."
            } else {
                if (ok) "Locking the screen." else "I couldn't lock the screen."
            })
        }
        is FastCommand.Ask -> ask(cmd.kind)
        is FastCommand.SetMode -> setMode(cmd.mode)
        is FastCommand.SetLanguage -> setLanguage(cmd.lang)
        is FastCommand.RuntimeControl -> runtimeControl(cmd.action)
    }

    // ---- Apps ----

    /** Launchable apps, cached for a short time so repeated commands are instant. */
    fun installedApps(): List<AppEntry> {
        val now = SystemClock.elapsedRealtime()
        appCache?.let { if (now - it.first < APP_CACHE_MS) return it.second }
        val pm = app.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
            .distinctBy { it.packageName }
        appCache = now to list
        return list
    }

    private fun openApp(query: String, canAct: () -> Boolean, asker: ((String) -> String?)?): Result {
        val m = AppMatcher.match(query, installedApps()) { phrase -> runCatching { memory()?.appAlias(phrase) }.getOrNull() }
        val entry = m.app
        if (entry == null) {
            if (m.ambiguous.isNotEmpty()) {
                val msg = if (ar) {
                    "أنهي واحد: ${m.ambiguous.joinToString(" ولا ") { it.label }}؟ قول الاسم كامل."
                } else {
                    "Which one: ${m.ambiguous.joinToString(" or ") { it.label }}? Please say the full name."
                }
                return Result(true, false, msg)
            }
            m.notInstalled?.let {
                val msg = if (ar) {
                    "تطبيق $it مش متثبت على الموبايل ده."
                } else {
                    "${it.replaceFirstChar { c -> c.uppercase() }} isn't installed on this phone."
                }
                return Result(true, false, msg)
            }
            return Result(false, false, "")
        }
        // A match that only "sounds like" the name is confirmed first. A yes teaches Jarvis the name for next time.
        if (m.how == "sound" && asker != null) {
            val answer = asker(if (ar) "قصدك ${entry.label}؟" else "Did you mean ${entry.label}?")
            if (!SensitiveActions.isYes(answer)) return Result(true, true, if (ar) "تمام، مش هفتحه." else "Okay, I won't open it.")
            if (!canAct()) return Result(true, false, if (ar) "المهمة اتوقفت." else "Task stopped.")
            learnAlias(query, entry)
        }
        return launchApp(entry, m.how, canAct)
    }

    private fun launchApp(entry: AppEntry, how: String, canAct: () -> Boolean, requireForeground: Boolean = false): Result {
        val svc = a11y
        if (!canAct()) return Result(true, false, if (ar) "المهمة اتوقفت." else "Task stopped.")
        val started = if (svc != null) svc.openPackage(entry.packageName, entry.activity) else startLaunchIntent(entry.packageName)
        if (!started) {
            return Result(true, false, if (ar) "ما قدرتش أفتح ${entry.label}." else "I couldn't open ${entry.label}.", entry, how)
        }
        if (svc == null) {
            val msg = if (ar) {
                "حاولت أفتح ${entry.label}. شغّل التحكم في الموبايل من إعدادات جارفيس عشان أفتح التطبيقات بشكل مضمون."
            } else {
                "I tried to open ${entry.label}. Turn on phone control in Jarvis so I can open apps reliably."
            }
            return Result(true, false, msg, entry, how)
        }
        val shown = svc.waitForForeground(entry.packageName, FOREGROUND_WAIT_MS)
        val msg = if (ar) {
            if (shown) "فتحت ${entry.label}." else "طلبت من أندرويد يفتح ${entry.label}، بس مش قادر أتأكد إنه اتفتح قدامك."
        } else {
            if (shown) "Opened ${entry.label}." else "I asked Android to open ${entry.label}, but I couldn't confirm it came to the front."
        }
        return Result(true, shown || !requireForeground, msg, entry, how)
    }

    private fun startLaunchIntent(pkg: String): Boolean {
        val intent = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return startIntent(intent)
    }

    // ---- Navigation and screen ----

    private fun press(key: String): Result = withPhoneControl { svc ->
        val msg = svc.pressKey(key)
        val ok = msg.startsWith("Pressed")
        val say = if (ar) {
            when (key) {
                "back" -> "برجع لورا."
                "home" -> "الشاشة الرئيسية."
                "recents" -> "التطبيقات الأخيرة."
                "notifications" -> "الإشعارات."
                "quick_settings" -> "الإعدادات السريعة."
                else -> "تمام."
            }
        } else {
            when (key) {
                "back" -> "Going back."
                "home" -> "Home."
                "recents" -> "Recent apps."
                "notifications" -> "Notifications."
                "quick_settings" -> "Quick settings."
                else -> "Done."
            }
        }
        Result(true, ok, if (ok) say else if (ar) "ما قدرتش أعمل كده." else "I couldn't do that.")
    }

    private inline fun withPhoneControl(block: (JarvisAccessibilityService) -> Result): Result {
        val svc = a11y ?: return Result(
            true,
            false,
            if (ar) "شغّل التحكم في الموبايل من تطبيق جارفيس الأول." else "Please turn on phone control in the Jarvis app first.",
        )
        return block(svc)
    }

    // ---- Sound, flashlight, media ----

    private fun volume(cmd: FastCommand.Volume): Result {
        val am = app.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        when (cmd.change) {
            VolumeChange.UP -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            VolumeChange.DOWN -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            VolumeChange.MUTE -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            VolumeChange.UNMUTE -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            VolumeChange.SET -> {
                val level = ((cmd.percent ?: 50) * max / 100f).roundToInt().coerceIn(0, max)
                am.setStreamVolume(stream, level, AudioManager.FLAG_SHOW_UI)
                if (am.getStreamVolume(stream) != level) return Result(true, false, str(R.string.routine_volume_failed))
            }
        }
        val percent = (am.getStreamVolume(stream) * 100f / max).roundToInt()
        val msg = if (ar) {
            if (am.isStreamMute(stream)) "تم كتم الصوت." else "الصوت بقى $percent في المية."
        } else {
            if (am.isStreamMute(stream)) "Muted." else "Volume is $percent percent."
        }
        return Result(true, true, msg)
    }

    private fun flashlight(cmd: FastCommand.Flashlight): Result {
        val cm = app.getSystemService(CameraManager::class.java)
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            val c = cm.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: return Result(
            true,
            false,
            if (ar) "الموبايل ده مفيهوش كشاف أقدر أستخدمه." else "This phone has no flashlight I can use.",
        )
        if (!torchWatching) {
            cm.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
            torchWatching = true
            Thread.sleep(200) // the callback reports the current state shortly after registering
        }
        val want = cmd.on ?: !torchOn
        cm.setTorchMode(cameraId, want)
        waitUntil(800) { torchOn == want }
        return if (torchOn == want) {
            val msg = if (ar) {
                if (want) "شغّلت الكشاف." else "طفيت الكشاف."
            } else {
                if (want) "Flashlight on." else "Flashlight off."
            }
            Result(true, true, msg)
        } else {
            val msg = if (ar) {
                if (want) "ما قدرتش أشغّل الكشاف." else "ما قدرتش أطفي الكشاف."
            } else {
                "I couldn't turn the flashlight ${if (want) "on" else "off"}."
            }
            Result(true, false, msg)
        }
    }

    private fun media(action: MediaAction): Result {
        val am = app.getSystemService(AudioManager::class.java)
        val playing = am.isMusicActive
        if (!playing && action != MediaAction.PLAY) {
            return Result(true, action == MediaAction.PAUSE, if (ar) "مفيش حاجة شغالة دلوقتي." else "Nothing is playing right now.")
        }
        val code = when (action) {
            MediaAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return when (action) {
            MediaAction.PAUSE ->
                if (waitUntil(900) { !am.isMusicActive }) Result(true, true, if (ar) "وقفت التشغيل." else "Paused.")
                else Result(true, false, if (ar) "بعتّ أمر الإيقاف، بس الصوت لسه شغال." else "I sent pause, but music is still playing.")
            MediaAction.PLAY ->
                if (playing || waitUntil(1500) { am.isMusicActive }) Result(true, true, if (ar) "شغّلت التشغيل." else "Playing.")
                else Result(
                    true,
                    false,
                    if (ar) "بعتّ أمر التشغيل، بس مفيش حاجة بدأت. افتح تطبيق الموسيقى الأول."
                    else "I sent play, but nothing started. Open your music app first.",
                )
            MediaAction.NEXT -> Result(true, true, if (ar) "التراك اللي بعده." else "Next track.")
            MediaAction.PREVIOUS -> Result(true, true, if (ar) "التراك اللي قبله." else "Previous track.")
        }
    }

    private fun waitUntil(ms: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (true) {
            if (condition()) return true
            if (SystemClock.elapsedRealtime() >= end) return false
            Thread.sleep(60)
        }
    }

    // ---- Search, settings, clock ----

    private fun webSearch(cmd: FastCommand.WebSearch): Result {
        if (settings.aiMode == AiMode.OFFLINE) {
            return Result(true, false, if (ar) "البحث على الإنترنت محتاج وضع الأونلاين." else "Web search requires an online mode.")
        }
        val q = URLEncoder.encode(cmd.query, "UTF-8")
        val youtube = cmd.site == "youtube"
        val url = if (youtube) "https://www.youtube.com/results?search_query=$q" else "https://www.google.com/search?q=$q"
        val ok = startIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        val msg = if (ar) {
            val where = if (youtube) "يوتيوب" else "جوجل"
            if (ok) "بدور على $where عن ${cmd.query}." else "ما قدرتش أبدأ البحث."
        } else {
            val where = if (youtube) "YouTube" else "Google"
            if (ok) "Searching $where for ${cmd.query}." else "I couldn't start the search."
        }
        return Result(true, ok, msg)
    }

    private fun openSettings(cmd: FastCommand.OpenSettings): Result {
        val action = when (cmd.page) {
            "wifi" -> AndroidSettings.ACTION_WIFI_SETTINGS
            "bluetooth" -> AndroidSettings.ACTION_BLUETOOTH_SETTINGS
            "battery" -> AndroidSettings.ACTION_BATTERY_SAVER_SETTINGS
            "display" -> AndroidSettings.ACTION_DISPLAY_SETTINGS
            "sound" -> AndroidSettings.ACTION_SOUND_SETTINGS
            "location" -> AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS
            "airplane" -> AndroidSettings.ACTION_AIRPLANE_MODE_SETTINGS
            "hotspot", "data" -> AndroidSettings.ACTION_WIRELESS_SETTINGS
            "apps" -> AndroidSettings.ACTION_APPLICATION_SETTINGS
            "storage" -> AndroidSettings.ACTION_INTERNAL_STORAGE_SETTINGS
            "accessibility" -> AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS
            "developer" -> AndroidSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            "date" -> AndroidSettings.ACTION_DATE_SETTINGS
            "language" -> AndroidSettings.ACTION_LOCALE_SETTINGS
            "notification" -> "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"
            else -> AndroidSettings.ACTION_SETTINGS
        }
        val ok = startIntent(Intent(action)) || startIntent(Intent(AndroidSettings.ACTION_SETTINGS))
        if (ar) {
            val arName = when (cmd.page) {
                "wifi" -> "الواي فاي"
                "bluetooth" -> "البلوتوث"
                "battery" -> "البطارية"
                "display" -> "الشاشة"
                "sound" -> "الصوت"
                "location" -> "الموقع"
                "airplane" -> "وضع الطيران"
                "hotspot" -> "نقطة الاتصال"
                "data" -> "بيانات الهاتف"
                "apps" -> "التطبيقات"
                "storage" -> "التخزين"
                "accessibility" -> "إمكانية الوصول"
                "developer" -> "المطور"
                "date" -> "التاريخ"
                "language" -> "اللغة"
                "notification" -> "الإشعارات"
                else -> cmd.page
            }
            return when {
                !ok -> Result(true, false, "ما قدرتش أفتح الإعدادات.")
                cmd.toggleRequested -> Result(true, true, "أندرويد ما بيسمحش للتطبيقات تغيّر $arName مباشر، ففتحت لك إعداداتها.")
                else -> Result(true, true, "فتحت إعدادات $arName.")
            }
        }
        val name = cmd.page.replaceFirstChar { it.uppercase() }
        return when {
            !ok -> Result(true, false, "I couldn't open settings.")
            cmd.toggleRequested -> Result(true, true, "Android doesn't let apps switch $name directly, so I opened its settings.")
            else -> Result(true, true, "Opening $name settings.")
        }
    }

    private fun setAlarm(cmd: FastCommand.SetAlarm): Result {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = startIntent(intent)
        val h12 = if (cmd.hour % 12 == 0) 12 else cmd.hour % 12
        if (ar) {
            val period = if (cmd.hour < 12) "صباحاً" else "مساءً"
            val label = "%d:%02d %s".format(Locale.US, h12, cmd.minute, period)
            return Result(true, ok, if (ok) "طلبت من تطبيق الساعة يظبط المنبه على $label." else "ما لقتش تطبيق ساعة أظبط عليه المنبه.")
        }
        val label = "%d:%02d %s".format(Locale.US, h12, cmd.minute, if (cmd.hour < 12) "AM" else "PM")
        return Result(true, ok, if (ok) "I've asked your clock app to set an alarm for $label." else "I couldn't find a clock app to set the alarm.")
    }

    private fun setTimer(cmd: FastCommand.SetTimer): Result {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, cmd.seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = startIntent(intent)
        val minutes = cmd.seconds / 60
        if (ar) {
            val label = when {
                cmd.seconds % 3600 == 0 -> when (val h = cmd.seconds / 3600) {
                    1 -> "ساعة"
                    2 -> "ساعتين"
                    in 3..10 -> "$h ساعات"
                    else -> "$h ساعة"
                }
                minutes > 0 && cmd.seconds % 60 == 0 -> when (minutes) {
                    1 -> "دقيقة"
                    2 -> "دقيقتين"
                    in 3..10 -> "$minutes دقائق"
                    else -> "$minutes دقيقة"
                }
                else -> "${cmd.seconds} ثانية"
            }
            return Result(true, ok, if (ok) "طلبت من تطبيق الساعة يبدأ مؤقّت $label." else "ما لقتش تطبيق ساعة أبدأ منه المؤقّت.")
        }
        val label = when {
            cmd.seconds % 3600 == 0 -> "${cmd.seconds / 3600} hour"
            minutes > 0 && cmd.seconds % 60 == 0 -> "$minutes minute"
            else -> "${cmd.seconds} second"
        }
        return Result(true, ok, if (ok) "I've asked your clock app to start a $label timer." else "I couldn't find a clock app to start the timer.")
    }

    // ---- Actions inside other apps ----

    /**
     * Searches YouTube in the YouTube app, taps the first real video result and checks whether sound starts. It reports
     * what it could confirm: a result picked, and audio playing. YouTube may show an ad first, ask to sign in, or change
     * its screens; in those cases the answer says so instead of claiming playback.
     */
    private fun playYouTube(rawQuery: String, recordStep: (String) -> Unit, canAct: () -> Boolean): Result {
        val query = YouTubeAction.cleanQuery(rawQuery)
        val svc = a11y ?: return Result(
            true,
            false,
            if (ar) "شغّل التحكم في الموبايل من تطبيق جارفيس الأول." else "Please turn on phone control in the Jarvis app first.",
        )
        val installed = installedApps().any { it.packageName == YouTubeAction.packageName }
        if (!installed) {
            val url = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8")
            val ok = startIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            val msg = if (ar) {
                if (ok) "يوتيوب مش متثبت، فدورت على $query في المتصفح. مقدرش أشغّل الفيديو من هناك."
                else "ما قدرتش أفتح يوتيوب."
            } else {
                if (ok) "YouTube isn't installed, so I searched for $query in the browser. I can't start playback there."
                else "I couldn't open YouTube."
            }
            return Result(true, ok, msg)
        }
        val search = Intent(Intent.ACTION_SEARCH).setPackage(YouTubeAction.packageName).putExtra(android.app.SearchManager.QUERY, query)
        if (!svc.launch(search)) {
            return Result(true, false, if (ar) "ما قدرتش أفتح البحث في يوتيوب." else "I couldn't open YouTube's search.")
        }
        recordStep("Requested a search in YouTube.")
        if (!svc.waitForForeground(YouTubeAction.packageName, 6_000)) {
            val msg = if (ar) "طلبت من يوتيوب يدور على $query، بس مقدرش أتأكد إنه اتفتح."
            else "I asked YouTube to search for $query, but I couldn't confirm that it opened."
            return Result(true, false, msg)
        }
        recordStep("Opened YouTube.")
        val pick = waitForResult(svc, YouTubeAction, 8_000)
            ?: return Result(
                true,
                false,
                if (ar) "يوتيوب عارض نتائج لـ $query، بس ما قدرتش أختار فيديو بنفسي. النتائج قدامك على الشاشة."
                else "YouTube is showing results for $query, but I couldn't pick a video myself. It's on the screen.",
            )
        recordStep("Found a video in the search results.")
        if (!canAct()) return Result(true, false, if (ar) "المهمة اتوقفت." else "Task stopped.")
        val tapped = svc.tapVideoResult(pick.first, pick.second)
        if (!tapped.startsWith("Tapped")) {
            return Result(true, false, if (ar) "لقيت فيديو بس ما قدرتش أدوس عليه." else "I found a video but couldn't tap it.")
        }
        val am = app.getSystemService(AudioManager::class.java)
        recordStep("Tapped the video.")
        val title = pick.second
        return if (waitUntil(9_000) { am.isMusicActive }) {
            Result(true, true, if (ar) "بشغّل $title." else "Playing $title.")
        } else {
            val msg = if (ar) "فتحت $title، بس مقدرش أتأكد إنه شغال. ممكن يكون بيحمّل أو بيعرض إعلان."
            else "I opened $title, but I can't confirm that it's playing. It may be loading or showing an ad."
            Result(true, false, msg)
        }
    }

    /** Reads the screen every half second until [action] finds a result to tap. Returns the element id and a title. */
    private fun waitForResult(svc: JarvisAccessibilityService, action: AppAction, timeoutMs: Long): Pair<Int, String>? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val shot = svc.readScreen(150)
            if (shot.foregroundPackage == action.packageName) {
                val items = shot.elements.map { (id, node) ->
                    ScreenItem(id, (node.contentDescription ?: node.text)?.toString().orEmpty(), node.isClickable)
                }
                action.pickResult(items)?.let { return it.id to action.titleOf(it) }
            }
            Thread.sleep(500)
        }
        return null
    }

    // ---- Calling ----

    private fun askForPermissions() {
        startIntent(PermissionActivity.intent(app))
    }

    private fun callContact(name: String, canAct: () -> Boolean, asker: ((String) -> String?)?): Result {
        if (!resolver.hasContactsPermission()) {
            askForPermissions()
            val msg = if (ar) "محتاج إذن الوصول لجهات الاتصال قبل ما أتصل بـ $name. فتحت لك شاشة الأذونات."
            else "I need permission to read your contacts before I can call $name. I've opened the permission screen."
            return Result(true, false, msg)
        }
        val match = ContactMatcher.find(name, resolver.contacts())
        val contact: ContactEntry = when {
            match.matches.isEmpty() -> return Result(
                true,
                false,
                if (ar) "ما لقتش حد باسم $name في جهات الاتصال." else "I couldn't find anyone called $name in your contacts.",
            )
            match.ambiguous -> {
                val sep = if (ar) " ولا " else " or "
                val options = match.matches.joinToString(sep) { it.name }
                if (asker == null) {
                    val msg = if (ar) "$name منطبق على $options. قول الاسم كامل."
                    else "$name matches $options. Please say the full name."
                    return Result(true, false, msg)
                }
                val answer = asker(if (ar) "أنهي واحد: $options؟" else "Which one: $options?")
                ContactMatcher.pick(answer.orEmpty(), match.matches)
                    ?: return Result(
                        true,
                        false,
                        if (ar) "مش متأكد قصدك مين، فما اتصلتش بحد." else "I'm not sure which one you meant, so I haven't called anyone.",
                    )
            }
            else -> match.matches.single()
        }
        val number = ContactMatcher.bestNumber(contact) ?: return Result(
            true,
            false,
            if (ar) "${contact.name} ملهوش رقم تليفون متسجل." else "${contact.name} has no phone number saved.",
        )

        // A call is never placed on a guess: sound-alike matches are always confirmed, and so is everything else unless
        // the user turned confirmations off. Without a way to ask, the dialer is opened instead of calling.
        val weak = match.how in setOf("fuzzy", "sound", "prefix")
        if (settings.confirmSensitive || weak) {
            if (asker == null) return dialInstead(contact, number)
            val prompt = if (ar) "أتصل بـ ${ContactMatcher.describe(contact, number)} على رقم ${number.number}؟"
            else "Call ${ContactMatcher.describe(contact, number)} at ${number.number}?"
            val answer = asker(prompt)
            if (!SensitiveActions.isYes(answer)) return Result(true, true, if (ar) "تمام، مش هتصل." else "Okay, I won't call.")
        }
        if (!canAct()) return Result(true, false, if (ar) "المهمة اتوقفت." else "Task stopped.")
        return placeCall(contact, number)
    }

    private fun uriFor(n: PhoneNumber) = Uri.parse("tel:" + Uri.encode(n.number.filter { it.isDigit() || it == '+' }))

    private fun dialInstead(contact: ContactEntry, number: PhoneNumber): Result {
        val ok = startIntent(Intent(Intent.ACTION_DIAL, uriFor(number)))
        val msg = if (ar) {
            if (ok) "فتحت شاشة الاتصال برقم ${contact.name}. دوس اتصال عشان تتصل." else "ما قدرتش أفتح شاشة الاتصال."
        } else {
            if (ok) "I opened the dialer with ${contact.name}'s number. Tap call to place it." else "I couldn't open the dialer."
        }
        return Result(true, ok, msg)
    }

    // CALL_PHONE is checked through ContactResolver.hasCallPermission() just below; lint cannot see through that.
    @SuppressLint("MissingPermission")
    private fun placeCall(contact: ContactEntry, number: PhoneNumber): Result {
        if (!resolver.hasCallPermission()) {
            askForPermissions()
            val r = dialInstead(contact, number)
            val deniedMsg = if (ar) "معنديش إذن إجراء المكالمات لسه، ففتحت شاشة الاتصال برقم ${contact.name}. دوس اتصال."
            else "I'm not allowed to place calls yet, so I opened the dialer with ${contact.name}'s number. Tap call."
            return r.copy(message = if (r.success) deniedMsg else r.message)
        }
        if (!startIntent(Intent(Intent.ACTION_CALL, uriFor(number)))) {
            return Result(true, false, if (ar) "ما قدرتش أبدأ المكالمة مع ${contact.name}." else "I couldn't start the call to ${contact.name}.")
        }
        if (!resolver.hasPhoneStatePermission()) {
            val msg = if (ar) "طلبت من أندرويد يتصل بـ ${contact.name}. مقدرش أتأكد إن المكالمة بدأت."
            else "I've asked Android to call ${contact.name}. I can't confirm that it connected."
            return Result(true, true, msg, irreversible = true)
        }
        return if (waitUntil(7_000) { resolver.inCall() }) {
            Result(true, true, if (ar) "بتصل بـ ${contact.name}." else "Calling ${contact.name}.", irreversible = true)
        } else {
            val msg = if (ar) "طلبت من أندرويد يتصل بـ ${contact.name}، بس المكالمة ما بدأتش."
            else "I asked Android to call ${contact.name}, but the call didn't start."
            Result(true, false, msg, irreversible = true)
        }
    }

    // ---- Things Jarvis can answer itself ----

    private fun ask(kind: QueryKind): Result = when (kind) {
        QueryKind.TIME -> if (ar) {
            val cal = java.util.Calendar.getInstance()
            val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
            val period = if (hour < 12) "صباحاً" else "مساءً"
            Result(true, true, "الساعة دلوقتي ${SimpleDateFormat("h:mm", Locale.US).format(cal.time)} $period.")
        } else {
            Result(true, true, "It's ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())}.")
        }
        QueryKind.DATE -> if (ar) {
            Result(true, true, "النهارده ${SimpleDateFormat("EEEE، d MMMM", Locale("ar", "EG")).format(Date())}.")
        } else {
            Result(true, true, "Today is ${SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())}.")
        }
        QueryKind.BATTERY -> {
            val bm = app.getSystemService(BatteryManager::class.java)
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val msg = if (ar) {
                "البطارية $level في المية${if (bm.isCharging) " وبتشحن" else ""}."
            } else {
                "Battery is at $level percent${if (bm.isCharging) " and charging" else ""}."
            }
            Result(true, true, msg)
        }
    }

    private fun setMode(mode: AiMode): Result {
        settings.aiMode = mode
        val msg = if (ar) when (mode) {
            AiMode.AUTO -> "الوضع التلقائي. هختار الموديل المناسب على الموبايل أو السحابة لكل طلب."
            AiMode.ONLINE -> "وضع الأونلاين. هفضّل موديلات السحابة."
            AiMode.OFFLINE -> "وضع الأوفلاين. الموديل اللي على الموبايل بس هو اللي هيرد."
        } else when (mode) {
            AiMode.AUTO -> "Automatic mode. I'll pick the local or cloud model for each request."
            AiMode.ONLINE -> "Online mode. I'll prefer your cloud models."
            AiMode.OFFLINE -> "Offline mode. Only the local model will answer."
        }
        return Result(true, true, msg)
    }

    private fun runtimeControl(action: RuntimeAction): Result {
        val rt = EmbeddedRuntime.get(app)
        if (!rt.isSupported()) {
            return Result(true, false, if (ar) "النسخة دي مش متضمن فيها تشغيل الموديل على الموبايل." else "This build doesn't include the on-device model runtime.")
        }
        val s = rt.status
        return when (action) {
            RuntimeAction.DOWNLOAD -> when {
                rt.hasModel() -> Result(true, true, if (ar) "الموديل المحلي متثبت بالفعل." else "The on-device model is already installed.")
                s.phase == EmbeddedRuntime.Phase.DOWNLOADING -> Result(
                    true,
                    true,
                    if (ar) "بيتحمّل بالفعل${if (s.percent >= 0) "، وصل ${s.percent} في المية" else ""}."
                    else "It's already downloading${if (s.percent >= 0) ", ${s.percent} percent done" else ""}.",
                )
                else -> {
                    rt.startDownloadIfNeeded(allowMobileData = true) // the user asked for it explicitly
                    Result(
                        true,
                        true,
                        if (ar) "بدأت تحميل الموديل على الموبايل، حوالي واحد جيجا بايت. هقولك أول ما يجهز."
                        else "Starting the download of the on-device model, about 1 gigabyte. I'll tell you when it's ready.",
                    )
                }
            }
            RuntimeAction.STATUS -> Result(
                true,
                true,
                if (ar) when (s.phase) {
                    EmbeddedRuntime.Phase.RUNNING -> "الموديل على الموبايل شغال."
                    EmbeddedRuntime.Phase.STARTING -> "الموديل على الموبايل بيبدأ تشغيل."
                    EmbeddedRuntime.Phase.DOWNLOADING -> "الموديل على الموبايل بيتحمّل${if (s.percent >= 0) "، ${s.percent} في المية" else ""}."
                    EmbeddedRuntime.Phase.NO_MODEL -> "الموديل على الموبايل لسه ما اتحمّلش. قول حمّل الموديل الأوفلاين."
                    EmbeddedRuntime.Phase.FAILED -> "الموديل على الموبايل فيه مشكلة. ${s.detail}"
                    EmbeddedRuntime.Phase.STOPPED -> "الموديل على الموبايل متثبت وهيشتغل لما تحتاجه."
                    EmbeddedRuntime.Phase.NO_BINARY -> "النسخة دي مش متضمن فيها تشغيل الموديل على الموبايل."
                } else when (s.phase) {
                    EmbeddedRuntime.Phase.RUNNING -> "The on-device model is running."
                    EmbeddedRuntime.Phase.STARTING -> "The on-device model is starting."
                    EmbeddedRuntime.Phase.DOWNLOADING -> "The on-device model is downloading${if (s.percent >= 0) ", ${s.percent} percent" else ""}."
                    EmbeddedRuntime.Phase.NO_MODEL -> "The on-device model isn't downloaded yet. Say download the offline model."
                    EmbeddedRuntime.Phase.FAILED -> "The on-device model has a problem. ${s.detail}"
                    EmbeddedRuntime.Phase.STOPPED -> "The on-device model is installed and will start when needed."
                    EmbeddedRuntime.Phase.NO_BINARY -> "This build doesn't include the on-device model runtime."
                },
            )
        }
    }

    private fun setLanguage(lang: String): Result {
        settings.speechLanguage = lang
        return when (lang) {
            "hi" -> Result(true, true, "Okay. I'll listen for Hindi and Hinglish with Google speech recognition, and answer in English.")
            "ar" -> Result(true, true, "تمام. هسمعك وأرد عليك بالمصري باستخدام التعرّف الصوتي من جوجل.")
            else -> Result(true, true, "Okay. English with offline recognition.")
        }
    }

    // ---- Memory ----

    /** Carries out a memory request. Only called for sentences the user spoke. */
    fun handleMemory(intent: MemoryIntent): Result {
        val store = memory() ?: return Result(true, false, if (ar) "الذاكرة مش متاحة دلوقتي." else "My memory isn't available right now.")
        return when (intent) {
            is MemoryIntent.TeachApp -> teach(store, intent)
            is MemoryIntent.TeachPhrase -> {
                if (SensitiveFilter.isSensitive(intent.phrase) || SensitiveFilter.isSensitive(intent.meaning)) Result(true, false, SensitiveFilter.REFUSAL)
                else {
                    store.addPhraseCorrection(intent.phrase, intent.meaning)
                    val msg = if (ar) "تمام. لما أسمع \"${intent.phrase}\" هفهم قصدك \"${intent.meaning}\"."
                    else "Got it. When I hear \"${intent.phrase}\", I'll understand \"${intent.meaning}\"."
                    Result(true, true, msg)
                }
            }
            is MemoryIntent.Remember -> {
                if (SensitiveFilter.isSensitive(intent.text)) return Result(true, false, SensitiveFilter.REFUSAL)
                val id = store.addFact(intent.text, intent.style)
                if (id >= 0) {
                    val msg = if (ar) {
                        if (intent.style) "تمام، هحط ده في بالي." else "تمام، هفتكر ده."
                    } else {
                        if (intent.style) "Okay, I'll keep that in mind." else "Okay, I'll remember that."
                    }
                    Result(true, true, msg)
                } else {
                    Result(true, false, if (ar) "ما قدرتش أحفظ المعلومة دي." else "I couldn't save that.")
                }
            }
            is MemoryIntent.Forget -> {
                val n = store.forget(intent.what)
                if (n > 0) {
                    val msg = if (ar) "تمام، مسحت $n ${if (n == 1) "حاجة" else "حاجات"}."
                    else "Okay, I forgot $n ${if (n == 1) "thing" else "things"}."
                    Result(true, true, msg)
                } else {
                    Result(true, true, if (ar) "معنديش حاجة متسجلة عن ده." else "I don't have anything saved about that.")
                }
            }
            MemoryIntent.ListAll -> {
                val items = store.all()
                if (items.isEmpty()) Result(true, true, if (ar) "لسه ما حفظتش حاجة." else "I haven't saved anything yet.")
                else {
                    val msg = if (ar) {
                        "فاكر ${items.size} ${if (items.size == 1) "حاجة" else "حاجات"}. آخرهم: ${items.take(3).joinToString("؛ ") { it.title }}. افتح الذكريات في جارفيس عشان تشوفهم أو تعدلهم."
                    } else {
                        "I remember ${items.size} ${if (items.size == 1) "thing" else "things"}. " +
                            "The latest: ${items.take(3).joinToString("; ") { it.title }}. Open Memories in Jarvis to see or change them."
                    }
                    Result(true, true, msg)
                }
            }
        }
    }

    private fun teach(store: MemoryStore, t: MemoryIntent.TeachApp): Result {
        val apps = installedApps()
        val target = AppMatcher.match(t.target, apps)
        val entry = target.app
        if (entry == null) {
            return if (target.ambiguous.isNotEmpty()) {
                val msg = if (ar) "${t.target} منطبق على ${target.ambiguous.joinToString(" و ") { it.label }}. قول اسم التطبيق كامل."
                else "${t.target} matches ${target.ambiguous.joinToString(" and ") { it.label }}. Please say the full app name."
                Result(true, false, msg)
            } else {
                val msg = if (ar) "ما لقتش تطبيق اسمه ${t.target}، فما حفظتهاش."
                else "I couldn't find an app called ${t.target}, so I didn't save that."
                Result(true, false, msg)
            }
        }
        val already = AppMatcher.match(t.phrase, apps) { runCatching { store.appAlias(it) }.getOrNull() }.app
        if (already?.packageName == entry.packageName) {
            val msg = if (ar) "أنا بالفعل فاهم إن \"${t.phrase}\" معناها ${entry.label}."
            else "I already understand \"${t.phrase}\" as ${entry.label}."
            return Result(true, true, msg)
        }
        store.addAlias(t.phrase, entry.packageName, entry.label)
        val msg = if (ar) "تمام. لما تقول \"${t.phrase}\" هفتّح لك ${entry.label}."
        else "Got it. When you say \"${t.phrase}\", I'll open ${entry.label}."
        return Result(true, true, msg)
    }

    /** Saves "[phrase] -> [entry]" after the user repeated a failed command with the right name. */
    fun learnAlias(phrase: String, entry: AppEntry) {
        runCatching { memory()?.addAlias(phrase, entry.packageName, entry.label) }
    }

    // ---- helpers ----

    private fun startIntent(intent: Intent): Boolean {
        a11y?.let { return it.launch(intent) }
        return try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    companion object {
        private const val TAG = "FastAction"
        private const val APP_CACHE_MS = 30_000L
        private const val FOREGROUND_WAIT_MS = 3_000L
    }
}
