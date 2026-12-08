#!/bin/sh
# Rebuild Contents/mods/ViewpointSplit/42/media/java/client/ViewpointSplit.jar. Needs a JDK (25+, the game's classes are Java 25) and the game + ZombieBuddy installed via Steam.
# Override paths with PZ_JAVA (folder holding projectzomboid.jar) and ZB_JAR if yours differ.
set -e
cd "$(dirname "$0")/.."
STEAM="${STEAM:-$HOME/Library/Application Support/Steam/steamapps}"
[ -d "$STEAM" ] || STEAM="$HOME/.steam/steam/steamapps"
PZ_JAVA="${PZ_JAVA:-$STEAM/common/ProjectZomboid/Project Zomboid.app/Contents/Java}"
[ -f "$PZ_JAVA/projectzomboid.jar" ] || PZ_JAVA="$STEAM/common/ProjectZomboid/projectzomboid"
ZB_JAR="${ZB_JAR:-$STEAM/workshop/content/108600/3619862853/mods/ZombieBuddy/libs/ZombieBuddy.jar}"
# Viewpoint is on the compile classpath only (not bundled): the generated patches name their hook class as a class
# literal (viewpoint.Hooks.class) so a patch can tell player 1's copy from hers (docs/REBUILD.md L15).
VP_JAR="${VP_JAR:-$STEAM/workshop/content/108600/3809306528/mods/Viewpoint/42/media/java/client/Viewpoint.jar}"

python3 tools/gen_patches.py
rm -rf build && mkdir build
javac --release 17 -nowarn -cp "$ZB_JAR:$PZ_JAVA/projectzomboid.jar:$VP_JAR" -d build $(find src/jp/viewpointsplit -name "*.java")
(cd build && jar cf ../Contents/mods/ViewpointSplit/42/media/java/client/ViewpointSplit.jar .)
rm -rf build
echo "built Contents/mods/ViewpointSplit/42/media/java/client/ViewpointSplit.jar"
