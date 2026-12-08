# Reach the server

The server listens on `127.0.0.1` by default, the localhost of the phone, which is the safest choice since nothing outside the phone can reach it, so a client on another device gets to it in one of three ways, through adb port forwarding over USB, through the local network or a VPN when the server listens there, or through a tunnel that gives the phone a public HTTPS address.

```mermaid
flowchart LR
    subgraph Phone
        S["MCP server"]
    end
    C1["Client on a computer"] -- "adb forward over USB" --> S
    C2["Client on the same network or VPN"] -- "network or specific IP binding" --> S
    C3["Claude.ai, ChatGPT, Gemini or any client on the internet"] -- "HTTPS" --> T["Tunnel service"]
    T -- "relays the connection" --> S
```

## From a computer over USB

With the default binding, a computer connected over USB forwards one of its ports to the port of the server, so the server is reachable at `http://localhost:8080/mcp` on the computer for as long as the cable and the forwarding are there, and the `ping` below checks that it answers.

```bash
adb forward tcp:8080 tcp:8080
curl -X POST http://localhost:8080/mcp \
  -H "Authorization: Bearer YOUR_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"ping"}'
```

## Over the local network or a VPN

With the binding set to `0.0.0.0` the server listens on every network of the phone, so a client reaches it at `http://DEVICE_IP:8080/mcp`, with the address shown on the Server tab and the bearer token, although every device on the same network can then reach it too, which is why the app warns you and why this fits only a private network you trust.

To listen on one address alone, such as the address of the phone on a Tailscale VPN, choose Specific IP and enter an address of the phone, IPv4 or IPv6, though not an IPv6 link-local address and without a zone index such as `%3`, so the server listens on that address only, plus `127.0.0.1` when a tunnel is on, and normally only the network of that address reaches it, while the server does not start as long as the phone does not have that address.

## Tunnels

A tunnel gives the phone a public HTTPS address that works from anywhere, which the connectors of Claude.ai, ChatGPT and Gemini require, and you turn it on in Settings, Tunnel, under Remote Access, choosing one of three providers, after which the public URL appears on the Server tab and in the server log.

### The free end-to-end encrypted tunnel

The default provider needs no account and is end-to-end encrypted, since the phone gets a name under `d.arc-tunnel.io` and a public certificate issued to its own key, from Let's Encrypt, Google Trust Services or ZeroSSL, and ends TLS itself, so the tunnel service only relays bytes it cannot read, while Cloudflare and ngrok end TLS on their servers and can read the traffic. It works only with the signed builds of the Releases page, and its first setup takes about 10 to 30 seconds, while the refresh icon next to the URL enrolls the phone again under a new name.

The phone enrolls with hardware key attestation, and when the phone supports it, the attestation it sends at enrollment and at every certificate renewal also carries its brand, device, product, manufacturer and model, of which the service keeps the last 10 for each name. Besides the attestation, the app sends what the phone reports about itself, the brand, device, product, manufacturer, model and build fingerprint, with the enrollment and every renewal, and the service keeps those apart from the attested values, with the name and with each stored attestation, while an older version of the service ignores them and a phone enrolled earlier sends them from its next renewal.

A Certificate Transparency check, on by default, warns you if a certificate for your name is ever issued to another key, and a status check, also on by default, reads the [public status page](https://status.arc-tunnel.io/) at most every 30 minutes while the server runs or the Server screen is open, and warns you on the Server screen and with a notification when the service reports a problem. Self-hosting the tunnel service needs `tunneld` 0.8.0 or later, with the base address of the tunnel changed in the settings to the one of your own service.

### Cloudflare and ngrok

Cloudflare Quick Tunnels need no account and give a random `*.trycloudflare.com` address that lasts as long as the tunnel, while a Cloudflare tunnel token gives a fixed hostname, and ngrok needs an account and its authtoken, with a free tier, supports custom domains and runs on arm64-v8a and x86_64 phones.

Both forward to `http://localhost:<port>` on the phone, where the port is the Tunnel Local Port of Settings, Tunnel, so they work while the server serves HTTPS too, since the server then opens a plain HTTP listener of its own on `127.0.0.1` with the same authentication, and the [configuration](configuration.md) explains how that port is chosen.
