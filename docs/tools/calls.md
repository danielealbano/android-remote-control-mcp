# Calls

These eight tools place, answer, reject and end the SIM calls of the phone and read the SIMs, the call state and the call log, through Android's Telecom, Telephony and call log APIs, as an app without the role of default dialer can. They appear in the tool list only while the app holds all five of `READ_PHONE_STATE`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `READ_CALL_LOG` and `READ_PHONE_NUMBERS`, which Settings, Permissions, Calls grants through a Phone dialog and a Call logs dialog, and on a device that cannot make calls, such as a tablet without a phone, only `android_search_call_log` exists, while the other seven are never registered and do not appear in Settings, MCP Tools either.

## SIMs, states and results

An `account_id` names a SIM by its subscription id, a number, as `android_list_phone_accounts` returns it, `sim_slot` is the slot of the SIM as Android reports it, counting from 0, only the active SIMs that can place calls are listed, and an unknown `account_id` is refused.

The state is read from each SIM, so it is `ringing` when one rings, `in_call` when one has a call that is dialing, active or on hold, and `idle` otherwise, and it covers only SIM calls, the ones the actions act on, so the calls of other apps, such as VoIP calls, are not seen. Android reports no moment when an outgoing call connects, and an answering machine picking up looks like an answer, so the results say `dialing` and `answered` and never connected.

A result of `requested` means that Android accepted the request while a call was already in progress, in which case `android_place_call` returns at once, or that the expected state was not reached within 3 seconds, and its `hint` says why that can be and suggests `android_get_call_state`, while the result is final, so a retry of `android_place_call` with the same key never dials again. A `contact` is the `contact_id` and `display_name` of the contact with that number, or `null` when none matches or the Contacts permission is not granted.

## Safe actions

`android_place_call`, `android_answer_call`, `android_reject_call`, `android_end_call` and `android_get_sim_phone_numbers` require `confirm`, and `false` or a missing `confirm` refuses the call with `confirm: must be true, set ONLY after the user explicitly asked for this`, while a value of another type is refused by its type, so an agent sets it to `true` only when you explicitly asked for that call action, or for the number of the phone itself.

`android_place_call` also requires an `idempotency_key` of 1 to 200 characters, with the rules of the [contacts writes](contacts.md#safe-writes), and a call that was not yet handed to Android when the server stops is not placed and ends with `The server stopped before the change was made: nothing was written`. As in the contacts tools, a placeholder seen in this session becomes its real value in every argument, so a placeholder number returned by `android_search_call_log` works both in `android_place_call` and in the `number` of `android_search_call_log`.

## Reading the SIMs and the state

| Tool | Parameters | Result |
|---|---|---|
| `android_list_phone_accounts` | | `accounts`, each with `account_id`, `sim_slot`, `display_name`, `carrier_name` and `default_for_calls`, true for the default SIM for calls |
| `android_get_sim_phone_numbers` | `confirm` | `sims`, each with `account_id`, `sim_slot` and `phone_number`, the number of the SIM itself, or `null` when Android does not expose it, as many SIMs and carriers do not |
| `android_get_call_state` | | `state`, the `account_id` and `sim_slot` of the first SIM in that state, ringing ones first, or `null` when idle, the `number` of the caller while ringing, or `null` when Android does not report it, which is normal during a call, and `contact` |

## `android_place_call`

Calls a number, which Android receives exactly as given, emergency numbers and codes with `*` and `#` included, and a call already in progress does not stop it.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `number` | string | | The number or code to call, not blank |
| `idempotency_key` | string | | See safe actions above |
| `confirm` | boolean | | See safe actions above |
| `account_id` | integer | | The SIM to call from, and without it Android uses the default SIM or asks you |
| `speaker` | boolean | `false` | Starts the call on the speakerphone |

The result has `status` set to `dialing` when a call is in progress within 3 seconds, and otherwise `requested` with a `hint`, which says `A call was already in progress: Android may have held, refused or queued the new call. Check with android_get_call_state.` when one was, or `Android accepted the request but no call started: the phone may be waiting for the user (for example the SIM choice or an emergency number) or the call failed. Check with android_get_call_state.` when nothing started.

## Answering, rejecting and ending

| Tool | Result | Refused when |
|---|---|---|
| `android_answer_call` | `answered` once the call is active within 3 seconds, otherwise `requested` with a hint to check with `android_get_call_state` | No call is ringing |
| `android_reject_call` | `rejected` | No call is ringing, or another call is in progress, since Android would end the call in the foreground, which is the active one, so the ringing call has to be answered or left to ring |
| `android_end_call` | `ended` | A call is ringing, which needs `android_answer_call`, or `android_reject_call` when no other call is in progress, or there is no call, while emergency calls and the calls of other apps cannot be ended |

Each of the three takes only `confirm`, which has to be `true` as described in safe actions above, and returns its result in `status`.

```json
{ "confirm": true }
```

## `android_search_call_log`

Searches the call log, newest first, and returns `calls`, each with `call_id`, `number`, which is `null` when the caller hid it, `type`, `date` in ISO 8601 and UTC, `duration_seconds`, `account_id` and `sim_slot`, both `null` when the SIM of the call is not one of the listed SIMs and always on a device that cannot make calls, and `contact`, followed by `offset` and `has_more`, where a type that Android adds in the future comes back as `unknown`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `number` | string | | A number in any format, local or international, with spaces or dashes, not blank |
| `types` | array of strings | | At least one of `incoming`, `outgoing`, `missed`, `rejected`, `blocked` and `answered_elsewhere` |
| `from` | string | | An ISO 8601 date and time with an offset, included |
| `to` | string | | An ISO 8601 date and time with an offset, excluded, after `from` |
| `limit` | integer | `50` | Calls per page, from 1 up to the page size limit in Settings, Limits (200 by default) |
| `offset` | integer | `0` | Calls to skip |

```json
{"calls":[{"call_id":118,"number":"+16505550100","type":"missed","date":"2026-11-30T09:12:44Z","duration_seconds":0,"account_id":1,"sim_slot":0,"contact":{"contact_id":42,"display_name":"Ann Lee"}}],"offset":0,"has_more":false}
```

Voicemail entries are not available, since Android hides them from apps without the voicemail permission, so `voicemail` is not accepted in `types`, and the number reaches the call log only through its filter URI while the other filters become fixed conditions on numbers, type codes and dates, and never input text.

## Errors

The error messages never contain a phone number or the cause reported by Android, so they can be shown and logged without leaking anything about the calls.

| Case | Message |
|---|---|
| Permission missing | `Calls permission is not granted` |
| Invalid argument | `<path>: <rule>`, such as `from: expected an ISO-8601 date-time with offset` or `to: out of range` |
| Unknown SIM | `account_id not found` |
| Nothing ringing, for answering and rejecting | `No call is ringing` |
| Call waiting, for rejecting | `Another call is in progress: Android would end it, not the ringing call. Use android_answer_call, or let the call ring` |
| Ringing, for ending | `A call is ringing: use android_answer_call, or android_reject_call when no other call is in progress` |
| No call, for ending | `No call in progress` |
| Not done by Android | `Android did not reject the call`, or `Android did not end the call (emergency and app calls cannot be ended)` |
| Refused by Android | `Android refused the call action`, or `The phone state could not be read` for reads |
| Call log | `The call log could not be read` |

## Privacy Mode

With Privacy Mode on, every `number` is handled as a phone number and the `display_name` of a contact by its source, as in the [contacts tools](contacts.md#privacy-mode), while the SIM fields, `account_id`, `sim_slot`, `display_name`, `carrier_name` and `default_for_calls`, and the `phone_number` of `android_get_sim_phone_numbers` are disclosed as they are, and types, dates, durations and states are returned unchanged.

## Security

`android_place_call` calls any number, emergency numbers and paid codes included, so it needs `confirm: true`, which an agent sets only after you asked for the call, and the switches of each tool in Settings, MCP Tools can turn the action tools off. The read tools return the call history and the numbers and names of the people in it, with the untrusted content warning, so unless every client of the server should see them, turn the tools off or do not grant the permissions, while the server log and logcat get only tool names, ids, counts, states and exception class names, never numbers, names, SIM names or carriers.
