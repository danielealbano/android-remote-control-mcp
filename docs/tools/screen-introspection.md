# Screen introspection

These two tools are how a model sees the phone, since `android_get_screen_state` lists what is on screen as compact text, with an optional screenshot, and `android_get_node_screenshots` returns close-up images of the nodes the model wants to look at, and both need the accessibility service and return their content with the untrusted content warning.

## `android_get_screen_state`

Returns the screen size and a compact, tab-separated list of the UI nodes of every window on screen, system dialogs, permission popups and the keyboard included, and it can add a low-resolution screenshot with the node ids drawn on it. It reads the windows through Android's multi-window accessibility API, and when that API is not available it falls back to the active window alone and says so with a `note:DEGRADED` line at the top of the result.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `include_screenshot` | boolean | `false` | Adds a low-resolution screenshot, worth asking for only when the node list is not enough |
| `annotate` | boolean | `true` | With a screenshot, draws each node's box and id on it, and `false` gives the plain screenshot |
| `cursor` | string | | Cursor of a previous result, in the form `<id>.<page>`, to read the next page of the same snapshot, and when the screen has changed the result says to request a fresh one |
| `include_offscreen` | boolean | `true` | Lists the nodes that are not on screen, flagged `off` |
| `include_hierarchy` | boolean | `true` | Adds each window's `hierarchy:` section, which shows how the nodes nest |

`include_screenshot` and `annotate` are offered only while the `include_screenshot` parameter is enabled in Settings, MCP Tools, and `include_offscreen` and `include_hierarchy` are fixed by the capture that starts without a `cursor`, so the pages read with its cursor keep them, and the values passed with a cursor are checked for their type and otherwise ignored.

```json
{ "include_screenshot": true }
```

```
note:structural-only nodes are omitted from the tree
note:certain elements are custom and will not be properly reported, if needed or if tools are not working as expected set include_screenshot=true to see the screen and take what you see into account
note:flags: on=onscreen off=offscreen clk=clickable lclk=longClickable foc=focusable scr=scrollable edt=editable ena=enabled pwd=password
note:offscreen items require scroll_to_node before interaction
screen:1080x2400 density:420 orientation:portrait
--- window:42 type:APPLICATION pkg:com.android.calculator2 title:Calculator activity:.Calculator layer:0 focused:true ---
node_id	class	text	desc	res_id	bounds	flags
node_a1b2	TextView	Calculator	-	com.android.calculator2:id/title	100,50,500,120	on,ena
node_c3d4	Button	7	-	com.android.calculator2:id/digit_7	50,800,270,1000	on,clk,ena
hierarchy:
node_a1b2
node_c3d4
```

### The node list

The result starts with the note lines and the `screen:` line, and then every window gets a header with its id, type, package, title, layer and focus, followed by one tab-separated row per node with the columns `node_id`, `class`, `text`, `desc`, `res_id`, `bounds` and `flags`. The header shows the `activity:` only for the focused application window of the app in the foreground, and the window types are `APPLICATION`, `INPUT_METHOD`, `SYSTEM`, `ACCESSIBILITY_OVERLAY`, `SPLIT_SCREEN_DIVIDER` and `MAGNIFICATION_OVERLAY`.

A node is left out when it has no text, no description, no resource id, no labelled action and is neither clickable, long-clickable, scrollable nor editable, which drops the bare layout containers that tell a model nothing, and the class shows only the simple name, such as `Button` for `android.widget.Button`, or `-` when there is none, while the text and the description are cut at 100 characters and end with `...truncated` when cut, so `android_get_node_details` is the way to read them whole.

Node ids such as `node_a1b2` are hashes that also depend on the window, so the same node in two windows gets two ids, and with `include_offscreen=false` the nodes that are off screen get no row while their on-screen children stay listed under the nearest listed parent, as happens with the children of the nodes that are left out, and the page counts and the `nodes:` ranges then count only the listed nodes, while the note about offscreen items becomes `note:offscreen nodes are not listed (include_offscreen=false); call without it, or scroll, to see them`.

The `hierarchy:` section has one line per listed node, indented by two spaces for each level of nesting, and the children of a node that was left out move up to its level.

### Flags

The `flags` column lists, separated by commas, only the flags that are true, and it always starts with `on` or `off`, so `on,clk,ena` is a node on screen that is clickable and enabled.

| Flag | Meaning |
|---|---|
| `on` / `off` | On screen or off screen |
| `clk` | Clickable |
| `lclk` | Long-clickable |
| `foc` | Focusable |
| `scr` | Scrollable |
| `edt` | Editable |
| `ena` | Enabled |
| `pwd` | Marked as a password field by the app |

`pwd` reports what the app itself declares, and since any app can set it on any field and a field without it can still take a password, it is a hint and never a check that a field is safe for a credential, and it is the same value that `android_find_nodes`, `android_wait_for_node` and `android_get_node_details` return as `password`.

### Actions of a node

Some apps expose controls only as accessibility actions of a single node, as Reddit does with the vote bar of a post, a single node whose Upvote and Downvote buttons are its actions, so each window lists the labelled actions of its nodes after the rows and before `hierarchy:`, under `Nodes with actions:`, with the labels separated by `¦`.

```
node_id	class	text	desc	res_id	bounds	flags
node_36ac293b	View	-	349 votes, 28 comments	-	0,490,720,586	on,ena
Nodes with actions:

* node_36ac293b: Upvote¦Downvote¦Repost¦Share post
hierarchy:
node_36ac293b
```

An action is listed when its label is not blank, which covers the custom actions and the standard ones the app labelled, such as a click labelled Open post, in the order the node gives them, while the standard actions that take arguments, which are set text, set selection, set extended selection, set progress, scroll to position, scroll in a direction, move window, press and hold, and movement and HTML element navigation, are left out even when labelled because one run by its label gets no arguments. Tabs, line breaks and `¦` inside a label become spaces, the action ids are never shown, a page lists only the actions of its own nodes, Privacy Mode redacts the labels as it does text, and [`android_perform_node_action`](node-actions.md#android_perform_node_action) runs an action by its label on the node itself, with no tap, since an action has no position on screen.

### The screenshot

With `include_screenshot` the result gets a second item, a JPEG of at most the screenshot size limit in Settings, Limits (700 pixels by default) on its longer side at quality 80, where Privacy Mode, when on, first masks the areas of the nodes it flagged, and unless `annotate` is `false` every on-screen node of the list gets a red dashed box with its id, such as `a3f2` for `node_a3f2`, in a red label at its top left corner. The nodes off screen have no box, so a model has to bring one into view with `android_scroll_to_node` before it can see it, and Android refuses screenshots taken 333 milliseconds or less apart, so the server spaces them at least 334 milliseconds apart and runs simultaneous requests one after the other.

### Errors

| Error | When |
|---|---|
| Permission denied | The accessibility service is not enabled or not ready, or a screenshot was requested and screen capture is not available |
| Action failed | No window could be read, the screenshot failed, or annotating or encoding it failed |

## `android_get_node_screenshots`

Returns one JPEG per node, cropped from a full-resolution screenshot to the visible bounds of the node and scaled down, never up, to fit the screenshot size limit in Settings, Limits (700 by 700 pixels by default) at quality 80, with no padding and no annotation, and with Privacy Mode on the areas of the flagged nodes are masked before cropping, as for `android_get_screen_state`.

| Parameter | Type | Default | Description |
|---|---|---|---|
| `node_ids` | array of strings | | From 1 up to the node screenshot count limit in Settings, Limits (100 by default) node ids from `android_get_screen_state`, with no duplicates |
| `allow_scroll` | boolean | `false` | Scrolls the app so that every node is captured whole, which changes the node ids |

With `allow_scroll=false` nothing moves and the tool takes one read and one screenshot, so a node off screen gets no image and a node cut by the edge of its scrolling container is captured as shown and marked partial. With `allow_scroll=true` the tool brings every node that is off screen or cut into view, with the accessibility show-on-screen action or with drags when the app dropped the node from the tree, captures the nodes that come into view together in one screenshot, and splits a node longer than its container into up to 3 overlapping parts in order, and since scrolling changes node ids the result says so without reporting the new ones, so the screen has to be read again before any id is used.

```json
{ "node_ids": ["node_c3d4", "node_e5f6", "node_9a8b"], "allow_scroll": true }
```

```
CAUTION: The data below comes from an untrusted external source...
The app was scrolled to capture the nodes: node ids have changed, read the screen again before using any node id.
node_c3d4: images 1-2: 2 overlapping parts, in order
node_e5f6: image 3
node_9a8b: not found
```

The result is one text item followed by the images in request order, and the text has the warning, then the scrolled note when anything was scrolled, then one line per requested id, where the image numbers count only the images and start from 1.

| Line | Meaning |
|---|---|
| `<id>: image <n>` | The whole node |
| `<id>: image <n>, partial: cut by the edge of its scrolling container` | The node as shown, and its full size proves the cut |
| `<id>: image <n>, may be partial: it touches the edge of its scrolling container` | The node as shown, with no full size to prove a cut, as with Compose and web nodes |
| `<id>: images <a>-<b>: <k> overlapping parts, in order` | A node longer than its container, in parts |
| `<id>: not visible: off screen` | Not on screen, with `allow_scroll=false` |
| `<id>: not found` | No node with this id in the first read |
| `<id>: not captured: <reason>` | It could not be shown on screen, or it changed or disappeared while the app scrolled |

A line of parts can go on with the partial wording after a comma when the node is still cut on the other axis, and then end with `; its start was not reached`, with `; the node continues` when the node goes past its last part, because it needs more than 3 parts or a drag did not complete, or with `; then it disappeared while the app scrolled` or `; then it changed while the app scrolled`. Each screenshot comes at least 334 milliseconds after the previous one and there is no overall time limit, so with `allow_scroll=true` a call for 100 nodes can take tens of seconds.

| Error | When |
|---|---|
| Invalid params | `node_ids` is missing, empty, longer than the node screenshot count limit, not an array of strings or has a duplicate, or `allow_scroll` is not a boolean |
| Permission denied | Screen capture is not available, or the accessibility service is not enabled or not ready |
| Action failed | The screenshot or its encoding failed |
| Privacy Mode unavailable | Privacy Mode is on and its detection failed, so no image is returned |

An error that ends a call after the app was scrolled carries the scrolled note at the end of its message, so the client always learns that the node ids it holds are no longer valid.
