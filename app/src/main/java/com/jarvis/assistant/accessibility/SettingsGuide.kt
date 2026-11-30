package com.jarvis.assistant.accessibility

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.assistant.R
import com.jarvis.assistant.router.GuideTopic
import java.util.Locale

/** Reads visible Settings controls on the task worker. Only the person using the phone operates them. */
internal class SettingsGuide(private val service: JarvisAccessibilityService) {
    private data class Step(val instruction: Int, val node: AccessibilityNodeInfo? = null, val value: Any? = null)

    fun run(topic: GuideTopic, appPackage: String?, canAct: () -> Boolean): Int {
        val intent = if (topic == GuideTopic.NOTIFICATIONS) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, appPackage)
        } else Intent(Settings.ACTION_DISPLAY_SETTINGS)
        val pm = service.packageManager
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        val owner = pm.resolveActivity(intent, flags)?.activityInfo?.packageName ?: return R.string.guide_unavailable
        if (!canAct() || !service.launch(intent.setPackage(owner).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)) || !service.waitForForeground(owner, 3500)) {
            return R.string.guide_unavailable
        }
        val overlay = GuideOverlay(service)
        val deadline = SystemClock.elapsedRealtime() + 120_000
        var initial: Any? = null
        var lastScreen = SystemClock.elapsedRealtime()
        var seenSettings = false
        try {
            while (canAct() && JarvisAccessibilityService.instance === service && SystemClock.elapsedRealtime() < deadline) {
                val foreground = service.rootInActiveWindow?.packageName?.toString()
                if (seenSettings && foreground != null && foreground != owner) break
                val screen = if (foreground == owner) ScreenReader.capture(service) else null
                if (screen?.foregroundPackage != owner) {
                    // Settings briefly loses its active window while opening a subpage or applying a theme.
                    overlay.hide()
                    if (SystemClock.elapsedRealtime() - lastScreen > 3000) break
                    Thread.sleep(150)
                    continue
                }
                seenSettings = true
                lastScreen = SystemClock.elapsedRealtime()
                val nodes = screen.elements.values.filter { it.isEnabled }
                val step = when (topic) {
                    GuideTopic.DARK_THEME -> {
                        val node = nodes.firstOrNull { it.isCheckable && it.named(DARK) } ?: nodes.firstOrNull { it.named(DARK) }
                        Step(if (node == null) R.string.guide_dark_find else R.string.guide_dark, node,
                            service.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    }
                    GuideTopic.FONT_SIZE -> {
                        val slider = nodes.firstOrNull { it.rangeInfo != null && it.named(FONT) }
                        val row = nodes.firstOrNull { it.named(FONT_PAGE) }
                        when {
                            slider != null -> Step(R.string.guide_font_slider, slider, slider.rangeInfo.current)
                            row != null -> Step(R.string.guide_font_page, row)
                            else -> Step(R.string.guide_font_find)
                        }
                    }
                    GuideTopic.NOTIFICATIONS -> notificationStep(nodes)
                }
                if (step.value != null) {
                    if (initial == null) initial = step.value else if (initial != step.value) return R.string.guide_changed
                }
                overlay.show(step.node?.let { Rect().also(it::getBoundsInScreen) }, step.instruction)
                Thread.sleep(350)
            }
            return R.string.guide_ended
        } finally {
            overlay.close()
        }
    }

    private fun notificationStep(nodes: List<AccessibilityNodeInfo>): Step {
        val label = nodes.firstOrNull {
            val text = it.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
            it.viewIdResourceName?.endsWith(":id/switch_text") == true ||
                (text.startsWith("all ") && text.endsWith(" notifications")) || text == "allow notifications"
        }
        // Match the master switch in the same row. Individual notification channels can also have switches.
        val row = label?.parent?.let { Rect().also(it::getBoundsInScreen) }
        val toggle = nodes.singleOrNull {
            it.isCheckable && row != null && row.contains(Rect().also(it::getBoundsInScreen))
        }
        return if (toggle == null) Step(R.string.guide_notifications_find)
        else Step(R.string.guide_notifications, toggle, toggle.isChecked)
    }

    private fun AccessibilityNodeInfo.named(labels: Set<String>) =
        listOf(text, contentDescription).any { it?.toString()?.trim()?.lowercase(Locale.ROOT) in labels }

    companion object {
        private val DARK = setOf("dark theme", "dark mode", "गहरे रंग वाली थीम", "डार्क थीम", "डार्क मोड")
        private val FONT = setOf("font size", "text size", "फ़ॉन्ट का साइज़", "फ़ॉन्ट का आकार", "फ़ॉन्ट साइज़")
        private val FONT_PAGE = FONT + setOf("display size and text", "font size and style", "डिसप्ले का साइज़ और टेक्स्ट")
    }
}
