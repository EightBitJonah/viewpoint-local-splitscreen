package jp.viewpointsplit;

import jp.viewpointsplit.tick.SplitTick;
import me.zed_0xff.zombie_buddy.Patch;

// FixedTick.why: "more than one local player" is lifted while both players are in first person. See tick.SplitTick.
@Patch(className = "viewpoint.game.FixedTick", methodName = "why")
public class Patch_TickWhy {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) boolean decoupled, @Patch.Return(readOnly = false) String ret) {
        ret = SplitTick.why(ret, decoupled);
    }
}
