package com.danielealbano.androidremotecontrolmcp.services.calls

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresPermission
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import javax.inject.Inject

private const val CURRENT_NUMBER_TIMEOUT_MS = 1_000L

/**
 * [CallsPlatform] over `TelecomManager`, `TelephonyManager`, `SubscriptionManager` and `AudioManager`. It is the only
 * code using the deprecated `acceptRingingCall`, `endCall`, `listen` and `PhoneStateListener`, which a normal app needs
 * without the dialer role: a legacy listener is also the only call state source that carries the number.
 */
class AndroidCallsPlatform
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : CallsPlatform {
        private val telecom: TelecomManager get() = context.getSystemService(TelecomManager::class.java)
        private val telephony: TelephonyManager get() = context.getSystemService(TelephonyManager::class.java)
        private val subscriptions: SubscriptionManager
            get() = context.getSystemService(SubscriptionManager::class.java)

        override suspend fun callingSupported(): Boolean =
            withContext(ioDispatcher) {
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING)
            }

        @RequiresPermission(Manifest.permission.READ_PHONE_STATE)
        override suspend fun simData(): SimData =
            withContext(ioDispatcher) {
                val active =
                    subscriptions.activeSubscriptionInfoList.orEmpty().map {
                        SubscriptionData(
                            it.subscriptionId,
                            it.simSlotIndex,
                            it.displayName?.toString(),
                            it.carrierName?.toString(),
                        )
                    }
                val handles =
                    telecom.callCapablePhoneAccounts.map {
                        HandleData(it.id, it.componentName.flattenToString(), telephony.getSubscriptionId(it))
                    }
                SimData(active, handles, SubscriptionManager.getDefaultVoiceSubscriptionId())
            }

        @RequiresPermission(Manifest.permission.READ_PHONE_NUMBERS)
        override suspend fun phoneNumber(subscriptionId: Int): String =
            withContext(ioDispatcher) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    subscriptions.getPhoneNumber(subscriptionId)
                } else {
                    @Suppress("DEPRECATION")
                    telephony.createForSubscriptionId(subscriptionId).line1Number.orEmpty()
                }
            }

        @RequiresPermission(Manifest.permission.READ_PHONE_STATE)
        override suspend fun callState(subscriptionId: Int): Int =
            withContext(ioDispatcher) { telephony.createForSubscriptionId(subscriptionId).callStateForSubscription }

        @Suppress("DEPRECATION")
        override suspend fun currentCallNumber(subscriptionId: Int): String? =
            withContext(ioDispatcher) {
                val manager = telephony.createForSubscriptionId(subscriptionId)
                val first = CompletableDeferred<String?>()
                val listener = CallStateListener(context.mainExecutor) { _, number -> first.complete(number) }
                manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                try {
                    withTimeoutOrNull(CURRENT_NUMBER_TIMEOUT_MS) { first.await() }?.takeIf { it.isNotEmpty() }
                } finally {
                    manager.listen(listener, PhoneStateListener.LISTEN_NONE)
                }
            }

        override suspend fun inCallAudio(): Boolean =
            withContext(ioDispatcher) {
                context.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_IN_CALL
            }

        @RequiresPermission(Manifest.permission.CALL_PHONE)
        override suspend fun placeCall(
            number: String,
            handleId: String?,
            handleComponent: String?,
            speaker: Boolean,
        ) = withContext(ioDispatcher) {
            val extras = Bundle()
            if (handleId != null && handleComponent != null) {
                val component = requireNotNull(ComponentName.unflattenFromString(handleComponent))
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle(component, handleId))
            }
            if (speaker) extras.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
            telecom.placeCall(Uri.fromParts("tel", number, null), extras)
        }

        @Suppress("DEPRECATION")
        @RequiresPermission(Manifest.permission.ANSWER_PHONE_CALLS)
        override suspend fun acceptRingingCall() = withContext(ioDispatcher) { telecom.acceptRingingCall() }

        @Suppress("DEPRECATION")
        @RequiresPermission(Manifest.permission.ANSWER_PHONE_CALLS)
        override suspend fun endCall(): Boolean = withContext(ioDispatcher) { telecom.endCall() }

        @Suppress("DEPRECATION")
        override fun registerCallStateListener(callback: (state: Int, number: String?) -> Unit): AutoCloseable {
            val manager = telephony
            val listener = CallStateListener(context.mainExecutor, callback)
            manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            return AutoCloseable { manager.listen(listener, PhoneStateListener.LISTEN_NONE) }
        }
    }

/** The legacy listener: the only call state callback that carries the number (with READ_CALL_LOG). */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
private class CallStateListener(
    executor: Executor,
    private val onState: (state: Int, number: String?) -> Unit,
) : PhoneStateListener(executor) {
    override fun onCallStateChanged(
        state: Int,
        phoneNumber: String?,
    ) {
        onState(state, phoneNumber)
    }
}
