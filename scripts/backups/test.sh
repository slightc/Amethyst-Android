#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
src=app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/backup
javac -encoding UTF-8 -d "$temp" "$src/LevelData.java" "$src/WorldBackups.java" "$src/Snapshots.java" scripts/backups/WorldBackupsTest.java scripts/backups/SnapshotTest.java scripts/backups/AgentTest.java
java -cp "$temp" net.kdt.pojavlaunch.backup.WorldBackupsTest "$temp"
java -cp "$temp" net.kdt.pojavlaunch.backup.SnapshotTest "$temp"
if [ -n "${1:-}" ]; then
    java -Xverify:all "-javaagent:$1=$temp/mixed" -cp "$temp" AgentTest "$temp/mixed" fallback
    java -Xverify:all "-Xbootclasspath/a:$1" "-javaagent:$1=$temp/mixed" -cp "$temp" AgentTest "$temp/mixed" isolated
fi
