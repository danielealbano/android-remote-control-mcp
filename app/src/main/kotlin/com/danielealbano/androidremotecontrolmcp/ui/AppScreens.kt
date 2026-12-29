package com.danielealbano.androidremotecontrolmcp.ui

import androidx.annotation.MainThread
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The app's screens that open in its task and are started, across the whole app: the main screens ([MainActivity]
 * instances) and the approval screens over them ([track]). A notification can open a second main screen, or an approval
 * screen, on top of the first main screen, and going back from it is no opening of the app: the app opens only when a
 * main screen starts while no screen of the app is started. Used on the main thread only.
 */
@Singleton
class AppScreens
    @Inject
    constructor() {
        /** How a main screen came to start. */
        enum class Start {
            /** No screen of the app was started: the app was opened or came back to the foreground. */
            APP_OPENED,

            /** The screen was recreated by a configuration change (a rotation, a fold, a theme switch). */
            RECREATED,

            /** Another screen of the app is still started, as when going back to the main screen under it. */
            ALREADY_SHOWN,
        }

        private var started = 0
        private var recreating = false

        /** Whether a screen of the app (a main screen or an approval screen) is started. */
        val anyStarted: Boolean
            @MainThread get() = started > 0

        /** A screen of the app started; for a main screen, the result tells whether that opened the app. */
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

        /** A screen of the app stopped: [changingConfigurations] when it is recreated at once. */
        @MainThread
        fun onStopped(changingConfigurations: Boolean) {
            started = (started - 1).coerceAtLeast(0)
            recreating = changingConfigurations
        }

        /** Counts one of the app's other screens, such as an approval screen, while its [lifecycle] is started. */
        @MainThread
        fun track(
            lifecycle: Lifecycle,
            changingConfigurations: () -> Boolean,
        ) {
            lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> onStarted()
                        Lifecycle.Event.ON_STOP -> onStopped(changingConfigurations())
                        else -> Unit
                    }
                },
            )
        }
    }
