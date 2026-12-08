package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.settings.Settings;
import jp.viewpointsplit.view.FirstWait;
import jp.viewpointsplit.view.MixedViews;
import jp.viewpointsplit.view.Panel;

import me.zed_0xff.zombie_buddy.Patch;

// End of each UI frame: let player 2's copy pick up any change to player 1's Viewpoint settings (Settings.sync),
// make sure the player 1 panel remap (Patch_PanelArea) is off, and once player 2 has left, let her parked copy let go of
// its caches (Split.releaseParked), and switch player 2 into first person once her renderer is ready (FirstWait). Also writes the periodic memory line (MemLog).
@Patch(className = "viewpoint.Hooks", methodName = "uiFrameEnding")
public class Patch_SettingsSync {
    @Patch.OnExit
    public static void exit() {
        Panel.panelEnd(); // end of the UI frame: player 1's panel is done drawing, even if it threw
        Settings.sync();
        Split.releaseParked();
        FirstWait.frame(); // player 2's first person, once her renderer is ready (view.FirstWait)
        MixedViews.frame(); // one player isometric, the other not: zombies' looks and bones for the game's view (view.MixedViews)
        MemLog.tick();
    }
}
