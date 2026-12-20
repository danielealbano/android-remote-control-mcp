package com.danielealbano.androidremotecontrolmcp.services.power

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Invisible [Activity] that turns the screen on for [ScreenWaker], launched by [ScreenWakerImpl].
 *
 * It asks Android to dismiss the lock screen only when no credentials are needed, and finishes once the screen
 * and the lock are settled, or after [WAKE_TIMEOUT_MS].
 */
class WakeScreenActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var deadline = 0L
    private val finishWhenSettled =
        object : Runnable {
            override fun run() {
                if (readScreenLockState(this@WakeScreenActivity).isSettled || SystemClock.uptimeMillis() >= deadline) {
                    finish()
                } else {
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        deadline = SystemClock.uptimeMillis() + WAKE_TIMEOUT_MS

        val state = readScreenLockState(this)
        if (state.lockScreenShowing && !state.deviceLocked) {
            getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, DismissCallback())
        }
        handler.post(finishWhenSettled)
    }

    override fun onDestroy() {
        handler.removeCallbacks(finishWhenSettled)
        super.onDestroy()
    }

    private class DismissCallback : KeyguardManager.KeyguardDismissCallback() {
        override fun onDismissError() {
            Log.w(TAG, "Android could not dismiss the lock screen")
        }

        override fun onDismissCancelled() {
            Log.w(TAG, "Dismissing the lock screen was cancelled")
        }
    }

    companion object {
        private const val TAG = "MCP:WakeScreenActivity"

        /** How long waking may take before the activity finishes and the tool reports what it found. */
        const val WAKE_TIMEOUT_MS = 5_000L

        /** How often the screen and the lock are read while waking. */
        const val POLL_INTERVAL_MS = 100L
    }
}
