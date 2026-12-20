package com.danielealbano.androidremotecontrolmcp.services.sms

import android.annotation.SuppressLint
import android.content.Context
import android.database.Cursor
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal data class SmsFilter(
    val id: Long? = null,
    val number: String? = null,
    val mailbox: Int? = null,
    val unreadOnly: Boolean = false,
    val from: Long? = null,
    val to: Long? = null,
) {
    /** Only constants reach SQL. Even an alphanumeric sender is bound as a selection argument. */
    fun conditions(): List<Pair<String, String>> =
        buildList {
            id?.let { add("${Sms._ID} = ?" to it.toString()) }
            number?.let { add("${Sms.ADDRESS} = ?" to it) }
            mailbox?.let { add("${Sms.TYPE} = ?" to it.toString()) }
            if (unreadOnly) add("${Sms.READ} = ?" to "0")
            from?.let { add("${Sms.DATE} >= ?" to it.toString()) }
            to?.let { add("${Sms.DATE} < ?" to it.toString()) }
        }
}

internal data class SmsRow(
    val id: Long,
    val number: String?,
    val date: Long,
    val type: Int,
    val read: Boolean,
    val subscriptionId: Int?,
    val body: String?,
)

/** All provider and telephony calls are made off the main thread. Device exceptions must not reach SDK logs. */
class SmsProvider
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val io: CoroutineDispatcher,
    ) {
        /** A list query never loads the body. Fetch one lookahead row for pagination. */
        internal suspend fun query(
            filter: SmsFilter,
            limit: Int,
            offset: Int,
        ): List<SmsRow> =
            withContext(io) {
                if (!SmsPermissions.status(context).read) throw McpToolException.PermissionDenied("READ_SMS required")
                val clauses = filter.conditions()
                val projection = if (filter.id == null) METADATA else METADATA + Sms.BODY
                guarded("Could not read SMS") {
                    context.contentResolver
                        .query(
                            Sms.CONTENT_URI,
                            projection,
                            clauses.joinToString(" AND ") { it.first }.ifEmpty { null },
                            clauses.map { it.second }.toTypedArray().takeIf { it.isNotEmpty() },
                            "${Sms.DATE} DESC, ${Sms._ID} DESC",
                        )?.use { cursor -> cursor.rows(limit, offset) }
                        ?: throw McpToolException.ActionFailed("SMS provider unavailable")
                }
            }

        private fun Cursor.rows(
            limit: Int,
            offset: Int,
        ): List<SmsRow> {
            val result = mutableListOf<SmsRow>()
            if (!moveToPosition(offset)) return result
            do {
                val sub = getColumnIndexOrThrow(Sms.SUBSCRIPTION_ID)
                val body = getColumnIndex(Sms.BODY)
                result.add(
                    SmsRow(
                        id = getLong(getColumnIndexOrThrow(Sms._ID)),
                        number = getString(getColumnIndexOrThrow(Sms.ADDRESS)),
                        date = getLong(getColumnIndexOrThrow(Sms.DATE)),
                        type = getInt(getColumnIndexOrThrow(Sms.TYPE)),
                        read = getInt(getColumnIndexOrThrow(Sms.READ)) != 0,
                        subscriptionId = if (isNull(sub)) null else getInt(sub).takeIf { it >= 0 },
                        body = if (body >= 0) getString(body) else null,
                    ),
                )
            } while (result.size <= limit && moveToNext())
            return result
        }

        @SuppressLint("MissingPermission") // SEND_SMS checked immediately before using SmsManager.
        internal suspend fun send(
            number: String,
            body: String,
            subscriptionId: Int?,
            markStarted: () -> Boolean,
        ): Int =
            withContext(io) {
                if (!SmsPermissions.status(context).send) throw McpToolException.PermissionDenied("SEND_SMS required")
                guarded("Android could not submit the SMS. Check the phone before trying again.") {
                    val sub = subscriptionId ?: SubscriptionManager.getDefaultSmsSubscriptionId()
                    if (!SubscriptionManager.isValidSubscriptionId(sub)) {
                        throw McpToolException.ActionFailed("No default SMS subscription. Specify subscription_id.")
                    }
                    val manager =
                        context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(sub)
                            ?: throw McpToolException.ActionFailed("SMS is unavailable on this device")
                    val parts = manager.divideMessage(body)
                    if (parts.isEmpty()) throw McpToolException.ActionFailed("Cannot split this SMS")
                    if (!markStarted()) throw CancellationException("Cancelled before SMS submission")
                    if (parts.size == 1) {
                        manager.sendTextMessage(number, null, body, null, null)
                    } else {
                        manager.sendMultipartTextMessage(number, null, parts, null, null)
                    }
                    parts.size
                }
            }

        private inline fun <T> guarded(
            failure: String,
            block: () -> T,
        ): T =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: McpToolException) {
                throw e
            } catch (_: SecurityException) {
                throw McpToolException.PermissionDenied("SMS access denied")
            } catch (_: RuntimeException) {
                throw McpToolException.ActionFailed(failure)
            }

        private companion object {
            val METADATA = arrayOf(Sms._ID, Sms.ADDRESS, Sms.DATE, Sms.TYPE, Sms.READ, Sms.SUBSCRIPTION_ID)
        }
    }
