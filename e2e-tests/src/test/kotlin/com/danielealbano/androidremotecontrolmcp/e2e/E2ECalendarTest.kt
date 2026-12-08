package com.danielealbano.androidremotecontrolmcp.e2e

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

private const val CALENDARS_URI = "content://com.android.calendar/calendars"
private const val READ_ONLY_TYPE = "com.example.e2e.readonly"
private const val ACCESS_READ = 200
private const val APP_OWNER = "Android Remote Control MCP"
private const val MARCH_1 = "2026-03-01T00:00:00Z"
private const val MARCH_5 = "2026-03-05T10:00:00Z"
private const val MARCH_8 = "2026-03-08T00:00:00Z"

/**
 * The calendar tools against redroid's real calendar provider, on LOCAL calendars (the phone-only paths; the Google
 * paths are the manual QA's). Each test creates its own calendar with `create_calendar` and a unique name, and deletes
 * it at the end, so it does not depend on the order of the tests or on the others. Events are in UTC: times are
 * compared as instants, as the results carry the phone's offset.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class E2ECalendarTest {
    @BeforeAll
    fun setUp() {
        // The shared container boots on first use, before any adb insert
        SharedAndroidContainer.mcpClient
    }

    // ─── Helpers ─────────────────────────────────────────────────────────

    private suspend fun raw(
        tool: String,
        arguments: JsonObject,
    ): CallToolResult =
        SharedAndroidContainer.mcpClient.callTool(
            "${AndroidContainerSetup.TOOL_NAME_PREFIX}$tool",
            arguments,
        )

    private fun textOf(result: CallToolResult): String = (result.content.first() as TextContent).text

    private suspend fun call(
        tool: String,
        arguments: JsonObject = buildJsonObject { },
    ): JsonObject {
        val result = raw(tool, arguments)
        check(result.isError != true) { "$tool failed: ${textOf(result)}" }
        return Json.parseToJsonElement(stripUntrustedWarning(textOf(result))).jsonObject
    }

    /** The error text of a call that must fail. */
    private suspend fun failure(
        tool: String,
        arguments: JsonObject,
    ): String {
        val result = raw(tool, arguments)
        check(result.isError == true) { "$tool did not fail: ${textOf(result)}" }
        return textOf(result)
    }

    private fun key(): String = UUID.randomUUID().toString()

    private fun ms(text: String): Long = Instant.parse(text).toEpochMilli()

    private fun JsonObject.id(name: String): Long = getValue(name).jsonPrimitive.long

    private fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content

    private fun JsonObject.list(name: String): List<JsonObject> = getValue(name).jsonArray.map { it.jsonObject }

    private fun JsonObject.start(): Instant = OffsetDateTime.parse(text("start")).toInstant()

    private suspend fun calendars(includeHidden: Boolean): List<JsonObject> =
        call("list_calendars", buildJsonObject { put("include_hidden", includeHidden) }).list("calendars")

    private suspend fun <T> withCalendar(block: suspend (calendarId: Long) -> T): T {
        val calendarId =
            call(
                "create_calendar",
                buildJsonObject {
                    put("display_name", "E2E Calendar ${key()}")
                    put("idempotency_key", key())
                },
            ).id("calendar_id")
        try {
            return block(calendarId)
        } finally {
            call(
                "delete_calendar",
                buildJsonObject {
                    put("calendar_id", calendarId)
                    put("confirm", true)
                },
            )
        }
    }

    private suspend fun createEvent(
        calendarId: Long,
        title: String,
        idempotencyKey: String = key(),
        fields: JsonObjectBuilder.() -> Unit,
    ): Long =
        call(
            "create_calendar_event",
            buildJsonObject {
                put("calendar_id", calendarId)
                put("title", title)
                put("idempotency_key", idempotencyKey)
                fields()
            },
        ).id("event_id")

    private fun JsonObjectBuilder.timed(
        start: String,
        end: String,
    ) {
        put("start", start)
        put("end", end)
        put("time_zone", "UTC")
    }

    private fun op(
        name: String,
        fields: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject =
        buildJsonObject {
            put("op", name)
            fields()
        }

    private suspend fun update(
        eventId: Long,
        operations: List<JsonObject>,
        scope: String? = null,
        occurrenceId: Long? = null,
    ): JsonObject =
        call(
            "update_calendar_event",
            buildJsonObject {
                put("event_id", eventId)
                put("idempotency_key", key())
                putJsonArray("operations") { operations.forEach { add(it) } }
                scope?.let { put("scope", it) }
                occurrenceId?.let { put("occurrence_id", it) }
            },
        )

    private suspend fun delete(
        eventId: Long,
        scope: String? = null,
        occurrenceId: Long? = null,
    ): JsonObject =
        call(
            "delete_calendar_event",
            buildJsonObject {
                put("event_id", eventId)
                put("confirm", true)
                scope?.let { put("scope", it) }
                occurrenceId?.let { put("occurrence_id", it) }
            },
        )

    private suspend fun event(eventId: Long): JsonObject =
        call(
            "get_calendar_event",
            buildJsonObject { put("event_id", eventId) },
        )

    /** The occurrences of [calendarId] from [from] to [to], one page. */
    private suspend fun occurrences(
        calendarId: Long,
        from: String,
        to: String,
        fields: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject =
        call(
            "search_calendar_events",
            buildJsonObject {
                put("from", from)
                put("to", to)
                putJsonArray("calendar_ids") { add(calendarId) }
                fields()
            },
        )

    /** The start of each occurrence, with its event id. */
    private fun startsOf(page: JsonObject): List<Pair<Long, Instant>> =
        page
            .list("events")
            .map { it.id("event_id") to it.start() }

    private fun shell(command: String): String = StorageE2E.shell(command)

    /** A calendar of a made-up account type at read access, inserted through the sync-adapter URI; its id. */
    private fun insertReadOnlyCalendar(accountName: String): Long {
        val uri = "$CALENDARS_URI?caller_is_syncadapter=true&account_name=$accountName&account_type=$READ_ONLY_TYPE"
        shell(
            "content insert --uri \"$uri\" --bind account_name:s:$accountName --bind account_type:s:$READ_ONLY_TYPE " +
                "--bind name:s:$accountName --bind calendar_displayName:s:$accountName " +
                "--bind calendar_access_level:i:$ACCESS_READ --bind ownerAccount:s:$accountName " +
                "--bind sync_events:i:1 --bind visible:i:1",
        )
        return checkNotNull(readOnlyCalendarId(accountName)) { "The read-only calendar was not inserted" }
    }

    private fun readOnlyCalendarId(accountName: String): Long? =
        Regex("_id=(\\d+)")
            .find(shell("content query --uri $CALENDARS_URI --projection _id --where \"account_name='$accountName'\""))
            ?.groupValues
            ?.get(1)
            ?.toLong()

    private fun deleteReadOnlyCalendar(accountName: String) {
        val uri = "$CALENDARS_URI?caller_is_syncadapter=true&account_name=$accountName&account_type=$READ_ONLY_TYPE"
        shell("content delete --uri \"$uri\" --where \"account_name='$accountName'\"")
    }

    // ─── Tests ───────────────────────────────────────────────────────────

    @Test
    fun calendars() =
        runBlocking {
            val name = "E2E Calendar ${key()}"
            val calendarId =
                call(
                    "create_calendar",
                    buildJsonObject {
                        put("display_name", name)
                        put("color", "#112233")
                        put("idempotency_key", key())
                    },
                ).id("calendar_id")
            try {
                val created = calendars(false).single { it.id("calendar_id") == calendarId }
                assertEquals(name, created.text("display_name"))
                assertTrue(created.getValue("local").jsonPrimitive.boolean)
                assertTrue(created.getValue("writable").jsonPrimitive.boolean)
                assertEquals("#112233", created.text("color"))

                val renamed =
                    buildJsonObject {
                        put("calendar_id", calendarId)
                        put("display_name", "$name 2")
                        put("color", "#445566")
                    }
                call("update_calendar", renamed)
                val changed = calendars(false).single { it.id("calendar_id") == calendarId }
                assertEquals("$name 2", changed.text("display_name"))
                assertEquals("#445566", changed.text("color"))

                val hide =
                    buildJsonObject {
                        put("calendar_id", calendarId)
                        put("visible", false)
                    }
                call("update_calendar", hide)
                assertTrue(calendars(false).none { it.id("calendar_id") == calendarId })
                val hidden = calendars(true).single { it.id("calendar_id") == calendarId }
                assertFalse(hidden.getValue("visible").jsonPrimitive.boolean)

                val unconfirmed = failure("delete_calendar", buildJsonObject { put("calendar_id", calendarId) })
                assertTrue(unconfirmed.contains("confirm: must be true"), unconfirmed)
                val confirmed =
                    buildJsonObject {
                        put("calendar_id", calendarId)
                        put("confirm", true)
                    }
                call("delete_calendar", confirmed)
                assertTrue(calendars(true).none { it.id("calendar_id") == calendarId })
            } finally {
                // A failure before the delete step leaves the calendar: remove it
                if (calendars(true).any { it.id("calendar_id") == calendarId }) {
                    val cleanup =
                        buildJsonObject {
                            put("calendar_id", calendarId)
                            put("confirm", true)
                        }
                    call("delete_calendar", cleanup)
                }
            }

            assertReadOnlyCalendar()
        }

    /** A calendar the app may only read: listed as such, its events and its own row refused. */
    private suspend fun assertReadOnlyCalendar() {
        val accountName = "e2e-readonly-${key()}"
        val readOnlyId = insertReadOnlyCalendar(accountName)
        try {
            // The provider drops calendars of accounts it does not know: it must still be there now
            assertEquals(readOnlyId, readOnlyCalendarId(accountName))
            val listed = calendars(true).single { it.id("calendar_id") == readOnlyId }
            assertFalse(listed.getValue("writable").jsonPrimitive.boolean)
            assertFalse(listed.getValue("local").jsonPrimitive.boolean)
            val refused =
                failure(
                    "create_calendar_event",
                    buildJsonObject {
                        put("calendar_id", readOnlyId)
                        put("title", "Refused")
                        put("idempotency_key", key())
                        timed("2026-03-02T09:00:00Z", "2026-03-02T10:00:00Z")
                    },
                )
            assertTrue(refused.contains("The calendar is read-only"), refused)
            val rename =
                buildJsonObject {
                    put("calendar_id", readOnlyId)
                    put("display_name", "Mine")
                }
            val notLocal = failure("update_calendar", rename)
            assertTrue(notLocal.contains("Only calendars on the phone can be renamed"), notLocal)
        } finally {
            deleteReadOnlyCalendar(accountName)
        }
    }

    @Test
    fun `create, get and search`() =
        runBlocking {
            withCalendar { calendarId ->
                val tag = key().take(8)
                val timedId =
                    createEvent(calendarId, "E2E Timed $tag") {
                        timed("2026-03-02T10:00:00Z", "2026-03-02T11:00:00Z")
                        putJsonArray("attendees") {
                            addJsonObject {
                                put("email", "ann@example.com")
                                put("name", "Ann")
                                put("type", "optional")
                            }
                        }
                        putJsonArray("reminders") { addJsonObject { put("minutes", 10) } }
                    }
                val timed = event(timedId)
                assertEquals(false, timed.getValue("all_day").jsonPrimitive.boolean)
                assertEquals(Instant.parse("2026-03-02T10:00:00Z"), timed.start())
                assertEquals("UTC", timed.text("time_zone"))
                assertEquals(JsonNull, timed.getValue("recurrence"))
                val ann = timed.list("attendees").single()
                assertEquals("ann@example.com", ann.text("email"))
                assertEquals("optional", ann.text("type"))
                assertEquals("alert", timed.list("reminders").single().text("method"))

                val allDayId =
                    createEvent(calendarId, "E2E All day $tag") {
                        put("all_day", true)
                        put("start_date", "2026-03-03")
                        put("end_date", "2026-03-04")
                    }
                val allDay = event(allDayId)
                assertEquals("2026-03-03", allDay.text("start_date"))
                assertEquals("2026-03-04", allDay.text("end_date"))

                val weeklyId =
                    createEvent(calendarId, "E2E Weekly $tag") {
                        timed("2026-03-02T09:00:00Z", "2026-03-02T09:30:00Z")
                        put("recurrence", "FREQ=WEEKLY;BYDAY=MO;COUNT=4")
                    }
                assertEquals("FREQ=WEEKLY;BYDAY=MO;COUNT=4", event(weeklyId).text("recurrence"))

                assertEveryOperation(timedId, ann.id("attendee_id"))
                assertRetryAndSearch(calendarId, tag)
            }
        }

    /** Every `update_calendar_event` operation on a single event, then `set_recurrence` making it repeat. */
    private suspend fun assertEveryOperation(
        eventId: Long,
        attendeeId: Long,
    ) {
        val reminderId = event(eventId).list("reminders").single().id("reminder_id")
        val updated =
            update(
                eventId,
                listOf(
                    op("set_title") { put("title", "Changed") },
                    op("set_description") { put("text", "Agenda") },
                    op("set_location") { put("text", "Room 2") },
                    op("set_time") { timed("2026-03-02T12:00:00Z", "2026-03-02T13:00:00Z") },
                    op("set_availability") { put("availability", "free") },
                    op("set_access") { put("access", "private") },
                    op("add_attendee") { put("email", "bo@example.com") },
                    op("remove_attendee") { put("attendee_id", attendeeId) },
                    // A local calendar allows the alert method only
                    op("add_reminder") {
                        put("minutes", 30)
                        put("method", "alert")
                    },
                    op("remove_reminder") { put("reminder_id", reminderId) },
                ),
            )
        assertEquals(eventId, updated.id("event_id"))
        val changed = event(eventId)
        assertEquals("Changed", changed.text("title"))
        assertEquals("Agenda", changed.text("description"))
        assertEquals("Room 2", changed.text("location"))
        assertEquals(Instant.parse("2026-03-02T12:00:00Z"), changed.start())
        assertEquals("free", changed.text("availability"))
        assertEquals("private", changed.text("access"))
        val attendee = changed.list("attendees").single()
        assertEquals("bo@example.com", attendee.text("email"))
        val addedId =
            updated
                .getValue("added_attendee_ids")
                .jsonArray
                .single()
                .jsonPrimitive.long
        assertEquals(addedId, attendee.id("attendee_id"))
        val reminder = changed.list("reminders").single()
        assertEquals(30, reminder.getValue("minutes").jsonPrimitive.int)
        assertEquals("alert", reminder.text("method"))

        update(eventId, listOf(op("set_recurrence") { put("recurrence", "FREQ=DAILY;COUNT=2") }))
        assertEquals("FREQ=DAILY;COUNT=2", event(eventId).text("recurrence"))
    }

    /** A retry with the same key creates nothing; search by window, query, calendar and pages. */
    private suspend fun assertRetryAndSearch(
        calendarId: Long,
        tag: String,
    ) {
        val sameKey = key()
        val percentTitle = "E2E 50% off $tag"
        val percentId = createEvent(calendarId, percentTitle, sameKey) { timed(MARCH_5, "2026-03-05T11:00:00Z") }
        // The retry returns the recorded result: no second event
        val retried = createEvent(calendarId, percentTitle, sameKey) { timed(MARCH_5, "2026-03-05T11:00:00Z") }
        assertEquals(percentId, retried)
        createEvent(calendarId, "E2E 500 off $tag") { timed("2026-03-05T12:00:00Z", "2026-03-05T13:00:00Z") }

        // "50%" is plain text: it does not match "500"
        val percent = occurrences(calendarId, MARCH_1, "2026-03-09T00:00:00Z") { put("query", "50% off $tag") }
        assertEquals(listOf(percentId), percent.list("events").map { it.id("event_id") })

        // The week: the changed single event (now daily, twice), the all-day event, one weekly occurrence and the two
        // events of the 5th
        val week = occurrences(calendarId, MARCH_1, MARCH_8)
        assertEquals(6, week.getValue("total").jsonPrimitive.int)
        assertEquals(6, week.list("events").size)
        val firstPage = occurrences(calendarId, MARCH_1, MARCH_8) { put("limit", 4) }
        assertEquals(4, firstPage.list("events").size)
        assertTrue(firstPage.getValue("has_more").jsonPrimitive.boolean)
        val lastPage =
            occurrences(calendarId, MARCH_1, MARCH_8) {
                put("limit", 4)
                put("offset", 4)
            }
        assertEquals(2, lastPage.list("events").size)
        assertFalse(lastPage.getValue("has_more").jsonPrimitive.boolean)
        val otherWeek = occurrences(calendarId, "2026-03-20T00:00:00Z", "2026-03-27T00:00:00Z")
        assertEquals(listOf(Instant.parse("2026-03-23T09:00:00Z")), otherWeek.list("events").map { it.start() })
    }

    @Test
    fun `single occurrence`() =
        runBlocking {
            withCalendar { calendarId ->
                val seriesId =
                    createEvent(calendarId, "E2E Single ${key()}") {
                        timed("2026-03-02T09:00:00Z", "2026-03-02T10:00:00Z")
                        put("recurrence", "FREQ=WEEKLY;COUNT=4")
                    }

                suspend fun march() = occurrences(calendarId, MARCH_1, "2026-04-01T00:00:00Z")
                val mondays = listOf("2026-03-02", "2026-03-09", "2026-03-16", "2026-03-23")
                assertEquals(mondays.map { Instant.parse("${it}T09:00:00Z") }, startsOf(march()).map { it.second })

                val moved =
                    update(
                        seriesId,
                        listOf(
                            op("set_title") { put("title", "Moved") },
                            op("set_time") { timed("2026-03-10T09:00:00Z", "2026-03-10T10:00:00Z") },
                        ),
                        scope = "this",
                        occurrenceId = ms("2026-03-09T09:00:00Z"),
                    ).id("event_id")
                assertTrue(moved != seriesId)
                val afterMove = startsOf(march())
                assertEquals(
                    listOf(
                        seriesId to Instant.parse("2026-03-02T09:00:00Z"),
                        moved to Instant.parse("2026-03-10T09:00:00Z"),
                        seriesId to Instant.parse("2026-03-16T09:00:00Z"),
                        seriesId to Instant.parse("2026-03-23T09:00:00Z"),
                    ),
                    afterMove,
                )
                assertEquals("Moved", event(moved).text("title"))

                val deleted = delete(seriesId, "this", ms("2026-03-16T09:00:00Z"))
                assertEquals(ms("2026-03-16T09:00:00Z"), deleted.id("occurrence_id"))
                assertEquals(
                    listOf("2026-03-02T09:00:00Z", "2026-03-10T09:00:00Z", "2026-03-23T09:00:00Z").map(Instant::parse),
                    startsOf(march()).map { it.second },
                )
            }
        }

    @Test
    fun `this and following and all`() =
        runBlocking {
            withCalendar { calendarId ->
                val seriesId =
                    createEvent(calendarId, "E2E Split ${key()}") {
                        timed("2026-03-02T09:00:00Z", "2026-03-02T10:00:00Z")
                        put("recurrence", "FREQ=WEEKLY;COUNT=6")
                    }

                suspend fun spring() = startsOf(occurrences(calendarId, MARCH_1, "2026-05-01T00:00:00Z"))
                val mondays = listOf("03-02", "03-09", "03-16", "03-23", "03-30", "04-06").map { "2026-$it" }

                // Split at the third occurrence, moved two hours later: the earlier ones stay
                val laterId =
                    update(
                        seriesId,
                        listOf(op("set_time") { timed("2026-03-16T11:00:00Z", "2026-03-16T12:00:00Z") }),
                        scope = "this_and_following",
                        occurrenceId = ms("2026-03-16T09:00:00Z"),
                    ).id("event_id")
                assertEquals(
                    mondays.take(2).map { seriesId to Instant.parse("${it}T09:00:00Z") } +
                        mondays.drop(2).map { laterId to Instant.parse("${it}T11:00:00Z") },
                    spring(),
                )

                // all, from the later series' first occurrence: every occurrence moves
                val moveAll = op("set_time") { timed("2026-03-16T13:00:00Z", "2026-03-16T14:00:00Z") }
                update(laterId, listOf(moveAll), scope = "all", occurrenceId = ms("2026-03-16T11:00:00Z"))
                val laterStarts = spring().filter { it.first == laterId }.map { it.second }
                assertEquals(mondays.drop(2).map { Instant.parse("${it}T13:00:00Z") }, laterStarts)

                // Stop repeating from its second occurrence: one event there, in its place
                val stop = op("set_recurrence") { put("recurrence", JsonNull) }
                val second = ms("2026-03-23T13:00:00Z")
                val singleId = update(laterId, listOf(stop), scope = "all", occurrenceId = second).id("event_id")
                assertEquals(JsonNull, event(singleId).getValue("recurrence"))
                val single = listOf(singleId to Instant.parse("2026-03-23T13:00:00Z"))
                assertEquals(single, spring().filter { it.first != seriesId })

                // Delete all: the earlier series goes
                delete(seriesId, "all")
                assertEquals(single, spring())
            }
        }

    @Test
    fun rsvp() =
        runBlocking {
            withCalendar { calendarId ->
                // The calendar's owner account, as create_calendar sets it
                val eventId =
                    createEvent(calendarId, "E2E Invite ${key()}") {
                        timed("2026-03-02T09:00:00Z", "2026-03-02T10:00:00Z")
                        putJsonArray("attendees") { addJsonObject { put("email", APP_OWNER) } }
                    }
                assertEquals("none", event(eventId).text("self_status"))
                val responded =
                    call(
                        "respond_to_calendar_event",
                        buildJsonObject {
                            put("event_id", eventId)
                            put("response", "accepted")
                            put("idempotency_key", key())
                        },
                    )
                assertEquals(eventId, responded.id("event_id"))
                assertEquals("accepted", responded.text("response"))
                assertEquals("accepted", event(eventId).text("self_status"))
            }
        }
}
