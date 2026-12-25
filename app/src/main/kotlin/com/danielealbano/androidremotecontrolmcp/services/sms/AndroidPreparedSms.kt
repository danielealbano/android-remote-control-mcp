package com.danielealbano.androidremotecontrolmcp.services.sms

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.telephony.SmsManager
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.util.UUID

/** A private action per submission and a different one-shot intent per part. */
internal class AndroidPreparedSms(
    private val context: Context,
    private val manager: SmsManager,
    private val request: SmsRequest,
    private val messages: ArrayList<String>,
) : PreparedSms {
    override val parts: Int = messages.size
    private val action = "${context.packageName}.SMS_SENT.${UUID.randomUUID()}"
    private val sent = arrayListOf<PendingIntent>()
    private var receiver: BroadcastReceiver? = null

    @RequiresPermission(Manifest.permission.SEND_SMS)
    override fun submit(onSent: (SmsPartResult) -> Unit) {
        val listener = sentReceiver(onSent)
        ContextCompat.registerReceiver(context, listener, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = listener
        // Android fills in the sent result's uri and errorCode. Restrict mutable intents to this package.
        messages.indices.mapTo(sent) { callback(action, it, PendingIntent.FLAG_MUTABLE) }
        // Android tracks delivery in the provider independently of the short-lived sent receiver.
        val reports =
            if (request.deliveryReport) {
                messages.indices.mapTo(arrayListOf()) { callback("$action.DELIVERY", it, PendingIntent.FLAG_IMMUTABLE) }
            } else {
                null
            }
        if (parts == 1) {
            manager.sendTextMessage(request.number, null, messages.single(), sent.single(), reports?.single())
        } else {
            manager.sendMultipartTextMessage(request.number, null, messages, sent, reports)
        }
    }

    private fun callback(
        name: String,
        index: Int,
        mutability: Int,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            index,
            Intent(name).setPackage(context.packageName).setIdentifier(index.toString()),
            PendingIntent.FLAG_ONE_SHOT or mutability,
        )

    private fun sentReceiver(onSent: (SmsPartResult) -> Unit): BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action != action) return
                val index = intent.identifier?.toIntOrNull() ?: return
                val uri =
                    intent.getStringExtra("uri")
                        ?: IntentCompat.getParcelableExtra(intent, "uri", Uri::class.java)?.toString()
                val code = intent.getIntExtra("errorCode", -1).takeIf { it >= 0 }
                onSent(SmsPartResult(index, uri?.substringAfterLast('/')?.toLongOrNull(), smsFailure(resultCode, code)))
            }
        }

    override fun close() {
        receiver?.let(context::unregisterReceiver)
        receiver = null
        sent.forEach(PendingIntent::cancel)
    }
}

private val sendErrors =
    mapOf(
        SmsManager.RESULT_ERROR_GENERIC_FAILURE to "Generic failure",
        SmsManager.RESULT_ERROR_RADIO_OFF to "Radio off",
        SmsManager.RESULT_ERROR_NULL_PDU to "Null PDU",
        SmsManager.RESULT_ERROR_NO_SERVICE to "No service",
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED to "SMS limit exceeded",
        SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE to "Fixed dialling number check failed",
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED to "Short code refused",
        SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED to "Short code blocked",
        SmsManager.RESULT_RADIO_NOT_AVAILABLE to "Radio unavailable",
        SmsManager.RESULT_NETWORK_REJECT to "Network rejected SMS",
        SmsManager.RESULT_INVALID_ARGUMENTS to "Invalid arguments",
        SmsManager.RESULT_MODEM_ERROR to "Modem error",
        SmsManager.RESULT_NETWORK_ERROR to "Network error",
        SmsManager.RESULT_INVALID_SMSC_ADDRESS to "Invalid SMS centre",
    )

internal fun smsFailure(
    result: Int,
    code: Int?,
): String? {
    if (result == Activity.RESULT_OK) return null
    val reason = sendErrors[result] ?: "SMS failed"
    return "$reason (Android result $result)" + (code?.let { ", errorCode $it" } ?: "")
}
