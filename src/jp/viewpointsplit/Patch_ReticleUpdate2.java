package jp.viewpointsplit;

import jp.viewpointsplit.view.Hud;

import me.zed_0xff.zombie_buddy.Patch;

// CombatManager.update refreshes the aiming reticle (updateReticle: the hit list, chance and colours) for players[0]
// only, every frame. Viewpoint's gun ring lives on that hit list (CombatHooks.hitListMade -> Gunplay.update), so
// player 2's copy only heard of it on firing and her ring and dot never showed. Run the same refresh for player 2,
// under the same "weapon ready" test the game uses for player 1.
@Patch(className = "zombie.CombatManager", methodName = "update")
public class Patch_ReticleUpdate2 {
    @Patch.OnExit
    public static void exit() {
        Hud.reticleUpdate2();
    }
}
