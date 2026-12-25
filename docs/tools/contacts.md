# Contacts

These ten tools read and change the contacts of the phone and their groups, the labels of the Contacts app, through Android's contacts provider, writing them the way the Contacts app does, and they appear in the tool list only while the app holds both `READ_CONTACTS` and `WRITE_CONTACTS`, which Settings, Permissions, Contacts grants in a single dialog.

## Contacts, parts and accounts

A contact, with its `contact_id`, is made of parts, each with its `raw_contact_id`, where a part is the copy of the contact kept by one account, such as a Google account, the phone itself, an app like a messaging app or the SIM, and an `account_id` names an account with 8 hexadecimal characters that stay the same on this install, since they come from an HMAC-SHA256 of the type and name of the account with a secret of the install, while an id that matches more than one account is refused.

The writable accounts are the local accounts of the phone and, for account types with both an authenticator and a contacts sync adapter, Google, as `com.google`, Exchange, as `com.android.exchange`, `com.google.android.exchange` or `com.google.android.gm.exchange`, Samsung, as `com.osp.app.signin`, when its app has no contacts XML, and any type whose app has a contacts XML with an `EditSchema`, which is the rule the Contacts app follows, so every other account is read-only, and so is a part that belongs to a plug-in of another app. The tools never change a read-only part, except for the two actions on a whole contact that the Contacts app also performs on such parts, deleting the contact and starring it.

## Entries

A part holds entries of the kinds below, which `android_create_contact` takes under the JSON names `name`, `note`, `nicknames`, `phones`, `emails`, `addresses`, `organizations`, `events`, `websites`, `ims` and `relations`, the name and the note as objects and the others as arrays, and which `android_get_contact` returns the same way, plus `groups`.

| Kind | Fields, required first | Default `type` | Returned |
|---|---|---|---|
| name | At least one of `given`, `middle`, `family`, `prefix`, `suffix` | | `display` and the fields |
| nickname | `name` | | `entry_id`, `name` |
| phone | `number`, then `type`, `label` | `mobile` | `entry_id`, `number`, `normalized`, `type`, `label` |
| email | `address`, then `type`, `label` | `home` | `entry_id`, `address`, `type`, `label` |
| address | At least one of `street`, `pobox`, `neighborhood`, `city`, `region`, `postcode`, `country`, then `type`, `label` | `home` | `entry_id`, `formatted` and the fields |
| organization | At least one of `company`, `title`, `department` | | `entry_id` and the fields |
| event | `date`, as `YYYY-MM-DD` or `--MM-DD`, then `type`, `label` | `other` | `entry_id` and the fields |
| website | `url`, then `type`, `label` | `other` | `entry_id` and the fields |
| im | `handle`, `protocol` as free text | | `entry_id`, `handle`, `protocol` |
| relation | `name`, `type`, then `label` | | `entry_id` and the fields |
| note | `text` | | `entry_id`, `text` |
| groups | `group_id` | | `group_id`, `title` |

A `type` is the lowercase name of the Android type constant of its kind, `custom` needs a `label`, and a stored type that has no name comes back as `type_<value>`.

| Kind | Types |
|---|---|
| phone | `home`, `mobile`, `work`, `fax_work`, `fax_home`, `pager`, `other`, `callback`, `car`, `company_main`, `isdn`, `main`, `other_fax`, `radio`, `telex`, `tty_tdd`, `work_mobile`, `work_pager`, `assistant`, `mms`, `custom` |
| email | `home`, `work`, `other`, `mobile`, `custom` |
| address | `home`, `work`, `other`, `custom` |
| event | `anniversary`, `other`, `birthday`, `custom` |
| website | `homepage`, `blog`, `profile`, `home`, `work`, `ftp`, `other`, `custom` |
| relation | `assistant`, `brother`, `child`, `domestic_partner`, `father`, `friend`, `manager`, `mother`, `parent`, `partner`, `referred_by`, `relative`, `sister`, `spouse`, `custom` |

The IM `protocol` is stored as a custom protocol and comes back as that text, as the name of a standard protocol, which is `aim`, `msn`, `yahoo`, `skype`, `qq`, `google_talk`, `icq`, `jabber` or `netmeeting`, as `protocol_<value>`, or as `null`, while a part with several names or notes returns the one with the lowest id, and other kinds of data, such as SIP addresses and rows of other apps, are not returned.

## Safe writes

`android_delete_contact` and `android_delete_contact_group` require `confirm`, and anything other than the JSON boolean `true`, the string `"true"` included, refuses the call, so an agent sets it only when you have explicitly approved that deletion.

`android_create_contact`, `android_update_contact` and `android_create_contact_group` require an `idempotency_key` of 1 to 200 characters, a unique value such as a UUID that the agent makes up for each change and reuses only to retry the same call, so a retry with the same key and arguments returns the first result and changes nothing, even while the first call is still running, while the same key with other arguments is refused with `idempotency_key was already used with different arguments`. Results are kept in memory for 24 hours, at most 4096 of them, and a call that failed before writing can be retried with the same key, while when the outcome of a change is unknown, because the provider failed midway, that error stays with the key, so the agent checks the contact or the groups first and then retries with a new key.

A call whose change has not started when the server stops ends with `The server stopped before the change was made: nothing was written`, and until the server starts again a new key gets the same error while a retry of a key already used still returns its result. Every write is one batch, applied together or not at all, and a change that needs 500 or more provider operations is refused before anything is written.

In every string argument of every contacts tool, at any depth, a placeholder seen in this session, such as `EMAIL#a1b2c` or `[NAME_1]`, becomes its real value, and with Privacy Mode on, `[REDACTED:...]` tokens and placeholders that do not resolve refuse the call, naming the paths of the arguments, while a lookalike inside a word, such as `PAID#a1b2c`, is plain text, and with Privacy Mode off nothing is refused and what does not resolve is taken as given.

## `android_list_contact_accounts`

Lists the contacts accounts, starting with the local account Android reports, then the unnamed local account when it holds contacts, then every account with a contacts sync adapter and then every other account with contacts, each with `account_id`, `account_type`, `account_name`, `local`, true for the account of the phone itself, and `writable`.

## `android_search_contacts`

Finds contacts and returns them sorted by name, a page at a time, with `contact_id`, `display_name`, `starred`, the `phones` with `number`, `normalized` and `type`, and the `emails` with `address` and `type`, followed by `total`, `offset` and `has_more`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `query` | string | | The text to find, where missing, empty or blank lists everyone |
| `limit` | integer | `50` | Contacts per page, from 1 up to the page size limit in Settings, Limits (200 by default) |
| `offset` | integer | `0` | Contacts to skip |

The search index of the provider matches names, nicknames, email addresses, phone numbers, organizations, addresses, notes and IM handles, and a query shaped like a phone number, made only of `+`, digits, spaces, parentheses, dots and dashes with at least 3 digits, also goes through the phone lookup, while the query reaches the provider only through its filter URIs, so `%`, `_` and `'` are plain text. Only the contacts the Contacts app shows are found, and Privacy Mode changes the values returned and never which contacts are found, so a search can confirm a value that Privacy Mode hides, such as an address in a note.

```json
{ "query": "ann", "limit": 2 }
```

```json
{"contacts":[{"contact_id":42,"display_name":"Ann Lee","starred":false,"phones":[{"normalized":"+16505550100","number":"+1 650-555-0100","type":"mobile"}],"emails":[{"address":"ann@example.com","type":"home"}]}],"total":1,"offset":0,"has_more":false}
```

## `android_get_contact`

Returns a contact with `contact_id`, `display_name`, `starred` and its `parts`, each with `raw_contact_id`, `account_id`, `writable`, its entries as described above and its `groups`, and with `include_photo` the result gets `photo` set to `"attached"` and the image after it, the display photo or else the thumbnail, as JPEG or PNG, or `photo` set to `null` when the contact has none, while without `include_photo` the result has no `photo` field at all.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `contact_id` | integer | | The contact |
| `include_photo` | boolean | `false` | Also returns the photo of the contact |

## `android_create_contact`

Creates a contact in one writable account, with at least a name field, a phone number or an email address, and returns its `contact_id`, which is `null` when the contact could not be read back, and the `raw_contact_id` of the new part.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `account_id` | string | | A writable account |
| `idempotency_key` | string | | See safe writes above |
| `name`, `note` | object | | One entry each |
| `nicknames`, `phones`, `emails`, `addresses`, `organizations`, `events`, `websites`, `ims`, `relations` | array of objects | | Entries of each kind |
| `starred` | boolean | | Stars the contact |
| `group_ids` | array of integers | | Groups of the same account to add the contact to |

Android adds the automatic group of the account by itself, a favorites group in `group_ids`, of any account, means `starred: true` and is refused together with `starred: false`, and a Google group that Google does not know yet, which usually lasts up to a minute after it is created, is refused, while Android can merge the new contact with an existing one, so the returned `contact_id` can belong to a contact that already existed.

## `android_update_contact`

Changes a contact with a list of `operations`, applied together or not at all, and returns its `contact_id`, the `raw_contact_id` of the target part and `added_entry_ids`, one per add operation, in order.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `contact_id` | integer | | The contact |
| `idempotency_key` | string | | See safe writes above |
| `operations` | array of objects | | At least one, each with its kind in `op` and its fields beside it |
| `account_id` | string | | The account of the part to write to |

| `op` | Fields | Effect |
|---|---|---|
| `add_phone`, `add_email`, `add_address`, `add_nickname`, `add_organization`, `add_event`, `add_website`, `add_im`, `add_relation` | The fields of the entry | Adds the entry to the target part |
| `remove_entry` | `entry_id`, from `android_get_contact` | Removes that entry from its part, for any kind except the name and groups |
| `set_name` | The name fields | Replaces the name of the target part |
| `set_note` | `text` | Replaces the note of the target part, and an empty text removes it |
| `set_starred` | `starred` | Stars or unstars the whole contact |
| `add_to_group` | `group_id` | Adds the target part to a group of its account, doing nothing for a member |
| `remove_from_group` | `group_id` | Removes every writable part that is a member from the group, doing nothing for a non-member |

```json
{
  "contact_id": 42,
  "idempotency_key": "6f1c2a0e-6f0b-4d55-9a3e-6e2b8c1f0d11",
  "operations": [
    { "op": "add_phone", "number": "+1 650-555-0101", "type": "work" },
    { "op": "remove_entry", "entry_id": 311 },
    { "op": "set_starred", "starred": true }
  ]
}
```

```json
{"contact_id":42,"raw_contact_id":57,"added_entry_ids":[402]}
```

The add operations, `set_name`, `set_note` and `add_to_group` write to the target part, which with `account_id` is the part of the contact in that writable account, or a new part created there and kept together with the contact, as the Contacts app does to edit a contact it cannot write, while without `account_id` it is the only writable part of the contact, so a contact with no writable part, or with several, needs `account_id`, and the error lists the parts.

The favorites group stars the contact, so `add_to_group` of it is `set_starred: true` and `remove_from_group` of it is `set_starred: false`, for the whole contact, and `add_to_group` of a Google group that Google does not know yet is refused, since the sync of Google would otherwise fail on the contact and remove it from the phone. An operation repeated in one call is refused with `operations[i]: repeats an earlier operation`, which covers a second `set_name`, `set_note` or starring, an entry removed twice, a group used twice and removing the note that `set_note` replaces, and a read-only entry, name, note or group membership is refused too.

## `android_delete_contact`

Deletes a whole contact, every part included, as the Contacts app does, given its `contact_id` and `confirm` set to `true`, and returns `deleted_contact_id`.

## Groups

| Tool | Parameters | What it does | Result |
|---|---|---|---|
| `android_list_contact_groups` | `account_id`, optional | Lists the groups that are not deleted, with `group_id`, `account_id`, `title`, `system` for groups you cannot rename or delete, and `member_count` | `groups` |
| `android_create_contact_group` | `account_id`, `title`, `idempotency_key` | Creates a group in a writable account with a title that is not blank | `group_id` |
| `android_rename_contact_group` | `group_id`, `title` | Renames a group, with a title that is not blank | `group_id` |
| `android_delete_contact_group` | `group_id`, `confirm` | Deletes a group, so the label goes while its contacts stay | `deleted_group_id` |

`member_count` counts membership rows, which include parts deleted but not synced yet, and not contacts, contacts can join a new group of a Google account once Google has it, usually within a minute, and system groups and the groups of read-only accounts cannot be renamed or deleted.

## Errors

The error messages never contain an argument value or contact data, since they name only the path of the argument or the kind of id, so they can be shown and logged safely.

| Case | Message |
|---|---|
| Permission missing | `Contacts permission is not granted` |
| Invalid argument | `<path>: <rule>`, such as `operations[2].date: expected YYYY-MM-DD or --MM-DD` |
| Unknown or deleted id | `contact_id not found`, and the same for `raw_contact_id`, `entry_id`, `group_id` and `account_id` |
| Read-only | `The account is read-only`, `entry_id belongs to a read-only entry`, `The name of this part is read-only`, `The note of this part is read-only`, `The group is a system group` or `The membership of this group is read-only` |
| Too large | `Too many or too large changes in one call: ...` for updates, `Too many or too large entries in one contact: ...` for creation and `The title is too long: shorten it` for groups |
| Changed during the call | `The contact changed during this call: read it again with android_get_contact`, or with `android_list_contact_groups` for groups |
| Refused by the provider | `The contacts provider refused the change`, or `The contacts provider could not be read` for reads |
| Group not synced yet | `The group is not synced with Google yet: try again once it is, usually within a minute` |
| Unknown outcome | `The outcome is unknown: check with android_get_contact or android_search_contacts before retrying`, where the keyed tools add `with a new idempotency_key` |

## Privacy Mode

With Privacy Mode on every returned value is handled by its category, so structured values need no model, while free text fails closed, which means that when the model is needed and not available the tool returns an error and no data.

| Field | Handled as |
|---|---|
| `display_name` | By its source, so an email address as an email, a phone number as a phone number, an organization as free text and anything else as a name |
| The name `display` and its fields, nicknames and relation names | Names |
| Phone `number` and `normalized` | Phone numbers |
| Email `address` | Emails |
| Address `formatted` and its fields | Addresses |
| `account_name` and the IM `handle` | An email or a phone number when that detector finds all of it, otherwise free text |
| Notes, custom labels, company, job title, department, website URL, IM protocol and group title | Free text, with detection and the model where needed |
| `account_type`, event dates, types, ids, `local`, `writable`, `starred`, `system`, `member_count`, `total`, `offset`, `has_more` and the photo | Returned unchanged |

Event dates such as birthdays and contact photos are therefore disclosed as they are, and `android_search_contacts` finds the same contacts as with Privacy Mode off, so a search can confirm a value Privacy Mode hides.

## Security

The read tools return the names, phone numbers, email addresses, addresses, notes and photos of everyone in the contacts of the phone, with the untrusted content warning, so unless every client of the server should see them, turn the tools off in Settings, MCP Tools or do not grant the permission. Deletions need `confirm: true`, which an agent sets only after you approved the deletion, the switches of each tool can turn the write tools off, and the server log and logcat get only tool names, ids, counts and exception class names, never contact data or queries.
