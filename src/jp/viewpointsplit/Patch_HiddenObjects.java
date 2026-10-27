package jp.viewpointsplit;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.iso.IsoObject;

// The game hides an object with IsoObject.setDoRender(false) (the furniture cursor's Rotate mode hides the object being
// turned, so only the turned ghost shows) and asks for the chunk level to be redrawn. Viewpoint's chunk mesher only
// honours that for floors, so the original kept showing next to the preview. Skip hidden objects before Viewpoint
// gathers anything for them (tile mesh, model-pack model, own model): drawnElsewhere answering true makes the mesher
// move on to the next object. Applies to both players' copies (the patch matches the class by name in either).
@Patch(className = "viewpoint.world.WorldMesher", methodName = "drawnElsewhere")
public class Patch_HiddenObjects {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(1) IsoObject object) {
        return object != null && !object.getDoRender();
    }

    @Patch.OnExit
    public static void exit(@Patch.Argument(1) IsoObject object, @Patch.Return(readOnly = false) boolean drawn) {
        if (object != null && !object.getDoRender()) drawn = true;
    }
}
