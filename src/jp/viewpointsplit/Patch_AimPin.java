package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Marks MouseButtons.pin as running, so its own screen-size reads can be told apart (SplitAim).
@Patch(className = "viewpoint.input.MouseButtons", methodName = "pin")
public class Patch_AimPin {
    @Patch.OnEnter
    public static void enter() {
        SplitAim.readerEnter();
    }
    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit() {
        SplitAim.readerExit();
    }
}
