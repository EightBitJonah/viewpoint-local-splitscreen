package jp.viewpointsplit;

import jp.viewpointsplit.tick.SplitTick;
import me.zed_0xff.zombie_buddy.Patch;

// FrameBetween.check: a split frame holding her copy's drawers may be replayed between the game's steps.
// See tick.SplitTick.check.
@Patch(className = "viewpoint.FrameBetween", methodName = "check")
public class Patch_TickCheck {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.core.sprite.SpriteRenderState state,
                            @Patch.Return(readOnly = false) boolean ret) {
        ret = SplitTick.check(ret, state, viewpoint.Hooks.class);
    }
}
