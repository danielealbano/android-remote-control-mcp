# Connect a desktop or coding agent

Agents that run on your computer, such as Claude Code, reach the server at its tunnel address or through one of the [other ways to reach the server](../guides/remote-access.md), and they connect either with the bearer token shown on the Server tab or, for the agents that support it, by logging in with an approval on the phone, while Claude.ai, ChatGPT, Gemini and Kimi are covered in [connecting an online agent](connect-online-agents.md).

## Claude Desktop

Claude Desktop gets the phone through the custom connector you add on [Claude.ai](connect-online-agents.md#claudeai), which the desktop app shares with the web, since its own config file takes only servers that run on the computer, so there is nothing to set up in the app itself once the connector exists.

## Claude Code and agents with a config file

Claude Code and most coding agents read their MCP servers from a config file, such as the `.mcp.json` of Claude Code, where you add the phone with its address and the bearer token, replacing the URL and `YOUR_TOKEN` with the values of the Server tab.

```json
{
  "mcpServers": {
    "android-phone": {
      "type": "http",
      "url": "https://<name>.d.arc-tunnel.io/mcp",
      "headers": {
        "Authorization": "Bearer YOUR_TOKEN"
      }
    }
  }
}
```

Claude Code can also log in instead of using the token, so you leave the `headers` out, run `/mcp` in Claude Code, pick the server and choose to authenticate, which opens the login page in your browser, and approve the login on the phone as for an [online agent](connect-online-agents.md#approving-a-login), while the approval screen warns that the access goes to an app on the computer where the login page is open. Claude Code sends its login only to an HTTPS address or to localhost, so the login works through the tunnel and not through a plain HTTP address on the local network or a VPN, and the app accepts the logins of Codex and VS Code the same way, through their own sign-in steps.

## Any other agent

Any other MCP client connects the same way, since the server speaks the standard Streamable HTTP transport of MCP at `/mcp`, and a client that can send neither a token nor use OAuth can connect only with both turned off in Settings, Access, which leaves the phone open to anyone who reaches the server and so fits only a network you trust, while [testing by hand](../guides/testing-by-hand.md) shows how to call the tools yourself with MCP Inspector or curl.
