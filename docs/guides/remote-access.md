# Reach the server

The simplest way for a client to reach the phone is the free tunnel, which takes a switch and a confirmation and works from anywhere, while Cloudflare and ngrok are the other tunnels, Tailscale or another VPN keeps the phone private to your own devices, and the local network fits a client on the same WiFi, and for local testing over a USB cable, [testing by hand](testing-by-hand.md) explains adb forwarding.

```mermaid
flowchart LR
    subgraph Phone
        S["MCP server"]
    end
    C1["Claude.ai, ChatGPT, Gemini or any client on the internet"] -- "HTTPS" --> T["Free tunnel, Cloudflare or ngrok"]
    T -- "relays the connection" --> S
    C2["Client on your VPN or local network"] -- "specific IP or network binding" --> S
```

## The free end-to-end encrypted tunnel

Turn on Remote Access in Settings, Tunnel, tap Continue when the app asks whether to set up the free E2E tunnel, start the server, and the Server tab shows the public address of the phone, such as `https://<name>.d.arc-tunnel.io/mcp`, which needs no account, while the first setup takes about 10 to 30 seconds and the refresh icon next to the address gives the phone a new one. TLS ends on the phone itself, so the tunnel service relays bytes it cannot read, which sets it apart from Cloudflare and ngrok, and it works only with the signed builds of the Releases page, while [the article about the tunnel](https://danielealbano.me/blog/2026/11/a-tunnel-that-cant-read-the-traffic) explains how it works and the [status page](https://status.arc-tunnel.io/) shows whether the service is running.

## Cloudflare and ngrok

Choose Cloudflare or ngrok as the provider in Settings, Tunnel, where Cloudflare Quick Tunnels need no account and give a random `*.trycloudflare.com` address that lasts as long as the tunnel, a Cloudflare tunnel token gives a fixed hostname, and ngrok needs an account and its authtoken, with a free tier, supports custom domains and runs only on arm64-v8a and x86_64 phones. Both read the traffic, since they end TLS on their own servers, and both forward to a local port of the phone, which the [configuration](configuration.md#tunnel) explains.

## Tailscale or another VPN

To keep the phone reachable only by your own devices, put it on a VPN such as Tailscale, choose Specific IP as the Binding Address and enter the address of the phone on the VPN, so the server listens on that address alone, plus `127.0.0.1` when a tunnel is on, and clients on the VPN connect to `http://<vpn-address>:8080/mcp` with the bearer token, while the server does not start as long as the phone does not have that address.

## The local network

With the Binding Address set to `0.0.0.0` the server listens on every network of the phone, so a client on the same WiFi connects to `http://DEVICE_IP:8080/mcp`, with the address shown on the Server tab and the bearer token, although every device on that network can then reach the server too, which is why the app warns you and why this fits only a network you trust.
