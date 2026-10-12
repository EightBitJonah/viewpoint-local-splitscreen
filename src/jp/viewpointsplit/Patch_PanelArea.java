package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Player 1's Viewpoint draws its interaction panel against Core.getScreenWidth/Height (the whole window), so in
// split-screen it landed on the middle line or in player 2's part. While it renders, Core's screen size reads as
// player 1's part instead (Patch_ScreenWidth/Height, Router.panelBegin/panelEnd). Player 2's copy has its own remap.
@Patch(className = "viewpoint.interact.LootPanel", methodName = "render")
public class Patch_PanelArea {
    @Patch.OnEnter
    public static void enter() {
        Router.panelBegin();
    }

    @Patch.OnExit
    public static void exit() {
        Router.panelEnd();
    }
}
