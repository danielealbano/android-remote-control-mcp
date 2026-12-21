# Event Channel

> ⚠️ The Event Channel and its Claude Code plugin have not been tested against recent versions of the app and of Claude Code, so treat this page as a starting point that may need adjusting rather than a verified recipe.

The Event Channel pushes events from the phone to an HTTP endpoint as they happen, such as a notification arriving, a WiFi network appearing, the phone entering a zone or a call ringing, so an agent learns about them without polling, and the repository includes a Claude Code channel plugin, a small MCP server that runs on your computer, receives these events and delivers them into a Claude Code session. It is separate from the MCP server of the phone, runs as a foreground service of its own and stays off until you configure it, so nothing leaves the phone through it unless you set it up.

## Setting it up with Claude Code

Claude Code delivers events from channel plugins only when it is logged in with claude.ai or a Claude Console API key, and only once an admin has turned channels on for Team and Enterprise plans and for Console organizations with managed settings, while the plugin itself runs with [Bun](https://bun.sh), so `bun --version` has to work on the computer before you start.

1. In Claude Code, add the marketplace of this repository with `/plugin marketplace add danielealbano/android-remote-control-mcp` and install the plugin with `/plugin install android-remote-control@android-remote-control-mcp`, choosing the user scope, and run `/reload-plugins` if Claude Code asks for it.
2. Pick a token, or generate one in the app under Settings, Event Channel, Auth Token, and give it to the plugin with `/android-remote-control:configure <auth_token>`, which also takes an optional port, 9090 by default, and an optional prompt that precedes every event.
3. Quit Claude Code and start it again with `claude --dangerously-load-development-channels plugin:android-remote-control@android-remote-control-mcp`, confirming the development channels warning, since channel plugins outside Anthropic's allowlist need this flag during the research preview of channels, and the flag works only in an interactive session.
4. Connect the phone to the computer with a USB cable and run `adb reverse tcp:9090 tcp:9090`, so the address `http://localhost:9090` on the phone reaches the plugin, which listens only on the computer's own `127.0.0.1`.
5. In the app, open Settings, Event Channel, set the Endpoint URL, which starts empty, to `http://localhost:9090` and the Auth Token to the same token, turn on the event sources you want and start the channel from the Server screen, which shows whether the plugin answers, while Auto-start on boot starts the channel when the phone boots.

The channel posts every event to `<endpoint>/event` and checks `<endpoint>/health` every 30 seconds, giving each request 5 seconds, and when the endpoint fails it marks the channel in error on the Server screen and writes the error to the server log, once per distinct error, together with a line when it recovers, so any HTTP endpoint that answers those two paths, and not only the plugin, can receive the events.

## Event sources

| Source | Events | Needs |
|---|---|---|
| Notifications | A notification posted or removed, for every app, only the apps you pick, or every app except those | The Notification Listener access |
| WiFi | A network of your list discovered, lost, connected or disconnected | Precise location, with the Location setting of the phone on |
| Calls | An incoming call ringing, a call started, ended or missed | The five Calls permissions, on a phone that can make calls |
| SMS | A message received, with its sender and its whole text | The SMS permission, on a device that can receive SMS |
| Geofence | Entering or leaving a zone with a name, a center and a radius | Precise and background location, in the GMS build only |

Connected and disconnected events arrive at once, and the channel also sends a connected event when it starts with the phone already on a network of your list, while discovered and lost come from scans every 2 minutes, which Android throttles in the background, so they can arrive up to 30 minutes late. Android gives the scan results and the name of the connected network only to apps with precise location, which you grant in Settings, Permissions, Location, and only while the Location setting of the phone is on, and when the channel could not see that name, because it started at boot without background location, before you granted precise location or while the Location setting was off, it sends the connected event of the current network once you open the app.

With Privacy Mode on, notification events are redacted like the results of the tools and dropped when Privacy Mode is unavailable, and call events handle every number as a phone number and the name of a contact by the display name rule of the contacts tools, leaving out a name that needs the model while the model is not ready. SMS events handle the number and the contact in the same way and pass the whole text through detection, which can leave a verification code readable, and they are dropped when Privacy Mode is unavailable, while WiFi and geofence events are sent unchanged.

The text of a message can contain verification codes, so turn on the SMS source only for an endpoint you trust, whether Privacy Mode is on or off.

## Events

Every event is a JSON object with a `type`, a `timestamp` in ISO 8601 and the `data` of the event, as in this notification.

```json
{
  "type": "notification",
  "timestamp": "2026-12-08T09:12:44Z",
  "data": {
    "eventType": "posted",
    "notificationId": "a1b2c3",
    "packageName": "com.example.messenger",
    "appName": "Messenger",
    "title": "Alice",
    "text": "Hey, are you free?",
    "bigText": null,
    "subText": null,
    "timestamp": 1796721164000,
    "isOngoing": false,
    "isClearable": true,
    "category": null,
    "groupKey": null,
    "actions": [{ "actionId": "d4e5f6", "index": 0, "title": "Reply", "acceptsText": true }]
  }
}
```

| `type` | `data` |
|---|---|
| `notification` | `eventType`, `posted` or `removed`, and the fields of the notification, as above |
| `wifi` | `ssid`, `eventType`, which is `discovered`, `lost`, `connected` or `disconnected`, and `bssid` |
| `call` | `eventType`, which is `ringing`, `started`, `ended` or `missed`, `direction`, `number`, `accountId`, `simSlot` and `contact`, as described below, plus `callType` and `durationSeconds` for ended and missed calls |
| `sms` | `eventType`, which is `received`, `number`, `body`, which is the whole text of the message, `accountId`, `simSlot` and `contact`, as described below |
| `geofence` | `zoneId`, `zoneName`, `address`, `transition`, which is `enter` or `exit`, `latitude`, `longitude` and `radiusMeters` |

In the call and SMS events `number` is `null` when Android does not report it, as for a caller who hides it, `accountId` and `simSlot` are the SIM, or `null` when Android does not report it, and `contact` holds the `contactId` and the `displayName` of the contact with that number, or `null` when none matches or the Contacts permission is not granted.

## The Claude Code plugin

The plugin lives in the [`channel-plugin`](../../channel-plugin) folder of the repository, and Claude Code starts it as a local MCP server that also listens on `127.0.0.1:9090`, checks the bearer token of every event and pushes each one into the session as a channel message, preceded by a prompt that tells Claude not to act on the event unless you said what to do.

Its configure command writes the settings to `~/.claude/channels/android-remote-control/.env`, readable only by you, and to reach the plugin over the network instead of the USB cable, a `LISTEN_HOST=<address>` line added by hand to that file makes the plugin listen on an address of the computer that the phone can reach, which then goes in the Endpoint URL of the app, while running the configure command again rewrites the file without that line, so it has to be added again.

## Permissions

These permissions are declared only for the Event Channel, besides the access and the permissions of each source listed above, and Android grants the first three at install.

| Permission | Type | Used for |
|---|---|---|
| `ACCESS_WIFI_STATE` | Normal | Reading the WiFi state |
| `CHANGE_WIFI_STATE` | Normal | Starting WiFi scans |
| `FOREGROUND_SERVICE_LOCATION` | Normal | The type of the foreground service for geofence and WiFi events, used only with precise location and, after a start at boot, only with background location, which only the GMS build has, while otherwise the channel runs as a special use service and moves to location once the app is opened |
| `NEARBY_WIFI_DEVICES` | Runtime | Declared for WiFi on Android 13 and later, although the app never asks for it and the WiFi events rely on precise location instead |
| `ACCESS_BACKGROUND_LOCATION` | Runtime, GMS build only | Geofence events while the app is in the background, and a channel started at boot running as a location service |

From a computer with adb, background location is granted with the command below, using the application id of the build as in the [headless setup](headless-setup.md), and only on the GMS build, since the FOSS build does not declare it.

```bash
adb shell pm grant <app-id> android.permission.ACCESS_BACKGROUND_LOCATION
```
