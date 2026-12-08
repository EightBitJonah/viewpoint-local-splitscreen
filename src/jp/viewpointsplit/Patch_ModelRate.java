package jp.viewpointsplit;

import jp.viewpointsplit.route.Merges;

import me.zed_0xff.zombie_buddy.Patch;

// Both copies pace character animation (CharacterRate); see Merges.bonesUpdating for how their answers combine.
@Patch(className = "viewpoint.Hooks", methodName = "modelSlotUpdating")
public class Patch_ModelRate {
    @Patch.OnEnter
    public static void enter(@Patch.Argument(0) zombie.core.skinnedmodel.ModelManager.ModelSlot slot) {
        Merges.bonesStarting(slot);
    }

    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.core.skinnedmodel.ModelManager.ModelSlot slot) {
        Merges.bonesUpdating(slot);
    }
}
