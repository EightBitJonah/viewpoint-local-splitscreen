package jp.viewpointsplit.view;

import jp.viewpointsplit.core.Split;

// The camera spinning by itself on a controller in split-screen (2026-11-17: the user, "the random 360 ... like inputs
// get dropped or held"; Yashiro on 1.3.1, "the camera will randomly spin around in a complete 360, my controller does
// not have drift").
//
// Why: Viewpoint reads the right stick on the game thread, in FP.renderWorld -> PadLook.update (once per world update
// of that copy's player), and stores it as a StickCurve.Turn (a rate). The turn is applied on every drawn frame, in
// Look (PadLook.turn(from, to, out)), over the time since the last frame, with no limit on how old the stored turn is.
// When the game thread stalls (autosave, chunk loading, A-Life's 120-250 ms traffic seeding, two players' work) frames
// keep being drawn but the stick is not read again: let go during a stall and the view keeps turning at the last rate
// ("held"); with Turn boost on (the default) the rate grows the longer it is held, so a stall of a second or so is a
// whole turn. Push the stick during a stall and nothing happens until the game catches up ("dropped"; nothing to do
// about that without reading the stick off the game thread).
//
// Fix: Patch_LookStamp notes when each copy's PadLook.update ran; Patch_LookStale skips PadLook.turn (answers "no turn")
// when that copy's last read is older than MAX_AGE. Normal play refreshes it every world update (33 ms at the 30 Hz fixed
// tick, ~67 ms at 15 fps), so only a real stall trips it. Split-screen only (Split.active); one player: plain Viewpoint.
// Each copy has its own PadLook; the patches pass their copy's viewpoint.Hooks class (REBUILD.md L15) to tell them apart.
public final class StaleLook {
    private StaleLook() {}

    static final long MAX_AGE_NANOS = 120_000_000L;

    private static volatile long his, hers; // System.nanoTime of each copy's last PadLook.update

    /** After PadLook.update (game thread), either copy. */
    public static void updated(Class<?> hooks) {
        long now = System.nanoTime();
        if (Split.herClass(hooks)) hers = now;
        else his = now;
    }

    /** Before PadLook.turn (render thread): true = skip the turn, the stick reading is too old to trust. */
    public static boolean stale(Class<?> hooks) {
        if (!Split.active()) return false;
        return tooOld(Split.herClass(hooks) ? hers : his, System.nanoTime());
    }

    /** The rule itself (tools/tests): a reading taken at lastRead (0 = never) is too old to turn the camera at now. */
    public static boolean tooOld(long lastRead, long now) {
        return lastRead != 0 && now - lastRead > MAX_AGE_NANOS;
    }
}
