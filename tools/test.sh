#!/bin/sh
# Offline tests of ViewpointSplit's fixes: no game, no clicking. Runs every test in tools/tests/java (on the game's own
# Java, against the real ViewpointSplit, Viewpoint, ZombieBuddy and game jars) and the Lua tests, prints PASS/FAIL per
# check, exits 1 if any failed. Run after every fix and before every release: sh tools/test.sh
# Builds the jar first (tools/build.sh) unless NOBUILD=1, so it always tests the code as it is now.
# docs/TESTING.md: what each test covers and how a new fix gets its test.
set -e
cd "$(dirname "$0")/.."
STEAM="${STEAM:-$HOME/.local/share/Steam/steamapps}"
WS="$STEAM/workshop/content/108600"
PZ="$STEAM/common/ProjectZomboid/projectzomboid"
JAVA="${JAVA:-$PZ/jre64/bin/java}"
JAVAC="${JAVAC:-$HOME/.local/jdk/bin/javac}"
ZB="$WS/3619862853/mods/ZombieBuddy/libs/ZombieBuddy.jar"
VP="$WS/3809306528/mods/Viewpoint/42/media/java/client/Viewpoint.jar"
ALIFE_UI2="$(ls -d "$WS"/3803984183/mods/ProjectALifeNPCs/*/media/lua/client/ProjectALife/UI2 2>/dev/null | tail -1)"
MOD=Contents/mods/ViewpointSplit/42
VPS="$MOD/media/java/client/ViewpointSplit.jar"

[ "$NOBUILD" = 1 ] || sh tools/build.sh >/dev/null
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
CP="$VPS:$ZB:$PZ/projectzomboid.jar"
"$JAVAC" --release 17 -nowarn -cp "$CP:$VP" -d "$OUT" tools/tests/java/*.java

bad=0
run() { if "$@"; then :; else bad=1; fi; }
# Viewpoint is NOT on this class path: ViewCycleTest loads it in a loader of its own, as player 2's copy is
run "$JAVA" -cp "$OUT:$CP" RewriteTest "$VP"
run "$JAVA" -cp "$OUT:$CP" PatchOrderTest "$VPS" "$VP"
run "$JAVA" -cp "$OUT:$CP" ViewCycleTest "$VP" "$PZ/projectzomboid.jar"
run "$JAVA" -cp "$OUT:$CP" LookBlocksTest
run "$JAVA" -XX:+UseG1GC -cp "$OUT:$CP" RulesTest
run "$JAVA" -cp "$OUT:$CP" MixedTest "$VP" "$PZ/projectzomboid.jar"
if [ -n "$ALIFE_UI2" ]; then
    lua5.4 tools/tests/alife_talk2.lua "$ALIFE_UI2" "$MOD/media/lua/client/ViewpointSplit_ALifeCompat.lua" > "$OUT/talk2.txt" 2>&1 || bad=1
    sed 's/^/a-life talk2: /' "$OUT/talk2.txt"
else
    echo "a-life talk2: SKIP (A-Life not installed)"
fi
if [ $bad = 0 ]; then echo "ALL TESTS PASS"; else echo "TESTS FAILED"; exit 1; fi
