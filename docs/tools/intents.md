# Intents

These two tools send Android intents, which is how apps start each other's screens and services, so a model can open a settings page, a deep link or an app-specific action directly instead of navigating to it, where `android_send_intent` gives full control over the intent and `android_open_uri` opens a URI the way a tap on a link does.

## `android_send_intent`

Sends an intent that starts an activity, sends a broadcast or starts a service, which covers opening a specific settings page or triggering an action of an app, and returns `Intent sent successfully: type=<type>, action=<action>`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `type` | string | | `activity`, `broadcast` or `service` |
| `action` | string | | The intent action, such as `android.intent.action.VIEW` |
| `data` | string | | The data URI of the intent |
| `component` | string | | The target as `package/class`, such as `com.example.app/com.example.app.MyActivity` |
| `package` | string | | The target package, like `am -p`, which lets a broadcast reach a receiver declared in that app's manifest without its class name |
| `extras` | object | | The extras, with their types taken from the JSON values |
| `extras_types` | object | | The type of some extras, by key, as `string`, `int`, `long`, `float`, `double` or `boolean` |
| `flags` | array of strings | | Names of intent flags, such as `FLAG_ACTIVITY_CLEAR_TOP` |

The type of an extra follows its JSON value, so a string becomes a `String`, an integer an `Int`, or a `Long` when it does not fit, a decimal a `Double`, a boolean a `Boolean` and an array of strings a `StringArrayList`, while `extras_types` sets the type of a key explicitly, and an activity always gets `FLAG_ACTIVITY_NEW_TASK` added to the flags it is given.

```json
{ "type": "activity", "action": "android.settings.WIFI_SETTINGS" }
```

```json
{
  "type": "activity",
  "action": "android.intent.action.VIEW",
  "data": "https://example.com",
  "extras": { "referrer": "mcp", "count": 42 },
  "extras_types": { "count": "long" },
  "flags": ["FLAG_ACTIVITY_CLEAR_TOP"]
}
```

```json
{ "type": "broadcast", "action": "com.example.app.ACTION_REFRESH", "package": "com.example.app" }
```

The call fails with invalid params when `type` is missing or unknown, `component` is not in the `package/class` form, a flag or a type in `extras_types` is unknown, or an extra cannot be converted, and with an action failed error when no app handles the intent, Android denies it, or Android refuses to start a service from the background.

Some targets require a permission from the app that sends the intent, such as the clock app, which sets an alarm or a timer (`android.intent.action.SET_ALARM`, `android.intent.action.SET_TIMER`) only for an app that holds `com.android.alarm.permission.SET_ALARM`, which Android Remote Control MCP declares and Android grants at install. When Android denies an intent, the error names the permission the target requires and says what can be done about it: a permission Android grants at install that the app does not declare is likely a bug of the app, to report on its GitHub issues, a permission the user grants that the app holds but the user has not granted can be granted in the app's Settings, Permissions, a permission the app does not request can be asked for on the GitHub issues, and a permission reserved to system apps or to the app that defines it cannot be given to any other app, while a component that is not exported, or a broadcast only the system may send, gets its own error, and any other denial keeps the generic one.

```json
{
  "type": "activity",
  "action": "android.intent.action.SET_ALARM",
  "extras": { "android.intent.extra.alarm.HOUR": 7, "android.intent.extra.alarm.MINUTES": 30, "android.intent.extra.alarm.SKIP_UI": true }
}
```

## `android_open_uri`

Opens a URI with Android's view action, which covers web addresses, `tel:`, `mailto:`, `geo:` and `content://` URIs, deep links and app schemes such as `whatsapp://send?phone=...`, and returns `URI opened successfully: <uri>`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `uri` | string | | The URI to open |
| `package_name` | string | | The app that must open it, such as `com.android.chrome` |
| `mime_type` | string | | The type of the content, useful with `content://` URIs |

```json
{ "uri": "content://media/external/images/1", "mime_type": "image/jpeg" }
```

The call fails with invalid params when `uri` is missing, and with an action failed error when the device is locked, no app can open the URI, or Android denies it, a denial being explained as for `android_send_intent`.

## Security

`android_send_intent` can start any exported activity, send any broadcast and start any service of the phone, so authentication is what keeps it away from strangers, and since `flags` accepts every intent flag, `FLAG_GRANT_READ_URI_PERMISSION` and `FLAG_GRANT_WRITE_URI_PERMISSION` included, a call can also give the target app temporary access to a URI. The server log keeps only the scheme and the host of the URIs these tools receive, as in `https://example.com/...`, so their paths and queries never end up in the log.
