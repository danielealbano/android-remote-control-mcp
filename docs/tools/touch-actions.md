# Touch actions

These tools touch the screen at coordinates in absolute screen pixels, the way a finger would, so they work on anything visible, including the controls that do not appear in the node list, while the [node actions](node-actions.md) are the better choice whenever the target is a node. Coordinates must be 0 or more, durations must be from 1 up to the gesture duration limit in Settings, Limits (60000 milliseconds by default), and every tool returns a short confirmation without the untrusted content warning.

| Tool | Required | Optional | Result text |
|---|---|---|---|
| `android_tap` | `x`, `y` | | `Tap executed at (500, 1000)` |
| `android_long_press` | `x`, `y` | `duration`, default 1000 | `Long press executed at (500, 1000) for 2000ms` |
| `android_double_tap` | `x`, `y` | | `Double tap executed at (500, 1000)` |
| `android_swipe` | `x1`, `y1`, `x2`, `y2` | `duration`, default 300 | `Swipe executed from (500, 1500) to (500, 500) over 300ms` |
| `android_scroll` | `direction` | `amount`, `variance` | `Scroll down (large) executed` |

Every coordinate and duration is a number, and a swipe goes from `x1`,`y1` to `x2`,`y2`, so the example below swipes up the middle of the screen to scroll the content down.

```json
{ "x1": 500, "y1": 1500, "x2": 500, "y2": 500, "duration": 300 }
```

## `android_scroll`

Scrolls the screen in a direction by a share of the screen size, and it moves the distance and the center of the gesture by a random amount, so repeated scrolls look like a person scrolling.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `direction` | string | | `up`, `down`, `left` or `right` |
| `amount` | string | `medium` | `small` for 25% of the screen, `medium` for 50% and `large` for 75% |
| `variance` | number | `5` | From 0 to the scroll variance limit in Settings, Limits (20 by default), the random change, in percent, applied to the distance and the center |

```json
{ "direction": "down", "amount": "large", "variance": 10 }
```

## Errors

| Error | When |
|---|---|
| Invalid params | A coordinate is missing, not a number or negative, a duration is outside 1 to its limit, or `direction`, `amount` or `variance` is not one of the values above |
| Permission denied | The accessibility service is not enabled |
| Action failed | Android did not perform the gesture, or for `android_scroll` the screen size could not be read |
