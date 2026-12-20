package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events
import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput

/** The path of operation [index] (R15). */
internal fun operationPath(index: Int): String = "operations[$index]"

/**
 * The operations of one `update_calendar_event` call, by kind, each with its index for error paths (plan 73). A second
 * `set_*` of one kind, or an id removed twice, is refused as a repeat.
 */
internal class EventChanges(
    operations: List<EventOperation>,
) {
    private val indexed = operations.withIndex().toList()

    val time: IndexedValue<EventTimeInput>? =
        single<EventOperation.SetTime>()?.let { IndexedValue(it.index, it.value.time) }
    val recurrence: IndexedValue<EventOperation.SetRecurrence>? = single()
    val addedAttendees: List<IndexedValue<AttendeeInput>> =
        all<EventOperation.AddAttendee>().map { IndexedValue(it.index, it.value.attendee) }
    val removedAttendees: Set<Long> =
        removedIds(all<EventOperation.RemoveAttendee>().map { it.index to it.value.attendeeId })
    val addedReminders: List<IndexedValue<ReminderInput>> =
        all<EventOperation.AddReminder>().map { IndexedValue(it.index, it.value.reminder) }
    val removedReminders: Set<Long> =
        removedIds(all<EventOperation.RemoveReminder>().map { it.index to it.value.reminderId })

    /** The `TITLE`, `DESCRIPTION`, `EVENT_LOCATION`, `AVAILABILITY` and `ACCESS_LEVEL` set (empty text clears). */
    val scalarValues: Map<String, Any?> =
        buildMap {
            single<EventOperation.SetTitle>()?.let { put(Events.TITLE, it.value.title) }
            single<EventOperation.SetDescription>()?.let { put(Events.DESCRIPTION, it.value.text.ifEmpty { null }) }
            single<EventOperation.SetLocation>()?.let { put(Events.EVENT_LOCATION, it.value.text.ifEmpty { null }) }
            single<EventOperation.SetAvailability>()?.let { put(Events.AVAILABILITY, it.value.availability) }
            single<EventOperation.SetAccess>()?.let { put(Events.ACCESS_LEVEL, it.value.access) }
        }

    /** R11: the availability, attendee types and reminder methods against what [calendar] allows. */
    fun checkAllowed(
        calendar: CalendarState,
        reminderCount: Int,
    ) {
        single<EventOperation.SetAvailability>()?.let {
            val path = "${operationPath(it.index)}.availability"
            requireAllowed(calendar.allowedAvailability, it.value.availability, path)
        }
        addedAttendees.forEach {
            requireAllowed(calendar.allowedAttendeeTypes, it.value.type, "${operationPath(it.index)}.type")
        }
        addedReminders.forEach {
            requireAllowed(calendar.allowedReminders, it.value.method, "${operationPath(it.index)}.method")
        }
        val max = calendar.maxReminders
        if (max != null && reminderCount > max && addedReminders.isNotEmpty()) {
            calendarInvalid(operationPath(addedReminders.last().index), NOT_ALLOWED)
        }
    }

    private inline fun <reified T : EventOperation> all(): List<IndexedValue<T>> =
        indexed.mapNotNull { (index, operation) -> (operation as? T)?.let { IndexedValue(index, it) } }

    private inline fun <reified T : EventOperation> single(): IndexedValue<T>? {
        val found = all<T>()
        found.drop(1).firstOrNull()?.let { calendarInvalid(operationPath(it.index), REPEATS) }
        return found.firstOrNull()
    }

    private fun removedIds(removals: List<Pair<Int, Long>>): Set<Long> {
        val seen = mutableSetOf<Long>()
        removals.forEach { (index, id) -> if (!seen.add(id)) calendarInvalid(operationPath(index), REPEATS) }
        return seen
    }

    companion object {
        const val REPEATS = "repeats an earlier operation"
        const val NOT_ALLOWED = "not allowed by this calendar"

        /** R11: [code] must be among [allowed] when the calendar sets them. */
        fun requireAllowed(
            allowed: Set<Int>?,
            code: Int,
            path: String,
        ) {
            if (allowed != null && code !in allowed) calendarInvalid(path, NOT_ALLOWED)
        }
    }
}
