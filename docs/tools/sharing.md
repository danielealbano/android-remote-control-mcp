# Sharing

These two tools connect the Android share sheet with the client, since the app is a share target, so what you share to it from any app waits in an inbox that `android_get_shared_content` empties, while `android_share_file_via_web` goes the other way and turns a file of the phone into a temporary link that the client or you can download.

Both tools can return temporary links served by the MCP server itself, each with a random token of its own, valid for the share link lifetime limit in Settings, Limits (1 hour by default) and for any number of downloads, and since the server keeps the files of these links in memory, all of them together can take at most the share link total size limit (64 MB by default), with at most the share link count limit (20 by default) live links at once. The inbox keeps at most the shared content item limit (5 by default), up to the shared content total size limit (50 MB by default) and the shared content file size limit (10 MB by default) per item, and each item stays for the shared content lifetime limit (1 hour by default).

## `android_get_shared_content`

Returns everything shared to the app since the previous call and empties the inbox, so content has to be shared again to be read again, and it returns a note that explains how to share to the app when nothing is waiting, which is a normal result and never an error.

The result starts with the untrusted content warning and holds one item per shared thing, where text comes inline, text files such as `.txt` or `.json` come inline with their name, type and size, images come as a smaller inline image together with a link to the full resolution, and any other file, such as a PDF, comes as its name, type and size with a link, which a client can read with a web fetch when it is text or a PDF.

```json
{
  "content": [
    { "type": "text", "text": "<untrusted content warning>" },
    { "type": "text", "text": "Meeting at 10am tomorrow" }
  ]
}
```

## `android_share_file_via_web`

Turns a file of a storage location into a temporary link, so a client can read a PDF or a text file of the phone with a web fetch, or you can get a download link, and the result, after the untrusted content warning, gives the name, the type, the size and the link of the file.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `location_id` | string | | The location, from `android_list_storage_locations` |
| `path` | string | | The file inside the location |

```json
{ "location_id": "loc_a1b2c3", "path": "Documents/report.pdf" }
```

```
File 'report.pdf' application/pdf (204800 bytes) at https://device.example.com/s/<token> (expires 1h). web_fetch can read text/PDF; other types are download-only.
```

The file is served from memory, so it can be at most the share link total size limit or the file size limit, whichever is smaller (or only the one that is not unlimited), and the call fails with invalid params when `location_id` or `path` is missing or not a string, and with an action failed error when the file does not exist, the location is not authorized or the file is too large.

## Security

A link works for anyone who has it until it expires, since its random token is its only protection, so the links these tools return deserve the care of a password. With Privacy Mode on, the text that comes from the phone, which means shared text, the content of text files and file names, is redacted before it is returned, while inline images and the bytes served by the links are not.
