# Event Channel

The Event Channel pushes events from the phone to an HTTP endpoint as they happen, such as a notification arriving, a WiFi network appearing, the phone entering a zone or a call ringing, so an agent learns about them without polling, and the repository includes a Claude Code channel plugin that receives these events and delivers them into a Claude Code session. It is separate from the MCP server, runs as a foreground service of its own and stays off until you configure it, so nothing leaves the phone through it unless you set it up.

## Setting it up

Open Settings, Event Channel, set the Endpoint URL, which starts empty, to the address of your endpoint, `http://localhost:9090` for the Claude Code plugin described below, and set an Auth Token, which can be generated there and is sent as a bearer token with every event, then turn on the event sources you want and start the channel from the Server screen, which also shows whether the endpoint answers, while Auto-start at boot starts the channel when the phone boots.

The channel posts every event to `<endpoint>/event` and checks `<endpoint>/health` every 30 seconds, giving each request 5 seconds, and when the endpoint fails it marks the channel in error on the Server screen and writes the error to the server log, once per distinct error, together with a line when it recovers.

## Event sources

| Source | Events | Needs |
|---|---|---|
| Notifications | A notification posted or removed, for every app, only the apps you pick, or every app except those | The Notification Listener access |
| WiFi | A network of your list discovered, lost, connected or disconnected | Precise location and Nearby WiFi devices, as described below |
| Calls | An incoming call ringing, a call started, ended or missed | The five Calls permissions, on a phone that can make calls |
| Geofence | Entering or leaving a zone with a name, a center and a radius | Precise and background location, in the GMS build only |

Connected and disconnected events arrive at once, while discovered and lost come from scans every 2 minutes, which Android throttles in the background, so they can arrive up to 30 minutes late. Android gives the scan results and the name of the connected network only to apps with precise location, which you grant in Settings, Permissions, Location, while Nearby WiFi devices, declared by the app on Android 13 and later, is not requested by any of its screens, so you grant it with adb, as shown at the end of this page.

With Privacy Mode on, notification events are redacted like the results of the tools and dropped when Privacy Mode is unavailable, and call events handle every number as a phone number and the name of a contact by the display name rule of the contacts tools, leaving out a name that needs the model while the model is not ready, while WiFi and geofence events are sent unchanged.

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
| `call` | `eventType`, which is `ringing`, `started`, `ended` or `missed`, `direction`, `number`, `accountId`, `simSlot` and `contact`, plus `callType` and `durationSeconds` for ended and missed calls |
| `geofence` | `zoneId`, `zoneName`, `address`, `transition`, which is `enter` or `exit`, `latitude`, `longitude` and `radiusMeters` |

## The Claude Code plugin

The [`channel-plugin`](../../channel-plugin) folder of the repository is a Claude Code channel plugin, run with Bun, that listens on `127.0.0.1:9090`, checks the bearer token of every event and pushes each one into the Claude Code session as a channel message, preceded by a prompt that tells Claude not to act on the event unless you said what to do.

The `/android-remote-control:configure <auth_token> [listen_port] [prompt_template]` command of the plugin writes its settings to `~/.claude/channels/android-remote-control/.env`, readable only by you, and Claude Code has to be started with its channels flag for the plugin to deliver events. Since the plugin listens on the computer's own `127.0.0.1`, the phone reaches it at the default `http://localhost:9090` through a reverse forward over USB, `adb reverse tcp:9090 tcp:9090`, or through an address of the computer that the phone can reach, which needs a `LISTEN_HOST=<address>` line added by hand to that `.env` file, since the configure command does not write it.

## Permissions

These permissions are used only by the Event Channel, besides the access and the permissions of each source listed above, and Android grants the first three at install.

| Permission | Type | Used for |
|---|---|---|
| `ACCESS_WIFI_STATE` | Normal | Reading the WiFi state |
| `CHANGE_WIFI_STATE` | Normal | Starting WiFi scans |
| `FOREGROUND_SERVICE_LOCATION` | Normal | The type of the foreground service for geofence and WiFi events, used only with precise location and, after a start at boot, only with background location, which only the GMS build has, while otherwise the channel runs as a special use service and moves to location once the app is opened |
| `NEARBY_WIFI_DEVICES` | Runtime | WiFi scans, on Android 13 and later |
| `ACCESS_BACKGROUND_LOCATION` | Runtime, GMS build only | Geofence events while the app is in the background, and a channel started at boot running as a location service |

From a computer with adb, the runtime permissions are granted with the commands below, using the application id of the build as in the [headless setup](headless-setup.md), where the second command applies only to the GMS build, since the FOSS build does not declare background location.

```bash
adb shell pm grant <app-id> android.permission.NEARBY_WIFI_DEVICES
adb shell pm grant <app-id> android.permission.ACCESS_BACKGROUND_LOCATION
```
