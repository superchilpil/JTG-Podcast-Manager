#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/quickjs-ng-android"
VERSION="v0.19.0"
NDK="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/27.2.12479018}"
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"

if [[ ! -f "$TOOLCHAIN" ]]; then
  echo "Android NDK toolchain not found: $TOOLCHAIN" >&2
  exit 1
fi

rm -rf "$WORK"
git clone --depth 1 --branch "$VERSION" https://github.com/quickjs-ng/quickjs.git "$WORK/source"

for ABI in arm64-v8a x86_64; do
  BUILD="$WORK/build-$ABI"
  cmake -S "$WORK/source" -B "$BUILD" \
    -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM=android-26 \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_EXE_LINKER_FLAGS=-Wl,-z,max-page-size=16384 \
    -DQJS_BUILD_LIBC=ON \
    -DQJS_BUILD_EXAMPLES=OFF \
    -DQJS_BUILD_WERROR=OFF

  cmake --build "$BUILD" --target qjs_exe --parallel
  QJS="$(find "$BUILD" -type f -name qjs -perm -u+x -print -quit)"
  if [[ -z "$QJS" ]]; then
    echo "QuickJS executable was not produced for $ABI" >&2
    exit 1
  fi

  DEST="$ROOT/app/src/main/jniLibs/$ABI"
  mkdir -p "$DEST"
  install -m 0755 "$QJS" "$DEST/libqjs.so"
  # This is an Android-targeted ELF binary; it must not be executed on the Linux CI host.
  echo "Built QuickJS for $ABI: $DEST/libqjs.so"
done
