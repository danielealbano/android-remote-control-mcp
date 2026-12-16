# Install the app

The simplest way to install the app is to download it on the phone from the Releases page of the project and open the file, which takes a couple of minutes and needs no computer, while installing it from a computer with adb is the other way, described after it, and [the two builds](../guides/builds.md) explains the difference between the GMS and the FOSS files of each release, while [building from source](../guides/build-from-source.md) covers making the app yourself.

## On the phone

1. If your phone has the Play Store, open it, tap your profile picture at the top right, then Play Protect and the gear icon, and turn off Scan apps with Play Protect for now, since Play Protect can block this app when it does not come from the Play Store.
2. Open the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page in the browser of the phone and, under the latest release, tap the file whose name ends in `-gms-release.apk` to download it, or the one ending in `-foss-release.apk` if your phone has no Play Store.
3. Tap the downloaded file to open it, and if the phone says it is not allowed to install apps from this source, tap Settings, turn on Allow from this source, go back and tap Install.
4. If you turned Play Protect off, go back to the Play Store, then to your profile picture and Play Protect, and turn the scanning on again, since the app does not need it off once it is installed.

The app is now on the phone, and [setting up the phone](setup.md) is the next step, which also shows how to deal with the restricted settings Android puts on apps installed this way.

## From a computer with adb

Installing from a computer with adb skips the Play Protect steps, since Play Protect does not block the app when it is installed with adb, and Android does not restrict its accessibility service or its notification listener either, so the restricted settings of the next step do not apply, except when adb updates an app that was first downloaded on the phone, which keeps the restricted settings of the download.

### Set up the computer

If you don't have `adb` on the computer yet, the quickest way to get it is the package manager of your system, with the command below for yours, while on any system you can also download the [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) from Google and unpack them, since `adb` is part of them.

| System | Command |
|---|---|
| macOS, with Homebrew | `brew install --cask android-platform-tools` |
| Windows | `winget install Google.PlatformTools` |
| Ubuntu and Debian | `sudo apt install adb` |
| Fedora | `sudo dnf install android-tools` |
| Arch Linux | `sudo pacman -S android-tools` |

### Turn on USB debugging

The phone has to allow USB debugging once, which is what lets the computer install apps on it, and the menus can differ a little from one manufacturer to another, as [Android's guide to developer options](https://developer.android.com/studio/debug/dev-options) shows.

1. On the phone, open Settings, About phone, and tap Build number seven times to turn on Developer options.
2. Open Developer options, usually under Settings, System, and turn on USB debugging.
3. Connect the phone to the computer with a USB cable and run `adb devices` on the computer.
4. Accept the "Allow USB debugging?" prompt on the phone.
5. Run `adb devices` again, and it must now list the phone as `device`.

### Download and install

The commands below download the latest release and install it, and they also update an app that is already installed, while on a phone without Google services you replace `gms` with `foss` to get the FOSS build.

#### macOS and Linux

```bash
url=$(curl -fsSL https://api.github.com/repos/danielealbano/android-remote-control-mcp/releases/latest | grep -o 'https://[^"]*-gms-release\.apk' | head -n 1)
curl -fL -o android-remote-control-mcp.apk "$url" && adb install android-remote-control-mcp.apk
```

#### Windows, in PowerShell

```powershell
$url = ((Invoke-RestMethod https://api.github.com/repos/danielealbano/android-remote-control-mcp/releases/latest).assets | Where-Object name -like "*-gms-release.apk" | Select-Object -First 1).browser_download_url
Invoke-WebRequest $url -OutFile android-remote-control-mcp.apk; if ($?) { adb install android-remote-control-mcp.apk }
```

The app is now on the phone, and [setting up the phone](setup.md) is the next step.
