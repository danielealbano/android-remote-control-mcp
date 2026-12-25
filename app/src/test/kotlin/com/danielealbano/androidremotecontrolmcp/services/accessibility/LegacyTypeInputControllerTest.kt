package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.SurroundingText
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.mcp.tools.typeCharByChar
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.runs
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * The Android 12 fallback [TypeInputController]: a mock accessibility tree holds one focused editable node whose
 * text and selection behave like a real text field driven by `ACTION_SET_TEXT` and `ACTION_SET_SELECTION`.
 */
@Suppress("DEPRECATION")
@DisplayName("LegacyTypeInputController")
class LegacyTypeInputControllerTest {
    private val provider = mockk<AccessibilityServiceProvider>()
    private val window = mockk<AccessibilityWindowInfo>()
    private val root = mockk<AccessibilityNodeInfo>()
    private val node = mockk<AccessibilityNodeInfo>()
    private val controller =
        LegacyTypeInputController(provider) { text, selectionStart, selectionEnd, offset ->
            mockk<SurroundingText> {
                every { getText() } returns text
                every { getSelectionStart() } returns selectionStart
                every { getSelectionEnd() } returns selectionEnd
                every { getOffset() } returns offset
            }
        }

    private var fieldText = ""
    private var selectionStart = 0
    private var selectionEnd = 0
    private var focused = true
    private var serviceReady = true
    private var isPassword = false
    private var hint = ""
    private var showingHint = false
    private var textWrites = 0

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private val bundleStrings = mutableMapOf<String, CharSequence>()
    private val bundleInts = mutableMapOf<String, Int>()

    @Suppress("LongMethod")
    @BeforeEach
    fun setUp() {
        every { provider.isReady() } answers { serviceReady }
        every { provider.clearFrameworkNodeCache() } just runs
        every { provider.getAccessibilityWindows() } answers {
            if (focused) listOf(window) else emptyList()
        }
        every { provider.getRootNode() } returns null
        every { window.root } returns root
        every { window.recycle() } just runs
        every { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } answers { if (focused) node else null }
        every { root.recycle() } just runs
        every { node.isEditable } returns true
        // TextView reports its hint through node.text while the field is empty (isShowingHintText true).
        every { node.text } answers { if (fieldText.isEmpty() && !showingHint) hint else fieldText }
        every { node.isShowingHintText } answers { showingHint || (fieldText.isEmpty() && hint.isNotEmpty()) }
        every { node.refresh() } answers { true }
        every { node.textSelectionStart } answers { selectionStart }
        every { node.textSelectionEnd } answers { selectionEnd }
        every { node.isPassword } answers { isPassword }
        every { node.recycle() } just runs

        // android.os.Bundle is a JVM stub here (put/get do nothing), so give the constructor a working store.
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putCharSequence(any(), any()) } answers {
            bundleStrings[firstArg()] = secondArg()
            self as Bundle
        }
        every { anyConstructed<Bundle>().getCharSequence(any()) } answers { bundleStrings[firstArg()] }
        every { anyConstructed<Bundle>().putInt(any(), any()) } answers {
            bundleInts[firstArg()] = secondArg()
            self as Bundle
        }
        every { anyConstructed<Bundle>().getInt(any()) } answers { bundleInts[firstArg()] ?: 0 }

        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } answers {
            textWrites++
            fieldText =
                bundleStrings[AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE]?.toString() ?: ""
            // A real field moves the cursor when its text is replaced; ACTION_SET_SELECTION places it after.
            selectionStart = fieldText.length
            selectionEnd = fieldText.length
            true
        }
        // TextView returns false from ACTION_SET_SELECTION when the selection is already exactly there.
        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, any()) } answers {
            val start = bundleInts[AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT] ?: 0
            val end = bundleInts[AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT] ?: 0
            if (start == selectionStart && end == selectionEnd) {
                false
            } else {
                selectionStart = start
                selectionEnd = end
                true
            }
        }
    }

    private fun keyEvent(code: Int): KeyEvent = mockk { every { keyCode } returns code }

    private fun field(
        text: String,
        start: Int = text.length,
        end: Int = start,
    ) {
        fieldText = text
        selectionStart = start
        selectionEnd = end
    }

    @Test
    fun `isReady is true with a focused editable node and false without one`() {
        assertTrue(controller.isReady())

        focused = false
        assertFalse(controller.isReady())

        focused = true
        serviceReady = false
        assertFalse(controller.isReady())
    }

    @Test
    fun `commitText inserts at the cursor and moves the cursor after the committed text`() {
        field("ab")

        assertTrue(controller.commitText("c", 1))

        assertEquals("abc", fieldText)
        assertEquals(3, selectionStart)
        assertEquals(3, selectionEnd)
    }

    @Test
    fun `commitText replaces the selected range`() {
        field("hello", start = 1, end = 3)

        assertTrue(controller.commitText("X", 1))

        assertEquals("hXlo", fieldText)
        assertEquals(2, selectionStart)
        assertEquals(2, selectionEnd)
    }

    @Test
    fun `commitText with negative cursor position counts from the start of the committed text`() {
        field("0123456789", start = 5)

        assertTrue(controller.commitText("XYZ", -2))

        assertEquals("01234XYZ56789", fieldText)
        // The committed text starts at index 5; -2 counts two characters before its start.
        assertEquals(3, selectionStart)
        assertEquals(3, selectionEnd)
    }

    @Test
    fun `commitText returns false when no editable node is focused`() {
        focused = false

        assertFalse(controller.commitText("a", 1))
    }

    @Test
    fun `setSelection places the selection and rejects out-of-range positions`() {
        field("abc")

        assertTrue(controller.setSelection(1, 2))
        assertEquals(1, selectionStart)
        assertEquals(2, selectionEnd)

        assertFalse(controller.setSelection(0, 4))
        assertFalse(controller.setSelection(-1, 0))
        assertEquals(1, selectionStart)
    }

    @Test
    fun `getSurroundingText returns the window before and after the selection with its offset`() {
        field("abcdef", start = 3, end = 4)

        val window = controller.getSurroundingText(2, 1, 0)!!

        assertEquals("bcde", window.text.toString())
        assertEquals(2, window.selectionStart)
        assertEquals(3, window.selectionEnd)
        assertEquals(1, window.offset)
    }

    @Test
    fun `getSurroundingText clamps the window at the field edges`() {
        field("abc", start = 0, end = 0)

        val window = controller.getSurroundingText(5, 10, 0)!!

        assertEquals("abc", window.text.toString())
        assertEquals(0, window.selectionStart)
        assertEquals(0, window.selectionEnd)
        assertEquals(0, window.offset)
    }

    @Test
    fun `getSurroundingText returns null without a focused field`() {
        focused = false

        assertNull(controller.getSurroundingText(1, 1, 0))
    }

    @Test
    fun `an empty field reports empty text even when the view exposes a hint through node text`() {
        hint = "Search"
        field("")

        assertTrue(controller.isReady())
        val window = controller.getSurroundingText(10, 10, 0)
        assertEquals("", window?.text?.toString())
        assertTrue(controller.setSelection(0, 0))
    }

    @Test
    fun `setSelection succeeds when the selection is already at the requested position`() {
        field("abc", start = 0, end = 0)

        // TextView's ACTION_SET_SELECTION returns false when asked to move to where the selection already is.
        assertTrue(controller.setSelection(0, 0))
    }

    @Test
    fun `commitText retains the caret at the end when the selection does not move`() {
        field("ab")

        assertTrue(controller.commitText("c", 1))

        assertEquals("abc", fieldText)
        assertEquals(3, selectionStart)
    }

    @Test
    fun `selectAll succeeds when the whole field is already selected`() {
        field("abc", start = 0, end = 3)

        assertTrue(controller.performContextMenuAction(android.R.id.selectAll))
    }

    @Test
    fun `performContextMenuAction selectAll selects the whole field`() {
        field("abc", start = 1, end = 1)

        assertTrue(controller.performContextMenuAction(android.R.id.selectAll))

        assertEquals(0, selectionStart)
        assertEquals(3, selectionEnd)
        assertFalse(controller.performContextMenuAction(android.R.id.copy))
    }

    @Test
    fun `deleteSurroundingText removes text around the selection`() {
        field("abcdef", start = 3, end = 3)

        assertTrue(controller.deleteSurroundingText(1, 2))

        assertEquals("abf", fieldText)
        assertEquals(2, selectionStart)
        assertEquals(2, selectionEnd)
    }

    @Test
    fun `sendKeyEvent DEL removes the selection or the character before the cursor`() {
        field("abc", start = 3, end = 3)
        assertTrue(controller.sendKeyEvent(keyEvent(KeyEvent.KEYCODE_DEL)))
        assertEquals("ab", fieldText)

        field("abcdef", start = 1, end = 3)
        assertTrue(controller.sendKeyEvent(keyEvent(KeyEvent.KEYCODE_DEL)))
        assertEquals("adef", fieldText)
    }

    @Test
    fun `sendKeyEvent rejects keys it does not handle`() {
        // ENTER calls AccessibilityAction.ACTION_IME_ENTER, whose JVM stub is null, so it is not asserted here.
        assertFalse(controller.sendKeyEvent(keyEvent(KeyEvent.KEYCODE_A)))
        assertFalse(controller.sendKeyEvent(keyEvent(KeyEvent.KEYCODE_TAB)))
    }

    @Test
    fun `isPasswordInput reflects the focused node`() {
        assertFalse(controller.isPasswordInput())

        isPassword = true
        assertTrue(controller.isPasswordInput())

        focused = false
        assertFalse(controller.isPasswordInput())
    }

    @Test
    fun `typeCharByChar types ASCII, accented and emoji code points through the legacy controller`() =
        runTest {
            field("")

            typeCharByChar("hé😀", typingSpeed = 10, typingSpeedVariance = 0, controller)

            assertEquals("hé😀", fieldText)
            assertEquals(fieldText.length, selectionStart)
            assertEquals(fieldText.length, selectionEnd)
        }

    @Test
    fun `append-tool flow positions the cursor and reads the field content back`() =
        runTest {
            field("start")

            assertTrue(controller.setSelection(fieldText.length, fieldText.length))
            typeCharByChar(" +á", typingSpeed = 10, typingSpeedVariance = 0, controller)

            val wholeField = controller.getSurroundingText(10000, 10000, 0)!!
            assertEquals("start +á", wholeField.text.toString())
            assertEquals(0, wholeField.offset)
        }

    @Test
    fun `typeCharByChar applies the whole text in one field write on Android 12`() =
        runTest {
            field("")

            typeCharByChar("hé😀", typingSpeed = 250, typingSpeedVariance = 50, controller)

            assertEquals("hé😀", fieldText)
            assertEquals(1, textWrites)
            assertEquals(fieldText.length, selectionStart)
            assertEquals(fieldText.length, selectionEnd)
        }

    @Test
    fun `typeCharByChar fails when the text does not land on Android 12`() =
        runTest {
            field("")
            every { node.isEditable } returns true
            // The field drops whatever is written to it.
            every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } returns true

            val error =
                assertThrows<McpToolException.ActionFailed> {
                    typeCharByChar("abc", typingSpeed = 10, typingSpeedVariance = 0, controller)
                }
            assertTrue(error.message!!.contains("Text not applied"))
        }

    @Test
    fun `commitText replaces the field's contents with the whole argument and moves the caret after it`() {
        field("ab", start = 0, end = 1)

        assertTrue(controller.commitText("xyz", 1))

        assertEquals("xyzb", fieldText)
        assertEquals(3, selectionStart)
    }

    @Test
    fun `SurroundingText offset composes with selection like the InputConnection contract`() {
        field("0123456789", start = 5, end = 5)

        val window: SurroundingText = controller.getSurroundingText(2, 2, 0)!!

        // offset + selectionStart is the cursor in the whole field (see readPieceAt in TextInputTools)
        assertEquals(5, window.offset + window.selectionStart)
        assertEquals("3456", window.text.toString())
    }
}
