# Files

These tools read, write and download files in storage locations, which are either the built-in media folders, always available with no setup, or folders you add in Settings, Storage through the system file picker, where you also choose for each location whether the tools may write and delete. Every path is relative to the root of its location, text is read and written as UTF-8, and every operation is held to the file size limit, 50 MB unless you change it or switch it to Unlimited, as described in the [configuration](../guides/configuration.md).

## `android_list_storage_locations`

Lists the locations the other tools can use, and the `id` of a location is the `location_id` every other tool of this page takes, while it needs no arguments and fails only when the locations cannot be read.

| Field | Description |
|---|---|
| `id` | The identifier to pass as `location_id` |
| `name` | The name of the folder, which for a built-in location also shows its read access, such as `Pictures - All files` or `Pictures - Only owned files` |
| `path` | A readable path |
| `description` | The description you gave the location |
| `available_bytes` | The free space in bytes, or `null` when unknown |
| `allow_read` | Always `true` |
| `allow_write` | Whether writing, appending, replacing and downloading are allowed |
| `allow_delete` | Whether deleting is allowed |
| `access_level` | For built-in locations only, `full`, `partial` or `owned_only` |

```json
[{"id":"com.android.externalstorage.documents/primary:","name":"Internal Storage","path":"/","description":"Main device storage","available_bytes":52428800000,"allow_read":true,"allow_write":false,"allow_delete":false}]
```

The built-in locations are always listed, and what they show depends on the media permissions of the app, since without them a location shows only the files the app created, while with the limited access of Android 14 it shows the photos and videos you selected plus those files, which `access_level` then reports as `partial`, as it does when only some of the media types are allowed.

| ID | Folder | Content | Permissions to see all files |
|---|---|---|---|
| `builtin:downloads` | `Download/` | Any, and only the files the app created | |
| `builtin:pictures` | `Pictures/` | Images and videos | `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` |
| `builtin:movies` | `Movies/` | Videos | `READ_MEDIA_VIDEO` |
| `builtin:music` | `Music/` | Audio | `READ_MEDIA_AUDIO` |
| `builtin:dcim` | `DCIM/` | The images and videos of the camera | `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` |
| `builtin:recordings` | `Recordings/` | Audio | `READ_MEDIA_AUDIO` |

## `android_list_files`

Lists the files and folders of a location, folders first and then files, each group in alphabetical order, one page at a time, together with `total_count`, the number of entries in the folder, and `has_more`, which says whether more entries follow the page.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, from `android_list_storage_locations` |
| `path` | string | `""` | The folder inside the location, where empty means its root |
| `offset` | integer | `0` | How many entries to skip |
| `limit` | integer | `200` | How many entries to return, up to the page size limit in Settings, Limits (200 by default) |

```json
{"files":[{"name":"Documents","path":"loc/Documents","is_directory":true,"size":0,"last_modified":null,"mime_type":null},{"name":"readme.txt","path":"loc/readme.txt","is_directory":false,"size":1024,"last_modified":1700000000000,"mime_type":"text/plain"}],"total_count":2,"has_more":false}
```

## `android_read_file`

Reads a text file a page of lines at a time and returns every line with its number, as `N| content`, adding a line that says where to go on when more lines follow.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location |
| `path` | string | | The file inside the location |
| `offset` | integer | `1` | The first line to return, counting from 1 |
| `limit` | integer | `200` | How many lines to return, up to the page size limit in Settings, Limits (200 by default) |

```
1| First line of the file
2| Second line of the file
--- More lines available. Use offset=3 to continue reading. Total lines: 100 ---
```

## `android_write_file`

Writes `content` to a file, creating the file and any missing parent folders and replacing what the file held, so an empty `content` leaves an empty file, and it returns `File written successfully: <path>`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow writing |
| `path` | string | | The file inside the location |
| `content` | string | | The text to write |

```json
{ "location_id": "com.android.providers.downloads.documents/downloads", "path": "notes/todo.txt", "content": "Buy groceries\nWalk the dog" }
```

A built-in location accepts only the kinds of file it holds, so writing a text file to `builtin:pictures` fails with an error that lists the accepted types.

## `android_append_file`

Adds `content` to the end of an existing file and returns `Content appended successfully to: <path>`, where the size limit applies to the file as it is after appending, and since some storage providers, such as virtual ones like Google Drive, cannot append, the error then suggests reading the file and writing it back whole with `android_write_file`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow writing |
| `path` | string | | The file inside the location |
| `content` | string | | The text to add |

## `android_file_replace`

Replaces `old_string` with `new_string` in a text file, the first occurrence or all of them, matching the text literally with no regular expressions, and it locks the file while it works when the storage provider supports locks, returning `Replaced 1 occurrence(s) in: <path>`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow writing |
| `path` | string | | The file inside the location |
| `old_string` | string | | The text to find, which cannot be empty |
| `new_string` | string | | The text to put in its place |
| `replace_all` | boolean | `false` | Replaces every occurrence instead of the first |

## `android_download_from_url`

Downloads a URL into a file of a location, creating any missing parent folders, and returns the size of the file and where it was saved, as in `File downloaded successfully. Size: 48213 bytes. Saved to: <location>/images/photo.jpg`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow writing |
| `path` | string | | The file to create inside the location |
| `url` | string | | The HTTP or HTTPS address to download |

```json
{ "location_id": "com.android.providers.downloads.documents/downloads", "path": "images/photo.jpg", "url": "https://example.com/photo.jpg" }
```

A download is held to the size limit and to the download timeout, which cuts it when the connection or the next data does not arrive in that time, either of which can be switched to Unlimited, plain HTTP and HTTPS servers with certificates that cannot be verified are refused unless you allow them in the settings, and a built-in location accepts only the kinds of file it holds. With Block Local Network Downloads on, a download refuses to connect to the phone itself, to the local network and to VPN addresses, checking the real address of every connection, redirects included, and connecting directly instead of through a system proxy, while cancelling the call stops the transfer at once and deletes the partial file.

## `android_delete_file`

Deletes one file of a location that allows deleting, and never a folder, since a folder given as `path` is refused, returning `File deleted successfully: <path>` once the file is gone.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, which must allow deleting |
| `path` | string | | The file inside the location |

## Errors

| Error | When |
|---|---|
| Invalid params | A required parameter is missing, `offset` or `limit` is out of range, `old_string` is empty, the URL is not valid, or a built-in location does not accept the kind of file |
| Permission denied | The location does not allow writing or deleting |
| Action failed | The location, the file or the folder does not exist, the file is larger than the limit or is not a text file, `old_string` is not in the file, the provider cannot append, the target of a delete is a folder, or the download failed because of the network, the timeout, an HTTP error status or one of the settings above |
