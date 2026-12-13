package com.danielealbano.androidremotecontrolmcp.services.accessibility

/**
 * The tool-call indicator of the accessibility service: whether the running MCP server shows it, and the window of the
 * connected service. Turning it on attaches the window, hidden, turning it off removes it, and a tool call only shows
 * and hides it ([ToolCallIndicatorWindow]). [post] runs a block on the main thread, where the window lives.
 */
internal class ToolCallIndicatorController(
    private val post: (() -> Unit) -> Unit,
) {
    /** Whether the running MCP server shows the indicator: set from the server's threads, read on the main thread. */
    @Volatile
    private var enabled = false

    /** The connected service's window and how it names a tool. Main thread only. */
    private var connection: Connection? = null

    private class Connection(
        val window: ToolCallIndicatorWindow,
        val textFor: (String) -> CharSequence,
    )

    fun setEnabled(enabled: Boolean) {
        android.util.Log.w("IndicatorDebug", "ENABLED $enabled thread=${Thread.currentThread().name}")
        this.enabled = enabled
        post {
            val window = connection?.window
            if (enabled) window?.attach() else window?.remove()
        }
    }

    fun show(toolName: String) = post { connection?.let { it.window.show(it.textFor(toolName)) } }

    fun hide() = post { connection?.window?.hide() }

    /** Main thread: the service connected. Its window is attached now when a running server shows the indicator. */
    fun onConnected(
        window: ToolCallIndicatorWindow,
        textFor: (String) -> CharSequence,
    ) {
        android.util.Log.w(
            "IndicatorDebug",
            "CONNECT win=${System.identityHashCode(window)} enabled=$enabled " +
                "previous=${connection?.window?.let { System.identityHashCode(it) }}",
        )
        connection = Connection(window, textFor)
        if (enabled) window.attach()
    }

    /** Main thread: the service is going away, and its window with it. */
    fun onDisconnected() {
        android.util.Log.w(
            "IndicatorDebug",
            "DISCONNECT win=${connection?.window?.let { System.identityHashCode(it) }}",
        )
        connection?.window?.remove()
        connection = null
    }
}
