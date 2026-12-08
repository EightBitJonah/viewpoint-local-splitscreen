#!/bin/sh
# Reads a Java Flight Recording from tools/jfr-session.sh and reports what can make the game stutter.
#
# Usage: tools/jfr-hitches.sh <file.jfr | repo chunk folder>  [min-ms, default 20]
# A folder (the repository left behind by a killed game) is joined with `jfr assemble` first.
#
# Sections, each a JDK 25 built-in view unless said otherwise:
#   gc-pauses, safepoints        stop-the-world pauses (every thread waits): the classic stutter
#   long pauses (timeline)       every GC phase pause and safepoint >= min-ms with its wall-clock time (jfr print)
#   thread-cpu-load              which threads burn CPU (main = game update, RenderThread = drawing)
#   hot-methods                  where sampled time goes, all threads (Lua shows as se.krka.kahlua.*)
#   latencies-by-type            long waits of any kind (monitor, park, file, socket) over JFR's thresholds
#   contention-by-site           locks threads queued on
#   file-writes-by-path / file-reads-by-path   disk I/O (autosave, caches)
#   allocation-by-site           what fills the heap fastest (drives GC)
#   exception-count              exceptions thrown (each one costs; a storm is a stutter)

JFR="$HOME/.local/jdk/bin/jfr"
IN="$1"
MIN="${2:-20}"
[ -n "$IN" ] || { echo "usage: $0 <file.jfr | repo folder> [min-ms]"; exit 1; }
if [ -d "$IN" ]; then
    joined="${TMPDIR:-/tmp}/jfr-joined-$$.jfr"
    "$JFR" assemble "$IN" "$joined" || exit 1
    IN="$joined"
fi

section() { printf '\n==== %s ====\n' "$1"; }

section "recording"
"$JFR" summary "$IN" | sed -n 1,12p

for v in gc-pauses safepoints thread-cpu-load; do
    section "$v"
    "$JFR" view --width 160 "$v" "$IN" 2>&1 | head -40
done

section "long pauses >= ${MIN} ms (timeline)"
"$JFR" print --events jdk.GCPhasePause,jdk.SafepointBegin,jdk.GarbageCollection "$IN" | python3 -I -c '
import sys, re
min_ms = float(sys.argv[1])
ev, start, dur, name, gc = None, None, None, None, None
def flush():
    if ev and dur is not None and dur >= min_ms:
        print(f"{start}  {dur:8.1f} ms  {ev:<22} {name or gc or ""}")
for line in sys.stdin:
    m = re.match(r"^(jdk\.\w+) \{", line)
    if m:
        flush(); ev, start, dur, name, gc = m.group(1), None, None, None, None; continue
    m = re.match(r"\s+startTime = (\S+)", line)
    if m: start = m.group(1)
    m = re.match(r"\s+(duration|longestPause) = ([\d.]+) (ms|s|us)", line)
    if m:
        v = float(m.group(2)) * {"ms": 1, "s": 1000, "us": 0.001}[m.group(3)]
        dur = v if dur is None else max(dur, v)
    m = re.match(r"\s+name = \"(.*)\"", line)
    if m: name = m.group(1)
    m = re.match(r"\s+cause = \"(.*)\"", line)
    if m: gc = m.group(1)
flush()
' "$MIN" | sort | head -200

for v in hot-methods latencies-by-type contention-by-site file-writes-by-path file-reads-by-path allocation-by-site exception-count; do
    section "$v"
    "$JFR" view --width 200 "$v" "$IN" 2>&1 | head -45
done
