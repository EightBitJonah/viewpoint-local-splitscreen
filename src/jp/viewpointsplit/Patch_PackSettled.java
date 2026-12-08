package jp.viewpointsplit;

import jp.viewpointsplit.copy.Packs;

import me.zed_0xff.zombie_buddy.Patch;

// PackModels.settled polls a queue: each settled model goes to whoever asks first. With the model packs shared
// (SecondLoader.SHARED), player 1's ModelWaits would take every one and player 2's chunks would wait forever. Every
// model it hands out is copied to player 2's own queue (Packs.settled1, read by Packs.settled2).
@Patch(className = "viewpoint.render.PackModels", methodName = "settled")
public class Patch_PackSettled {
    @Patch.OnExit
    public static void exit(@Patch.Return Object ret) {
        Packs.settled1(ret);
    }
}
