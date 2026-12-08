#!/bin/sh
# One line of where the game's memory is, for finding what to cut (2026-11-18, after an earlyoom kill in split-screen).
#
# The flight recording accounts for ~5.5 GB of the game's ~9.7 GB resident memory (heap, metaspace, code cache, direct
# buffers, threads); this splits the rest by mapping kind, from /proc/<pid>/smaps (no game change, read-only):
#   heap      the Java heap (the biggest anonymous mapping, reserved at -Xmx)
#   anon      every other anonymous mapping: malloc'd native memory (GPU driver, LWJGL, FMOD, physics, JVM internals)
#   gpu       mappings of the GPU device (/dev/dri/*): buffers the driver maps into the game
#   libs      shared libraries and other files
# plus the GPU driver's own count for this process (fdinfo drm-memory-vram / -gtt, the same "gtt" overflow as our log)
# and the system's free memory and swap. Values are resident MiB (Rss) and swapped-out MiB (Swap).
#
# Usage: tools/mem-snapshot.sh <pid>   (tools/jfr-session.sh runs it every 60 s into ~/Zomboid/jfr/mem-<time>.txt)

pid="$1"
[ -r "/proc/$pid/smaps" ] || exit 1
awk -v now="$(date +%H:%M:%S)" '
    /^[0-9a-f]+-[0-9a-f]+ / {
        split($1, r, "-"); size = (strtonum("0x" r[2]) - strtonum("0x" r[1])) / 1048576
        path = $6
        kind = (path == "") ? "anon" : (path ~ /^\/dev\/dri/ ? "gpu" : (path ~ /^\[/ ? "anon" : "libs"))
        if (kind == "anon" && size > biggest) { biggest = size; heapKey = NR }
        cur = NR; kinds[cur] = kind; next
    }
    /^Rss:/  { rss[cur] = $2 / 1024; next }
    /^Swap:/ { swp[cur] = $2 / 1024; next }
    END {
        for (k in kinds) { name = (k == heapKey) ? "heap" : kinds[k]; R[name] += rss[k]; S[name] += swp[k] }
        printf "%s", now
        n = split("heap anon gpu libs", order, " ")
        for (i = 1; i <= n; i++) printf "  %s %d (+%d swap)", order[i], R[order[i]], S[order[i]]
    }' "/proc/$pid/smaps"
vram=0; gtt=0
for f in /proc/"$pid"/fdinfo/*; do
    v=$(awk '/^drm-memory-vram:/{print $2}' "$f" 2>/dev/null); g=$(awk '/^drm-memory-gtt:/{print $2}' "$f" 2>/dev/null)
    [ -n "$v" ] && [ "$v" -gt "$vram" ] && vram=$v
    [ -n "$g" ] && [ "$g" -gt "$gtt" ] && gtt=$g
done
avail=$(awk '/^MemAvailable:/{print int($2/1024)}' /proc/meminfo); swapfree=$(awk '/^SwapFree:/{print int($2/1024)}' /proc/meminfo)
printf "  | gpu vram %d gtt %d | system avail %d swap free %d (MiB)\n" $((vram / 1024)) $((gtt / 1024)) "$avail" "$swapfree"
