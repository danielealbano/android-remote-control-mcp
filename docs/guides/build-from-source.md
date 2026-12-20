# Build from source

Building the app yourself gives you a build you can change, which needs JDK 17, the Android SDK and NDK and a few more tools that [CONTRIBUTING.md](../../CONTRIBUTING.md) lists in full, together with the tests, the architecture and the conventions of the project, and the clone needs its submodules, cloudflared and ngrok-java, which the build compiles into the app.

```bash
git clone --recurse-submodules https://github.com/danielealbano/android-remote-control-mcp.git
cd android-remote-control-mcp
make build
make install
```

A clone made without `--recurse-submodules` gets them with `git submodule update --init`, while `make install` installs the debug build on the phone or emulator connected with adb, as described in [installing the app](../getting-started/install.md#from-a-computer-with-adb), and since the free tunnel works only with the signed builds of the Releases page, a build of your own reaches the phone through Cloudflare, ngrok or the local network, as [the two builds](builds.md) explains.
