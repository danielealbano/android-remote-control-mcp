package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BadParcelableException
import android.provider.Telephony.Sms.Intents
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEvent
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEventFactory
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.channel.EventDispatcher
import com.danielealbano.androidremotecontrolmcp.utils.Logger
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
    private val parties: CallPartyResolver,
) : BroadcastReceiver() {
    private var active: CoroutineScope? = null

    fun start() {
        if (active != null) return
        ContextCompat.registerReceiver(
            context,
            this,
            IntentFilter(Intents.SMS_RECEIVED_ACTION),
            Manifest.permission.BROADCAST_SMS,
            null,
            ContextCompat.RECEIVER_EXPORTED,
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
        val parts = decode(intent) ?: return
        val subscription =
            intent.nonNegativeExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX)
                ?: intent.nonNegativeExtra("subscription")
        val slot = intent.nonNegativeExtra(SubscriptionManager.EXTRA_SLOT_INDEX) ?: intent.nonNegativeExtra("slot")
        listening.launch {
            smsEvent(parts, subscription, slot, privacy, parties)?.let { dispatcher.dispatch(it) }
        }
    }

    private fun decode(intent: Intent): List<SmsPart>? =
        try {
            Intents.getMessagesFromIntent(intent)?.map { part ->
                SmsPart(part?.originatingAddress, part?.messageBody)
            }
        } catch (_: BadParcelableException) {
            null
        } catch (_: ClassCastException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        } catch (_: IllegalArgumentException) {
            // Invalid PDUs can contain sensitive data. Never log the exception or intent.
            null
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
    accountId: Int?,
    simSlot: Int?,
    privacy: PrivacyToolGate,
    parties: CallPartyResolver,
): ChannelEvent? {
    val message = combineParts(parts) ?: return null
    return try {
        val sender = parties.resolve(listOf(message.number), omitModelNames = true).single()
        privacy.text(message.body, "sms_body")?.let { ChannelEventFactory.sms(sender, it, accountId, simSlot) }
    } catch (_: McpToolException.PrivacyModeUnavailable) {
        Logger.w("MCP:SmsEventListener", "Privacy Mode unavailable, dropping SMS event")
        null
    }
}

private fun combineParts(parts: List<SmsPart>): SmsPart? {
    val number = parts.firstOrNull()?.number
    if (parts.any { it.number != number || it.body == null }) return null
    return parts.joinToString("") { it.body.orEmpty() }.takeIf { it.isNotEmpty() }?.let { SmsPart(number, it) }
}
