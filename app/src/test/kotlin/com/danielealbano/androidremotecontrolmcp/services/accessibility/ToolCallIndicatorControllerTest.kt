package com.danielealbano.androidremotecontrolmcp.services.accessibility

import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ToolCallIndicatorController")
class ToolCallIndicatorControllerTest {
    /** Posted blocks, run when the test says so: the main thread of the service. */
    private val posted = mutableListOf<() -> Unit>()
    private val controller = ToolCallIndicatorController { posted += it }
    private val window = mockk<ToolCallIndicatorWindow>(relaxed = true)

    private fun runPosted() {
        val blocks = posted.toList()
        posted.clear()
        blocks.forEach { it() }
    }

    private fun connect(window: ToolCallIndicatorWindow = this.window) =
        controller.onConnected(window) { toolName -> "MCP controlling · $toolName" }

    @Test
    fun `turning it on attaches the connected service's window`() {
        connect()

        controller.setEnabled(true)
        runPosted()

        verify(exactly = 1) { window.attach() }
    }

    @Test
    fun `turning it off removes the window`() {
        connect()
        controller.setEnabled(true)
        runPosted()

        controller.setEnabled(false)
        runPosted()

        verify(exactly = 1) { window.remove() }
    }

    @Test
    fun `a call shows the tool's name on the window`() {
        connect()

        controller.show("tap")
        runPosted()

        verify(exactly = 1) { window.show("MCP controlling · tap") }
    }

    @Test
    fun `the end of a call hides the window and keeps it attached`() {
        connect()
        controller.setEnabled(true)
        runPosted()

        controller.hide()
        runPosted()

        verify(exactly = 1) { window.hide() }
        verify(exactly = 0) { window.remove() }
        // Only the attach of turning it on
        verify(exactly = 1) { window.attach() }
    }

    @Test
    fun `a service that connects while the indicator is on attaches its window at once`() {
        controller.setEnabled(true)
        runPosted()

        connect()

        verify(exactly = 1) { window.attach() }
    }

    @Test
    fun `a service that connects while the indicator is off leaves its window detached`() {
        connect()

        verify(exactly = 0) { window.attach() }
    }

    @Test
    fun `a service going away removes its window`() {
        connect()

        controller.onDisconnected()

        verify(exactly = 1) { window.remove() }
    }

    @Test
    fun `calls after the service went away touch no window`() {
        connect()
        controller.onDisconnected()

        controller.show("tap")
        controller.hide()
        runPosted()

        verify(exactly = 0) { window.show(any()) }
        verify(exactly = 0) { window.hide() }
    }

    @Test
    fun `a post that runs after a new service connected acts on the new window, not the old one`() {
        val oldWindow = mockk<ToolCallIndicatorWindow>(relaxed = true)
        connect(oldWindow)
        controller.setEnabled(true)
        controller.onDisconnected()
        connect()

        runPosted()

        verify(exactly = 0) { oldWindow.attach() }
        // Once by the connect (the indicator is on), once by the post
        verify(exactly = 2) { window.attach() }
    }
}
