#!/bin/sh
# Rebuild the optional Blood FX patch: Contents/mods/ViewpointSplitBloodFX/42/media/java/client/ViewpointSplitBloodFX.jar.
# Build the main jar first (tools/build.sh): this one compiles against its Router. Same path overrides as build.sh.
set -e
cd "$(dirname "$0")/.."
STEAM="${STEAM:-$HOME/Library/Application Support/Steam/steamapps}"
[ -d "$STEAM" ] || STEAM="$HOME/.steam/steam/steamapps"
PZ_JAVA="${PZ_JAVA:-$STEAM/common/ProjectZomboid/Project Zomboid.app/Contents/Java}"
[ -f "$PZ_JAVA/projectzomboid.jar" ] || PZ_JAVA="$STEAM/common/ProjectZomboid/projectzomboid"
ZB_JAR="${ZB_JAR:-$STEAM/workshop/content/108600/3619862853/mods/ZombieBuddy/libs/ZombieBuddy.jar}"
MAIN=Contents/mods/ViewpointSplit/42/media/java/client/ViewpointSplit.jar
OUT=Contents/mods/ViewpointSplitBloodFX/42/media/java/client/ViewpointSplitBloodFX.jar

rm -rf build && mkdir build
javac --release 17 -nowarn -cp "$ZB_JAR:$PZ_JAVA/projectzomboid.jar:$MAIN" -d build src-bloodfx/jp/vpsplitblood/*.java
(cd build && jar cf "../$OUT" .)
rm -rf build
echo "built $OUT"
