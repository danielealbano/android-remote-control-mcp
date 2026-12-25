# SMS

These three tools list, read and send the SMS messages of the phone, as an app that is not the default messaging app can, so they never mark a message as read and never delete one, while MMS, RCS and the chats of other apps are not covered. They appear in the tool list only while the app holds all of `READ_SMS`, `SEND_SMS` and `RECEIVE_SMS`, which Settings, Permissions, SMS grants with a single dialog, and on a device that cannot send SMS, such as many tablets, `android_send_sms` is never registered and does not appear in Settings, MCP Tools either.

When the app was downloaded on the phone, Android can say that the app was denied access to SMS instead of asking, and the permission can be granted once restricted settings are allowed for the app, as for [the accessibility service](../getting-started/setup.md#the-accessibility-service).

The Event Channel can also send every incoming message to an endpoint as it arrives, through its [SMS event source](../guides/event-channel.md#event-sources), which uses the same permissions and has a switch of its own.

## `android_list_sms`

Lists the messages, newest first, and returns `messages`, each with `id`, `number`, `date` in ISO 8601 and UTC, `mailbox`, `read`, `account_id` and `delivery`, followed by `has_more`, while the text of a message comes only from `android_peek_sms`. The `number` is the sender of a received message and the recipient of a sent one, it and the `account_id` are `null` when Android did not store them, and `mailbox` is `other` for a message in none of the mailboxes below.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `number` | string | | The other side of the message, its sender or its recipient, as a number in any format, local or international, with spaces or dashes, not blank, where a local number is read with the country of the phone, or as the name of an alphanumeric sender, which has to match exactly |
| `mailbox` | string | | One of `inbox`, `sent`, `draft`, `outbox`, `failed` and `queued`, and without it every message |
| `unread_only` | boolean | `false` | Returns only the unread messages |
| `from` | string | | An ISO 8601 date and time with an offset, included |
| `to` | string | | An ISO 8601 date and time with an offset, excluded, after `from` |
| `limit` | integer | `50` | Messages per page, from 1 up to the page size limit in Settings, Limits (200 by default) |
| `offset` | integer | `0` | Messages to skip |
| `include_contact` | boolean | `false` | Adds `contact` to each message, the `contact_id` and `display_name` of the contact with that number, or `null` when none matches or the Contacts permission is not granted |

```json
{"messages":[{"id":57,"number":"+15555550100","date":"2026-12-20T09:12:44Z","mailbox":"inbox","read":false,"account_id":1,"delivery":"none"}],"has_more":false}
```

The `delivery` of a message is the delivery report that Android stored for it, `none` when there is no report, `pending`, `delivered` or `failed`, and it can change later, when the carrier sends the report.

## `android_peek_sms`

Returns the message with the given `id` with the same fields and its whole text in `body`, without changing its read state, and takes `include_contact` as the list does.

```json
{ "id": 57 }
```

## `android_send_sms`

Sends a message to a number, which Android receives exactly as given, and a long text goes out in several parts, each of which the carrier can charge for.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `number` | string | | The number to send to, not blank |
| `body` | string | | The text, not blank, up to the SMS body length limit in Settings, Limits (1600 UTF-16 code units by default) |
| `confirm` | boolean | | Has to be `true`, which an agent sets only after you explicitly asked for this message |
| `idempotency_key` | string | | A key of 1 to 200 characters, with the rules of the [contacts writes](contacts.md#safe-writes) |
| `account_id` | integer | | The SIM to send from, as `android_list_phone_accounts` returns it, available only while the app holds the five Calls permissions, and without it Android uses the default SIM for SMS |
| `wait_seconds` | integer | `10` | How long to wait for Android to confirm that the message was sent, from 0 up to the SMS send wait limit in Settings, Limits (60 by default), where 0 returns `pending` at once |
| `delivery_report` | boolean | `false` | Asks the carrier for a delivery report, which some carriers charge for and others do not support |

```json
{ "number": "+15555550100", "body": "See you at 10", "confirm": true, "idempotency_key": "5f0c1f8e-appointment" }
```

The result has `status`, the number of `parts` and the `id` of the message, or `null` when Android did not report it.

| `status` | Meaning |
|---|---|
| `sent` | Android confirmed that every part was sent, while whether the message arrived is in its `delivery`, when you asked for a report |
| `failed` | At least one part was not sent, for the `reason` that Android gave, although other parts may have gone out, and some phones do not keep a message that failed, so its `id` can later answer `SMS not found` |
| `pending` | Android had not confirmed every part when the wait ended, and a `hint` says how to check |

After `pending`, the message is found with `android_list_sms` by its number, in `sent` or in `failed`, so both have to be checked, but Android can add it there only once the sending has finished, so an empty result right after `pending` does not mean that the message was not sent. The agent has to wait and check again, or ask you to look at the phone, before it sends the message with a new key, since the message can then go out twice and be charged twice, while a retry with the same key only returns the stored result, `pending` included.

## Errors

| Case | Message |
|---|---|
| Permission missing | `SMS permission required`, or `SMS access denied` when Android refuses the access |
| Invalid argument | `<path>: <rule>`, such as `limit: must be 1 to 200` or `from: expected ISO 8601 with offset` |
| Not confirmed | `confirm: must be true only after an explicit user request` |
| Unknown message | `SMS not found` |
| Unknown SIM | `Unknown account_id. Check android_list_phone_accounts.` |
| SIM choice not available | `account_id is disabled or lacks the Calls permission`, or `Calls permission required` |
| No default SIM for SMS | `No default SMS account. Choose a default SMS SIM.` |
| SIMs not readable | `Cannot verify SMS account` |
| Refused by Android | `Android could not submit the SMS. Check the phone before trying again.`, or `Cannot split this SMS` |
| Device without SMS | `SMS sending unsupported`, or `SMS is unavailable on this device` |
| Messages not readable | `Could not read SMS`, or `SMS provider unavailable` |

## Privacy Mode

With Privacy Mode on, every `number` is handled as a phone number and the `display_name` of a contact by its source, as in the [contacts tools](contacts.md#privacy-mode), the `body` goes through detection, which can leave a verification code readable, and ids, dates, mailboxes and states are returned unchanged, while when the model is needed and not available the tool returns an error and no data. A filter by `number` finds the same messages as with Privacy Mode off, so it can confirm a number that is hidden, and a placeholder seen in this session becomes its real value in every argument, so a hidden number works both in the `number` of `android_list_sms` and in a message to send, while one that does not resolve refuses the call with Privacy Mode on and is taken as given with it off.

## Security

Messages can contain verification codes and are written by other people, so both reading tools return them with the untrusted content warning, and unless every client of the server should read them, turn the tools off in Settings, MCP Tools or do not grant the permission. `android_send_sms` can cost money, so it needs `confirm: true`, and it can be turned off on its own.
