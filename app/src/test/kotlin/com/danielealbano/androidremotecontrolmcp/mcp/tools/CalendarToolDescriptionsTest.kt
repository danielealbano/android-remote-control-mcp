package com.danielealbano.androidremotecontrolmcp.mcp.tools

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CalendarToolDescriptions")
class CalendarToolDescriptionsTest {
    @Test
    fun `required sentences`() {
        val writes =
            listOf(
                CalendarToolDescriptions.createCalendar(),
                CalendarToolDescriptions.updateCalendar(),
                CalendarToolDescriptions.deleteCalendar(),
                CalendarToolDescriptions.create(PREFIX),
                CalendarToolDescriptions.update(PREFIX),
                CalendarToolDescriptions.delete(PREFIX),
                CalendarToolDescriptions.respond(PREFIX),
            )
        writes.forEach { assertTrue(it.contains(CONTACT_CLEAR_TEXT_SENTENCE), it) }

        // R5: the deletes need confirm; R6: the keyed tools carry the key sentence, the others do not
        val deletes = listOf(CalendarToolDescriptions.deleteCalendar(), CalendarToolDescriptions.delete(PREFIX))
        deletes.forEach { assertTrue(it.contains(CONTACT_CONFIRM_SENTENCE), it) }
        val keyed =
            listOf(
                CalendarToolDescriptions.createCalendar(),
                CalendarToolDescriptions.create(PREFIX),
                CalendarToolDescriptions.update(PREFIX),
                CalendarToolDescriptions.respond(PREFIX),
            )
        keyed.forEach { assertTrue(it.contains(CONTACT_KEY_SENTENCE), it) }
        (writes - keyed.toSet()).forEach { assertFalse(it.contains(CONTACT_KEY_SENTENCE), it) }

        // R10: the scope rule and where occurrence_id comes from; the ids of update_calendar_event
        listOf(CalendarToolDescriptions.update(PREFIX), CalendarToolDescriptions.delete(PREFIX)).forEach {
            assertTrue(it.contains("For a repeating event 'scope' is required"), it)
            assertTrue(it.contains("occurrence_id comes from ${PREFIX}search_calendar_events"), it)
        }
        assertTrue(CalendarToolDescriptions.respond(PREFIX).contains("${PREFIX}search_calendar_events"))
        assertTrue(
            CalendarToolDescriptions
                .update(PREFIX)
                .contains("attendee_id and reminder_id come from ${PREFIX}get_calendar_event"),
        )

        // R3: which calendars are writable, and only local ones can be renamed, recolored or deleted
        val list = CalendarToolDescriptions.listCalendars()
        assertTrue(list.contains("writable"))
        assertTrue(list.contains("Only local calendars can be renamed, recolored or deleted"))
    }
}
