package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Marks Headlights.view as running, so its own screen-size reads answer the player's part of the screen in split-screen
// (SplitAim.VIEW_READERS: the view cones). Patched in both copies; SplitAim tells them apart by the caller's loader.
@Patch(className = "viewpoint.light.Headlights", methodName = "view")
public class Patch_ViewConeHeadlights {
    @Patch.OnEnter
    public static void enter() {
        SplitAim.readerEnter();
    }
    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit() {
        SplitAim.readerExit();
    }
}
