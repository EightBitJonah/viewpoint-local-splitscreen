#!/bin/bash
# Every offline check of the mod against a Viewpoint.jar, in one run. No game needed. JDK 25+ and luac5.4.
#   tools/check.sh                      against the installed Viewpoint
#   VP_JAR=/path/Viewpoint.jar tools/check.sh
#   REGEN=1 tools/check.sh              also rewrite tools/hook_sigs.txt and hook_bodies.txt from that jar (otherwise it only compares)
# Each check prints its own lines; the summary at the end says which failed. Exit 1 if any did.
cd "$(dirname "$0")/.."
STEAM="${STEAM:-$HOME/Library/Application Support/Steam/steamapps}"
[ -d "$STEAM" ] || STEAM="$HOME/.steam/steam/steamapps"
PZ_JAVA="${PZ_JAVA:-$STEAM/common/ProjectZomboid/Project Zomboid.app/Contents/Java}"
[ -f "$PZ_JAVA/projectzomboid.jar" ] || PZ_JAVA="$STEAM/common/ProjectZomboid/projectzomboid"
WORKSHOP="$STEAM/workshop/content/108600"
ZB_JAR="${ZB_JAR:-$WORKSHOP/3619862853/mods/ZombieBuddy/libs/ZombieBuddy.jar}"
VP_JAR="${VP_JAR:-$WORKSHOP/3809306528/mods/Viewpoint/42/media/java/client/Viewpoint.jar}"
VP_MOD="$(cd "$(dirname "$VP_JAR")/../../../.." && pwd)" # the Viewpoint mod folder that holds this jar
LUA="${PZ_LUA:-$PZ_JAVA/media/lua}"
OUR_JAR="${OUR_JAR:-Contents/mods/ViewpointSplit/42/media/java/client/ViewpointSplit.jar}" # OUR_JAR=<jar>: check a build that is not installed
# other mods' Java (not Viewpoint, ZombieBuddy, or this item, installed or subscribed)
MOD_JARS=$(find "$WORKSHOP" -name '*.jar' -path '*/media/java/*' ! -name Viewpoint.jar ! -name ZombieBuddy.jar ! -name 'ViewpointSplit*.jar' 2>/dev/null | tr '\n' ' ')
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

echo "checking against $VP_JAR"
results=()
run() { # name, command...
    local name=$1; shift
    echo; echo "=== $name"
    if "$@"; then results+=("ok    $name"); else results+=("FAIL  $name"); fi
}

sigs=tools/hook_sigs.txt
[ -n "$REGEN" ] || { cp tools/hook_sigs.txt "$TMP/hook_sigs.txt"; cp tools/hook_bodies.txt "$TMP/" 2>/dev/null; sigs="$TMP/hook_sigs.txt"; }
run "hooks: every Viewpoint hook has a routing decision, every patch target exists and is unchanged inside" java tools/GenSigs.java "$VP_JAR" "$sigs" tools/gen_patches.py src/jp/viewpointsplit
run "shared classes: what player 2's copy can and cannot reach" java tools/ShareSet.java "$VP_JAR" src/jp/viewpointsplit/copy/ShareSets.java src/jp/viewpointsplit/copy/Rewrite.java ${REGEN:+--write} $MOD_JARS
run "rewrites, add-on copies and shared-pack call sites (selfcheck.sh)" env VP_JAR="$VP_JAR" sh tools/selfcheck.sh
java tools/LuaJavaGlobals.java "$PZ_JAVA/projectzomboid.jar" "$ZB_JAR" "$VP_JAR" "$OUR_JAR" > "$TMP/java.txt"
java tools/LuaJavaGlobals.java "$PZ_JAVA/projectzomboid.jar" $MOD_JARS | comm -23 - <(java tools/LuaJavaGlobals.java "$PZ_JAVA/projectzomboid.jar") > "$TMP/modjava.txt"
mkdir -p "$TMP/invcopy"
run "lua: player 2's copy of Viewpoint's inventory screen builds" lua5.4 tools/inv_copy.lua \
    "$VP_MOD/42/media/lua/client" Contents/mods/ViewpointSplit/42/media/lua/client/ViewpointSplit_Inventory.lua "$TMP/invcopy"
run "lua: every global our Lua reads exists" python3 tools/lua_audit.py --java "$TMP/java.txt" --java-mods "$TMP/modjava.txt" \
    --extra tools/lua_globals_extra.txt --known "$LUA" "$VP_MOD" --mods "$WORKSHOP" --check Contents/mods/ViewpointSplit "$TMP/invcopy"

# Player 2's copy calls some of Viewpoint's Lua under her own name (copy.Rewrite.LUA_PER_PLAYER, e.g. ViewpointInventory2.open).
# Our Lua provides them, either written out or as a runtime copy of Viewpoint's own files with the globals renamed
# (ViewpointSplit_Inventory.lua). So: Viewpoint's Lua must still define each original (a rename there breaks her copy),
# and our Lua must define the renamed one or at least name its global (then only the game can tell: see the in-game log
# "[ViewpointSplit] inventory: player 2's copy loaded").
lua_per_player() {
    local cp="$ZB_JAR:$PZ_JAVA/projectzomboid.jar:$PZ_JAVA" names missing=0 n orig re where global
    mkdir -p "$TMP/lpp" && javac --release 17 -nowarn -cp "$cp:$VP_JAR" -d "$TMP/lpp" $(find src/jp/viewpointsplit -name "*.java") tools/SelfCheck.java || return 1
    names=$(java -cp "$TMP/lpp:$cp" jp.viewpointsplit.SelfCheck --lua-names "$VP_JAR") || return 1 # "original renamed" pairs
    while read -r orig n; do
        [ -n "$n" ] || continue
        where=$(grep -rnE "(function[[:space:]]+${orig//./\\.}[[:space:]]*\(|${orig//./\\.}[[:space:]]*=[[:space:]]*function)" "$VP_MOD" --include='*.lua' | head -1 | cut -d: -f1,2)
        if [ -z "$where" ]; then echo "BAD   Viewpoint's Lua no longer defines $orig (her copy $n would be missing)"; missing=1; continue; fi
        re="${n//./\\.}"
        global="${n%%.*}"
        if grep -rqE "(function[[:space:]]+$re[[:space:]]*\(|$re[[:space:]]*=[[:space:]]*function)" Contents/mods/ViewpointSplit --include='*.lua'; then
            echo "ok    $n (defined in our Lua)"
        elif grep -rqw "$global" Contents/mods/ViewpointSplit --include='*.lua'; then
            echo "ok    $n (our Lua copies ${where#$VP_MOD/} at runtime; confirm in game)"
        else
            echo "BAD   $n: not in our Lua, and nothing there names $global"; missing=1
        fi
    done <<< "$names"
    [ -n "$names" ] || echo "note  this Viewpoint's Java calls no per-player Lua"
    return $missing
}
run "lua: player 2's Lua copy defines every per-player call her Java makes" lua_per_player

# The per-part failure handling (core.Part, route.Calls), against the jar just checked.
parts_test() {
    local cp="$ZB_JAR:$PZ_JAVA/projectzomboid.jar:$PZ_JAVA"
    javac -nowarn -cp "$TMP/lpp:$cp" -d "$TMP/lpp" tools/tests/PartsTest.java && java -cp "$TMP/lpp:$cp" PartsTest
}
run "parts: a failing call site goes off alone, and takes only its own part with it" parts_test

# Lesson L15: the routing tells player 1's hook classes from hers by a class literal in inlined advice. Prove ByteBuddy
# (as bundled in ZombieBuddy) still resolves it in the class the advice is inlined into.
advice_site() {
    mkdir -p "$TMP/adv" && javac -nowarn -cp "$ZB_JAR" -d "$TMP/adv" tools/tests/advice_site/AdviceSiteTest.java tools/tests/advice_site/t/T.java \
        && java -cp "$TMP/adv:$ZB_JAR" AdviceSiteTest
}
run "advice site: each copy's patches can tell whose hook class they run in" advice_site

echo; echo "=== summary (Viewpoint $(grep -h '^modversion=' "$VP_MOD"/common/mod.info "$VP_MOD"/42/mod.info 2>/dev/null | head -1 | cut -d= -f2))"
failed=0
for r in "${results[@]}"; do echo "$r"; [[ $r == FAIL* ]] && failed=1; done
exit $failed
