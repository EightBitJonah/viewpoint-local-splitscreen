package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// A cursor Viewpoint lets go of goes to the middle of player 1's view in split-screen (SplitAim.cursorAfter).
@Patch(className = "viewpoint.input.Look", methodName = "onUpdateMouseCursor")
public class Patch_AimCursor {
    @Patch.OnEnter
    public static void enter() {
        SplitAim.cursorBefore();
    }
    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit() {
        SplitAim.cursorAfter();
    }
}
