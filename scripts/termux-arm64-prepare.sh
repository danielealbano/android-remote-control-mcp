#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/android-sdk}}"
BT36="$SDK/build-tools/36.0.0"
BT34="$SDK/build-tools/34.0.4"
AIDL36="$BT36/aidl"
AIDL34="$BT34/aidl"
BACKUP="$BT36/aidl.x86_64.backup"
JDK17="${JAVA_17_HOME:-${PREFIX:-/data/data/com.termux/files/usr}/lib/jvm/java-17-openjdk}"
NGROK="$ROOT/vendor/ngrok-java"
JAVA_JAR="$NGROK/ngrok-java/target/ngrok-java-1.2.0-SNAPSHOT.jar"
NATIVE_JAR="$NGROK/ngrok-java-native/target/ngrok-java-native-classes.jar"

die() {
    echo "ERROR: $*" >&2
    exit 1
}

elf_machine() {
    python3 - "$1" <<'PY'
import struct
import sys

with open(sys.argv[1], "rb") as f:
    header = f.read(20)

if header[:4] != b"\x7fELF":
    print("NOT_ELF")
    raise SystemExit(0)

print(struct.unpack("<H", header[18:20])[0])
PY
}

echo "=== Termux ARM64 preparation ==="

[ "$(uname -m)" = "aarch64" ] ||
    die "This script currently supports Termux aarch64 only."

command -v python3 >/dev/null 2>&1 || die "python3 is required."
command -v mvn >/dev/null 2>&1 || die "Maven is not installed."
command -v jar >/dev/null 2>&1 || die "Java jar tool is not available."

[ -x "$JDK17/bin/java" ] || die "JDK 17 not found at $JDK17"
[ -x "$JDK17/bin/javac" ] || die "JDK 17 javac not found."
[ -f "$NGROK/toolchains.xml" ] || die "ngrok Maven toolchains.xml missing."
[ -d "$NGROK/ngrok-java-native" ] || die "ngrok submodule is missing."

echo "JDK 17: $JDK17"
echo "Android SDK: $SDK"

echo
echo "=== Verify AIDL workaround ==="

[ -x "$AIDL34" ] || die "ARM64 AIDL 34.0.4 is missing."

AIDL34_MACHINE="$(elf_machine "$AIDL34")"
[ "$AIDL34_MACHINE" = "183" ] ||
    die "AIDL 34.0.4 is not AArch64 (ELF machine: $AIDL34_MACHINE)."

if [ -L "$AIDL36" ]; then
    CURRENT_TARGET="$(readlink -f "$AIDL36")"
    EXPECTED_TARGET="$(readlink -f "$AIDL34")"
    [ "$CURRENT_TARGET" = "$EXPECTED_TARGET" ] ||
        die "AIDL symlink points to an unexpected target: $CURRENT_TARGET"
    [ -f "$BACKUP" ] ||
        die "AIDL symlink exists but original backup is missing."
elif [ -f "$AIDL36" ]; then
    CURRENT_MACHINE="$(elf_machine "$AIDL36")"

    if [ "$CURRENT_MACHINE" = "183" ]; then
        echo "Build Tools 36.0.0 AIDL is already ARM64; no change needed."
    elif [ "$CURRENT_MACHINE" = "62" ]; then
        [ ! -e "$BACKUP" ] ||
            die "Backup already exists; refusing to overwrite it."

        echo "Backing up original x86-64 AIDL..."
        mv "$AIDL36" "$BACKUP"

        if ! ln -s "$AIDL34" "$AIDL36"; then
            echo "ERROR: Failed to create ARM64 AIDL symlink." >&2
            echo "Attempting to restore the original AIDL..." >&2

            if mv "$BACKUP" "$AIDL36"; then
                echo "Original AIDL restored successfully." >&2
            else
                echo "CRITICAL: Automatic AIDL restoration failed." >&2
                echo "Original backup remains at: $BACKUP" >&2
            fi

            die "AIDL workaround setup failed."
        fi
    else
        die "Unexpected AIDL binary architecture: $CURRENT_MACHINE"
    fi
else
    die "Build Tools 36.0.0 AIDL is missing."
fi

"$AIDL36" --help >/dev/null 2>&1 ||
    die "ARM64 AIDL execution check failed."

echo "AIDL check: PASS"

echo
echo "=== Verify AAPT2 ==="

AAPT2="$(command -v aapt2 || true)"
[ -n "$AAPT2" ] || die "Termux aapt2 is not installed."

AAPT2_MACHINE="$(elf_machine "$AAPT2")"
[ "$AAPT2_MACHINE" = "183" ] ||
    die "AAPT2 is not AArch64 (ELF machine: $AAPT2_MACHINE)."

echo "AAPT2: $AAPT2"

echo
echo "=== Verify or build ngrok Java artifacts ==="

if [ ! -s "$JAVA_JAR" ] || [ ! -s "$NATIVE_JAR" ]; then
    echo "One or more JARs are missing. Running Java-only Maven steps."

    cd "$NGROK"

    if [ ! -d ngrok-java-native/target/classes ]; then
        JAVA_HOME="$JDK17" \
        JAVA_11_HOME="$JDK17" \
        JAVA_17_HOME="$JDK17" \
        mvn compile \
          -pl ngrok-java-native \
          --also-make \
          --global-toolchains toolchains.xml \
          -q
    fi

    if [ ! -s "$JAVA_JAR" ]; then
        JAVA_HOME="$JDK17" \
        JAVA_11_HOME="$JDK17" \
        JAVA_17_HOME="$JDK17" \
        mvn package \
          -pl ngrok-java \
          -DskipTests \
          --global-toolchains toolchains.xml \
          -q
    fi

    if [ ! -s "$NATIVE_JAR" ]; then
        CLASSES="$NGROK/ngrok-java-native/target/classes"
        [ -d "$CLASSES/com" ] ||
            die "Native module Java classes are missing."

        (
            cd "$CLASSES"
            jar cf "$NATIVE_JAR" com/
        )
    fi
fi

[ -s "$JAVA_JAR" ] || die "ngrok Java JAR was not generated."
[ -s "$NATIVE_JAR" ] || die "ngrok native classes JAR was not generated."

echo "Java JAR: $JAVA_JAR"
echo "Native classes JAR: $NATIVE_JAR"

echo
echo "Preparation: PASS"
