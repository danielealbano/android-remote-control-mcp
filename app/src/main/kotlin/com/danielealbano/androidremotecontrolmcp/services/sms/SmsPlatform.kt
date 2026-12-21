package com.danielealbano.androidremotecontrolmcp.services.sms

/** The Android SMS provider, permissions and telephony boundary. */
interface SmsPlatform {
    fun isGranted(): Boolean

    fun canSelectAccount(): Boolean

    fun isMessagingSupported(): Boolean

    fun defaultAccountId(): Int

    fun query(
        filter: SmsFilter,
        limit: Int,
        offset: Int,
    ): List<SmsRow>

    fun prepare(
        request: SmsRequest,
        accountId: Int,
    ): PreparedSms
}

/** A single submission. Closing releases sent callbacks, including on cancellation or timeout. */
interface PreparedSms : AutoCloseable {
    val parts: Int

    fun submit(onSent: (SmsPartResult) -> Unit)
}

data class SmsPartResult(
    val index: Int,
    val id: Long?,
    val failure: String?,
)
