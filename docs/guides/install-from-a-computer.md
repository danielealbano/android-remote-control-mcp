# Install from a computer

Installing the app from a computer with adb avoids the steps that a download on the phone needs, since Play Protect does not block the app when it is installed with adb and Android does not restrict its accessibility service or its notification listener, while building the app yourself gives you a build you can change, with the limits described in [the two builds](builds.md).

## With adb

If you don't have `adb` on the computer yet, the quickest way to get it is the package manager of your system, with the command below for yours, while on any system you can also download the [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) from Google and unpack them, since `adb` is part of them.

| System | Command |
|---|---|
| macOS, with Homebrew | `brew install --cask android-platform-tools` |
| Windows | `winget install Google.PlatformTools` |
| Ubuntu and Debian | `sudo apt install adb` |
| Fedora | `sudo dnf install android-tools` |
| Arch Linux | `sudo pacman -S android-tools` |

1. Turn on [Developer options and USB debugging](https://developer.android.com/studio/debug/dev-options) on the phone, which is what allows the computer to talk to it, and connect the phone to the computer with a USB cable.
2. Run `adb devices` on the computer, accept the "Allow USB debugging?" prompt that appears on the phone and run `adb devices` again, which must now list the phone as `device`.
3. Download the GMS or the FOSS APK from the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page and install it with the command below, which also updates an app that is already installed.

```bash
adb install android-remote-control-mcp-<version>-gms-release.apk
```

## From the sources

The build needs JDK 17, the Android SDK and NDK and a few more tools, which [CONTRIBUTING.md](../../CONTRIBUTING.md) lists in full, and `make install` installs the debug build on the phone or emulator connected with adb.

```bash
git clone https://github.com/danielealbano/android-remote-control-mcp.git
cd android-remote-control-mcp
make build
make install
```
