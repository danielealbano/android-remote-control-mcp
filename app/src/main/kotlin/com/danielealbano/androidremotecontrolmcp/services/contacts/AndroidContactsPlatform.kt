package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import javax.inject.Inject

private const val TAG = "MCP:ContactsPlatform"
private const val SYNC_ADAPTER_ACTION = "android.content.SyncAdapter"
private const val ROOT_DEPTH = 1
private const val CHILD_DEPTH = 2

// The order the stock Contacts app looks them up in
private val CONTACTS_METADATA_NAMES =
    listOf("android.provider.ALTERNATE_CONTACTS_STRUCTURE", "android.provider.CONTACTS_STRUCTURE")

/**
 * [ContactsPlatform] over the contacts provider, `AccountManager` and `PackageManager`, on the IO dispatcher. Writes
 * never set `CALLER_IS_SYNCADAPTER`, so each account's sync adapter uploads them. Exceptions are thrown as they come,
 * except a photo or contacts XML that cannot be read, which is logged by exception class and read as missing.
 */
class AndroidContactsPlatform
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ContactsPlatform {
        private val resolver: ContentResolver get() = context.contentResolver

        override suspend fun rows(
            query: ContactsQuery,
            projection: List<String>,
            selection: String?,
            selectionArgs: List<String>,
            sortOrder: String?,
        ): List<ContactRow> =
            withContext(ioDispatcher) {
                val cursor =
                    resolver.query(
                        uriOf(query),
                        projection.toTypedArray(),
                        selection,
                        selectionArgs.toTypedArray(),
                        sortOrder,
                    )
                checkNotNull(cursor) { "The contacts provider returned no cursor" }.use(::readRows)
            }

        override suspend fun apply(writes: List<ContactWrite>): List<Long?> =
            withContext(ioDispatcher) {
                val results = resolver.applyBatch(ContactsContract.AUTHORITY, writes.mapTo(ArrayList(), ::operationOf))
                results.mapIndexed { index, result ->
                    if (writes[index].kind == ContactWrite.Kind.INSERT) result.uri?.let(ContentUris::parseId) else null
                }
            }

        override suspend fun accounts(): List<AccountKey> =
            withContext(ioDispatcher) { AccountManager.get(context).accounts.map { AccountKey(it.type, it.name) } }

        override suspend fun authenticators(): List<AccountAuthenticator> =
            withContext(ioDispatcher) {
                AccountManager.get(context).authenticatorTypes.map { AccountAuthenticator(it.type, it.packageName) }
            }

        override suspend fun contactsSyncAccountTypes(): Set<String> =
            withContext(ioDispatcher) {
                ContentResolver
                    .getSyncAdapterTypes()
                    .filter { it.authority == ContactsContract.AUTHORITY }
                    .mapTo(HashSet()) { it.accountType }
            }

        override suspend fun localAccount(): AccountKey =
            withContext(ioDispatcher) {
                AccountKey(
                    ContactsContract.RawContacts.getLocalAccountType(context),
                    ContactsContract.RawContacts.getLocalAccountName(context),
                )
            }

        override suspend fun openPhoto(contactId: Long): ByteArray? =
            withContext(ioDispatcher) {
                val contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                try {
                    ContactsContract.Contacts
                        .openContactPhotoInputStream(resolver, contactUri, true)
                        ?.use { it.readBytes() }
                } catch (e: IOException) {
                    // FileNotFoundException included
                    Log.w(TAG, "A contact photo could not be read: ${e.javaClass.simpleName}")
                    null
                }
            }

        override suspend fun contactsXmlCandidates(packageName: String): List<ContactsXml?> =
            withContext(ioDispatcher) {
                val packageManager = context.packageManager
                val syncAdapters = Intent(SYNC_ADAPTER_ACTION).setPackage(packageName)
                packageManager
                    .queryIntentServices(syncAdapters, PackageManager.GET_META_DATA)
                    .mapNotNull { it.serviceInfo }
                    .flatMap { service ->
                        CONTACTS_METADATA_NAMES.map { name -> readContactsXml(service, packageManager, name) }
                    }
            }

        private fun readContactsXml(
            service: ServiceInfo,
            packageManager: PackageManager,
            metadataName: String,
        ): ContactsXml? =
            try {
                service.loadXmlMetaData(packageManager, metadataName)?.use(::parseContactsXml)
            } catch (e: XmlPullParserException) {
                Log.w(TAG, "A contacts XML could not be parsed: ${e.javaClass.simpleName}")
                null
            } catch (e: IOException) {
                Log.w(TAG, "A contacts XML could not be read: ${e.javaClass.simpleName}")
                null
            }
    }

private fun uriOf(query: ContactsQuery): Uri =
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

private fun readRows(cursor: Cursor): List<ContactRow> {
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

private fun operationOf(write: ContactWrite): ContentProviderOperation {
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
private fun parseContactsXml(parser: XmlPullParser): ContactsXml? {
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
