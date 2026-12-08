package jp.viewpointsplit;

import jp.viewpointsplit.view.Panel;

import me.zed_0xff.zombie_buddy.Patch;

// Player 1's Viewpoint places its interaction panel from Core.getScreenWidth/Height (the whole window), so in
// split-screen it landed on the middle line or in player 2's part. While it renders, those two reads give player 1's
// part of the screen instead (Patch_ScreenWidth/Height, Panel.panelWidth/panelHeight). Player 2's copy has its own
// remap and never calls Core here.
@Patch(className = "viewpoint.interact.LootPanel", methodName = "render")
public class Patch_PanelArea {
    @Patch.OnEnter
    public static void enter() {
        Panel.panelBegin();
    }

    @Patch.OnExit
    public static void exit() {
        Panel.panelEnd();
    }
}
