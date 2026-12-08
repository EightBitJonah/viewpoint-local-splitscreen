package jp.viewpointsplit;

import jp.viewpointsplit.view.Panel;

import me.zed_0xff.zombie_buddy.Patch;

// See Patch_PanelArea and SplitAim. Answers plainly unless player 1's panel is rendering on this thread, or one of
// Viewpoint's aim readers (SplitAim) asks directly, in either player's copy.
@Patch(className = "zombie.core.Core", methodName = "getScreenWidth")
public class Patch_ScreenWidth {
    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) int ret) {
        ret = SplitAim.width(Panel.panelWidth(ret));
    }
}
