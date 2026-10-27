package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// After the game reads the mouse each frame: while a controller drives the pointer, its position, left button and
// wheel replace the mouse's (PadPointer).
@Patch(className = "zombie.input.Mouse", methodName = "update")
public class Patch_PadPointer {
    @Patch.OnExit
    public static void exit() {
        if (PadPointer.on) PadPointer.apply();
    }
}
