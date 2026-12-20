package com.danielealbano.androidremotecontrolmcp.e2e

import com.danielealbano.androidremotecontrolmcp.e2e.AndroidContainerSetup.execAdb

/**
 * Turns the container's window and transition animations off while a test class runs, and back to what they were
 * after it. Node ids hash the bounds of the node and of its ancestors, and a launch transition transforms the window,
 * which moves those bounds, and so the ids, back and forth: on a slow machine the transition can pause long enough for
 * reads some time apart to find the same ids and miss the change that follows. The view and Compose animations (the
 * `animator_duration_scale`, which smooth scrolling follows) are left as they are.
 */
internal object WindowAnimations {
    /** The global settings [turnOff] sets to 0. */
    private val SCALES = listOf("window_animation_scale", "transition_animation_scale")

    /** Sets the scales to 0, returning what they were before ("null" for one that was not set). */
    fun turnOff(): Map<String, String> {
        val saved = SCALES.associateWith { execAdb("shell", "settings", "get", "global", it).trim() }
        SCALES.forEach { execAdb("shell", "settings", "put", "global", it, "0") }
        return saved
    }

    /** Restores the scales [turnOff] returned; one that was not set ("null") is deleted again. */
    fun restore(saved: Map<String, String>) {
        saved.forEach { (name, value) ->
            if (value == "null") {
                execAdb("shell", "settings", "delete", "global", name)
            } else {
                execAdb("shell", "settings", "put", "global", name, value)
            }
        }
    }
}
