#!/usr/bin/env bash
# Records the sealbook commit the checked-in native library and bindings came
# from. Run by scripts/build-native.sh; commit the pin with them.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SEALBOOK="$(cd "$ROOT/../sealbook" && pwd)"
ACTUAL="$(git -C "$SEALBOOK" rev-parse HEAD)"

cat > "$ROOT/sealbook.pin" <<PIN
# The sealbook commit app/src/main/jniLibs and the generated uniffi Kotlin in
# app/src/main/java/uniffi were built from.
# Regenerate both and move this pin with: scripts/build-native.sh
$ACTUAL
PIN

echo "pinned sealbook at $ACTUAL"
if [[ -n "$(git -C "$SEALBOOK" status --porcelain)" ]]; then
  echo "warning: sealbook has uncommitted changes, so this pin does not describe them" >&2
fi
