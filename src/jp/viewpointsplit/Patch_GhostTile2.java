package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;

import me.zed_0xff.zombie_buddy.Patch;

// ViewpointPlacementFix captures the ghost tiles a placement cursor draws (IsoSprite.RenderGhostTileColor) with a patch
// on the game class, which only reaches the stock copy (player 1). While player 2's preview capture is open
// (Placing.beginReplay), hand the tile to player 2's copy of the add-on instead; true skips the isometric draw, as the
// add-on's own patch does for player 1.
@Patch(className = "zombie.iso.sprite.IsoSprite", methodName = "RenderGhostTileColor")
public class Patch_GhostTile2 {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.This Object sprite, @Patch.Argument(0) int x, @Patch.Argument(1) int y,
                                @Patch.Argument(2) int z, @Patch.Argument(3) float a, @Patch.Argument(4) float r,
                                @Patch.Argument(5) float g, @Patch.Argument(6) float b, @Patch.Argument(7) float alpha,
                                @Patch.Argument(8) float extra) {
        return Placing.replaying2 && take(sprite, x, y, z, a, r, g, b, alpha, extra);
    }

    public static boolean take(Object sprite, int x, int y, int z, float a, float r, float g, float b, float alpha, float extra) {
        return Split.active() && Calls.routeZ(false, "viewpointplacementfix.Preview", "takeGhost",
            sprite, x, y, z, a, r, g, b, alpha, extra);
    }
}
