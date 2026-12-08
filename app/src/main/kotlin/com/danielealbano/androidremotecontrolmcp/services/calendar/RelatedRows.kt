package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarReminder
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput

/** Where an attendee or reminder row goes: an existing event, or the event inserted at [Inserted.index]. */
internal sealed interface EventRef {
    data class Existing(
        val eventId: Long,
    ) : EventRef

    data class Inserted(
        val index: Int,
    ) : EventRef
}

/** The batch indexes of the attendee and reminder inserts that added an operation's row, in operation order. */
internal data class AddedRows(
    val attendeeIndexes: List<Int>,
    val reminderIndexes: List<Int>,
)

/**
 * The attendees and reminders of [state] after [changes] (plan 73 R11). The removed ids must be rows of [state]
 * ([CalendarError.NotFound] otherwise); an added e-mail already on the event is refused. When the call adds attendees
 * and the event has no row for the calendar owner, an organizer row for it is added, except on a LOCAL calendar.
 */
internal class RelatedRows(
    private val state: EventState,
    private val changes: EventChanges,
) {
    private val keptAttendees: List<CalendarAttendee>
    private val keptReminders: List<CalendarReminder>

    init {
        val attendeeIds = state.attendees.map { it.attendeeId }.toSet()
        if (!attendeeIds.containsAll(changes.removedAttendees)) {
            calendarFailure(CalendarError.NotFound(CalendarError.IdKind.ATTENDEE))
        }
        val reminderIds = state.reminders.map { it.reminderId }.toSet()
        if (!reminderIds.containsAll(changes.removedReminders)) {
            calendarFailure(CalendarError.NotFound(CalendarError.IdKind.REMINDER))
        }
        keptAttendees = state.attendees.filter { it.attendeeId !in changes.removedAttendees }
        keptReminders = state.reminders.filter { it.reminderId !in changes.removedReminders }
        val emails = keptAttendees.mapNotNull { it.email?.lowercase() }.toMutableSet()
        changes.addedAttendees.forEach { added ->
            if (!emails.add(added.value.email.lowercase())) {
                calendarInvalid("${operationPath(added.index)}.email", ALREADY_AN_ATTENDEE)
            }
        }
        changes.checkAllowed(state.calendar, keptReminders.size + changes.addedReminders.size)
    }

    /** The changes on [eventId] itself: the removed rows deleted by id, the added ones inserted. */
    fun inPlace(
        eventId: Long,
        plan: WritePlan,
    ): AddedRows {
        changes.removedAttendees.forEach { plan.add(rowDelete(CalendarQuery.Attendees(it))) }
        changes.removedReminders.forEach { plan.add(rowDelete(CalendarQuery.Reminders(it))) }
        return addRows(EventRef.Existing(eventId), plan)
    }

    /**
     * Every row the copy [event] takes (R10 `this`, a new series, a replacement event): the kept rows of [state] (with
     * the self attendee's status set to [selfStatus] when given), then the added ones.
     */
    fun copy(
        event: EventRef,
        plan: WritePlan,
        selfStatus: Int? = null,
    ): AddedRows {
        val self = state.selfAttendee?.attendeeId
        keptAttendees.forEach { attendee ->
            val status = if (attendee.attendeeId == self && selfStatus != null) selfStatus else attendee.status
            plan.add(attendeeInsert(event, attendee.copy(status = status)))
        }
        keptReminders.forEach { plan.add(reminderInsert(event, ReminderInput(it.minutes, it.method))) }
        return addRows(event, plan)
    }

    private fun addRows(
        event: EventRef,
        plan: WritePlan,
    ): AddedRows {
        val attendees =
            changes.addedAttendees.map {
                val added = it.value
                val row = CalendarAttendee(0, added.name, added.email, ATTENDEE, added.type, NONE)
                plan.add(attendeeInsert(event, row))
            }
        organizerRow()?.let { plan.add(attendeeInsert(event, it)) }
        val reminders = changes.addedReminders.map { plan.add(reminderInsert(event, it.value)) }
        return AddedRows(attendees, reminders)
    }

    /** R11: the organizer row the event gets with its first attendees, when the owner has no row. */
    private fun organizerRow(): CalendarAttendee? =
        organizerOf(
            state.calendar,
            keptAttendees.map { it.email } + changes.addedAttendees.map { it.value.email },
            changes.addedAttendees.isNotEmpty(),
        )

    companion object {
        const val ALREADY_AN_ATTENDEE = "already an attendee"
        private const val ATTENDEE = Attendees.RELATIONSHIP_ATTENDEE
        private const val ORGANIZER = Attendees.RELATIONSHIP_ORGANIZER
        private const val REQUIRED = Attendees.TYPE_REQUIRED
        private const val NONE = Attendees.ATTENDEE_STATUS_NONE
        private const val ACCEPTED = Attendees.ATTENDEE_STATUS_ACCEPTED

        /** R11 on create: the attendees, the organizer row when needed, and the reminders of the event at [index]. */
        fun forNew(
            calendar: CalendarState,
            attendees: List<AttendeeInput>,
            reminders: List<ReminderInput>,
            index: Int,
            plan: WritePlan,
        ) {
            val event = EventRef.Inserted(index)
            attendees.forEach {
                plan.add(attendeeInsert(event, CalendarAttendee(0, it.name, it.email, ATTENDEE, it.type, NONE)))
            }
            organizerOf(calendar, attendees.map { it.email }, attendees.isNotEmpty())?.let {
                plan.add(attendeeInsert(event, it))
            }
            reminders.forEach { plan.add(reminderInsert(event, it)) }
        }

        /**
         * R11: the organizer row for the calendar owner when the event is [adding] attendees and none of [emails] is
         * the owner's (ignoring case); none on a LOCAL calendar, whose owner account is not an e-mail address.
         */
        private fun organizerOf(
            calendar: CalendarState,
            emails: List<String?>,
            adding: Boolean,
        ): CalendarAttendee? {
            val owner = calendar.owner?.takeUnless { calendar.local }
            val needed = adding && owner != null && emails.none { it.equals(owner, ignoreCase = true) }
            return if (needed) CalendarAttendee(0, null, owner, ORGANIZER, REQUIRED, ACCEPTED) else null
        }
    }
}

private fun rowDelete(target: CalendarQuery) = CalendarWrite(CalendarWrite.Kind.DELETE, target, expectedCount = 1)

private fun attendeeInsert(
    event: EventRef,
    attendee: CalendarAttendee,
): CalendarWrite =
    relatedInsert(
        CalendarQuery.Attendees(),
        event,
        Attendees.EVENT_ID,
        mapOf(
            Attendees.ATTENDEE_NAME to attendee.name,
            Attendees.ATTENDEE_EMAIL to attendee.email,
            Attendees.ATTENDEE_RELATIONSHIP to attendee.relationship,
            Attendees.ATTENDEE_TYPE to attendee.type,
            Attendees.ATTENDEE_STATUS to attendee.status,
        ),
    )

private fun reminderInsert(
    event: EventRef,
    reminder: ReminderInput,
): CalendarWrite =
    relatedInsert(
        CalendarQuery.Reminders(),
        event,
        Reminders.EVENT_ID,
        mapOf(Reminders.MINUTES to reminder.minutes, Reminders.METHOD to reminder.method),
    )

private fun relatedInsert(
    target: CalendarQuery,
    event: EventRef,
    eventColumn: String,
    values: Map<String, Any?>,
): CalendarWrite =
    when (event) {
        is EventRef.Existing -> {
            CalendarWrite(CalendarWrite.Kind.INSERT, target, values + (eventColumn to event.eventId))
        }

        is EventRef.Inserted -> {
            CalendarWrite(CalendarWrite.Kind.INSERT, target, values, backReferences = mapOf(eventColumn to event.index))
        }
    }
