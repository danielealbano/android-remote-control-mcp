package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarUpdate
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CalendarList")
class CalendarListTest {
    private val platform = FakeCalendarPlatform()
    private val calendars = CalendarList(platform)

    @Test
    fun `calendars`() =
        runTest {
            val local = calendarRow(1, local = true, access = Calendars.CAL_ACCESS_READ.toLong(), owner = "Phone")
            val contributor = calendarRow(2, access = Calendars.CAL_ACCESS_CONTRIBUTOR.toLong())
            val hidden = calendarRow(3, access = Calendars.CAL_ACCESS_RESPOND.toLong(), visible = 0)
            val uncolored = calendarRow(4, access = null) + (Calendars.CALENDAR_COLOR to null)
            listOf(local, contributor, hidden).forEach(platform::calendar)
            platform.on({ it == CalendarQuery.Calendars() }) { listOf(local, contributor, hidden, uncolored) }

            val visible = calendars.list(includeHidden = false)
            val listing = platform.queries.single()
            assertEquals("${Calendars.DELETED}=0", listing.selection)
            assertEquals("${Calendars._ID} ASC", listing.sortOrder)
            val expected =
                CalendarInfo(
                    calendarId = 1,
                    displayName = "Calendar 1",
                    accountName = "Phone",
                    accountType = CalendarContract.ACCOUNT_TYPE_LOCAL,
                    local = true,
                    writable = true,
                    visible = true,
                    primary = true,
                    color = 0xFF008000.toInt(),
                )
            assertEquals(expected, visible[0])
            assertEquals(listOf(1L, 2L, 4L), visible.map { it.calendarId })
            assertEquals(listOf(true, true, false), visible.map { it.writable })
            assertEquals(listOf(true, false, false), visible.map { it.local })
            assertEquals(listOf(0xFF008000.toInt(), 0xFF008000.toInt(), null), visible.map { it.color })
            val all = calendars.list(includeHidden = true)
            assertEquals(listOf(1L, 2L, 3L, 4L), all.map { it.calendarId })
            assertEquals(listOf(true, true, false, true), all.map { it.visible })

            // A LOCAL calendar's own row goes through its sync-adapter account; any other calendar only changes visible
            assertEquals(1L, calendars.update(1, CalendarUpdate("Team", 0xFF112233.toInt(), false)) { true })
            assertEquals(
                CalendarWrite(
                    CalendarWrite.Kind.UPDATE,
                    CalendarQuery.Calendars(1),
                    mapOf(
                        Calendars.NAME to "Team",
                        Calendars.CALENDAR_DISPLAY_NAME to "Team",
                        Calendars.CALENDAR_COLOR to 0xFF112233.toInt(),
                        Calendars.VISIBLE to 0,
                    ),
                    localAccount = "Phone",
                    expectedCount = 1,
                ),
                platform.applied.last().single(),
            )
            calendars.update(2, CalendarUpdate(visible = true)) { true }
            assertEquals(
                CalendarWrite(
                    CalendarWrite.Kind.UPDATE,
                    CalendarQuery.Calendars(2),
                    mapOf(Calendars.VISIBLE to 1),
                    expectedCount = 1,
                ),
                platform.applied.last().single(),
            )
            val batches = platform.applied.size
            listOf(CalendarUpdate(displayName = "Team"), CalendarUpdate(color = 0)).forEach { update ->
                val error = failureOf<CalendarError.ReadOnly> { calendars.update(2, update) { true } }
                assertEquals(CalendarError.ReadOnlyKind.NOT_LOCAL, error.kind)
            }
            val notLocal = failureOf<CalendarError.ReadOnly> { calendars.delete(2) { true } }
            assertEquals(CalendarError.ReadOnlyKind.NOT_LOCAL, notLocal.kind)
            assertEquals(batches, platform.applied.size)

            assertEquals(1L, calendars.delete(1) { true })
            assertEquals(
                CalendarWrite(
                    CalendarWrite.Kind.DELETE,
                    CalendarQuery.Calendars(1),
                    localAccount = "Phone",
                    expectedCount = 1,
                ),
                platform.applied.last().single(),
            )
            assertEquals(CalendarError.IdKind.CALENDAR, failureOf<CalendarError.NotFound> { calendars.state(9) }.kind)
            assertEquals("${Calendars.DELETED}=0", platform.queries.last().selection)

            assertEquals(CALENDAR_INSERTED_ID_BASE, calendars.create("Trips", null, ZURICH) { true })
            assertEquals(
                CalendarWrite(
                    CalendarWrite.Kind.INSERT,
                    CalendarQuery.Calendars(),
                    mapOf(
                        Calendars.ACCOUNT_NAME to "Android Remote Control MCP",
                        Calendars.ACCOUNT_TYPE to CalendarContract.ACCOUNT_TYPE_LOCAL,
                        Calendars.NAME to "Trips",
                        Calendars.CALENDAR_DISPLAY_NAME to "Trips",
                        Calendars.CALENDAR_COLOR to 0xFF039BE5.toInt(),
                        Calendars.CALENDAR_ACCESS_LEVEL to Calendars.CAL_ACCESS_OWNER,
                        Calendars.OWNER_ACCOUNT to "Android Remote Control MCP",
                        Calendars.SYNC_EVENTS to 1,
                        Calendars.VISIBLE to 1,
                        Calendars.CALENDAR_TIME_ZONE to ZURICH,
                    ),
                    localAccount = "Android Remote Control MCP",
                ),
                platform.applied.last().single(),
            )
            calendars.create("Trips", 0xFF112233.toInt(), ZURICH) { true }
            assertEquals(0xFF112233.toInt(), platform.applied.last().single().values[Calendars.CALENDAR_COLOR])
        }
}
