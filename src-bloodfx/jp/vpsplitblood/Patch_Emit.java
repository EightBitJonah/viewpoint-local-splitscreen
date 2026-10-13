package jp.vpsplitblood;

import me.zed_0xff.zombie_buddy.Patch;

// Each spray player 1's Blood FX turns into drops goes to player 2's Blood FX too (Mirror.spawn).
@Patch(className = "bloodfx.BloodFx", methodName = "emit")
public class Patch_Emit {
    @Patch.OnEnter
    public static void enter(@Patch.Argument(0) Object spawn) {
        Mirror.spawn(spawn);
    }
}
