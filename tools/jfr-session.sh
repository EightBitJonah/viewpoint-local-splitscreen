#!/bin/sh
# Records a Java Flight Recording (JFR) of the next Project Zomboid session, to find what causes stutter.
#
# Why (2026-11-18): split-screen feels choppy at times; log lines (A-Life's own hitch reports, memory lines) only showed
# part of it. JFR, built into the JVM, records every GC pause, every safepoint (all threads stopped), lock and I/O waits,
# and samples of what each thread was running, with timestamps, so each hitch can be traced to its cause.
#
# How: waits for the game (the ProjectZomboid64 launcher runs the JVM in-process, so its pid is the JVM's), waits until
# a save has loaded (console.txt "Loading WorldDictionary"), then attaches with jcmd (our JDK 25 at ~/.local/jdk; works
# against the game's Zulu 25, tested 2026-11-18) and starts a recording with the "profile" settings (~2% cost).
# The recording streams to a repository folder on disk, so an earlyoom kill still leaves the data behind (read the
# chunks with `jfr summary <repo>/<dir>/*.jfr` or join them with `jfr assemble`). A normal quit also writes one file.
# No change to the game's launch settings.
#
# Usage: tools/jfr-session.sh            (run it before or while starting the game; it exits when the game exits)
# Output: ~/Zomboid/jfr/session-<time>.jfr (on normal exit), ~/Zomboid/jfr/repo/ (always) and
#         ~/Zomboid/jfr/mem-<time>.txt (a memory breakdown every 60 s, tools/mem-snapshot.sh)
# Analyse: tools/jfr-hitches.sh <file.jfr>

JCMD="$HOME/.local/jdk/bin/jcmd"
OUT="$HOME/Zomboid/jfr"
CONSOLE="$HOME/Zomboid/console.txt"
mkdir -p "$OUT/repo"

pid=""
while [ -z "$pid" ]; do
    pid=$(pgrep -f "[P]rojectZomboid64" | head -1)
    [ -z "$pid" ] && sleep 5
done
echo "game pid $pid; waiting for a save to load"
started=$(date +%s)
while kill -0 "$pid" 2>/dev/null; do
    # console.txt is rewritten at launch; a save is loaded once it names a WorldDictionary
    if [ -f "$CONSOLE" ] && [ "$(stat -c %Y "$CONSOLE")" -ge "$started" ] && grep -q "Loading WorldDictionary" "$CONSOLE"; then
        break
    fi
    sleep 5
done
kill -0 "$pid" 2>/dev/null || { echo "game exited before a save loaded"; exit 0; }
sleep 20 # let loading finish
stamp=$(date +%Y%m%d-%H%M%S)
"$JCMD" "$pid" JFR.configure repositorypath="$OUT/repo" || exit 1
"$JCMD" "$pid" JFR.start name=vps settings=profile maxage=45m disk=true dumponexit=true filename="$OUT/session-$stamp.jfr" || exit 1
echo "recording started at $(date +%H:%M:%S) -> $OUT/session-$stamp.jfr"
# Every 60 s, where the game's memory is (tools/mem-snapshot.sh): the part the recording cannot see.
MEM="$OUT/mem-$stamp.txt"
tick=0
while kill -0 "$pid" 2>/dev/null; do
    if [ $((tick % 6)) -eq 0 ]; then "$(dirname "$0")/mem-snapshot.sh" "$pid" >> "$MEM" 2>/dev/null; fi
    tick=$((tick + 1))
    sleep 10
done
echo "memory snapshots: $MEM"
echo "game exited at $(date +%H:%M:%S)"
ls -la "$OUT"/session-"$stamp".jfr 2>/dev/null || echo "no session file (killed?); the chunks are in $OUT/repo"
