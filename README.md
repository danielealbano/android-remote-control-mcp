<p align="center">
  <img src="docs/assets/arc-mcp-logo.png" alt="Android Remote Control MCP, ARC MCP in short" width="640">
</p>

# Android Remote Control MCP

[![CI](https://github.com/danielealbano/android-remote-control-mcp/actions/workflows/ci.yml/badge.svg)](https://github.com/danielealbano/android-remote-control-mcp/actions/workflows/ci.yml)
[![License: GPL v3 or later](https://img.shields.io/badge/License-GPLv3%2B-blue.svg)](LICENSE.md)
[![Tunnel status](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fstatus.arc-tunnel.io%2Findex.json&query=%24.data.attributes.aggregate_state&label=tunnel&color=blue)](https://status.arc-tunnel.io/)
[![Docs](https://img.shields.io/badge/docs-arc.danielealbano.me-blue)](https://arc.danielealbano.me)

Android Remote Control MCP, ARC MCP in short, is an Android app that runs an MCP server on the phone itself, so Claude, ChatGPT, Gemini or any other MCP client can read the screen and use any app on the phone through the accessibility service, with no computer next to the phone, no cable and no root. A free end-to-end encrypted tunnel gives the phone a public HTTPS address with no account, so you can add it to Claude.ai or ChatGPT by approving a code, and the optional Privacy Mode detects personal data on the phone and hides it before anything reaches the AI provider.

If Android Remote Control MCP is useful to you, a ⭐ on the repo helps others find it, since stars are how most people come across projects like this one on GitHub.

<table>
  <tr>
    <td align="center" width="33%" valign="top">
      <a href="docs/assets/demo-reddit-post.gif" title="Click for full resolution"><img src="docs/assets/demo-reddit-post-small.gif" alt="Posting on Reddit through the MCP server" width="240"></a>
      <br><em>Posting on Reddit, sped up from about 6 minutes</em>
    </td>
    <td align="center" width="33%" valign="top">
      <a href="docs/assets/demo-install-booking.gif" title="Click for full resolution"><img src="docs/assets/demo-install-booking-small.gif" alt="Installing the booking.com app through the MCP server" width="240"></a>
      <br><em>Installing the booking.com app</em>
    </td>
    <td align="center" width="33%" valign="top">
      <a href="docs/assets/demo-flight-search.gif" title="Click for full resolution"><img src="docs/assets/demo-flight-search-small.gif" alt="Skyscanner flight search from Zurich to Istanbul through the MCP server" width="240"></a>
      <br><em>A flight search on Skyscanner, sped up from about 4 minutes</em>
    </td>
  </tr>
</table>

## Quick start

1. [Install the app](https://arc.danielealbano.me/getting-started/install/) by downloading it on the phone from the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page and opening the file, which takes a couple of minutes and needs no computer.
2. [Set up the phone](https://arc.danielealbano.me/getting-started/setup/) by turning on the accessibility service of the app and the free tunnel, granting the optional permissions you need and tapping Start on the Server tab.
3. Connect an agent, either [an online one](https://arc.danielealbano.me/getting-started/connect-online-agents/) such as Claude.ai, ChatGPT, Gemini or Kimi, by adding the phone and approving the login on it, or [one on your computer](https://arc.danielealbano.me/getting-started/connect-desktop-and-coding-agents/) such as Claude Code, with the address and the token.

The [documentation](https://arc.danielealbano.me) covers the guides, the configuration, the security model and the reference of all 93 tools, and its sources are in [docs/](docs/README.md), where GitHub shows the same pages.

## What it can do

The table groups the tools by what they let a model do on the phone, with what each group needs from you, and every tool can also be turned off in Settings, MCP Tools, while the [tool reference](https://arc.danielealbano.me/tools/overview/) describes each one with its parameters and results.

| Area | What a model can do | What it needs |
|---|---|---|
| [See the screen](https://arc.danielealbano.me/tools/screen-introspection/) | Read what is on screen as compact text, with an optional screenshot, and look at close-ups of single elements | The accessibility service |
| [Touch](https://arc.danielealbano.me/tools/touch-actions/) and [gestures](https://arc.danielealbano.me/tools/gestures/) | Tap, long press, double tap, swipe and scroll anywhere on the screen, pinch to zoom and draw gestures with several fingers | The accessibility service |
| [Screen elements](https://arc.danielealbano.me/tools/node-actions/) | Find the buttons, fields and lists of any app and click, long press or scroll them, which keeps working when the layout moves | The accessibility service |
| [Typing](https://arc.danielealbano.me/tools/text-input/) | Type, insert, replace and clear text in any field the way a keyboard does, and press keys | The accessibility service |
| [System](https://arc.danielealbano.me/tools/system-actions/) and [utilities](https://arc.danielealbano.me/tools/utilities/) | Press Back, Home and Recents, open the notifications and the quick settings, read and set the clipboard and wait for the screen to settle | The accessibility service |
| [Apps](https://arc.danielealbano.me/tools/apps/) and [intents](https://arc.danielealbano.me/tools/intents/) | Open, list and stop apps, and go straight to a settings page, a deep link or an action of an app | Nothing |
| [Files](https://arc.danielealbano.me/tools/files/) and [sharing](https://arc.danielealbano.me/tools/sharing/) | Read, write, edit, download and delete files, receive what you share to the app and turn a file into a temporary download link | Nothing for the media folders, and a folder you pick for any other |
| [Camera](https://arc.danielealbano.me/tools/camera/) | Take photos, returned to the model or saved, and record videos | The Camera permission, and the Microphone one for videos with sound |
| [Notifications](https://arc.danielealbano.me/tools/notifications/) | Read the notifications, open, dismiss and snooze them, press their buttons and reply to messages | Notification access |
| [Contacts](https://arc.danielealbano.me/tools/contacts/) | Search, create, change and delete contacts and their groups | The Contacts permission |
| [Calls](https://arc.danielealbano.me/tools/calls/) | Place, answer, reject and end SIM calls, and search the call log | The Calls permissions |
| [Calendar](https://arc.danielealbano.me/tools/calendar/) | Search, create, change and delete events, repeating ones included, answer invitations and create calendars on the phone | The Calendar permission |
| [Location](https://arc.danielealbano.me/tools/location/) | Tell where the phone is, with the street address when Android can look it up | The Location permission |
| [Shell](https://arc.danielealbano.me/tools/shell/) | Run shell commands, in the foreground or in the background, and elevated ones through Shizuku or `su` when you allow them | Nothing, and Shizuku or root for elevated commands |

## How it compares

| Feature | This project | [mobile-mcp] | [Android-MCP] | [android-mcp-server] | [adb-mcp] | [droidrun-mcp] |
|---------|:-:|:-:|:-:|:-:|:-:|:-:|
| MCP tools | 93 | 21 | 11 | 5 | 10 | 11 |
| Runs on the phone (no ADB) | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| Action latency | 10-100 ms | 1-4 s | 1-4 s | 1-4 s | 1-4 s | 1-4 s |
| Works over the internet | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| Token-efficient screen state | :white_check_mark: | :x: | :white_check_mark: | :x: | :x: | :white_check_mark: |
| Annotated screenshots | :white_check_mark: | :x: | :white_check_mark: | :x: | :x: | :x: |
| Configurable screenshot resolution/quality | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| Per-tool enable/disable | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| Multi-device support | :white_check_mark: | :white_check_mark: | :x: | :x: | :x: | :x: |
| Camera, clipboard, files, downloads | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| iOS support | :x: | :white_check_mark: | :x: | :x: | :x: | :x: |

[mobile-mcp]: https://github.com/mobile-next/mobile-mcp
[Android-MCP]: https://github.com/CursorTouch/Android-MCP
[android-mcp-server]: https://github.com/minhalvp/android-mcp-server
[adb-mcp]: https://github.com/srmorete/adb-mcp
[droidrun-mcp]: https://github.com/chukfinley/droidrun-mcp-server

Most alternatives drive the phone through ADB from a computer, which needs a USB cable or the local network and a computer next to the phone, while this project runs on the phone itself, so the MCP endpoint can go through a tunnel and the phone can be used from anywhere. ADB-based tools also tend to return raw `uiautomator` XML, which can be 10 to 50 times more verbose than the compact screen state used here, and together with numbered screenshot annotations, configurable image quality and the option to turn off the tools you do not need, since every tool definition costs tokens on every turn, that keeps the cost of each step of an agent loop low.

## Disclaimer

This software is provided as is, without warranty of any kind, for research and educational purposes only, and its authors do not condone using it for illegal, unauthorized or unethical activities, so you alone are responsible for making sure your use complies with the applicable laws and regulations, and by using it you agree to use it responsibly and at your own risk.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) covers the build requirements, the tests, the architecture and the conventions of the project, and every contribution, from a bug report to a pull request, is welcome.

## License

This project is licensed under the GNU General Public License, version 3 or, at your option, any later version, with an additional permission under section 7 of GPLv3 for combining it with the Google Play services client libraries, as [LICENSE.md](LICENSE.md) sets out in full, while [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) lists the third-party components bundled with the app and their licenses.
