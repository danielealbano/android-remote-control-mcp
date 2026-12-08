# Install the app

The app comes as an APK on the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page of the repository, and you can download it on the phone, install it from a computer with adb, which avoids the restrictions Android puts on apps installed from a browser, or build it yourself from the sources. The free end-to-end encrypted tunnel works only with the signed builds of the Releases page and refuses any other build, so a build of your own can still use Cloudflare, ngrok or the local network to reach the phone.

## GMS or FOSS

Every release has two builds, the GMS build, `...-gms-release.apk`, which needs Google Play services on the phone and suits the usual phone with the Play Store, and the FOSS build, `...-foss-release.apk`, which has no dependency on Google services and works on any Android phone, de-Googled ROMs and phones without Google services included, so when in doubt the GMS build is the one for a phone that has the Play Store.

## Download it on the phone

Google Play Protect can block this install in some regions, since it blocks apps with an accessibility service that come from a browser, a messaging app or a file manager, showing "App blocked to protect your device" with only a Got it button, so the steps below pause Play Protect for the install, while installing with adb avoids the block altogether.

1. On a phone with the Play Store, open the Play Store, tap your profile picture at the top right, then Play Protect and the settings icon, turn off Scan apps with Play Protect, choose Pause and confirm with your PIN, pattern or fingerprint, knowing that scanning turns itself back on the next day.
2. Open the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page in the browser of the phone and download the GMS or the FOSS APK of the latest release, tapping Download if the browser asks "Download from this site?" before it saves the file.
3. Open the downloaded APK from the browser or from your file manager, and if Android says that your phone is not allowed to install unknown apps from this source, tap Settings, turn on Allow apps from this source, go back and tap Install.
4. If you paused Play Protect, turn its scanning back on from the Play Store, through your profile picture, Play Protect and Turn on, since the app does not need it off once it is installed.

Android restricts the accessibility service and the notification listener of apps installed this way, and [setting up the phone](setup.md) shows how to allow them.

## Install it from a computer with adb

Play Protect does not block the app when it is installed with adb, and Android does not restrict its accessibility service or its notification listener either, so this way needs a computer once and saves the extra steps on the phone.

1. Install the [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools), which include `adb`, and turn on [Developer options and USB debugging](https://developer.android.com/studio/debug/dev-options) on the phone, so the computer is allowed to talk to it.
2. Connect the phone with a USB cable, run `adb devices` on the computer, accept the "Allow USB debugging?" prompt on the phone and run `adb devices` again, which must now list the phone as `device`.
3. Download the GMS or the FOSS APK from the [Releases](https://github.com/danielealbano/android-remote-control-mcp/releases) page and install it with the command below, which also updates an app that is already installed.

```bash
adb install android-remote-control-mcp-<version>-gms-release.apk
```

## Build it from the sources

The build needs JDK 17, the Android SDK and NDK and a few more tools, which [CONTRIBUTING.md](../../CONTRIBUTING.md) lists in full, and `make install` installs the debug build on the phone or emulator connected with adb.

```bash
git clone https://github.com/danielealbano/android-remote-control-mcp.git
cd android-remote-control-mcp
make build
make install
```
