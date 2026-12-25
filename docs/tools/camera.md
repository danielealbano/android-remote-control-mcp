# Camera

These tools take photos and record videos with the cameras of the phone, returning a photo directly as a JPEG image or saving photos and videos to a [storage location](files.md), and they need the Camera permission, plus the Microphone permission to record a video with sound, while the tools that save need a location that allows writing.

## `android_list_cameras`

Lists the cameras with the id that the other tools take, which way each one faces, whether it has a flash and whether it takes photos and videos, and it needs no arguments.

```json
[{"camera_id":"0","facing":"back","has_flash":true,"supports_photo":true,"supports_video":true},{"camera_id":"1","facing":"front","has_flash":false,"supports_photo":true,"supports_video":true}]
```

## `android_list_camera_photo_resolutions` and `android_list_camera_video_resolutions`

List the photo or video resolutions that a camera supports, given its `camera_id`, with the width, the height and the aspect ratio of each one, plus the megapixels for photos and a quality label such as `FHD` for videos.

```json
{ "camera_id": "0" }
```

```json
[{"width":4032,"height":3024,"megapixels":12.2,"aspect_ratio":"4:3"},{"width":1920,"height":1080,"megapixels":2.1,"aspect_ratio":"16:9"}]
```

## Capture parameters

The three capture tools share these parameters, except `quality`, which only the two photo tools take, and without a `resolution` they pick the supported resolution closest to 720p.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `camera_id` | string | | The camera, from `android_list_cameras` |
| `resolution` | string | Closest to 720p | Width and height as `WIDTHxHEIGHT`, such as `1280x720` |
| `quality` | integer | `80` | JPEG quality of a photo, from 1 to 100 |
| `flash_mode` | string | `auto` | `off`, `on` or `auto` |

## `android_take_camera_photo`

Takes a photo and returns it as a JPEG image item, with the resolution capped by the inline photo width and height limits in Settings, Limits (1920x1080 by default) so the result stays a reasonable size, while `android_save_camera_photo` takes photos at higher resolutions.

```json
{ "camera_id": "0", "quality": 90, "flash_mode": "off" }
```

## `android_save_camera_photo`

Takes a photo and saves it to a file of a storage location, at any resolution the camera supports, returning the path and the size of the file, as in `Photo saved successfully: photos/photo_001.jpg (245760 bytes)`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow writing |
| `path` | string | | The file to create inside the location, such as `photos/photo_001.jpg` |

```json
{ "camera_id": "0", "location_id": "com.android.externalstorage.documents/primary:DCIM", "path": "photos/photo_001.jpg", "resolution": "1920x1080" }
```

## `android_save_camera_video`

Records a video of up to the video duration limit in Settings, Limits (30 seconds by default), with sound unless `audio` is `false`, saves it to a file of a storage location and returns the path, the size and the length of the file, as in `Video saved successfully: videos/recording_001.mp4 (5242880 bytes, 10000ms)`, followed by a JPEG of the first frame.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow writing |
| `path` | string | | The file to create inside the location, such as `videos/recording_001.mp4` |
| `duration` | integer | | The length of the video in seconds, from 1 up to the video duration limit in Settings, Limits (30 by default) |
| `audio` | boolean | `true` | Records sound, which needs the Microphone permission |

```json
{ "camera_id": "0", "location_id": "com.android.externalstorage.documents/primary:DCIM", "path": "videos/recording_001.mp4", "duration": 10 }
```

## Errors

| Error | When |
|---|---|
| Invalid params | A required parameter is missing, `resolution` is not in the `WIDTHxHEIGHT` form, `quality` or `duration` is out of range, `flash_mode` is not one of the three values, or a built-in location does not accept the kind of file, as when saving a photo to `builtin:music` |
| Permission denied | The Camera permission is not granted, the Microphone permission is not granted for a video with sound, or the location is not authorized or does not allow writing |
| Action failed | The camera does not exist, or the photo or the recording failed |
