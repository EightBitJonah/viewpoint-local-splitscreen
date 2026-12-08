package jp.viewpointsplit.view;

import jp.viewpointsplit.core.Split;

// Viewpoint's hover menu (the loot/interaction panel, viewpoint.interact.LootPanel) 5% bigger while two players share
// the window, for both players (user, 2026-11-17: "hard to read at this resolution"; 15% at first, then 5% on the user's ask). One player: untouched.
//
// Why not Viewpoint's own "Loot menu size" (loot.size, its F-key settings window, not the game's options): it applies
// alone too, and above 1.0 it moves in whole steps of the game's fonts (MenuStyle.frame picks the font nearest
// size x Small's height and zooms only below 1.0), so 1.05 still picks Small and nothing changes.
//
// How: after MenuStyle.frame (Patch_MenuScale, OnExit; LootPanel.render calls it first thing each frame, before any
// size is used) the three numbers every size in the panel comes from are scaled: zoom (text, DrawString's scale and
// MenuStyle.width), line (row height) and unit (= line / 38, every px() spacing and icon). Text drawn above 1.0 zoom
// is the same font scaled, so it is slightly softer than a real larger font.
// Both copies have their own MenuStyle; the patch passes its own copy's viewpoint.Hooks class, so each call scales the
// copy it ran in (docs/REBUILD.md L15).
public final class MenuScale {
    private MenuScale() {}

    public static final float SPLIT = 1.05f;
    private static final float LINE_UNITS = 38f; // MenuStyle.frame: unit = line / 38

    private static Class<?> fieldsFor; // the copy whose fields are cached (the two copies alternate)
    private static java.lang.reflect.Field zoom, line, unit;
    private static Class<?> fieldsFor2;
    private static java.lang.reflect.Field zoom2, line2, unit2;
    private static boolean failed;

    /** After MenuStyle.frame in either copy (main thread). hooks: viewpoint.Hooks as seen from that copy. */
    public static void framed(Class<?> hooks) {
        if (failed || !Split.active()) return;
        try {
            java.lang.reflect.Field z, l, u;
            if (hooks == fieldsFor) { z = zoom; l = line; u = unit; }
            else if (hooks == fieldsFor2) { z = zoom2; l = line2; u = unit2; }
            else {
                Class<?> style = Class.forName("viewpoint.interact.MenuStyle", false, hooks.getClassLoader());
                z = field(style, "zoom"); l = field(style, "line"); u = field(style, "unit");
                if (fieldsFor == null) { fieldsFor = hooks; zoom = z; line = l; unit = u; }
                else { fieldsFor2 = hooks; zoom2 = z; line2 = l; unit2 = u; }
            }
            z.setFloat(null, z.getFloat(null) * SPLIT);
            int scaledLine = Math.round(l.getInt(null) * SPLIT);
            l.setInt(null, scaledLine);
            u.setFloat(null, scaledLine / LINE_UNITS);
        } catch (Throwable t) {
            failed = true; // the menu keeps Viewpoint's own size
            Split.log("cannot scale the hover menu for split-screen: " + t);
        }
    }

    private static java.lang.reflect.Field field(Class<?> c, String name) throws NoSuchFieldException {
        java.lang.reflect.Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
