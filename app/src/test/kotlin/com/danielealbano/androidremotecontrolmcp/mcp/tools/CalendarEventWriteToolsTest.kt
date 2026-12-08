package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.DeletedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.EventCreateRequest
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput
import com.danielealbano.androidremotecontrolmcp.data.model.RespondedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedEvent
import com.danielealbano.androidremotecontrolmcp.mcp.KEY_REUSED_MESSAGE
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

private const val START = "2026-12-08T09:00+01:00"
private const val END = "2026-12-08T10:00+01:00"
private const val DELETE_CONFIRM_MESSAGE =
    "confirm: must be true, set ONLY after the user explicitly approved this deletion"

@DisplayName("Calendar event write tools")
class CalendarEventWriteToolsTest {
    private val startMs = OffsetDateTime.parse(START).toInstant().toEpochMilli()
    private val endMs = OffsetDateTime.parse(END).toInstant().toEpochMilli()
    private val setTitle = listOf(mapOf("op" to "set_title", "title" to "Later"))

    private fun create(
        key: String,
        vararg fields: Pair<String, Any?>,
    ): JsonObject =
        calendarArgs(
            "idempotency_key" to key,
            "calendar_id" to 1,
            "title" to "Review",
            "start" to START,
            "end" to END,
            *fields,
        )

    private fun allDay(
        key: String,
        vararg fields: Pair<String, Any?>,
    ): JsonObject =
        calendarArgs(
            "idempotency_key" to key,
            "calendar_id" to 1,
            "title" to "Trip",
            "all_day" to true,
            "start_date" to "2026-12-08",
            *fields,
        )

    private fun update(
        key: String,
        operations: List<Any?> = setTitle,
        vararg fields: Pair<String, Any?>,
    ): JsonObject = calendarArgs("idempotency_key" to key, "event_id" to 7, "operations" to operations, *fields)

    private fun respond(
        key: String,
        vararg fields: Pair<String, Any?>,
    ): JsonObject = calendarArgs("idempotency_key" to key, "event_id" to 7, "response" to "declined", *fields)

    private fun delete(vararg fields: Pair<String, Any?>) = calendarArgs("event_id" to 7, "confirm" to true, *fields)

    private fun CalendarToolFixture.writesSucceed() {
        coEvery { manager.createEvent(any(), any()) } answers {
            arg<() -> Boolean>(1).invoke()
            Result.success(900)
        }
        coEvery { manager.updateEvent(any(), any(), any()) } answers {
            arg<() -> Boolean>(2).invoke()
            Result.success(UpdatedEvent(901, listOf(904), listOf(905)))
        }
        coEvery { manager.respond(any(), any(), any()) } answers {
            arg<() -> Boolean>(2).invoke()
            Result.success(RespondedEvent(901, secondArg()))
        }
    }

    @Test
    fun params() =
        runTest {
            val tools = CalendarToolFixture(this)
            tools.writesSucceed()
            assertCreateParams(tools)
            assertOperationParams(tools)
            assertTargetParams(tools)
        }

    /** R8 times, zones and dates; R9 rules; R11 attendees and reminders; the names of the codes. */
    private suspend fun assertCreateParams(tools: CalendarToolFixture) {
        val request = slot<EventCreateRequest>()
        coEvery { tools.manager.createEvent(capture(request), any()) } returns Result.success(900)
        tools.call(CalendarToolNames.CREATE, create("k0", "description" to "", "location" to "Room 2"))
        val timed = EventTimeInput.Timed(startMs, endMs, ZoneId.systemDefault().id)
        assertEquals(EventCreateRequest(1, "Review", timed, location = "Room 2"), request.captured)
        val full =
            create(
                "k1",
                "time_zone" to "America/New_York",
                "recurrence" to "rrule:freq=weekly;byday=tu",
                "availability" to "free",
                "access" to "private",
                "attendees" to
                    listOf(
                        mapOf("email" to "a@x.com", "name" to "Ann", "type" to "optional"),
                        mapOf("email" to "b@x.com"),
                    ),
                "reminders" to listOf(mapOf("minutes" to 10), mapOf("minutes" to 0, "method" to "email")),
            )
        tools.call(CalendarToolNames.CREATE, full)
        val expected =
            EventCreateRequest(
                1,
                "Review",
                EventTimeInput.Timed(startMs, endMs, "America/New_York"),
                recurrence = "rrule:freq=weekly;byday=tu",
                availability = 1,
                access = 2,
                attendees = listOf(AttendeeInput("a@x.com", "Ann", 2), AttendeeInput("b@x.com", null, 1)),
                reminders = listOf(ReminderInput(10, 1), ReminderInput(0, 2)),
            )
        assertEquals(expected, request.captured)
        tools.call(CalendarToolNames.CREATE, allDay("k2", "end_date" to "2026-12-09"))
        assertEquals(EventTimeInput.AllDay(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 9)), request.captured.time)
        tools.call(CalendarToolNames.CREATE, allDay("k3"))
        assertEquals(EventTimeInput.AllDay(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 8)), request.captured.time)
        assertCreateRefusals(tools)
    }

    /** The refusals of `create_calendar_event`'s arguments: none reaches the manager. */
    private suspend fun assertCreateRefusals(tools: CalendarToolFixture) {
        val untitled = calendarArgs("idempotency_key" to "r0", "calendar_id" to 1, "start" to START, "end" to END)
        listOf(
            untitled to "title: required",
            create("r1", "title" to " ") to "title: must not be blank",
            create("r2", "calendar_id" to 0) to "calendar_id: expected an integer greater than 0",
            create("r3", "start" to "2026-12-08T09:00") to "start: expected an ISO-8601 date-time with offset",
            create("r4", "end" to START) to "end: must be after start",
            create("r5", "time_zone" to "+01:00") to "time_zone: unknown time zone",
            create("r6", "time_zone" to "Mars/Base") to "time_zone: unknown time zone",
            create("r7", "start_date" to "2026-12-08") to "start_date: only with all_day",
            allDay("r8", "start_date" to "2026-12-8") to "start_date: expected YYYY-MM-DD",
            allDay("r9", "start_date" to "2026-02-30") to "start_date: expected YYYY-MM-DD",
            allDay("r10", "end_date" to "2026-12-07") to "end_date: must not be before start_date",
            allDay("r11", "start" to START) to "start: not with all_day",
            create("r12", "recurrence" to "FREQ=SOMETIMES") to
                "recurrence: not a valid RRULE (FREQ must be one of SECONDLY, MINUTELY, HOURLY, DAILY, WEEKLY, " +
                "MONTHLY, YEARLY)",
            create("r13", "availability" to "away") to "availability: expected one of busy|free|tentative",
            create("r14", "access" to "secret") to "access: expected one of default|confidential|private|public",
            create("r15", "attendees" to listOf("a@x.com")) to "attendees[0]: expected an object",
            create("r16", "attendees" to listOf(mapOf("name" to "Ann"))) to "attendees[0].email: required",
            create("r17", "attendees" to listOf(mapOf("email" to " "))) to "attendees[0].email: must not be blank",
            create("r18", "attendees" to listOf(mapOf("email" to "a@x.com", "type" to "vip"))) to
                "attendees[0].type: expected one of required|optional|resource",
            create("r19", "reminders" to listOf(mapOf("method" to "alert"))) to "reminders[0].minutes: required",
            create("r20", "reminders" to listOf(mapOf("minutes" to -1))) to "reminders[0].minutes: must be 0 or more",
            create("r21", "reminders" to listOf(mapOf("minutes" to 5, "method" to "pigeon"))) to
                "reminders[0].method: expected one of alert|email|sms|alarm",
        ).forEach { (arguments, message) -> assertEquals(message, tools.invalid(CalendarToolNames.CREATE, arguments)) }
        coVerify(exactly = 4) { tools.manager.createEvent(any(), any()) }
    }

    /** Every operation, `set_recurrence`'s null, and the refusals of the operations. */
    private suspend fun assertOperationParams(tools: CalendarToolFixture) {
        val operations = slot<List<EventOperation>>()
        coEvery { tools.manager.updateEvent(any(), capture(operations), any()) } returns
            Result.success(UpdatedEvent(7, emptyList(), emptyList()))
        val every =
            listOf(
                mapOf("op" to "set_title", "title" to "Later"),
                mapOf("op" to "set_description", "text" to ""),
                mapOf("op" to "set_location", "text" to "Room 3"),
                mapOf("op" to "set_time", "all_day" to true, "start_date" to "2026-12-09"),
                mapOf("op" to "set_recurrence", "recurrence" to null),
                mapOf("op" to "set_availability", "availability" to "busy"),
                mapOf("op" to "set_access", "access" to "public"),
                mapOf("op" to "add_attendee", "email" to "a@x.com"),
                mapOf("op" to "remove_attendee", "attendee_id" to 31),
                mapOf("op" to "add_reminder", "minutes" to 15, "method" to "alarm"),
                mapOf("op" to "remove_reminder", "reminder_id" to 41),
            )
        tools.call(CalendarToolNames.UPDATE, update("u0", every))
        val day = LocalDate.of(2026, 12, 9)
        val expected =
            listOf(
                EventOperation.SetTitle("Later"),
                EventOperation.SetDescription(""),
                EventOperation.SetLocation("Room 3"),
                EventOperation.SetTime(EventTimeInput.AllDay(day, day)),
                EventOperation.SetRecurrence(null),
                EventOperation.SetAvailability(0),
                EventOperation.SetAccess(3),
                EventOperation.AddAttendee(AttendeeInput("a@x.com", null, 1)),
                EventOperation.RemoveAttendee(31),
                EventOperation.AddReminder(ReminderInput(15, 4)),
                EventOperation.RemoveReminder(41),
            )
        assertEquals(expected, operations.captured)
        val daily = listOf(mapOf("op" to "set_recurrence", "recurrence" to "FREQ=DAILY"))
        tools.call(CalendarToolNames.UPDATE, update("u1", daily))
        assertEquals(listOf(EventOperation.SetRecurrence("FREQ=DAILY")), operations.captured)

        val noOperations = calendarArgs("idempotency_key" to "v0", "event_id" to 7)
        listOf(
            noOperations to "operations: at least one operation is required",
            update("v1", emptyList()) to "operations: at least one operation is required",
            update("v2", listOf("set_title")) to "operations[0]: expected an object",
            update("v3", listOf(mapOf("op" to "rename"))) to "operations[0].op: unknown operation",
            update("v4", listOf(mapOf("title" to "x"))) to "operations[0].op: required",
            update("v5", listOf(mapOf("op" to "set_title", "title" to ""))) to "operations[0].title: must not be blank",
            update("v6", listOf(mapOf("op" to "set_recurrence"))) to "operations[0].recurrence: required",
            update("v7", listOf(mapOf("op" to "set_recurrence", "recurrence" to "FREQ=DAILY;COUNT=0"))) to
                "operations[0].recurrence: not a valid RRULE (COUNT must be an integer of 1 or more)",
            update("v8", listOf(mapOf("op" to "set_time", "start" to START))) to "operations[0].end: required",
            update("v9", listOf(mapOf("op" to "remove_attendee", "attendee_id" to 0))) to
                "operations[0].attendee_id: expected an integer greater than 0",
            update("v10", listOf(mapOf("op" to "remove_reminder"))) to "operations[0].reminder_id: required",
            update("v11", listOf(mapOf("op" to "set_availability"))) to "operations[0].availability: required",
        ).forEach { (arguments, message) -> assertEquals(message, tools.invalid(CalendarToolNames.UPDATE, arguments)) }
        coVerify(exactly = 2) { tools.manager.updateEvent(any(), any(), any()) }
    }

    /** R10 `event_id`, `scope` and `occurrence_id`; R12 `response`. */
    private suspend fun assertTargetParams(tools: CalendarToolFixture) {
        val target = slot<EventTarget>()
        coEvery { tools.manager.deleteEvent(capture(target)) } returns Result.success(DeletedEvent(7, null))
        tools.call(CalendarToolNames.DELETE, delete("scope" to "this", "occurrence_id" to 123))
        assertEquals(EventTarget(7, EventScope.THIS, 123), target.captured)
        tools.call(CalendarToolNames.DELETE, delete("scope" to "this_and_following", "occurrence_id" to 9))
        assertEquals(EventTarget(7, EventScope.THIS_AND_FOLLOWING, 9), target.captured)
        tools.call(CalendarToolNames.DELETE, delete())
        assertEquals(EventTarget(7), target.captured)
        // An occurrence_id is an epoch-ms start: 1970 itself and the years before reach the manager
        listOf(0L, -86_400_000L).forEach { occurrence ->
            tools.call(CalendarToolNames.DELETE, delete("scope" to "this", "occurrence_id" to occurrence))
            assertEquals(EventTarget(7, EventScope.THIS, occurrence), target.captured)
        }
        listOf(
            delete("scope" to "some") to "scope: expected one of this|this_and_following|all",
            delete("occurrence_id" to "123") to "occurrence_id: expected an integer",
            delete("occurrence_id" to 1.5) to "occurrence_id: expected an integer",
            delete("occurrence_id" to null) to "occurrence_id: must not be null",
            delete("event_id" to 0) to "event_id: expected an integer greater than 0",
        ).forEach { (arguments, message) ->
            assertEquals(message, tools.invalid(CalendarToolNames.DELETE, arguments))
        }

        // An answer names only the scopes it takes
        assertEquals(
            "scope: expected one of this|all",
            tools.invalid(CalendarToolNames.RESPOND, respond("w1", "scope" to "this_and_following")),
        )
        tools.call(CalendarToolNames.RESPOND, respond("w0", "scope" to "all"))
        coVerify { tools.manager.respond(EventTarget(7, EventScope.ALL), 2, any()) }
        val noResponse = calendarArgs("idempotency_key" to "w1", "event_id" to 7)
        assertEquals("response: required", tools.invalid(CalendarToolNames.RESPOND, noResponse))
        assertEquals(
            "response: expected one of accepted|declined|tentative",
            tools.invalid(CalendarToolNames.RESPOND, respond("w2", "response" to "maybe")),
        )
    }

    @Test
    fun `confirm must be the boolean true`() =
        runTest {
            val tools = CalendarToolFixture(this)
            listOf(
                delete("confirm" to false) to DELETE_CONFIRM_MESSAGE,
                calendarArgs("event_id" to 7) to DELETE_CONFIRM_MESSAGE,
                delete("confirm" to "true") to "confirm: expected a boolean",
                delete("confirm" to null) to "confirm: must not be null",
            ).forEach { (arguments, message) ->
                assertEquals(message, tools.invalid(CalendarToolNames.DELETE, arguments))
            }
            coVerify(exactly = 0) { tools.manager.deleteEvent(any()) }
        }

    @Test
    fun `keyed tools`() =
        runTest {
            val tools = CalendarToolFixture(this)
            tools.writesSucceed()
            val keyless =
                mapOf(
                    CalendarToolNames.CREATE to create("x"),
                    CalendarToolNames.UPDATE to update("x"),
                    CalendarToolNames.RESPOND to respond("x"),
                )
            keyless.forEach { (name, arguments) ->
                val withoutKey = JsonObject(arguments - "idempotency_key")
                assertEquals("idempotency_key: required", tools.invalid(name, withoutKey))
                val oversized = JsonObject(arguments + calendarArgs("idempotency_key" to "k".repeat(201)))
                assertEquals("idempotency_key: must be 1 to 200 characters", tools.invalid(name, oversized))
            }

            listOf(
                Triple(CalendarToolNames.CREATE, create("k1"), create("k1", "title" to "Other")),
                Triple(
                    CalendarToolNames.UPDATE,
                    update("k1"),
                    update("k1", listOf(mapOf("op" to "set_title", "title" to "X"))),
                ),
                Triple(CalendarToolNames.RESPOND, respond("k1"), respond("k1", "response" to "accepted")),
            ).forEach { (name, arguments, other) ->
                val first = tools.call(name, arguments)
                // The recorded result answers the retry without a second call; other arguments are refused
                assertEquals(firstLineOf(first), firstLineOf(tools.call(name, arguments)))
                assertEquals(KEY_REUSED_MESSAGE, tools.invalid(name, other))
            }
            coVerify(exactly = 1) { tools.manager.createEvent(any(), any()) }
            coVerify(exactly = 1) { tools.manager.updateEvent(any(), any(), any()) }
            coVerify(exactly = 1) { tools.manager.respond(any(), any(), any()) }
        }

    @Test
    fun results() =
        runTest {
            val tools = CalendarToolFixture(this)
            tools.writesSucceed()
            // Server-made: no untrusted-content warning, the JSON is the whole text
            assertEquals("""{"event_id":900}""", firstLineOf(tools.call(CalendarToolNames.CREATE, create("k1"))))
            assertEquals(
                """{"event_id":901,"added_attendee_ids":[904],"added_reminder_ids":[905]}""",
                firstLineOf(tools.call(CalendarToolNames.UPDATE, update("k1"))),
            )
            assertEquals(
                """{"event_id":901,"response":"declined"}""",
                firstLineOf(tools.call(CalendarToolNames.RESPOND, respond("k1"))),
            )
            coEvery { tools.manager.deleteEvent(any()) } returns Result.success(DeletedEvent(7, 123))
            val one = tools.call(CalendarToolNames.DELETE, delete("scope" to "this", "occurrence_id" to 123))
            assertEquals("""{"deleted_event_id":7,"occurrence_id":123}""", firstLineOf(one))
            coEvery { tools.manager.deleteEvent(any()) } returns Result.success(DeletedEvent(5, null))
            assertEquals("""{"deleted_event_id":5}""", firstLineOf(tools.call(CalendarToolNames.DELETE, delete())))
        }

    @Test
    fun `errors map to the R15 messages`() =
        runTest {
            val tools = CalendarToolFixture(this)
            listOf(
                CalendarError.PermissionDenied(SecurityException("x")) to "Calendar permission is not granted",
                CalendarError.TooLarge(null) to
                    "Too many or too large changes in one call: split them into several calls or shorten the " +
                    "longest values",
                CalendarError.Failed(CalendarError.Failed.Reason.CHANGED, null) to
                    "The event changed during this call: read it again with ${PREFIX}get_calendar_event",
                CalendarError.Failed(CalendarError.Failed.Reason.REFUSED, null) to
                    "The calendar provider refused the change",
                CalendarError.NotFound(CalendarError.IdKind.EVENT) to "event_id not found",
                CalendarError.NotFound(CalendarError.IdKind.ATTENDEE) to "attendee_id not found",
                CalendarError.NotFound(CalendarError.IdKind.REMINDER) to "reminder_id not found",
                CalendarError.ReadOnly(CalendarError.ReadOnlyKind.CALENDAR) to "The calendar is read-only",
                CalendarError.NotSynced() to
                    "The event is not synced yet: try again once it is, usually within a minute",
                CalendarError.NotAttendee() to "You are not an attendee of this event",
                CalendarError.NotAnOccurrence() to
                    "occurrence_id: not an occurrence of this event, use the event_id " +
                    "${PREFIX}search_calendar_events returns for it",
                CalendarError.Invalid("operations[0]", "repeats an earlier operation") to
                    "operations[0]: repeats an earlier operation",
            ).forEachIndexed { index, (calendarError, message) ->
                coEvery { tools.manager.updateEvent(any(), any(), any()) } returns Result.failure(calendarError)
                val error = tools.failure(CalendarToolNames.UPDATE, update("e$index"))
                assertEquals(message, assertInstanceOf(McpToolException::class.java, error).message)
                assertNull(error?.cause)
            }

            val unknown = CalendarError.Failed(CalendarError.Failed.Reason.UNKNOWN, IllegalStateException("x"))
            coEvery { tools.manager.deleteEvent(any()) } returns Result.failure(unknown)
            val deleted = tools.failure(CalendarToolNames.DELETE, delete())
            assertEquals(
                "The outcome is unknown: check with ${PREFIX}get_calendar_event or ${PREFIX}search_calendar_events " +
                    "before retrying",
                assertInstanceOf(McpToolException.ActionFailed::class.java, deleted).message,
            )
            assertNull(deleted?.cause)

            // A keyed tool's unknown outcome is recorded: the retry gets it without calling the provider again
            coEvery { tools.manager.respond(any(), any(), any()) } answers {
                arg<() -> Boolean>(2).invoke()
                Result.failure(unknown)
            }
            val keyedMessage =
                "The outcome is unknown: check with ${PREFIX}get_calendar_event or ${PREFIX}search_calendar_events " +
                    "before retrying with a new idempotency_key"
            assertEquals(keyedMessage, tools.failure(CalendarToolNames.RESPOND, respond("unknown"))?.message)
            assertEquals(keyedMessage, tools.failure(CalendarToolNames.RESPOND, respond("unknown"))?.message)
            coVerify(exactly = 1) { tools.manager.respond(any(), any(), any()) }
        }
}
