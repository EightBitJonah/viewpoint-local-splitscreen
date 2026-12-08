package jp.viewpointsplit;

import jp.viewpointsplit.view.StaleLook;

import me.zed_0xff.zombie_buddy.Patch;

// No camera turn from a stick reading older than StaleLook.MAX_AGE_NANOS, in split-screen: a skipped PadLook.turn
// answers false ("no turn"). Stops the view spinning on by itself while the game thread stalls (view/StaleLook).
@Patch(className = "viewpoint.input.PadLook", methodName = "turn")
public class Patch_LookStale {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter() {
        return StaleLook.stale(viewpoint.Hooks.class);
    }
}
