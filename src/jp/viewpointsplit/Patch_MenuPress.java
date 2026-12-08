package jp.viewpointsplit;

import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.route.Calls;

import me.zed_0xff.zombie_buddy.Patch;

// Viewpoint_PadLoot.lua asks Viewpoint.Pads.menuPress(controller, button) whether Viewpoint's first-person menu
// takes a press (A runs the aimed action, X takes all, ...). From Lua that only reaches the stock copy, which does
// not track player 2's controller, so her presses fell through to the vanilla controller menus.
// Her controller's presses go to the second copy instead, while she is alive in the world (Players.menu2).
@Patch(className = "viewpoint.PadsLua", methodName = "menuPress")
public class Patch_MenuPress {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) int controller, @Patch.Argument(1) zombie.input.JoypadButton button) {
        return Players.menu2(controller);
    }

    @Patch.OnExit
    public static void exit(@Patch.Argument(0) int controller, @Patch.Argument(1) zombie.input.JoypadButton button,
                            @Patch.Return(readOnly = false) boolean ret) {
        if (Players.menu2(controller)) ret = Calls.routeZ(false, "viewpoint.PadsLua", "menuPress", controller, button);
    }
}
