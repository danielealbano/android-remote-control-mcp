package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.view.WindowManager
import android.widget.TextView
import com.danielealbano.androidremotecontrolmcp.utils.Logger

/**
 * The overlay window of the tool-call indicator. It is added once, hidden, and a tool call only shows and hides it:
 * a window added or removed while a tool reads the screen can make Android report another window's offset, or no
 * bounds, for a node of that read, and node ids hash the bounds, so an id read just before is not found. Shown and
 * hidden with the view's alpha, because a hidden (GONE) view still creates and destroys the window's surface. The view
 * is created at each attach, so a display or font size change applies at the next attach (a server start or an
 * accessibility reconnect). Main thread only.
 */
internal class ToolCallIndicatorWindow(
    private val windowManager: WindowManager,
    private val createView: () -> TextView,
    private val createLayoutParams: () -> WindowManager.LayoutParams,
) {
    private var view: TextView? = null

    /** Adds the window, hidden, unless it is there already. Returns its view, or null when Android refused it. */
    fun attach(): TextView? {
        view?.let { return it }
        val created = createView().apply { alpha = HIDDEN_ALPHA }
        return runCatching { windowManager.addView(created, createLayoutParams()) }
            .onFailure { Logger.w(TAG, "Could not add the MCP tool-call indicator", it) }
            .map { created.also { view = it } }
            .getOrNull()
    }

    /** Shows [text] on the attached window. Nothing when it is not attached: a tool call never adds it. */
    fun show(text: CharSequence) = showWithAlpha(text, SHOWN_ALPHA)

    fun showWaiting(text: CharSequence) = showWithAlpha(text, WAITING_ALPHA)

    private fun showWithAlpha(
        text: CharSequence,
        alpha: Float,
    ) {
        val shown = view ?: return
        shown.text = text
        shown.alpha = alpha
    }

    /** Hides the window and leaves it attached. */
    fun hide() {
        view?.alpha = HIDDEN_ALPHA
    }

    /** Removes the window: only when the indicator is turned off or the service goes away. */
    fun remove() {
        val attached = view ?: return
        view = null
        runCatching { windowManager.removeView(attached) }
            .onFailure { Logger.w(TAG, "Could not remove the MCP tool-call indicator", it) }
    }

    private companion object {
        const val TAG = "MCP:ToolCallIndicator"
        const val SHOWN_ALPHA = 1f
        const val WAITING_ALPHA = 0.8f
        const val HIDDEN_ALPHA = 0f
    }
}
