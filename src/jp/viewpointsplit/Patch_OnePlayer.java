package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Viewpoint turns itself off when SplitScreen.count(IsoPlayer.players) > 1.
// Capping it at 1 keeps player 1 in first-person while player 2 renders vanilla
// (Viewpoint's renderWorld already skips every playerIndex except 0).
@Patch(className = "viewpoint.core.SplitScreen", methodName = "count")
public class Patch_OnePlayer {
    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) int count) {
        if (count > 1) count = 1;
    }
}
