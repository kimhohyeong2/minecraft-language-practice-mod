#!/bin/sh
# Copies the KotobaCraft jars into the matching PrismLauncher instances:
#   mod/versions/26.2/build/libs/kotobacraft-$version+mc26.2.jar -> instances/26.2/minecraft/mods/
#   mod/versions/26.3/build/libs/kotobacraft-$version+mc26.3.jar -> instances/26.3/minecraft/mods/
# Both instances are validated (Minecraft version + Fabric Loader) before either is touched.
# Usage: ./install-to-prism.sh [--dry-run]     (PRISM_INSTANCES=... overrides the instances folder)
set -eu
cd "$(dirname "$0")"
dry_run=0
case "${1:-}" in
    --dry-run|-n) dry_run=1 ;;
    "") ;;
    *) echo "usage: $0 [--dry-run]" >&2; exit 2 ;;
esac
modver=$(sed -n "s/^mod_version=//p" mod/gradle.properties)
instances="${PRISM_INSTANCES:-$HOME/Library/Application Support/PrismLauncher/instances}"
# Check both destinations before changing either instance.
for version in 26.2 26.3; do
    jar="kotobacraft-$modver+mc$version.jar"
    test -r "mod/versions/$version/build/libs/$jar" || { echo "Missing build: $jar (run ./gradlew :$version:build in mod/)" >&2; exit 1; }
    instance="$instances/$version"
    test -r "$instance/mmc-pack.json" || { echo "Missing Prism instance: $instance" >&2; exit 1; }
    python3 -c 'import json, sys
components = {c["uid"]: c.get("version") for c in json.load(open(sys.argv[1]))["components"]}
if components.get("net.minecraft") != sys.argv[2] or "net.fabricmc.fabric-loader" not in components:
    sys.exit("Expected a matching Fabric instance: " + sys.argv[1])' "$instance/mmc-pack.json" "$version"
    test -d "$instance/minecraft" || { echo "Missing game directory: $instance/minecraft" >&2; exit 1; }
    for existing in "$instance/minecraft/mods"/kotobacraft-*.jar; do
        if test -e "$existing" && test "$(basename "$existing")" != "$jar"; then
            echo "Remove the older KotobaCraft JAR before installing: $existing" >&2
            exit 1
        fi
    done
    found_api=0
    for api in "$instance/minecraft/mods"/fabric-api-*.jar; do test -e "$api" && found_api=1; done
    test "$found_api" = 1 || echo "Warning: no fabric-api-*.jar in $instance/minecraft/mods (KotobaCraft requires Fabric API)" >&2
done
for version in 26.2 26.3; do
    jar="kotobacraft-$modver+mc$version.jar"
    mods="$instances/$version/minecraft/mods"
    if test "$dry_run" = 1; then
        echo "Would install mod/versions/$version/build/libs/$jar -> $mods/$jar"
        continue
    fi
    mkdir -p "$mods"
    staged=$(mktemp "$mods/.kotobacraft.XXXXXX")
    trap 'rm -f "$staged"' EXIT HUP INT TERM
    cp "mod/versions/$version/build/libs/$jar" "$staged"
    mv -f "$staged" "$mods/$jar"
    trap - EXIT HUP INT TERM
    echo "Installed $mods/$jar"
done
echo "The speech engine starts automatically from $(pwd)/speech-engine when you join a world (or run speech-engine/run_server.sh)."
