package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import org.xmlpull.v1.XmlPullParser

private const val ROOT_DEPTH = 1
private const val CHILD_DEPTH = 2

// Used by AndroidContactsPlatform only: query URIs, cursor rows, batch operations and contacts XML

internal fun uriOf(query: ContactsQuery): Uri =
    when (query) {
        is ContactsQuery.Contacts -> {
            query.contactId?.let { ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, it) }
                ?: ContactsContract.Contacts.CONTENT_URI
        }

        is ContactsQuery.Filter -> {
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query.text))
        }

        is ContactsQuery.PhoneLookup -> {
            Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(query.text))
        }

        ContactsQuery.Data -> {
            ContactsContract.Data.CONTENT_URI
        }

        ContactsQuery.RawContactsEntity -> {
            ContactsContract.RawContactsEntity.CONTENT_URI
        }

        ContactsQuery.RawContacts -> {
            ContactsContract.RawContacts.CONTENT_URI
        }

        ContactsQuery.Groups -> {
            ContactsContract.Groups.CONTENT_URI
        }

        ContactsQuery.GroupsSummary -> {
            ContactsContract.Groups.CONTENT_SUMMARY_URI
        }
    }

internal fun readRows(cursor: Cursor): List<ContactRow> {
    val names = cursor.columnNames
    val rows = ArrayList<ContactRow>(cursor.count)
    while (cursor.moveToNext()) {
        rows += names.indices.associate { index -> names[index] to valueAt(cursor, index) }
    }
    return rows
}

private fun valueAt(
    cursor: Cursor,
    index: Int,
): Any? =
    when (cursor.getType(index)) {
        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)

        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)

        Cursor.FIELD_TYPE_STRING -> cursor.getString(index)

        // Null, and blobs, which the contacts logic never reads
        else -> null
    }

internal fun operationOf(write: ContactWrite): ContentProviderOperation {
    val uri =
        when (val target = write.target) {
            is ContactWriteTarget.Table -> uriOf(target.query)
            ContactWriteTarget.AggregationExceptions -> ContactsContract.AggregationExceptions.CONTENT_URI
        }
    val builder =
        when (write.kind) {
            ContactWrite.Kind.INSERT -> ContentProviderOperation.newInsert(uri)
            ContactWrite.Kind.UPDATE -> ContentProviderOperation.newUpdate(uri)
            ContactWrite.Kind.DELETE -> ContentProviderOperation.newDelete(uri)
            ContactWrite.Kind.ASSERT -> ContentProviderOperation.newAssertQuery(uri)
        }
    if (write.values.isNotEmpty()) builder.withValues(contentValuesOf(write.values))
    write.backReferences.forEach { (column, index) -> builder.withValueBackReference(column, index) }
    write.selection?.let { builder.withSelection(it, write.selectionArgs.toTypedArray()) }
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
                else -> throw IllegalArgumentException("Unsupported value type for the column $column")
            }
        }
    }

/** The root tag and the tags right under it, reading the whole document; null without a root tag. */
internal fun parseContactsXml(parser: XmlPullParser): ContactsXml? {
    var root: String? = null
    val children = mutableListOf<String>()
    var event = parser.next()
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG && parser.depth == ROOT_DEPTH) root = parser.name
        if (event == XmlPullParser.START_TAG && parser.depth == CHILD_DEPTH) children += parser.name
        event = parser.next()
    }
    return root?.let { ContactsXml(it, children) }
}
