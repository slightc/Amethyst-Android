#!/usr/bin/env bash
# Linux, JDK 25, binutils, unzip and a C compiler. Use a trusted Controlify release.
# Exercise eager Java symbol binding only. No SDL function or Android device is tested.
set -euo pipefail
apk=${1:?Pass an Amethyst arm64 APK and a Controlify jar}
mod=${2:?Missing Controlify jar}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -p "$apk" lib/arm64-v8a/libSDL3.so > "$tmp/android.so"
unzip -p "$apk" lib/arm64-v8a/libamethyst_controlify.so > "$tmp/bridge.so"
readelf -d "$tmp/bridge.so" | grep -F 'Shared library: [libSDL3.so]'
nm -D --defined-only "$tmp/android.so" "$tmp/bridge.so" | awk '{
    sub(/@.*/, "", $NF)
    if ($NF ~ /^SDL_[A-Za-z0-9_]+$/ && !seen[$NF]++) print "void " $NF "(void) {}"
}' > "$tmp/exports.c"
grep -q 'SDL_GetGamepads(' "$tmp/exports.c"
cc -shared -fPIC "$tmp/exports.c" -o "$tmp/mirror.so"
for component in sdl-api sdl-backend-ffm; do
    unzip -p "$mod" "META-INF/embeddedJars/$component-*.jar" > "$tmp/$component.jar"
done
cat > "$tmp/Probe.java" <<'JAVA'
import dev.isxander.sdl.ffm.SdlFfmLoader;
class Probe {
    public static void main(String[] args) {
        var sdl = new SdlFfmLoader().create();
        System.out.println("Bound " + sdl.gamepad().getClass().getName());
    }
}
JAVA
java --enable-native-access=ALL-UNNAMED -Ddev.isxander.sdl.library="$tmp/mirror.so" \
    -cp "$tmp/*" "$tmp/Probe.java"
