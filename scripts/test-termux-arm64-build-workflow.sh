#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

fail() {
    echo "FAIL: $*" >&2
    exit 1
}

contains() {
    grep -Fq -- "$2" "$1" || fail "$1 is missing expected content: $2"
}

WRAPPER="scripts/termux-arm64-gradle.sh"
RUNNER="scripts/termux-arm64-test.sh"
GUIDE="docs/development/TERMUX-ARM64-BUILD.md"

[ -x "$WRAPPER" ] || fail "Termux Gradle wrapper is not executable."
[ -f "$RUNNER" ] || fail "Termux test runner is missing."

contains "$WRAPPER" 'uname -m'
contains "$WRAPPER" 'aarch64'
contains "$WRAPPER" 'com.termux/files/usr'
contains "$WRAPPER" '"$AAPT2" version'
contains "$WRAPPER" 'AAPT2_MACHINE'
contains "$WRAPPER" '183'
contains "$WRAPPER" '-Pandroid.aapt2FromMavenOverride=$AAPT2'
contains "$WRAPPER" 'exec "$ROOT/gradlew"'

contains "$RUNNER" 'scripts/termux-arm64-prepare.sh'
contains "$RUNNER" 'scripts/termux-arm64-gradle.sh'
contains "$RUNNER" '--stacktrace'
contains "$RUNNER" 'LOG_FILE=$LOG'

if grep -Fq -- 'aapt2FromMavenOverride' "$RUNNER"; then
    fail "Test runner must not inject a second AAPT2 override."
fi

contains "CLAUDE.md" 'Termux ARM64 Gradle entry point'
contains "CLAUDE.md" 'Desktop Linux, macOS, and Windows'
contains "$GUIDE" 'Central Gradle Entry Point'
contains "$GUIDE" 'Desktop workflows remain unchanged'

# Desktop Makefile must keep its normal Gradle entry point.
contains "Makefile" 'GRADLE := ./gradlew'
if grep -Fq -- 'termux-arm64-gradle.sh' Makefile; then
    fail "Desktop Makefile must not use the Termux wrapper."
fi

bash -n "$WRAPPER" "$RUNNER" "$0" ||
    fail "Bash syntax validation failed."

echo "PASS: Termux ARM64 build workflow static regression checks"
