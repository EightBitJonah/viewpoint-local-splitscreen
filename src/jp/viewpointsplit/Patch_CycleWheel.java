package jp.viewpointsplit;

import jp.viewpointsplit.view.ViewCycle;

import me.zed_0xff.zombie_buddy.Patch;

// Player 1's Back-wheel view cycle reaches first person again in split-screen (view/ViewCycle has the Viewpoint bug).
// Player 2's wheel goes through Hud.cycle2, which calls ViewCycle itself.
//
// Patched here, at the wheel's Lua entry (Viewpoint.View.cycle), NOT at viewpoint.FP.cycleView, where 1.3.3 had it.
// FP is loaded before our patches register, so patching it made ZombieBuddy retransform it at start-up, and FP's
// static initializer is what creates player 1's viewpoint.core.SplitScreen: after that, player 1's SplitScreen was
// never given Patch_OnePlayer, and Viewpoint refused first person for player 1 whenever player 2 was in ("the view
// stays off while more than one player plays here", 2026-12-05). tools/tests PatchOrderTest keeps any patch off a
// Viewpoint class whose static initializer loads another class we patch.
@Patch(className = "viewpoint.ViewLua", methodName = "cycle")
public class Patch_CycleWheel {
    @Patch.OnEnter
    public static void enter() {
        ViewCycle.cycling(viewpoint.Hooks.class);
    }
}
