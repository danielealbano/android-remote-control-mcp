package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Telephony.Sms.Intents
import android.telephony.SubscriptionManager
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEvent
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEventFactory
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.services.channel.EventDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Listen only while the channel and its SMS source are enabled. No inbox query or default SMS role required. */
internal class SmsEventListener(
    private val context: Context,
    private val dispatcher: EventDispatcher,
    private val scope: CoroutineScope,
    private val privacy: PrivacyToolGate,
) : BroadcastReceiver() {
    private var active: CoroutineScope? = null

    fun start() {
        if (active != null) return
        context.registerReceiver(
            this,
            IntentFilter(Intents.SMS_RECEIVED_ACTION),
            Manifest.permission.BROADCAST_SMS,
            null,
            Context.RECEIVER_EXPORTED,
        )
        active = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    }

    fun stop() {
        active?.cancel() ?: return
        active = null
        context.unregisterReceiver(this)
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val listening = active?.takeIf { intent.action == Intents.SMS_RECEIVED_ACTION } ?: return
        val parts =
            try {
                Intents.getMessagesFromIntent(intent)?.map { SmsPart(it.originatingAddress, it.messageBody) }
            } catch (_: RuntimeException) {
                // Invalid PDUs can contain sensitive data. Never log the exception or intent.
                null
            } ?: return
        val subscription =
            intent.nonNegativeExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX)
                ?: intent.nonNegativeExtra("subscription")
        val slot = intent.nonNegativeExtra(SubscriptionManager.EXTRA_SLOT_INDEX) ?: intent.nonNegativeExtra("slot")
        listening.launch {
            smsEvent(parts, subscription, slot, privacy)?.let { dispatcher.dispatch(it) }
        }
    }

    private fun Intent.nonNegativeExtra(name: String): Int? = getIntExtra(name, -1).takeIf { it >= 0 }
}

internal data class SmsPart(
    val number: String?,
    val body: String?,
)

/** Redact after concatenation so a value split across two PDUs is protected as a whole. */
internal suspend fun smsEvent(
    parts: List<SmsPart>,
    subscriptionId: Int?,
    simSlot: Int?,
    privacy: PrivacyToolGate,
): ChannelEvent? {
    val message = combineParts(parts) ?: return null
    return try {
        val sender = privacy.fields(listOf(message.number to PiiCategory.PHONE_NUMBERS)).single()
        privacy.text(message.body, "sms_body")?.let { ChannelEventFactory.sms(sender, it, subscriptionId, simSlot) }
    } catch (_: McpToolException.PrivacyModeUnavailable) {
        null
    }
}

private fun combineParts(parts: List<SmsPart>): SmsPart? {
    val number = parts.firstOrNull()?.number
    if (parts.any { it.number != number || it.body == null }) return null
    return parts.joinToString("") { it.body.orEmpty() }.takeIf { it.isNotEmpty() }?.let { SmsPart(number, it) }
}
