package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;

import java.lang.reflect.Field;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.iso.IsoCell;

// Viewpoint frees the game's isometric chunk textures (IsoChunkTextures.release) on the third frame
// of its 3D view, and counts those frames again only after the 3D view has been off. Loading another save without
// quitting the game keeps the 3D view on through the menu, so the textures the new load draws were never freed (864 MiB
// held for a whole session, which filled the video memory and pushed the overflow into system memory and swap).
// Each new world (a new IsoCell) starts the count again, so the release runs on every load. Player 1's copy only:
// both copies free the same game-wide FBORenderChunkManager.
@Patch(className = "viewpoint.game.IsoChunkTextures", methodName = "update")
public class Patch_IsoTexturesReload {
    private static IsoCell lastCell;
    private static Field frames;
    private static boolean failed;

    @Patch.OnEnter
    public static void enter() {
        newWorld();
    }

    public static void newWorld() {
        IsoCell cell = IsoCell.getInstance();
        if (cell == null || cell == lastCell || failed) return;
        boolean reload = lastCell != null;
        lastCell = cell;
        if (!reload) return;
        try {
            if (frames == null) {
                Class<?> c = Class.forName("viewpoint.game.IsoChunkTextures", false, Split.class.getClassLoader());
                frames = c.getDeclaredField("frames");
                frames.setAccessible(true);
            }
            frames.setInt(null, 0);
            System.out.println("[ViewpointSplit] another save loaded: Viewpoint frees the isometric chunk textures again");
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            System.out.println("[ViewpointSplit] isometric chunk textures can't be freed after a reload: " + e);
        }
    }
}
