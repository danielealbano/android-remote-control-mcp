package com.danielealbano.androidremotecontrolmcp.services.power

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Launches [WakeScreenActivity], which turns the screen on, and waits for the screen and the lock to reach their
 * final state.
 */
class ScreenWakerImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ScreenWaker {
        private val mutex = Mutex()

        override suspend fun wakeScreen(): Result<WakeScreenOutcome> =
            mutex.withLock {
                if (!currentState().isSettled) {
                    launchWakeActivity().onFailure { return@withLock Result.failure(it) }
                    withTimeoutOrNull(WakeScreenActivity.WAKE_TIMEOUT_MS) {
                        while (!currentState().isSettled) delay(WakeScreenActivity.POLL_INTERVAL_MS)
                    }
                }
                val state = currentState()
                if (state.interactive) {
                    Log.i(TAG, "Screen is on: ${state.outcome}")
                    Result.success(state.outcome)
                } else {
                    Log.w(TAG, "Screen did not turn on")
                    Result.failure(IllegalStateException("The screen did not turn on"))
                }
            }

        private fun currentState(): ScreenLockState = readScreenLockState(context)

        private fun launchWakeActivity(): Result<Unit> =
            try {
                context.startActivity(
                    Intent(context, WakeScreenActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
                )
                Result.success(Unit)
            } catch (e: ActivityNotFoundException) {
                Log.e(TAG, "Wake activity not found", e)
                Result.failure(e)
            } catch (e: SecurityException) {
                Log.e(TAG, "Not allowed to launch the wake activity", e)
                Result.failure(e)
            }

        companion object {
            private const val TAG = "MCP:ScreenWaker"
        }
    }

/** Reads the screen and the lock from [PowerManager] and [KeyguardManager]. */
internal fun readScreenLockState(context: Context): ScreenLockState {
    val powerManager = context.getSystemService(PowerManager::class.java)
    val keyguardManager = context.getSystemService(KeyguardManager::class.java)
    return ScreenLockState(
        interactive = powerManager.isInteractive,
        lockScreenShowing = keyguardManager.isKeyguardLocked,
        deviceLocked = keyguardManager.isDeviceLocked,
    )
}
