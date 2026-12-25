# Notifications

These tools read the notifications of the phone and act on them, opening, dismissing and snoozing them, pressing their buttons and replying to messages, and they need the Notification Listener access, which is a special access you turn on in Android's settings, under Apps, Special app access, Notification access, and not a runtime permission.

The list gives every notification a `notification_id` and every one of its buttons an `action_id`, both made of 6 hexadecimal characters taken from a SHA-256 hash of the notification key, and of the key plus the position of the button for an action, so the ids stay the same for as long as the notification does, while the list returns every action the app attached to the notification, even though Android shows at most 3 of them as buttons.

## `android_notification_list`

Lists the active notifications with the app, the title, the text, the time and the buttons of each one, where `accepts_text` marks a button that takes a typed reply.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `package_name` | string | | Lists only the notifications of this app |
| `limit` | integer | | The highest number of notifications to return |

```json
{"notifications":[{"notification_id":"a1b2c3","package_name":"com.example.messenger","app_name":"Messenger","title":"Alice","text":"Hey, are you free?","big_text":null,"sub_text":null,"timestamp":1700000000000,"is_ongoing":false,"is_clearable":true,"category":null,"group_key":null,"actions":[{"action_id":"d4e5f6","title":"Reply","accepts_text":true},{"action_id":"a7b8c9","title":"Mark as read","accepts_text":false}]}],"count":1}
```

## Acting on a notification

| Tool | Parameters | What it does | Result text |
|---|---|---|---|
| `android_notification_open` | `notification_id` | Opens the notification, as a tap on it would | `Notification opened` |
| `android_notification_dismiss` | `notification_id` | Removes the notification | `Notification dismissed` |
| `android_notification_snooze` | `notification_id`, `duration_ms` | Hides the notification for `duration_ms` milliseconds, up to the notification snooze limit in Settings, Limits (604800000, which is 7 days, by default) | `Notification snoozed for 3600000ms` |
| `android_notification_action` | `action_id` | Presses a button of the notification | `Notification action executed` |
| `android_notification_reply` | `action_id`, `text` | Sends `text` through a button whose `accepts_text` is `true`, as a reply from a messaging app, with `text` up to the notification reply length limit in Settings, Limits (10000 characters by default) | `Reply sent` |

```json
{ "action_id": "d4e5f6", "text": "I'll be there in 10 minutes!" }
```

## Errors

| Error | When |
|---|---|
| Invalid params | An id or `text` is missing or empty, or `duration_ms` is missing, 0 or less, or above the notification snooze limit |
| Permission denied | The Notification Listener access is off |
| Action failed | The notification or the button no longer exists, the notification has nothing to open, the button does not take text, its intent was cancelled, or Android refused the operation |

## Security

These tools show the model the content of every notification, titles, texts, app names and button labels included, and `android_notification_reply` sends messages in your name through any app whose notifications take a reply, so they belong only on a server with authentication on, and turning them off in Settings, MCP Tools is the way to keep a client away from them.
