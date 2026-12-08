# Connect an online agent

Claude.ai, ChatGPT, Gemini and Kimi run in the cloud and reach the phone from the internet, so they need the tunnel on and the server running, as in [setting up the phone](setup.md), and you add the phone to them by pasting its public address and approving the login on the phone, with no token to copy, while Claude Code, Claude Desktop and other agents on your computer are covered in [connecting a desktop or coding agent](connect-desktop-and-coding-agents.md).

## Approving a login

When you add the phone to Claude.ai, ChatGPT, Gemini or Kimi, the browser shows a page with a 2-digit code, and on the phone you tap the notification that arrives, or the card on the Server screen, check that the code is the same and tap Approve, which is all the app needs. Settings, Access, Connected clients lists every app you approved, where revoking one disconnects it at once, and since whoever has the address and an approved login controls the phone, approve only the logins you started yourself and stop the tunnel when you no longer need it.

## Claude.ai

Claude.ai adds the phone as a custom connector, which Claude Desktop then shares, and which every plan offers, the Free plan with one connector, as a feature that is currently in beta.

1. On the Server tab, tap Claude on the Register with card, which opens the Add custom connector form of Claude already filled in, or open [Customize, Connectors, Add custom connector](https://claude.ai/customize/connectors?modal=add-custom-connector) and paste the address of the phone yourself.
2. Leave the OAuth Client ID and Client Secret empty, click Add and approve the login on the phone, after which the tools of the phone are available in your chats.

## ChatGPT

ChatGPT adds the phone as a custom MCP server on [chatgpt.com/plugins](https://chatgpt.com/plugins), from a computer or the browser of a phone since the ChatGPT Android app cannot add one, and if the option is missing, your plan or workspace does not allow it.

1. On the Server tab, tap ChatGPT.com on the Register with card, which copies the address and opens the page, then choose the plus button and Add custom MCP server.
2. Enter a name, paste the address as the Server URL, keep OAuth, tick I understand and want to continue, choose Create as a plugin and then Connect, and approve the login on the phone.
3. In a chat, type `@` and pick the plugin, which then works in the ChatGPT Android app too, even though that app cannot add the plugin itself.

## Gemini

Gemini adds the phone as a custom app from [gemini.google.com](https://gemini.google.com), from a computer or the browser of a phone, and it needs a personal Google Account of someone aged 18 or over, Gemini in English and [Gemini History](https://myactivity.google.com/product/gemini) turned on, in the countries where Google offers it.

1. On the Server tab, tap Gemini on the Register with card, which copies the address and opens the Connectors page, then choose the plus button.
2. Paste the address as the MCP Server URL, leave Client ID and Client secret empty, choose Next and Connect, go through Google's account dialog and approve the login on the phone, after which you type `@` in a chat to pick the app.

## Kimi

Kimi wraps the phone in a personal plugin made with Plugin Builder in the Kimi Work desktop app, where you ask for a plugin for this MCP server and give it the address, then install it from Plugins, Personal, approve the login on the phone and pick the plugin in a chat with `/`, following Kimi's help on [creating](https://www.kimi.com/en/help/plugins-and-skills/create) and [using](https://www.kimi.com/en/help/plugins-and-skills/overview) plugins, although these steps have not been tried on a real Kimi account yet.
