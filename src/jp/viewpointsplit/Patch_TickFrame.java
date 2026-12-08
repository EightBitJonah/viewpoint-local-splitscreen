package jp.viewpointsplit;

import jp.viewpointsplit.tick.SplitTick;
import me.zed_0xff.zombie_buddy.Patch;

// FrameBetween.frame (package-private, so the copy marker is viewpoint.Hooks.class, which resolves in the same copy):
// player 1's copy alone sets the game-wide render pacing, and decouples only when both views can be replayed.
// Her copy's call is skipped. No argument is written here (unproven through ZombieBuddy): SplitTick.frameEnter makes
// the "do not decouple" call itself and answers skip. See tick.SplitTick.
@Patch(className = "viewpoint.FrameBetween", methodName = "frame")
public class Patch_TickFrame {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) boolean decouple) {
        return SplitTick.frameEnter(decouple, viewpoint.Hooks.class);
    }
}
