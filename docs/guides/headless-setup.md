# Headless setup with adb

The app can be configured and controlled entirely from a computer with adb, without opening its screens, which suits automated setups, CI pipelines and phones nobody looks at, and the commands below take the application id of the installed build in place of `<app-id>`.

| Build | Application id |
|---|---|
| Release, both GMS and FOSS | `com.danielealbano.androidremotecontrolmcp` |
| Debug, GMS | `com.danielealbano.androidremotecontrolmcp.gms.debug` |
| Debug, FOSS | `com.danielealbano.androidremotecontrolmcp.foss.debug` |

Debug builds add their suffix to the application id while the class names stay the same, so the components of the accessibility service and the notification listener always use the package `com.danielealbano.androidremotecontrolmcp.services`, whatever the build.

## Grant the permissions

Normal permissions are granted at install and need no command, runtime permissions are granted with `pm grant`, and the special accesses, the accessibility service and the notification listener, are turned on with `settings put secure` and `cmd notification`, although the special accesses and some runtime permissions need a privileged shell, such as an emulator or a phone that allows `pm grant` and `settings put secure` from adb, so on a standard production phone you grant those in the app, under Settings, Permissions, while emulators and phones that allow it take the commands below as they are.

```bash
# Notifications (Android 13+)
adb shell pm grant <app-id> android.permission.POST_NOTIFICATIONS

# Camera and microphone
adb shell pm grant <app-id> android.permission.CAMERA
adb shell pm grant <app-id> android.permission.RECORD_AUDIO

# Location
adb shell pm grant <app-id> android.permission.ACCESS_FINE_LOCATION
adb shell pm grant <app-id> android.permission.ACCESS_COARSE_LOCATION

# Contacts (the contacts tools need both)
adb shell pm grant <app-id> android.permission.READ_CONTACTS
adb shell pm grant <app-id> android.permission.WRITE_CONTACTS

# Calls (the calls tools need all five)
adb shell pm grant <app-id> android.permission.READ_PHONE_STATE
adb shell pm grant <app-id> android.permission.CALL_PHONE
adb shell pm grant <app-id> android.permission.ANSWER_PHONE_CALLS
adb shell pm grant <app-id> android.permission.READ_CALL_LOG
adb shell pm grant <app-id> android.permission.READ_PHONE_NUMBERS

# SMS (the SMS tools and the SMS events need all three)
adb shell pm grant <app-id> android.permission.READ_SMS
adb shell pm grant <app-id> android.permission.SEND_SMS
adb shell pm grant <app-id> android.permission.RECEIVE_SMS

# Calendar (the calendar tools need both)
adb shell pm grant <app-id> android.permission.READ_CALENDAR
adb shell pm grant <app-id> android.permission.WRITE_CALENDAR

# Media read access (Android 13+), which shows all files in the built-in storage locations
adb shell pm grant <app-id> android.permission.READ_MEDIA_IMAGES
adb shell pm grant <app-id> android.permission.READ_MEDIA_VIDEO
adb shell pm grant <app-id> android.permission.READ_MEDIA_AUDIO

# Accessibility service, required for the screen, the actions and the screenshots
adb shell settings put secure enabled_accessibility_services \
  <app-id>/com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService
adb shell settings put secure accessibility_enabled 1

# Notification listener, required for the notification tools
adb shell cmd notification allow_listener \
  <app-id>/com.danielealbano.androidremotecontrolmcp.services.notifications.McpNotificationListenerService
```

When `cmd notification allow_listener` is not available on the system image of the phone, the secure setting below turns the notification listener on instead, with the same component name.

```bash
adb shell settings put secure enabled_notification_listeners \
  <app-id>/com.danielealbano.androidremotecontrolmcp.services.notifications.McpNotificationListenerService
```

The [app list permission](permissions.md) that some phones have is not among these commands, so on those phones you grant it in the app, under Settings, Permissions, Installed app list, which is the only row they show for it.

Shizuku access is needed only for elevated shell commands through Shizuku, and besides granting it in the app, under Settings, Shell, Grant access, or in the Shizuku app, you can grant it with `adb shell pm grant <app-id> moe.shizuku.manager.permission.API_V23` and then restart Shizuku, which reads it only when it starts. Shizuku connects only to an app process started while elevated commands were on, so after turning them on, tap Restart app in Settings, Shell, while `su` access is granted by your root manager the first time the app runs `su`.

### Everything in one script

The script below grants the runtime permissions of every tool, except the app list permission of the phones that have one, and turns on both special accesses, with `APP_ID` set to the build you installed, and the commands after it check that the grants took effect.

```bash
#!/usr/bin/env bash
set -euo pipefail

# The gms debug build; use com.danielealbano.androidremotecontrolmcp.foss.debug for the foss debug build,
# or com.danielealbano.androidremotecontrolmcp for a release build
APP_ID="com.danielealbano.androidremotecontrolmcp.gms.debug"

ACCESSIBILITY_SERVICE="$APP_ID/com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService"
NOTIFICATION_LISTENER="$APP_ID/com.danielealbano.androidremotecontrolmcp.services.notifications.McpNotificationListenerService"

for perm in \
  android.permission.POST_NOTIFICATIONS \
  android.permission.CAMERA \
  android.permission.RECORD_AUDIO \
  android.permission.ACCESS_FINE_LOCATION \
  android.permission.ACCESS_COARSE_LOCATION \
  android.permission.READ_CONTACTS \
  android.permission.WRITE_CONTACTS \
  android.permission.READ_PHONE_STATE \
  android.permission.CALL_PHONE \
  android.permission.ANSWER_PHONE_CALLS \
  android.permission.READ_CALL_LOG \
  android.permission.READ_PHONE_NUMBERS \
  android.permission.READ_SMS \
  android.permission.SEND_SMS \
  android.permission.RECEIVE_SMS \
  android.permission.READ_CALENDAR \
  android.permission.WRITE_CALENDAR \
  android.permission.READ_MEDIA_IMAGES \
  android.permission.READ_MEDIA_VIDEO \
  android.permission.READ_MEDIA_AUDIO; do
  adb shell pm grant "$APP_ID" "$perm"
done

adb shell settings put secure enabled_accessibility_services "$ACCESSIBILITY_SERVICE"
adb shell settings put secure accessibility_enabled 1
adb shell cmd notification allow_listener "$NOTIFICATION_LISTENER"

echo "Permissions granted for $APP_ID"
```

```bash
# Which build is installed
adb shell pm list packages | grep androidremotecontrolmcp

# The runtime permissions granted
adb shell dumpsys package <app-id> | grep -A40 "runtime permissions"

# Whether the accessibility service is connected
adb shell dumpsys accessibility | grep McpAccessibilityService
```

## Configure the app

The broadcast below changes the settings it carries and leaves every other setting as it is, and the app does not need to be open, while only adb can send it, since the receiver, and the activity that starts the server, are protected by `android.permission.DUMP`, which the adb shell holds and ordinary apps cannot obtain, so an app on the phone cannot use them to reconfigure the server.

```bash
adb shell am broadcast \
  -a com.danielealbano.androidremotecontrolmcp.ADB_CONFIGURE \
  -n <app-id>/com.danielealbano.androidremotecontrolmcp.services.mcp.AdbConfigReceiver \
  --es bearer_token "my-secret-token" \
  --es binding_address "0.0.0.0" \
  --ei port 8080 \
  --ez auto_start_on_boot true \
  --ei auto_stop_after_inactivity_minutes 30 \
  --ez tool_call_indicator_enabled true \
  --ei tool_call_indicator_wait_seconds 15 \
  --ez tool_call_indicator_wait_unlimited false \
  --ez hide_from_recents false \
  --ez https_enabled false \
  --es certificate_source "AUTO_GENERATED" \
  --es certificate_hostname "mcp.local" \
  --ez tunnel_enabled true \
  --es tunnel_provider "android-remote-control-mcp-tunneld" \
  --es arc_tunnel_base_address "arc-tunnel.io" \
  --ez arc_tunnel_ct_check_enabled true \
  --ez arc_tunnel_status_check_enabled true \
  --es cloudflare_tunnel_mode "TOKEN" \
  --es cloudflare_tunnel_token "your-cloudflare-tunnel-token" \
  --es cloudflare_tunnel_extra_args "--edge region1.v2.argotunnel.com:7844" \
  --es cloudflare_tunnel_run_args "--post-quantum" \
  --es ngrok_authtoken "your-ngrok-token" \
  --es ngrok_domain "your-domain.ngrok-free.app" \
  --ei tunnel_local_port 61200 \
  --ei file_size_limit_mb 50 \
  --ez file_size_limit_unlimited false \
  --ez allow_http_downloads false \
  --ez allow_unverified_https_certs false \
  --ez block_local_network_downloads false \
  --ei download_timeout_seconds 60 \
  --ez download_timeout_unlimited false \
  --ei page_size_limit 200 \
  --ez page_size_limit_unlimited false \
  --es device_slug "pixel8" \
  --es tool_permissions '{"disabledTools":["tap"],"disabledParams":{"get_screen_state":["include_screenshot"]}}'
```

Authentication is controlled by `--ez bearer_token_enabled <bool>` and `--ez oauth_enabled <bool>` and never by the value of the token, so clearing the token with `--es bearer_token ""` while the bearer token is enabled makes every `/mcp` request fail with 401 instead of opening the server, and the server accepts requests without authentication only when both switches are false, which fits only a network you trust.

| Extra | Type | Description |
|---|---|---|
| `bearer_token` | string | The value of the static token |
| `bearer_token_enabled` | boolean | Accepts the static token, independently of its value, while the OAuth tokens are accepted as long as `oauth_enabled` is true |
| `oauth_enabled` | boolean | Turns the OAuth 2.1 server on or off |
| `public_url_override` | string | A fixed public host for the OAuth metadata and the links, where empty means detected from each request |
| `binding_address` | string | `127.0.0.1`, `0.0.0.0` or an IP address of the phone |
| `port` | int | The server port, from 1 to 65535 |
| `auto_start_on_boot` | boolean | Starts the server when the phone boots |
| `auto_stop_after_inactivity_minutes` | int | The minutes without a tool call or a running shell command after which the server [stops by itself](configuration.md#auto-stop-after-inactivity), any whole number and not only the choices of the slider, where 0 turns it off |
| `tool_call_indicator_enabled` | boolean | Shows the tool-call banner |
| `tool_call_indicator_wait_seconds` | int | How long the waiting banner stays up after the last tool call, from 0 to 60 seconds, any whole number and not only the steps of the slider |
| `tool_call_indicator_wait_unlimited` | boolean | Keeps the waiting banner up until the next call instead |
| `hide_from_recents` | boolean | Leaves the app out of the recent apps screen |
| `https_enabled` | boolean | Turns HTTPS on |
| `certificate_source` | string | `AUTO_GENERATED` or `CUSTOM` |
| `certificate_hostname` | string | The hostname of the generated certificate |
| `tunnel_enabled` | boolean | Turns the tunnel on |
| `tunnel_provider` | string | `android-remote-control-mcp-tunneld` for the free tunnel, `CLOUDFLARE` or `NGROK` |
| `arc_tunnel_base_address` | string | The base address of the free tunnel service, `arc-tunnel.io` by default, from which the `enroll.`, `connect.` and `d.` hosts derive |
| `arc_tunnel_ct_check_enabled` | boolean | The Certificate Transparency check of the free tunnel, on by default |
| `arc_tunnel_status_check_enabled` | boolean | The status check of the free tunnel service, on by default |
| `arc_tunnel_enroll` | boolean | `true` enrolls the free tunnel, or resumes a failed certificate issuance, with the settings of the same broadcast, while the app is visible and the server is stopped |
| `cloudflare_tunnel_mode` | string | `FREE` for a Quick Tunnel with a random address, or `TOKEN` for a named tunnel with a fixed hostname |
| `cloudflare_tunnel_token` | string | The token of the named tunnel, used in `TOKEN` mode |
| `cloudflare_tunnel_extra_args` | string | Extra arguments for cloudflared, placed before `run` in `TOKEN` mode, such as `--edge region1.v2.argotunnel.com:7844` |
| `cloudflare_tunnel_run_args` | string | Extra arguments placed after `run --token` in `TOKEN` mode, such as `--post-quantum` |
| `ngrok_authtoken` | string | The ngrok authentication token |
| `ngrok_domain` | string | An ngrok custom domain, optional |
| `tunnel_local_port` | int | The port Cloudflare and ngrok forward to on the phone, from 1 to 65535 |
| `file_size_limit_mb` | int | The file size limit, from 1 MB up |
| `file_size_limit_unlimited` | boolean | Removes the file size limit |
| `allow_http_downloads` | boolean | Allows plain HTTP downloads |
| `allow_unverified_https_certs` | boolean | Allows HTTPS certificates that cannot be verified for downloads |
| `block_local_network_downloads` | boolean | Refuses downloads from the phone, the local network and VPN addresses |
| `download_timeout_seconds` | int | The download timeout, the wait for a connection or for the next data, from 10 seconds up |
| `download_timeout_unlimited` | boolean | Removes the download timeout |
| `device_slug` | string | The id added to the tool names |
| `tool_permissions` | string, JSON | The tools and parameters to turn off, as `{"disabledTools":["tool_name"],"disabledParams":{"tool_name":["param"]}}`, with tool names without the `android_` prefix, and it replaces the whole list, so tools it does not name are turned back on, and that includes `wake_screen`, which is off by default: a `disabledTools` list that does not name it turns it on, so name it to keep it off, while the parameters that can be turned off are `include_screenshot` of `get_screen_state`, `audio` of `save_camera_video`, `fresh_fix` of `get_location` and `account_id` of `send_sms` |
| `storage_location_id` | string | An existing storage location, from `android_list_storage_locations` or Settings, Storage, required by the two extras below, where unknown ids are ignored |
| `storage_allow_write` | boolean | Allows writing to that location |
| `storage_allow_delete` | boolean | Allows deleting from that location |
| `shell_elevation_enabled` | boolean | Allows elevated shell commands |
| `shell_auto_allow_elevation` | boolean | Runs every elevated command without asking |
| `shell_blocklist` | string, JSON | The blocklist as a JSON array of patterns, such as `["*reboot*"]`, where `[]` empties it and invalid JSON is ignored |
| `shell_allowlist` | string, JSON | The allowlist as a JSON array of patterns, with the same rules |
| `shell_max_running_processes` | int | From 1 up |
| `shell_max_finished_processes` | int | From 0 up |
| `shell_background_timeout_default_minutes` | int | From 1 minute up to the maximum |
| `shell_background_timeout_max_minutes` | int | From 1 minute up and not below the default, where both can be sent in one broadcast |
| `shell_approval_timeout_seconds` | int | From 10 seconds up |
| `shell_foreground_wait_seconds` | int | From 10 seconds up |
| `shell_output_per_call_kib` | int | From 4 KiB up |
| `shell_output_buffer_kib` | int | From 64 KiB up, where the limits of one broadcast can come in any order |
| `shell_output_memory_cap_mib` | int | From 1 MiB up, the most memory the kept output of all processes may take |
| `<shell limit key>_unlimited` | boolean | Every shell limit above has its `_unlimited` boolean extra, such as `shell_output_buffer_kib_unlimited`, which removes that cap |
| `<limit key>` | int | Any Limits setting from [Configuration](configuration.md#limits), such as `page_size_limit`, from its lowest accepted value up |
| `<limit key>_unlimited` | boolean | Every Limits setting has its `_unlimited` boolean extra, such as `page_size_limit_unlimited`, which removes that cap |

The process counts and the output kept per process are held to the output memory cap of the [shell settings](configuration.md#shell), 64 MiB by default, as they are in the app, unless one of them or the cap itself is sent with its `_unlimited` extra.

## Start and stop the server

The server starts through a small trampoline activity, which Android 12 and later require to start a foreground service from the background, and it works even after the app was force-stopped, with `stop` in place of `start` to stop the server.

```bash
adb shell am start \
  -n <app-id>/com.danielealbano.androidremotecontrolmcp.services.mcp.AdbServiceTrampolineActivity \
  --es action start
```

## Enroll the free tunnel

Enrolling, which gets the phone its name and its certificate, runs in a short foreground service, so from a computer it goes through the same trampoline activity, with the server stopped, and the same command also resumes a certificate issuance that failed.

```bash
adb shell am start \
  -n <app-id>/com.danielealbano.androidremotecontrolmcp.services.mcp.AdbServiceTrampolineActivity \
  --es action enroll-tunnel
```

The `arc_tunnel_enroll` extra of the broadcast does the same while the app is visible, while from the background Android 12 and later refuse to start the foreground service and the app reports that the background start was refused.
