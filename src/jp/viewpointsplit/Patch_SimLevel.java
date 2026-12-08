package jp.viewpointsplit;

import jp.viewpointsplit.route.Merges;

import me.zed_0xff.zombie_buddy.Patch;

// Viewpoint lowers the simulation rate of zombies far from player 0 while first person is on, which also starves
// the zombies right next to player 2. Merge in the second copy's answer (distance from player 2), keep the higher.
@Patch(className = "viewpoint.Hooks", methodName = "simulationLevel")
public class Patch_SimLevel {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.iso.IsoMovingObject who, @Patch.Argument(1) zombie.UpdateSchedulerSimulationLevel in,
                            @Patch.Return(readOnly = false) zombie.UpdateSchedulerSimulationLevel ret) {
        ret = Merges.simLevel(ret, who, in);
    }
}
