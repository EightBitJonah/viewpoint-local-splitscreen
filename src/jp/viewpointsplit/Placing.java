package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;

import java.lang.reflect.Field;

import me.zed_0xff.zombie_buddy.Exposer;

// Lua side of controller placing (media/lua/client/ViewpointSplit_PadPlacing.lua).
// ViewpointPlacementFix draws a placement cursor's ghost inside Viewpoint's 3D scene: between Preview.beginReplay and
// endReplay it captures what the cursor draws. Its Lua API (ViewpointPlacementFix.Preview) only ever reaches the
// stock copy (player 1), so player 2's replay goes through these, which run the same calls in player 2's copy of the
// add-on. While player 2's capture is open, Patch_GhostTile2 hands the ghost tiles the game draws to that copy too.
// yaw(playerNum) is each player's camera direction (Viewpoint's Look.yaw, the game's own angle convention), for the
// camera-relative D-pad.
@Exposer.LuaClass(name = "ViewpointSplit.Placing")
public class Placing {
    private static final String PREVIEW = "viewpointplacementfix.Preview";
    // public: Patch_GhostTile2's advice is inlined into the game's IsoSprite, which reads it from outside this package.
    public static volatile boolean replaying2;
    private static Field yaw1, yaw2;

    public static boolean available2() { return Split.active(); }

    public static void beginReplay(String cursor) {
        if (!Split.active()) return;
        Calls.route(null, PREVIEW, "beginReplay", cursor);
        replaying2 = true;
    }

    public static void endReplay() {
        replaying2 = false;
        if (Split.active()) Calls.route(null, PREVIEW, "endReplay");
    }

    public static void clear() {
        replaying2 = false;
        if (Split.active()) Calls.route(null, PREVIEW, "clear");
    }

    public static void footprint(double level) {
        if (Split.active()) Calls.route(null, PREVIEW, "footprint", level);
    }

    public static boolean outline(double x, double y, double z, double r, double g, double b) {
        return Split.active() && Calls.routeZ(false, PREVIEW, "outline", x, y, z, r, g, b);
    }

    public static boolean markerTinted(double x, double y, double z, double dx, double dy, double r, double g, double b) {
        return Split.active() && Calls.routeZ(false, PREVIEW, "markerTinted", x, y, z, dx, dy, r, g, b);
    }

    public static boolean add(Object item, Object square, double x, double y, double z, double rotation) {
        return Split.active() && Calls.routeZ(false, PREVIEW, "add", item, square, x, y, z, rotation);
    }

    // Camera yaw in radians, or NaN when that player's Viewpoint copy is not there.
    public static double yaw(int playerNum) {
        try {
            if (playerNum == 0) {
                if (yaw1 == null) yaw1 = look(Split.class.getClassLoader());
                return yaw1.getFloat(null);
            }
            ClassLoader second = Split.secondCopy();
            if (playerNum != 1 || second == null) return Double.NaN;
            if (yaw2 == null) yaw2 = look(second);
            return yaw2.getFloat(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Double.NaN;
        }
    }

    private static Field look(ClassLoader loader) throws ReflectiveOperationException {
        Field f = Class.forName("viewpoint.input.Look", false, loader).getDeclaredField("yaw");
        f.setAccessible(true);
        return f;
    }
}
