# Calendar

These ten tools read and change the calendars of the phone and their events through Android's calendar provider, and every change is written as the AOSP Calendar app writes it, so the sync adapter of the account, such as Google's, uploads it as it would upload a change made in that app. They appear in the tool list only while the app holds both `READ_CALENDAR` and `WRITE_CALENDAR`, which Settings, Permissions, Calendar grants with one dialog, and like every tool each of them can be turned off in Settings, MCP Tools.

## Calendars

A calendar is `local` when it lives only on the phone, with the account type `LOCAL`, like the ones `android_create_calendar` makes, whose account name and owner account are `Android Remote Control MCP`, and it is `writable` when events can be created and changed in it, which holds for a local calendar and for one whose account gives at least contributor access, so an event write on any other calendar is refused with `The calendar is read-only`, as is `android_respond_to_calendar_event` on a calendar with less than respond access. Only local calendars can be renamed, recolored or deleted, while `visible` can change on any calendar, deleting a calendar deletes its events too, and calendars and events marked as deleted are treated as if they did not exist.

## Events, occurrences and scope

An event is a single event, a repeating event, which is a series with a recurrence rule or recurrence dates, or a changed occurrence of a series, which has an `original_event_id` and an `occurrence_id`, where an `occurrence_id` names one occurrence by its original start in epoch milliseconds, as `android_search_calendar_events` returns it.

A `scope`, one of `this`, `this_and_following` and `all`, is required to change or delete a repeating event and refused for a single event or a changed occurrence, which are changed through their own `event_id`, and an `occurrence_id` without a `scope` is refused too. `this` and `this_and_following` need the `occurrence_id` of an occurrence of the series, since a changed occurrence is found under its own `event_id`, while `all` needs one only together with `set_time` or with `set_recurrence` set to `null`, because those operations refer to that occurrence, and without it the call is refused with `occurrence_id: required with scope all to change the time or to stop repeating`.

| Scope | What it changes |
|---|---|
| `this` | On a synced calendar such as Google's, a changed occurrence replaces that occurrence, with the attendees of the series and their answers, its reminders and the changes, while a delete cancels the occurrence, and the series has to be synced first, so right after it is created the call is refused with `The event is not synced yet: try again once it is, usually within a minute`. On a local calendar the occurrence is excluded from the series and, for an update, a single event with the changes takes its place |
| `this_and_following` | The series ends before the occurrence, its end date becoming one second before it, or the day before for an all-day series, and a new series starts from it with the changes, the attendees and reminders of the series and the same end, where an end date moves with the start, a count becomes an end date and no end stays no end. From the start of the series it works as `all`, and a delete only ends the series, also deleting the changed occurrences from there on in a local calendar |
| `all` | The series changes in place, where `set_time` gives the new times of the reference occurrence and every occurrence moves by the same wall-clock shift, the end date and the extra dates included, and on a local calendar the excluded dates too, while `set_recurrence` set to `null` replaces the series with a single event on the reference occurrence, as the Calendar app does, and a delete deletes the series |

A series made only of recurrence dates, with no rule, has a start that is not an occurrence, so it keeps nothing before its first date and a split there deletes its row, while a series with several rules, a count together with recurrence dates or without a last date, or a split at one of the recurrence dates of a series that also has a rule, cannot be split and is refused with `scope: this series cannot be split, change this or all occurrences`. A `set_recurrence` with `this`, or on a changed occurrence, is refused with `operations[i].recurrence: a single occurrence cannot repeat`, since a single occurrence cannot become a series of its own.

The changed occurrences that a split, or an `all` change of the time or of the rule, leaves behind are handled only on a local calendar, where a cancelled one stays cancelled, its date excluded in the series written, and a changed one is deleted, so its occurrence follows the series again, while a split moves the excluded dates along with the occurrences they exclude. On a synced calendar they are left to the account, as the AOSP Calendar app leaves them, so the excluded dates are written back as they were read and the new series of a split gets none, and on Google the occurrences deleted or changed before a series is moved or split come back as plain occurrences of the series, which means those changes are lost.

## Times and repeat rules

A timed event takes `start` and `end`, ISO 8601 date-times with an offset where `end` comes after `start`, and `time_zone`, an IANA zone id such as `Europe/Rome`, where offset ids are refused and the default is the zone of the phone, while an all-day event takes `all_day: true` with `start_date` and `end_date` as `YYYY-MM-DD`, both included, where `end_date` defaults to `start_date` and cannot come before it. Giving `start`, `end` or `time_zone` together with `all_day`, or `start_date` or `end_date` without it, is refused, and in results a timed event has `start` and `end` with the offset of the zone of the phone at that instant and an all-day event has `start_date` and `end_date`, both included, while the times of a repeating event are those of the start of its series.

A `recurrence` is an RFC 5545 RRULE, where a leading `RRULE:` in any case is removed, made of `KEY=VALUE` parts separated by `;`, with each key at most once and among `FREQ`, `UNTIL`, `COUNT`, `INTERVAL`, `BYSECOND`, `BYMINUTE`, `BYHOUR`, `BYDAY`, `BYMONTHDAY`, `BYYEARDAY`, `BYWEEKNO`, `BYMONTH`, `BYSETPOS` and `WKST`. `FREQ` is one of `SECONDLY`, `MINUTELY`, `HOURLY`, `DAILY`, `WEEKLY`, `MONTHLY` and `YEARLY`, `COUNT` and `INTERVAL` are 1 or more and `COUNT` cannot be set together with `UNTIL`, which is `yyyyMMddTHHmmssZ` for a timed event and `yyyyMMdd` for an all-day one, and since Android always counts the start as an occurrence, a `WEEKLY` rule with `BYDAY` has to include the weekday of the start and a `MONTHLY` rule with only positive `BYMONTHDAY` values the day of the month of the start, also after a `set_time` that keeps the rule, while a rule that breaks any of this is refused with `<path>: not a valid RRULE (<reason>)`.

## Attendees and reminders

An attendee is given with `email`, not blank, `name` and `type`, one of `required`, the default, `optional` and `resource`, and an e-mail already on the event, in any case, is refused with `<path>: already an attendee`, while in results an attendee has `attendee_id`, `name`, `email`, `relationship`, one of `none`, `attendee`, `organizer`, `performer` and `speaker`, `type`, one of `none`, `required`, `optional` and `resource`, and `status`, one of `none`, `accepted`, `declined`, `invited` and `tentative`, where an attendee added through these tools has the relationship `attendee` and the status `none`. When an event on a synced calendar gets attendees and has none for the owner account of the calendar, an accepted organizer row for that account is added, as the Calendar app adds it, which never happens on a local calendar.

A reminder is given with `minutes`, required and 0 or more, and `method`, one of `alert`, the default, `email`, `sms` and `alarm`, and it comes back with `reminder_id`, `minutes` and `method`, which reads `default` for the default method of the calendar. A calendar may limit the types of its attendees, the availability values, the reminder methods and the number of reminders, and a value it does not allow is refused with `<path>: not allowed by this calendar`, while every new event gets the attendee data flag and the confirmed status, as the Calendar app sets them, and a code with no name of its own comes back as `<field>_<value>`, such as `relationship_9`.

## Safe writes

`android_delete_calendar` and `android_delete_calendar_event` require `confirm`, and `android_create_calendar`, `android_create_calendar_event`, `android_update_calendar_event` and `android_respond_to_calendar_event` require an `idempotency_key` of 1 to 200 characters, both with the rules of the [contacts writes](contacts.md#safe-writes), while `android_update_calendar` only sets values, so it takes no key. When the outcome of a change is unknown an agent checks with `android_get_calendar_event` or `android_search_calendar_events`, or with `android_list_calendars` for a calendar, and then retries with a new key, and as in the contacts tools a placeholder seen in this session becomes its real value in every argument, while with Privacy Mode on a placeholder that does not resolve refuses the call.

Every write is one batch, applied together or not at all, so a batch that Android refuses as too large is refused, and a change to a repeating event first checks that the series still has the times and rules that were read, and for a new changed occurrence that none was made in the meantime, so a concurrent change refuses the call with `The event changed during this call: read it again with android_get_calendar_event` instead of being lost.

## Managing calendars

| Tool | Parameters | Result |
|---|---|---|
| `android_list_calendars` | `include_hidden`, a boolean, `false` by default, to also list the calendars that are not visible | `calendars`, by id, each with `calendar_id`, `display_name`, `account_name`, `account_type`, `local`, `writable`, `visible`, `primary` and `color` as `#RRGGBB`, or `null` |
| `android_create_calendar` | `display_name`, not blank, `idempotency_key` and `color` as `#RRGGBB`, `#039BE5` by default | `calendar_id` of the new local calendar, on the phone only, visible, synced and in the zone of the phone |
| `android_update_calendar` | `calendar_id` and at least one of `display_name`, not blank, and `color`, both for local calendars only, and `visible`, for any calendar | `calendar_id` |
| `android_delete_calendar` | `calendar_id` and `confirm` | `deleted_calendar_id`, once the local calendar is deleted with all its events |

## `android_search_calendar_events`

Finds the occurrences of events in a time window, where a timed occurrence is found when it overlaps the window and an all-day one when its dates overlap the dates of the window in the zone of the phone, sorted by start, with an all-day occurrence at midnight of its first day in that zone, then by `event_id` and `occurrence_id`, and with the cancelled ones left out.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `from` | string | Now | An ISO 8601 date-time with an offset |
| `to` | string | `from` plus 7 days | An ISO 8601 date-time with an offset, after `from` and at most the calendar search window limit in Settings, Limits (366 days by default) later |
| `query` | string | | Text to find in titles, descriptions, locations and the names and e-mail addresses of guests, trimmed, where a blank query finds every event and any other needs a letter or a digit |
| `calendar_ids` | array of integers | | Only these calendars |
| `include_hidden_calendars` | boolean | `false` | Also searches the calendars that are not visible |
| `limit` | integer | `50` | Occurrences per page, from 1 up to the page size limit in Settings, Limits (200 by default) |
| `offset` | integer | `0` | Occurrences to skip |

It returns `events`, each with `event_id`, `occurrence_id`, which is `null` for a single event, `calendar_id`, `title`, `location`, `all_day`, the times, `repeating`, true for a repeating event or a changed occurrence, and `status`, which is `tentative`, `confirmed` or `null`, followed by `total`, `offset` and `has_more`.

```json
{"events":[{"event_id":118,"occurrence_id":1796716800000,"calendar_id":3,"title":"Standup","location":"Room 1","all_day":false,"start":"2026-12-08T09:00:00+01:00","end":"2026-12-08T09:15:00+01:00","repeating":true,"status":"confirmed"}],"total":1,"offset":0,"has_more":false}
```

The query reaches the provider only through its search URI, so `%`, `_` and `'` are plain text, and Privacy Mode never changes which events are found, only the values returned for them.

## `android_get_calendar_event`

Takes an `event_id` and returns `event_id`, `calendar_id`, `title`, `description`, `location`, `all_day`, the times and `time_zone`, the zone of the event itself, `recurrence`, the RRULE or `null`, `original_event_id` and `occurrence_id` for a changed occurrence only, `status`, one of `tentative`, `confirmed` and `canceled` or `null`, `availability`, one of `busy`, `free` and `tentative`, `access`, one of `default`, `confidential`, `private` and `public`, `organizer`, `self_status`, the status of the attendee row of the owner of the calendar or `null` without one, `attendees` and `reminders`.

## `android_create_calendar_event`

Creates a timed or all-day event, repeating or not, with its attendees and reminders, in a writable calendar, and returns the `event_id` of the new event, while a retry with the same key and arguments creates nothing and returns the same `event_id`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `calendar_id` | integer | | A writable calendar |
| `idempotency_key` | string | | See safe writes above |
| `title` | string | | The title, not blank |
| `start`, `end` and `time_zone`, or `all_day`, `start_date` and `end_date` | | | The times, as described in times and repeat rules above |
| `description` | string | | The description |
| `location` | string | | The place |
| `recurrence` | string | | An RRULE, which makes the event repeat |
| `availability` | string | | `busy`, `free` or `tentative` |
| `access` | string | | `default`, `confidential`, `private` or `public` |
| `attendees` | array of objects | | Each with `email`, `name` and `type` |
| `reminders` | array of objects | | Each with `minutes` and `method` |

```json
{"calendar_id":3,"idempotency_key":"4f1c2a9e-standup","title":"Standup","start":"2026-12-08T09:00:00+01:00","end":"2026-12-08T09:15:00+01:00","time_zone":"Europe/Rome","recurrence":"FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR","reminders":[{"minutes":10}]}
```

## `android_update_calendar_event`

Changes an event with a list of `operations`, applied together or not at all, each with its kind in `op` and its fields beside it.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `event_id` | integer | | The event |
| `idempotency_key` | string | | See safe writes above |
| `operations` | array of objects | | At least one operation |
| `scope` | string | | `this`, `this_and_following` or `all`, for repeating events only |
| `occurrence_id` | integer | | The occurrence, as described in events, occurrences and scope above |

| `op` | Fields |
|---|---|
| `set_title` | `title`, not blank |
| `set_description` and `set_location` | `text`, where an empty text removes the value |
| `set_time` | The times of the occurrence the scope starts from |
| `set_recurrence` | `recurrence`, an RRULE, or `null` to stop repeating, which with `all` leaves a single event on the `occurrence_id` occurrence, moved by any `set_time`, with `this_and_following` ends the series there and keeps that occurrence as a single event, and on a single event changes nothing |
| `set_availability` | `availability` |
| `set_access` | `access` |
| `add_attendee` | `email`, `name` and `type` |
| `remove_attendee` | `attendee_id`, from `android_get_calendar_event`, of the series itself when a scope is given |
| `add_reminder` | `minutes` and `method` |
| `remove_reminder` | `reminder_id`, from `android_get_calendar_event`, of the series itself when a scope is given |

A second `set_` operation of the same kind, or the same id removed twice, is refused with `operations[i]: repeats an earlier operation`, and an id that belongs to another event is reported as `attendee_id not found` or `reminder_id not found`. The result has `event_id`, the event written, which is the event itself or the new changed occurrence, single event or series that holds the change, followed by `added_attendee_ids` and `added_reminder_ids` in the order of the operations, as ids of the rows of that event.

## `android_delete_calendar_event`

Takes an `event_id` and `confirm`, and for a repeating event a `scope` and an `occurrence_id` as described in events, occurrences and scope above, and returns `deleted_event_id`, along with the `occurrence_id` when one occurrence was deleted, where a changed occurrence of a synced series is cancelled, as the Calendar app does, and any other single event is deleted.

## `android_respond_to_calendar_event`

Answers an event as the owner of its calendar, which is the attendee whose e-mail is the owner account of the calendar in any case, and returns `event_id`, the event whose answer changed, which with `this` is the new event for that occurrence, and `response`, while without an attendee row for the owner the call is refused with `You are not an attendee of this event`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `event_id` | integer | | The event |
| `response` | string | | `accepted`, `declined` or `tentative` |
| `idempotency_key` | string | | See safe writes above |
| `scope` | string | | `this` or `all`, for repeating events only, since `this_and_following` is refused |
| `occurrence_id` | integer | | The occurrence, with `this` |

## Errors

The error messages never contain an argument value or any data of the calendar, naming only the path of the argument or the kind of id, so they can be shown and logged without leaking anything about the events, and the tool names in them carry the prefix of the server, `android_` by default.

| Case | Message |
|---|---|
| Permission missing | `Calendar permission is not granted` |
| Invalid argument | `<path>: <rule>`, such as `end: must be after start`, `time_zone: unknown time zone`, `start_date: expected YYYY-MM-DD` or `to: must be at most 366 days after from` |
| Unknown or deleted id | `calendar_id not found`, `event_id not found`, `attendee_id not found` or `reminder_id not found` |
| Not an occurrence | `occurrence_id: not an occurrence of this event, use the event_id android_search_calendar_events returns for it` |
| Read-only | `The calendar is read-only`, or `Only calendars on the phone can be renamed, recolored or deleted` |
| Not synced yet | `The event is not synced yet: try again once it is, usually within a minute` |
| Not an attendee | `You are not an attendee of this event` |
| Too large | `Too many or too large changes in one call: split them into several calls or shorten the longest values` |
| Changed during the call | `The event changed during this call: read it again with android_get_calendar_event`, or for the calendar tools `The calendar changed during this call: read it again with android_list_calendars` |
| Refused by the provider | `The calendar provider refused the change`, or `The calendar could not be read` for reads |
| Unknown outcome | `The outcome is unknown: check with android_get_calendar_event or android_search_calendar_events before retrying`, or for the calendar tools `The outcome is unknown: check with android_list_calendars before retrying`, followed by ` with a new idempotency_key` for the tools that take a key |

## Privacy Mode

With Privacy Mode on every value of one result is processed in one batch, and free text fails closed, so when the model is needed and not available the tool returns an error and no data, while with Privacy Mode off nothing is processed.

| Field | Handled as |
|---|---|
| `title`, `description` and `location` | Free text, where only what detection finds, such as names, e-mail addresses and phone numbers, is replaced and the rest stays readable |
| The `name` of an attendee | Names |
| The `email` of an attendee, `organizer`, `account_name` and the `display_name` of a calendar | An email or a phone number when that detector finds all of it, otherwise free text |
| Times, dates, `time_zone`, `recurrence`, ids, `account_type`, statuses, `availability`, `access`, `color`, reminders, flags, `total`, `offset` and `has_more` | Returned unchanged |

Event times, repeat rules and calendar colors are therefore disclosed as they are, and `android_search_calendar_events` finds the same events as with Privacy Mode off, so a search can confirm a value Privacy Mode hides.

## Security

The read tools return the titles, descriptions and places of your events and the names and e-mail addresses of your guests, with the untrusted content warning, so unless every client of the server should see them, turn the tools off in Settings, MCP Tools or do not grant the permissions. On a synced calendar the changes reach the account and the guests as invitations, updates and answers, so deletes need `confirm: true`, which an agent sets only after you approved the deletion, and the switches of each tool can turn the write tools off, while the server log and logcat get only tool names, ids, counts and exception class names, never titles, descriptions, places, names, e-mail addresses, queries or calendar names.
