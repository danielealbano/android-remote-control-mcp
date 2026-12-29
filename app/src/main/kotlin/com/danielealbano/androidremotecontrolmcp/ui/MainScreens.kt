package com.danielealbano.androidremotecontrolmcp.ui

import androidx.annotation.MainThread
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The app's main screens ([MainActivity] instances) that are started, across the whole app. A notification can open a
 * second main screen on top of the first, and going back from it to the first one is no opening of the app: the app
 * opens only when a main screen starts while none is. Used on the main thread only.
 */
@Singleton
class MainScreens
    @Inject
    constructor() {
        /** How a main screen came to start. */
        enum class Start {
            /** No main screen was started: the app was opened or came back to the foreground. */
            APP_OPENED,

            /** The screen was recreated by a configuration change (a rotation, a fold, a theme switch). */
            RECREATED,

            /** Another main screen is still started, as when going back to the screen under another one. */
            ALREADY_SHOWN,
        }

        private var started = 0
        private var recreating = false

        /** Whether a main screen is started. */
        val anyStarted: Boolean
            @MainThread get() = started > 0

        @MainThread
        fun onStarted(): Start {
            started += 1
            val recreated = recreating
            recreating = false
            return when {
                started > 1 -> Start.ALREADY_SHOWN
                recreated -> Start.RECREATED
                else -> Start.APP_OPENED
            }
        }

        /** A main screen stopped: [changingConfigurations] when it is recreated at once. */
        @MainThread
        fun onStopped(changingConfigurations: Boolean) {
            started = (started - 1).coerceAtLeast(0)
            recreating = changingConfigurations
        }
    }
