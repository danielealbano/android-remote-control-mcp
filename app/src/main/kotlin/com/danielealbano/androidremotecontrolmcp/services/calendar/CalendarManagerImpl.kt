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
import javax.inject.Inject

/** [CalendarManager] over the calendar logic, mapping exceptions per plan 73 R15 ([calendarRead], [calendarWrite]). */
class CalendarManagerImpl
    @Inject
    constructor(
        platform: CalendarPlatform,
    ) : CalendarManager {
        private val calendars = CalendarList(platform)
        private val reader = EventReader(platform, calendars)
        private val search = EventSearch(platform)
        private val writer = EventWriter(platform, calendars)
        private val scopes = EventScopes(reader)
        private val series = SeriesPlans(reader)
        private val updates = EventUpdatePlanner(platform, reader, scopes, series)
        private val deletes = EventDeletes(platform, reader, scopes, series)
        private val responses = EventResponses(platform, reader, scopes)

        override suspend fun listCalendars(includeHidden: Boolean): Result<List<CalendarInfo>> =
            calendarRead { calendars.list(includeHidden) }

        override suspend fun createCalendar(
            displayName: String,
            color: Int?,
            zoneId: String,
            markStarted: () -> Boolean,
        ): Result<Long> =
            calendarWrite(markStarted) { started ->
                calendars.create(displayName, color, zoneId, started)
            }

        override suspend fun updateCalendar(
            calendarId: Long,
            update: CalendarUpdate,
        ): Result<Long> = calendarWrite { started -> calendars.update(calendarId, update, started) }

        override suspend fun deleteCalendar(calendarId: Long): Result<Long> =
            calendarWrite { started -> calendars.delete(calendarId, started) }

        override suspend fun search(
            filter: CalendarSearchFilter,
            limit: Int,
            offset: Int,
        ): Result<CalendarSearchPage> = calendarRead { search.search(filter, limit, offset) }

        override suspend fun getEvent(eventId: Long): Result<CalendarEventDetail> =
            calendarRead {
                reader.detail(reader.load(eventId))
            }

        override suspend fun createEvent(
            request: EventCreateRequest,
            markStarted: () -> Boolean,
        ): Result<Long> = calendarWrite(markStarted) { started -> writer.create(request, started) }

        override suspend fun updateEvent(
            target: EventTarget,
            operations: List<EventOperation>,
            markStarted: () -> Boolean,
        ): Result<UpdatedEvent> = calendarWrite(markStarted) { started -> updates.update(target, operations, started) }

        override suspend fun deleteEvent(target: EventTarget): Result<DeletedEvent> =
            calendarWrite { started -> deletes.delete(target, started) }

        override suspend fun respond(
            target: EventTarget,
            response: Int,
            markStarted: () -> Boolean,
        ): Result<RespondedEvent> =
            calendarWrite(markStarted) { started ->
                responses.respond(target, response, started)
            }
    }
