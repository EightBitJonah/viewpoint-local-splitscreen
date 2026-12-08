package jp.viewpointsplit;

import jp.viewpointsplit.view.LookBlocksAtomic;

import me.zed_0xff.zombie_buddy.Patch;

// Kept look-blocks files written whole or not at all while two copies share the folder (view/LookBlocksAtomic has the
// crash and the reasons). Patched in both copies.
@Patch(className = "viewpoint.render.LookBlocks", methodName = "write")
public class Patch_LookBlocksWrite {
    @Patch.OnEnter
    public static void enter(@Patch.Argument(value = 0, readOnly = false) String digest) {
        digest = LookBlocksAtomic.target(digest);
    }

    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit(@Patch.Argument(0) String digest, @Patch.Thrown Throwable thrown) {
        LookBlocksAtomic.written(digest, thrown != null);
    }
}
