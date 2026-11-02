package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Marks CrosshairAim.snapshot as running, so its own screen-size reads can be told apart (SplitAim).
@Patch(className = "viewpoint.input.CrosshairAim", methodName = "snapshot")
public class Patch_AimSnapshot {
    @Patch.OnEnter
    public static void enter() {
        SplitAim.readerEnter();
    }
    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit() {
        SplitAim.readerExit();
    }
}
