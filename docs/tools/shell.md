# Shell

These tools run shell commands on the phone the way the shell tools of coding agents do, one command per call with `/system/bin/sh -c`, with no persistent shell, no terminal, stdin closed and stdout and stderr combined into one output, and since nothing is remembered between calls, every call names its `workdir` and `envs` sets environment variables for that command alone. When a command exits, every process it left running in its process group is stopped, the results are JSON after the untrusted content warning, and Privacy Mode does not cover these tools, so commands and their output pass through unchanged.

Normal commands need no permission and run as the app itself, while elevated commands run through Shizuku, as the adb shell user or as root when Shizuku runs as root, or through `su` as root, and they are off until you turn on Settings, Shell, Allow elevated commands.

## Processes

`android_shell_exec` waits for its command at most the foreground limit, 90 seconds unless you lower it in Settings, Shell, with the time spent waiting for an approval and starting the command counted toward it, and a command still running at the limit goes on in the background while the call returns its `process_id`. `android_shell_start` returns without waiting for its command to end, except that an elevated command that needs approval first waits for your answer, again at most the foreground limit. Starting an elevated command through Shizuku is never cut short, though, and the app waits up to 10 seconds for Shizuku to start its helper, so either call can return up to 10 seconds after the foreground limit. If the client cancels a call or closes its request before the call returns, the command is stopped, so the foreground limit has to stay below the request timeout of the client, and at least 10 seconds below it for elevated commands through Shizuku.

A background command is stopped after its timeout, 30 minutes by default and at most the maximum setting, 120 minutes by default, where the maximum and the default can be unlimited, which never stops the command, where a command that `android_shell_exec` moved to the background gets the default counted from its start, and every background command is also stopped when the server stops, while a running command keeps the server from [stopping after inactivity](../guides/configuration.md#auto-stop-after-inactivity). At most 16 processes run at the same time and the 32 that finished last are kept, both numbers being settings, and since Android can stop the child processes of apps when more than 32 run on the device, a normal command stopped that way ends with exit code 137 and no other notice.

Each process keeps its output in the memory of the app, the start and the end of it when it grows past the buffer, 1024 KiB by default, and the settings keep the number of running and kept processes times that buffer at or below the output memory cap, 64 MiB by default, while each call returns at most the output per call, 64 KiB by default, the next page starting at `next_offset`, while together `command`, `workdir` and `envs` can take at most the shell script size limit in Settings, Limits (100000 bytes by default) once quoted for the shell, and `justification` at most the shell justification length limit (1000 characters by default). Every shell limit has an Unlimited switch in Settings, Shell, and the script size and justification limits have theirs in Settings, Limits; unlimited, the cap they hold is not checked.

## The scratch folder

Commands can read and write `/storage/emulated/0/Android/data/<application id>/cache/shell`, which is emptied every time the server starts, except for the entries the app cannot delete, such as those an elevated command made unreadable to it, and normal commands run with `umask 0007` so elevated commands can use their files too. The folder is mounted `noexec`, so scripts run with `sh script.sh`, while a binary has to be copied to `/data/local/tmp` with an elevated command and run from there, and the file tools do not show this folder.

## Elevation

A command asks for elevation with `elevated: true` and a `justification`, for that one command, and it runs through Shizuku when Shizuku 13 or later is running and has granted access to the app, otherwise through `su`, which the app looks for in `PATH`, `/system/bin`, `/system/xbin`, `/sbin`, `/su/bin` and `/debug_ramdisk`, and otherwise the call fails and says why. The Shizuku helper process runs only while elevated Shizuku commands run. When Shizuku does not start the helper within 10 seconds, as on many phones with a MediaTek chip, the command runs through Shizuku's own process API instead, as the same user, and so do the next elevated commands, even after the app restarts, until the Shizuku app is updated or replaced. When the app cannot read the version of the Shizuku app, it remembers this only until Shizuku or the app restarts. Since Shizuku connects only to an app process started while elevation was on, turning elevation on is followed by a tap on Restart app in Settings, Shell, which restarts the app and any server that was running.

These rules decide, in this order, what happens to every command the shell tools receive, elevated or not, before anything runs on the phone.

1. The blocklist refuses every command that matches it, elevated or not, where a pattern has to match the whole command, trimmed and case-sensitive, and `*` matches anything, so `*reboot*` refuses every command that contains reboot, although it compares text only, so the same action written another way, with quotes, variables, a script or `envs`, is not refused.
2. With elevation off, every elevated command is refused, and with auto-allow on, every elevated command runs without asking, while otherwise an elevated command that matches the allowlist runs without asking, where a pattern also has to match the whole command, trimmed and case-sensitive, and `*` never matches `;`, `&`, `|`, `` ` ``, `$`, `(`, `)`, `<`, `>` or a line break, and `envs` are not checked against the allowlist.
3. Any other elevated command waits for your approval in a notification that shows the justification and the first 500 characters of the command, whose Approve and Deny buttons need the phone unlocked, where tapping the notification opens a screen with the same choice and dismissing it denies the command, and the wait lasts at most the approval timeout, 60 seconds by default, never beyond the foreground limit, and ends when the server stops, while a phone that cannot show notifications refuses the command at once.

Every elevated command goes to the server log, under the Shell type, with its justification and command, whether it was refused, started, with how it was allowed, its process and its backend, failed to start or ended, with its state and exit code, and since the log keeps at most the first 1500 bytes of an entry and masks text shaped like a UUID, the end of a long command can be missing, while the justification, written first, is always there.

## Results

`android_shell_exec`, `android_shell_start` and `android_shell_output` return the fields of a process, which describe its state, its backend and a page of its output, as listed below.

| Field | Description |
|---|---|
| `process_id` | The id that `android_shell_output` and `android_shell_kill` take |
| `state` | `running`, `exited`, `killed`, `timed_out` or `failed` |
| `exit_code` | The exit code once the command ended, `126` when `workdir` cannot be entered, or `null` while it runs or when no code was reported |
| `backend` | `app`, `shizuku` or `su` |
| `uid` | The Android user id the command runs as |
| `failure` | Why a process failed, such as `Shizuku stopped` or `The server stopped`, or `null` |
| `output` | The output from `output_offset`, as UTF-8 |
| `output_offset` | The byte offset where `output` starts |
| `next_offset` | The offset to read from next |
| `output_total_bytes` | The bytes the command has written so far |
| `output_dropped_bytes` | The bytes skipped between the requested offset and `output_offset`, since only the start and the end of a large output are kept |
| `has_more_output` | Whether output after `next_offset` is available |

`android_shell_kill` and `android_shell_list` return a summary of each process instead, with `process_id`, `state`, `exit_code`, `backend`, `uid`, `failure` and `output_total_bytes` as above, plus `command`, the first 200 characters of the command, `elevated`, and `started_at_ms` and `ended_at_ms`, the start and end times in milliseconds since the epoch, with `null` as the end while the command runs.

## `android_shell_exec`

Runs a command and waits for it to end, at most the foreground limit, after which the command goes on in the background and the call returns its fields with `state` set to `running`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `command` | string | | The command, run with `/system/bin/sh -c` |
| `workdir` | string | | The absolute path of the working folder |
| `envs` | object | `{}` | Environment variables for this command alone, as `"NAME": "value"` strings, with names of letters, digits and underscores that do not start with a digit |
| `elevated` | boolean | `false` | Runs the command through Shizuku or `su` |
| `justification` | string | | Why elevation is needed, required with `elevated`, shown to you and written to the log |

```json
{ "command": "dumpsys battery | head -3", "workdir": "/data/local/tmp", "elevated": true, "justification": "Read the battery state" }
```

```json
{"process_id":2,"state":"exited","exit_code":0,"backend":"shizuku","uid":2000,"failure":null,"output":"Current Battery Service state:\n  AC powered: false\n  USB powered: true\n","output_offset":0,"next_offset":71,"output_total_bytes":71,"output_dropped_bytes":0,"has_more_output":false}
```

## `android_shell_start`

Starts a command in the background and returns its fields without waiting for it to end, normally with `state` set to `running`, and it takes the parameters of `android_shell_exec` plus a timeout of its own.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `timeout_minutes` | integer | The default background timeout | The minutes after which the command is stopped, from 1 up to the maximum background timeout |

```json
{ "command": "logcat -v time", "workdir": "/storage/emulated/0/Android/data/com.danielealbano.androidremotecontrolmcp/cache/shell", "timeout_minutes": 5 }
```

## `android_shell_output`

Returns the output of a process from `offset`, at most the limit for each call, together with its state and exit code, and it can first wait for new output or for the end of the process, which saves polling a long command.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `process_id` | integer | | The process, from `android_shell_exec` or `android_shell_start` |
| `offset` | integer | `0` | The byte offset to read from, which goes on with `next_offset` |
| `wait_seconds` | integer | `0` | Seconds to wait first for output after `offset` or for the process to end, from 0 to the foreground limit |

## `android_shell_kill`

Stops a process together with every process of its process group, with SIGKILL, waits up to 2 seconds for it to end and returns its summary, whose `state` can still be `running` when the process has not ended yet, as when `su` waits for the prompt of the root manager, in which case the kill applies as soon as the command starts.

```json
{ "process_id": 3 }
```

## `android_shell_list`

Lists the running processes and the kept finished ones, oldest first, as `{"processes": [...]}` with one summary per process, and it takes no arguments.

## Errors

| Error | When |
|---|---|
| Invalid params | A parameter is missing, has the wrong type or is out of range, `workdir` is not absolute, `justification` is missing for an elevated command, the command is too long once quoted, or `process_id` is unknown because the process never existed, the server restarted or the process left the finished list |
| Permission denied | The command matches the blocklist, elevation is off, the app cannot show the approval notification, you denied the command or did not answer in time, the server is stopping, or no elevated backend is usable, where the message says why Shizuku cannot be used, such as when it is not installed, not running, older than version 13, without access granted, or waiting for the app to restart, and adds that `su` was not found |
| Action failed | The running limit is reached, the server is not running, or the command could not start through its backend, as when Shizuku stops while it starts the command |

## Security

Normal commands run as the app, so they can read and change everything the app can, its own settings file included, which means a command can turn on elevation and auto-allow by editing it, and they can use any `su` grant or Shizuku access the app holds, by running `su -c` directly for example, so the shell settings decide what the tools allow and never what a command can do. The five shell tools are on by default, like every tool, so unless you trust every client of the server they are best turned off in Settings, MCP Tools, and authentication should stay on whenever other devices can reach the server.

A client that has the notification tools, the accessibility tools or `android_send_intent` can approve its own elevation request, through the notification tools or by sending the approval broadcast with `android_send_intent`, both of which work with the phone locked, or with a tap through the accessibility tools, so the approval is a check for you and not a boundary against such a client. A process that leaves the process group of its command, with `setsid` for example, is not stopped when the command exits, by `android_shell_kill`, by a timeout or when the server stops, it does not appear in `android_shell_list`, and after an elevated command it keeps the elevated user.

When the app process dies, through a crash, a force stop or the system, while elevated commands run through `su`, a root manager that starts the root shell from its own daemon, as Magisk does, can keep those commands running with no timeout and unknown to the next server start, while commands run through Shizuku stop, because Shizuku stops the helper or, for commands run through its process API, because their process group is killed once the app is gone, and normal commands stop with the app.
