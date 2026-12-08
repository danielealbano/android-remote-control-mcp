package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import java.time.OffsetDateTime

/** The id the fake gives the insert at index `i` of a batch: `CALENDAR_INSERTED_ID_BASE + i`. */
internal const val CALENDAR_INSERTED_ID_BASE = 900L

internal const val OWNER = "Me@Example.com"
internal const val ZURICH = "Europe/Zurich"
internal const val HOUR_MS = 3_600_000L
internal const val DAY_MS = 86_400_000L

/** One query the fake received. */
internal class FakeCalendarQuery(
    val target: CalendarQuery,
    val projection: List<String>,
    val selection: String?,
    val sortOrder: String?,
)

internal fun ms(text: String): Long = OffsetDateTime.parse(text).toInstant().toEpochMilli()

/** The failure [block] throws, as [T]. */
internal suspend inline fun <reified T : Throwable> failureOf(block: suspend () -> Any?): T =
    assertInstanceOf(T::class.java, runCatching { block() }.exceptionOrNull())

/** The [CalendarError.Invalid] [block] throws, as `<path>: <rule>`. */
internal suspend fun invalidOf(block: suspend () -> Any?): String {
    val error = failureOf<CalendarError.Invalid>(block)
    return "${error.path}: ${error.rule}"
}

internal fun calendarRow(
    id: Long = 1,
    local: Boolean = false,
    access: Long? = Calendars.CAL_ACCESS_OWNER.toLong(),
    owner: String? = OWNER,
    visible: Long = 1,
    allowedReminders: String? = null,
    maxReminders: Long? = null,
): CalendarRow =
    mapOf(
        Calendars._ID to id,
        Calendars.CALENDAR_DISPLAY_NAME to "Calendar $id",
        Calendars.ACCOUNT_NAME to if (local) "Phone" else "me@example.com",
        Calendars.ACCOUNT_TYPE to if (local) CalendarContract.ACCOUNT_TYPE_LOCAL else "com.google",
        Calendars.CALENDAR_ACCESS_LEVEL to access,
        Calendars.VISIBLE to visible,
        Calendars.IS_PRIMARY to 1L,
        Calendars.CALENDAR_COLOR to -16744448L,
        Calendars.OWNER_ACCOUNT to owner,
        Calendars.ALLOWED_REMINDERS to allowedReminders,
        Calendars.MAX_REMINDERS to maxReminders,
    )

/** An event row; a series when [rrule] or [rdate] is set (then [duration], else [dtend]). */
internal fun eventRow(
    id: Long,
    dtstart: Long,
    calendarId: Long = 1,
    dtend: Long? = null,
    duration: String? = null,
    rrule: String? = null,
    rdate: String? = null,
    exdate: String? = null,
    syncId: String? = null,
    originalId: Long? = null,
    originalSyncId: String? = null,
    originalInstanceTime: Long? = null,
    status: Long? = Events.STATUS_CONFIRMED.toLong(),
    lastDate: Long? = null,
    allDay: Long = 0,
    zone: String = ZURICH,
    deleted: Long = 0,
): CalendarRow =
    mapOf(
        Events._ID to id,
        Events.CALENDAR_ID to calendarId,
        Events.TITLE to "Standup",
        Events.DESCRIPTION to "Notes",
        Events.EVENT_LOCATION to "Room 1",
        Events.EVENT_TIMEZONE to zone,
        Events.ALL_DAY to allDay,
        Events.HAS_ATTENDEE_DATA to 1L,
        Events.ORGANIZER to OWNER,
        Events.AVAILABILITY to 0L,
        Events.ACCESS_LEVEL to 0L,
        Events.DTSTART to dtstart,
        Events.DTEND to dtend,
        Events.DURATION to duration,
        Events.RRULE to rrule,
        Events.RDATE to rdate,
        Events.EXDATE to exdate,
        Events._SYNC_ID to syncId,
        Events.ORIGINAL_ID to originalId,
        Events.ORIGINAL_SYNC_ID to originalSyncId,
        Events.ORIGINAL_INSTANCE_TIME to originalInstanceTime,
        Events.STATUS to status,
        Events.LAST_DATE to lastDate,
        Events.DELETED to deleted,
    )

internal fun attendeeRow(
    id: Long,
    eventId: Long,
    email: String,
    status: Long = Attendees.ATTENDEE_STATUS_ACCEPTED.toLong(),
    relationship: Long = Attendees.RELATIONSHIP_ATTENDEE.toLong(),
): CalendarRow =
    mapOf(
        Attendees._ID to id,
        Attendees.EVENT_ID to eventId,
        Attendees.ATTENDEE_NAME to "Name $id",
        Attendees.ATTENDEE_EMAIL to email,
        Attendees.ATTENDEE_RELATIONSHIP to relationship,
        Attendees.ATTENDEE_TYPE to Attendees.TYPE_REQUIRED.toLong(),
        Attendees.ATTENDEE_STATUS to status,
    )

internal fun reminderRow(
    id: Long,
    eventId: Long,
    minutes: Long = 10,
): CalendarRow =
    mapOf(
        Reminders._ID to id,
        Reminders.EVENT_ID to eventId,
        Reminders.MINUTES to minutes,
        Reminders.METHOD to Reminders.METHOD_ALERT.toLong(),
    )

/** The R10 `this` columns a copy of an [eventRow] of [calendarId] takes, as the row holds them. */
internal fun copiedRowValues(calendarId: Long = 1): Map<String, Any?> =
    mapOf(
        Events.CALENDAR_ID to calendarId,
        Events.TITLE to "Standup",
        Events.DESCRIPTION to "Notes",
        Events.EVENT_LOCATION to "Room 1",
        Events.AVAILABILITY to 0L,
        Events.ACCESS_LEVEL to 0L,
        Events.EVENT_TIMEZONE to ZURICH,
        Events.ALL_DAY to 0L,
        Events.HAS_ATTENDEE_DATA to 1L,
        Events.ORGANIZER to OWNER,
    )

/** The insert of an attendee row for [event]. */
internal fun attendeeWrite(
    event: EventRef,
    email: String?,
    name: String?,
    relationship: Int = Attendees.RELATIONSHIP_ATTENDEE,
    status: Int = Attendees.ATTENDEE_STATUS_NONE,
    type: Int = Attendees.TYPE_REQUIRED,
): CalendarWrite =
    CalendarWrite(
        CalendarWrite.Kind.INSERT,
        CalendarQuery.Attendees(),
        mapOf(
            Attendees.ATTENDEE_NAME to name,
            Attendees.ATTENDEE_EMAIL to email,
            Attendees.ATTENDEE_RELATIONSHIP to relationship,
            Attendees.ATTENDEE_TYPE to type,
            Attendees.ATTENDEE_STATUS to status,
        ),
    ).linkedTo(event, Attendees.EVENT_ID)

/** The insert of a reminder row for [event]. */
internal fun reminderWrite(
    event: EventRef,
    minutes: Int,
    method: Int = Reminders.METHOD_ALERT,
): CalendarWrite =
    CalendarWrite(
        CalendarWrite.Kind.INSERT,
        CalendarQuery.Reminders(),
        mapOf(Reminders.MINUTES to minutes, Reminders.METHOD to method),
    ).linkedTo(event, Reminders.EVENT_ID)

private fun CalendarWrite.linkedTo(
    event: EventRef,
    column: String,
): CalendarWrite =
    when (event) {
        is EventRef.Existing -> copy(values = values + (column to event.eventId))
        is EventRef.Inserted -> copy(backReferences = mapOf(column to event.index))
    }

/** Every update and delete of the batches applied targets one row by id, expecting one row; no sync-adapter call. */
internal fun FakeCalendarPlatform.assertIdTargetsOnly() {
    applied.flatten().forEach { write ->
        assertNull(write.localAccount)
        if (write.kind == CalendarWrite.Kind.UPDATE || write.kind == CalendarWrite.Kind.DELETE) {
            val id =
                when (val target = write.target) {
                    is CalendarQuery.Events -> target.eventId
                    is CalendarQuery.Attendees -> target.attendeeId
                    is CalendarQuery.Reminders -> target.reminderId
                    else -> null
                }
            assertNotNull(id, write.toString())
            assertEquals(1, write.expectedCount)
            assertNull(write.selection)
        }
    }
}

/**
 * A [CalendarPlatform] answering queries from rules (the last matching rule answers; no rule: no rows) and recording
 * every query and batch. Inserts get the ids `CALENDAR_INSERTED_ID_BASE + index`.
 */
internal class FakeCalendarPlatform : CalendarPlatform {
    private val rules = mutableListOf<Pair<(FakeCalendarQuery) -> Boolean, (FakeCalendarQuery) -> List<CalendarRow>>>()

    val queries = mutableListOf<FakeCalendarQuery>()
    val applied = mutableListOf<List<CalendarWrite>>()
    var rowsFailure: Throwable? = null
    var applyFailure: Throwable? = null

    /** Answers the queries matching [target] (and whose selection is [selection], when given) with [rows]. */
    fun on(
        target: (CalendarQuery) -> Boolean,
        selection: String? = null,
        rows: (FakeCalendarQuery) -> List<CalendarRow>,
    ) {
        rules += { query: FakeCalendarQuery ->
            target(query.target) && (selection == null || query.selection == selection)
        } to rows
    }

    /** The calendar [row] at `calendars/<id>` and in the listing. */
    fun calendar(row: CalendarRow) {
        val id = row[Calendars._ID]
        on({ it is CalendarQuery.Calendars && (it.calendarId == null || it.calendarId == id) }) { listOf(row) }
    }

    /** The event [row] at `events/<id>`, with its [attendees] and [reminders]. */
    fun event(
        row: CalendarRow,
        attendees: List<CalendarRow> = emptyList(),
        reminders: List<CalendarRow> = emptyList(),
    ) {
        val id = row[Events._ID] as Long
        on({ it == CalendarQuery.Events(id) }) { listOf(row) }
        on({ it == CalendarQuery.Attendees() }, "${Attendees.EVENT_ID}=$id") { attendees }
        on({ it == CalendarQuery.Reminders() }, "${Reminders.EVENT_ID}=$id") { reminders }
    }

    /** The occurrences of [seriesId] that Instances has, as (begin, end). */
    fun occurrences(
        seriesId: Long,
        spans: List<Pair<Long, Long>>,
    ) {
        spans.forEach { (begin, end) ->
            val selection = "${Instances.EVENT_ID}=$seriesId AND ${Instances.BEGIN}=$begin"
            on({ it == CalendarQuery.Instances(begin, begin) }, selection) {
                listOf(mapOf(Instances.BEGIN to begin, Instances.END to end))
            }
        }
    }

    /** The exceptions of [seriesId] (found by `original_id`). */
    fun exceptions(
        seriesId: Long,
        rows: List<CalendarRow>,
    ) {
        on({ it == CalendarQuery.Events() }, "${Events.ORIGINAL_ID}=$seriesId AND ${Events.DELETED}=0") { rows }
    }

    override suspend fun rows(
        query: CalendarQuery,
        projection: List<String>,
        selection: String?,
        sortOrder: String?,
    ): List<CalendarRow> {
        val received = FakeCalendarQuery(query, projection, selection, sortOrder)
        queries += received
        rowsFailure?.let { throw it }
        return rules
            .lastOrNull { it.first(received) }
            ?.second
            ?.invoke(received)
            .orEmpty()
    }

    override suspend fun apply(writes: List<CalendarWrite>): List<Long?> {
        applied += writes
        applyFailure?.let { throw it }
        return writes.mapIndexed { index, write ->
            if (write.kind == CalendarWrite.Kind.INSERT) CALENDAR_INSERTED_ID_BASE + index else null
        }
    }
}

/** The calendar logic wired over a [FakeCalendarPlatform], as `CalendarManagerImpl` wires it. */
internal class CalendarLogic(
    val platform: FakeCalendarPlatform = FakeCalendarPlatform(),
) {
    val calendars = CalendarList(platform)
    val reader = EventReader(platform, calendars)
    val search = EventSearch(platform)
    val writer = EventWriter(platform, calendars)
    val scopes = EventScopes(reader)
    val series = SeriesPlans(reader)
    val updates = EventUpdatePlanner(platform, reader, scopes, series)
    val deletes = EventDeletes(platform, reader, scopes, series)
    val responses = EventResponses(platform, reader, scopes)

    /** The single batch applied. */
    val batch: List<CalendarWrite> get() = platform.applied.single()
}
