package com.danielealbano.androidremotecontrolmcp.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppScreensTest {
    private val screens = AppScreens()

    @Test
    fun `the first main screen to start opens the app, and so does each start after all stopped`() {
        assertFalse(screens.anyStarted)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())
        assertTrue(screens.anyStarted)

        screens.onStopped(changingConfigurations = false)
        assertFalse(screens.anyStarted)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `a screen recreated by a configuration change does not open the app, the next start after a stop does`() {
        screens.onStarted()

        screens.onStopped(changingConfigurations = true)
        assertEquals(AppScreens.Start.RECREATED, screens.onStarted())

        screens.onStopped(changingConfigurations = false)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `going back to the screen under another one does not open the app`() {
        screens.onStarted()
        screens.onStopped(changingConfigurations = false)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())

        // Back: the screen under it starts before the top one stops
        assertEquals(AppScreens.Start.ALREADY_SHOWN, screens.onStarted())
        screens.onStopped(changingConfigurations = false)
        assertTrue(screens.anyStarted)
    }

    @Test
    fun `a recreation while another screen shows is used up, so the next opening still counts`() {
        screens.onStarted()
        screens.onStarted()

        screens.onStopped(changingConfigurations = true)
        assertEquals(AppScreens.Start.ALREADY_SHOWN, screens.onStarted())

        screens.onStopped(changingConfigurations = false)
        screens.onStopped(changingConfigurations = false)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `going back to the main screen from an approval screen over it does not open the app`() {
        val approval = LifecycleRegistry.createUnsafe(mockk<LifecycleOwner>())
        screens.track(approval) { false }
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())

        // The approval screen opens over the main screen, which stops
        approval.currentState = Lifecycle.State.STARTED
        screens.onStopped(changingConfigurations = false)
        assertTrue(screens.anyStarted)

        // Done: the main screen starts again before the approval screen stops
        assertEquals(AppScreens.Start.ALREADY_SHOWN, screens.onStarted())
        approval.currentState = Lifecycle.State.DESTROYED
        assertTrue(screens.anyStarted)

        // The approval screen's stop was counted: leaving and opening the app again opens it
        screens.onStopped(changingConfigurations = false)
        assertFalse(screens.anyStarted)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `a stop without a start never makes the count negative`() {
        screens.onStopped(changingConfigurations = false)

        assertFalse(screens.anyStarted)
        assertEquals(AppScreens.Start.APP_OPENED, screens.onStarted())
        assertTrue(screens.anyStarted)
    }
}
