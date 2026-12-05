#!/bin/sh
# Builds both jars and stages dist/KotobaCraft-<version>.zip (installers + speech engine source + mods/).
set -eu
cd "$(dirname "$0")/.."
version=$(sed -n 's/^mod_version=//p' mod/gradle.properties)
(cd mod && ./gradlew :26.2:build :26.3:build -q)
stage="dist/KotobaCraft-$version"
rm -rf "$stage" "$stage.zip"
mkdir -p "$stage/mods" "$stage/speech-engine" "$stage/scripts"
cp mod/versions/26.2/build/libs/kotobacraft-"$version"+mc26.2.jar mod/versions/26.3/build/libs/kotobacraft-"$version"+mc26.3.jar "$stage/mods/"
cp -R speech-engine/src speech-engine/pyproject.toml speech-engine/run_server.sh "$stage/speech-engine/"
find "$stage" -name __pycache__ -type d -prune -exec rm -rf {} +
find "$stage" -name '*.egg-info' -type d -prune -exec rm -rf {} +
cp install-mac.command install-windows.bat README.md "$stage/"
cp scripts/install-windows.ps1 "$stage/scripts/"
(cd dist && zip -qr "KotobaCraft-$version.zip" "KotobaCraft-$version")
echo "dist/KotobaCraft-$version.zip"
