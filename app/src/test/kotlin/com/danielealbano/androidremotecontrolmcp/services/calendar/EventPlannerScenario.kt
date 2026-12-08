package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.DeletedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedEvent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The planner scenario every [EventUpdatePlannerTest] test starts from: series 7 on a synced calendar and its LOCAL
 * copy 17, their exceptions and occurrences, and the builders of the writes the tests expect.
 */
internal abstract class EventPlannerScenario {
    protected val logic = CalendarLogic()
    protected val platform = logic.platform

    // Series 7: daily from Monday 2026-12-07 09:00 in Zurich (08:00Z), ten occurrences, synced; the occurrences of
    // days 1 and 5 excluded, day 2 moved (exception 70), day 4 cancelled (71), day 6 moved (72)
    protected val start = ms("2026-12-07T09:00+01:00")
    protected val seriesExdate = "20261208T080000Z,20261212T080000Z"
    protected val seriesRow =
        eventRow(
            7,
            start,
            duration = "P3600S",
            rrule = "FREQ=DAILY;COUNT=10",
            exdate = seriesExdate,
            syncId = "sid7",
            lastDate = day(9) + HOUR_MS,
        )
    protected val self = attendeeRow(31, 7, "me@example.com", relationship = Attendees.RELATIONSHIP_ORGANIZER.toLong())
    protected val guest = attendeeRow(32, 7, "a@x.com", status = Attendees.ATTENDEE_STATUS_DECLINED.toLong())
    protected val seriesAssert =
        CalendarWrite(
            CalendarWrite.Kind.ASSERT,
            CalendarQuery.Events(7),
            mapOf(
                Events.DTSTART to start,
                Events.DURATION to "P3600S",
                Events.RRULE to "FREQ=DAILY;COUNT=10",
                Events.RDATE to null,
                Events.EXDATE to seriesExdate,
            ),
            expectedCount = 1,
        )

    // Series 17: series 7 on the LOCAL calendar 2, with exceptions 170, 171 (cancelled) and 172 on the same days. Only
    // a LOCAL calendar's exceptions and EXDATE are handled by a split or a move (a synced account decides about them)
    protected val localRow = seriesRow + mapOf(Events._ID to 17L, Events.CALENDAR_ID to 2L, Events._SYNC_ID to null)
    protected val localAssert = seriesAssert.copy(target = CalendarQuery.Events(17))

    // A Tuesday at 10:00 in Zurich, for single events
    protected val begin = ms("2026-12-08T10:00+01:00")
    protected val ann = AttendeeInput("a@x.com", "Ann", Attendees.TYPE_REQUIRED)

    protected fun day(n: Int) = start + n * DAY_MS

    protected fun exception(
        id: Long,
        day: Int,
        status: Long = Events.STATUS_CONFIRMED.toLong(),
        seriesId: Long = 7,
    ) = eventRow(
        id,
        day(day) + HOUR_MS,
        calendarId = if (seriesId == 7L) 1 else 2,
        dtend = day(day) + 2 * HOUR_MS,
        originalId = seriesId,
        originalSyncId = "sid7".takeIf { seriesId == 7L },
        originalInstanceTime = day(day),
        status = status,
    )

    protected fun timed(
        startMs: Long,
        endMs: Long,
    ) = EventOperation.SetTime(EventTimeInput.Timed(startMs, endMs, ZURICH))

    protected fun seriesTime(
        startMs: Long,
        rrule: String?,
        exdate: String?,
        durationText: String = "P3600S",
        rdate: String? = null,
    ) = mapOf(
        Events.DTSTART to startMs,
        Events.DTEND to null,
        Events.DURATION to durationText,
        Events.EVENT_TIMEZONE to ZURICH,
        Events.ALL_DAY to 0,
        Events.RRULE to rrule,
        Events.RDATE to rdate,
        Events.EXRULE to null,
        Events.EXDATE to exdate,
    )

    protected fun singleTime(
        startMs: Long,
        endMs: Long,
    ) = mapOf(
        Events.DTSTART to startMs,
        Events.DTEND to endMs,
        Events.DURATION to null,
        Events.EVENT_TIMEZONE to ZURICH,
        Events.ALL_DAY to 0,
    )

    protected fun update(
        eventId: Long,
        values: Map<String, Any?>,
    ) = CalendarWrite(CalendarWrite.Kind.UPDATE, CalendarQuery.Events(eventId), values, expectedCount = 1)

    protected fun delete(eventId: Long) =
        CalendarWrite(
            CalendarWrite.Kind.DELETE,
            CalendarQuery.Events(eventId),
            expectedCount = 1,
        )

    protected fun insert(values: Map<String, Any?>) =
        CalendarWrite(
            CalendarWrite.Kind.INSERT,
            CalendarQuery.Events(),
            values,
        )

    protected fun noException(occurrenceMs: Long) =
        CalendarWrite(
            CalendarWrite.Kind.ASSERT,
            CalendarQuery.Events(),
            selection = "original_id=7 AND originalInstanceTime=$occurrenceMs AND deleted=0",
            expectedCount = 0,
        )

    /** The kept attendees and reminder of series 7, copied to the event inserted at [index]. */
    protected fun copiedRows(index: Int): List<CalendarWrite> {
        val event = EventRef.Inserted(index)
        return listOf(
            attendeeWrite(
                event,
                "me@example.com",
                "Name 31",
                Attendees.RELATIONSHIP_ORGANIZER,
                Attendees.ATTENDEE_STATUS_ACCEPTED,
            ),
            attendeeWrite(event, "a@x.com", "Name 32", status = Attendees.ATTENDEE_STATUS_DECLINED),
            reminderWrite(event, 10),
        )
    }

    protected suspend fun update(
        target: EventTarget,
        vararg operations: EventOperation,
    ) = logic.updates.update(target, operations.toList()) { true }

    protected suspend fun delete(target: EventTarget) = logic.deletes.delete(target) { true }

    @BeforeEach
    fun setUp() {
        platform.calendar(calendarRow(1))
        platform.calendar(calendarRow(2, local = true, owner = "Phone"))
        platform.event(seriesRow, listOf(self, guest), listOf(reminderRow(41, 7, 10)))
        platform.occurrences(7, listOf(0, 3, 7, 8, 9).map { day(it) to day(it) + HOUR_MS })
        val exceptions =
            listOf(exception(70, 2), exception(71, 4, Events.STATUS_CANCELED.toLong()), exception(72, 6))
        exceptions.forEach { platform.event(it) }
        platform.exceptions(7, exceptions)
        platform.event(localRow)
        platform.occurrences(17, listOf(0, 3, 7, 8, 9).map { day(it) to day(it) + HOUR_MS })
        val localExceptions =
            listOf(
                exception(170, 2, seriesId = 17),
                exception(171, 4, Events.STATUS_CANCELED.toLong(), seriesId = 17),
                exception(172, 6, seriesId = 17),
            )
        localExceptions.forEach { platform.event(it) }
        platform.exceptions(17, localExceptions)
    }
}
