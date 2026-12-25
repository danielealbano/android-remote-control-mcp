package com.danielealbano.androidremotecontrolmcp.services.sms

import android.provider.Telephony.Sms

data class SmsFilter(
    val id: Long? = null,
    val number: String? = null,
    val mailbox: Int? = null,
    val unreadOnly: Boolean = false,
    val from: Long? = null,
    val to: Long? = null,
) {
    /** Only constants reach SQL. Compare phone numbers in Android before paging. */
    fun conditions(): List<Pair<String, String>> =
        buildList {
            id?.let { add("${Sms._ID} = ?" to it.toString()) }
            mailbox?.let { add("${Sms.TYPE} = ?" to it.toString()) }
            if (unreadOnly) add("${Sms.READ} = ?" to "0")
            from?.let { add("${Sms.DATE} >= ?" to it.toString()) }
            to?.let { add("${Sms.DATE} < ?" to it.toString()) }
        }
}

data class SmsRow(
    val id: Long,
    val number: String?,
    val date: Long,
    val type: Int,
    val read: Boolean,
    val accountId: Int?,
    val body: String?,
    val status: Int = Sms.STATUS_NONE,
)

data class SmsRequest(
    val number: String,
    val body: String,
    val accountId: Long? = null,
    val waitSeconds: Int = DEFAULT_WAIT_SECONDS,
    val deliveryReport: Boolean = false,
) {
    companion object {
        const val DEFAULT_WAIT_SECONDS = 10
        const val MAX_WAIT_SECONDS = 60
    }
}

data class SmsSendResult(
    val status: String,
    val parts: Int,
    val id: Long? = null,
    val reason: String? = null,
)

interface SmsProvider {
    /** Metadata and one lookahead row for lists. Only a query by ID loads the message body. */
    suspend fun query(
        filter: SmsFilter,
        limit: Int,
        offset: Int,
    ): List<SmsRow>

    suspend fun send(
        request: SmsRequest,
        markStarted: () -> Boolean,
    ): SmsSendResult
}
