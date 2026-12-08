package jp.viewpointsplit;

import jp.viewpointsplit.view.Popups;
import me.zed_0xff.zombie_buddy.Patch;

// A game window frees only its own player's mouse cursor (view.Popups). Patched in both copies: the class literal
// resolves in the copy this advice is inlined into (core.Split.herClass), which says whose copy is asking.
@Patch(className = "viewpoint.interact.GamePopups", methodName = "popup")
public class Patch_PopupOwner {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) se.krka.kahlua.vm.KahluaTable table,
                            @Patch.Return(readOnly = false) boolean ret) {
        ret = Popups.popup(ret, table, viewpoint.interact.GamePopups.class);
    }
}
