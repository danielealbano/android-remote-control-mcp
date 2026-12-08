package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarUpdate
import com.danielealbano.androidremotecontrolmcp.services.contacts.flag
import com.danielealbano.androidremotecontrolmcp.services.contacts.int
import com.danielealbano.androidremotecontrolmcp.services.contacts.long
import com.danielealbano.androidremotecontrolmcp.services.contacts.string

// R3: a deleted row does not exist
private const val NOT_DELETED = "${Calendars.DELETED}=0"

/**
 * The calendars (plan 73 R3): the listing, the state the event logic reads, and the writes to a LOCAL calendar's own
 * row, which go through the sync-adapter URI with the calendar's account (R4). `visible` of any other calendar is an
 * app update of `calendars/<id>`, which marks the row dirty.
 */
internal class CalendarList(
    private val platform: CalendarPlatform,
) {
    suspend fun list(includeHidden: Boolean): List<CalendarInfo> =
        platform
            .rows(CalendarQuery.Calendars(), CALENDAR_COLUMNS, NOT_DELETED, "${Calendars._ID} ASC")
            .map(::stateAndInfoOf)
            .filter { includeHidden || it.second.visible }
            .map { it.second }

    /** The calendar [calendarId]; [CalendarError.NotFound] when there is none. */
    suspend fun state(calendarId: Long): CalendarState = stateAndInfoOf(row(calendarId)).first

    suspend fun create(
        displayName: String,
        color: Int?,
        zoneId: String,
        markStarted: () -> Boolean,
    ): Long {
        val values =
            mapOf(
                Calendars.ACCOUNT_NAME to APP_CALENDAR_ACCOUNT,
                Calendars.ACCOUNT_TYPE to CalendarContract.ACCOUNT_TYPE_LOCAL,
                Calendars.NAME to displayName,
                Calendars.CALENDAR_DISPLAY_NAME to displayName,
                Calendars.CALENDAR_COLOR to (color ?: DEFAULT_CALENDAR_COLOR),
                Calendars.CALENDAR_ACCESS_LEVEL to Calendars.CAL_ACCESS_OWNER,
                Calendars.OWNER_ACCOUNT to APP_CALENDAR_ACCOUNT,
                Calendars.SYNC_EVENTS to 1,
                Calendars.VISIBLE to 1,
                Calendars.CALENDAR_TIME_ZONE to zoneId,
            )
        val insert =
            CalendarWrite(
                CalendarWrite.Kind.INSERT,
                CalendarQuery.Calendars(),
                values,
                localAccount = APP_CALENDAR_ACCOUNT,
            )
        return platform.applyOnce(listOf(insert), markStarted) { ids -> ids.first() ?: 0L }
    }

    /** R3: the name and color only on a LOCAL calendar; `visible` on any. */
    suspend fun update(
        calendarId: Long,
        update: CalendarUpdate,
        markStarted: () -> Boolean,
    ): Long {
        val state = state(calendarId)
        if (!state.local && (update.displayName != null || update.color != null)) {
            calendarFailure(CalendarError.ReadOnly(CalendarError.ReadOnlyKind.NOT_LOCAL))
        }
        val values =
            buildMap {
                update.displayName?.let {
                    put(Calendars.NAME, it)
                    put(Calendars.CALENDAR_DISPLAY_NAME, it)
                }
                update.color?.let { put(Calendars.CALENDAR_COLOR, it) }
                update.visible?.let { put(Calendars.VISIBLE, if (it) 1 else 0) }
            }
        val write =
            CalendarWrite(
                CalendarWrite.Kind.UPDATE,
                CalendarQuery.Calendars(calendarId),
                values,
                localAccount = state.accountName.takeIf { state.local },
                expectedCount = 1,
            )
        return platform.applyOnce(listOf(write), markStarted) { calendarId }
    }

    /** R3: only a LOCAL calendar; the provider deletes its events with it. */
    suspend fun delete(
        calendarId: Long,
        markStarted: () -> Boolean,
    ): Long {
        val state = state(calendarId)
        if (!state.local) calendarFailure(CalendarError.ReadOnly(CalendarError.ReadOnlyKind.NOT_LOCAL))
        val write =
            CalendarWrite(
                CalendarWrite.Kind.DELETE,
                CalendarQuery.Calendars(calendarId),
                localAccount = state.accountName,
                expectedCount = 1,
            )
        return platform.applyOnce(listOf(write), markStarted) { calendarId }
    }

    private suspend fun row(calendarId: Long): CalendarRow =
        platform
            .rows(CalendarQuery.Calendars(calendarId), CALENDAR_COLUMNS, NOT_DELETED)
            .firstOrNull()
            ?: calendarFailure(CalendarError.NotFound(CalendarError.IdKind.CALENDAR))

    private fun stateAndInfoOf(row: CalendarRow): Pair<CalendarState, CalendarInfo> {
        val local = row.string(Calendars.ACCOUNT_TYPE) == CalendarContract.ACCOUNT_TYPE_LOCAL
        val state =
            CalendarState(
                id = row.long(Calendars._ID) ?: 0L,
                accountName = row.string(Calendars.ACCOUNT_NAME),
                local = local,
                accessLevel = row.int(Calendars.CALENDAR_ACCESS_LEVEL),
                owner = row.string(Calendars.OWNER_ACCOUNT),
                allowedReminders = codesOf(row.string(Calendars.ALLOWED_REMINDERS)),
                allowedAvailability = codesOf(row.string(Calendars.ALLOWED_AVAILABILITY)),
                allowedAttendeeTypes = codesOf(row.string(Calendars.ALLOWED_ATTENDEE_TYPES)),
                maxReminders = row.int(Calendars.MAX_REMINDERS),
            )
        val info =
            CalendarInfo(
                calendarId = state.id,
                displayName = row.string(Calendars.CALENDAR_DISPLAY_NAME),
                accountName = state.accountName,
                accountType = row.string(Calendars.ACCOUNT_TYPE),
                local = local,
                writable = state.writable,
                visible = row.flag(Calendars.VISIBLE),
                primary = row.flag(Calendars.IS_PRIMARY),
                color = row.int(Calendars.CALENDAR_COLOR),
            )
        return state to info
    }

    /** A comma-separated list of codes (`ALLOWED_*`), or null when the calendar sets none. */
    private fun codesOf(text: String?): Set<Int>? =
        text
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
}
