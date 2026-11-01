#!/usr/bin/env bash
# Rebuilds the native library and the uniffi Kotlin bindings from the sibling
# sealbook checkout, and records which commit they came from.
#
# The .so files and the generated Kotlin are checked in, so this is the only
# step that ties them to a sealbook commit: run it whenever that checkout moves
# and commit the result together with sealbook.pin.
#
# SKIP_PIN_UPDATE=1 rebuilds without moving the pin, which is how
# scripts/verify-native.sh checks the committed files.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SEALBOOK="$(cd "$ROOT/../sealbook" 2>/dev/null && pwd)" || {
  echo "sealbook is not checked out beside this repo" >&2
  exit 1
}

: "${ANDROID_NDK_HOME:=$HOME/Library/Android/sdk/ndk/30.0.16248370}"
export ANDROID_NDK_HOME
[[ -d "$ANDROID_NDK_HOME" ]] || {
  echo "ANDROID_NDK_HOME is not a directory: $ANDROID_NDK_HOME" >&2
  exit 1
}
export PATH="$HOME/.cargo/bin:$PATH"

JNI="$ROOT/app/src/main/jniLibs"
KOTLIN="$ROOT/app/src/main/java"

# Bindings come from a host build of the cdylib: uniffi-bindgen reads the
# library's own metadata, so the namespaces it emits are exactly the ones the
# .so carries. sealbook-core's namespace reaches it through the
# uniffi_reexport_scaffolding! call in sealbook-android.
# Both run from the sealbook checkout: uniffi-bindgen and cargo-ndk each shell
# out to `cargo metadata`, which reads the working directory, not --manifest-path.
cd "$SEALBOOK"
cargo build -p sealbook-android --lib
LIB="$SEALBOOK/target/debug/libsealbook_android.dylib"
[[ -f "$LIB" ]] || LIB="$SEALBOOK/target/debug/libsealbook_android.so"
cargo run -p sealbook-android --bin uniffi-bindgen -- \
  generate --library "$LIB" --language kotlin --out-dir "$KOTLIN" --no-format

# cargo-ndk skips the copy when the destination is newer, which a git checkout
# makes it, so the old libraries go first.
rm -f "$JNI"/*/libsealbook_android.so
cargo ndk -t arm64-v8a -t x86_64 -o "$JNI" build --release -p sealbook-android

[[ "${SKIP_PIN_UPDATE:-0}" == "1" ]] || bash "$ROOT/scripts/update-sealbook-pin.sh"
