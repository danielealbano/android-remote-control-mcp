package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarOccurrence
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarReminder
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.TimeZone

private const val DAY_MS = 86_400_000L
private const val HOUR_MS = 3_600_000L
private const val ZONE = "Europe/Zurich"

@DisplayName("Calendar read tools")
class CalendarReadToolsTest {
    private lateinit var originalZone: TimeZone
    private val nine = OffsetDateTime.parse("2026-12-08T09:00+01:00").toInstant().toEpochMilli()
    private val emptyPage = CalendarSearchPage(emptyList(), 0, 0, false)

    @BeforeEach
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE))
    }

    @AfterEach
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    @Test
    fun params() =
        runTest {
            val tools = CalendarToolFixture(this)
            val filter = slot<CalendarSearchFilter>()
            coEvery { tools.manager.search(capture(filter), any(), any()) } returns Result.success(emptyPage)

            val before = System.currentTimeMillis()
            tools.call(CalendarToolNames.SEARCH, calendarArgs())
            assertTrue(filter.captured.fromMs in before..System.currentTimeMillis())
            assertEquals(7 * DAY_MS, filter.captured.toMs - filter.captured.fromMs)
            val captured = filter.captured
            val defaults = CalendarSearchFilter(captured.fromMs, captured.toMs, null, emptyList(), false, ZONE)
            assertEquals(defaults, filter.captured)
            coVerify { tools.manager.search(any(), 50, 0) }

            val window =
                calendarArgs(
                    "from" to "2026-12-08T00:00Z",
                    "to" to "2027-12-09T00:00Z",
                    "query" to "  Team sync ",
                    "calendar_ids" to listOf(3, 5),
                    "include_hidden_calendars" to true,
                    "limit" to 200,
                    "offset" to 10,
                )
            tools.call(CalendarToolNames.SEARCH, window)
            val from = OffsetDateTime.parse("2026-12-08T00:00Z").toInstant().toEpochMilli()
            val expected = CalendarSearchFilter(from, from + 366 * DAY_MS, "Team sync", listOf(3, 5), true, ZONE)
            assertEquals(expected, filter.captured)
            coVerify { tools.manager.search(any(), 200, 10) }
            tools.call(CalendarToolNames.SEARCH, calendarArgs("query" to "   "))
            assertNull(filter.captured.query)

            listOf(
                calendarArgs("from" to "2026-12-08") to "from: expected an ISO-8601 date-time with offset",
                calendarArgs("to" to "2026-12-08T00:00") to "to: expected an ISO-8601 date-time with offset",
                calendarArgs("from" to "2026-12-08T00:00Z", "to" to "2026-12-08T00:00Z") to "to: must be after from",
                calendarArgs("from" to "2026-12-08T00:00Z", "to" to "2027-12-09T00:00:00.001Z") to
                    "to: must be at most 366 days after from",
                calendarArgs("query" to " %_' ") to "query: must contain a letter or a digit",
                calendarArgs("calendar_ids" to listOf(0)) to "calendar_ids[0]: expected an integer greater than 0",
                calendarArgs("limit" to 0) to "limit: must be 1 to 200",
                calendarArgs("limit" to 201) to "limit: must be 1 to 200",
                calendarArgs("offset" to -1) to "offset: must be 0 or more",
                calendarArgs("include_hidden_calendars" to "yes") to "include_hidden_calendars: expected a boolean",
            ).forEach { (arguments, message) ->
                assertEquals(message, tools.invalid(CalendarToolNames.SEARCH, arguments))
            }
            coVerify(exactly = 3) { tools.manager.search(any(), any(), any()) }

            assertEquals("event_id: required", tools.invalid(CalendarToolNames.GET, calendarArgs()))
            assertEquals(
                "event_id: expected an integer greater than 0",
                tools.invalid(CalendarToolNames.GET, calendarArgs("event_id" to 0)),
            )
            assertEquals(
                "include_hidden: expected a boolean",
                tools.invalid(CalendarToolNames.LIST_CALENDARS, calendarArgs("include_hidden" to "true")),
            )
        }

    @Test
    fun results() =
        runTest {
            val tools = CalendarToolFixture(this)
            val blue = 0xFF039BE5.toInt()
            val calendars =
                listOf(
                    CalendarInfo(1, "Work", "me@example.com", "com.google", false, true, true, true, blue),
                    CalendarInfo(2, "Trips", "Phone", "LOCAL", true, true, false, false, null),
                )
            coEvery { tools.manager.listCalendars(true) } returns Result.success(calendars)
            val list = tools.call(CalendarToolNames.LIST_CALENDARS, calendarArgs("include_hidden" to true))
            assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(list))
            assertEquals(
                """{"calendars":[{"calendar_id":1,"display_name":"Work","account_name":"me@example.com",""" +
                    """"account_type":"com.google","local":false,"writable":true,"visible":true,"primary":true,""" +
                    """"color":"#039BE5"},{"calendar_id":2,"display_name":"Trips","account_name":"Phone",""" +
                    """"account_type":"LOCAL","local":true,"writable":true,"visible":false,"primary":false,""" +
                    """"color":null}]}""",
                jsonOf(list).toString(),
            )
            assertSearchResult(tools)
            assertEventResult(tools)
        }

    private suspend fun assertSearchResult(tools: CalendarToolFixture) {
        val occurrences =
            listOf(
                CalendarOccurrence(7, nine, 1, "Standup", "Room 1", EventTime.Timed(nine, nine + HOUR_MS), true, 1),
                CalendarOccurrence(
                    5,
                    null,
                    2,
                    "Trip",
                    null,
                    EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10)),
                    false,
                    null,
                ),
            )
        coEvery { tools.manager.search(any(), any(), any()) } returns
            Result.success(CalendarSearchPage(occurrences, 3, 0, true))
        val found = tools.call(CalendarToolNames.SEARCH, calendarArgs())
        assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(found))
        assertEquals(
            """{"events":[{"event_id":7,"occurrence_id":$nine,"calendar_id":1,"title":"Standup",""" +
                """"location":"Room 1","all_day":false,"start":"2026-12-08T09:00:00+01:00",""" +
                """"end":"2026-12-08T10:00:00+01:00","repeating":true,"status":"confirmed"},""" +
                """{"event_id":5,"occurrence_id":null,"calendar_id":2,"title":"Trip","location":null,""" +
                """"all_day":true,"start_date":"2026-12-09","end_date":"2026-12-10","repeating":false,""" +
                """"status":null}],"total":3,"offset":0,"has_more":true}""",
            jsonOf(found).toString(),
        )

        // West of UTC the same instants carry that zone's offset, and all-day dates stay the same
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val west = jsonOf(tools.call(CalendarToolNames.SEARCH, calendarArgs())).getValue("events").jsonArray
        assertEquals(
            "2026-12-08T03:00:00-05:00",
            west[0]
                .jsonObject
                .getValue("start")
                .jsonPrimitive.content,
        )
        assertEquals(
            "2026-12-09",
            west[1]
                .jsonObject
                .getValue("start_date")
                .jsonPrimitive.content,
        )
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE))
    }

    private suspend fun assertEventResult(tools: CalendarToolFixture) {
        coEvery { tools.manager.getEvent(8) } returns Result.success(detail())
        val event = tools.call(CalendarToolNames.GET, calendarArgs("event_id" to 8))
        assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(event))
        assertEquals(
            """{"event_id":8,"calendar_id":1,"title":"Standup","description":"Notes","location":"Room 1",""" +
                """"all_day":false,"start":"2026-12-08T09:00:00+01:00","end":"2026-12-08T10:00:00+01:00",""" +
                """"time_zone":"Europe/Zurich","recurrence":null,"original_event_id":7,""" +
                """"occurrence_id":${nine - DAY_MS},"status":"canceled","availability":"free",""" +
                """"access":"private","organizer":"me@example.com","self_status":"tentative",""" +
                """"attendees":[{"attendee_id":31,"name":"Me","email":"me@example.com",""" +
                """"relationship":"organizer","type":"required","status":"tentative"},{"attendee_id":32,""" +
                """"name":null,"email":"a@x.com","relationship":"relationship_9","type":"none",""" +
                """"status":"invited"}],"reminders":[{"reminder_id":41,"minutes":0,"method":"default"},""" +
                """{"reminder_id":42,"minutes":10,"method":"sms"}]}""",
            jsonOf(event).toString(),
        )
        // A single event or series has no original_event_id nor occurrence_id
        coEvery { tools.manager.getEvent(9) } returns
            Result.success(detail().copy(eventId = 9, originalEventId = null, occurrenceId = null))
        val single = jsonOf(tools.call(CalendarToolNames.GET, calendarArgs("event_id" to 9)))
        assertFalse("original_event_id" in single || "occurrence_id" in single)
    }

    @Test
    fun `errors map to the R15 messages`() =
        runTest {
            val tools = CalendarToolFixture(this)
            val refused = CalendarError.Failed(CalendarError.Failed.Reason.REFUSED, IllegalStateException("x"))
            coEvery { tools.manager.listCalendars(any()) } returns Result.failure(refused)
            val unreadable = tools.failure(CalendarToolNames.LIST_CALENDARS, calendarArgs())
            assertEquals(
                "The calendar could not be read",
                assertInstanceOf(McpToolException.ActionFailed::class.java, unreadable).message,
            )
            assertNull(unreadable?.cause)

            coEvery { tools.manager.search(any(), any(), any()) } returns
                Result.failure(CalendarError.PermissionDenied(SecurityException("denied")))
            val denied = tools.failure(CalendarToolNames.SEARCH, calendarArgs())
            val permission = assertInstanceOf(McpToolException.PermissionDenied::class.java, denied)
            assertEquals("Calendar permission is not granted", permission.message)
            assertNull(permission.cause)

            coEvery { tools.manager.getEvent(8) } returns
                Result.failure(CalendarError.NotFound(CalendarError.IdKind.EVENT))
            val missing = tools.failure(CalendarToolNames.GET, calendarArgs("event_id" to 8))
            val notFound = assertInstanceOf(McpToolException.ActionFailed::class.java, missing)
            assertEquals("event_id not found", notFound.message)
            assertNull(missing?.cause)
        }

    private fun detail() =
        CalendarEventDetail(
            eventId = 8,
            calendarId = 1,
            title = "Standup",
            description = "Notes",
            location = "Room 1",
            time = EventTime.Timed(nine, nine + HOUR_MS),
            timeZone = "Europe/Zurich",
            recurrence = null,
            originalEventId = 7,
            occurrenceId = nine - DAY_MS,
            status = 2,
            availability = 1,
            access = 2,
            organizer = "me@example.com",
            selfStatus = 4,
            attendees =
                listOf(
                    CalendarAttendee(31, "Me", "me@example.com", 2, 1, 4),
                    CalendarAttendee(32, null, "a@x.com", 9, 0, 3),
                ),
            reminders = listOf(CalendarReminder(41, 0, 0), CalendarReminder(42, 10, 3)),
        )

    @Test
    fun `search limit and window follow their limits and can be unlimited`() =
        runTest {
            val small =
                CalendarToolFixture(
                    this,
                    limits =
                        LimitsConfig(
                            values = mapOf(Limit.PAGE_SIZE to 10, Limit.CALENDAR_SEARCH_WINDOW_DAYS to 2),
                        ),
                )
            coEvery { small.manager.search(any(), any(), any()) } returns Result.success(emptyPage)
            small.call(
                CalendarToolNames.SEARCH,
                calendarArgs("limit" to 10, "from" to "2026-12-08T00:00Z", "to" to "2026-12-10T00:00Z"),
            )
            coVerify { small.manager.search(any(), eq(10), any()) }
            assertEquals(
                "limit: must be 1 to 10",
                small.invalid(CalendarToolNames.SEARCH, calendarArgs("limit" to 11)),
            )
            assertEquals(
                "to: must be at most 2 days after from",
                small.invalid(
                    CalendarToolNames.SEARCH,
                    calendarArgs("from" to "2026-12-08T00:00Z", "to" to "2026-12-11T00:00Z"),
                ),
            )

            val unlimited =
                CalendarToolFixture(
                    this,
                    limits =
                        LimitsConfig(
                            unlimited = setOf(Limit.PAGE_SIZE, Limit.CALENDAR_SEARCH_WINDOW_DAYS),
                        ),
                )
            coEvery { unlimited.manager.search(any(), any(), any()) } returns Result.success(emptyPage)
            unlimited.call(
                CalendarToolNames.SEARCH,
                calendarArgs("limit" to 100_000, "from" to "2026-12-08T00:00Z", "to" to "2036-12-08T00:00Z"),
            )
            coVerify { unlimited.manager.search(any(), eq(100_000), any()) }
        }
}
