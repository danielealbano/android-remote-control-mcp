package com.danielealbano.androidremotecontrolmcp.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MainScreensTest {
    private val screens = MainScreens()

    @Test
    fun `the first main screen to start opens the app, and so does each start after all stopped`() {
        assertFalse(screens.anyStarted)
        assertEquals(MainScreens.Start.APP_OPENED, screens.onStarted())
        assertTrue(screens.anyStarted)

        screens.onStopped(changingConfigurations = false)
        assertFalse(screens.anyStarted)
        assertEquals(MainScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `a screen recreated by a configuration change does not open the app, the next start after a stop does`() {
        screens.onStarted()

        screens.onStopped(changingConfigurations = true)
        assertEquals(MainScreens.Start.RECREATED, screens.onStarted())

        screens.onStopped(changingConfigurations = false)
        assertEquals(MainScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `going back to the screen under another one does not open the app`() {
        screens.onStarted()
        screens.onStopped(changingConfigurations = false)
        assertEquals(MainScreens.Start.APP_OPENED, screens.onStarted())

        // Back: the screen under it starts before the top one stops
        assertEquals(MainScreens.Start.ALREADY_SHOWN, screens.onStarted())
        screens.onStopped(changingConfigurations = false)
        assertTrue(screens.anyStarted)
    }

    @Test
    fun `a recreation while another screen shows is used up, so the next opening still counts`() {
        screens.onStarted()
        screens.onStarted()

        screens.onStopped(changingConfigurations = true)
        assertEquals(MainScreens.Start.ALREADY_SHOWN, screens.onStarted())

        screens.onStopped(changingConfigurations = false)
        screens.onStopped(changingConfigurations = false)
        assertEquals(MainScreens.Start.APP_OPENED, screens.onStarted())
    }

    @Test
    fun `a stop without a start never makes the count negative`() {
        screens.onStopped(changingConfigurations = false)

        assertFalse(screens.anyStarted)
        assertEquals(MainScreens.Start.APP_OPENED, screens.onStarted())
    }
}
