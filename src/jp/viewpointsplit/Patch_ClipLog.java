package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// 2026-11-04 on rc2: ClipTables.add threw a NullPointerException (a track with no
// AnimationClip) inside SkeletonGather.tracks, which ended the game's update and dropped both players to the menu.
// Before Viewpoint reads the tracks, ClipLog notes any track without a clip (which copy, which character, which track) and
// rebuilds stale live entries from the multi-track, as the game itself would on that character's next standard update.
@Patch(className = "viewpoint.sim.SkeletonGather", methodName = "tracks")
public class Patch_ClipLog {
    @Patch.OnEnter
    public static void enter(@Patch.Argument(3) zombie.core.skinnedmodel.animation.AnimationPlayer player) {
        ClipLog.check(player);
    }
}
