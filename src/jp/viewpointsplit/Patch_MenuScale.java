package jp.viewpointsplit;

import jp.viewpointsplit.view.MenuScale;

import me.zed_0xff.zombie_buddy.Patch;

// The hover menu 5% bigger in split-screen, both players (view/MenuScale has the reasons). viewpoint.Hooks.class here
// resolves in the copy this advice is inlined into, so MenuScale scales that copy's MenuStyle.
@Patch(className = "viewpoint.interact.MenuStyle", methodName = "frame")
public class Patch_MenuScale {
    @Patch.OnExit
    public static void exit() {
        MenuScale.framed(viewpoint.Hooks.class);
    }
}
