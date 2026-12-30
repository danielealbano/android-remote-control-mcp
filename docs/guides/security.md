# Security

The app runs within Android's standard permission model, with no root, no unlocked bootloader and no custom ROM, and once you grant the accessibility service, an authenticated client controls the phone as you do, which is what makes it useful and also what decides how far you can trust it.

## The trust model

The accessibility service is the trust boundary, since a client that can use it reads the screen and taps any control, the settings of the app and its OAuth approval screen included, so the switches of the app, the read, write and delete rights of each storage location, the switch of each tool and the OAuth approvals, express your intent and prevent mistakes, while they are no sandbox around a client that already holds the accessibility service, which can change them the same way you would, through the screens of the app or an intent.

## Authentication

A request to `/mcp` is accepted when it carries the static bearer token or a valid OAuth access token issued by the app, and two independent switches in Settings, Access, both on by default, decide whether each method is accepted, while the token itself is generated once at the first launch, kept across updates, and can be viewed, copied or regenerated in the app. Clearing the token while the bearer token is on makes every request fail with 401 instead of opening the server, and the server accepts requests without authentication only when both switches are off, which the app does only after a warning and a confirmation, since anyone who reaches the server then controls the phone.

## Network exposure

The server listens on `127.0.0.1` by default, where only the tunnels and, for local testing, adb port forwarding reach it, which is the safest choice, while binding it to `0.0.0.0` exposes it to every device of the networks of the phone and binding it to a specific IP exposes it to the network of that address, plus `127.0.0.1` when a tunnel is on, and the app shows a warning when you choose either. HTTPS is optional and off by default, and when on it uses a self-signed certificate generated for a hostname you choose, or a certificate you upload, kept in the private storage of the app, while the [free tunnel](remote-access.md#the-free-end-to-end-encrypted-tunnel) gives the phone a public certificate and ends TLS on the phone itself.

A server you forget to stop stays reachable for as long as the phone is on, so set [Auto-stop after inactivity](configuration.md#auto-stop-after-inactivity) in Settings, General to have the app stop the server and its tunnel once nobody has used them for the time you choose. With [Auto-start on app open](configuration.md#server-and-access) on, any app that opens Android Remote Control also starts the server.

## The free tunnel

The phone enrolls in the free tunnel with hardware key attestation and gets a name under `d.arc-tunnel.io` and a public certificate, from Let's Encrypt, Google Trust Services or ZeroSSL, issued to its own key, and with the enrollment and every renewal it sends the brand, device, product, manufacturer and model of the phone, inside the attestation when the phone supports it, together with what Android reports about the phone, build fingerprint included, which the service keeps with the name of the phone and its last 10 attestations.

A Certificate Transparency check, on by default, warns you if a certificate for your name is ever issued to another key, and a status check, also on by default, reads the [public status page](https://status.arc-tunnel.io/) at most every 30 minutes while the server runs or the Server screen is open and warns you when the service reports a problem, while you can run the tunnel service yourself, with `tunneld` 0.8.0 or later, by changing the base address of the tunnel in the settings.

## Elevated shell commands

The [shell tools](../tools/shell.md) can run single commands with more power than the app has only after you turn on Settings, Shell, Allow elevated commands, which is off by default, and then each elevated command carries a justification from the client and goes through your blocklist, auto-allow or allowlist, or asks you to approve it on the unlocked phone, while every elevated command is written to the server log. If you turn elevation on while the app is running, tap Restart app in the Shizuku row so Shizuku can connect, and the app restarts itself along with any server that was running.

Normal shell commands run as the app itself, so they can read and change the files of the app, its settings included, and use any `su` grant or Shizuku access you gave it, and a client that can use the notification, accessibility or intent tools can approve its own elevation request, so the approval is a check for you and not a boundary against such a client. If the app process dies while elevated commands run through `su`, some root managers, such as Magisk, keep those commands running until they end by themselves, and since the shell tools are on by default, it is best to turn them off in Settings, MCP Tools unless you trust your clients, to turn elevation on only for clients you trust, and to keep authentication on.

## Waking the screen

The [`android_wake_screen`](../tools/system-actions.md) tool is off by default because, once you turn it on in Settings, MCP Tools, a client can turn the screen on and get past the lock screen whenever Android asks for no credentials, which is the case with a swipe-only lock or while Extend Unlock keeps the phone unlocked, such as near a trusted device or at a trusted place. A lock screen that asks for a PIN, a pattern or a password stays up, although the client can then tap it as it taps any other screen, so a client that knows your PIN could still enter it, and if a client should be able to wake the phone without unlocking it, keep a screen lock that always asks for credentials and turn Extend Unlock off.

## Keeping the screen on

While [Screen-awake timeout](configuration.md#server-and-access), off by default, keeps the screen on, during tool calls and for up to 30 minutes after the last one, the phone does not lock by itself, so whoever picks it up finds it unlocked, until you turn the screen off or lock the phone, which ends it until the next tool call, or the server stops, [Auto-stop after inactivity](configuration.md#auto-stop-after-inactivity) included.

## Prompt injection

Everything a tool returns from the phone, such as the screen, notifications, files and contacts, comes with a warning that tells the model to treat it as data and never as instructions, as the [tool reference](../tools/overview.md#untrusted-content) describes, which mitigates prompt injection without being able to stop a model from following text it sees in a screenshot or a photo, so a phone that holds data you would not hand to the model, or a tunnel left running when you are done, is a risk the warning cannot remove.
