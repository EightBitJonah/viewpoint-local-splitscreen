package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;

// The action progress bar in split-screen (Router.progressBarPlaced): each player's in the middle of their own view.
@Patch(className = "viewpoint.Hooks", methodName = "progressBarPlaced")
public class Patch_ProgressBarSplit {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.ui.ActionProgressBar bar, @Patch.Argument(1) int playerIndex) {
        Router.progressBarPlaced(bar, playerIndex);
    }
}
