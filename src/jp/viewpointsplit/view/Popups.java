package jp.viewpointsplit.view;

import jp.viewpointsplit.core.Split;
import se.krka.kahlua.vm.KahluaTable;
import zombie.characters.IsoPlayer;

// Only a player's own game windows free that player's mouse cursor.
//
// WHAT WAS WRONG (Workshop report 2026-11-16: "when player 2 presses X on the controller, player 1's cursor is still
// displayed"): Viewpoint's GamePopups.up walks every visible game UI element and, when one is a popup type it knows
// (radial menu, context menu, dialogs, vehicle/fluid/crafting windows ...), FP.cursorMode frees the mouse cursor
// (FP.free) until it closes. It never asks whose popup it is: one player has one view. Player 2's controller opens such
// popups (her radial menu, context menus), so player 1's copy saw them too and let go of player 1's mouse; player 1
// could not look around until hers closed. The reverse happened in her copy.
//
// NOW: GamePopups.popup(table) (Patch_PopupOwner) answers "not a popup" for a window that names ANOTHER local player
// as its owner (the vanilla Lua windows set playerNum or player, a number or an IsoPlayer). A window that names no
// player, or that this cannot read, counts as before. Alone (one player), nothing changes: every window is player 1's.
public final class Popups {
    private Popups() {}

    /**
     * GamePopups.popup's answer for the copy whose GamePopups class is {@code site}: false when the window belongs to
     * the other local player.
     */
    public static boolean popup(boolean popup, KahluaTable table, Class<?> site) {
        if (!popup || table == null || IsoPlayer.numPlayers < 2) return popup;
        return counts(owner(table), Split.herClass(site) ? 1 : 0);
    }

    /** The rule itself (tools/tests): a window owned by owner (-1 = names no player) counts as a popup for player mine. */
    public static boolean counts(int owner, int mine) { return owner < 0 || owner == mine; }

    // The player index a vanilla window belongs to, or -1 when it does not say. Fields are read with rawget through
    // the metatable chain, as GamePopups.popup reads "Type", so an instance field wins over its class default.
    /** The player index a window names (tools/tests), or -1. */
    public static int owner(KahluaTable table) {
        int n = 0;
        for (KahluaTable t = table; t != null && n < 16; t = t.getMetatable(), n++) {
            int i = index(t.rawget("playerNum"));
            if (i < 0) i = index(t.rawget("player"));
            if (i >= 0) return i;
        }
        return -1;
    }

    private static int index(Object v) {
        if (v instanceof Double) return (int) Math.round((Double) v);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof IsoPlayer) return ((IsoPlayer) v).getPlayerNum();
        return -1;
    }
}
