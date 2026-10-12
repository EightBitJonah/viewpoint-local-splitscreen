package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Exposer;

// Lua side of player 2's view switch. Viewpoint's own Viewpoint.View only ever reaches the stock copy (player 1),
// so player 2's back-button wheel calls these instead (media/lua/client/ViewpointSplit_Pad.lua).
@Exposer.LuaClass(name = "ViewpointSplit.View")
public class SplitLua {
    public static void cycle() { Router.cycle2(); }
    public static String next() { return Router.next2(); }
}
