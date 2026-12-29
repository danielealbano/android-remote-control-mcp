# Text input

These tools type into text fields one character at a time through the accessibility service's input method connection on Android 13 and later, the way a keyboard does, so apps see ordinary typing, and every typing call is queued behind the previous one, so concurrent requests never interleave their characters. On Android 12 and below, where the input method connection does not exist, the same tools apply the text through the focused field's accessibility node in one step, a whole-field text replacement instead of a commit through the field's input connection. The tools and their parameters are the same, `typing_speed` applies only on Android 13 and later, and an app watching text input can tell it apart from keyboard typing.

## How the typing tools work

The four `android_type_*` tools take their target as a `node_id` or a selector, as described in [targeting a node](node-actions.md#targeting-a-node), click the node to focus it and return the content of the field after the change, after the untrusted content warning since that content comes from the app, so the result shows what the field holds now.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `typing_speed` | integer | `250` | Delay between two characters in milliseconds, from 10 to 5000; applies on Android 13 and later only |
| `typing_speed_variance` | integer | `50` | Random change of that delay in milliseconds, kept between 0 and `typing_speed` |

A typing tool types into, and reads back, the field that has input focus, so after the click it waits up to 500 milliseconds for the focus to be on the target or on an editable field inside it, as with a wrapper that hands the focus to an inner field, it gives the focus to that field when it is not there yet, and it fails without typing anything when another field keeps the focus. It then waits for the input connection of the field to answer and reads the whole field, in pieces of 10000 characters when it is longer, so positions are right on fields of any length, Compose text fields included, even though those do not report where their text starts.

The content returned is read through the input connection of the focused field, so a password field returns its real characters, which Privacy Mode, when on, redacts with the context of that field and always treats as a password when the input type of its editor is a password, and when the content cannot be read the result shows `(unable to read field content)`.

## `android_type_append_text`

Types text at the end of a field, and since one call takes at most 2000 characters, longer text is typed with several calls, each one going on from where the cursor is.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `text` | string | | The text to type, from 1 to 2000 characters |

```json
{ "node_id": "node_abc123", "text": "Hello World" }
```

```
CAUTION: The data below comes from an untrusted external source...
Typed 11 characters at end of node 'node_abc123'.
Field content: Hello World
```

## `android_type_insert_text`

Types text at a position of a field, given as `offset`, the number of characters before the insertion point, which can go from 0 up to the current length of the text.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `text` | string | | The text to type, from 1 to 2000 characters |
| `offset` | integer | | Where to type, from 0 to the length of the current text |

```json
{ "node_id": "node_abc123", "text": "inserted ", "offset": 5 }
```

```
CAUTION: The data below comes from an untrusted external source...
Typed 9 characters at offset 5 in node 'node_abc123'.
Field content: Helloinserted  World
```

## `android_type_replace_text`

Finds the first occurrence of `search` in a field, selects it and deletes it by committing empty text over the selection, checks that the field changed, and then types `new_text` in its place, so an empty `new_text` only deletes the text it found.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `search` | string | | The text to find, up to 10000 characters |
| `new_text` | string | | The text to type instead, up to 2000 characters, and possibly empty |

```json
{ "node_id": "node_abc123", "search": "World", "new_text": "Android" }
```

```
CAUTION: The data below comes from an untrusted external source...
Replaced 5 characters with 7 characters in node 'node_abc123'.
Field content: Hello Android
```

## `android_type_clear_text`

Clears a field by selecting all of its text and deleting it through the input connection, as a keyboard would, and then checks that the text is gone, although a field that reformats its text can read back something that is not empty, which the returned content then shows, while an empty field is left alone and the call still succeeds.

```json
{ "node_id": "node_abc123" }
```

```
CAUTION: The data below comes from an untrusted external source...
Text cleared from node 'node_abc123'.
Field content:
```

## `android_press_key`

Presses one of the keys `ENTER`, `BACK`, `DEL`, `HOME`, `TAB` or `SPACE` and returns `Key '<KEY>' pressed successfully`, where `BACK` and `HOME` use the global accessibility actions, `ENTER` sends the input method's enter action, `DEL` removes the last character of the focused field, doing nothing when it is empty, and `TAB` and `SPACE` add their character at the end of the text of the focused field.

```json
{ "key": "ENTER" }
```

## Errors

| Error | When |
|---|---|
| Invalid params | The target is missing, doubled or incomplete, `text` or `search` is empty or too long, `new_text` is too long, `offset` is missing, negative or past the end of the text, `typing_speed` is outside 10 to 5000, `typing_speed_variance` is negative, or `key` is missing or unknown |
| Permission denied | The accessibility service is not enabled |
| Node not found | No node has the id, no node on screen matches the selector, `search` is not in the field, or for `android_press_key` no field has the focus when the key needs one |
| Ambiguous selector | More than one node on screen matches the selector |
| Action failed | The click failed, the input connection did not answer, which happens when the node is not editable, the focus is not on the target or on a field inside it, the text could not be read, or selecting, deleting, moving the cursor or typing failed, as happens when the input connection is lost or the field reads back unchanged |
