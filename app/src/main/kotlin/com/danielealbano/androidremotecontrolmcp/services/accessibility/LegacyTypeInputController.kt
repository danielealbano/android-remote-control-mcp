package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.SurroundingText
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.mcp.tools.findFocusedEditableNode
import kotlin.math.max
import kotlin.math.min

/**
 * [TypeInputController] for Android 12 and below (API < 33), where the AccessibilityService's
 * `InputMethod` editor and `AccessibilityInputConnection` do not exist.
 *
 * It drives the same typing tools through the focused editable [AccessibilityNodeInfo]: text changes
 * are applied with `ACTION_SET_TEXT` and the cursor with `ACTION_SET_SELECTION`, and the field's
 * text and selection are read back from the node to answer `getSurroundingText`.
 *
 * **Trade-off**: unlike [TypeInputControllerImpl], text is applied in one step as a whole-field
 * `ACTION_SET_TEXT` instead of being committed through the field's real input pipeline, so an app
 * watching text input (one that listens for text changes or relies on composing text from an IME)
 * can tell it apart from keyboard typing — the exact limitation the API 33 InputConnection path
 * removes on Android 13+. The tools keep their full behavior otherwise: same parameters and results,
 * offsets, replacement, clearing and verification all work the same.
 */
@Suppress("TooManyFunctions")
class LegacyTypeInputController(
    private val accessibilityServiceProvider: AccessibilityServiceProvider,
    private val newSurroundingText: (CharSequence, Int, Int, Int) -> SurroundingText = ::SurroundingText,
) : TypeInputController {
    private data class FieldSnapshot(
        val text: String,
        val selectionStart: Int,
        val selectionEnd: Int,
    )

    override val commitsTextInOneStep: Boolean = true

    override fun isReady(): Boolean = withFocusedNode(false) { true }

    override fun commitText(
        text: CharSequence,
        newCursorPosition: Int,
    ): Boolean =
        withFocusedNode(false) { node ->
            val field = snapshot(node)
            val newText = field.text.replaceRange(field.selectionStart, field.selectionEnd, text)
            if (!setText(node, newText)) return@withFocusedNode false

            val insertEnd = field.selectionStart + text.length
            val cursor =
                when {
                    newCursorPosition > 0 -> insertEnd + (newCursorPosition - 1)
                    newCursorPosition < 0 -> field.selectionStart + newCursorPosition
                    else -> field.selectionStart
                }.coerceIn(0, newText.length)
            positionSelection(node, cursor, cursor)
        }

    override fun setSelection(
        start: Int,
        end: Int,
    ): Boolean =
        withFocusedNode(false) { node ->
            val length = snapshot(node).text.length
            if (start !in 0..length || end !in 0..length) return@withFocusedNode false
            positionSelection(node, start, end)
        }

    override fun getSurroundingText(
        beforeLength: Int,
        afterLength: Int,
        flags: Int,
    ): SurroundingText? =
        withFocusedNode(null) { node ->
            val field = snapshot(node)
            val before = min(beforeLength.coerceAtLeast(0), field.selectionStart)
            val after = min(afterLength.coerceAtLeast(0), field.text.length - field.selectionEnd)
            val windowStart = field.selectionStart - before
            val windowText = field.text.substring(windowStart, field.selectionEnd + after)
            newSurroundingText(
                windowText,
                field.selectionStart - windowStart,
                field.selectionEnd - windowStart,
                windowStart,
            )
        }

    override fun performContextMenuAction(id: Int): Boolean {
        if (id != android.R.id.selectAll) return false
        return withFocusedNode(false) { node ->
            positionSelection(node, 0, snapshot(node).text.length)
        }
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean =
        withFocusedNode(false) { node ->
            when (event.keyCode) {
                KeyEvent.KEYCODE_DEL -> {
                    val field = snapshot(node)
                    val hasSelection = field.selectionStart != field.selectionEnd
                    deleteRange(node, beforeLength = if (hasSelection) 0 else 1, afterLength = 0)
                }

                KeyEvent.KEYCODE_ENTER -> {
                    node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }

                else -> {
                    false
                }
            }
        }

    override fun deleteSurroundingText(
        beforeLength: Int,
        afterLength: Int,
    ): Boolean = withFocusedNode(false) { node -> deleteRange(node, beforeLength, afterLength) }

    override fun isPasswordInput(): Boolean = withFocusedNode(false) { node -> node.isPassword }

    /**
     * Runs [block] on the currently input-focused editable node, recycling the node afterwards.
     * Returns [default] when no editable node has input focus or the accessibility service is not ready.
     */
    private inline fun <T> withFocusedNode(
        default: T,
        block: (AccessibilityNodeInfo) -> T,
    ): T {
        val node = focusedNodeOrNull() ?: return default
        return try {
            block(node)
        } finally {
            @Suppress("DEPRECATION")
            node.recycle()
        }
    }

    private fun focusedNodeOrNull(): AccessibilityNodeInfo? {
        if (!accessibilityServiceProvider.isReady()) return null
        return try {
            findFocusedEditableNode(accessibilityServiceProvider)
        } catch (_: McpToolException.PermissionDenied) {
            null
        }
    }

    private fun snapshot(node: AccessibilityNodeInfo): FieldSnapshot {
        // An empty field reports its hint through node.text (TextView.getTextForAccessibility returns the hint
        // while isShowingHintText is true), so the hint must not be read or edited as the field's contents.
        val text = if (node.isShowingHintText) "" else node.text?.toString() ?: ""
        val rawStart = node.textSelectionStart
        val rawEnd = node.textSelectionEnd
        val start = if (rawStart in 0..text.length) rawStart else text.length
        val end = if (rawEnd in 0..text.length) rawEnd else start
        return FieldSnapshot(text, min(start, end), max(start, end))
    }

    private fun setText(
        node: AccessibilityNodeInfo,
        text: String,
    ): Boolean =
        node.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            },
        )

    /**
     * Moves the caret/selection to [start]..[end]. TextView's ACTION_SET_SELECTION returns false when the
     * selection is already exactly there (an empty field at 0..0, the caret after ACTION_SET_TEXT at the end
     * of the new text, or a repeated position), so a false result is confirmed against the refreshed node
     * instead of being reported as a lost input connection.
     */
    private fun positionSelection(
        node: AccessibilityNodeInfo,
        start: Int,
        end: Int,
    ): Boolean = setSelectionOn(node, start, end) || selectionIsAt(node, start, end)

    /** Refreshes the node and reports whether its selection is now at [start]..[end]. */
    private fun selectionIsAt(
        node: AccessibilityNodeInfo,
        start: Int,
        end: Int,
    ): Boolean {
        node.refresh()
        val after = snapshot(node)
        return after.selectionStart == start && after.selectionEnd == end
    }

    private fun setSelectionOn(
        node: AccessibilityNodeInfo,
        start: Int,
        end: Int,
    ): Boolean =
        node.performAction(
            AccessibilityNodeInfo.ACTION_SET_SELECTION,
            Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
            },
        )

    private fun deleteRange(
        node: AccessibilityNodeInfo,
        beforeLength: Int,
        afterLength: Int,
    ): Boolean {
        val field = snapshot(node)
        val start = (field.selectionStart - beforeLength.coerceAtLeast(0)).coerceAtLeast(0)
        val end = (field.selectionEnd + afterLength.coerceAtLeast(0)).coerceAtMost(field.text.length)
        val newText = field.text.removeRange(start, end)
        if (!setText(node, newText)) return false
        return positionSelection(node, start, start)
    }
}
