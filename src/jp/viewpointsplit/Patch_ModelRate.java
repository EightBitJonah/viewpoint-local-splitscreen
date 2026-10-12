package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// Both copies pace character animation (CharacterRate); see Router.bonesUpdating for how their answers combine.
@Patch(className = "viewpoint.Hooks", methodName = "modelSlotUpdating")
public class Patch_ModelRate {
    @Patch.OnEnter
    public static void enter(@Patch.Argument(0) zombie.core.skinnedmodel.ModelManager.ModelSlot slot) {
        Router.bonesStarting(slot);
    }

    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.core.skinnedmodel.ModelManager.ModelSlot slot) {
        Router.bonesUpdating(slot);
    }
}
