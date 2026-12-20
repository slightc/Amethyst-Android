#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
src=app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/backup
javac -encoding UTF-8 -d "$temp" "$src/LevelData.java" "$src/WorldBackups.java" scripts/backups/WorldBackupsTest.java
java -cp "$temp" net.kdt.pojavlaunch.backup.WorldBackupsTest "$temp"
