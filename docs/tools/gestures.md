# Gestures

These two tools perform gestures with more than one finger, a pinch to zoom and any gesture made of finger paths, and like the [touch actions](touch-actions.md) they use absolute screen pixels, need the accessibility service and return a short confirmation without the untrusted content warning.

## `android_pinch`

Pinches around a point, spreading two fingers apart to zoom in when `scale` is above 1 and bringing them together to zoom out when it is below 1.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `center_x` | number | | Horizontal coordinate of the center, 0 or more |
| `center_y` | number | | Vertical coordinate of the center, 0 or more |
| `scale` | number | | Above 0, where `2.0` doubles the distance between the fingers |
| `duration` | number | `300` | Length of the gesture in milliseconds, from 1 to 60000 |

```json
{ "center_x": 540, "center_y": 1200, "scale": 2.0 }
```

```
Pinch (zoom in) executed at (540, 1200) with scale 2.0 over 300ms
```

## `android_custom_gesture`

Performs a gesture described by `paths`, an array with one path per finger, where a path is an array of at least two points, each with the coordinates `x` and `y` and the `time` in milliseconds since the start of the gesture, so several paths make a gesture with several fingers.

Coordinates and times must be 0 or more and the times of a path must grow strictly from one point to the next, so the example below is a two-finger pinch that moves each finger 100 pixels outwards in 300 milliseconds.

```json
{
  "paths": [
    [{ "x": 400, "y": 600, "time": 0 }, { "x": 300, "y": 600, "time": 300 }],
    [{ "x": 600, "y": 600, "time": 0 }, { "x": 700, "y": 600, "time": 300 }]
  ]
}
```

```
Custom gesture executed with 2 path(s), total 4 point(s)
```

## Errors

| Error | When |
|---|---|
| Invalid params | A coordinate or time is missing or negative, `scale` is 0 or less, `duration` is outside 1 to 60000, `paths` is empty, a path has fewer than 2 points or its times do not grow |
| Permission denied | The accessibility service is not enabled |
| Action failed | Android did not perform the gesture |
