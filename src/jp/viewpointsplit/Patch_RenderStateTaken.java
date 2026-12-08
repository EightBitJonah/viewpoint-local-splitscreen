package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;
import me.zed_0xff.zombie_buddy.Patch;

// Hooks.renderStateTaken (HAND in tools/gen_patches.py; it was FWD): her copy hears about a NEW state (her frame
// timing, FrameBetween.taken -> RenderClock.arrival for her SceneDrawer), never "no new state" (null). With null,
// her FrameBetween.taken would wait up to 50 ms on the render thread, or replay the frame a second time. Only player
// 1's copy replays. See tick.SplitTick.
@Patch(className = "viewpoint.Hooks", methodName = "renderStateTaken")
public class Patch_RenderStateTaken {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.core.sprite.SpriteRenderState state) {
        if (state != null && !Split.herClass(viewpoint.Hooks.class)) Calls.fwd("viewpoint.Hooks", "renderStateTaken", state);
    }
}
