package jp.viewpointsplit;

import jp.viewpointsplit.tick.SplitTick;
import me.zed_0xff.zombie_buddy.Patch;

// UiBetween.ready: no UI-only frames between the game's steps with two local players. See tick.SplitTick.
@Patch(className = "viewpoint.UiBetween", methodName = "ready")
public class Patch_TickUiBetween {
    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) boolean ret) {
        ret = SplitTick.uiBetween(ret);
    }
}
