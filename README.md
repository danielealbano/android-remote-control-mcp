<p align="center">
  <img src="docs/assets/arc-mcp-logo.png" alt="Android Remote Control MCP, ARC MCP in short" width="640">
</p>

<p align="center"><b>English</b> | <a href="README.zh-CN.md">简体中文</a></p>

# Android Remote Control MCP

[![CI](https://github.com/danielealbano/android-remote-control-mcp/actions/workflows/ci.yml/badge.svg)](https://github.com/danielealbano/android-remote-control-mcp/actions/workflows/ci.yml)
[![License: GPL v3 or later](https://img.shields.io/badge/License-GPLv3%2B-blue.svg)](LICENSE.md)
[![Tunnel status](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fstatus.arc-tunnel.io%2Findex.json&query=%24.data.attributes.aggregate_state&label=tunnel&color=blue)](https://status.arc-tunnel.io/)
[![Docs](https://img.shields.io/badge/docs-arc.danielealbano.me-blue)](https://arc.danielealbano.me)

Android Remote Control MCP, ARC MCP in short, is an Android app that runs an MCP server on the phone itself, so Claude, ChatGPT, Gemini or any other MCP client can read the screen and use any app on the phone through the accessibility service, with no computer next to the phone, no cable and no root. A free end-to-end encrypted tunnel gives the phone a public HTTPS address with no account, so you can add it to Claude.ai or ChatGPT by approving a code, and the optional Privacy Mode detects personal data on the phone and hides it before anything reaches the AI provider.

> [!WARNING]
> This software is provided as is, without warranty of any kind, for research and educational purposes only, and its authors do not condone using it for illegal, unauthorized or unethical activities, so you alone are responsible for making sure your use complies with the applicable laws and regulations, and by using it you agree to use it responsibly and at your own risk.

> [!WARNING]
> The free end-to-end encrypted HTTPS tunnel works only with the signed builds published on the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page of this repository, and it refuses every other build, a build of your own included, for security reasons, while such a build can still reach the phone through Cloudflare, ngrok or the local network.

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

The [documentation](https://arc.danielealbano.me) covers the guides, the configuration, the security model and the reference of all 98 tools, and its sources are in [docs/](docs/README.md), where GitHub shows the same pages.

## What it can do

The table groups the tools by what they let a model do on the phone, and every tool can also be turned off in Settings, MCP Tools, while the [tool reference](https://arc.danielealbano.me/tools/overview/) describes each one with its parameters, its results and what it needs.

| Area | What a model can do |
|---|---|
| Control the phone | [Read the screen](https://arc.danielealbano.me/tools/screen-introspection/) as compact text with an optional screenshot, [tap, swipe and scroll](https://arc.danielealbano.me/tools/touch-actions/) anywhere, [pinch and draw gestures](https://arc.danielealbano.me/tools/gestures/) with several fingers, [find the buttons, fields and lists of any app and use them](https://arc.danielealbano.me/tools/node-actions/), [type](https://arc.danielealbano.me/tools/text-input/) the way a keyboard does, [press Back, Home and Recents](https://arc.danielealbano.me/tools/system-actions/), [use the clipboard and wait for the screen to settle](https://arc.danielealbano.me/tools/utilities/), [open, list and stop apps](https://arc.danielealbano.me/tools/apps/), and [go straight to a settings page, a deep link or an action of an app](https://arc.danielealbano.me/tools/intents/) |
| [Files](https://arc.danielealbano.me/tools/files/) and [sharing](https://arc.danielealbano.me/tools/sharing/) | Read, write, edit, download and delete files, receive what you share to the app and turn a file into a temporary download link |
| [Camera](https://arc.danielealbano.me/tools/camera/) | Take photos, returned to the model or saved, and record videos |
| [Notifications](https://arc.danielealbano.me/tools/notifications/) | Read the notifications, open, dismiss and snooze them, press their buttons and reply to messages |
| [Contacts](https://arc.danielealbano.me/tools/contacts/) | Search, create, change and delete contacts and their groups |
| [Calls](https://arc.danielealbano.me/tools/calls/) | Place, answer, reject and end SIM calls, and search the call log |
| [SMS](https://arc.danielealbano.me/tools/sms/) | List, read and send SMS messages |
| [Calendar](https://arc.danielealbano.me/tools/calendar/) | Search, create, change and delete events, repeating ones included, answer invitations and create calendars on the phone |
| [Location](https://arc.danielealbano.me/tools/location/) | Tell where the phone is, with the street address when Android can look it up |
| [Shell](https://arc.danielealbano.me/tools/shell/) | Run shell commands, in the foreground or in the background, and elevated ones through Shizuku or `su` when you allow them |

## How it compares

| Feature | This project | [mobile-mcp] | [Android-MCP] | [android-mcp-server] | [adb-mcp] | [droidrun-mcp] |
|---------|:-:|:-:|:-:|:-:|:-:|:-:|
| MCP tools | 98 | 21 | 11 | 5 | 10 | 11 |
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

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) covers the build requirements, the tests, the architecture and the conventions of the project, and every contribution, from a bug report to a pull request, is welcome.

## License

This project is licensed under the GNU General Public License, version 3 or, at your option, any later version, with an additional permission under section 7 of GPLv3 for combining it with the Google Play services client libraries, as [LICENSE.md](LICENSE.md) sets out in full, while [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) lists the third-party components bundled with the app and their licenses.
