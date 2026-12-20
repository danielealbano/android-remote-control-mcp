package com.danielealbano.androidremotecontrolmcp.services.calendar

/** One provider row: column name to value (a `Long`, `Double`, `String` or null; blobs are never read). */
typealias CalendarRow = Map<String, Any?>

/** What a provider query or write targets, so the calendar logic never builds a URI. */
sealed interface CalendarQuery {
    /** `Calendars.CONTENT_URI`, or `Calendars.CONTENT_URI/<calendarId>`. */
    data class Calendars(
        val calendarId: Long? = null,
    ) : CalendarQuery

    /** `Events.CONTENT_URI`, or `Events.CONTENT_URI/<eventId>`, which updates and deletes MUST use. */
    data class Events(
        val eventId: Long? = null,
    ) : CalendarQuery

    /** `Instances.CONTENT_URI/<beginMs>/<endMs>` (read only). */
    data class Instances(
        val beginMs: Long,
        val endMs: Long,
    ) : CalendarQuery

    /** `Instances.CONTENT_SEARCH_URI/<beginMs>/<endMs>/<text>`, [text] going through `Uri.encode` (read only). */
    data class InstancesSearch(
        val beginMs: Long,
        val endMs: Long,
        val text: String,
    ) : CalendarQuery

    /** `Attendees.CONTENT_URI`, or `Attendees.CONTENT_URI/<attendeeId>`. */
    data class Attendees(
        val attendeeId: Long? = null,
    ) : CalendarQuery

    /** `Reminders.CONTENT_URI`, or `Reminders.CONTENT_URI/<reminderId>`. */
    data class Reminders(
        val reminderId: Long? = null,
    ) : CalendarQuery
}

/**
 * One operation of a batch on [target]. [localAccount] is set only for the rows of a LOCAL calendar, which go through
 * the sync-adapter URI with that `account_name` and `account_type` LOCAL. For an assert, [values] are the values the
 * row must still hold and [selection] a literal condition. [backReferences] maps a column to the index of an earlier
 * insert whose id it takes; [expectedCount] is the number of rows an update, delete or assert must touch (null: any).
 */
data class CalendarWrite(
    val kind: Kind,
    val target: CalendarQuery,
    val values: Map<String, Any?> = emptyMap(),
    val localAccount: String? = null,
    val selection: String? = null,
    val backReferences: Map<String, Int> = emptyMap(),
    val expectedCount: Int? = null,
) {
    enum class Kind { INSERT, UPDATE, DELETE, ASSERT }
}

/**
 * The only door from the calendar logic to Android (`ContentResolver`). It returns plain Kotlin data and throws the raw
 * platform exceptions. Selections are literal: the seam takes no selection arguments.
 */
interface CalendarPlatform {
    suspend fun rows(
        query: CalendarQuery,
        projection: List<String>,
        selection: String? = null,
        sortOrder: String? = null,
    ): List<CalendarRow>

    /** Applies [writes] as ONE `applyBatch`; returns, by index, the id each insert created (null for the others). */
    suspend fun apply(writes: List<CalendarWrite>): List<Long?>
}
