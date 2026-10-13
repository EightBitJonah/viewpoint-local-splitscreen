package jp.vpsplitblood;

import me.zed_0xff.zombie_buddy.Patch;

// Before player 1's Blood FX drains its pools each frame: the same pools, and player 1's settings, for player 2's
// Blood FX (Mirror.step).
@Patch(className = "bloodfx.BloodFx", methodName = "step")
public class Patch_Step {
    @Patch.OnEnter
    public static void enter() {
        Mirror.step();
    }
}
