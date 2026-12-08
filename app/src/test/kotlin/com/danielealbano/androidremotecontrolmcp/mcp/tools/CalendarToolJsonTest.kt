package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarOccurrence
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.integration.McpIntegrationTestHelper
import com.danielealbano.androidremotecontrolmcp.integration.MockDependencies
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import io.mockk.coVerify
import io.mockk.spyk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.ZoneOffset
import java.util.Locale

private const val PHONE = "+1 650-253-0000"
private const val EMAIL = "ann@example.com"

@DisplayName("CalendarToolJson")
class CalendarToolJsonTest {
    private lateinit var originalLocale: Locale
    private val deps: MockDependencies = McpIntegrationTestHelper.createMockDependencies()

    // Deterministic-only: the model-backed categories are off, so no model is needed
    private val deterministic =
        PrivacyModeConfig(
            enabled = true,
            disabledCategories = setOf(PiiCategory.NAMES, PiiCategory.ADDRESSES, PiiCategory.NATIONAL_IDS),
        )

    @BeforeEach
    fun setUp() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        McpIntegrationTestHelper.mockAndroidLog()
    }

    @AfterEach
    fun tearDown() {
        Locale.setDefault(originalLocale)
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    private fun detail(
        title: String? = "Standup",
        description: String? = "Call me on $PHONE before",
        location: String? = "Room 1",
    ) = CalendarEventDetail(
        eventId = 7,
        calendarId = 1,
        title = title,
        description = description,
        location = location,
        time = EventTime.Timed(0, 3_600_000),
        timeZone = "UTC",
        recurrence = null,
        originalEventId = null,
        occurrenceId = null,
        status = 1,
        availability = 0,
        access = 0,
        organizer = EMAIL,
        selfStatus = 1,
        attendees = listOf(CalendarAttendee(31, "Ann Lee", EMAIL, 1, 1, 1), CalendarAttendee(32, "Bo", PHONE, 1, 1, 1)),
        reminders = emptyList(),
    )

    private fun JsonObject.text(field: String): String = getValue(field).jsonPrimitive.content

    private fun JsonObject.attendee(
        index: Int,
        field: String,
    ): String = getValue("attendees").jsonArray[index].jsonObject.text(field)

    @Test
    fun `privacy per R7`() =
        runTest {
            val gate = spyk(deps.privacyToolGate)
            McpIntegrationTestHelper.setPrivacy(deps, deterministic, PrivacyModeStatus.ReadyDeterministicOnly)

            val event = CalendarToolJson.event(detail(), ZoneOffset.UTC, gate, true)
            // One structured batch and one free-text batch for the whole result
            coVerify(exactly = 1) { gate.fields(any()) }
            coVerify(exactly = 1) { gate.texts(any()) }
            val textFields = listOf("event_title", "description", "location")
            coVerify { gate.texts(match { items -> items.map { it.second } == textFields }) }
            assertEquals("Standup", event.text("title"))
            val description = event.text("description")
            assertTrue(description.startsWith("Call me on PHONE#") && description.endsWith(" before"), description)
            assertEquals("Room 1", event.text("location"))
            assertTrue(event.text("organizer").startsWith("EMAIL#"))
            assertTrue(event.attendee(0, "email").startsWith("EMAIL#"))
            assertTrue(event.attendee(1, "email").startsWith("PHONE#"))
            // Names are model-backed: off in this config
            assertEquals("Ann Lee", event.attendee(0, "name"))

            val calendars =
                CalendarToolJson
                    .calendars(
                        listOf(CalendarInfo(1, EMAIL, EMAIL, "com.google", false, true, true, true, null)) +
                            CalendarInfo(2, "Work", "Work Profile", "LOCAL", true, true, true, false, null),
                        gate,
                        true,
                    ).getValue("calendars")
                    .jsonArray
                    .map { it.jsonObject }
            assertTrue(calendars[0].text("display_name").startsWith("EMAIL#"))
            assertTrue(calendars[0].text("account_name").startsWith("EMAIL#"))
            assertEquals("Work", calendars[1].text("display_name"))
            assertEquals("Work Profile", calendars[1].text("account_name"))

            val occurrence = CalendarOccurrence(7, null, 1, "Ring $PHONE", null, EventTime.Timed(0, 1), false, 1)
            val found = CalendarSearchPage(listOf(occurrence), 1, 0, false)
            val page = CalendarToolJson.searchPage(found, ZoneOffset.UTC, gate, true)
            val title =
                page
                    .getValue("events")
                    .jsonArray[0]
                    .jsonObject
                    .text("title")
            assertTrue(title.startsWith("Ring PHONE#"), title)

            // Without the model: names still become placeholders (structured), free text fails closed
            val noModel = PrivacyModeStatus.Unavailable("none")
            McpIntegrationTestHelper.setPrivacy(deps, PrivacyModeConfig(enabled = true), noModel)
            val structured = CalendarToolJson.event(detail(null, null, null), ZoneOffset.UTC, gate, true)
            assertTrue(structured.attendee(0, "name").startsWith("NAME#"))
            val failed = runCatching { CalendarToolJson.event(detail(), ZoneOffset.UTC, gate, true) }.exceptionOrNull()
            assertInstanceOf(McpToolException.PrivacyModeUnavailable::class.java, failed)
        }

    @Test
    fun `Privacy Mode off returns every value as read without the gate`() =
        runTest {
            val gate = spyk(deps.privacyToolGate)
            McpIntegrationTestHelper.setPrivacy(deps, PrivacyModeConfig(), PrivacyModeStatus.Unavailable("none"))

            val event = CalendarToolJson.event(detail(), ZoneOffset.UTC, gate, false)
            assertEquals("Call me on $PHONE before", event.text("description"))
            assertEquals(EMAIL, event.text("organizer"))
            assertEquals("Ann Lee", event.attendee(0, "name"))
            assertEquals(EMAIL, event.attendee(0, "email"))
            val calendar = CalendarInfo(1, EMAIL, EMAIL, "t", false, true, true, true, null)
            val calendars = CalendarToolJson.calendars(listOf(calendar), gate, false)
            assertEquals(
                EMAIL,
                calendars
                    .getValue("calendars")
                    .jsonArray[0]
                    .jsonObject
                    .text("account_name"),
            )

            coVerify(exactly = 0) { gate.fields(any()) }
            coVerify(exactly = 0) { gate.texts(any()) }
        }
}
