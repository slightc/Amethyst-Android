#!/bin/sh
# Pass the absolute path of the built snapshot-agent.jar. Test sources never enter the APK.
set -eu
agent=${1:?path to snapshot-agent.jar}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
echo 'package net.minecraft; public class class_2794 { public void method_12102(Object a,Object b,Object c){} }' > "$work/class_2794.java"
echo 'package net.minecraft; public class class_631 { public Object method_16020(int x,int z){ return x<0 ? null : this; } }' > "$work/class_631.java"
echo 'package net.minecraft; public class class_846 { public int method_34845(){return 7;} }' > "$work/class_846.java"
javac --release 17 -d "$work" "$(dirname "$0")/ChunkMonitorTest.java" "$work"/*.java
java -Xverify:all "-Xbootclasspath/a:$agent" "-javaagent:$agent" "-Damethyst.chunks.path=$work/page" -cp "$work" net.minecraft.server.ChunkMonitorTest
