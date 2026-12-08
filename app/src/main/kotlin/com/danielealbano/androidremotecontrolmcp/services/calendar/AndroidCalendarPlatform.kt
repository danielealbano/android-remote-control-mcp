package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.services.contacts.readRows
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * [CalendarPlatform] over the calendar provider, on the IO dispatcher (plan 73). Only the rows of a LOCAL calendar go
 * through the sync-adapter URI (R4); every other write is an app write, so the account's sync adapter uploads it.
 * Exceptions are thrown as they come.
 */
class AndroidCalendarPlatform
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : CalendarPlatform {
        private val resolver: ContentResolver get() = context.contentResolver

        override suspend fun rows(
            query: CalendarQuery,
            projection: List<String>,
            selection: String?,
            sortOrder: String?,
        ): List<CalendarRow> =
            withContext(ioDispatcher) {
                val cursor = resolver.query(uriOf(query), projection.toTypedArray(), selection, null, sortOrder)
                checkNotNull(cursor) { "The calendar provider returned no cursor" }.use(::readRows)
            }

        override suspend fun apply(writes: List<CalendarWrite>): List<Long?> =
            withContext(ioDispatcher) {
                val results = resolver.applyBatch(CalendarContract.AUTHORITY, writes.mapTo(ArrayList(), ::operationOf))
                results.mapIndexed { index, result ->
                    if (writes[index].kind == CalendarWrite.Kind.INSERT) result.uri?.let(ContentUris::parseId) else null
                }
            }
    }

private fun uriOf(query: CalendarQuery): Uri =
    when (query) {
        is CalendarQuery.Calendars -> {
            withId(CalendarContract.Calendars.CONTENT_URI, query.calendarId)
        }

        is CalendarQuery.Events -> {
            withId(CalendarContract.Events.CONTENT_URI, query.eventId)
        }

        is CalendarQuery.Attendees -> {
            withId(CalendarContract.Attendees.CONTENT_URI, query.attendeeId)
        }

        is CalendarQuery.Reminders -> {
            withId(CalendarContract.Reminders.CONTENT_URI, query.reminderId)
        }

        is CalendarQuery.Instances -> {
            instancesUri(CalendarContract.Instances.CONTENT_URI, query.beginMs, query.endMs)
        }

        is CalendarQuery.InstancesSearch -> {
            instancesUri(CalendarContract.Instances.CONTENT_SEARCH_URI, query.beginMs, query.endMs)
                .buildUpon()
                .appendPath(query.text)
                .build()
        }
    }

private fun withId(
    uri: Uri,
    id: Long?,
): Uri = id?.let { ContentUris.withAppendedId(uri, it) } ?: uri

private fun instancesUri(
    base: Uri,
    beginMs: Long,
    endMs: Long,
): Uri =
    base
        .buildUpon()
        .let { ContentUris.appendId(it, beginMs) }
        .let { ContentUris.appendId(it, endMs) }
        .build()

/** R4: a LOCAL calendar's row goes through the sync-adapter URI with its account; anything else as an app write. */
private fun targetUriOf(write: CalendarWrite): Uri {
    val uri = uriOf(write.target)
    val account = write.localAccount ?: return uri
    return uri
        .buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, account)
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()
}

private fun operationOf(write: CalendarWrite): ContentProviderOperation {
    val uri = targetUriOf(write)
    val builder =
        when (write.kind) {
            CalendarWrite.Kind.INSERT -> ContentProviderOperation.newInsert(uri)
            CalendarWrite.Kind.UPDATE -> ContentProviderOperation.newUpdate(uri)
            CalendarWrite.Kind.DELETE -> ContentProviderOperation.newDelete(uri)
            CalendarWrite.Kind.ASSERT -> ContentProviderOperation.newAssertQuery(uri)
        }
    if (write.values.isNotEmpty()) builder.withValues(contentValuesOf(write.values))
    write.backReferences.forEach { (column, index) -> builder.withValueBackReference(column, index) }
    write.selection?.let { builder.withSelection(it, null) }
    write.expectedCount?.let { builder.withExpectedCount(it) }
    return builder.build()
}

private fun contentValuesOf(values: Map<String, Any?>): ContentValues =
    ContentValues().apply {
        values.forEach { (column, value) ->
            when (value) {
                null -> putNull(column)
                is String -> put(column, value)
                is Long -> put(column, value)
                is Int -> put(column, value)
                is Double -> put(column, value)
                else -> throw IllegalArgumentException("Unsupported value type for the column $column")
            }
        }
    }
