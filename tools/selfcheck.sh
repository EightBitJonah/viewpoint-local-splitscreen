#!/bin/sh
# Offline check of the second-copy bytecode rewrites against the installed Viewpoint.jar. No game needed.
set -e
cd "$(dirname "$0")/.."
STEAM="${STEAM:-$HOME/Library/Application Support/Steam/steamapps}"
[ -d "$STEAM" ] || STEAM="$HOME/.steam/steam/steamapps"
PZ_JAVA="${PZ_JAVA:-$STEAM/common/ProjectZomboid/Project Zomboid.app/Contents/Java}"
[ -f "$PZ_JAVA/projectzomboid.jar" ] || PZ_JAVA="$STEAM/common/ProjectZomboid/projectzomboid"
ZB_JAR="${ZB_JAR:-$STEAM/workshop/content/108600/3619862853/mods/ZombieBuddy/libs/ZombieBuddy.jar}"
VP_JAR="${VP_JAR:-$STEAM/workshop/content/108600/3809306528/mods/Viewpoint/42/media/java/client/Viewpoint.jar}"
CP="$ZB_JAR:$PZ_JAVA/projectzomboid.jar:$PZ_JAVA"
# Viewpoint add-on jars (other Java mods built against Viewpoint) to check as second copies: all of them in the workshop by default.
ADDON_JARS="${ADDON_JARS:-$(find "$STEAM/workshop/content/108600" -name '*.jar' -path '*/media/java/*' ! -name Viewpoint.jar ! -name ZombieBuddy.jar 2>/dev/null | tr '\n' ' ')}"
rm -rf build-check && mkdir build-check
javac --release 17 -nowarn -cp "$CP" -d build-check src/jp/viewpointsplit/Router.java src/jp/viewpointsplit/SecondLoader.java src/jp/viewpointsplit/SharedAccess.java tools/SelfCheck.java tools/AddonCheck.java tools/ShareCheck.java
java -Djava.awt.headless=true -cp "build-check:$CP" jp.viewpointsplit.SelfCheck "$VP_JAR"
status=$?
if [ $status -eq 0 ] && [ -n "$ADDON_JARS" ]; then
    # Jars that never name viewpoint.* (or a copied add-on) stay shared and print SHARED; only BAD lines are failures.
    java -Djava.awt.headless=true -cp "build-check:$CP:$VP_JAR:$(echo $ADDON_JARS | tr ' ' ':')" jp.viewpointsplit.AddonCheck "$VP_JAR" $ADDON_JARS | grep -v '^SHARED' || true
fi
if [ $status -eq 0 ]; then
    # The shared model packs: the game's own check over Viewpoint and the add-ons, then every rewritten call site bound.
    out=$(java -Djava.awt.headless=true -cp "build-check:$CP" jp.viewpointsplit.ShareCheck "$VP_JAR" $ADDON_JARS) || status=1
    printf '%s\n' "$out" | grep -v '^\[ViewpointSplit\] second copy' || true
fi
rm -rf build-check
exit $status
