package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarUpdate
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.mcp.KEY_REUSED_MESSAGE
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarError
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.ZoneId

private const val CONFIRM_MESSAGE = "confirm: must be true, set ONLY after the user explicitly approved this deletion"

@DisplayName("Calendar write tools")
class CalendarWriteToolsTest {
    private fun create(
        key: String? = "k1",
        vararg fields: Pair<String, Any?>,
    ): JsonObject = calendarArgs(*(listOfNotNull(key?.let { "idempotency_key" to it }) + fields).toTypedArray())

    private fun CalendarToolFixture.createReturns(calendarId: Long) {
        coEvery { manager.createCalendar(any(), any(), any(), any()) } answers {
            arg<() -> Boolean>(3).invoke()
            Result.success(calendarId)
        }
    }

    @Test
    fun params() =
        runTest {
            val tools = CalendarToolFixture(this)
            tools.createReturns(900)
            tools.call(CalendarToolNames.CREATE_CALENDAR, create("k0", "display_name" to "Trips", "color" to "#11a2Ff"))
            val zoneId = ZoneId.systemDefault().id
            coVerify { tools.manager.createCalendar("Trips", 0xFF11A2FF.toInt(), zoneId, any()) }
            tools.call(CalendarToolNames.CREATE_CALENDAR, create("k1", "display_name" to "Plain"))
            coVerify { tools.manager.createCalendar("Plain", null, zoneId, any()) }
            listOf(
                create("k2") to "display_name: required",
                create("k3", "display_name" to " ") to "display_name: must not be blank",
                create("k4", "display_name" to "T", "color" to "red") to "color: expected #RRGGBB",
                create("k5", "display_name" to "T", "color" to "#12345") to "color: expected #RRGGBB",
                create("k6", "display_name" to "T", "color" to "#1234567") to "color: expected #RRGGBB",
            ).forEach { (arguments, message) ->
                assertEquals(message, tools.invalid(CalendarToolNames.CREATE_CALENDAR, arguments))
            }

            coEvery { tools.manager.updateCalendar(any(), any()) } returns Result.success(1)
            tools.call(CalendarToolNames.UPDATE_CALENDAR, calendarArgs("calendar_id" to 1, "visible" to false))
            coVerify { tools.manager.updateCalendar(1, CalendarUpdate(visible = false)) }
            val renamed = calendarArgs("calendar_id" to 2, "display_name" to "Team", "color" to "#000000")
            tools.call(CalendarToolNames.UPDATE_CALENDAR, renamed)
            coVerify { tools.manager.updateCalendar(2, CalendarUpdate("Team", 0xFF000000.toInt(), null)) }
            listOf(
                calendarArgs("calendar_id" to 1) to "display_name, color or visible: required",
                calendarArgs("visible" to true) to "calendar_id: required",
                calendarArgs("calendar_id" to 0, "visible" to true) to
                    "calendar_id: expected an integer greater than 0",
                calendarArgs("calendar_id" to 1, "visible" to "no") to "visible: expected a boolean",
                calendarArgs("calendar_id" to 1, "display_name" to "") to "display_name: must not be blank",
            ).forEach { (arguments, message) ->
                assertEquals(message, tools.invalid(CalendarToolNames.UPDATE_CALENDAR, arguments))
            }
            coVerify(exactly = 2) { tools.manager.updateCalendar(any(), any()) }
        }

    @Test
    fun `confirm must be the boolean true`() =
        runTest {
            val tools = CalendarToolFixture(this)
            listOf(
                calendarArgs("calendar_id" to 2, "confirm" to false) to CONFIRM_MESSAGE,
                calendarArgs("calendar_id" to 2) to CONFIRM_MESSAGE,
                calendarArgs("calendar_id" to 2, "confirm" to "true") to "confirm: expected a boolean",
                calendarArgs("calendar_id" to 2, "confirm" to null) to "confirm: must not be null",
            ).forEach { (arguments, message) ->
                assertEquals(message, tools.invalid(CalendarToolNames.DELETE_CALENDAR, arguments))
            }
            coVerify(exactly = 0) { tools.manager.deleteCalendar(any()) }
        }

    @Test
    fun `keyed tools`() =
        runTest {
            val tools = CalendarToolFixture(this)
            tools.createReturns(900)
            listOf(
                create(null, "display_name" to "T") to "idempotency_key: required",
                create("", "display_name" to "T") to "idempotency_key: must be 1 to 200 characters",
                create("k".repeat(201), "display_name" to "T") to "idempotency_key: must be 1 to 200 characters",
            ).forEach { (arguments, message) ->
                assertEquals(message, tools.invalid(CalendarToolNames.CREATE_CALENDAR, arguments))
            }

            val name = tools.pseudonyms.placeholderFor("Ann Lee", PiiCategory.NAMES, PlaceholderFormat.HASHED)
            val first = tools.call(CalendarToolNames.CREATE_CALENDAR, create("k1", "display_name" to name))
            coVerify { tools.manager.createCalendar("Ann Lee", null, any(), any()) }
            // The recorded result answers the retry without a second call, even once the placeholder is gone
            tools.pseudonyms.clear()
            val retry = tools.call(CalendarToolNames.CREATE_CALENDAR, create("k1", "display_name" to name))
            assertEquals(firstLineOf(first), firstLineOf(retry))
            coVerify(exactly = 1) { tools.manager.createCalendar(any(), any(), any(), any()) }
            val reused = create("k1", "display_name" to "Other")
            assertEquals(KEY_REUSED_MESSAGE, tools.invalid(CalendarToolNames.CREATE_CALENDAR, reused))
        }

    @Test
    fun results() =
        runTest {
            val tools = CalendarToolFixture(this)
            tools.createReturns(900)
            val created = tools.call(CalendarToolNames.CREATE_CALENDAR, create("k1", "display_name" to "Trips"))
            // Server-made: no untrusted-content warning, the JSON is the whole text
            assertEquals("""{"calendar_id":900}""", firstLineOf(created))
            coEvery { tools.manager.updateCalendar(1, any()) } returns Result.success(1)
            val visible = calendarArgs("calendar_id" to 1, "visible" to true)
            val updated = tools.call(CalendarToolNames.UPDATE_CALENDAR, visible)
            assertEquals("""{"calendar_id":1}""", firstLineOf(updated))
            coEvery { tools.manager.deleteCalendar(2) } returns Result.success(2)
            val confirmed = calendarArgs("calendar_id" to 2, "confirm" to true)
            val deleted = tools.call(CalendarToolNames.DELETE_CALENDAR, confirmed)
            assertEquals("""{"deleted_calendar_id":2}""", firstLineOf(deleted))
        }

    @Test
    fun `errors map to the R15 messages`() =
        runTest {
            val tools = CalendarToolFixture(this)
            val update = calendarArgs("calendar_id" to 1, "color" to "#000000")
            listOf(
                CalendarError.ReadOnly(CalendarError.ReadOnlyKind.NOT_LOCAL) to
                    "Only calendars on the phone can be renamed, recolored or deleted",
                CalendarError.NotFound(CalendarError.IdKind.CALENDAR) to "calendar_id not found",
                CalendarError.Failed(CalendarError.Failed.Reason.CHANGED, null) to
                    "The calendar changed during this call: read it again with ${PREFIX}list_calendars",
                CalendarError.Failed(CalendarError.Failed.Reason.REFUSED, null) to
                    "The calendar provider refused the change",
                CalendarError.TooLarge(null) to
                    "Too many or too large changes in one call: split them into several calls or shorten the " +
                    "longest values",
            ).forEach { (calendarError, message) ->
                coEvery { tools.manager.updateCalendar(1, any()) } returns Result.failure(calendarError)
                val error = tools.failure(CalendarToolNames.UPDATE_CALENDAR, update)
                assertEquals(message, assertInstanceOf(McpToolException::class.java, error).message)
                assertNull(error?.cause)
            }

            val unknown = CalendarError.Failed(CalendarError.Failed.Reason.UNKNOWN, IllegalStateException("x"))
            coEvery { tools.manager.deleteCalendar(2) } returns Result.failure(unknown)
            val confirmed = calendarArgs("calendar_id" to 2, "confirm" to true)
            val deleted = tools.failure(CalendarToolNames.DELETE_CALENDAR, confirmed)
            assertEquals(
                "The outcome is unknown: check with ${PREFIX}list_calendars before retrying",
                assertInstanceOf(McpToolException.ActionFailed::class.java, deleted).message,
            )
            assertNull(deleted?.cause)

            // A keyed tool's unknown outcome is recorded: the retry gets it without calling the provider again
            coEvery { tools.manager.createCalendar(any(), any(), any(), any()) } answers {
                arg<() -> Boolean>(3).invoke()
                Result.failure(unknown)
            }
            val keyedMessage =
                "The outcome is unknown: check with ${PREFIX}list_calendars before retrying with a new idempotency_key"
            val keyed = create("unknown", "display_name" to "Trips")
            assertEquals(keyedMessage, tools.failure(CalendarToolNames.CREATE_CALENDAR, keyed)?.message)
            assertEquals(keyedMessage, tools.failure(CalendarToolNames.CREATE_CALENDAR, keyed)?.message)
            coVerify(exactly = 1) { tools.manager.createCalendar(any(), any(), any(), any()) }
        }
}
