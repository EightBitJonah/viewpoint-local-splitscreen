package jp.viewpointsplit;

import jp.viewpointsplit.view.Hud;

import me.zed_0xff.zombie_buddy.Exposer;

// Lua side of player 2's view switch. Viewpoint's own Viewpoint.View only ever reaches the stock copy (player 1),
// so player 2's back-button wheel calls these instead (media/lua/client/ViewpointSplit_Pad.lua).
@Exposer.LuaClass(name = "ViewpointSplit.View")
public class SplitLua {
    public static void cycle() { Hud.cycle2(); }
    public static String next() { return Hud.next2(); }
    /** Player 2's "Preparing first person" text, or null when she isn't waiting (ViewpointSplit_FirstWait.lua). */
    public static String wait2() { return jp.viewpointsplit.view.FirstWait.status2(); }
}
