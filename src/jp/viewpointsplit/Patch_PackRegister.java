package jp.viewpointsplit;

import jp.viewpointsplit.copy.Packs;

import me.zed_0xff.zombie_buddy.Patch;

// Model packs (PZVoxelStudio, Fences3D, TileFix...) register from Lua at boot through Viewpoint.ModelPacks, which only
// reaches the stock copy. Without them the second copy draws nothing for the objects packs stand in for (doors, ...).
// Record every registration; Packs.replay hands them into the second copy when it starts, and forwards later ones.
@Patch(className = "viewpoint.packs.ModelPacks", methodName = "register")
public class Patch_PackRegister {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) String a0, @Patch.Argument(1) String a1, @Patch.Return boolean ok) {
        if (ok) Packs.packRegistered(a0, a1);
    }
}
