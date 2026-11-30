package com.jarvis.assistant.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideTopicTest {
    @Test fun guideRequestsStayLocal() {
        assertEquals(FastCommand.Guide(GuideTopic.FONT_SIZE), FastCommandRouter.parse("Jarvis, show me how to make the text bigger"))
        assertEquals(FastCommand.Guide(GuideTopic.DARK_THEME), FastCommandRouter.parse("How do I turn on dark mode?"))
        assertEquals(FastCommand.Guide(GuideTopic.NOTIFICATIONS, "clock"),
            FastCommandRouter.parse("Please show me how I can turn off all the notifications for Clock"))
        assertEquals(FastCommand.Guide(null), FastCommandRouter.parse("Show me how to use split screen"))
        assertNull(FastCommandRouter.parse("How do I bake bread?"))
    }
}
