package com.jarvis.assistant.router

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRoutingTest {

    @Test
    fun plainQuestionsAndSmallTalkGoToChat() {
        for (t in listOf("What is the capital of France?", "Who wrote Hamlet", "Explain how a VPN works", "Tell me a joke",
            "How are you", "Thank you", "Kya haal hai", "ايه عاصمة فرنسا", "احكيلي نكتة", "ازيك يا جارفيس")) assertTrue(t, TaskRouting.isConversation(t))
    }

    @Test
    fun anythingToDoOnThePhoneGoesToPhoneControl() {
        // These went to a chat model that cannot touch the phone, because they don't start with a listed verb.
        for (t in listOf("Find a CCNA course on YouTube", "Message mum that I'm late", "Check my notifications",
            "Search for a CCNA 1 course and open the first video", "Subscribe to this channel", "Watch the latest MKBHD video",
            "What's on my screen", "Who messaged me", "Can you open WhatsApp", "What's the weather today",
            "Reply to the last email", "Like this video", "ابعت لماما إني جاي", "بعت رسالة لأحمد على واتساب",
            "ممكن تفتح الواتساب", "إيه أخبار الجو النهارده")) assertFalse(t, TaskRouting.isConversation(t))
    }
}
