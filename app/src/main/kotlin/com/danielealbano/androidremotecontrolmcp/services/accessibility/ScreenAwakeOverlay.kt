package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.view.WindowManager

/**
 * A schedule that runs an action on the main thread, where the overlay's other calls run, after a delay, and returns
 * what cancels it.
 */
private fun mainThreadSchedule(): (Long, () -> Unit) -> () -> Unit {
    val main = Handler(Looper.getMainLooper())
    return { delayMillis, action ->
        val runnable = Runnable { action() }
        main.postDelayed(runnable, delayMillis)
        val cancel = { main.removeCallbacks(runnable) }
        cancel
    }
}

/** A keep-awake window with no input or accessibility content. Owned by one service instance. */
internal class ScreenAwakeOverlay(
    private val windowManager: WindowManager,
    private val powerManager: PowerManager,
    private val keyguardManager: KeyguardManager,
    private val schedule: (delayMillis: Long, action: () -> Unit) -> () -> Unit,
    private val createView: () -> View,
) {
    constructor(context: Context) : this(
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager,
        context.getSystemService(Context.POWER_SERVICE) as PowerManager,
        context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager,
        mainThreadSchedule(),
        { View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
    )

    private var requested = false
    private var window: Pair<View, WindowManager.LayoutParams>? = null
    private var cancelApplyAgain: (() -> Unit)? = null

    /** Attach once at server start or accessibility connect, not in response to a tool call. */
    fun attach() {
        if (window != null) return
        val candidate = createView()
        val layout =
            WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            )
        layout.title = "MCP screen awake"
        runCatching { windowManager.addView(candidate, layout) }
            .onSuccess {
                window = candidate to layout
            }.onFailure { Log.w(TAG, "Could not attach the screen-awake window", it) }
    }

    fun setRequested(awake: Boolean): Boolean {
        requested = awake && window != null
        return refresh()
    }

    /** Power/keyguard checks only while a hold is requested. Tool calls never add or remove a window. */
    fun refresh(): Boolean {
        if (requested && (!powerManager.isInteractive || keyguardManager.isKeyguardLocked)) requested = false
        val (attached, layout) = window ?: return false
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val flags = if (requested) layout.flags or keepOn else layout.flags and keepOn.inv()
        if (flags != layout.flags) {
            layout.flags = flags
            cancelPendingApplyAgain()
            if (update(attached, layout) && requested) applyAgainOnceLaidOut(applyOnceMore = !attached.isLaidOut)
        }
        return requested
    }

    /**
     * Android 14 checks a window's keep-screen-on flag before it commits the window's first draw, in the same pass,
     * and that commit asks for no further pass, so a hold set on a window not drawn yet waits for any later change on
     * screen. Applying the same layout again makes Android run a pass, so it is done at a check a while after the hold,
     * repeated until the window has been laid out, which its first draw follows, and once more a while later when the
     * window was laid out only after the hold was set, since that first application can reach Android between the
     * draw's report and its commit and be lost too. Ending the hold or closing the window cancels a pending check.
     */
    private fun applyAgainOnceLaidOut(applyOnceMore: Boolean) {
        cancelApplyAgain =
            schedule(HOLD_REAPPLY_DELAY_MS) {
                cancelApplyAgain = null
                val (attached, layout) = window?.takeIf { requested } ?: return@schedule
                if (!attached.isLaidOut) {
                    applyAgainOnceLaidOut(applyOnceMore = true)
                } else if (update(attached, layout) && applyOnceMore) {
                    applyAgainOnceLaidOut(applyOnceMore = false)
                }
            }
    }

    private fun cancelPendingApplyAgain() {
        cancelApplyAgain?.invoke()
        cancelApplyAgain = null
    }

    private fun update(
        attached: View,
        layout: WindowManager.LayoutParams,
    ): Boolean =
        runCatching { windowManager.updateViewLayout(attached, layout) }
            .onFailure {
                // A broken WindowManager connection cannot be trusted to change an existing hold.
                close()
                Log.w(TAG, "Could not update the screen-awake window", it)
            }.isSuccess

    fun close() {
        cancelPendingApplyAgain()
        requested = false
        val attached = window?.first ?: return
        window = null
        runCatching { windowManager.removeView(attached) }
            .onFailure { Log.w(TAG, "Could not remove screen-awake overlay", it) }
    }

    private companion object {
        const val TAG = "MCP:ScreenAwakeOverlay"
        const val HOLD_REAPPLY_DELAY_MS = 1000L
    }
}
