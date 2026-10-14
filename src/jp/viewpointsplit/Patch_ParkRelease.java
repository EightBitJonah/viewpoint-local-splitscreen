package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// After each frame is presented (Display.update, render thread): free the GPU memory player 2's parked copy retired
// when it let go of its caches (Router.frameSwapped).
@Patch(className = "viewpoint.Hooks", methodName = "frameSwapped")
public class Patch_ParkRelease {
    @Patch.OnExit
    public static void exit() {
        Router.frameSwapped();
    }
}
