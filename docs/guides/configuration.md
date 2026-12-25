# Configuration

Every setting lives in the app, grouped by screen under Settings, and most of them can also be set from a computer with adb, as the [headless setup](headless-setup.md) describes, while the defaults below are what a new install starts with.

## Server and access

| Setting | Default | Description |
|---|---|---|
| Port | `8080` | The port of the HTTP or HTTPS server |
| Binding Address | `127.0.0.1` | `127.0.0.1` for the phone alone, to use with a tunnel or, for local testing, adb port forwarding, `0.0.0.0` for every network, or one IP address of the phone, as [reaching the server](remote-access.md) explains |
| Bearer Token | On, with a generated UUID | The static token in Settings, Access, accepted on `/mcp` while its switch is on, as the OAuth tokens are while OAuth is on, so a request needs a token of a method that is on, and clearing the value does not turn authentication off |
| OAuth | On | The OAuth 2.1 server of the app, which Claude.ai, Claude Desktop, ChatGPT, Gemini and Kimi use, in Settings, Access |
| Public URL override | Empty, so detected from each request | A fixed public host for the OAuth metadata and the links |
| HTTPS | Off | HTTPS with a self-signed certificate generated for a hostname you choose, or with a `.p12` or `.pfx` certificate you upload |
| Auto-start on Boot | Off | Starts the server when the phone boots |
| Auto-stop after inactivity | Off | Stops the server, tunnel included, once no tool call and no shell command has run for the time you set with the slider, from 5 to 45 minutes or from 1 to 24 hours, as described below, from the next start of the server |
| Show tool-call indicator | On | Shows a banner at the top of the screen with what each tool call does, such as Taking a screenshot or Opening Calculator, and between calls a waiting banner for the time below, from the next start of the server |
| Banner wait (seconds) | 15 | How long the waiting banner stays up after the last tool call ends, set with a slider from 0 to 60 seconds in steps of 5, where 0 hides the banner as soon as the call ends, from the next start of the server, and the Unlimited switch below the slider keeps the banner up until the next call instead |
| Device Slug | Empty | Adds an id to the tool names, so `pixel7` turns `android_tap` into `android_pixel7_tap` |
| Tool Permissions | Everything on, except `android_wake_screen` | Turns single tools and parameters on and off, in Settings, MCP Tools |

### Auto-stop after inactivity

The time starts when the server starts, and starts again when the last tool call or shell command ends, so a tool call that is still running and a command left in the background both keep the server running, however long they take. Every tool call that passes the authentication counts, even one that fails, while connecting, listing the tools and opening file links do not. A server that stopped this way stays off, also after an update of the app, until you start it again from the app or [with adb](headless-setup.md#start-and-stop-the-server), and Auto-start on Boot starts it again when the phone boots, while the app writes the reason in the server log and shows a notification without sound. The [event channel](event-channel.md) is separate and keeps running.

Exempt the app from battery optimization, as the card on the Server screen asks, so Android stops the server on time in deep sleep too: without the exemption it can wait until the phone wakes up, and a tool call that arrives in the meantime is refused and stops the server at once.

## Tunnel

| Setting | Default | Description |
|---|---|---|
| Remote Access Tunnel | Off | Gives the server a public HTTPS address through the free end-to-end encrypted tunnel, Cloudflare or ngrok |
| Tunnel Local Port | A random port from 61000 to 65535 | The port Cloudflare and ngrok forward to on the phone |

Cloudflare and ngrok forward to `http://localhost:<port>`, so when the server already serves plain HTTP on `127.0.0.1` on that port, which happens with the binding set to localhost, to the network or to the specific address `127.0.0.1`, the tunnel uses it, while otherwise the server opens a plain HTTP listener of its own on `127.0.0.1` on that port, with the same authentication, so with HTTPS on and one of those bindings the port must differ from the server port. Installs from before this setting existed keep the server port instead of a random one, unless their HTTPS kept their Cloudflare or ngrok tunnel off.

## Files and downloads

| Setting | Default | Description |
|---|---|---|
| File Size Limit | 50 MB | The largest file the file tools handle, from 1 MB up; the Unlimited switch below the field removes the limit |
| Allow HTTP Downloads | Off | Lets `android_download_from_url` use plain HTTP |
| Allow Unverified HTTPS | Off | Lets `android_download_from_url` accept self-signed or invalid certificates, which is less safe |
| Block Local Network Downloads | Off | Makes `android_download_from_url` refuse to connect to the phone itself, the local network and VPN addresses |
| Download Timeout | 60 seconds | How long a download waits for a connection or for the next data, from 10 seconds up; the Unlimited switch below the field removes the timeout |

Block Local Network Downloads covers loopback, unspecified, private, link-local, CGNAT and Tailscale addresses and IPv6 unique-local addresses, together with their IPv4-mapped and IPv4-compatible IPv6 forms, and it checks the real address of every connection, redirects included.

## Shell

Every shell setting is in Settings, Shell and applies at once, also while the server runs, and the [shell tool reference](../tools/shell.md) explains how the blocklist, the allowlist and the approvals decide what runs.

| Setting | Default | Description |
|---|---|---|
| Allow Elevated Commands | Off | Lets clients ask to run single commands through Shizuku, as the adb shell user or as root when Shizuku runs as root, or through `su` as root |
| Auto-allow Elevation | Off | Runs every elevated command without asking, while the blocklist still applies |
| Blocklist | Empty | Patterns of commands that are always refused, elevated or not, where a pattern matches the whole command and `*` matches anything, as in `*reboot*` |
| Allowlist | Empty | Patterns of elevated commands that run without asking while auto-allow is off, where a pattern matches the whole command, trimmed and case-sensitive, and `*` never matches `;`, `&`, a pipe, a backquote, `$`, parentheses, `<`, `>` or a line break |
| Maximum Running Processes | 16 | From 1 up, keeping in mind that Android can stop the child processes of apps when more than 32 run on the device |
| Finished Processes Kept | 32 | From 0 up |
| Background Timeout, Default | 30 minutes | From 1 minute up to the maximum |
| Background Timeout, Maximum | 120 minutes | From 1 minute up, and never below the default |
| Approval Timeout | 60 seconds | From 10 seconds up |
| Foreground Wait Limit | 90 seconds | From 10 seconds up, the longest `android_shell_exec` waits before the command goes on in the background |
| Output per Call | 64 KiB | From 4 KiB up |
| Output Kept per Process | 1024 KiB | From 64 KiB up, beyond which only the start and the end of the output are kept |
| Output Memory Cap | 64 MiB | From 1 MiB up, the most memory the kept output of all processes may take |

Every shell limit has an Unlimited switch below its field, which removes that cap: an unlimited background timeout never stops the command, an unlimited output memory cap or output kept per process removes the memory check, and an unlimited background timeout maximum lets the default be unlimited too. The output of every running and every kept finished process stays in the memory of the app, so the running processes plus the kept ones, times the output kept per process, may not go above the Output Memory Cap, and the app refuses a change that would go over it unless one of those limits is unlimited. The blocklist and the allowlist compare text only, so the same action written another way is not refused, and the environment variables sent with a command are not checked against the allowlist.

## Limits

Settings, Limits holds the caps the tools enforce when a caller gives no reason to stop, each with its number and an Unlimited switch that removes the cap; a number has no upper bound, only its lowest accepted value, and the changes take effect when the MCP server next starts, while the file page size and the shell limits apply at once. The remaining settings with a cap (File Size Limit, Download Timeout, Banner wait and the shell limits) have their switches on their own screens, and the values shown below are the defaults.

| Setting | Default | What it caps |
|---|---|---|
| Page size limit (rows) | `200` | The rows or lines of one page: `android_list_files`, `android_read_file`, `android_search_contacts`, `android_search_calendar_events`, `android_search_call_log` and `android_list_sms` |
| Calendar search window limit (days) | `366` | How far after `from` the `to` of `android_search_calendar_events` may be |
| SMS body length limit (characters) | `1600` | The body of `android_send_sms` |
| SMS send wait limit (seconds) | `60` | The `wait_seconds` of `android_send_sms` |
| Notification snooze limit (days) | `7` | The `duration_ms` of `android_notification_snooze` |
| Notification reply length limit (characters) | `10000` | The `text` of `android_notification_reply` |
| Text input length limit (characters) | `2000` | The text of `android_type_append_text`, `android_type_insert_text` and the `new_text` of `android_type_replace_text` |
| Text search length limit (characters) | `10000` | The `search` of `android_type_replace_text` |
| Typing delay limit (milliseconds) | `5000` | The `typing_speed` of the typing tools, whose lowest value stays 10 ms |
| Gesture duration limit (seconds) | `60` | The `duration` of the touch and gesture tools |
| Custom gesture path limit | `10` | The paths of `android_custom_gesture` |
| Custom gesture points per path limit | `100` | The points of one path of `android_custom_gesture` |
| Scroll variance limit (percent) | `20` | The `variance` of `android_scroll` |
| Scroll-to-node attempt limit | `5` | How many times `android_scroll_to_node` scrolls before it gives up |
| Wait timeout limit (seconds) | `30` | The `timeout` of `android_wait_for_node` and `android_wait_for_idle` |
| Node screenshot count limit | `100` | The `node_ids` of `android_get_node_screenshots` |
| Screenshot size limit (pixels) | `700` | The longest side of the screenshot of `android_get_screen_state` |
| Video duration limit (seconds) | `30` | The `duration` of `android_save_camera_video` |
| Inline photo width limit (pixels) | `1920` | The width of the inline photo of `android_take_camera_photo` |
| Inline photo height limit (pixels) | `1080` | The height of the inline photo of `android_take_camera_photo` |
| Shell script size limit (bytes) | `100000` | `command`, `workdir` and `envs` together once quoted for the shell |
| Shell justification length limit (characters) | `1000` | The `justification` of an elevated shell command |
| Share link count limit | `20` | How many share links may exist at once |
| Share link total size limit (MB) | `64` | The total size of the share links held in memory |
| Share link lifetime limit (minutes) | `60` | How long a share link stays alive |
| Shared content item limit | `5` | How many shared content items the inbox keeps |
| Shared content total size limit (MB) | `50` | The total size of the shared content inbox |
| Shared content file size limit (MB) | `10` | The largest item the shared content inbox accepts |
| Shared content lifetime limit (minutes) | `60` | How long a shared content item stays in the inbox |
| Fresh location fix timeout (seconds) | `10` | How long `android_get_location` with `fresh_fix=true` waits for a fix |

## Language

The app has no language setting, since it shows its screens, notifications and server log in the first language of the phone's language list that it has, or in English when the list has none of them. Besides English it has translations into Italian, French, German, Spanish, Portuguese, Chinese, Korean, Russian, Japanese, Hindi, Tamil, Malay, Bengali, Marathi and Telugu, with separate translations for the Spanish of Spain and of Latin America, the Portuguese of Portugal and of Brazil and Chinese in simplified and traditional characters, while French in Canada and Chinese in Hong Kong use the words of their region where these differ. Everything the app sends to an AI client, from the tools and their descriptions to their results and errors, stays in English whatever the language of the phone, while a server log entry keeps the language the app had when the entry was written, so the entries written before you change the language stay in the old one, and the values inside an entry, such as addresses, names, commands and setting values, appear as they are, like the errors that come from other apps and servers, which are often in English.
