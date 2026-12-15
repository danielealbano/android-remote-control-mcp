package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.view.WindowManager
import android.widget.TextView
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ToolCallIndicatorWindow")
class ToolCallIndicatorWindowTest {
    private val windowManager = mockk<WindowManager>(relaxed = true)
    private val params = mockk<WindowManager.LayoutParams>()
    private val views = mutableListOf<TextView>()
    private val window =
        ToolCallIndicatorWindow(windowManager, { mockk<TextView>(relaxed = true).also(views::add) }, { params })

    @Test
    fun `attach adds the window once, hidden`() {
        val first = window.attach()

        val second = window.attach()

        assertSame(first, second)
        val view = views.single()
        verify(exactly = 1) { windowManager.addView(view, params) }
        // Hidden before it is added, so it never shows for a frame
        verifyOrder {
            view.alpha = 0f
            windowManager.addView(view, params)
        }
    }

    @Test
    fun `tool calls only show and hide the attached window, never adding or removing it`() {
        window.attach()

        repeat(CALLS) {
            window.show(TEXT)
            window.hide()
        }

        val view = views.single()
        verify(exactly = 1) { windowManager.addView(any(), any()) }
        verify(exactly = 0) { windowManager.removeView(any()) }
        verifyOrder {
            view.text = TEXT
            view.alpha = 1f
            view.alpha = 0f
        }
    }

    @Test
    fun `waiting changes only the attached window text and alpha`() {
        window.attach()
        window.show(TEXT)
        window.showWaiting(WAITING_TEXT)
        window.show(TEXT)
        window.hide()

        val view = views.single()
        verify(exactly = 1) { windowManager.addView(view, params) }
        verify(exactly = 0) { windowManager.removeView(any()) }
        verifyOrder {
            view.text = WAITING_TEXT
            view.alpha = 0.8f
            view.text = TEXT
            view.alpha = 1f
            view.alpha = 0f
        }
    }

    @Test
    fun `a call while no window is attached shows nothing and adds no window`() {
        window.show(TEXT)

        assertTrue(views.isEmpty())
        verify(exactly = 0) { windowManager.addView(any(), any()) }
    }

    @Test
    fun `hide while no window is attached does nothing`() {
        window.hide()

        assertTrue(views.isEmpty())
        verify(exactly = 0) { windowManager.addView(any(), any()) }
    }

    @Test
    fun `remove takes the window away once, and a later call does not add it back`() {
        window.attach()

        window.remove()
        window.remove()
        window.show(TEXT)

        verify(exactly = 1) { windowManager.removeView(views.single()) }
        verify(exactly = 1) { windowManager.addView(any(), any()) }
    }

    /** The first add throws, the next ones succeed. */
    private fun refuseFirstAdd() {
        var refuse = true
        every { windowManager.addView(any(), any()) } answers {
            if (refuse) {
                refuse = false
                throw IllegalStateException("refused")
            }
        }
    }

    @Test
    fun `a refused add returns no view and leaves no window`() {
        refuseFirstAdd()

        val attached = window.attach()

        assertNull(attached)
        verify(exactly = 1) { windowManager.addView(any(), any()) }
    }

    @Test
    fun `after a refused add a call adds nothing, and the next attach adds the window`() {
        refuseFirstAdd()
        window.attach()

        window.show(TEXT)
        window.attach()

        verify(exactly = 2) { windowManager.addView(any(), any()) }
        verify(exactly = 0) { views[0].alpha = 1f }
        verify { windowManager.addView(views[1], params) }
    }

    @Test
    fun `a refused remove is swallowed, and the window counts as gone`() {
        every { windowManager.removeView(any()) } throws IllegalArgumentException("not attached")
        window.attach()
        window.remove()

        window.attach()

        verify(exactly = 2) { windowManager.addView(any(), any()) }
    }

    private companion object {
        const val CALLS = 3
        const val WAITING_TEXT = "Waiting for the next action"
        const val TEXT = "MCP controlling · Tap"
    }
}
