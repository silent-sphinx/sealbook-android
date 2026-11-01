#!/usr/bin/env bash
# Fails unless the checked-in uniffi Kotlin is what the pinned sealbook commit
# generates, and the checked-in native libraries are stamped with that commit.
#
# The libraries are not compared byte for byte: a build embeds host paths and
# the toolchain, so a Linux CI build never matches one made on a Mac. The stamp
# comes from sealbook-android's build script and ends in -dirty when the tree
# it was built from had uncommitted changes.
#
# Requires the sibling sealbook checkout to be at the pinned commit.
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
git checkout -- app/src/main/jniLibs
if ! git diff --exit-code --stat -- app/src/main/java/uniffi; then
  echo "the checked-in uniffi Kotlin does not match a build of $PINNED" >&2
  echo "run scripts/build-native.sh and commit the result with the pin" >&2
  exit 1
fi

for lib in app/src/main/jniLibs/*/libsealbook_android.so; do
  if ! LC_ALL=C grep -aoE "${PINNED}(-dirty)?" "$lib" | grep -qx "$PINNED"; then
    echo "$lib is not stamped with a clean build of $PINNED" >&2
    echo "run scripts/build-native.sh from a clean sealbook and commit the result" >&2
    exit 1
  fi
done
echo "native files match the pinned sealbook commit $PINNED"
