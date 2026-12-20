# System actions

These eight tools press the system buttons, open the system panels, lock the screen and turn it on, work the same in every app, take no arguments and return a short confirmation without the untrusted content warning.

| Tool | What it does | Result text |
|---|---|---|
| `android_press_back` | Presses the back button | `Back button press executed successfully` |
| `android_press_home` | Goes to the home screen | `Home button press executed successfully` |
| `android_press_recents` | Opens the recent apps screen | `Recents button press executed successfully` |
| `android_open_notifications` | Pulls down the notification shade | `Open notifications executed successfully` |
| `android_open_quick_settings` | Opens the quick settings panel | `Open quick settings executed successfully` |
| `android_lock_screen` | Locks the screen | `Lock screen executed successfully` |
| `android_wake_screen` | Turns the screen on | `Screen is on and unlocked`, or one of the two results below |
| `android_dismiss_keyboard` | Closes the on-screen keyboard when one is open | `Keyboard dismissed`, or `No keyboard was open` |

Every one of them is called with an empty arguments object, every one of them but `android_wake_screen` goes through the global actions of the accessibility service, and every one of them fails with a permission denied error when the accessibility service is not enabled, or with an action failed error when Android does not carry out the action.

```json
{}
```

`android_lock_screen` puts the phone to sleep and locks it, so the display turns off within a couple of seconds and, when a screen lock is set, the lock screen is up the next time the display turns on, while without a screen lock the phone only sleeps.

`android_wake_screen` turns the screen on, and it dismisses the lock screen only when Android asks for no credentials, since it never enters a PIN, a pattern or a password, while it stays off until you turn it on in Settings, MCP Tools, for the reasons the [security guide](../guides/security.md#waking-the-screen) explains.

| Result text | When |
|---|---|
| `Screen is on and unlocked` | No lock screen is up, or Android dismissed it |
| `Screen is on. The lock screen is showing and needs the user's credentials` | The phone is locked |
| `Screen is on. Unable to dismiss the lock screen` | No credentials are needed, but the lock screen was still up after 5 seconds |

`android_dismiss_keyboard` does nothing when no keyboard is visible, so it never takes the user back the way `android_press_back` would, which makes it the safe way to reveal buttons or fields that the keyboard covers after typing.
