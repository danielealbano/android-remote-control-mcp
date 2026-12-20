package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.provider.ContactsContract
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import javax.inject.Inject

private const val TAG = "MCP:ContactsPlatform"
private const val SYNC_ADAPTER_ACTION = "android.content.SyncAdapter"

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
