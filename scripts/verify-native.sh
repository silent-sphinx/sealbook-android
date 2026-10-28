#!/usr/bin/env bash
# Fails unless the checked-in native library and uniffi Kotlin are what the
# pinned sealbook commit builds.
#
# Requires the sibling sealbook checkout to be at the pinned commit. Rebuilds
# without moving the pin and fails on any difference in the generated files.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SEALBOOK="$(cd "$ROOT/../sealbook" 2>/dev/null && pwd)" || {
  echo "sealbook is not checked out beside this repo" >&2
  exit 1
}

PINNED="$(grep -v '^[[:space:]]*#' "$ROOT/sealbook.pin" | tr -d '[:space:]' | head -c 40)"
ACTUAL="$(git -C "$SEALBOOK" rev-parse HEAD)"
if [[ "$PINNED" != "$ACTUAL" ]]; then
  echo "sealbook checkout does not match the pin:" >&2
  echo "  pinned: $PINNED" >&2
  echo "  actual: $ACTUAL" >&2
  exit 1
fi

SKIP_PIN_UPDATE=1 bash "$ROOT/scripts/build-native.sh"

cd "$ROOT"
if ! git diff --exit-code --stat -- app/src/main/jniLibs app/src/main/java/uniffi; then
  echo "the checked-in native files do not match a build of $PINNED" >&2
  echo "run scripts/build-native.sh and commit the result with the pin" >&2
  exit 1
fi
echo "native files match a build of $PINNED"
