# Apps

These three tools open an app, list the installed apps and stop an app that runs in the background, and they work by package id, such as `com.android.calculator2`, which `android_list_apps` returns for every app.

## `android_open_app`

Launches an installed app that has a launchable activity and returns `Application '<package_id>' launched successfully.`, failing with invalid params when `package_id` is missing or empty, and with an action failed error when the app is not installed, has nothing to launch or does not start, an error that ends with `The app list permission is not granted, so Android may hide this app.` on the phones whose [app list permission](../guides/permissions.md) is not granted.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `package_id` | string | | The package id of the app |

```json
{ "package_id": "com.android.calculator2" }
```

## `android_list_apps`

Lists the installed apps with their package id, name, version and whether they are system apps, and the two filters can be used together, so the example below lists the apps you installed whose name contains calc, ignoring case.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `filter` | string | `all` | `all`, `user` for the apps you installed, or `system` for the system apps |
| `name_query` | string | | Part of the app name, matched ignoring case |

```json
{ "filter": "user", "name_query": "calc" }
```

```json
[{"package_id":"com.example.app","name":"Example App","version_name":"1.2.3","version_code":42,"is_system":false}]
```

The list needs the `QUERY_ALL_PACKAGES` permission, which Android grants at install, and on the phones that also have an [app list permission](../guides/permissions.md) of their own the tool is offered only once that permission is granted in Settings, Permissions, while a permission revoked later makes the call fail with a permission denied error ending with `App list permission is not granted`. The call also fails with invalid params when `filter` is not one of the three values, or with an action failed error when the installed apps cannot be read.

## `android_close_app`

Stops the process of an app that is in the background and returns `Kill signal sent for application '<package_id>'. Note: this only affects background processes.`, using the `KILL_BACKGROUND_PROCESSES` permission that Android grants at install, so an app in the foreground has to be sent to the background first, with `android_press_home` followed by a short wait such as `android_wait_for_idle`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `package_id` | string | | The package id of the app |

System processes can start again by themselves right after being stopped, and the call fails with invalid params when `package_id` is missing or empty, or with an action failed error when the app is not installed or its process could not be stopped.
