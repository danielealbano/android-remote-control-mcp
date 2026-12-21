<p align="center">
  <img src="docs/assets/arc-mcp-logo.png" alt="Android Remote Control MCP，简称 ARC MCP" width="640">
</p>

<p align="center"><a href="README.md">English</a> | <b>简体中文</b></p>

# Android Remote Control MCP

[![CI](https://github.com/danielealbano/android-remote-control-mcp/actions/workflows/ci.yml/badge.svg)](https://github.com/danielealbano/android-remote-control-mcp/actions/workflows/ci.yml)
[![License: GPL v3 or later](https://img.shields.io/badge/License-GPLv3%2B-blue.svg)](LICENSE.md)
[![Tunnel status](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fstatus.arc-tunnel.io%2Findex.json&query=%24.data.attributes.aggregate_state&label=tunnel&color=blue)](https://status.arc-tunnel.io/)
[![Docs](https://img.shields.io/badge/docs-arc.danielealbano.me-blue)](https://arc.danielealbano.me)

Android Remote Control MCP（简称 ARC MCP）是一款直接在手机上运行 MCP 服务器的 Android 应用，因此 Claude、ChatGPT、Gemini 或其他任何 MCP 客户端都可以借助无障碍服务读取屏幕并使用手机上的任何应用，无需在手机旁放一台电脑，无需数据线，也无需 root。免费的端到端加密隧道无需账号即可为手机提供一个公开的 HTTPS 地址，因此只需批准一个配对码，就能将手机添加到 Claude.ai 或 ChatGPT；可选的隐私模式会检测手机上的个人数据，并在任何内容到达 AI 提供商之前将其隐藏。

> [!WARNING]
> 本软件按“原样”提供，不附带任何形式的担保，仅供研究和教育用途。本软件的作者不支持将其用于非法、未经授权或不道德的活动，因此您需自行负责确保您的使用符合适用的法律法规。使用本软件即表示您同意以负责任的方式使用它，并自行承担风险。

> [!WARNING]
> 免费的端到端加密 HTTPS 隧道仅适用于本仓库 [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) 页面上发布的已签名版本。出于安全原因，它会拒绝其他所有版本，包括您自己构建的版本。不过，使用这类版本时，仍可通过 Cloudflare、ngrok 或局域网访问手机。

如果 Android Remote Control MCP 对您有用，欢迎给仓库点一个 ⭐。这能帮助更多人发现它，因为大多数人正是通过 Star 在 GitHub 上找到此类项目的。

<table>
  <tr>
    <td align="center" width="33%" valign="top">
      <a href="docs/assets/demo-reddit-post.gif" title="点击查看原图"><img src="docs/assets/demo-reddit-post-small.gif" alt="通过 MCP 服务器在 Reddit 上发帖" width="240"></a>
      <br><em>在 Reddit 上发帖，原时长约 6 分钟，已加速播放</em>
    </td>
    <td align="center" width="33%" valign="top">
      <a href="docs/assets/demo-install-booking.gif" title="点击查看原图"><img src="docs/assets/demo-install-booking-small.gif" alt="通过 MCP 服务器安装 booking.com 应用" width="240"></a>
      <br><em>安装 booking.com 应用</em>
    </td>
    <td align="center" width="33%" valign="top">
      <a href="docs/assets/demo-flight-search.gif" title="点击查看原图"><img src="docs/assets/demo-flight-search-small.gif" alt="通过 MCP 服务器在 Skyscanner 上搜索从苏黎世到伊斯坦布尔的航班" width="240"></a>
      <br><em>在 Skyscanner 上搜索航班，原时长约 4 分钟，已加速播放</em>
    </td>
  </tr>
</table>

## 快速开始

1. [安装应用](https://arc.danielealbano.me/getting-started/install/)：在手机上从 [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) 页面下载应用并打开该文件即可，只需几分钟，无需电脑。
2. [设置手机](https://arc.danielealbano.me/getting-started/setup/)：开启应用的无障碍服务和免费隧道，授予您需要的可选权限，然后在“服务器”标签页上点按“启动”。
3. 连接 AI 智能体：可以是[在线智能体](https://arc.danielealbano.me/getting-started/connect-online-agents/)，例如 Claude.ai、ChatGPT、Gemini 或 Kimi，只需添加手机并在手机上批准登录；也可以是[电脑上的智能体](https://arc.danielealbano.me/getting-started/connect-desktop-and-coding-agents/)，例如 Claude Code，使用地址和令牌连接。

[文档](https://arc.danielealbano.me)涵盖使用指南、配置、安全模型以及全部 98 个工具的参考说明，其源文件位于 [docs/](docs/README.md)，GitHub 上也会显示相同的页面。

## 功能

下表按模型可以在手机上执行的操作对工具进行分组。每个工具都可以在“设置”中的“MCP 工具”页面关闭，[工具参考](https://arc.danielealbano.me/tools/overview/)则介绍了每个工具的参数、结果及其所需条件。

| 类别 | 模型可以做什么 |
|---|---|
| 控制手机 | 以紧凑文本形式[读取屏幕](https://arc.danielealbano.me/tools/screen-introspection/)并可附带截图，在任意位置[点按、滑动和滚动](https://arc.danielealbano.me/tools/touch-actions/)，执行[双指张合手势，以及用多根手指绘制的手势](https://arc.danielealbano.me/tools/gestures/)，[找到任何应用的按钮、输入框和列表并使用它们](https://arc.danielealbano.me/tools/node-actions/)，像键盘一样[输入文字](https://arc.danielealbano.me/tools/text-input/)，[按返回键和主屏幕键、打开最近任务](https://arc.danielealbano.me/tools/system-actions/)，[使用剪贴板并等待屏幕稳定](https://arc.danielealbano.me/tools/utilities/)，[打开、列出和停止应用](https://arc.danielealbano.me/tools/apps/)，以及[直接跳转到设置页面、深层链接或应用的某项操作](https://arc.danielealbano.me/tools/intents/) |
| [文件](https://arc.danielealbano.me/tools/files/)和[分享](https://arc.danielealbano.me/tools/sharing/) | 读取、写入、编辑、下载和删除文件，接收您分享给本应用的内容，并为文件生成临时下载链接 |
| [相机](https://arc.danielealbano.me/tools/camera/) | 拍照（返回给模型或保存）以及录制视频 |
| [通知](https://arc.danielealbano.me/tools/notifications/) | 读取通知，打开、关闭和延后通知，点按通知中的按钮并回复消息 |
| [通讯录](https://arc.danielealbano.me/tools/contacts/) | 搜索、创建、修改和删除联系人及其群组 |
| [通话](https://arc.danielealbano.me/tools/calls/) | 拨打、接听、拒接和挂断 SIM 卡通话，并搜索通话记录 |
| [短信](https://arc.danielealbano.me/tools/sms/) | 列出、读取和发送短信 |
| [日历](https://arc.danielealbano.me/tools/calendar/) | 搜索、创建、修改和删除活动（包括重复活动），回复邀请，并在手机上创建日历 |
| [位置信息](https://arc.danielealbano.me/tools/location/) | 获取手机所在的位置，并在 Android 能够查询到时提供街道地址 |
| [Shell](https://arc.danielealbano.me/tools/shell/) | 在前台或后台运行 Shell 命令，并在您允许时通过 Shizuku 或 `su` 运行提权命令 |

## 与其他项目的对比

| 功能 | 本项目 | [mobile-mcp] | [Android-MCP] | [android-mcp-server] | [adb-mcp] | [droidrun-mcp] |
|---------|:-:|:-:|:-:|:-:|:-:|:-:|
| MCP 工具数量 | 98 | 21 | 11 | 5 | 10 | 11 |
| 在手机上运行（无需 ADB） | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| 操作延迟 | 10-100 毫秒 | 1-4 秒 | 1-4 秒 | 1-4 秒 | 1-4 秒 | 1-4 秒 |
| 可通过互联网使用 | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| 节省 token 的屏幕状态 | :white_check_mark: | :x: | :white_check_mark: | :x: | :x: | :white_check_mark: |
| 带标注的截图 | :white_check_mark: | :x: | :white_check_mark: | :x: | :x: | :x: |
| 可配置截图分辨率/质量 | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| 可按工具启用/停用 | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| 多设备支持 | :white_check_mark: | :white_check_mark: | :x: | :x: | :x: | :x: |
| 相机、剪贴板、文件、下载 | :white_check_mark: | :x: | :x: | :x: | :x: | :x: |
| iOS 支持 | :x: | :white_check_mark: | :x: | :x: | :x: | :x: |

[mobile-mcp]: https://github.com/mobile-next/mobile-mcp
[Android-MCP]: https://github.com/CursorTouch/Android-MCP
[android-mcp-server]: https://github.com/minhalvp/android-mcp-server
[adb-mcp]: https://github.com/srmorete/adb-mcp
[droidrun-mcp]: https://github.com/chukfinley/droidrun-mcp-server

大多数替代方案都是从电脑通过 ADB 控制手机，这需要 USB 数据线或局域网，还需要手机旁边有一台电脑；而本项目直接在手机上运行，因此 MCP 端点可以通过隧道访问，您可以从任何地方使用手机。基于 ADB 的工具通常还会返回原始的 `uiautomator` XML，其内容可能比本项目使用的紧凑屏幕状态冗长 10 到 50 倍。再加上带编号的截图标注、可配置的图像质量，以及关闭不需要的工具的选项（因为每个工具定义在每一轮对话中都会消耗 token），这些都让智能体循环中每一步的成本保持在较低水平。

## 参与贡献

[CONTRIBUTING.md](CONTRIBUTING.md) 介绍了构建要求、测试、架构和项目约定。我们欢迎任何形式的贡献，无论是错误报告还是拉取请求。

## 许可证

本项目采用 GNU 通用公共许可证第 3 版或（由您选择）任何更高版本授权，并依据 GPLv3 第 7 条附加了一项许可，允许将其与 Google Play 服务客户端库结合使用，完整条款见 [LICENSE.md](LICENSE.md)；[THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) 列出了应用中捆绑的第三方组件及其许可证。
