package jp.viewpointsplit;

import jp.viewpointsplit.view.CursorPass;
import me.zed_0xff.zombie_buddy.Patch;

// The game's cursor loop is about to run (MultiTextureFBO2.render ends with forEachPlayer(renderCursor)): count the
// cursor passes of this frame from the first player again. See view.CursorPass.
@Patch(className = "zombie.core.textures.MultiTextureFBO2", methodName = "render")
public class Patch_CursorPasses {
    @Patch.OnEnter
    public static void enter() {
        CursorPass.frameStarting();
    }
}
