#!/bin/sh
# Run with a Linux host C compiler and ANDROID_NDK_HOME set.
set -eu
cd "$(dirname "$0")/../.."
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
src=app_pojavlauncher/src/main/jni
mkdir -p "$temp/android"
cp "${ANDROID_NDK_HOME:?}"/toolchains/llvm/prebuilt/*/sysroot/usr/include/jni.h "$temp/"
echo '#define __android_log_print(...) ((void)0)' > "$temp/android/log.h"
cc -std=gnu11 -include stdio.h -include stdbool.h -ffunction-sections -fdata-sections \
    -I"$temp" -I"$src" -I"$src/include" -I"$src/jvm_hooks" \
    -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer -no-pie \
    scripts/jni/clipboard_test.c "$src/input_bridge_v3.c" -Wl,--gc-sections -ldl -lm -o "$temp/check"
"$temp/check"
