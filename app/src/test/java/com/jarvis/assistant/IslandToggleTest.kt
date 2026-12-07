package com.jarvis.assistant

import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.service.JarvisService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class IslandToggleTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun buttons(): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.last()
        return n.actions.map { it.title.toString() }
    }

    @Test
    fun theIslandIsOnByDefaultAndCanBeSwitchedFromTheNotification() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val settings = Settings(app)
        assertTrue("on by default", settings.showIsland)
        val controller = Robolectric.buildService(JarvisService::class.java).create()
        try {
            controller.get().onStartCommand(Intent(JarvisService.ACTION_WAKE_SETTINGS), 0, 1)
            assertTrue(buttons().toString(), "Hide island" in buttons())
            assertEquals("three buttons at most", 3, buttons().size)

            controller.get().onStartCommand(Intent(JarvisService.ACTION_TOGGLE_ISLAND), 0, 2)
            assertFalse(settings.showIsland)
            assertTrue(buttons().toString(), "Show island" in buttons())

            controller.get().onStartCommand(Intent(JarvisService.ACTION_TOGGLE_ISLAND), 0, 3)
            assertTrue(settings.showIsland)
            assertTrue(buttons().toString(), "Hide island" in buttons())
        } finally {
            controller.destroy()
        }
    }
}
