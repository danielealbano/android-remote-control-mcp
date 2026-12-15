package com.danielealbano.androidremotecontrolmcp.services.accessibility

import com.danielealbano.androidremotecontrolmcp.mcp.tools.ReferenceCountedToolCallIndicator
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolCallIndicator
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ToolCallIndicatorController")
class ToolCallIndicatorControllerTest {
    private val posted = mutableListOf<() -> Unit>()
    private val scheduler = FakeScheduler()
    private val controller = ToolCallIndicatorController({ posted += it }, scheduler::schedule)
    private val window = mockk<ToolCallIndicatorWindow>(relaxed = true)

    private class FakeScheduler {
        private var now = 0L
        val jobs = mutableListOf<Job>()

        class Job(
            val deadline: Long,
            val block: () -> Unit,
            var cancelled: Boolean = false,
        )

        fun schedule(
            delay: Long,
            block: () -> Unit,
        ): () -> Unit {
            val job = Job(now + delay, block)
            jobs += job
            return { job.cancelled = true }
        }

        fun advance(milliseconds: Long) {
            now += milliseconds
            val ready = jobs.filter { it.deadline <= now }
            jobs.removeAll(ready.toSet())
            ready.filterNot { it.cancelled }.forEach { it.block() }
        }
    }

    private fun runPosted() {
        val blocks = posted.toList()
        posted.clear()
        blocks.forEach { it() }
    }

    private fun connect(window: ToolCallIndicatorWindow = this.window) =
        controller.onConnected(window, WAITING_TEXT) { toolName -> "MCP controlling · $toolName" }

    private fun start(waitSeconds: Int = WAIT_SECONDS) {
        controller.setEnabled(true, waitSeconds)
        runPosted()
        connect()
    }

    private fun finishCall(name: String = "tap") {
        controller.show(name)
        controller.finish()
        runPosted()
    }

    @Test
    fun `turning it on attaches the connected service's window`() {
        connect()
        controller.setEnabled(true, WAIT_SECONDS)
        runPosted()

        verify(exactly = 1) { window.attach() }
    }

    @Test
    fun `a service that connects with the indicator off leaves its window detached`() {
        connect()

        verify(exactly = 0) { window.attach() }
    }

    @Test
    fun `the last overlapping call shows waiting until its deadline`() {
        start()
        val indicator =
            ReferenceCountedToolCallIndicator(
                object : ToolCallIndicator {
                    override fun setEnabled(enabled: Boolean) = Unit

                    override fun onToolCallStarted(toolName: String) = controller.show(toolName)

                    override fun onToolCallFinished(toolName: String) = controller.finish()
                },
            )

        indicator.onToolCallStarted("tap")
        indicator.onToolCallStarted("swipe")
        indicator.onToolCallFinished("tap")
        runPosted()
        verify(exactly = 0) { window.showWaiting(any()) }

        indicator.onToolCallFinished("swipe")
        runPosted()
        scheduler.advance(WAIT_MILLIS - 1)
        verify(exactly = 0) { window.hide() }
        scheduler.advance(1)

        verifyOrder {
            window.attach()
            window.show("MCP controlling · tap")
            window.show("MCP controlling · swipe")
            window.showWaiting(WAITING_TEXT)
            window.hide()
        }
        verify(exactly = 1) { window.attach() }
        verify(exactly = 0) { window.remove() }
    }

    @Test
    fun `a new call cancels the pending hide and shows the new action`() {
        start()
        finishCall()
        val oldHide = scheduler.jobs.single()
        scheduler.advance(WAIT_MILLIS / 2)

        controller.show("swipe")
        runPosted()
        assertEquals(true, oldHide.cancelled)
        // Even a stale callback already queued for dispatch must not hide the active action.
        oldHide.block()
        scheduler.advance(WAIT_MILLIS)
        verify(exactly = 0) { window.hide() }
        verifyOrder {
            window.showWaiting(WAITING_TEXT)
            window.show("MCP controlling · swipe")
        }

        controller.finish()
        runPosted()
        scheduler.advance(WAIT_MILLIS)
        verify(exactly = 1) { window.hide() }
    }

    @Test
    fun `zero wait hides immediately and never schedules a timer`() {
        start(waitSeconds = 0)
        finishCall()

        verifyOrder {
            window.show("MCP controlling · tap")
            window.hide()
        }
        verify(exactly = 0) { window.showWaiting(any()) }
        assertEquals(0, scheduler.jobs.size)
    }

    @Test
    fun `turning it off cancels a pending hide, removes the window, and drops late calls`() {
        start()
        finishCall()
        val oldHide = scheduler.jobs.single()

        controller.setEnabled(false, WAIT_SECONDS)
        controller.show("swipe")
        controller.finish()
        runPosted()
        oldHide.block()
        scheduler.advance(WAIT_MILLIS)

        assertEquals(true, oldHide.cancelled)
        verify(exactly = 1) { window.remove() }
        verify(exactly = 1) { window.showWaiting(WAITING_TEXT) }
        verify(exactly = 0) { window.show("MCP controlling · swipe") }
        verify(exactly = 0) { window.hide() }
    }

    @Test
    fun `disconnect cancels the hide and queued calls never affect a replacement window`() {
        start()
        finishCall()
        val oldHide = scheduler.jobs.single()
        controller.show("swipe")
        controller.finish()

        controller.onDisconnected()
        val replacement = mockk<ToolCallIndicatorWindow>(relaxed = true)
        connect(replacement)
        runPosted()
        oldHide.block()
        scheduler.advance(WAIT_MILLIS)

        assertEquals(true, oldHide.cancelled)
        verify(exactly = 1) { window.remove() }
        verify(exactly = 1) { replacement.attach() }
        verify(exactly = 0) {
            replacement.show(any())
            replacement.showWaiting(any())
            replacement.hide()
        }
    }

    @Test
    fun `completion after reconnect cannot create a waiting banner without a call in the new connection`() {
        start()
        controller.show("tap")
        runPosted()

        controller.onDisconnected()
        val replacement = mockk<ToolCallIndicatorWindow>(relaxed = true)
        connect(replacement)
        controller.finish()
        runPosted()

        verify(exactly = 0) { replacement.showWaiting(any()) }
        assertEquals(0, scheduler.jobs.size)
    }

    private companion object {
        const val WAIT_SECONDS = 15
        const val WAIT_MILLIS = 15_000L
        const val WAITING_TEXT = "Waiting for the next action"
    }
}
