#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

die() {
    echo "ERROR: $*" >&2
    exit 1
}

[ "$(uname -s)" = "Linux" ] ||
    die "This Gradle entry point is for Termux on Android ARM64 only."

[ "$(uname -m)" = "aarch64" ] ||
    die "Termux ARM64 is required (detected: $(uname -m))."

case "${PREFIX:-}" in
    /data/data/com.termux/files/usr) ;;
    *) die "Termux environment not detected (PREFIX=${PREFIX:-unset})." ;;
esac

AAPT2="$(command -v aapt2 || true)"
[ -n "$AAPT2" ] && [ -x "$AAPT2" ] ||
    die "Executable Termux aapt2 was not found in PATH."

echo "=== Verify Termux AAPT2 ==="
echo "AAPT2=$AAPT2"
"$AAPT2" version

command -v python3 >/dev/null 2>&1 ||
    die "python3 is required to verify the AAPT2 ELF architecture."

AAPT2_MACHINE="$(python3 - "$AAPT2" <<'PYELF'
import struct
import sys

with open(sys.argv[1], "rb") as stream:
    header = stream.read(20)

if len(header) < 20 or header[:4] != b"\x7fELF":
    print("NOT_ELF")
else:
    endian = "<" if header[5] == 1 else ">" if header[5] == 2 else None
    print(struct.unpack(endian + "H", header[18:20])[0] if endian else "UNKNOWN")
PYELF
)"

[ "$AAPT2_MACHINE" = "183" ] ||
    die "AAPT2 must be AArch64 ELF machine 183 (detected: $AAPT2_MACHINE)."

[ -x "$ROOT/gradlew" ] ||
    die "Repository Gradle wrapper is missing or not executable."

echo "AAPT2 architecture: AArch64 (183)"
echo "=== Execute repository Gradle wrapper ==="

exec "$ROOT/gradlew" \
    "-Pandroid.aapt2FromMavenOverride=$AAPT2" \
    "$@"
