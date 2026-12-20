package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.content.OperationApplicationException
import android.database.sqlite.SQLiteException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import android.provider.CalendarContract.Attendees
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarUpdate
import com.danielealbano.androidremotecontrolmcp.data.model.EventCreateRequest
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CalendarManagerImpl")
class CalendarManagerImplTest {
    private val platform = FakeCalendarPlatform()
    private val manager = CalendarManagerImpl(platform)
    private val event = EventTarget(5)

    private suspend fun readFailure(exception: Throwable): Throwable? {
        platform.rowsFailure = exception
        return manager.listCalendars(false).exceptionOrNull()
    }

    private suspend fun writeFailure(exception: Throwable): Throwable? {
        platform.rowsFailure = null
        platform.applyFailure = exception
        return manager.deleteEvent(event).exceptionOrNull()
    }

    private fun reasonOf(error: Throwable?) = assertInstanceOf(CalendarError.Failed::class.java, error).reason

    @Test
    fun `exceptions map per R15`() =
        runTest {
            platform.calendar(calendarRow(1))
            platform.calendar(calendarRow(2, local = true))
            platform.event(eventRow(5, 0, dtend = HOUR_MS), listOf(attendeeRow(51, 5, OWNER)))
            val security = SecurityException("denied")

            val denied = assertInstanceOf(CalendarError.PermissionDenied::class.java, readFailure(security))
            assertSame(security, denied.cause)
            assertInstanceOf(CalendarError.TooLarge::class.java, readFailure(TransactionTooLargeException()))
            assertEquals(CalendarError.Failed.Reason.REFUSED, reasonOf(readFailure(RemoteException())))
            listOf(
                IllegalArgumentException(),
                IllegalStateException(),
                UnsupportedOperationException(),
                SQLiteException(),
            ).forEach { assertEquals(CalendarError.Failed.Reason.REFUSED, reasonOf(readFailure(it))) }
            val notFound = CalendarError.NotFound(CalendarError.IdKind.EVENT)
            assertSame(notFound, readFailure(notFound))

            // A RemoteException from a write's provider call leaves its outcome unknown, for every write
            assertEquals(CalendarError.Failed.Reason.UNKNOWN, reasonOf(writeFailure(RemoteException())))
            assertEquals(CalendarError.Failed.Reason.CHANGED, reasonOf(writeFailure(OperationApplicationException())))
            assertInstanceOf(CalendarError.TooLarge::class.java, writeFailure(TransactionTooLargeException()))
            assertInstanceOf(CalendarError.PermissionDenied::class.java, writeFailure(SecurityException()))
            assertEquals(CalendarError.Failed.Reason.REFUSED, reasonOf(writeFailure(IllegalArgumentException())))
            val create = EventCreateRequest(1, "Review", EventTimeInput.Timed(0, HOUR_MS, ZURICH))
            platform.applyFailure = RemoteException()
            listOf(
                manager.createCalendar("Team", null, ZURICH) { true },
                manager.updateCalendar(1, CalendarUpdate(visible = false)),
                manager.deleteCalendar(2),
                manager.createEvent(create) { true },
                manager.updateEvent(event, listOf(EventOperation.SetTitle("Done"))) { true },
                manager.respond(event, Attendees.ATTENDEE_STATUS_ACCEPTED) { true },
            ).forEach { assertEquals(CalendarError.Failed.Reason.UNKNOWN, reasonOf(it.exceptionOrNull())) }

            // Before the change starts, a RemoteException means nothing was written
            platform.applyFailure = null
            platform.rowsFailure = RemoteException()
            assertEquals(CalendarError.Failed.Reason.REFUSED, reasonOf(manager.deleteEvent(event).exceptionOrNull()))
            val beforeStart = manager.createEvent(create) { true }.exceptionOrNull()
            assertEquals(CalendarError.Failed.Reason.REFUSED, reasonOf(beforeStart))

            platform.rowsFailure = CancellationException("cancelled")
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.listCalendars(false) }.exceptionOrNull(),
            )
            platform.rowsFailure = null
            val batches = platform.applied.size
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.createCalendar("Team", null, ZURICH) { false } }.exceptionOrNull(),
            )
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.createEvent(create) { false } }.exceptionOrNull(),
            )
            assertEquals(batches, platform.applied.size)
        }
}
