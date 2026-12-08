package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarOccurrence
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchFilter
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.LocalDate

@DisplayName("EventSearch")
class EventSearchTest {
    private val platform = FakeCalendarPlatform()
    private val search = EventSearch(platform)

    // One day in Zurich: 2026-12-07T23:00Z to 2026-12-08T23:00Z
    private val from = ms("2026-12-08T00:00+01:00")
    private val to = ms("2026-12-09T00:00+01:00")
    private val filter = CalendarSearchFilter(from, to, null, emptyList(), false, ZURICH)

    private fun instance(
        eventId: Long,
        begin: Long,
        end: Long,
        allDay: Boolean = false,
        rrule: String? = null,
        originalId: Long? = null,
        originalInstanceTime: Long? = null,
        status: Long? = null,
    ): CalendarRow =
        mapOf(
            Instances.EVENT_ID to eventId,
            Instances.BEGIN to begin,
            Instances.END to end,
            Events.TITLE to "Event $eventId",
            Events.EVENT_LOCATION to "Room $eventId",
            Events.ALL_DAY to if (allDay) 1L else 0L,
            Events.STATUS to status,
            Events.CALENDAR_ID to 1L,
            Events.RRULE to rrule,
            Events.RDATE to null,
            Events.ORIGINAL_ID to originalId,
            Events.ORIGINAL_SYNC_ID to null,
            Events.ORIGINAL_INSTANCE_TIME to originalInstanceTime,
        )

    @Test
    fun `window and filters`() =
        runTest {
            val now = ms("2026-12-08T10:00Z")
            assertEquals(now to now + 7 * DAY_MS, searchWindowOf(null, null, now))
            assertEquals(from to from + 7 * DAY_MS, searchWindowOf(from, null, now))
            assertEquals(from to from + 366 * DAY_MS, searchWindowOf(from, from + 366 * DAY_MS, now))
            assertEquals(
                "to: must be at most 366 days after from",
                invalidOf { searchWindowOf(from, from + 366 * DAY_MS + 1, now) },
            )
            assertEquals("to: must be after from", invalidOf { searchWindowOf(from, from, now) })
            assertEquals("to: must be after from", invalidOf { searchWindowOf(null, now - 1, now) })

            platform.on({ it is CalendarQuery.Instances || it is CalendarQuery.InstancesSearch }) {
                listOf(
                    instance(1, from - HOUR_MS, from),
                    instance(2, from - HOUR_MS, from + 1),
                    instance(3, to, to + HOUR_MS),
                    instance(4, to - 1, to + HOUR_MS),
                    // Its UTC day overlaps the window, but its date is the day before in Zurich
                    instance(5, ms("2026-12-07T00:00Z"), ms("2026-12-08T00:00Z"), allDay = true),
                    instance(6, ms("2026-12-08T00:00Z"), ms("2026-12-09T00:00Z"), allDay = true),
                    instance(7, ms("2026-12-09T00:00Z"), ms("2026-12-10T00:00Z"), allDay = true),
                )
            }
            assertEquals(listOf(2L, 6L, 4L), search.search(filter, 50, 0).occurrences.map { it.eventId })
            val query = platform.queries.last()
            assertEquals(CalendarQuery.Instances(from - DAY_MS, to + DAY_MS), query.target)
            assertEquals("visible=1 AND (eventStatus IS NULL OR eventStatus!=2) AND deleted=0", query.selection)
            assertNull(query.sortOrder)

            // West of UTC the day after's UTC span overlaps the window too, but not its date
            val newYork =
                CalendarSearchFilter(
                    ms("2026-12-08T00:00-05:00"),
                    ms("2026-12-09T00:00-05:00"),
                    null,
                    emptyList(),
                    false,
                    "America/New_York",
                )
            val allDay = search.search(newYork, 50, 0).occurrences.filter { it.time is EventTime.AllDay }
            assertEquals(listOf(6L), allDay.map { it.eventId })

            val text = "50%_off 'x'"
            search.search(filter.copy(query = text, calendarIds = listOf(3, 5), includeHidden = true), 50, 0)
            val searched = platform.queries.last()
            assertEquals(CalendarQuery.InstancesSearch(from - DAY_MS, to + DAY_MS, text), searched.target)
            val selection = searched.selection.orEmpty()
            assertEquals("calendar_id IN (3,5) AND (eventStatus IS NULL OR eventStatus!=2) AND deleted=0", selection)
            assertFalse('?' in selection)
            assertFalse(platform.queries.any { it.selection.orEmpty().contains("off") })
        }

    @Test
    fun `paging and rows`() =
        runTest {
            val nine = ms("2026-12-08T09:00+01:00")
            val exceptionOf = nine - DAY_MS
            platform.on({ it is CalendarQuery.Instances }) {
                listOf(
                    // An empty RRULE, RDATE or original sync id is none, as for the provider: a single event
                    instance(15, nine, nine + HOUR_MS, rrule = "") +
                        mapOf(Events.RDATE to "", Events.ORIGINAL_SYNC_ID to ""),
                    instance(14, nine, nine + HOUR_MS, rrule = "FREQ=DAILY", status = 0),
                    instance(12, nine + HOUR_MS, nine + 2 * HOUR_MS, false, null, 11, exceptionOf),
                    instance(13, ms("2026-12-08T00:00Z"), ms("2026-12-10T00:00Z"), allDay = true, status = 1),
                )
            }

            val first = search.search(filter, 2, 0)
            assertEquals(listOf(13L, 14L), first.occurrences.map { it.eventId })
            assertEquals(4, first.total)
            assertEquals(0, first.offset)
            assertTrue(first.hasMore)
            val last = search.search(filter, 2, 2)
            assertEquals(listOf(15L, 12L), last.occurrences.map { it.eventId })
            assertEquals(2, last.offset)
            assertFalse(last.hasMore)
            val beyond = search.search(filter, 2, 10)
            assertEquals(emptyList<CalendarOccurrence>(), beyond.occurrences)
            assertEquals(4, beyond.total)
            assertFalse(beyond.hasMore)

            val byId = search.search(filter, 50, 0).occurrences.associateBy { it.eventId }
            val timed = EventTime.Timed(nine, nine + HOUR_MS)
            assertEquals(CalendarOccurrence(14, nine, 1, "Event 14", "Room 14", timed, true, 0), byId[14])
            assertEquals(CalendarOccurrence(15, null, 1, "Event 15", "Room 15", timed, false, null), byId[15])
            assertEquals(exceptionOf, byId[12]?.occurrenceId)
            assertEquals(true, byId[12]?.repeating)
            val dates = EventTime.AllDay(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 9))
            assertEquals(CalendarOccurrence(13, null, 1, "Event 13", "Room 13", dates, false, 1), byId[13])
        }
}
