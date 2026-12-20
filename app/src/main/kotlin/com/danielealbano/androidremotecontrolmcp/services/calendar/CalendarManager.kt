package com.danielealbano.androidremotecontrolmcp.services.calendar

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarUpdate
import com.danielealbano.androidremotecontrolmcp.data.model.DeletedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.EventCreateRequest
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.RespondedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedEvent

/**
 * The calendar provider behind the calendar tools (plan 73). Every call returns a [Result] whose failure is a
 * [CalendarError]. The calls that write for a keyed tool take its `markStarted` (see
 * [com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore]), called right before the provider call: when it
 * returns false the call writes nothing and is cancelled.
 */
interface CalendarManager {
    suspend fun listCalendars(includeHidden: Boolean): Result<List<CalendarInfo>>

    /** A LOCAL calendar named [displayName], of ARGB [color] (a default when null), in the phone's [zoneId]. */
    suspend fun createCalendar(
        displayName: String,
        color: Int?,
        zoneId: String,
        markStarted: () -> Boolean,
    ): Result<Long>

    suspend fun updateCalendar(
        calendarId: Long,
        update: CalendarUpdate,
    ): Result<Long>

    suspend fun deleteCalendar(calendarId: Long): Result<Long>

    suspend fun search(
        filter: CalendarSearchFilter,
        limit: Int,
        offset: Int,
    ): Result<CalendarSearchPage>

    suspend fun getEvent(eventId: Long): Result<CalendarEventDetail>

    suspend fun createEvent(
        request: EventCreateRequest,
        markStarted: () -> Boolean,
    ): Result<Long>

    suspend fun updateEvent(
        target: EventTarget,
        operations: List<EventOperation>,
        markStarted: () -> Boolean,
    ): Result<UpdatedEvent>

    suspend fun deleteEvent(target: EventTarget): Result<DeletedEvent>

    /** Sets the calendar owner's attendee status to [response], an `Attendees` status code. */
    suspend fun respond(
        target: EventTarget,
        response: Int,
        markStarted: () -> Boolean,
    ): Result<RespondedEvent>
}
