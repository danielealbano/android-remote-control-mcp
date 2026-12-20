# Testing by hand

Calling the tools yourself is the quickest way to see what a model gets back from the phone, or to check a change while developing, and you can do it with MCP Inspector, which gives you a page to list and call the tools, or with curl, against the tunnel address or against the phone connected to a computer over USB.

## From a computer over USB

For local testing, a computer connected to the phone over USB can forward one of its ports to the server, which listens only on the phone itself by default, so the server is reachable at `http://localhost:8080/mcp` on the computer for as long as the cable and the forwarding are there, with no tunnel and no network involved, while [installing the app](../getting-started/install.md#from-a-computer-with-adb) explains how to get adb.

```bash
adb forward tcp:8080 tcp:8080
```

## MCP Inspector

[MCP Inspector](https://github.com/modelcontextprotocol/inspector), the official tool for testing MCP servers, starts with the command below and opens a page in the browser where you enter the address of the server and the bearer token, list the tools, fill in their parameters and see their results.

```bash
npx @modelcontextprotocol/inspector
```

## curl

Every request is a JSON-RPC POST to `/mcp` with the bearer token, and since the server is stateless there is no session to open, so a `ping` checks that the server answers and `tools/list` and `tools/call` work right away, as in the call below that reads the screen.

```bash
curl -X POST http://localhost:8080/mcp \
  -H "Authorization: Bearer YOUR_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"android_get_screen_state","arguments":{}}}'
```

The [tool reference](../tools/overview.md) describes the arguments and the results of every tool, and the same requests work against the tunnel address, such as `https://<name>.d.arc-tunnel.io/mcp`, in place of `http://localhost:8080/mcp`.
