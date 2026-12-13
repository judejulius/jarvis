package com.jarvis.assistant.router

/**
 * Tells a request with several actions ("open YouTube, search for a CCNA course and open the first video") from a
 * single command. Such requests go to phone control as a whole, so every step is done in order, instead of the fast
 * path running only the first one.
 */
object MultiStep {
    /** A comma between words; not one inside a number such as 1,000. */
    private val COMMA = Regex(""",(?!\d)""")
    private val CONNECTORS = Regex("""\s+(?:(?:and then|and also|after that|uske baad|وبعدين|و بعدين|بعد كده|بعدين|and|then|also|aur|phir|fir|ثم)\s+)+""")
    private val AR_ATTACHED_AND = Regex("""\s+و(?=(?:افتح|شغل|ابحث|دور|ابعت|ارسل|اتصل|كلم|اعمل|اكتب|دوس|اضغط|انزل|اطلع|اقفل|وطي|علي)(?=\s|$))""")

    /** Verbs that start an English or Arabic step. */
    private val VERBS = setOf(
        "open", "launch", "start", "close", "exit", "search", "find", "look", "google", "play", "watch", "pause", "stop",
        "skip", "tap", "click", "press", "select", "choose", "type", "enter", "send", "text", "message", "call", "dial",
        "set", "turn", "switch", "enable", "disable", "increase", "decrease", "raise", "lower", "reduce", "mute",
        "unmute", "go", "scroll", "swipe", "take", "show", "read", "check", "subscribe", "like", "share", "download",
        "install", "add", "remove", "delete", "copy", "paste", "reply", "navigate", "put", "make", "create", "write",
        "record", "lock", "unlock", "save", "book", "order", "move", "change", "pick",
        "افتح", "شغل", "اقفل", "ابحث", "دور", "ابعت", "ارسل", "اتصل", "كلم", "رن", "اعمل", "اكتب", "دوس", "اضغط",
        "اختار", "انزل", "اطلع", "اسكرول", "وطي", "علي", "اكتم", "صور", "وريني", "قولي", "احذف", "امسح", "ظبط", "حط",
    )

    /** Verbs that end a Hinglish step ("youtube kholo", "ccna course search karo"). */
    private val HI_VERBS = setOf(
        "kholo", "karo", "chalao", "bajao", "lagao", "dhundo", "dhoondo", "khojo", "bhejo", "dabao", "badhao", "ghatao",
        "band", "dikhao", "likho", "suno", "rakho", "hatao",
    )
    private val HI_ENDINGS = listOf("kar do", "khol do", "chala do", "laga do", "bhej do", "dikha do", "badha do", "kam karo")

    /** The steps in what the user said, or a single step when it is one command. A comma separates steps like "and". */
    fun steps(raw: String): List<String> {
        val withConnectors = Lexicon.clean(raw.replace(COMMA, " and ").replace('،', ',').replace(COMMA, " and "))
            .replace(AR_ATTACHED_AND, " and ")
            .removePrefix("and ")
        val parts = withConnectors.split(CONNECTORS).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return listOf(withConnectors)
        // "turn on wifi and bluetooth", "search for tom and jerry": a part with no verb belongs to the one before.
        val steps = mutableListOf<String>()
        for (part in parts) {
            if (steps.isEmpty() || isAction(part)) steps += part else steps[steps.lastIndex] = steps.last() + " and " + part
        }
        return steps
    }

    fun count(raw: String): Int = steps(raw).size

    private fun isAction(part: String): Boolean {
        val words = part.split(' ')
        return words.first() in VERBS || words.last() in HI_VERBS || HI_ENDINGS.any { part.endsWith(it) }
    }
}
