package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// See Patch_PanelArea. Answers plainly unless player 1's panel is rendering on this thread.
@Patch(className = "zombie.core.Core", methodName = "getScreenWidth")
public class Patch_ScreenWidth {
    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) int ret) {
        ret = Router.panelWidth(ret);
    }
}
