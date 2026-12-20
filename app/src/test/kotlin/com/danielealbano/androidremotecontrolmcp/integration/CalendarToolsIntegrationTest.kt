package com.danielealbano.androidremotecontrolmcp.integration

import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarOccurrence
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.DeletedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.RespondedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedEvent
import com.danielealbano.androidremotecontrolmcp.mcp.tools.McpToolUtils
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarError
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarManager
import io.mockk.coEvery
import io.mockk.slot
import io.mockk.verify
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val TITLE = "Dinner with Zed Quorvex"
private const val GUEST = "zed.quorvex@example.com"
private const val PHONE = "+1 650-253-0000"

@DisplayName("Calendar tools integration tests")
class CalendarToolsIntegrationTest {
    @BeforeEach
    fun setUp() {
        McpIntegrationTestHelper.mockAndroidLog()
    }

    @AfterEach
    fun tearDown() {
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    private fun textOf(result: CallToolResult) = (result.content.first() as TextContent).text

    private fun jsonOf(result: CallToolResult): JsonObject =
        Json
            .parseToJsonElement(textOf(result).substringAfter('\n'))
            .jsonObject

    private val detail =
        CalendarEventDetail(
            eventId = 7,
            calendarId = 1,
            title = "Standup",
            description = "Call me on $PHONE before",
            location = "Room 1",
            time = EventTime.Timed(1_765_180_800_000, 1_765_184_400_000),
            timeZone = "UTC",
            recurrence = null,
            originalEventId = null,
            occurrenceId = null,
            status = 1,
            availability = 0,
            access = 0,
            organizer = GUEST,
            selfStatus = null,
            attendees = listOf(CalendarAttendee(31, "Ann Lee", GUEST, 1, 1, 1)),
            reminders = emptyList(),
        )

    private fun stubSuccesses(manager: CalendarManager) {
        coEvery { manager.listCalendars(any()) } returns
            Result.success(listOf(CalendarInfo(1, "Work", GUEST, "com.google", false, true, true, true, null)))
        val occurrence = CalendarOccurrence(7, null, 1, "Standup", null, detail.time, false, 1)
        coEvery { manager.search(any(), any(), any()) } returns
            Result.success(CalendarSearchPage(listOf(occurrence), 1, 0, false))
        coEvery { manager.getEvent(7) } returns Result.success(detail)
        coEvery { manager.createCalendar(any(), any(), any(), any()) } returns Result.success(900)
        coEvery { manager.updateCalendar(any(), any()) } returns Result.success(1)
        coEvery { manager.deleteCalendar(any()) } returns Result.success(2)
        coEvery { manager.createEvent(any(), any()) } returns Result.success(901)
        coEvery { manager.updateEvent(any(), any(), any()) } returns
            Result.success(UpdatedEvent(7, emptyList(), emptyList()))
        coEvery { manager.deleteEvent(any()) } returns Result.success(DeletedEvent(7, null))
        coEvery { manager.respond(any(), any(), any()) } returns Result.success(RespondedEvent(7, 1))
    }

    private fun createEvent(
        key: String,
        title: String,
    ): JsonObject =
        buildJsonObject {
            put("idempotency_key", key)
            put("calendar_id", 1)
            put("title", title)
            put("start", "2026-12-08T09:00+01:00")
            put("end", "2026-12-08T10:00+01:00")
            putJsonArray("attendees") { addJsonObject { put("email", GUEST) } }
        }

    private val reads =
        mapOf(
            "list_calendars" to buildJsonObject { },
            "search_calendar_events" to buildJsonObject { },
            "get_calendar_event" to buildJsonObject { put("event_id", 7) },
        )

    private val writes =
        mapOf(
            "create_calendar" to
                buildJsonObject {
                    put("idempotency_key", "w1")
                    put("display_name", "Trips")
                },
            "update_calendar" to
                buildJsonObject {
                    put("calendar_id", 1)
                    put("visible", true)
                },
            "delete_calendar" to
                buildJsonObject {
                    put("calendar_id", 2)
                    put("confirm", true)
                },
            "create_calendar_event" to createEvent("w2", "Review"),
            "update_calendar_event" to
                buildJsonObject {
                    put("idempotency_key", "w3")
                    put("event_id", 7)
                    putJsonArray("operations") {
                        addJsonObject {
                            put("op", "set_title")
                            put("title", "Later")
                        }
                    }
                },
            "delete_calendar_event" to
                buildJsonObject {
                    put("event_id", 7)
                    put("confirm", true)
                },
            "respond_to_calendar_event" to
                buildJsonObject {
                    put("idempotency_key", "w4")
                    put("event_id", 7)
                    put("response", "accepted")
                },
        )

    @Test
    fun `tools listed with the warning on read tools only`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            stubSuccesses(deps.calendarManager)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val listed =
                    client
                        .listTools()
                        .tools
                        .map { it.name }
                        .toSet()
                assertTrue(listed.containsAll((reads.keys + writes.keys).map { "android_$it" }), "$listed")
                reads.forEach { (tool, arguments) ->
                    val result = client.callTool(name = "android_$tool", arguments = arguments)
                    assertNotEquals(true, result.isError, "$tool: ${textOf(result)}")
                    assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, textOf(result).substringBefore('\n'), tool)
                }
                writes.forEach { (tool, arguments) ->
                    val result = client.callTool(name = "android_$tool", arguments = arguments)
                    assertNotEquals(true, result.isError, "$tool: ${textOf(result)}")
                    assertTrue(textOf(result).startsWith("{"), tool)
                }
            }
        }

    @Test
    fun `placeholders with Privacy Mode on and off`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            val name = slot<String>()
            coEvery { deps.calendarManager.createCalendar(capture(name), any(), any(), any()) } returns
                Result.success(900)
            val placeholder = deps.pseudonymStore.placeholderFor("Ann Lee", PiiCategory.NAMES, PlaceholderFormat.HASHED)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val create = { key: String, value: String ->
                    buildJsonObject {
                        put("idempotency_key", key)
                        put("display_name", value)
                    }
                }
                val known = client.callTool(name = "android_create_calendar", arguments = create("p1", placeholder))
                assertNotEquals(true, known.isError, textOf(known))
                assertEquals("Ann Lee", name.captured)
                val unknown = client.callTool(name = "android_create_calendar", arguments = create("p2", "[NAME_9]"))
                assertNotEquals(true, unknown.isError, textOf(unknown))
                assertEquals("[NAME_9]", name.captured)

                McpIntegrationTestHelper.setPrivacy(
                    deps,
                    PrivacyModeConfig(enabled = true),
                    PrivacyModeStatus.Unavailable("x"),
                )
                val refused = client.callTool(name = "android_create_calendar", arguments = create("p3", "[NAME_9]"))
                assertEquals(true, refused.isError)
                assertTrue(textOf(refused).contains("display_name: unknown placeholder"), textOf(refused))
            }
        }

    @Test
    fun `event output privacy`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            stubSuccesses(deps.calendarManager)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val get = reads.getValue("get_calendar_event")
                val clear = jsonOf(client.callTool(name = "android_get_calendar_event", arguments = get))
                assertEquals("Call me on $PHONE before", clear.getValue("description").jsonPrimitive.content)
                val clearGuest = clear.getValue("attendees").jsonArray[0].jsonObject
                assertEquals("Ann Lee", clearGuest.getValue("name").jsonPrimitive.content)
                assertEquals(GUEST, clearGuest.getValue("email").jsonPrimitive.content)

                // The model finds nothing in free text here: only the deterministic detectors act on it
                McpIntegrationTestHelper.setPrivacy(deps, PrivacyModeConfig(enabled = true), PrivacyModeStatus.Ready)
                val hidden = jsonOf(client.callTool(name = "android_get_calendar_event", arguments = get))
                val description = hidden.getValue("description").jsonPrimitive.content
                assertTrue(description.startsWith("Call me on PHONE#") && description.endsWith(" before"), description)
                assertEquals("Standup", hidden.getValue("title").jsonPrimitive.content)
                val guest = hidden.getValue("attendees").jsonArray[0].jsonObject
                assertTrue(
                    guest
                        .getValue("name")
                        .jsonPrimitive.content
                        .startsWith("NAME#"),
                    "$guest",
                )
                assertTrue(
                    guest
                        .getValue("email")
                        .jsonPrimitive.content
                        .startsWith("EMAIL#"),
                    "$guest",
                )
                assertTrue(
                    hidden
                        .getValue("organizer")
                        .jsonPrimitive.content
                        .startsWith("EMAIL#"),
                    "$hidden",
                )
                assertEquals("UTC", hidden.getValue("time_zone").jsonPrimitive.content)
            }
        }

    @Test
    fun `no calendar data in logs or errors`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            coEvery { deps.calendarManager.createEvent(any(), any()) } returns
                Result.failure(
                    CalendarError.Failed(CalendarError.Failed.Reason.REFUSED, IllegalStateException("$TITLE $GUEST")),
                )

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val arguments = createEvent("s1", TITLE)
                val result = client.callTool(name = "android_create_calendar_event", arguments = arguments)
                assertEquals(true, result.isError)
                assertTrue(textOf(result).contains("The calendar provider refused the change"), textOf(result))
                assertFalse(textOf(result).contains(TITLE) || textOf(result).contains(GUEST), textOf(result))
            }

            listOf(TITLE, GUEST).forEach { secret ->
                deps.serverLog.entries.forEach { assertFalse(it.message.contains(secret), it.message) }
                verify(exactly = 0) { Log.d(any(), match { it.contains(secret) }) }
                verify(exactly = 0) { Log.i(any(), match { it.contains(secret) }) }
                verify(exactly = 0) { Log.w(any<String>(), match<String> { it.contains(secret) }) }
                verify(exactly = 0) { Log.w(any<String>(), match<Throwable> { it.message.orEmpty().contains(secret) }) }
                verify(exactly = 0) { Log.e(any(), match { it.contains(secret) }) }
                verify(exactly = 0) { Log.e(any(), any(), match { it.message.orEmpty().contains(secret) }) }
            }
        }
}
