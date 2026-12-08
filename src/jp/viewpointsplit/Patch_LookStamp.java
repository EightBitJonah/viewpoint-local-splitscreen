package jp.viewpointsplit;

import jp.viewpointsplit.view.StaleLook;

import me.zed_0xff.zombie_buddy.Patch;

// When each copy last read the controller's look stick (view/StaleLook has the reasons).
@Patch(className = "viewpoint.input.PadLook", methodName = "update")
public class Patch_LookStamp {
    @Patch.OnExit
    public static void exit() {
        StaleLook.updated(viewpoint.Hooks.class);
    }
}
