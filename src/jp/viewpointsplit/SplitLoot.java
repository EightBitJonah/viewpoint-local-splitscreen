package jp.viewpointsplit;

import jp.viewpointsplit.view.Hud;

import me.zed_0xff.zombie_buddy.Exposer;

// Player 2's Viewpoint.Loot (0.1.7). Viewpoint's own Viewpoint.Loot only reaches the stock copy: its openScreen asks
// player 1's InventoryScreen, so her Y press would open player 1's screen. Player 2's copy of Viewpoint's inventory Lua
// (media/lua/client/ViewpointSplit_Inventory.lua) reaches these instead, with the same functions and arguments.
// Each runs viewpoint.LootLua's function in her copy; while her copy isn't running, or if it threw, the answer is
// false/nil, so her Lua falls back to the vanilla windows as Viewpoint's does with its view off.
@Exposer.LuaClass(name = "ViewpointSplit.Loot")
public class SplitLoot {
    public static boolean openScreen(String tab) { return Boolean.TRUE.equals(Hud.loot2("openScreen", tab)); }
    public static boolean viewOn() { return Boolean.TRUE.equals(Hud.loot2("viewOn")); }
    public static String furnitureMode() { return text(Hud.loot2("furnitureMode")); }
    public static String furnitureKey() { return text(Hud.loot2("furnitureKey")); }
    public static void chooseFurnitureMode(String mode) { Hud.loot2("chooseFurnitureMode", mode); }
    public static boolean groundMode() { return Boolean.TRUE.equals(Hud.loot2("groundMode")); }
    public static void flipGroundMode() { Hud.loot2("flipGroundMode"); }
    public static String nextFurnitureMode() { return text(Hud.loot2("nextFurnitureMode")); }
    public static void stepFurnitureMode() { Hud.loot2("stepFurnitureMode"); }

    private static String text(Object o) { return o instanceof String ? (String) o : null; }
}
