# Node actions

These tools find the nodes of the screen and act on them through accessibility, which is more reliable than touching coordinates since a node keeps working when the layout moves, and they need the accessibility service, while `android_find_nodes`, the errors that list candidates and the error of `android_perform_node_action` that lists the actions of a node return content with the untrusted content warning.

## Targeting a node

The tools of this page that act on a node, and the [text input](text-input.md) tools, take their target in exactly one of two forms, either a `node_id` from `android_get_screen_state` or `android_find_nodes`, or a selector made of `by`, which is `text`, `content_desc`, `resource_id` or `class_name`, and `value`, with the optional `exact_match`, which is `false` by default and then matches any node whose field contains the value, ignoring case.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `node_id` | string | | A node id, instead of a selector |
| `by` | string | | `text`, `content_desc`, `resource_id` or `class_name`, together with `value` |
| `value` | string | | The value the selector looks for |
| `exact_match` | boolean | `false` | Matches the whole value, case included, instead of any field containing it |

A selector is matched in the tool's own fresh read of the screen, among the nodes on screen, except for `android_scroll_to_node`, which also matches the nodes off screen, and with Privacy Mode on the placeholders in `value` are matched against the real text. Node ids are built from the bounds of the node, so the id of a node changes as soon as it moves, after a scroll for example, while a selector stays valid.

A selector never guesses, so no match is a node not found error, and more than one match is an error that starts with the untrusted content warning, says `Ambiguous selector: N on-screen nodes match by=<by>...`, or `N nodes match` for `android_scroll_to_node`, and lists the first 5 candidates in the `{"nodes":[...]}` form of `android_find_nodes`, with Privacy Mode applied and text longer than 100 characters shortened, so the call can be repeated with the `node_id` of one of them or a more specific selector.

## `android_find_nodes`

Finds the nodes that match a selector and returns them as a JSON object with a `nodes` array, which is empty when nothing matches.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `by` | string | | `text`, `content_desc`, `resource_id` or `class_name` |
| `value` | string | | The value to look for, which cannot be empty |
| `exact_match` | boolean | `false` | Matches the whole value, case included, instead of any field containing it |
| `visible_only` | boolean | `false` | Returns only the matches that are on screen |

```json
{ "by": "text", "value": "Submit" }
```

```json
{
  "nodes": [
    {
      "node_id": "node_abc123",
      "text": "Submit",
      "contentDescription": null,
      "resourceId": "com.example:id/submit_btn",
      "className": "android.widget.Button",
      "bounds": { "left": 50, "top": 800, "right": 250, "bottom": 1000 },
      "clickable": true,
      "longClickable": false,
      "scrollable": false,
      "editable": false,
      "enabled": true,
      "visible": true,
      "password": false,
      "actions": []
    }
  ]
}
```

`password` is the app's own marking of a password field, the same as the `pwd` flag of [`android_get_screen_state`](screen-introspection.md#flags), and `actions` holds the labels of the node's [accessibility actions](screen-introspection.md#actions-of-a-node) in order, which `android_perform_node_action` runs. The call fails with invalid params when `by` is unknown, `value` is empty, a required parameter is missing or `visible_only` is not a boolean, and with permission denied when the accessibility service is not enabled.

## `android_click_node` and `android_long_click_node`

Click or long-click a node with the accessibility click actions, given by `node_id` or by a selector, and return `Click performed on node '<node_id>'` or `Long-click performed on node '<node_id>'`, while they fail with an action failed error when the node is not clickable, or not long-clickable, or the app refuses the action.

```json
{ "node_id": "node_abc123" }
```

## `android_perform_node_action`

Runs one of the labelled accessibility actions of a node, given by `node_id` or by a selector, with `action` set to the label exactly as listed under `Nodes with actions:` of `android_get_screen_state`, in the `actions` of `android_find_nodes` or in the `actions` column of `android_get_node_details`, which is how some apps expose their controls, as Reddit does with the vote bar of a post, a single node whose Upvote and Downvote buttons are its actions.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `action` | string | | The label of the action, exactly as listed and case-sensitive |

The tool reads the screen again, finds the node and matches `action` against its labels exactly, case included, where the first label wins when two are the same, and then runs the action on the node itself through accessibility, with no tap, so the action needs no position on screen, and it returns `Action '<action>' performed on node '<node_id>'` once the app has accepted the action.

```json
{ "node_id": "node_36ac293b", "action": "Upvote" }
```

With Privacy Mode on the labels are listed redacted and `action` is matched against them as given, so a placeholder in it is not turned back into the real text, while the action that runs is the one behind the matching label. On a screen with web content `android_get_screen_state` redacts the labels in the merged page tree, where the context of a node can differ slightly from the one that `android_find_nodes` and `android_get_node_details` use, since the description of a web node is folded into its text and the nearest label of an editable node can change, so a label matches in either form.

When the node has no action with that label the error starts with the untrusted content warning and reads `Node '<node_id>' has no action with that label (case-sensitive). Its actions: <label>¦<label>`, or `Node '<node_id>' has no labelled actions`, and when the node changed since the read, as when Upvote has become Undo Upvote, it reads `Node '<node_id>' no longer offers the requested action; read the screen again`, while an app that refuses the action gives `Action failed on node '<node_id>'`, and neither of these two messages repeats the label.

## `android_tap_node`

Taps a node with a touch gesture at a random point inside its bounds, given by `node_id` or by a selector, which reaches the controls that ignore the accessibility click action used by `android_click_node`, and it keeps the point away from the edges of the node by `inset_percentage` of its size on each side.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `inset_percentage` | number | `5.0` | From 0.0 to 45.0, the share of the node kept free on each edge |

```json
{ "node_id": "node_abc123" }
```

```
Tap executed at (148, 902) within node 'node_abc123'
```

## `android_scroll_to_node`

Scrolls the nearest scrollable container of a node in `direction` until the node is visible, with up to the scroll-to-node attempt limit in Settings, Limits (5 by default), stopping early when the container cannot scroll any further that way, and it never guesses the direction, where `down` and `right` scroll forward and `up` and `left` scroll backward. The target is given by `node_id` or by a selector, and here the selector also matches the nodes off screen, which is the usual case for this tool.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `direction` | string | | `up`, `down`, `left` or `right` |

```json
{ "by": "text", "value": "Privacy", "exact_match": true, "direction": "down" }
```

```
Scrolled to node 'node_7f3e' (2 scroll(s))
```

Since the ids of the target and of its container change as soon as they move, after every scroll the tool finds the container again by its place in its window and finds the target again, inside that container by resource id, class, text and description when it was given by id, or by matching the selector across all the windows, and it fails instead of guessing when more than one node fits, while the result names the current id of the node, or reads `Node '<node_id>' is already visible` when no scroll was needed.

A target given by id is never confused with a node that looks like it, so its attributes must tell it apart from the other nodes of its container at the first read, or the tool fails before scrolling, and when it drops out of its container, as happens with a list that unloads the rows scrolled past when scrolling the wrong way, the tool stops instead of taking another node. In that case, and when several nodes of the container look the same, scrolling with `android_scroll_node`, reading the screen again and acting on the id you pick is the way forward.

| Error | When |
|---|---|
| Node not found | No node has the id, no node of the current screen matches the selector, as with a list that has not loaded the item yet, which `android_scroll_node` can load, or the container left the tree between the read and the scroll |
| Ambiguous selector | More than one node matches the selector, before or after a scroll |
| Action failed | There is no scrollable container, the container did not scroll further, it is no longer at its place or cannot be scrolled, the node is not visible after its scroll attempts, or a node given by id has look-alikes in its container or dropped out of it |

## `android_scroll_node`

Scrolls a scrollable node, such as a list, a carousel or a scroll view, once in `direction` with the node's own accessibility scroll action, where `up` and `left` scroll backward and `down` and `right` forward, so unlike `android_scroll`, which swipes from the center of the screen, it scrolls exactly the container you name, and the target must itself be scrollable since nothing else is searched or retried.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `direction` | string | | `up`, `down`, `left` or `right` |

```json
{ "by": "resource_id", "value": "com.example:id/list", "direction": "down" }
```

It returns `Scrolled node '<node_id>' <direction>` as soon as the scroll has started, while the content may still be moving, so `android_wait_for_idle` before reading the screen again avoids reading it halfway through, and it fails with an action failed error when the node is not scrollable or the scroll does not happen.

## Errors

Besides the errors described above, every tool of this page that takes a target fails with invalid params when it gets neither a `node_id` nor a selector, or both, an incomplete or invalid selector, an empty `node_id`, a missing or unknown `direction`, or an `action` that is missing, empty or not a string, while an `action` no label matches gets the result described for `android_perform_node_action`, with permission denied when the accessibility service is not enabled, and with node not found when no node has the id or no node on screen matches the selector.
