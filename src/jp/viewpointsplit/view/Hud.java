package jp.viewpointsplit.view;

import zombie.characters.IsoPlayer;
import zombie.iso.IsoCamera;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;

// Per-player pieces of the game's own HUD that Viewpoint moves or feeds: the action progress bar and the gun
// reticle's refresh. Also the few things player 2's Lua asks of her copy (view switch, Viewpoint.Loot).
public final class Hud {
    private Hud() {}

    // ---- the action progress bar (Patch_ProgressBarSplit, Part.BARS) ----

    /**
     * After Viewpoint's ProgressBar.placed (ActionProgressBar.updateScreenPos, each player's frame). In first person it
     * centres the bar on the whole window, but the game draws each player's bar in that player's text pass, whose
     * origin is the corner of their part of the screen: player 1's sat on the divider. Player 2's never reached her
     * copy, so in first person it kept the game's isometric spot over her head. Hers goes to her copy (as its player
     * 0), then a bar Viewpoint centred is moved to the middle of that player's part, at the same height in it.
     */
    public static void progressBarPlaced(zombie.ui.ActionProgressBar bar, int playerIndex) {
        if (!Part.BARS.on() || Split.inside() || bar == null || playerIndex > 1 || !Split.active()) return;
        try {
            if (playerIndex == 1) Calls.call("viewpoint.game.ProgressBar", "placed", new Object[] { bar, 0 });
            zombie.core.Core core = zombie.core.Core.getInstance();
            double whole = core.getScreenWidth(), tall = core.getScreenHeight(), width = bar.getWidth();
            if (Math.abs(bar.getX() - (whole / 2 - width / 2)) > 0.5) return; // isometric: the game's spot over the head
            bar.setX(IsoCamera.getScreenWidth(playerIndex) / 2.0 - width / 2);
            bar.setY(bar.getY() * IsoCamera.getScreenHeight(playerIndex) / tall);
        } catch (Throwable t) {
            Part.BARS.off("could not place a progress bar: " + t);
        }
    }

    // ---- player 2's gun reticle (Patch_ReticleUpdate2, Part.AIM) ----

    // Its own switch, not Part.AIM: this calls the game's code, and one error there should stop the refresh only.
    private static boolean reticleUpdateFailed;

    /** After CombatManager.update (game thread): player 2's reticle refresh, as the game does player 1's. */
    public static void reticleUpdate2() {
        if (reticleUpdateFailed || !Part.AIM.on() || Split.inside() || !Split.active()) return;
        IsoPlayer p = Players.p2();
        if (p == null || !p.isWeaponReady()) return;
        try {
            zombie.CombatManager.getInstance().updateReticle(p);
        } catch (Throwable t) {
            reticleUpdateFailed = true;
            Split.log("could not refresh player 2's reticle: " + t);
        }
    }

    // ---- player 2's view switch (the back-button wheel, see SplitLua) ----

    /** Asks the second copy to cycle first/third/iso; its own renderWorld applies it on player 2's next frame. */
    public static void cycle2() {
        if (Split.inside() || !Split.active()) return;
        ViewCycle.cyclingHer(); // isometric -> first person lands in first person (view.ViewCycle)
        Calls.call("viewpoint.FP", "cycleView", Calls.NO_ARGS);
    }

    /** The view player 2's wheel would switch to next, or null while the second copy isn't running. */
    public static String next2() {
        if (Split.inside() || !Split.active()) return null;
        Object r = Calls.call("viewpoint.FP", "nextView", Calls.NO_ARGS);
        return r instanceof String ? (String) r : null;
    }

    // ---- player 2's Viewpoint.Loot (see SplitLoot) ----

    /**
     * A Viewpoint.Loot function (viewpoint.LootLua) run in player 2's copy: openScreen asks her InventoryScreen, which
     * opens her screen through ViewpointInventory2 on her next frame. null while her copy isn't running or if it threw
     * (logged once), so her Lua falls back to the vanilla windows.
     */
    public static Object loot2(String name, Object... args) {
        if (Split.inside() || !Split.active()) return null;
        return Calls.call("viewpoint.LootLua", name, args);
    }
}
