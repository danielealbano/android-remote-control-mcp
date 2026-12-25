package com.danielealbano.androidremotecontrolmcp.services.accessibility

/**
 * Owns the tool banner of the connected accessibility service. The window stays attached during tool calls and idle
 * time; only its text and alpha change. [post] and [scheduleHide] run blocks on the main thread. The latter returns
 * a cancellation function for its delayed block.
 */
internal class ToolCallIndicatorController(
    private val post: (() -> Unit) -> Unit,
    private val scheduleHide: (Long, () -> Unit) -> (() -> Unit),
) {
    @Volatile
    private var configuration = Configuration(enabled = false, waitMillis = 0L)

    @Volatile
    private var connection: Connection? = null

    private var cancelPendingHide: (() -> Unit)? = null
    private var hideGeneration = 0L
    private var activeLabel = false

    private class Configuration(
        val enabled: Boolean,
        val waitMillis: Long?,
    )

    private class Connection(
        val window: ToolCallIndicatorWindow,
        val waitingText: CharSequence,
        val textFor: (String, String?) -> CharSequence,
    )

    fun setEnabled(
        enabled: Boolean,
        waitSeconds: Int?,
    ) {
        configuration = Configuration(enabled, waitSeconds?.times(MILLIS_PER_SECOND))
        post {
            cancelHide()
            activeLabel = false
            connection?.window?.let { window ->
                if (configuration.enabled) {
                    window.attach()
                    window.hide()
                } else {
                    window.remove()
                }
            }
        }
    }

    fun show(
        toolName: String,
        appPackageId: String? = null,
    ) = postForCurrentConnection { current, _ ->
        cancelHide()
        activeLabel = true
        current.window.show(current.textFor(toolName, appPackageId))
    }

    fun finish() =
        postForCurrentConnection { current, settings ->
            if (activeLabel) {
                activeLabel = false
                when (settings.waitMillis) {
                    0L -> current.window.hide()
                    else -> showWaiting(current, settings)
                }
            }
        }

    private fun showWaiting(
        current: Connection,
        settings: Configuration,
    ) {
        current.window.showWaiting(current.waitingText)
        val waitMillis = settings.waitMillis ?: return
        val generation = hideGeneration
        cancelPendingHide =
            scheduleHide(waitMillis) {
                if (generation == hideGeneration && connection === current && configuration === settings) {
                    cancelPendingHide = null
                    current.window.hide()
                }
            }
    }

    private fun cancelHide() {
        hideGeneration++
        cancelPendingHide?.invoke()
        cancelPendingHide = null
    }

    private fun postForCurrentConnection(block: (Connection, Configuration) -> Unit) {
        val current = connection ?: return
        val settings = configuration
        if (settings.enabled) {
            post {
                if (connection === current && configuration === settings) block(current, settings)
            }
        }
    }

    /** Main thread: attach once when the service connects while a running server has the indicator enabled. */
    fun onConnected(
        window: ToolCallIndicatorWindow,
        waitingText: CharSequence,
        textFor: (String, String?) -> CharSequence,
    ) {
        connection = Connection(window, waitingText, textFor)
        if (configuration.enabled) window.attach()
    }

    /** Main thread: drop queued work and remove the connected service's window. */
    fun onDisconnected() {
        cancelHide()
        activeLabel = false
        connection?.window?.remove()
        connection = null
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
    }
}
