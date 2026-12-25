package com.danielealbano.androidremotecontrolmcp.services.sms

import android.Manifest
import android.content.Context
import android.database.Cursor
import android.provider.Telephony.Sms
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresPermission
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject

class AndroidSmsPlatform
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : SmsPlatform {
        override fun isGranted(): Boolean = SmsPermissions.isGranted(context)

        override fun canSelectAccount(): Boolean = CallsPermissions.isCallsPermissionGranted(context)

        override fun isMessagingSupported(): Boolean = SmsPermissions.isMessagingSupported(context)

        override fun defaultAccountId(): Int = SubscriptionManager.getDefaultSmsSubscriptionId()

        @RequiresPermission(Manifest.permission.READ_SMS)
        override fun query(
            filter: SmsFilter,
            limit: Int,
            offset: Int,
        ): List<SmsRow> {
            val clauses = filter.conditions()
            val projection = if (filter.id == null) METADATA else METADATA + Sms.BODY
            val region = if (filter.number != null) countryIso() else ""
            return context.contentResolver
                .query(
                    Sms.CONTENT_URI,
                    projection,
                    clauses.joinToString(" AND ") { it.first }.ifEmpty { null },
                    clauses.map { it.second }.toTypedArray().takeIf { it.isNotEmpty() },
                    "${Sms.DATE} DESC, ${Sms._ID} DESC",
                )?.use { cursor ->
                    // SMS providers can reject SQL functions in selections. Match before offset and lookahead.
                    val rows = cursor.rows(if (filter.number == null) offset else 0)
                    val matches =
                        filter.number?.let { number ->
                            rows.filter { matchesSmsNumber(it.number, number, region) }.drop(offset)
                        } ?: rows
                    matches.take(limit + 1).toList()
                } ?: throw McpToolException.ActionFailed("SMS provider unavailable")
        }

        private fun countryIso(): String {
            val phone = context.getSystemService(TelephonyManager::class.java)
            return (
                phone?.simCountryIso?.ifEmpty { phone.networkCountryIso }?.ifEmpty { null }
                    ?: Locale.getDefault().country
            ).uppercase(Locale.ROOT)
        }

        private fun Cursor.rows(offset: Int): Sequence<SmsRow> =
            sequence {
                if (!moveToPosition(offset)) return@sequence
                val id = getColumnIndexOrThrow(Sms._ID)
                val number = getColumnIndexOrThrow(Sms.ADDRESS)
                val date = getColumnIndexOrThrow(Sms.DATE)
                val type = getColumnIndexOrThrow(Sms.TYPE)
                val read = getColumnIndexOrThrow(Sms.READ)
                val sub = getColumnIndexOrThrow(Sms.SUBSCRIPTION_ID)
                val status = getColumnIndexOrThrow(Sms.STATUS)
                val body = getColumnIndex(Sms.BODY)
                do {
                    yield(
                        SmsRow(
                            id = getLong(id),
                            number = getString(number),
                            date = getLong(date),
                            type = getInt(type),
                            read = getInt(read) != 0,
                            accountId = if (isNull(sub)) null else getInt(sub).takeIf { it >= 0 },
                            body = if (body >= 0) getString(body) else null,
                            status = if (isNull(status)) Sms.STATUS_NONE else getInt(status),
                        ),
                    )
                } while (moveToNext())
            }

        override fun prepare(
            request: SmsRequest,
            accountId: Int,
        ): PreparedSms {
            val manager =
                context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(accountId)
                    ?: throw McpToolException.ActionFailed("SMS is unavailable on this device")
            val parts = manager.divideMessage(request.body)
            if (parts.isEmpty()) throw McpToolException.ActionFailed("Cannot split this SMS")
            return AndroidPreparedSms(context, manager, request, parts)
        }

        private companion object {
            val METADATA = arrayOf(Sms._ID, Sms.ADDRESS, Sms.DATE, Sms.TYPE, Sms.READ, Sms.SUBSCRIPTION_ID, Sms.STATUS)
        }
    }

internal fun matchesSmsNumber(
    stored: String?,
    requested: String,
    region: String,
): Boolean =
    when {
        stored == requested -> true
        stored == null || stored.any(Char::isLetter) || requested.any(Char::isLetter) -> false
        else -> samePhoneNumber(stored, requested, region)
    }

private fun samePhoneNumber(
    stored: String,
    requested: String,
    region: String,
): Boolean {
    val normalized = PhoneNumberUtils.normalizeNumber(requested)
    if (normalized.isEmpty()) return false
    return PhoneNumberUtils.normalizeNumber(stored) == normalized ||
        PhoneNumberUtils.areSamePhoneNumber(stored, requested, region)
}
