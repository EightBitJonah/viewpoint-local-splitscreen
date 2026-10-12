package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// See Patch_PanelArea.
@Patch(className = "zombie.core.Core", methodName = "getScreenHeight")
public class Patch_ScreenHeight {
    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) int ret) {
        ret = Router.panelHeight(ret);
    }
}
