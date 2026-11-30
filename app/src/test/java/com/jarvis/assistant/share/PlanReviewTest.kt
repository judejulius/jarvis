package com.jarvis.assistant.share

import android.app.Application
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Button
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.R
import com.jarvis.assistant.ui.PlanDialog
import com.jarvis.assistant.ui.ShareTextActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanReviewTest {
    private fun share(passage: String) = Intent(ApplicationProvider.getApplicationContext<Application>(), ShareTextActivity::class.java)
        .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, passage)

    private fun dialog(activity: ShareTextActivity): android.app.Dialog {
        activity.supportFragmentManager.executePendingTransactions()
        return (activity.supportFragmentManager.findFragmentByTag("plan") as PlanDialog).requireDialog()
    }

    @Test fun editsSurviveRotationAndOnlyExplicitActionsHandOffDrafts() {
        ActivityScenario.launch<ShareTextActivity>(share("Dinner tomorrow at 7 pm at Cafe, bring the charger.")).use { scene ->
            scene.onActivity { a ->
                a.findViewById<Button>(R.id.createEvent).performClick()
                dialog(a).findViewById<EditText>(R.id.eventTitle).setText("Dinner with Priya")
                assertNull(shadowOf(a).nextStartedActivity)
            }
            scene.recreate()
            scene.onActivity { a ->
                val review = dialog(a)
                assertEquals("Dinner with Priya", review.findViewById<EditText>(R.id.eventTitle).text.toString())
                review.findViewById<Button>(R.id.openEvent).performClick()
                val event = shadowOf(a).nextStartedActivity
                assertEquals(Intent.ACTION_INSERT, event.action)
                assertEquals(CalendarContract.Events.CONTENT_URI, event.data)
                assertEquals("Dinner with Priya", event.getStringExtra(CalendarContract.Events.TITLE))
                assertEquals("Cafe", event.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
                assertEquals("Bring the charger", event.getStringExtra(CalendarContract.Events.DESCRIPTION))
                review.findViewById<Button>(R.id.openReminder).performClick()
                val reminder = shadowOf(a).nextStartedActivity
                assertEquals("Bring the charger", reminder.getStringExtra(CalendarContract.Events.TITLE))
                assertEquals(30 * 60_000L, event.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0) -
                    reminder.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0))
            }
        }
    }

    @Test fun unresolvedDateAndTimeRequireUserInput() {
        ActivityScenario.launch<ShareTextActivity>(share("Dinner Friday at 7")).use { scene ->
            scene.onActivity { a ->
                a.findViewById<Button>(R.id.createEvent).performClick()
                val review = dialog(a)
                assertFalse(review.findViewById<Button>(R.id.openEvent).isEnabled)
                assertTrue(review.findViewById<Button>(R.id.date).text.contains("Confirm date"))
                assertTrue(review.findViewById<Button>(R.id.time).text.contains("at 7"))
                assertNull(shadowOf(a).nextStartedActivity)
            }
        }
    }
}
