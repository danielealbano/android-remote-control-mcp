package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.view.WindowManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ScreenAwakeOverlayTest {
    private val windows = mockk<WindowManager>(relaxUnitFun = true)
    private val power = mockk<PowerManager>()
    private val keyguard = mockk<KeyguardManager>()
    private val view = mockk<View>()
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    private val overlay = ScreenAwakeOverlay(windows, power, keyguard, ::schedule) { view }

    /** Keeps the action to run it on demand, and gives back what removes it, as the main-thread schedule does. */
    private fun schedule(
        delay: Long,
        action: () -> Unit,
    ): () -> Unit {
        val entry = delay to action
        scheduled += entry
        return { scheduled.remove(entry) }
    }

    private fun runNextScheduled() = scheduled.removeAt(0).second()

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { power.isInteractive } returns true
        every { keyguard.isKeyguardLocked } returns false
        every { view.isLaidOut } returns true
    }

    @AfterEach
    fun tearDown() = unmockkStatic(Log::class)

    @Test
    fun `server observer cancels a hold when sleep occurs during accessibility disconnect`() {
        val receiver = slot<BroadcastReceiver>()
        val context = mockk<Context>(relaxUnitFun = true)
        every { context.applicationContext } returns context
        every { context.getSystemService(Context.POWER_SERVICE) } returns power
        every { context.getSystemService(Context.KEYGUARD_SERVICE) } returns keyguard
        every {
            context.registerReceiver(capture(receiver), any<IntentFilter>(), Context.RECEIVER_NOT_EXPORTED)
        } returns null
        val connection = ScreenAwakeConnection({ it() }, canRequest = { false })
        val observer = connection.observeScreenState(context)
        observer.start()
        connection.connect(overlay)
        connection.setRequested(true)
        connection.disconnect(overlay)
        val screenOff = mockk<Intent> { every { action } returns Intent.ACTION_SCREEN_OFF }
        receiver.captured.onReceive(context, screenOff)
        connection.connect(overlay)
        verify(exactly = 1) { windows.updateViewLayout(view, any()) }
        observer.close()
    }

    @Test
    fun `new activity while disconnected and asleep cannot reappear after unlock`() {
        var eligible = false
        val connection = ScreenAwakeConnection({ it() }, canRequest = { eligible }).apply { setEnabled(true) }
        connection.setRequested(true)
        eligible = true
        connection.connect(overlay)
        verify(exactly = 0) { windows.updateViewLayout(any(), any()) }
        connection.setRequested(true)
        verify(exactly = 1) { windows.updateViewLayout(view, any()) }
    }

    @Test
    fun `idle and disabled refresh do not query power state`() {
        val check = mockk<() -> Boolean>()
        val connection = ScreenAwakeConnection({ it() }, check)
        connection.connect(overlay)
        connection.refresh()
        overlay.refresh()
        verify(exactly = 0) {
            check()
            power.isInteractive
            keyguard.isKeyguardLocked
            windows.addView(any(), any())
        }
    }

    @Test
    fun `locked or sleeping device never activates the attached window`() {
        overlay.attach()
        every { keyguard.isKeyguardLocked } returns true
        overlay.setRequested(true)
        every { keyguard.isKeyguardLocked } returns false
        every { power.isInteractive } returns false
        overlay.refresh()
        verify(exactly = 0) { windows.updateViewLayout(any(), any()) }
    }

    @Test
    fun `manual sleep clears the hold and unlocking cannot restore it`() {
        overlay.attach()
        overlay.setRequested(true)
        every { power.isInteractive } returns false
        overlay.refresh()
        every { power.isInteractive } returns true
        overlay.refresh()
        verify(exactly = 2) { windows.updateViewLayout(view, any()) }
        overlay.setRequested(true)
        verify(exactly = 3) { windows.updateViewLayout(view, any()) }
        verify(exactly = 1) { windows.addView(view, any()) }
        verify(exactly = 0) { windows.removeView(view) }
    }

    @Test
    fun `keyguard clears the existing hold`() {
        overlay.attach()
        overlay.setRequested(true)
        every { keyguard.isKeyguardLocked } returns true
        overlay.refresh()
        verify(exactly = 2) { windows.updateViewLayout(view, any()) }
    }

    @Test
    fun `sleep cancels the connection request across a later reconnect`() {
        val connection = ScreenAwakeConnection({ it() }, canRequest = { true }).apply { setEnabled(true) }
        connection.connect(overlay)
        connection.setRequested(true)
        every { power.isInteractive } returns false
        connection.refresh()
        connection.disconnect(overlay)
        every { power.isInteractive } returns true
        connection.connect(overlay)
        verify(exactly = 2) { windows.updateViewLayout(view, any()) }
        connection.setRequested(true)
        verify(exactly = 3) { windows.updateViewLayout(view, any()) }
    }

    @Test
    fun `request made while locked is not revived on unlock`() {
        val connection = ScreenAwakeConnection({ it() }, canRequest = { true }).apply { setEnabled(true) }
        connection.connect(overlay)
        every { keyguard.isKeyguardLocked } returns true
        connection.setRequested(true)
        every { keyguard.isKeyguardLocked } returns false
        connection.refresh()
        verify(exactly = 0) { windows.updateViewLayout(any(), any()) }
    }

    @Test
    fun `failed attach is not retried on events or tool calls`() {
        every { windows.addView(view, any()) } throws IllegalStateException("unavailable")
        overlay.attach()
        overlay.refresh()
        overlay.setRequested(true)
        overlay.setRequested(false)
        overlay.setRequested(true)
        overlay.close()
        verify(exactly = 1) { windows.addView(view, any()) }
        verify(exactly = 0) { windows.removeView(view) }
    }

    @Test
    fun `reconnect reapplies a pending hold and old destruction cannot detach replacement`() {
        val connection = ScreenAwakeConnection({ it() }, canRequest = { true }).apply { setEnabled(true) }
        val replacement = mockk<ScreenAwakeOverlay>(relaxUnitFun = true)
        every { replacement.setRequested(any()) } answers { firstArg() }
        connection.setRequested(true)
        connection.connect(overlay)
        connection.disconnect(overlay)
        connection.connect(replacement)
        verify(exactly = 1) { replacement.setRequested(true) }
        connection.disconnect(overlay)
        connection.setRequested(false)
        verify(exactly = 1) { replacement.setRequested(false) }
    }

    @Test
    fun `reconnect reapplies active request and stale queued update cannot change replacement`() {
        val pending = mutableListOf<() -> Unit>()
        val connection = ScreenAwakeConnection({ pending += it }, canRequest = { true })
        connection.setEnabled(true)
        pending.removeAt(0).invoke()
        val replacement = mockk<ScreenAwakeOverlay>(relaxUnitFun = true)
        every { replacement.setRequested(any()) } answers { firstArg() }
        connection.connect(overlay)
        connection.setRequested(true)
        pending.removeAt(0).invoke()
        verify(exactly = 1) { windows.addView(view, any()) }
        connection.setRequested(false)
        connection.connect(replacement)
        pending.removeAt(0).invoke()
        verify(exactly = 0) { replacement.setRequested(true) }
        verify(exactly = 1) { replacement.setRequested(false) }
        connection.disconnect(overlay)
        connection.setRequested(false)
        pending.removeAt(0).invoke()
        verify(exactly = 2) { replacement.setRequested(false) }
    }

    @Test
    fun `a hold set before the window is laid out is applied again once it is, and once more`() {
        val keepOnSeen = recordKeepOnFlag()
        overlay.attach()
        every { view.isLaidOut } returns false
        overlay.setRequested(true)
        assertEquals(listOf(1000L), scheduled.map { it.first })
        runNextScheduled()
        assertEquals(listOf(true), keepOnSeen)
        assertEquals(listOf(1000L), scheduled.map { it.first })
        every { view.isLaidOut } returns true
        runNextScheduled()
        assertEquals(listOf(1000L), scheduled.map { it.first })
        runNextScheduled()
        assertEquals(listOf(true, true, true), keepOnSeen)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun `a hold set just before the first layout is applied twice more even when the layout beats the first check`() {
        val keepOnSeen = recordKeepOnFlag()
        overlay.attach()
        every { view.isLaidOut } returns false
        overlay.setRequested(true)
        every { view.isLaidOut } returns true
        runNextScheduled()
        assertEquals(listOf(1000L), scheduled.map { it.first })
        runNextScheduled()
        assertEquals(listOf(true, true, true), keepOnSeen)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun `a hold set on a laid out window is applied once more a second later`() {
        val keepOnSeen = recordKeepOnFlag()
        overlay.attach()
        overlay.setRequested(true)
        assertEquals(listOf(1000L), scheduled.map { it.first })
        runNextScheduled()
        assertEquals(listOf(true, true), keepOnSeen)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun `ending the hold or closing the window cancels the later application`() {
        overlay.attach()
        overlay.setRequested(true)
        overlay.setRequested(false)
        assertTrue(scheduled.isEmpty())
        overlay.setRequested(true)
        assertEquals(1, scheduled.size)
        overlay.close()
        assertTrue(scheduled.isEmpty())
        verify(exactly = 3) { windows.updateViewLayout(view, any()) }
        verify(exactly = 1) { windows.removeView(view) }
    }

    @Test
    fun `a failed update when the hold is set closes the window and schedules nothing`() {
        every { windows.updateViewLayout(view, any()) } throws IllegalStateException("gone")
        overlay.attach()
        assertFalse(overlay.setRequested(true))
        verify(exactly = 1) { windows.removeView(view) }
        assertTrue(scheduled.isEmpty())
        assertFalse(overlay.setRequested(true))
        verify(exactly = 1) { windows.updateViewLayout(view, any()) }
    }

    @Test
    fun `a failed later application closes the window and schedules nothing more`() {
        overlay.attach()
        overlay.setRequested(true)
        every { windows.updateViewLayout(view, any()) } throws IllegalStateException("gone")
        runNextScheduled()
        verify(exactly = 2) { windows.updateViewLayout(view, any()) }
        verify(exactly = 1) { windows.removeView(view) }
        assertTrue(scheduled.isEmpty())
        overlay.setRequested(true)
        verify(exactly = 2) { windows.updateViewLayout(view, any()) }
    }

    @Test
    fun `a window attached after a closed one is the only one its later application updates`() {
        val views = mutableListOf<View>()
        val reattaching =
            ScreenAwakeOverlay(windows, power, keyguard, ::schedule) {
                mockk<View> { every { isLaidOut } returns true }.also { views += it }
            }
        reattaching.attach()
        reattaching.setRequested(true)
        reattaching.close()
        reattaching.attach()
        reattaching.setRequested(true)
        assertEquals(1, scheduled.size)
        runNextScheduled()
        verify(exactly = 1) { windows.updateViewLayout(views[0], any()) }
        verify(exactly = 2) { windows.updateViewLayout(views[1], any()) }
        verify(exactly = 0) { windows.removeView(views[1]) }
    }

    /** Records, at each update of the window, whether it asked to keep the screen on. */
    private fun recordKeepOnFlag(): List<Boolean> {
        val seen = mutableListOf<Boolean>()
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        every { windows.updateViewLayout(view, any()) } answers {
            seen += secondArg<WindowManager.LayoutParams>().flags and keepOn != 0
        }
        return seen
    }
}
