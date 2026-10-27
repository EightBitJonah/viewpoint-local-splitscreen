package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// As the UI starts its frame (it reads the mouse right after): the controller pointer's position and buttons again,
// so the UI sees them whatever ran on the mouse since Mouse.update (PadPointer.beforeUi).
@Patch(className = "zombie.ui.UIManager", methodName = "update")
public class Patch_PadPointerUi {
    @Patch.OnEnter
    public static void enter() {
        if (PadPointer.on) PadPointer.beforeUi();
    }
}
