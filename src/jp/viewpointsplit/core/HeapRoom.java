package jp.viewpointsplit.core;

import java.lang.management.ManagementFactory;

import com.sun.management.HotSpotDiagnosticMXBean;

// Let the Java heap give unused memory back to the system while two players play (2026-11-18: the game was killed by
// SteamOS's earlyoom at 23:18:13 in split-screen).
//
// Measured (flight recording of that session, ~/Zomboid/jfr/session-20261118-230932.jfr, jdk.GCHeapSummary after each
// collection): the live heap after every old-generation cycle was ~2.97 GB, but the heap the JVM held kept creeping
// from 4.7 to 5.0 GB. G1 gives heap back only at the end of a concurrent cycle (or a full GC) and only while more than
// MaxHeapFreeRatio (default 70%) of it is free; at 2.97 of 5.0 GB that is ~40%, so it never did. Viewpoint's soft cap
// (SoftHeap.start sets SoftMaxHeapSize, 4096 MiB here) does not hold it either: G1 on this Java (Zulu 25.0.5) ignores
// SoftMaxHeapSize. Both checked on the game's own JRE with small test programs (2026-11-18): SoftMaxHeapSize changed
// nothing; with defaults G1 shrank only once more than 70% was free.
//
// Here: while player 2's copy runs, MinHeapFreeRatio 10 and MaxHeapFreeRatio 30 (both writable at run time through
// HotSpotDiagnosticMXBean, as Viewpoint's own SoftHeap writes SoftMaxHeapSize). G1's normal cycles (every 1-2 minutes in
// that session) then trim the heap to about live / 0.7 (~4.2 GB at 2.97 GB live: ~0.8 GB of RAM back) and stop the
// creep. It grows again when the game needs it (MinHeapFreeRatio 10: when less than 10% is free). Viewpoint's soft cap
// is left alone. When player 2 leaves, the values the game started with are put back: one player, nothing changed.
// Min is set before Max going down and after it going up: the JVM refuses a Max below the current Min.
public final class HeapRoom {
    private HeapRoom() {}

    static final String MIN = "MinHeapFreeRatio", MAX = "MaxHeapFreeRatio";
    static final String SPLIT_MIN = "10", SPLIT_MAX = "30";

    private static String startMin, startMax; // as the game started, put back when player 2 leaves
    private static boolean on, failed;

    /** Player 2's copy is running (true) or parked (false). Main / game thread. */
    public static synchronized void split(boolean two) {
        if (failed || two == on) return;
        try {
            HotSpotDiagnosticMXBean hs = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            if (two) {
                startMin = hs.getVMOption(MIN).getValue();
                startMax = hs.getVMOption(MAX).getValue();
                hs.setVMOption(MIN, SPLIT_MIN);
                hs.setVMOption(MAX, SPLIT_MAX);
            } else {
                hs.setVMOption(MAX, startMax);
                hs.setVMOption(MIN, startMin);
            }
            on = two;
            Split.log("heap: " + (two ? "gives unused memory back in split-screen (free ratios " + SPLIT_MIN + "-" + SPLIT_MAX + "%, were "
                    + startMin + "-" + startMax + "%)" : "free ratios back to " + startMin + "-" + startMax + "% (player 2 left)"));
        } catch (Throwable t) {
            failed = true; // the heap keeps the JVM's own sizing
            Split.log("heap: could not change the free ratios: " + t);
        }
    }
}
