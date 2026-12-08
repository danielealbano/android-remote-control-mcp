# Set up the phone

Once the app is installed, it needs the accessibility service before it can do anything, a few optional permissions for the tools that use them, the free tunnel so a client can reach it from anywhere, and a running server, and the Server tab shows a warning banner until the required permission is granted, with shortcuts to grant it there or in Settings, Permissions.

## The accessibility service

The app cannot work without its accessibility service, which reads the screen, performs the actions and takes the screenshots, so turn it on in Android's accessibility settings, where the app is listed among the installed services.

If the switch is greyed out, which happens on Android 13 and later when the app was downloaded on the phone, tap it once, then open Android's Settings, Apps, Android Remote Control MCP, tap the menu at the top right, choose Allow restricted settings and confirm, and the switch works, the notification listener included.

## Optional permissions

Notifications are optional and recommended, since sign-in approvals from Claude, ChatGPT, Gemini, Kimi or any other OAuth client arrive as notifications that you tap to check a 2-digit code and approve, while without this permission the pending requests still appear as a card on the Server screen, which works just as well.

The Camera, Microphone, Location, Contacts and Calls permissions turn on the tools that need them, and the app works without any of them, with only the dependent tools turned off until they are granted, while [the permissions page](../guides/permissions.md) lists every permission and what it is for. If you plan to use the file tools, Settings, Storage is where you add folders beyond the built-in ones, through the system file picker, and choose for each one whether the tools may write and delete.

## Turn on the free tunnel

The free tunnel gives the phone a public HTTPS address that works from anywhere, with no account and no setup beyond a switch, and it is what Claude.ai, ChatGPT and Gemini need to connect, so open Settings, Tunnel and turn on Remote Access, which uses the free tunnel by default and takes about 10 to 30 seconds the first time, while it registers the phone and gets its certificate.

The tunnel is end-to-end encrypted, so the service that relays the connections cannot read them, and it works with the builds of the Releases page, while [reaching the server](../guides/remote-access.md) describes the other ways, from Cloudflare and ngrok to Tailscale and the local network.

## Start the server

Go back to the Server tab and tap Start, and once the server runs the tab shows its public address, such as `https://<name>.d.arc-tunnel.io/mcp`, together with the bearer token and a Register with card whose buttons add the phone to Claude, ChatGPT or Gemini, so [connecting a client](connect-a-client.md) is the next and last step.
