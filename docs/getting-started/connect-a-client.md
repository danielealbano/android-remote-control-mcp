# Connect a client

The server speaks the standard Streamable HTTP transport of MCP at `/mcp`, so any MCP client can connect to it, either with the bearer token shown on the Server tab or through OAuth 2.1, where the app is its own authorization server, so Claude.ai, ChatGPT, Gemini and Kimi connect with no account and no registration anywhere. The connectors of those apps need a public HTTPS address, which the [free tunnel](../guides/remote-access.md#the-free-end-to-end-encrypted-tunnel) gives the phone, while a client on a computer can also use adb port forwarding or the local network.

## Claude Code, Claude Desktop and clients with a config file

Add the server to the `.mcp.json` file of the client, replacing `DEVICE_IP`, `PORT` and `YOUR_TOKEN` with the values on the Server tab, and remember that with the default binding to localhost the address works only through [adb port forwarding](../guides/remote-access.md#from-a-computer-over-usb) or a [tunnel](../guides/remote-access.md#tunnels).

```json
{
  "mcpServers": {
    "android-phone": {
      "type": "http",
      "url": "http://DEVICE_IP:PORT/mcp",
      "headers": {
        "Authorization": "Bearer YOUR_TOKEN"
      }
    }
  }
}
```

A client that can neither send an `Authorization` header nor use OAuth can connect only with both authentication methods turned off in Settings, Access, which the app lets you do after a warning and a confirmation, since anyone who can reach the server then controls the phone, so that belongs only on a network you trust.

## OAuth and the approval on the phone

Every OAuth login shows a page in the browser with a 2-digit code, and on the phone you tap the notification that arrives, or the pending approvals card on the Server screen when notifications are off, check that the code matches and tap Approve. OAuth is on by default, next to the bearer token, and you can turn it back on in Settings, Access if you turned it off, while Settings, Access, Connected clients lists every client with the option to revoke it, which invalidates its tokens at once.

An app that identifies itself with a client metadata document, such as Claude, ChatGPT or Claude Code, is a single row in that list with all its connections, so revoking it ends them all, while a connection made before the app supported those documents keeps a row of its own. If your tunnel or network needs a fixed public host, as when the server listens on the network without a trusted proxy in front, set a Public URL override in Settings, Access, so the OAuth metadata and the links always use that host.

Treat the public URL of the tunnel as sensitive, approve only the logins you started yourself, after checking the code, revoke the clients you no longer use and stop the tunnel and the server when you are done, and never connect a phone that holds data you would not hand to the model.

## Claude.ai and Claude Desktop

Claude.ai and Claude Desktop connect as a custom connector, which is available on the Free plan with one connector and on the Pro, Max, Team and Enterprise plans, and the Claude button of the Register with card on the Server screen opens the form below already filled in.

1. Open Settings, Tunnel in the app, turn on Remote Access, where the default free tunnel needs no account and its first setup takes about 10 to 30 seconds, start the server and copy the `https://.../mcp` URL from the Server tab, such as `https://<name>.d.arc-tunnel.io/mcp`.
2. In Claude, open [Customize, Connectors, Add custom connector](https://claude.ai/customize/connectors?modal=add-custom-connector), paste the URL, leave the OAuth Client ID and Client Secret empty, since Claude identifies itself to the app without them, and click Add, then approve the login on the phone as described above.

## ChatGPT

ChatGPT connects as a custom MCP server, shown as a plugin, and when the option to add one is missing, your plan or workspace does not allow it, while the ChatGPT.com button of the Register with card copies the URL and opens the page below in the browser of the phone.

1. Start the tunnel and the server, copy the `https://.../mcp` URL from the Server tab, and open [chatgpt.com/plugins](https://chatgpt.com/plugins) on a computer or in the browser of a phone, since the ChatGPT Android app cannot add a server, then choose the plus button and Add custom MCP server.
2. Enter a name, paste the URL under Server URL and keep OAuth with the default advanced settings, so ChatGPT identifies itself with its client metadata document, then tick I understand and want to continue, choose Create as a plugin, then Connect followed by the name of the plugin, and approve the login from ChatGPT on the phone.
3. In a chat, type `@` and pick the plugin, which also works in the ChatGPT Android app once it is added, and to remove it later open Settings, Plugins in ChatGPT, pick the plugin, choose Uninstall and revoke ChatGPT in Settings, Access, Connected clients, which ends every ChatGPT connection to this phone.

## Gemini

Gemini connects as a custom app and needs a personal Google Account of someone aged 18 or over, Gemini in English and [Gemini History](https://myactivity.google.com/product/gemini) turned on, it is not available in every country and works on the free plan, while the Gemini button of the Register with card copies the URL and opens the Connectors page in the browser of the phone.

1. Start the tunnel and the server, copy the `https://.../mcp` URL from the Server tab, and on [gemini.google.com](https://gemini.google.com), on a computer or in the browser of a phone, since the Gemini mobile app cannot add one, open the menu, then Customize, Connectors and the plus button.
2. Paste the URL as the MCP Server URL, leave Client ID and Client secret empty, choose Next, accept the risks, choose Connect, go through Google's account link dialog and approve the login from Google on the phone.
3. In a chat, type `@` and pick the app, which also works in the Gemini mobile app, and to remove it later open Customize, Connectors, Custom apps, the menu of the app and Delete, then revoke the client in Settings, Access, Connected clients.

## Kimi

Kimi connects through a personal plugin that wraps the server, following its help on [creating](https://www.kimi.com/en/help/plugins-and-skills/create) and [using](https://www.kimi.com/en/help/plugins-and-skills/overview) plugins, and these steps have not been tried on a real Kimi account yet.

1. Start the tunnel and the server, copy the `https://.../mcp` URL from the Server tab, start Plugin Builder in the Kimi Work desktop app, by typing `/` in a conversation or choosing Custom plugin in the plugin marketplace, and ask for a plugin for this MCP server, giving it the URL.
2. Open Plugins, Personal and choose the plus button to install the plugin, which opens the approval page of the server, then approve the login on the phone, and pick the plugin in a chat by typing `/` or through the plus button and Plugins.

Plugins work in the Kimi Work desktop app with K3 or K3 Swarm and in Deep Research, Build and PPT, though not yet in Kimi Claw or Kimi Plus, and to remove one, uninstall it under Plugins, Personal, delete its entry and revoke the client in Settings, Access, Connected clients.

## Trying the server by hand

[MCP Inspector](https://github.com/modelcontextprotocol/inspector), the official tool for testing MCP servers, opens a page at `http://localhost:6274` where you connect to the server, list the tools, fill in their parameters and see the results, and it starts with `npx @modelcontextprotocol/inspector`.

With curl every request is a JSON-RPC 2.0 POST to `/mcp`, and since the server is stateless there is no session to open, so tools can be called right away, as in this call that reads the screen after adb port forwarding.

```bash
curl -X POST http://localhost:8080/mcp \
  -H "Authorization: Bearer YOUR_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"android_get_screen_state","arguments":{}}}'
```

The Bearer token switch in Settings, Access decides whether the token is required, and clearing the token does not turn authentication off, so with the switch on every request must carry the token or a valid OAuth access token, and the server accepts requests without either only when both the token and OAuth are turned off.
