package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// End of each UI frame: let player 2's copy pick up any change to player 1's Viewpoint settings (Router.syncSettings2).
@Patch(className = "viewpoint.Hooks", methodName = "uiFrameEnding")
public class Patch_SettingsSync {
    @Patch.OnExit
    public static void exit() {
        Router.syncSettings2();
    }
}
