#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VARIANT="${TEST_VARIANT:-foss}"
TEST_CLASS="${TEST_CLASS:-com.danielealbano.androidremotecontrolmcp.services.storage.FileOperationProviderTest}"

case "$VARIANT" in
    foss) TASK="testFossDebugUnitTest" ;;
    gms)  TASK="testGmsDebugUnitTest" ;;
    *) echo "ERROR: TEST_VARIANT must be foss or gms." >&2; exit 2 ;;
esac

"$ROOT/scripts/termux-arm64-prepare.sh"

AAPT2="$(command -v aapt2)"
cd "$ROOT"

echo
echo "=== Running $TASK ==="
echo "Test filter: $TEST_CLASS"

./gradlew \
  -Pandroid.aapt2FromMavenOverride="$AAPT2" \
  ":app:$TASK" \
  --tests "$TEST_CLASS" \
  --console=plain
