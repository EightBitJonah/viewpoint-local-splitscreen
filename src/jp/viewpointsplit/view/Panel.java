package jp.viewpointsplit.view;

import zombie.iso.IsoCamera;

import jp.viewpointsplit.core.Split;

// Viewpoint's interaction panel (the loot / action menu) in split-screen. Viewpoint lays it out on the whole window.
//   - Player 2's copy: copy.Rewrite sends the panel classes' screen-size reads and draw calls to the "2" methods
//     here, which answer with her part of the screen and shift the drawing into it.
//   - Player 1's copy: while its LootPanel.render runs (Patch_PanelArea), Core.getScreenWidth/Height answer player
//     1's part (Patch_ScreenWidth/Height -> panelWidth/panelHeight).
public final class Panel {
    private Panel() {}

    // ---- player 2's copy (targets of copy.Rewrite; tools/SelfCheck checks every draw call in a panel class has one) ----

    public static int screenW2() { return IsoCamera.getScreenWidth(1); }
    public static int screenH2() { return IsoCamera.getScreenHeight(1); }

    public static void renderi2(zombie.core.SpriteRenderer r, zombie.core.textures.Texture t, int x, int y, int w, int h,
                                float cr, float cg, float cb, float ca, java.util.function.Consumer<zombie.core.textures.TextureDraw> f) {
        r.renderi(t, x + IsoCamera.getScreenLeft(1), y + IsoCamera.getScreenTop(1), w, h, cr, cg, cb, ca, f);
    }

    public static void drawString2(zombie.ui.TextManager tm, zombie.ui.UIFont font, double x, double y, String text,
                                   double cr, double cg, double cb, double ca) {
        tm.DrawString(font, x + IsoCamera.getScreenLeft(1), y + IsoCamera.getScreenTop(1), text, cr, cg, cb, ca);
    }

    /** TextManager.DrawString with a zoom (0.1.7 final: MenuStyle.draw, the panel's text at its own size). */
    public static void drawString2(zombie.ui.TextManager tm, zombie.ui.UIFont font, double x, double y, double zoom, String text,
                                   double cr, double cg, double cb, double ca) {
        tm.DrawString(font, x + IsoCamera.getScreenLeft(1), y + IsoCamera.getScreenTop(1), zoom, text, cr, cg, cb, ca);
    }

    // ---- UI-only passes (0.1.7 final) ----

    private static volatile java.lang.reflect.Field stockPassing;
    private static volatile boolean noPasses;

    /**
     * True while player 1's Viewpoint redraws the game's windows between two game steps (viewpoint.UiBetween.passing).
     * Its uiFrameEnding hook returns at once on those frames, so the part of that hook we run in player 2's copy is
     * skipped too (gen_patches.py, UNLESS). A Viewpoint without UiBetween never passes.
     */
    public static boolean uiPass() {
        if (noPasses) return false;
        try {
            java.lang.reflect.Field f = stockPassing;
            if (f == null) {
                f = Class.forName("viewpoint.UiBetween", true, Panel.class.getClassLoader()).getDeclaredField("passing");
                f.setAccessible(true);
                stockPassing = f;
            }
            return f.getBoolean(null);
        } catch (Throwable t) {
            noPasses = true;
            Split.log("ui passes: not readable in this Viewpoint (" + t + "); player 2's panel runs on every UI frame");
            return false;
        }
    }

    // ---- player 1's interaction panel (Patch_PanelArea, Patch_ScreenWidth/Height) ----

    private static volatile Thread panelThread; // the thread drawing player 1's panel, while it does

    public static void panelBegin() {
        if (!Split.inside() && Split.active()) panelThread = Thread.currentThread();
    }

    public static void panelEnd() { panelThread = null; }

    /** Core.getScreenWidth while player 1's panel renders in split-screen: player 1's part of the screen. */
    public static int panelWidth(int whole) {
        Thread t = Thread.currentThread();
        if (panelThread != t) return whole;
        // IsoCamera.getScreenWidth(0) is Core.getScreenWidth() halved, and that inner call comes back through this
        // patch: switch it off for the lookup so the inner call gets the plain window size (no recursion).
        panelThread = null;
        try {
            return IsoCamera.getScreenWidth(0);
        } finally {
            panelThread = t;
        }
    }

    /** Core.getScreenHeight while player 1's panel renders in split-screen. Same guard as panelWidth. */
    public static int panelHeight(int whole) {
        Thread t = Thread.currentThread();
        if (panelThread != t) return whole;
        panelThread = null;
        try {
            return IsoCamera.getScreenHeight(0);
        } finally {
            panelThread = t;
        }
    }
}
