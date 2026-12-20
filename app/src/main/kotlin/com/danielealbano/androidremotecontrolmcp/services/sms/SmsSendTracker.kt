package com.danielealbano.androidremotecontrolmcp.services.sms

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Android may report the parts out of order. The provider URI may arrive only on the last callback. */
internal class SmsSendTracker(
    private val parts: Int,
) {
    private val results = mutableMapOf<Int, SmsPartResult>()
    private val complete = CompletableDeferred<Unit>()

    @Synchronized
    fun accept(result: SmsPartResult) {
        if (result.index !in 0 until parts || result.index in results) return
        results[result.index] = result
        if (results.size == parts) complete.complete(Unit)
    }

    suspend fun await(waitSeconds: Int): SmsSendResult {
        if (waitSeconds == 0) return SmsSendResult("pending", parts)
        withTimeoutOrNull(waitSeconds.seconds) { complete.await() }
        return snapshot()
    }

    @Synchronized
    private fun snapshot(): SmsSendResult {
        val id = results.values.firstNotNullOfOrNull { it.id }
        val failure = results.values.firstNotNullOfOrNull { it.failure }
        return when {
            failure != null -> SmsSendResult("failed", parts, id, failure)
            results.size == parts -> SmsSendResult("sent", parts, id)
            else -> SmsSendResult("pending", parts, id)
        }
    }
}
