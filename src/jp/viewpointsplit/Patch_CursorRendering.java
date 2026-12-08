package jp.viewpointsplit;

import jp.viewpointsplit.view.CursorPass;
import me.zed_0xff.zombie_buddy.Patch;

// Hooks.cursorRendering (HAND in tools/gen_patches.py): each player's cursor pass runs that player's copy only, inside
// that player's part of the screen. See view.CursorPass. viewpoint.Hooks.class resolves in the copy this advice is
// inlined into (core.Split.herClass), so her copy's own hook just runs.
@Patch(className = "viewpoint.Hooks", methodName = "cursorRendering")
public class Patch_CursorRendering {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter() {
        return CursorPass.entering(viewpoint.Hooks.class);
    }

    @Patch.OnExit
    public static void exit() {
        CursorPass.leaving(viewpoint.Hooks.class);
    }
}
