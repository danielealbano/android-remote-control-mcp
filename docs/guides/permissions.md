# Permissions

The server and the tools use the permissions below, where normal permissions are granted at install, while runtime permissions and special accesses need you to grant them, in Settings, Permissions or with [adb](headless-setup.md#grant-the-permissions), and every runtime permission is optional, since the app works without it and only the tools that depend on it stay off until it is granted.

| Permission | Type | Used for |
|---|---|---|
| Accessibility Service | Special access | Reading the screen, every action and the screenshots, which the app cannot work without |
| Notification Listener | Special access | Reading and acting on notifications with the notification tools |
| `INTERNET` | Normal | The HTTP and HTTPS server and the tunnels |
| `ACCESS_NETWORK_STATE` | Normal | Knowing whether the phone is connected |
| `FOREGROUND_SERVICE` | Normal | Running the server as a foreground service |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Normal | The foreground service type of the server |
| `FOREGROUND_SERVICE_DATA_SYNC` | Normal | The foreground service type of the enrollment of the free tunnel |
| `RECEIVE_BOOT_COMPLETED` | Normal | Starting the server when the phone boots |
| `QUERY_ALL_PACKAGES` | Normal | Listing the installed apps for the app tools |
| `KILL_BACKGROUND_PROCESSES` | Normal | Stopping apps in the background with the app tools |
| `com.android.alarm.permission.SET_ALARM` | Normal | Setting alarms and timers in the clock app with the intent tools |
| `POST_NOTIFICATIONS` | Runtime | On Android 13 and later, the notifications of the foreground services, the OAuth approvals, the approvals of elevated shell commands, which are refused at once without it, and the alerts about app updates, Certificate Transparency and the status of the free tunnel |
| `CAMERA` | Runtime | The camera tools |
| `RECORD_AUDIO` | Runtime | The sound of the videos of the camera tools |
| `ACCESS_FINE_LOCATION` | Runtime | The location tool |
| `ACCESS_COARSE_LOCATION` | Runtime | Approximate location |
| `READ_CONTACTS` | Runtime | The contacts tools, together with `WRITE_CONTACTS` |
| `WRITE_CONTACTS` | Runtime | The contacts tools, together with `READ_CONTACTS` |
| `READ_PHONE_STATE` | Runtime | The calls tools, together with the other four calls permissions |
| `CALL_PHONE` | Runtime | Placing calls with the calls tools |
| `ANSWER_PHONE_CALLS` | Runtime | Answering, rejecting and ending calls with the calls tools |
| `READ_CALL_LOG` | Runtime | The call log and the number of the caller, for the calls tools |
| `READ_PHONE_NUMBERS` | Runtime | The numbers of the SIMs themselves, for the calls tools |
| `READ_CALENDAR` | Runtime | The calendar tools, together with `WRITE_CALENDAR` |
| `WRITE_CALENDAR` | Runtime | The calendar tools, together with `READ_CALENDAR` |
| `READ_MEDIA_IMAGES` | Runtime | All the images in the built-in storage locations, on Android 13 and later |
| `READ_MEDIA_VIDEO` | Runtime | All the videos in the built-in storage locations, on Android 13 and later |
| `READ_MEDIA_AUDIO` | Runtime | All the audio in the built-in storage locations, on Android 13 and later |
| `READ_MEDIA_VISUAL_USER_SELECTED` | Runtime | The photos and videos you pick when Android 14 asks for limited access, in the built-in storage locations |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Normal, GMS build only | Asking Android with a single dialog to leave the app out of battery optimization, so the server keeps running in the background, while the FOSS build opens the battery settings instead |
| `moe.shizuku.manager.permission.API_V23` | Runtime, Shizuku | Elevated shell commands through Shizuku, granted in Settings, Shell, Grant access or in the Shizuku app |

If apps are missing from the installed app list, open Settings → Permissions → Read installed app list in ARC. Use **Check visible apps** to see how many apps Android reports. An empty or self-only list can indicate limited visibility, but the check cannot confirm an OEM permission was denied. **Open app settings** takes you to the Android app info page to look for a separate app list permission if your device has one. The check displays only the count and does not change any permissions.

Nothing is granted silently, since every sensitive permission needs an action of yours, while `su` access for elevated commands comes from your root manager, and storage locations beyond the built-in ones are added in Settings, Storage through the system file picker, which grants the app access to the folder you pick and nothing else.
