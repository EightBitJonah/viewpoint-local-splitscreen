package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Marks MouseTargets.frame as running, so its own screen-size reads can be told apart (SplitAim).
@Patch(className = "viewpoint.interact.MouseTargets", methodName = "frame")
public class Patch_AimTargets {
    @Patch.OnEnter
    public static void enter() {
        SplitAim.readerEnter();
    }
    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit() {
        SplitAim.readerExit();
    }
}
