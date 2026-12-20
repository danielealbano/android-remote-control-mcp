package com.danielealbano.androidremotecontrolmcp.services.power

/** How the lock is once [ScreenWaker.wakeScreen] has turned the screen on. */
enum class WakeScreenOutcome {
    /** No lock screen is up. */
    UNLOCKED,

    /** The lock screen is up and Android asks for the user's credentials. It was left as is. */
    LOCKED,

    /** The lock screen is up although Android asks for no credentials: dismissing it did not complete. */
    LOCK_SCREEN_NOT_DISMISSED,
}

/** The screen and the lock as Android reports them. */
data class ScreenLockState(
    val interactive: Boolean,
    val lockScreenShowing: Boolean,
    val deviceLocked: Boolean,
) {
    /**
     * True when waking has nothing left to do: the screen is on, and the lock screen is either gone or guarding
     * a locked device, which is never dismissed.
     */
    val isSettled: Boolean
        get() = interactive && (!lockScreenShowing || deviceLocked)

    /** The outcome to report once the screen is on. */
    val outcome: WakeScreenOutcome
        get() =
            when {
                !lockScreenShowing -> WakeScreenOutcome.UNLOCKED
                deviceLocked -> WakeScreenOutcome.LOCKED
                else -> WakeScreenOutcome.LOCK_SCREEN_NOT_DISMISSED
            }
}

/** Turns the screen on, and dismisses the lock screen only when Android asks for no credentials. */
interface ScreenWaker {
    /**
     * Turns the screen on and dismisses the lock screen when it needs no credentials; a lock screen that needs
     * them is left up. Safe to repeat.
     *
     * @return [Result.success] with the state of the lock once the screen is on, [Result.failure] when the
     *         screen did not turn on.
     */
    suspend fun wakeScreen(): Result<WakeScreenOutcome>
}
