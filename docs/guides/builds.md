# GMS and FOSS builds

Every release on the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page has two builds of the app, and for most people the choice is simple, since a phone with the Play Store takes the GMS build while a phone without Google services takes the FOSS build.

| Build | File | For |
|---|---|---|
| GMS | `...-gms-release.apk` | Phones and emulators with Google Play services, which is the usual phone with the Play Store |
| FOSS | `...-foss-release.apk` | Any Android phone, de-Googled ROMs and phones without Google services included, since this build has no dependency on Google services |

The free end-to-end encrypted tunnel works with both builds as long as they come from the Releases page, since the tunnel service refuses any build that is not signed by the project, so a build you make yourself can still reach the phone through Cloudflare, ngrok or the local network.
