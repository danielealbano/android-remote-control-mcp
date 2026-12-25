# Location

`android_get_location` returns where the phone is, with the coordinates, the accuracy and, when Android can look it up, the street address, and it needs the precise location permission, `ACCESS_FINE_LOCATION`, while the GMS build reads the position through the location API of Google Play services and the FOSS build through Android's own location manager.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `fresh_fix` | boolean | `false` | Asks the GPS for a new position, which takes up to the fresh location fix timeout in Settings, Limits (10 seconds by default), instead of returning the last known one, which is faster and can be old |

You can turn `fresh_fix` off in Settings, MCP Tools, and the tool then always returns the last known position, whatever the client sends, which also keeps a client from waking the GPS over and over, something that costs battery when it happens often.

```json
{ "fresh_fix": true }
```

```json
{"latitude":37.7749,"longitude":-122.4194,"accuracy_meters":10.5,"street":"123 Main St, San Francisco, CA"}
```

| Field | Description |
|---|---|
| `latitude`, `longitude` | The position in degrees |
| `accuracy_meters` | The radius around the position that holds the real one with 68% confidence |
| `street` | The street address, or `null` when the lookup is not available |

The call fails with permission denied when the precise location permission is not granted, and with an action failed error when Google Play services are missing from a phone running the GMS build, no location provider is enabled for the FOSS build, there is no last known position, as happens with the GPS off, or a fresh position does not arrive within the fresh location fix timeout. The precise position of the phone is about as personal as data gets, so this tool belongs only on a server with authentication on, and turning it off in Settings, MCP Tools keeps every client away from it.
