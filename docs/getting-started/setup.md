# Set up the phone

Once the app is installed, it needs the accessibility service before it can do anything, a few optional permissions for the tools that use them, and a running server, and the Server tab shows a warning banner until the required permission is granted, with shortcuts to grant it there or in Settings, Permissions.

## The accessibility service

The accessibility service is the one permission the app cannot work without, since it powers reading the screen, every action and the screenshots, and you turn it on in Android's accessibility settings, where the app appears among the installed services.

On Android 13 and later, an app installed from a browser or a file manager finds this switch greyed out, with the entry reading "Controlled by Restricted Setting" and a tap on it showing a dialog such as "Restricted setting" or "App was denied access", which is Android's protection for such apps. To lift it, tap the greyed-out entry once, since the menu offers the option only after that first tap, then open Android's Settings, Apps, Android Remote Control MCP, App info, tap the menu at the top right, choose Allow restricted settings and confirm with your PIN, pattern or fingerprint, after which the accessibility service can be turned on, and the notification listener, restricted the same way, is unblocked by the same step, while installs through adb, the Play Store or F-Droid are not affected.

## Optional permissions

Notifications are optional and recommended with OAuth, since sign-in approvals from Claude, ChatGPT, Gemini, Kimi or any other OAuth client arrive as notifications that you tap to check a 2-digit code and approve, while without this permission the pending requests still appear as a card on the Server screen, which works just as well. The Event Channel, which pushes events of the phone to Claude Code, runs as a foreground service that also needs this permission on Android 13 and later to show its status notification.

The Camera, Microphone, Location, Contacts and Calls permissions turn on the tools that need them, and the app works without any of them, with only the dependent tools turned off until they are granted, while [the permissions page](../guides/permissions.md) lists every permission and what it is for. If you plan to use the file tools, Settings, Storage is where you add folders beyond the built-in ones, through the system file picker, and choose for each one whether the tools may write and delete.

## Start the server

Go back to the Server tab and tap Start, and the server starts on `http://127.0.0.1:8080`, with the address, the port, the token and any tunnel URL shown on the same tab. That address is the localhost of the phone itself, so a computer reaches it only through [adb port forwarding](../guides/remote-access.md#from-a-computer-over-usb), by binding the server to the network, or with a tunnel, and the next step, [connecting a client](connect-a-client.md), starts from there.
