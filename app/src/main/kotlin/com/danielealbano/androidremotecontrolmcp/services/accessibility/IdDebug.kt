package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.util.Log

/** Temporary investigation of node ids that a fresh read misses. Never committed. */
internal object IdDebug {
    private const val TAG = "IdDebug"
    private const val LINES_PER_ENTRY = 25

    @Volatile var readSeq = 0L

    @Volatile private var previousDump = ""

    @Volatile private var currentDump = ""

    fun w(message: String) {
        Log.w(TAG, "read#${readSeq + 1} $message")
    }

    fun recordRead(
        windows: List<WindowData>,
        path: String,
    ) {
        readSeq++
        previousDump = currentDump
        currentDump =
            buildString {
                append("read#$readSeq path=$path t=${System.currentTimeMillis()}\n")
                for (window in windows) {
                    append("W id=${window.windowId} ${window.windowType} ${window.packageName} layer=${window.layer} ")
                    append("focused=${window.focused} title=${window.title}\n")
                    walk(window.tree, 1)
                }
            }
    }

    fun miss(
        tool: String,
        ids: Collection<String>,
    ) {
        Log.w(TAG, "MISS tool=$tool ids=$ids at read#$readSeq")
        logLong("PREV", previousDump)
        logLong("CUR", currentDump)
    }

    private fun StringBuilder.walk(
        node: AccessibilityNodeData,
        depth: Int,
    ) {
        val b = node.bounds
        append("  ".repeat(depth)).append(node.id).append(' ').append(node.className)
        append(" [${b.left},${b.top},${b.right},${b.bottom}] vis=${node.visible}")
        node.resourceId?.let { append(" rid=").append(it) }
        node.contentDescription?.let { append(" cd=").append(it.take(24)) }
        node.text?.let { append(" t=").append(it.take(24)) }
        append(" n=").append(node.children.size).append('\n')
        node.children.forEach { walk(it, depth + 1) }
    }

    private fun logLong(
        prefix: String,
        text: String,
    ) {
        text.lines().chunked(LINES_PER_ENTRY).forEachIndexed { i, chunk ->
            Log.w(TAG, "$prefix[$i]\n" + chunk.joinToString("\n"))
        }
    }
}
