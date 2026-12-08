package jp.viewpointsplit;

import jp.viewpointsplit.route.Merges;

import me.zed_0xff.zombie_buddy.Patch;

// 3D object and item models (doors, furniture, floor items) reach Viewpoint through this hook while a copy is
// capturing them; see Merges.drawGeneric for which copy gets each one.
@Patch(className = "viewpoint.Hooks", methodName = "skipDrawGeneric")
public class Patch_DrawCapture {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) zombie.core.textures.TextureDraw.GenericDrawer drawer,
                            @Patch.Return(readOnly = false) boolean ret) {
        ret = Merges.drawGeneric(ret, drawer);
    }
}
