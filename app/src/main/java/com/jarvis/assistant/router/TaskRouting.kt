package com.jarvis.assistant.router

/**
 * Decides whether a request is only a question or small talk (answered by the chat model, which streams its reply) or
 * something to do on the phone. In the first versions every request went to phone control, which can also answer
 * questions; later only requests starting with a known verb did, so "find a CCNA course on YouTube", "message mum" or
 * "check my notifications" went to a chat model that cannot touch the phone. Now phone control is the default again,
 * and only a plain question that mentions nothing on the phone goes to chat.
 */
object TaskRouting {
    private val OPENERS = setOf(
        "what", "whats", "who", "whos", "why", "how", "when", "where", "which", "whose", "is", "are", "was", "were",
        "do", "does", "did", "can", "could", "should", "would", "will", "tell", "explain", "define", "describe",
        "calculate", "translate", "summarize", "summarise", "write", "hello", "hi", "thanks", "thank", "good",
        "kya", "kaun", "kyun", "kyon", "kaise", "kab", "kahan", "kitna", "kitne", "kitni", "batao", "samjhao",
        "ايه", "ليه", "ازاي", "ازيك", "ازيكم", "عامل", "عامله", "اخبارك", "فين", "امتي", "مين", "كم", "كام", "هل", "ما", "ماذا", "لماذا", "كيف", "متي", "اين",
        "احكي", "احكيلي", "اشرح", "اشرحلي", "قولي", "قول", "ترجم", "لخص", "اكتبلي", "اهلا", "سلام", "صباح", "صباحو", "مساء",
        "شكرا", "متشكر", "ممكن",
    )

    /** Words that point at something on the phone: such a request needs phone control even when phrased as a question. */
    private val PHONE_WORDS = setOf(
        "screen", "notification", "notifications", "message", "messages", "whatsapp", "telegram", "instagram", "facebook",
        "app", "apps", "settings", "setting", "youtube", "call", "calls", "contact", "contacts", "email", "emails", "mail",
        "gmail", "inbox", "photo", "photos", "picture", "pictures", "gallery", "camera", "alarm", "reminder", "calendar",
        "wifi", "bluetooth", "open", "play", "send", "text", "chat", "chats", "spotify", "maps", "chrome", "video",
        "videos", "song", "songs", "music", "download", "downloads", "install", "tap", "click", "scroll", "type",
        "phone", "volume", "brightness", "flashlight", "torch", "battery", "storage",
        // Current information is looked up on the phone (a search), not guessed by the chat model.
        "weather", "news", "score", "traffic", "price", "stock",
        // Arabic phone-control cues
        "شاشه", "الشاشه", "اشعار", "اشعارات", "الاشعارات", "رساله", "الرساله", "رسايل", "الرسايل", "رسائل",
        "ابعت", "تبعت", "ارسل", "ترسل", "بعت", "اتصل", "تتصل", "كلم", "تكلم", "رن", "مكالمه", "مكالمات",
        "افتح", "تفتح", "شغل", "تشغل", "دوس", "تدوس", "اضغط", "اسكرول", "اكتب", "تكتب", "تطبيق", "تطبيقات", "برنامج",
        "صوره", "صور", "الصور", "المعرض", "كاميرا", "منبه", "المنبه", "مؤقت", "تايمر", "تذكير", "تقويم",
        "واي فاي", "بلوتوث", "فيديو", "فيديوهات", "اغنيه", "اغاني", "موسيقي", "نزل", "ثبت",
        "صوت", "الصوت", "كشاف", "الكشاف", "بطاريه", "البطاريه", "تخزين", "الطقس", "الجو", "اخبار", "الاخبار", "اسعار", "مرور",
    )

    /** "messaged", "called", "playing": a phone word in any of its common forms. */
    private fun mentionsPhone(w: String) = w in PHONE_WORDS ||
        listOf("s", "d", "ed", "ing", "er").any { end -> w.endsWith(end) && w.dropLast(end.length) in PHONE_WORDS }

    /** True when [text] is a question or chat that needs nothing done on the phone. */
    fun isConversation(text: String): Boolean {
        val words = Lexicon.clean(text).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        if (words.any(::mentionsPhone)) return false
        return words.first() in OPENERS
    }
}
