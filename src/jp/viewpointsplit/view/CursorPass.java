package jp.viewpointsplit.view;

import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;
import org.lwjgl.opengl.GL11;
import zombie.characters.IsoPlayer;
import zombie.core.Core;
import zombie.core.SpriteRenderer;
import zombie.core.textures.TextureDraw;
import zombie.iso.IsoCamera;

// Each player's crosshair dot (and the shader pack's screen passes) in that player's own part of the screen.
//
// WHAT WAS WRONG (Workshop reports 2026-11-16: "when player 2 appears, player 1's crosshair stays in the middle of the
// screen"): the game draws every player's cursor in one loop after both views are on screen,
// MultiTextureFBO2.render -> IsoPlayer.forEachPlayer(renderCursor), with the GL viewport covering the WHOLE window.
// Viewpoint hooks renderCursor's entry (Hooks.cursorRendering, no player argument) and queues its OverWorldDrawer,
// which draws the dot at the centre of the current viewport (OverWorldDrawer.draw reads GL_VIEWPORT) and runs the
// pack's SCREEN-stage passes over that viewport (ScreenPasses.draw). Alone, the whole window is player 1's view, so
// that is right. In split-screen the dot landed on the divider, and player 1's screen passes covered player 2's half.
// Before this fix the hook was FWD: both copies queued their drawer on BOTH players' passes, all over the whole window.
//
// NOW (only while a second player exists; one player is untouched): the nth cursor pass of a frame belongs to the nth
// non-null player (forEachPlayer's order). Player 1's pass runs player 1's copy, player 2's pass runs only hers, and
// each is bracketed by two tiny drawers of ours that set the GL viewport to that player's part and put it back.
// Viewpoint's own drawer is unchanged; it simply finds the right viewport. Only Viewpoint's model drawers are captured
// by its skipDrawGeneric hook (Models.capture), so these pass straight to the render queue.
public final class CursorPass {
    private CursorPass() {}

    // Cursor passes so far this frame, and the player whose pass is running (-1: none, or one player).
    // Both run on the thread that builds the frame (MultiTextureFBO2.render), never inside her copy.
    private static int pass;
    private static int current = -1;

    /** MultiTextureFBO2.render is starting: its cursor passes count from the first player again. */
    public static void frameStarting() { pass = 0; current = -1; }

    /**
     * Hooks.cursorRendering entry. {@code site} is the hook class the advice runs in (Split.herClass). Answers true to
     * skip Viewpoint's body in player 1's copy (player 2's pass).
     */
    public static boolean entering(Class<?> site) {
        if (Split.herClass(site)) return false; // her own hook, called from leaving() below: let it queue its drawer
        current = -1;
        if (Players.p2() == null) return false; // one player: Viewpoint exactly as it is
        int player = nth(pass++);
        if (player != 0 && player != 1) return player > 1; // players 3-4 have no Viewpoint view; unknown: as before
        current = player;
        SpriteRenderer.instance.drawGeneric(PartViewport.SET[player]);
        return player == 1;
    }

    /** Hooks.cursorRendering exit: player 2's pass runs her copy's hook; then the viewport goes back. */
    public static void leaving(Class<?> site) {
        if (Split.herClass(site) || current < 0) return;
        if (current == 1 && Split.active()) Calls.route(null, "viewpoint.Hooks", "cursorRendering");
        SpriteRenderer.instance.drawGeneric(PartViewport.RESTORE);
        current = -1;
    }

    /** One of our viewport drawers: tick.SplitTick lets a frame holding them be replayed between the game's steps. */
    public static boolean ours(TextureDraw.GenericDrawer drawer) { return drawer instanceof PartViewport; }

    // The index of the nth non-null player, in forEachPlayer's order (0..numPlayers-1, skipping empty slots).
    private static int nth(int n) {
        IsoPlayer[] ps = IsoPlayer.players;
        for (int i = 0; i < IsoPlayer.numPlayers && i < ps.length; i++) {
            if (ps[i] == null) continue;
            if (n-- == 0) return i;
        }
        return -1;
    }

    /** Runs on the render thread, in queue order: SET narrows the viewport to a player's part, RESTORE puts it back. */
    static final class PartViewport extends TextureDraw.GenericDrawer {
        static final PartViewport[] SET = { new PartViewport(0), new PartViewport(1) };
        static final PartViewport RESTORE = new PartViewport(-1);
        private static final int[] saved = new int[4];
        private static boolean held;
        private final int player;

        private PartViewport(int player) { this.player = player; }

        @Override
        public void render() {
            if (player < 0) {
                if (held) GL11.glViewport(saved[0], saved[1], saved[2], saved[3]);
                held = false;
                return;
            }
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, saved);
            held = true;
            // IsoCamera gives each part in game pixels, top-left origin; GL wants window pixels, bottom-left origin.
            // Scale by the viewport/game ratio in case they differ. Core is asked from the render thread here, which
            // is not one of SplitAim's view readers, so it answers the whole screen.
            int sw = Math.max(1, Core.getInstance().getScreenWidth()), sh = Math.max(1, Core.getInstance().getScreenHeight());
            float kx = saved[2] / (float) sw, ky = saved[3] / (float) sh;
            int l = IsoCamera.getScreenLeft(player), t = IsoCamera.getScreenTop(player);
            int w = IsoCamera.getScreenWidth(player), h = IsoCamera.getScreenHeight(player);
            if (w <= 0 || h <= 0) return; // no part for this player: leave the viewport alone
            GL11.glViewport(saved[0] + Math.round(l * kx), saved[1] + Math.round((sh - t - h) * ky),
                    Math.round(w * kx), Math.round(h * ky));
        }
    }
}
