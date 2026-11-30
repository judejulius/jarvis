package com.jarvis.assistant.share

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** An in-memory draft. Relative weekdays and missing years are suggestions until the user picks a date. */
internal data class MessagePlan(
    var title: String,
    var location: String,
    var packing: String,
    var date: LocalDate?,
    var dateConfirmed: Boolean,
    var time: LocalTime?,
    val timeHint: String,
) {
    companion object {
        private val dayNames = DayOfWeek.entries.joinToString("|") { it.name.lowercase(Locale.ROOT) }
        private val months = Month.entries.joinToString("|") { it.name.lowercase(Locale.ROOT) }
        private val datePattern = Regex(
            """\b(?:\d{4}-\d{2}-\d{2}|(?:next |this )?(?:$dayNames)|today|tomorrow|(?:$months)\s+\d{1,2}(?:st|nd|rd|th)?(?:,?\s+\d{4})?)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val clock = Regex(
            """\b(?:(?:at\s+)?(?:noon|midnight)|(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*([ap])\.?m\.?|(?:at\s+)(\d{1,2})(?::(\d{2}))?|(?:([01]?\d|2[0-3]):([0-5]\d)))\b""",
            RegexOption.IGNORE_CASE,
        )
        private val timezone = Regex("""\b(?:UTC|GMT|[ECMP][DS]T|IST|BST|SAST|CET|CEST|AEST|PST|Z)\b|\d{1,2}:\d{2}[+-]\d{2}""", RegexOption.IGNORE_CASE)
        private val packingClause = Regex("""\b(?:remember to bring|don't forget to bring|bring|pack)\s+(.+?)(?=[.!?\n]|$)""", RegexOption.IGNORE_CASE)
        private val placeClause = Regex("""(?:\bat\s+|(?<!\S)@\s*)([^,;.!?\n]+)""", RegexOption.IGNORE_CASE)
        private val namedDate = Regex("""(\w+)\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?""")

        fun extract(message: String, today: LocalDate): MessagePlan {
            val items = packingClause.findAll(message).toList()
            val body = packingClause.replace(message, " ").trim(' ', ',', '.', ';', '?', '!')
            val dates = datePattern.findAll(body).toList()
            val times = clock.findAll(body).toList()
            val (date, confirmed) = dates.singleOrNull()?.let { parseDate(it.value.lowercase(Locale.ROOT), today) }
                ?: (null to false)
            val single = times.singleOrNull()
            val zoneInMessage = timezone.find(body)
            val time = single?.takeIf { zoneInMessage == null }?.let(::parseTime)
            val withoutSchedule = clock.replace(datePattern.replace(body, " "), " ")
                .replace(Regex("""\b(?:on|at)\s*(?=[,;.!?]|$)""", RegexOption.IGNORE_CASE), " ")
            val place = placeClause.find(withoutSchedule)
            val title = (place?.let { withoutSchedule.removeRange(it.range) } ?: withoutSchedule)
                .replace(Regex("""\s+"""), " ").trim(' ', ',', ';', '.', '?', '!', '-').removeSuffix(" on").trim()
            return MessagePlan(title.take(160), place?.groupValues?.get(1)?.trim().orEmpty(),
                items.joinToString("; ") { it.groupValues[1].trim() }, date, confirmed, time,
                if (time == null) (times.map { it.value } + listOfNotNull(zoneInMessage?.value)).joinToString(" / ").take(80) else "")
        }

        private fun parseDate(raw: String, today: LocalDate): Pair<LocalDate?, Boolean> {
            if (raw == "today") return today to true
            if (raw == "tomorrow") return today.plusDays(1) to true
            val day = DayOfWeek.entries.find { it.name.equals(raw.substringAfterLast(' '), true) }
            if (day != null) {
                val occurrence = if (raw.startsWith("next ")) TemporalAdjusters.next(day) else TemporalAdjusters.nextOrSame(day)
                return today.with(occurrence) to false
            }
            return try {
                val named = namedDate.matchEntire(raw) ?: return LocalDate.parse(raw) to true
                val (month, number, year) = named.destructured
                val date = LocalDate.of(year.toIntOrNull() ?: today.year, Month.valueOf(month.uppercase(Locale.ROOT)), number.toInt())
                (if (year.isEmpty() && date < today) date.plusYears(1) else date) to year.isNotEmpty()
            } catch (_: DateTimeException) { null to false }
        }

        private fun parseTime(match: MatchResult): LocalTime? {
            val g = match.groupValues
            if (match.value.endsWith("noon", true)) return LocalTime.NOON
            if (match.value.endsWith("midnight", true)) return LocalTime.MIDNIGHT
            val twelveHour = g[3].isNotEmpty()
            val hour = (g[1] + g[4] + g[6]).toInt()
            val minute = (g[2] + g[5] + g[7]).toIntOrNull() ?: 0
            if (minute > 59 || hour > 23) return null
            if (twelveHour) {
                if (hour !in 1..12) return null
                return LocalTime.of(hour % 12 + if (g[3].equals("p", true)) 12 else 0, minute)
            }
            // A leading zero or an hour above 12 identifies a 24-hour time. “7” needs AM/PM.
            if (hour in 1..12 && !(g[4] + g[6]).startsWith("0")) return null
            return LocalTime.of(hour, minute)
        }
    }
}
