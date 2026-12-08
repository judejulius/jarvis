package com.jarvis.assistant.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.Settings
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.service.JarvisService.Companion.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class FloatingBubbleTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val own = app.packageName

    @Test
    fun showsOutsideJarvisAndStepsAsideWhilePhoneControlWorks() {
        assertTrue(FloatingBubble.shouldShow(true, false, "com.android.launcher", own, Phase.IDLE))
        assertTrue("unknown app in front", FloatingBubble.shouldShow(true, false, null, own, Phase.IDLE))
        assertTrue("Jarvis off: tap turns it on", FloatingBubble.shouldShow(true, false, "com.android.launcher", own, Phase.OFF))
        assertTrue("listening: tap cancels", FloatingBubble.shouldShow(true, false, "com.android.launcher", own, Phase.LISTENING))
        assertFalse("inside the Jarvis app", FloatingBubble.shouldShow(true, false, own, own, Phase.IDLE))
        assertFalse("on the lock screen", FloatingBubble.shouldShow(true, true, "com.android.launcher", own, Phase.IDLE))
        assertFalse("during phone control", FloatingBubble.shouldShow(true, false, "com.google.android.youtube", own, Phase.WORKING))
        assertFalse("switched off", FloatingBubble.shouldShow(false, false, "com.android.launcher", own, Phase.IDLE))
    }

    @Test
    fun aDroppedBubbleSettlesAgainstTheNearerSide() {
        assertEquals(0 to 500, FloatingBubble.settledPosition(300, 500, 100, 1080, 2400))
        assertEquals(980 to 500, FloatingBubble.settledPosition(600, 500, 100, 1080, 2400))
        assertEquals("kept on screen", 980 to 2300, FloatingBubble.settledPosition(1200, 2600, 100, 1080, 2400))
        assertEquals(0 to 0, FloatingBubble.settledPosition(-50, -80, 100, 1080, 2400))
    }

    @Test
    fun theSettingTurnsTheBubbleOnAndOffAtOnce() {
        val settings = Settings(app)
        assertTrue("on by default", settings.showBubble)
        val service = Robolectric.setupService(JarvisAccessibilityService::class.java)
        try {
            val bubble = service.bubble
            bubble.foreground = "com.android.launcher"
            bubble.refresh()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("shown over the home screen", bubble.isShowing)

            settings.showBubble = false
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("hidden when switched off", bubble.isShowing)

            settings.showBubble = true
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("back when switched on", bubble.isShowing)

            bubble.foreground = own
            bubble.refresh()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("hidden inside Jarvis", bubble.isShowing)
        } finally {
            service.onDestroy()
        }
    }
}
