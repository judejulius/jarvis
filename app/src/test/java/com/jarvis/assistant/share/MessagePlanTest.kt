package com.jarvis.assistant.share

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MessagePlanTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private fun plan(text: String) = MessagePlan.extract(text, monday)

    @Test fun invitationSeparatesWhatWhereAndWhatToBring() {
        val event = plan("Dinner Friday at 7 at Priya’s, bring the charger.")
        assertEquals("Dinner", event.title)
        assertEquals("Priya’s", event.location)
        assertEquals("the charger", event.packing)
        assertEquals(monday.plusDays(4), event.date)
        assertFalse(event.dateConfirmed)
        assertEquals("at 7", event.timeHint)
        assertNull(event.time)
    }

    @Test fun supportsExplicitDatesRelativeDaysAndClocks() {
        val event = plan("Lunch on December 2, 2026 at 1:05 pm at The Park")
        assertEquals("Lunch", event.title)
        assertEquals("The Park", event.location)
        assertEquals(LocalDate.of(2026, 12, 2), event.date)
        assertTrue(event.dateConfirmed)
        assertEquals(LocalTime.of(13, 5), event.time)
        assertEquals(monday.plusWeeks(1), plan("Meet next Monday @Cafe").date)
        assertEquals("Cafe", plan("Meet next Monday @Cafe").location)
        assertEquals("Cafe", plan("Meet tomorrow at noon at Cafe").location)
        assertEquals(LocalTime.MIDNIGHT, plan("Meet today at 12am").time)
        assertEquals(LocalTime.NOON, plan("Meet 2026-12-10 at noon").time)
        assertEquals(monday.plusDays(1), plan("Breakfast tomorrow 08:30").date)
        assertEquals(LocalTime.of(8, 30), plan("Breakfast tomorrow 08:30").time)
        assertEquals(LocalTime.of(20, 30), plan("Dinner tomorrow 20:30").time)
        assertEquals(LocalDate.of(2027, 1, 2), plan("Party January 2").date)
    }

    @Test fun conflictsAndInvalidValuesStayOpenForReview() {
        assertNull(plan("Dinner today or tomorrow at 8 pm").date)
        assertNull(plan("Meet tomorrow at 8pm or 10pm").time)
        assertNull(plan("Dinner February 31 at 28:91").date)
        assertNull(plan("Dinner February 31 at 28:91").time)
        assertNull(plan("Call 2026-12-04 at 9 EST").time)
        assertNull(plan("Call 2026-12-04 at 9 pm EST").time)
        assertNull(plan("No schedule mentioned").date)
    }
}
