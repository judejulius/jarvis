package com.jarvis.assistant.router

enum class GuideTopic {
    DARK_THEME, FONT_SIZE, NOTIFICATIONS;

    companion object {
        private val prefix = Regex("""^(show me how|walk me through|how do i|how can i)(?: |$)""")
        private val appAfter = Regex("""\bnotifications? (?:for|from|in|on) (.+)$""")
        private val size = Regex("""\b(?:text|font) (?:size|bigger|larger|smaller)|\b(?:bigger|larger|smaller) (?:text|font)""")

        fun parse(text: String): FastCommand.Guide? {
            val start = prefix.find(text) ?: return null
            val topic = when {
                "dark mode" in text || "dark theme" in text -> DARK_THEME
                size.containsMatchIn(text) -> FONT_SIZE
                "notification" in text -> NOTIFICATIONS
                start.groupValues[1] in listOf("show me how", "walk me through") -> null
                else -> return null
            }
            val app = if ("this app" in text) "this app" else appAfter.find(text)?.groupValues?.get(1)?.removePrefix("the ")?.removeSuffix(" app")
            return FastCommand.Guide(topic, app)
        }
    }
}
