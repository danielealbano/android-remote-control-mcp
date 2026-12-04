package com.danielealbano.androidremotecontrolmcp.services.calls

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.CallLog.Calls
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.services.contacts.long
import com.danielealbano.androidremotecontrolmcp.services.contacts.readRows
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

private val PROJECTION =
    arrayOf(
        Calls._ID,
        Calls.NUMBER,
        Calls.NUMBER_PRESENTATION,
        Calls.TYPE,
        Calls.DATE,
        Calls.DURATION,
        Calls.PHONE_ACCOUNT_ID,
        Calls.PHONE_ACCOUNT_COMPONENT_NAME,
    )
private const val SEARCH_ORDER = "${Calls.DATE} DESC, ${Calls._ID} DESC"
private const val ID_ORDER = "${Calls._ID} DESC"

/**
 * [CallLogPlatform] over the call log provider, on the IO dispatcher. The provider ignores `QUERY_ARG_LIMIT` but honors
 * the `limit` and `offset` URI parameters; its filter URI matches a number loosely (local, E.164 and spaced forms).
 */
class AndroidCallLogPlatform
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : CallLogPlatform {
        private val resolver: ContentResolver get() = context.contentResolver

        override suspend fun rows(
            number: String?,
            selection: String?,
            selectionArgs: List<String>,
            limit: Int,
            offset: Int,
        ): List<CallLogRow> =
            withContext(ioDispatcher) {
                val uri =
                    uriOf(number)
                        .buildUpon()
                        .appendQueryParameter(Calls.LIMIT_PARAM_KEY, limit.toString())
                        .appendQueryParameter(Calls.OFFSET_PARAM_KEY, offset.toString())
                        .build()
                query(uri, selection, selectionArgs, SEARCH_ORDER)
            }

        override suspend fun latestId(): Long =
            withContext(ioDispatcher) {
                query(firstOf(Calls.CONTENT_URI), null, emptyList(), ID_ORDER).firstOrNull()?.long(Calls._ID) ?: 0L
            }

        override suspend fun rowAfter(
            number: String?,
            afterId: Long,
        ): CallLogRow? =
            withContext(ioDispatcher) {
                query(firstOf(uriOf(number)), "${Calls._ID} > ?", listOf(afterId.toString()), ID_ORDER).firstOrNull()
            }

        private fun query(
            uri: Uri,
            selection: String?,
            selectionArgs: List<String>,
            sortOrder: String,
        ): List<CallLogRow> {
            val cursor = resolver.query(uri, PROJECTION, selection, selectionArgs.toTypedArray(), sortOrder)
            return checkNotNull(cursor) { "The call log provider returned no cursor" }.use(::readRows)
        }

        private fun uriOf(number: String?): Uri =
            if (number == null) {
                Calls.CONTENT_URI
            } else {
                Uri.withAppendedPath(Calls.CONTENT_FILTER_URI, Uri.encode(number))
            }

        private fun firstOf(uri: Uri): Uri = uri.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY, "1").build()
    }
