# Install the app

The simplest way to install the app is to download it on the phone from the Releases page of the project and open the file, which takes a couple of minutes and needs no computer, while installing it from a computer with adb or building it yourself are the other two ways, described after it, and [the two builds](../guides/builds.md) explains the difference between the GMS and the FOSS files of each release.

## On the phone

1. Open the Play Store, tap your profile picture at the top right, then Play Protect and the gear icon, and turn off Scan apps with Play Protect for now, since Play Protect can block this app when it does not come from the Play Store.
2. Open the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page in the browser of the phone and, under the latest release, tap the file whose name ends in `-gms-release.apk` to download it, or the one ending in `-foss-release.apk` if your phone has no Play Store.
3. Tap the downloaded file to open it, and if the phone says it is not allowed to install apps from this source, tap Settings, turn on Allow from this source, go back and tap Install.
4. Go back to the Play Store, then to your profile picture and Play Protect, and turn the scanning on again, since the app does not need it off once it is installed.

The app is now on the phone, and [setting up the phone](setup.md) is the next step, which also shows how to deal with the restricted settings Android puts on apps installed this way.

## From a computer with adb

Installing from a computer with adb skips the Play Protect steps, since Play Protect does not block the app when it is installed with adb, and Android does not restrict its accessibility service or its notification listener either, so the restricted settings of the next step do not apply.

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

The build needs JDK 17, the Android SDK and NDK and a few more tools, which [CONTRIBUTING.md](../../CONTRIBUTING.md) lists in full, and `make install` installs the debug build on the phone or emulator connected with adb, keeping in mind that the free tunnel works only with the builds of the Releases page.

```bash
git clone https://github.com/danielealbano/android-remote-control-mcp.git
cd android-remote-control-mcp
make build
make install
```
