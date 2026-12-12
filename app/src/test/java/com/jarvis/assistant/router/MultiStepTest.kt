package com.jarvis.assistant.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultiStepTest {
    private fun p(text: String) = FastCommandRouter.parse(text)

    @Test
    fun severalActionsAreSeveralSteps() {
        assertEquals(
            listOf("open youtube", "search for a ccna 1 course", "open the first video", "increase the volume"),
            MultiStep.steps("Open YouTube, search for a CCNA 1 course, and open the first video and then increase the volume"),
        )
        assertEquals(2, MultiStep.count("youtube kholo aur ccna course search karo"))
    }

    @Test
    fun wordsJoinedByAndInOneCommandStayOneStep() {
        assertEquals(1, MultiStep.count("turn on wifi and bluetooth"))
        assertEquals(1, MultiStep.count("search for tom and jerry"))
        assertEquals(1, MultiStep.count("call mom and dad"))
        assertEquals(1, MultiStep.count("Hey Marcos, open YouTube"))
        assertEquals(1, MultiStep.count("set a timer for 1,000 seconds"))
    }

    @Test
    fun multiStepRequestsGoToPhoneControlWhole() {
        // Before, "open youtube" ran on its own and the rest became a new, unrelated task.
        assertNull(p("open youtube, search for a ccna 1 course and open the first video"))
        assertNull(p("search for a ccna 1 course and open the first video"))
        assertNull(p("volume up and go back"))
        assertNull(p("youtube kholo aur ccna course search karo"))
    }

    @Test
    fun openYouTubeAndPlayIsStillDoneDirectly() {
        assertEquals(FastCommand.PlayYouTube("despacito"), p("open youtube and play despacito"))
        assertNull(p("open youtube and play despacito and increase the volume"))
    }

    @Test
    fun somethingOnScreenIsNotAnApp() {
        assertNull(p("open the first video"))
        assertNull(p("open that link"))
        assertEquals(FastCommand.OpenApp("youtube"), p("open youtube"))
    }

    @Test
    fun singleCommandsAreUnchanged() {
        assertEquals(FastCommand.WebSearch("pizza near me", "google"), p("search for pizza near me"))
        assertEquals(FastCommand.Volume(VolumeChange.UP), p("volume up"))
    }
}
