#!/usr/bin/env bash
# Checks that an older release reads what this tree's core writes.
#
# Usage: scripts/check-older-reader.sh [TAG]
#
# TAG defaults to the newest release tag. The release is checked out into a
# temporary worktree, ReaderDumpTest.kt is copied in, and its readers dump their
# view of every payload in core's write tables. This tree then reads the same
# payloads and fails on any field the older view has that reads differently,
# skipping the differences listed for TAG in scripts/older-reader-accepted.txt.
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
tag="${1:-$(git -C "$here" tag --sort=-v:refname | head -n 1)}"
fixtures="$(cd "$here/../sealbook/crates/sealbook-protocol/fixtures" && pwd)"
test_file="app/src/test/java/com/sealbook/app/ReaderDumpTest.kt"
work="$(mktemp -d)"
sealbook="$(cd "$here/../sealbook" && pwd)"
cleanup() {
  git -C "$here" worktree remove --force "$work/older" >/dev/null 2>&1 || true
  git -C "$sealbook" worktree remove --force "$work/sealbook" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT

git -C "$here" worktree add --detach "$work/older" "$tag" >/dev/null
cp "$here/local.properties" "$work/older/"
cp "$here/$test_file" "$work/older/$test_file"

# A release with a sealbook pin reads through core, so its JVM tests need the
# host library built from the pinned commit, which its build finds at ../sealbook.
if [[ -f "$work/older/sealbook.pin" ]]; then
  pin="$(grep -v '^[[:space:]]*#' "$work/older/sealbook.pin" | tr -d '[:space:]')"
  git -C "$sealbook" worktree add --detach "$work/sealbook" "$pin" >/dev/null
  (cd "$work/sealbook" && cargo build -q -p sealbook-android --lib)
fi

run() {
  (cd "$1" && ./gradlew -q cleanTestDebugUnitTest testDebugUnitTest \
    --tests com.sealbook.app.ReaderDumpTest >/dev/null 2>&1)
}

READER_DUMP="$work/older.json" SEALBOOK_FIXTURES="$fixtures" run "$work/older"
echo "older reader: $tag"
status=0
READER_DUMP_OLDER="$work/older.json" READER_DUMP_REPORT="$work/report.txt" \
  READER_DUMP_RELEASE="$tag" READER_DUMP_ACCEPTED="$here/scripts/older-reader-accepted.txt" \
  SEALBOOK_FIXTURES="$fixtures" run "$here" || status=$?
if [[ -f "$work/report.txt" ]]; then
  cat "$work/report.txt"
else
  echo "the reader dump did not run in this tree" >&2
  status=1
fi
exit "$status"
