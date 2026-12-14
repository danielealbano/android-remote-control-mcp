package com.danielealbano.androidremotecontrolmcp.services.power

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("ScreenWakerImpl")
class ScreenWakerImplTest {
    private lateinit var context: Context
    private lateinit var powerManager: PowerManager
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var screenWaker: ScreenWakerImpl

    @BeforeEach
    fun setUp() {
        context = mockk(relaxed = true)
        powerManager = mockk()
        keyguardManager = mockk()
        every { context.getSystemService(PowerManager::class.java) } returns powerManager
        every { context.getSystemService(KeyguardManager::class.java) } returns keyguardManager
        screenWaker = ScreenWakerImpl(context)
    }

    private fun stubState(
        interactive: Boolean,
        lockScreenShowing: Boolean,
        deviceLocked: Boolean,
    ) {
        every { powerManager.isInteractive } returns interactive
        every { keyguardManager.isKeyguardLocked } returns lockScreenShowing
        every { keyguardManager.isDeviceLocked } returns deviceLocked
    }

    /** The wake activity turns the screen on, and dismisses the lock screen when [dismisses], as it launches. */
    private fun wakeActivityTurnsScreenOn(dismisses: Boolean) {
        every { context.startActivity(any()) } answers {
            every { powerManager.isInteractive } returns true
            if (dismisses) every { keyguardManager.isKeyguardLocked } returns false
        }
    }

    @Test
    fun `screen already on and unlocked launches nothing`() =
        runTest {
            stubState(interactive = true, lockScreenShowing = false, deviceLocked = false)

            assertEquals(WakeScreenOutcome.UNLOCKED, screenWaker.wakeScreen().getOrThrow())
            verify(exactly = 0) { context.startActivity(any()) }
        }

    @Test
    fun `screen already on with a locked device launches nothing`() =
        runTest {
            stubState(interactive = true, lockScreenShowing = true, deviceLocked = true)

            assertEquals(WakeScreenOutcome.LOCKED, screenWaker.wakeScreen().getOrThrow())
            verify(exactly = 0) { context.startActivity(any()) }
        }

    @Test
    fun `sleeping locked device is woken and stays locked`() =
        runTest {
            stubState(interactive = false, lockScreenShowing = true, deviceLocked = true)
            wakeActivityTurnsScreenOn(dismisses = false)

            assertEquals(WakeScreenOutcome.LOCKED, screenWaker.wakeScreen().getOrThrow())
            verify(exactly = 1) { context.startActivity(any()) }
        }

    @Test
    fun `sleeping device that needs no credentials is woken and unlocked`() =
        runTest {
            stubState(interactive = false, lockScreenShowing = true, deviceLocked = false)
            wakeActivityTurnsScreenOn(dismisses = true)

            assertEquals(WakeScreenOutcome.UNLOCKED, screenWaker.wakeScreen().getOrThrow())
            verify(exactly = 1) { context.startActivity(any()) }
        }

    @Test
    fun `lock screen left up on a screen already on is dismissed`() =
        runTest {
            stubState(interactive = true, lockScreenShowing = true, deviceLocked = false)
            wakeActivityTurnsScreenOn(dismisses = true)

            assertEquals(WakeScreenOutcome.UNLOCKED, screenWaker.wakeScreen().getOrThrow())
            verify(exactly = 1) { context.startActivity(any()) }
        }

    @Test
    fun `lock screen that is not dismissed is reported after the timeout`() =
        runTest {
            stubState(interactive = false, lockScreenShowing = true, deviceLocked = false)
            wakeActivityTurnsScreenOn(dismisses = false)

            assertEquals(WakeScreenOutcome.LOCK_SCREEN_NOT_DISMISSED, screenWaker.wakeScreen().getOrThrow())
            assertEquals(WakeScreenActivity.WAKE_TIMEOUT_MS, currentTime)
        }

    @Test
    fun `screen that stays off fails after the timeout`() =
        runTest {
            stubState(interactive = false, lockScreenShowing = true, deviceLocked = true)

            val result = screenWaker.wakeScreen()

            assertTrue(result.isFailure)
            assertEquals("The screen did not turn on", result.exceptionOrNull()?.message)
            assertEquals(WakeScreenActivity.WAKE_TIMEOUT_MS, currentTime)
        }

    @Test
    fun `refused launch fails without waiting`() =
        runTest {
            stubState(interactive = false, lockScreenShowing = true, deviceLocked = true)
            every { context.startActivity(any()) } throws SecurityException("not allowed")

            val result = screenWaker.wakeScreen()

            assertTrue(result.exceptionOrNull() is SecurityException)
            assertEquals(0L, currentTime)
        }
}
