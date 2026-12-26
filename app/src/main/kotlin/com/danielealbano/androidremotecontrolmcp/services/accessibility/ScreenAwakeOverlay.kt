package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.view.WindowManager

/** A keep-awake window with no input or accessibility content. Owned by one service instance. */
internal class ScreenAwakeOverlay(
    private val windowManager: WindowManager,
    private val powerManager: PowerManager,
    private val keyguardManager: KeyguardManager,
    private val createView: () -> View,
) {
    constructor(context: Context) : this(
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager,
        context.getSystemService(Context.POWER_SERVICE) as PowerManager,
        context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager,
        { View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
    )

    private var requested = false
    private var window: Pair<View, WindowManager.LayoutParams>? = null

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
            runCatching { windowManager.updateViewLayout(attached, layout) }
                .onFailure {
                    // A broken WindowManager connection cannot be trusted to change an existing hold.
                    close()
                    Log.w(TAG, "Could not update the screen-awake window", it)
                }
        }
        return requested
    }

    fun close() {
        requested = false
        val attached = window?.first ?: return
        window = null
        runCatching { windowManager.removeView(attached) }
            .onFailure { Log.w(TAG, "Could not remove screen-awake overlay", it) }
    }

    private companion object {
        const val TAG = "MCP:ScreenAwakeOverlay"
    }
}
