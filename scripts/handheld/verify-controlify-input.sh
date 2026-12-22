#!/usr/bin/env bash
# Linux, JDK 25. Pass a trusted Controlify 4.x jar and a Linux SDL 3.4.x .so.
# Uses real FFM calls against SDL's virtual joystick backend, without Minecraft.
set -euo pipefail
mod=${1:?Missing Controlify jar}
sdl=${2:?Missing Linux libSDL3.so.0}
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp "$sdl" "$tmp/libSDL3.so.0"
cc -Wall -Wextra -Werror -std=c11 -fPIC -shared -Wl,-z,defs,-rpath,'$ORIGIN' \
    "$here/../../app_pojavlauncher/src/main/jni/controlify_sdl.c" "$tmp/libSDL3.so.0" \
    -o "$tmp/libamethyst_controlify.so"
for component in sdl-api sdl-backend-ffm; do
    unzip -p "$mod" "META-INF/embeddedJars/$component-*.jar" > "$tmp/$component.jar"
done
SDL_AUDIODRIVER=dummy SDL_VIDEODRIVER=dummy java -ea --enable-native-access=ALL-UNNAMED \
    -Ddev.isxander.sdl.library="$tmp/libamethyst_controlify.so" -cp "$tmp/*" "$here/ControllerProbe.java"
