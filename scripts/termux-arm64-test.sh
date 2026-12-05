#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VARIANT="${TEST_VARIANT:-foss}"
TEST_CLASS="${TEST_CLASS:-com.danielealbano.androidremotecontrolmcp.services.storage.FileOperationProviderTest}"

LOG_DIR="${ARCMCP_LOG_DIR:-$HOME/.local/state/arcmcp/reports}"
mkdir -p "$LOG_DIR"
LOG="$(mktemp "$LOG_DIR/termux-arm64-${VARIANT}-$(date +%Y%m%d_%H%M%S)-XXXXXX")"

exec > >(tee -a "$LOG") 2>&1

finish() {
    rc=$?
    trap - EXIT
    echo
    echo "=== FINAL RESULT ==="
    echo "EXIT_CODE=$rc"
    echo "LOG_FILE=$LOG"
    exit "$rc"
}
trap finish EXIT

echo "LOG_FILE=$LOG"

case "$VARIANT" in
    foss) TASK="testFossDebugUnitTest" ;;
    gms)  TASK="testGmsDebugUnitTest" ;;
    *) echo "ERROR: TEST_VARIANT must be foss or gms." >&2; exit 2 ;;
esac

"$ROOT/scripts/termux-arm64-prepare.sh"

cd "$ROOT"

echo
echo "=== Running $TASK ==="
echo "Test filter: $TEST_CLASS"

"$ROOT/scripts/termux-arm64-gradle.sh" \
  ":app:$TASK" \
  --tests "$TEST_CLASS" \
  --stacktrace \
  --console=plain
