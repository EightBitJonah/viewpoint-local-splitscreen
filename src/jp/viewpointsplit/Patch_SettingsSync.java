package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// End of each UI frame: let player 2's copy pick up any change to player 1's Viewpoint settings (Router.syncSettings2),
// make sure the player 1 panel remap (Patch_PanelArea) is off, and once player 2 has left, let her parked copy let go of
// its caches (Router.releaseParked). Also writes the periodic memory line (MemLog).
@Patch(className = "viewpoint.Hooks", methodName = "uiFrameEnding")
public class Patch_SettingsSync {
    @Patch.OnExit
    public static void exit() {
        Router.panelEnd(); // end of the UI frame: player 1's panel is done drawing, even if it threw
        Router.syncSettings2();
        Router.releaseParked();
        MemLog.tick();
    }
}
