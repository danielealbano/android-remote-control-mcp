# Utilities

These tools read and set the clipboard, wait for the screen to reach a state, and read the full details of nodes, and they all need the accessibility service, which also lets the app read the clipboard from the background, something Android has refused to ordinary apps since Android 10, while every tool of this page except `android_set_clipboard` returns its result after the untrusted content warning.

## `android_get_clipboard`

Returns the text of the clipboard as a JSON object, `{ "text": "clipboard content" }`, with `null` as the text when the clipboard is empty, and it takes no arguments, while it fails with permission denied when the accessibility service is not enabled and with an action failed error when the clipboard cannot be read.

## `android_set_clipboard`

Puts `text` on the clipboard, replacing what was there, and returns `Clipboard set successfully (N characters)`, while it fails with invalid params when `text` is missing.

```json
{ "text": "Hello from MCP" }
```

## `android_wait_for_node`

Waits until a node that matches a selector appears, checking every 500 milliseconds, and returns it in the form of an entry of [`android_find_nodes`](node-actions.md#android_find_nodes), together with how long the wait took and how many checks it made.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `by` | string | | `text`, `content_desc`, `resource_id` or `class_name` |
| `value` | string | | The value to look for, which cannot be empty |
| `timeout` | integer | | How long to wait in milliseconds, from 1 up to the wait timeout limit in Settings, Limits (30000 by default) |

```json
{ "by": "text", "value": "10", "timeout": 5000 }
```

```json
{
  "found": true,
  "elapsedMs": 1200,
  "attempts": 3,
  "node": {
    "node_id": "node_abc123",
    "text": "10",
    "contentDescription": null,
    "resourceId": null,
    "className": "android.widget.TextView",
    "bounds": { "left": 50, "top": 800, "right": 250, "bottom": 1000 },
    "clickable": false,
    "longClickable": false,
    "scrollable": false,
    "editable": false,
    "enabled": true,
    "visible": true,
    "password": false,
    "actions": []
  }
}
```

When the timeout passes without a match the call still succeeds and returns `{"found": false, "elapsedMs": 5000, "attempts": 10}`, so the caller has to look at `found`, and the call fails only when a parameter is missing or out of range or the accessibility service is not enabled.

## `android_wait_for_idle`

Waits until the screen stops changing, which it detects by reading the accessibility tree every 500 milliseconds, reducing it to a fingerprint of 256 values and comparing two reads in a row, so the screen counts as idle once their similarity reaches `match_percentage`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `timeout` | integer | | How long to wait in milliseconds, from 1 up to the wait timeout limit in Settings, Limits (30000 by default) |
| `match_percentage` | integer | `100` | From 0 to 100, the similarity two reads need, where lower values tolerate small changes such as a clock or a spinner |

```json
{ "timeout": 5000, "match_percentage": 95 }
```

```json
{ "message": "UI is idle", "elapsedMs": 1500, "similarity": 100 }
```

When the timeout passes first the call still succeeds and returns the last similarity it measured, with a message such as `Operation timed out after 3000ms waiting for UI idle. Retry if the operation is long-running.`, so the caller has to look at `message`, and the call fails only when a parameter is missing or out of range or the accessibility service is not enabled.

## `android_get_node_details`

Returns the full text and description of nodes, which `android_get_screen_state` cuts at 100 characters, together with whether the app marks each node as a password field and the labels of its accessibility actions, as a table with one tab-separated row per id in `node_ids`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `node_ids` | array of strings | | Node ids from `android_get_screen_state`, at least one |

```json
{ "node_ids": ["node_1", "node_2"] }
```

```
node_id	text	desc	password	actions
node_1	This is a very long text value that was truncated in get_screen_state but is returned in full here	-	false	-
node_2	-	Full content description for this node	false	Upvote¦Downvote
```

The `text` and `desc` columns show `-` when the node has none, `password` is the [`pwd` flag](screen-introspection.md#flags) as `true` or `false`, and `actions` lists the labels separated by `¦`, or `-` when there are none, which [`android_perform_node_action`](node-actions.md#android_perform_node_action) can run. An id that is not in the current accessibility tree gets `not_found` in every column after the id, and the call fails with invalid params when `node_ids` is missing, empty or not an array of strings, and with permission denied when the accessibility service is not enabled.
